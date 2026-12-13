"""DMRC Metro static GTFS, exit gate lookup, map polylines, and Bus+Metro routing."""

from __future__ import annotations

from collections import defaultdict
import csv
from dataclasses import asdict, dataclass
import heapq
import logging
from pathlib import Path
import pickle
import re
from statistics import median
from typing import Any
import xml.etree.ElementTree as ET
import zipfile

from backend.geo import haversine_m
from backend.gtfs_index import GtfsIndex, StopInfo
from backend.metro_fares import calculate_metro_journey_fare
from backend.metro_observations import normalize_headsign
from backend.metro_schematic import build_schematic_layout

logger = logging.getLogger(__name__)

_METRO_CACHE_VERSION = 4
_NCR_LAT_MIN, _NCR_LAT_MAX = 28.1, 29.0
_NCR_LON_MIN, _NCR_LON_MAX = 76.7, 77.7
_TRANSFER_PENALTY_SEC = 240
_FEWEST_INTERCHANGE_PENALTY_SEC = 1200
_WALK_INTERCHANGE_SEC = 240
_METRO_WALK_TRANSFER_M = 350.0
_PHASE3_LATE_START_LINES = {"PINK", "MAGENTA", "GRAY", "AQUA", "RAPID"}

_LINE_META: dict[str, tuple[str, str]] = {
    "RED": ("Red Line", "#E53935"),
    "YELLOW": ("Yellow Line", "#EAB308"),
    "BLUE": ("Blue Line", "#1E88E5"),
    "GREEN": ("Green Line", "#16A34A"),
    "VIOLET": ("Violet Line", "#8E24AA"),
    "PINK": ("Pink Line", "#EC407A"),
    "MAGENTA": ("Magenta Line", "#C2185B"),
    "GRAY": ("Gray Line", "#64748B"),
    "ORANGE/AIRPORT": ("Airport Express", "#EA580C"),
    "AQUA": ("Aqua Line", "#0891B2"),
    "RAPID": ("Rapid Metro", "#0D9488"),
}

_DMS_RE = re.compile(
    r"^\s*(\d+(?:\.\d+)?)\s*[°˚]\s*(\d+(?:\.\d+)?)\s*['′]\s*(\d+(?:\.\d+)?)"
)


@dataclass(frozen=True)
class MetroLineInfo:
    line_key: str
    name: str
    color_hex: str


@dataclass(frozen=True)
class MetroGateInfo:
    gate_name: str
    landmark: str
    lat: float
    lon: float


@dataclass(frozen=True)
class MetroStationInfo:
    stop_id: str
    name: str
    lat: float
    lon: float
    lines: tuple[MetroLineInfo, ...]
    station_code: str = ""
    station_type: str = ""
    is_interchange: bool = False
    gates: tuple[MetroGateInfo, ...] = ()
    wheelchair_accessible: bool = False
    lift_count: int = 0
    commercial_name: str = ""
    nearby_areas: tuple[str, ...] = ()
    timings: tuple[dict[str, Any], ...] = ()
    line_directions: tuple[dict[str, Any], ...] = ()


@dataclass(frozen=True)
class MetroShapeLine:
    line_key: str
    name: str
    color_hex: str
    points: tuple[tuple[float, float], ...]


def _parse_line_key(route_long_name: str) -> str:
    prefix = route_long_name.split("_", 1)[0].strip().upper()
    if prefix in _LINE_META:
        return prefix
    for key in _LINE_META:
        if key in prefix:
            return key
    return prefix or "METRO"


def _line_info(line_key: str) -> MetroLineInfo:
    name, color = _LINE_META.get(line_key, (line_key.title(), "#0284C7"))
    return MetroLineInfo(line_key=line_key, name=name, color_hex=color)


def _parse_gtfs_time_sec(raw: str) -> int | None:
    parts = raw.strip().split(":")
    if len(parts) != 3:
        return None
    try:
        return int(parts[0]) * 3600 + int(parts[1]) * 60 + int(parts[2])
    except ValueError:
        return None


def _format_time_sec(sec: int | None) -> str:
    if sec is None:
        return "--:--"
    total_min = (sec // 60) % (24 * 60)
    hour24 = total_min // 60
    minute = total_min % 60
    ampm = "AM" if hour24 < 12 else "PM"
    hour12 = hour24 % 12
    if hour12 == 0:
        hour12 = 12
    return f"{hour12:02d}:{minute:02d} {ampm}"


def _clean_area_label(raw: str) -> str:
    text = re.sub(r"\s+", " ", raw).strip(" ,.-/")
    if not text:
        return ""
    if text.isupper() or text.islower():
        return text.title()
    return text


def _parse_ncr_coord(raw: str, is_lat: bool) -> float | None:
    text = raw.strip()
    if not text:
        return None
    dms_match = _DMS_RE.match(text)
    if dms_match:
        deg, mins, secs = (float(g) for g in dms_match.groups())
        val = deg + mins / 60.0 + secs / 3600.0
    else:
        cleaned = re.sub(r"[^0-9.]", "", text)
        if not cleaned:
            return None
        if cleaned.count(".") > 1:
            parts = cleaned.split(".")
            if len(parts) == 3 and len(parts[1]) == 2 and len(parts[2]) == 2:
                val = float(parts[0]) + float(parts[1]) / 60.0 + float(parts[2]) / 3600.0
            else:
                try:
                    val = float(parts[0] + "." + "".join(parts[1:]))
                except ValueError:
                    return None
        else:
            try:
                val = float(cleaned)
            except ValueError:
                return None

    if is_lat:
        return val if (_NCR_LAT_MIN <= val <= _NCR_LAT_MAX) else None
    return val if (_NCR_LON_MIN <= val <= _NCR_LON_MAX) else None


def _col_idx_from_ref(cell_ref: str) -> int:
    letters = "".join(ch for ch in cell_ref if ch.isalpha())
    idx = 0
    for ch in letters:
        idx = idx * 26 + (ord(ch.upper()) - ord("A") + 1)
    return idx - 1


def _norm_station_name(name: str) -> str:
    cleaned = re.sub(r"[^a-z0-9]+", " ", name.lower()).strip()
    cleaned = re.sub(r"\s+", " ", cleaned)
    cleaned = cleaned.replace("mansrover", "mansarovar")
    cleaned = cleaned.replace("seelam pur", "seelampur")
    cleaned = cleaned.replace("sec ", "sector ")
    return cleaned


def _base_station_code(code: str) -> str:
    """Strip line-specific suffixes such as KG-6, WC-7, ILOK- N, WC 1 -> KG, WC, ILOK."""
    c = code.strip().upper()
    if not c:
        return ""
    return re.split(r"[-\s]+", c, maxsplit=1)[0].strip()


def _read_gates_xlsx(
    xlsx_path: Path,
) -> tuple[list[dict[str, Any]], dict[str, list[MetroGateInfo]]]:
    """Parse DMRC station metadata and exit gate coordinates from xlsx without openpyxl."""
    if not xlsx_path.is_file():
        return [], {}

    ns = {"s": "http://schemas.openxmlformats.org/spreadsheetml/2006/main"}
    with zipfile.ZipFile(xlsx_path) as z:
        sst: list[str] = []
        if "xl/sharedStrings.xml" in z.namelist():
            sroot = ET.fromstring(z.read("xl/sharedStrings.xml"))
            sst = ["".join(si.itertext()) for si in sroot.findall("s:si", ns)]

        wb = ET.fromstring(z.read("xl/workbook.xml"))
        rels = ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))
        rid_to_target = {el.attrib["Id"]: el.attrib["Target"] for el in rels}
        sheet_paths: dict[str, str] = {}
        for sh in wb.findall(".//s:sheet", ns):
            name = sh.attrib["name"].strip().lower()
            rid = next(v for k, v in sh.attrib.items() if k.endswith("id"))
            target = rid_to_target[rid]
            sheet_paths[name] = target if target.startswith("xl/") else f"xl/{target}"

        def read_rows(sheet_key: str, max_cols: int) -> list[list[str]]:
            target = sheet_paths.get(sheet_key)
            if not target or target not in z.namelist():
                return []
            sroot = ET.fromstring(z.read(target))
            rows: list[list[str]] = []
            for row in sroot.findall(".//s:sheetData/s:row", ns):
                vals = [""] * max_cols
                for c in row.findall("s:c", ns):
                    idx = _col_idx_from_ref(c.attrib.get("r", "A1"))
                    if idx < 0 or idx >= max_cols:
                        continue
                    t = c.attrib.get("t", "")
                    v_el = c.find("s:v", ns)
                    is_el = c.find("s:is", ns)
                    if t == "s" and v_el is not None and v_el.text:
                        vals[idx] = sst[int(v_el.text)].strip()
                    elif t == "inlineStr" and is_el is not None:
                        vals[idx] = "".join(is_el.itertext()).strip()
                    elif v_el is not None and v_el.text:
                        vals[idx] = v_el.text.strip()
                if any(vals):
                    rows.append(vals)
            return rows

        station_rows = read_rows("stations", 8)[1:]
        gate_rows = read_rows("gates", 5)[1:]

    stations_meta: list[dict[str, Any]] = []
    for row in station_rows:
        code = row[1].strip().upper()
        name = row[2].strip()
        if not code or not name:
            continue
        stations_meta.append(
            {
                "code": code,
                "name": name,
                "station_type": row[3].strip(),
                "is_interchange": row[4].strip().upper().startswith("Y"),
                "lat": _parse_ncr_coord(row[5], is_lat=True),
                "lon": _parse_ncr_coord(row[6], is_lat=False),
                "commercial_name": row[7].strip() if len(row) > 7 else "",
            }
        )

    gates_by_code: dict[str, list[MetroGateInfo]] = defaultdict(list)
    last_code = ""
    for row in gate_rows:
        code = row[0].strip().upper() or last_code
        if row[0].strip():
            last_code = row[0].strip().upper()
        gate_name = row[1].strip()
        landmark = row[2].strip()
        lat = _parse_ncr_coord(row[3], is_lat=True)
        lon = _parse_ncr_coord(row[4], is_lat=False)
        if not code or not gate_name:
            continue
        gate_obj = MetroGateInfo(
            gate_name=gate_name,
            landmark=landmark,
            lat=lat if lat is not None else 0.0,
            lon=lon if lon is not None else 0.0,
        )
        gates_by_code[code].append(gate_obj)
        base = _base_station_code(code)
        if base and base != code:
            gates_by_code[base].append(gate_obj)

    return stations_meta, gates_by_code


def _downsample_shape(points: list[tuple[float, float]], min_step_m: float = 55.0) -> tuple[tuple[float, float], ...]:
    if len(points) <= 2:
        return tuple(points)
    kept: list[tuple[float, float]] = [points[0]]
    for pt in points[1:-1]:
        if haversine_m(kept[-1][0], kept[-1][1], pt[0], pt[1]) >= min_step_m:
            kept.append(pt)
    kept.append(points[-1])
    return tuple(kept)


def _station_to_view(
    station: MetroStationInfo,
    ref_lat: float | None = None,
    ref_lon: float | None = None,
) -> dict[str, Any]:
    dist_m = (
        round(haversine_m(ref_lat, ref_lon, station.lat, station.lon), 1)
        if ref_lat is not None and ref_lon is not None
        else None
    )
    best_gate = None
    if station.gates and ref_lat is not None and ref_lon is not None:
        gate = min(
            station.gates,
            key=lambda g: haversine_m(ref_lat, ref_lon, g.lat, g.lon),
        )
        best_gate = {
            "gate_name": gate.gate_name,
            "landmark": gate.landmark,
            "lat": round(gate.lat, 6),
            "lon": round(gate.lon, 6),
            "distance_m": round(haversine_m(ref_lat, ref_lon, gate.lat, gate.lon), 1),
        }
    return {
        "stop_id": station.stop_id,
        "name": station.name,
        "lat": round(station.lat, 6),
        "lon": round(station.lon, 6),
        "station_code": station.station_code,
        "station_type": station.station_type,
        "is_interchange": station.is_interchange,
        "distance_m": dist_m,
        "lines": [
            {
                "line_key": line.line_key,
                "name": line.name,
                "color_hex": line.color_hex,
            }
            for line in station.lines
        ],
        "best_gate": best_gate,
        "gate_count": len(station.gates),
        "wheelchair_accessible": station.wheelchair_accessible,
        "lift_count": station.lift_count,
    }


class MetroIndex:
    """In-memory index of DMRC Metro lines, stations, gates, schematic layout, and routing."""

    def __init__(
        self,
        stations: dict[str, MetroStationInfo],
        line_shapes: list[MetroShapeLine],
        adj: dict[str, list[tuple[str, str, int]]],
        edge_distances: dict[tuple[str, str, str], float] | None = None,
        edge_headsigns: dict[tuple[str, str, str], str] | None = None,
        schematic: dict[str, Any] | None = None,
    ) -> None:
        self.stations = stations
        self.line_shapes = line_shapes
        self.adj = adj
        self.edge_distances = edge_distances or {}
        self.edge_headsigns = edge_headsigns or {}
        self.schematic = schematic or {"canvas_width": 1000.0, "canvas_height": 1000.0, "lines": [], "stations": {}}
        self._station_list = list(stations.values())

    def nearby_stations(
        self,
        lat: float,
        lon: float,
        radius_m: float = 800.0,
        limit: int = 4,
    ) -> list[dict[str, Any]]:
        """Return Metro stations within radius_m of (lat, lon), with their closest gate."""
        hits: list[tuple[float, MetroStationInfo]] = []
        for st in self._station_list:
            d_m = haversine_m(lat, lon, st.lat, st.lon)
            if d_m <= radius_m:
                hits.append((d_m, st))
        hits.sort(key=lambda item: item[0])
        return [_station_to_view(st, lat, lon) for _, st in hits[:limit]]

    def search_stations(self, query: str, limit: int = 15) -> list[dict[str, Any]]:
        """Case-insensitive Metro station search by name or station code."""
        q = query.strip().lower()
        if not q:
            return []
        tokens = [t for t in q.split() if t and t != "metro"]
        if not tokens:
            tokens = [q]
        exact: list[MetroStationInfo] = []
        prefix: list[MetroStationInfo] = []
        contains: list[MetroStationInfo] = []
        for st in self._station_list:
            name_l = st.name.lower()
            code_l = st.station_code.lower()
            if name_l == q or code_l == q:
                exact.append(st)
            elif name_l.startswith(q):
                prefix.append(st)
            elif all(tok in name_l for tok in tokens):
                contains.append(st)
        return [_station_to_view(st) for st in (exact + prefix + contains)[:limit]]

    def resolve_station_ids(self, query: str) -> set[str]:
        """Resolve a user query to matching Metro station stop_ids."""
        q = query.strip().lower()
        if not q:
            return set()
        tokens = [t for t in q.split() if t and t not in {"metro", "station"}]
        if not tokens:
            return set()
        exact = {
            st.stop_id
            for st in self._station_list
            if st.name.lower() == " ".join(tokens)
        }
        if exact:
            return exact
        return {
            st.stop_id
            for st in self._station_list
            if all(tok in st.name.lower() for tok in tokens)
        }

    def network_payload(self) -> dict[str, Any]:
        """Return compact GeoJSON-friendly Metro lines and stations for Map View."""
        return {
            "lines": [
                {
                    "line_key": shp.line_key,
                    "name": shp.name,
                    "color_hex": shp.color_hex,
                    "points": [[round(lat, 5), round(lon, 5)] for lat, lon in shp.points],
                }
                for shp in self.line_shapes
            ],
            "stations": [
                {
                    "stop_id": st.stop_id,
                    "name": st.name,
                    "lat": round(st.lat, 5),
                    "lon": round(st.lon, 5),
                    "station_code": st.station_code,
                    "station_type": st.station_type,
                    "is_interchange": st.is_interchange,
                    "wheelchair_accessible": st.wheelchair_accessible,
                    "lift_count": st.lift_count,
                    "lines": [
                        {
                            "line_key": ln.line_key,
                            "name": ln.name,
                            "color_hex": ln.color_hex,
                        }
                        for ln in st.lines
                    ],
                    "gates": [
                        {
                            "gate_name": g.gate_name,
                            "landmark": g.landmark,
                            "lat": round(g.lat, 5),
                            "lon": round(g.lon, 5),
                        }
                        for g in st.gates
                    ],
                }
                for st in self._station_list
            ],
        }

    def _station_schematic_coords(self, stop_id: str) -> tuple[float, float]:
        layout = self.schematic.get("stations", {}).get(stop_id)
        if layout:
            return float(layout["x"]), float(layout["y"])
        return 500.0, 500.0

    def schematic_payload(self) -> dict[str, Any]:
        """Return simplified schematic layout lines & station positions for interactive canvas."""
        station_layouts = self.schematic.get("stations", {})
        stations_out: list[dict[str, Any]] = []
        for st in self._station_list:
            sl = station_layouts.get(st.stop_id, {})
            stations_out.append(
                {
                    "stop_id": st.stop_id,
                    "name": st.name,
                    "x": sl.get("x", 500.0),
                    "y": sl.get("y", 500.0),
                    "lat": round(st.lat, 5),
                    "lon": round(st.lon, 5),
                    "station_code": st.station_code,
                    "is_interchange": bool(sl.get("is_interchange", st.is_interchange)),
                    "is_terminal": bool(sl.get("is_terminal", False)),
                    "priority_tier": int(sl.get("priority_tier", 3)),
                    "label_anchor": int(sl.get("label_anchor", 0)),
                    "lines": [
                        {
                            "line_key": ln.line_key,
                            "name": ln.name,
                            "color_hex": ln.color_hex,
                        }
                        for ln in st.lines
                    ],
                }
            )
        return {
            "canvas_width": float(self.schematic.get("canvas_width", 1000.0)),
            "canvas_height": float(self.schematic.get("canvas_height", 1000.0)),
            "lines": self.schematic.get("lines", []),
            "stations": stations_out,
        }

    def station_details_payload(
        self,
        stop_id: str,
        bus_index: GtfsIndex | None = None,
        shared_mobility_index: Any = None,
    ) -> dict[str, Any] | None:
        """Return full station details: timings, lines, nearby areas, gates, and feeders."""
        st = self.stations.get(stop_id)
        if st is None:
            return None

        nearby_areas: list[str] = list(st.nearby_areas)
        seen_lower = {a.lower() for a in nearby_areas}
        nearby_bus_stops: list[str] = []
        if bus_index is not None:
            bus_hits = bus_index.nearby_stops(st.lat, st.lon, radius_m=500.0, limit=6)
            for bs, _ in bus_hits:
                clean_bs = _clean_area_label(bs.name)
                if clean_bs and clean_bs not in nearby_bus_stops:
                    nearby_bus_stops.append(clean_bs)
                if clean_bs and clean_bs.lower() not in seen_lower and len(nearby_areas) < 10:
                    seen_lower.add(clean_bs.lower())
                    nearby_areas.append(clean_bs)

        nearby_feeders: list[dict[str, Any]] = []
        if shared_mobility_index is not None:
            nearby_feeders = shared_mobility_index.nearby_feeders(
                st.lat, st.lon, radius_m=550.0, limit=4
            )

        sx, sy = self._station_schematic_coords(st.stop_id)
        return {
            "stop_id": st.stop_id,
            "name": st.name,
            "lat": round(st.lat, 6),
            "lon": round(st.lon, 6),
            "schematic_x": sx,
            "schematic_y": sy,
            "station_code": st.station_code,
            "station_type": st.station_type,
            "commercial_name": st.commercial_name,
            "is_interchange": st.is_interchange,
            "wheelchair_accessible": st.wheelchair_accessible,
            "lift_count": st.lift_count,
            "lines": [
                {
                    "line_key": ln.line_key,
                    "name": ln.name,
                    "color_hex": ln.color_hex,
                }
                for ln in st.lines
            ],
            "line_directions": list(st.line_directions),
            "timings": list(st.timings),
            "nearby_areas": nearby_areas,
            "gates": [
                {
                    "gate_name": g.gate_name,
                    "landmark": g.landmark or "Station Exit",
                    "lat": round(g.lat, 6),
                    "lon": round(g.lon, 6),
                }
                for g in st.gates
            ],
            "nearby_bus_stops": nearby_bus_stops,
            "nearby_feeders": nearby_feeders,
        }

    def _solve_dijkstra(
        self,
        from_station_id: str,
        to_station_id: str,
        transfer_penalty_sec: int,
        edge_penalties: dict[tuple[str, str, str], int] | None = None,
    ) -> list[tuple[str, str, str, int]] | None:
        if from_station_id == to_station_id:
            return None
        if from_station_id not in self.stations or to_station_id not in self.stations:
            return None

        pq: list[tuple[int, str, str]] = [(0, from_station_id, "")]
        best: dict[tuple[str, str], int] = {(from_station_id, ""): 0}
        prev: dict[tuple[str, str], tuple[str, str, str, int]] = {}
        goal_state: tuple[str, str] | None = None

        while pq:
            cost, cur, cur_line = heapq.heappop(pq)
            if cur == to_station_id:
                goal_state = (cur, cur_line)
                break
            if cost > best.get((cur, cur_line), 10**9):
                continue
            for nxt, edge_line, dt_sec in self.adj.get(cur, []):
                if cur_line == "WALK" and edge_line == "WALK":
                    continue
                if not cur_line and edge_line == "WALK":
                    continue
                if nxt == to_station_id and edge_line == "WALK":
                    continue
                penalty = (
                    transfer_penalty_sec
                    if (cur_line and cur_line != "WALK" and edge_line != "WALK" and edge_line != cur_line)
                    else 0
                )
                extra = edge_penalties.get((cur, nxt, edge_line), 0) if edge_penalties else 0
                ncost = cost + dt_sec + penalty + extra
                nstate = (nxt, edge_line)
                if ncost < best.get(nstate, 10**9):
                    best[nstate] = ncost
                    prev[nstate] = (cur, cur_line, edge_line, dt_sec)
                    heapq.heappush(pq, (ncost, nxt, edge_line))

        if goal_state is None:
            return None

        steps: list[tuple[str, str, str, int]] = []
        cursor = goal_state
        while cursor in prev:
            p_station, p_line, edge_line, dt_sec = prev[cursor]
            steps.append((p_station, cursor[0], edge_line, dt_sec))
            cursor = (p_station, p_line)
        steps.reverse()
        return steps or None

    def shortest_metro_path(
        self,
        from_station_id: str,
        to_station_id: str,
    ) -> dict[str, Any] | None:
        """Find fastest Metro route between two stations with realistic line-switch penalty."""
        steps = self._solve_dijkstra(from_station_id, to_station_id, _TRANSFER_PENALTY_SEC)
        if not steps:
            return None

        # Group consecutive edges on the same line into readable Metro legs
        legs: list[dict[str, Any]] = []
        for u, v, edge_line, dt_sec in steps:
            if edge_line == "WALK":
                continue
            if legs and legs[-1]["line_key"] == edge_line:
                legs[-1]["to_station_id"] = v
                legs[-1]["to_station_name"] = self.stations[v].name
                legs[-1]["stops_count"] += 1
                legs[-1]["duration_sec"] += dt_sec
            else:
                info = _line_info(edge_line)
                legs.append(
                    {
                        "line_key": edge_line,
                        "line_name": info.name,
                        "color_hex": info.color_hex,
                        "from_station_id": u,
                        "from_station_name": self.stations[u].name,
                        "to_station_id": v,
                        "to_station_name": self.stations[v].name,
                        "stops_count": 1,
                        "duration_sec": dt_sec,
                    }
                )
        if not legs:
            return None

        total_sec = sum(leg["duration_sec"] for leg in legs) + max(0, len(legs) - 1) * _TRANSFER_PENALTY_SEC
        for leg in legs:
            leg["duration_minutes"] = max(1, round(leg.pop("duration_sec") / 60.0))

        return {
            "total_minutes": max(2, round(total_sec / 60.0)),
            "stops_count": sum(leg["stops_count"] for leg in legs),
            "legs": legs,
        }

    def _build_journey_option(
        self,
        steps: list[tuple[str, str, str, int]],
        route_id: str,
        tag: str,
        door_side_lookup: dict[tuple[str, str, str], dict[str, Any]] | None = None,
    ) -> dict[str, Any] | None:
        legs: list[dict[str, Any]] = []
        elapsed_sec = 0

        def make_stop_entry(sid: str, cum_sec: int) -> dict[str, Any]:
            st = self.stations[sid]
            sx, sy = self._station_schematic_coords(sid)
            return {
                "stop_id": st.stop_id,
                "name": st.name,
                "lat": round(st.lat, 5),
                "lon": round(st.lon, 5),
                "x": sx,
                "y": sy,
                "is_interchange": st.is_interchange,
                "cumulative_minutes": round(cum_sec / 60.0),
            }

        for u, v, edge_line, dt_sec in steps:
            edge_dist_km = self.edge_distances.get(
                (u, v, edge_line),
                haversine_m(
                    self.stations[u].lat,
                    self.stations[u].lon,
                    self.stations[v].lat,
                    self.stations[v].lon,
                )
                / 1000.0,
            )
            if edge_line == "WALK":
                elapsed_sec += dt_sec
                u_st = self.stations[u]
                v_st = self.stations[v]
                is_aqua_walk = any(l.line_key == "AQUA" for l in u_st.lines) or any(
                    l.line_key == "AQUA" for l in v_st.lines
                )
                walk_note = (
                    "Exit station & walk to Aqua Line (separate ticket required)"
                    if is_aqua_walk
                    else "Out-of-station pedestrian skywalk transfer"
                )
                u_sx, u_sy = self._station_schematic_coords(u)
                v_sx, v_sy = self._station_schematic_coords(v)
                legs.append(
                    {
                        "kind": "WALK",
                        "line_key": "WALK",
                        "line_name": "Walk Transfer",
                        "color_hex": "#64748B",
                        "direction_headsign": walk_note,
                        "is_out_of_system": True,
                        "from_station_id": u,
                        "from_station_name": u_st.name,
                        "to_station_id": v,
                        "to_station_name": v_st.name,
                        "stops_count": 0,
                        "duration_sec": dt_sec,
                        "distance_km": round(edge_dist_km, 2),
                        "stops": [
                            make_stop_entry(u, elapsed_sec - dt_sec),
                            make_stop_entry(v, elapsed_sec),
                        ],
                        "polyline": [
                            [round(u_st.lat, 5), round(u_st.lon, 5)],
                            [round(v_st.lat, 5), round(v_st.lon, 5)],
                        ],
                        "schematic_points": [[u_sx, u_sy], [v_sx, v_sy]],
                    }
                )
                continue

            if legs and legs[-1]["kind"] == "METRO" and legs[-1]["line_key"] == edge_line:
                elapsed_sec += dt_sec
                v_st = self.stations[v]
                v_sx, v_sy = self._station_schematic_coords(v)
                legs[-1]["to_station_id"] = v
                legs[-1]["to_station_name"] = v_st.name
                legs[-1]["stops_count"] += 1
                legs[-1]["duration_sec"] += dt_sec
                legs[-1]["distance_km"] += edge_dist_km
                legs[-1]["stops"].append(make_stop_entry(v, elapsed_sec))
                legs[-1]["polyline"].append([round(v_st.lat, 5), round(v_st.lon, 5)])
                legs[-1]["schematic_points"].append([v_sx, v_sy])
                headsign = self.edge_headsigns.get((u, v, edge_line), "")
                if headsign:
                    legs[-1]["direction_headsign"] = f"Towards {headsign}"
            else:
                if legs and legs[-1]["kind"] == "METRO":
                    elapsed_sec += _TRANSFER_PENALTY_SEC
                start_sec = elapsed_sec
                elapsed_sec += dt_sec
                info = _line_info(edge_line)
                u_st = self.stations[u]
                v_st = self.stations[v]
                u_sx, u_sy = self._station_schematic_coords(u)
                v_sx, v_sy = self._station_schematic_coords(v)
                headsign = self.edge_headsigns.get((u, v, edge_line), "")
                legs.append(
                    {
                        "kind": "METRO",
                        "line_key": edge_line,
                        "line_name": info.name,
                        "color_hex": info.color_hex,
                        "direction_headsign": f"Towards {headsign}" if headsign else info.name,
                        "is_out_of_system": False,
                        "from_station_id": u,
                        "from_station_name": u_st.name,
                        "to_station_id": v,
                        "to_station_name": v_st.name,
                        "stops_count": 1,
                        "duration_sec": dt_sec,
                        "distance_km": edge_dist_km,
                        "stops": [
                            make_stop_entry(u, start_sec),
                            make_stop_entry(v, elapsed_sec),
                        ],
                        "polyline": [
                            [round(u_st.lat, 5), round(u_st.lon, 5)],
                            [round(v_st.lat, 5), round(v_st.lon, 5)],
                        ],
                        "schematic_points": [[u_sx, u_sy], [v_sx, v_sy]],
                    }
                )

        metro_legs = [lg for lg in legs if lg["kind"] == "METRO"]
        if not metro_legs:
            return None

        total_dist_km = round(sum(float(lg["distance_km"]) for lg in legs), 2)
        for lg in legs:
            lg["duration_minutes"] = max(1, round(lg.pop("duration_sec") / 60.0))
            lg["distance_km"] = round(float(lg["distance_km"]), 2)
            if lg["kind"] == "METRO" and door_side_lookup:
                lk = str(lg["line_key"]).upper()
                norm_hs = normalize_headsign(lg.get("direction_headsign"))
                for st_entry in lg["stops"]:
                    sid = str(st_entry["stop_id"])
                    hit = door_side_lookup.get((sid, lk, norm_hs)) or door_side_lookup.get((sid, lk, ""))
                    if hit is not None:
                        st_entry["door_side"] = hit["door_side"]
                        st_entry["door_side_confidence"] = hit["door_side_confidence"]

        interchanges_count = max(0, len(metro_legs) - 1)
        fare = calculate_metro_journey_fare(legs)
        return {
            "route_id": route_id,
            "tag": tag,
            "total_minutes": max(2, round(elapsed_sec / 60.0)),
            "stops_count": sum(int(lg["stops_count"]) for lg in metro_legs),
            "interchanges_count": interchanges_count,
            "distance_km": total_dist_km,
            "fare": fare,
            "legs": legs,
        }

    def plan_metro_journeys(
        self,
        from_station_id: str,
        to_station_id: str,
        bus_index: GtfsIndex | None = None,
        shared_mobility_index: Any = None,
        door_side_lookup: dict[tuple[str, str, str], dict[str, Any]] | None = None,
        recent_delays: list[dict[str, Any]] | None = None,
    ) -> dict[str, Any] | None:
        """Return Fastest, Fewest Interchanges, and Alternative Metro routes with fares & gates."""
        if from_station_id not in self.stations or to_station_id not in self.stations:
            return None
        if from_station_id == to_station_id:
            return None

        def signature(option: dict[str, Any]) -> tuple[str, ...]:
            return tuple(
                f"{lg['kind']}:{lg['line_key']}:{lg['from_station_id']}->{lg['to_station_id']}"
                for lg in option["legs"]
            )

        options: list[dict[str, Any]] = []
        seen_sigs: set[tuple[str, ...]] = set()

        # 1. Fastest route
        fastest_steps = self._solve_dijkstra(from_station_id, to_station_id, _TRANSFER_PENALTY_SEC)
        if not fastest_steps:
            return None
        fastest_opt = self._build_journey_option(
            fastest_steps, "fastest", "Fastest", door_side_lookup=door_side_lookup
        )
        if fastest_opt is None:
            return None
        options.append(fastest_opt)
        seen_sigs.add(signature(fastest_opt))

        # 2. Fewest Interchanges route
        fewest_steps = self._solve_dijkstra(
            from_station_id, to_station_id, _FEWEST_INTERCHANGE_PENALTY_SEC
        )
        if fewest_steps:
            fewest_opt = self._build_journey_option(
                fewest_steps,
                "fewest_interchanges",
                "Fewest Interchanges",
                door_side_lookup=door_side_lookup,
            )
            if fewest_opt is not None:
                sig = signature(fewest_opt)
                if sig not in seen_sigs and fewest_opt["interchanges_count"] <= fastest_opt["interchanges_count"]:
                    if fewest_opt["interchanges_count"] < fastest_opt["interchanges_count"]:
                        options.append(fewest_opt)
                        seen_sigs.add(sig)

        # 3. Alternative route: try penalizing each individual leg/interchange of fastest route
        best_alt: dict[str, Any] | None = None
        if len(fastest_steps) >= 4:
            # Penalize all edges of the first half or each metro leg separately to discover another path
            candidate_penalties: list[dict[tuple[str, str, str], int]] = []
            # Variant A: penalize all middle edges heavily
            candidate_penalties.append({(u, v, lk): 420 for u, v, lk, _ in fastest_steps[1:-1]})
            # Variant B: penalize each individual metro leg's edges
            for lg in fastest_opt["legs"]:
                if lg["kind"] != "METRO":
                    continue
                lk = lg["line_key"]
                leg_sids = {st["stop_id"] for st in lg["stops"]}
                p_map = {
                    (u, v, e_lk): 600
                    for u, v, e_lk, _ in fastest_steps
                    if e_lk == lk and u in leg_sids and v in leg_sids
                }
                if p_map:
                    candidate_penalties.append(p_map)

            for p_map in candidate_penalties:
                alt_steps = self._solve_dijkstra(
                    from_station_id,
                    to_station_id,
                    _TRANSFER_PENALTY_SEC,
                    edge_penalties=p_map,
                )
                if not alt_steps:
                    continue
                alt_opt = self._build_journey_option(
                    alt_steps,
                    "alternative",
                    "Alternative",
                    door_side_lookup=door_side_lookup,
                )
                if alt_opt is None:
                    continue
                sig = signature(alt_opt)
                if (
                    sig not in seen_sigs
                    and alt_opt["total_minutes"] <= fastest_opt["total_minutes"] * 1.4 + 8
                    and alt_opt["interchanges_count"] <= fastest_opt["interchanges_count"] + 1
                ):
                    if best_alt is None or alt_opt["total_minutes"] < best_alt["total_minutes"]:
                        best_alt = alt_opt
        if best_alt is not None:
            options.append(best_alt)
            seen_sigs.add(signature(best_alt))

        from_st = self.stations[from_station_id]
        to_st = self.stations[to_station_id]
        route_lines = {
            str(lg["line_key"]).upper()
            for opt in options
            for lg in opt.get("legs", [])
            if lg.get("kind") == "METRO"
        }
        matching_delays = [
            d for d in (recent_delays or [])
            if str(d.get("line_key", "")).upper() in route_lines
        ][:10]
        return {
            "from_station": self.station_details_payload(
                from_st.stop_id,
                bus_index=bus_index,
                shared_mobility_index=shared_mobility_index,
            ),
            "to_station": self.station_details_payload(
                to_st.stop_id,
                bus_index=bus_index,
                shared_mobility_index=shared_mobility_index,
            ),
            "routes": options,
            "active_delays": matching_delays,
        }

    def find_bus_to_metro_suggestions(
        self,
        bus_index: GtfsIndex,
        vehicles_by_route: dict[str, list[Any]],
        origin_stop_id: str,
        dest_query: str = "",
        dest_stop_id: str | None = None,
        limit: int = 3,
    ) -> list[dict[str, Any]]:
        """Suggest Walk+Metro or Bus+Metro options with nearest Metro entry & exit gates."""
        origin = bus_index.stops.get(origin_stop_id)
        if origin is None:
            return []

        # 1. Determine destination reference stops / Metro stations
        dest_bus_stops: list[StopInfo] = []
        if dest_stop_id and dest_stop_id in bus_index.stops:
            dest_bus_stops.append(bus_index.stops[dest_stop_id])
        elif dest_query.strip():
            dids = bus_index.resolve_destination_stop_ids(dest_query)
            dest_bus_stops = [bus_index.stops[did] for did in dids if did in bus_index.stops]

        dest_metro_cands: dict[str, tuple[float, float, float]] = {}  # m_id -> (walk_m, ref_lat, ref_lon)
        for ms_id in self.resolve_station_ids(dest_query):
            ms = self.stations[ms_id]
            dest_metro_cands[ms_id] = (0.0, ms.lat, ms.lon)

        for bs in dest_bus_stops[:20]:
            for ms in self._station_list:
                d_m = haversine_m(bs.lat, bs.lon, ms.lat, ms.lon)
                if d_m <= 1000.0:
                    prev_d = dest_metro_cands.get(ms.stop_id, (1e9, 0.0, 0.0))[0]
                    if d_m < prev_d:
                        dest_metro_cands[ms.stop_id] = (d_m, bs.lat, bs.lon)

        if not dest_metro_cands:
            return []

        # Pick top 3 closest destination Metro stations
        target_metros = sorted(dest_metro_cands.items(), key=lambda kv: kv[1][0])[:3]

        # 2. Find Metro stations reachable from origin by walking (<= 650m) OR 1 bus leg (<= 450m from stop)
        origin_ids = bus_index.get_same_direction_origin_ids(origin_stop_id) or [origin_stop_id]
        entry_options: list[dict[str, Any]] = []

        # Direct walk from origin to Metro
        for ms in self._station_list:
            walk_m = haversine_m(origin.lat, origin.lon, ms.lat, ms.lon)
            if walk_m <= 650.0:
                entry_options.append(
                    {
                        "mode": "walk_metro",
                        "entry_station": ms,
                        "transfer_stop": origin,
                        "walk_to_metro_m": walk_m,
                        "bus_dist_m": 0.0,
                        "bus_route_ids": [],
                    }
                )

        # Bus leg from origin -> bus stop near a Metro station
        stop_to_bus_routes: dict[str, set[str]] = defaultdict(set)
        stop_min_bus_dist: dict[str, float] = {}
        for oid in origin_ids:
            for route_id, shape_id, o_idx in bus_index.stop_to_variants.get(oid, []):
                pat = bus_index.pattern_by_route_shape.get((route_id, shape_id))
                if pat is None:
                    continue
                o_dist = pat.stop_dists_m[o_idx]
                for idx in range(o_idx + 1, len(pat.stop_ids)):
                    sid = pat.stop_ids[idx]
                    d_m = max(0.0, pat.stop_dists_m[idx] - o_dist)
                    if d_m < 400.0:
                        continue
                    stop_to_bus_routes[sid].add(route_id)
                    if sid not in stop_min_bus_dist or d_m < stop_min_bus_dist[sid]:
                        stop_min_bus_dist[sid] = d_m

        best_bus_entry_by_metro: dict[str, dict[str, Any]] = {}
        for sid, route_ids in stop_to_bus_routes.items():
            tstop = bus_index.stops.get(sid)
            if tstop is None:
                continue
            for ms in self._station_list:
                walk_m = haversine_m(tstop.lat, tstop.lon, ms.lat, ms.lon)
                if walk_m > 450.0:
                    continue
                live_cnt = sum(len(vehicles_by_route.get(rid, ())) for rid in route_ids)
                score = live_cnt * 8.0 + len(route_ids) * 2.0 - walk_m / 80.0 - stop_min_bus_dist[sid] / 2500.0
                prev_best = best_bus_entry_by_metro.get(ms.stop_id)
                if prev_best is None or score > prev_best["score"]:
                    best_bus_entry_by_metro[ms.stop_id] = {
                        "mode": "bus_metro",
                        "entry_station": ms,
                        "transfer_stop": tstop,
                        "walk_to_metro_m": walk_m,
                        "bus_dist_m": stop_min_bus_dist[sid],
                        "bus_route_ids": sorted(route_ids),
                        "live_buses": live_cnt,
                        "score": score,
                    }

        entry_options.extend(
            sorted(best_bus_entry_by_metro.values(), key=lambda x: -x["score"])[:8]
        )

        # 3. Pair entry options with target Metro stations via shortest_metro_path
        candidates: list[dict[str, Any]] = []
        seen_pairs: set[tuple[str, str, str]] = set()
        for entry in entry_options:
            e_st: MetroStationInfo = entry["entry_station"]
            t_stop: StopInfo = entry["transfer_stop"]
            for d_st_id, (exit_walk_m, ref_lat, ref_lon) in target_metros:
                if e_st.stop_id == d_st_id:
                    continue
                pair_key = (entry["mode"], e_st.stop_id, d_st_id)
                if pair_key in seen_pairs:
                    continue
                path = self.shortest_metro_path(e_st.stop_id, d_st_id)
                if path is None:
                    continue
                seen_pairs.add(pair_key)

                d_st = self.stations[d_st_id]
                entry_view = _station_to_view(e_st, t_stop.lat, t_stop.lon)
                exit_view = _station_to_view(d_st, ref_lat, ref_lon)

                bus_nums = list(
                    dict.fromkeys(
                        bus_index.routes[rid].display_number
                        for rid in entry["bus_route_ids"]
                        if rid in bus_index.routes
                    )
                )
                bus_min = round(entry["bus_dist_m"] / 300.0) if entry["bus_dist_m"] > 0 else 0
                total_est_min = (
                    path["total_minutes"]
                    + bus_min
                    + round((entry["walk_to_metro_m"] + exit_walk_m) / 70.0)
                )
                live_cnt = entry.get("live_buses", 0)
                rank_score = (
                    -total_est_min
                    + (10.0 if entry["mode"] == "walk_metro" else min(live_cnt, 5) * 2.5)
                    - len(path["legs"]) * 3.0
                )

                candidates.append(
                    {
                        "kind": entry["mode"],
                        "transfer_bus_stop": {
                            "stop_id": t_stop.stop_id,
                            "name": t_stop.name,
                            "lat": round(t_stop.lat, 6),
                            "lon": round(t_stop.lon, 6),
                        },
                        "bus_route_numbers": bus_nums[:5],
                        "bus_live_count": live_cnt,
                        "bus_distance_km": round(entry["bus_dist_m"] / 1000.0, 1),
                        "walk_to_metro_m": round(entry["walk_to_metro_m"]),
                        "walk_from_metro_m": round(exit_walk_m),
                        "entry_station": entry_view,
                        "exit_station": exit_view,
                        "metro_legs": path["legs"],
                        "metro_stops_count": path["stops_count"],
                        "metro_minutes": path["total_minutes"],
                        "total_estimated_minutes": max(3, total_est_min),
                        "_rank": rank_score,
                    }
                )

        candidates.sort(key=lambda c: -c["_rank"])
        for c in candidates:
            c.pop("_rank", None)
        return candidates[:limit]


def _read_pathways_accessibility(
    pathways_dir: Path | None,
    raw_stops: dict[str, tuple[str, float, float]],
) -> tuple[dict[str, tuple[bool, int]], dict[str, list[str]]]:
    """Map GTFS station stop_id -> (wheelchair_accessible, lift_count) and gate names."""
    if pathways_dir is None or not (pathways_dir / "stops.txt").is_file():
        return {}, {}
    parents: dict[str, tuple[str, float | None, float | None, bool]] = {}
    lifts_by_parent: dict[str, int] = defaultdict(int)
    gates_by_parent: dict[str, list[str]] = defaultdict(list)
    with (pathways_dir / "stops.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            loc_type = row.get("location_type", "").strip()
            sid = row.get("stop_id", "").strip()
            sname = row.get("stop_name", "").strip()
            wb = row.get("wheelchair_boarding", "").strip() == "1"
            if loc_type == "1" and sid:
                try:
                    lat = float(row["stop_lat"])
                    lon = float(row["stop_lon"])
                except ValueError:
                    lat = lon = None
                parents[sid] = (sname, lat, lon, wb)
            else:
                ps = row.get("parent_station", "").strip()
                if ps and "lift" in sname.lower():
                    lifts_by_parent[ps] += 1
                elif ps and "gate" in sname.lower():
                    gates_by_parent[ps].append(sname)

    gtfs_by_norm = {_norm_station_name(v[0]): k for k, v in raw_stops.items()}
    out: dict[str, tuple[bool, int]] = {}
    out_gates: dict[str, list[str]] = defaultdict(list)
    for psid, (pname, plat, plon, wb) in parents.items():
        lift_cnt = lifts_by_parent.get(psid, 0)
        target_sid = gtfs_by_norm.get(_norm_station_name(pname))
        if target_sid is None and plat is not None and plon is not None:
            cand = min(
                raw_stops.keys(),
                key=lambda sid: haversine_m(plat, plon, raw_stops[sid][1], raw_stops[sid][2]),
            )
            if haversine_m(plat, plon, raw_stops[cand][1], raw_stops[cand][2]) <= 450.0:
                target_sid = cand
        if target_sid is not None:
            prev_wb, prev_lifts = out.get(target_sid, (False, 0))
            out[target_sid] = (prev_wb or wb or lift_cnt > 0, max(prev_lifts, lift_cnt))
            out_gates[target_sid].extend(gates_by_parent.get(psid, []))
    return out, dict(out_gates)


def _gate_sort_key(gate: MetroGateInfo) -> tuple[int, str]:
    m = re.search(r"(\d+)", gate.gate_name)
    return (int(m.group(1)) if m else 999, gate.gate_name.lower())


def build_metro_index(
    gtfs_dir: Path,
    gates_xlsx_path: Path,
    pathways_dir: Path | None = None,
) -> MetroIndex:
    """Parse DMRC static GTFS, gate locations xlsx, and optional pathways into a MetroIndex."""
    routes_line: dict[str, str] = {}
    routes_short: dict[str, str] = {}
    with (gtfs_dir / "routes.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            rid = row["route_id"].strip()
            routes_line[rid] = _parse_line_key(row.get("route_long_name", ""))
            routes_short[rid] = row.get("route_short_name", "").strip()

    raw_stops: dict[str, tuple[str, float, float]] = {}
    with (gtfs_dir / "stops.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            sid = row["stop_id"].strip()
            raw_stops[sid] = (
                row["stop_name"].strip(),
                float(row["stop_lat"]),
                float(row["stop_lon"]),
            )

    trip_route: dict[str, str] = {}
    trip_service: dict[str, str] = {}
    trip_shape: dict[str, str] = {}
    route_shape_pick: dict[str, str] = {}
    with (gtfs_dir / "trips.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            tid = row["trip_id"].strip()
            rid = row["route_id"].strip()
            shp = row.get("shape_id", "").strip()
            trip_route[tid] = rid
            trip_service[tid] = row.get("service_id", "weekday").strip().lower()
            trip_shape[tid] = shp
            if rid not in route_shape_pick and shp:
                route_shape_pick[rid] = shp

    # Collect ordered stop_times per trip (including shape_dist_traveled for exact fare distance)
    trip_stops: dict[str, list[tuple[int, str, int | None, int | None, float | None]]] = defaultdict(list)
    with (gtfs_dir / "stop_times.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            tid = row["trip_id"].strip()
            sid = row["stop_id"].strip()
            if sid not in raw_stops or tid not in trip_route:
                continue
            seq = int(row["stop_sequence"])
            arr = _parse_gtfs_time_sec(row.get("arrival_time", ""))
            dep = _parse_gtfs_time_sec(row.get("departure_time", ""))
            dist_raw = row.get("shape_dist_traveled", "").strip()
            try:
                dist_val = float(dist_raw) if dist_raw else None
            except ValueError:
                dist_val = None
            trip_stops[tid].append((seq, sid, arr, dep, dist_val))

    station_line_keys: dict[str, set[str]] = defaultdict(set)
    edge_samples: dict[tuple[str, str, str], list[int]] = defaultdict(list)
    edge_dist_samples: dict[tuple[str, str, str], list[float]] = defaultdict(list)
    edge_headsign_counts: dict[tuple[str, str, str], dict[str, int]] = defaultdict(lambda: defaultdict(int))
    station_line_terminals: dict[tuple[str, str], set[str]] = defaultdict(set)
    station_line_times: dict[tuple[str, str, str], list[int]] = defaultdict(list)

    for tid, entries in trip_stops.items():
        entries.sort(key=lambda x: x[0])
        line_key = routes_line.get(trip_route[tid], "METRO")
        svc = trip_service.get(tid, "weekday")
        terminal_name = raw_stops[entries[-1][1]][0] if entries else ""
        for idx, (_, sid, arr, dep, dist_val) in enumerate(entries):
            station_line_keys[sid].add(line_key)
            t_sec = dep if dep is not None else arr
            if t_sec is not None:
                station_line_times[(sid, line_key, svc)].append(t_sec)
            if terminal_name and sid != entries[-1][1]:
                station_line_terminals[(sid, line_key)].add(terminal_name)
            if idx + 1 < len(entries):
                _, nxt_sid, nxt_arr, _, nxt_dist = entries[idx + 1]
                cur_dep = dep if dep is not None else arr
                dt = (
                    (nxt_arr - cur_dep)
                    if (nxt_arr is not None and cur_dep is not None and 30 <= nxt_arr - cur_dep <= 900)
                    else 120
                )
                edge_samples[(sid, nxt_sid, line_key)].append(dt)
                if terminal_name:
                    edge_headsign_counts[(sid, nxt_sid, line_key)][terminal_name] += 1
                if dist_val is not None and nxt_dist is not None and nxt_dist > dist_val:
                    edge_dist_samples[(sid, nxt_sid, line_key)].append((nxt_dist - dist_val) / 1000.0)

    adj: dict[str, list[tuple[str, str, int]]] = defaultdict(list)
    edge_distances: dict[tuple[str, str, str], float] = {}
    edge_headsigns: dict[tuple[str, str, str], str] = {}
    for (u, v, line_key), samples in edge_samples.items():
        adj[u].append((v, line_key, max(60, int(median(samples)))))
        d_samples = edge_dist_samples.get((u, v, line_key))
        if d_samples:
            edge_distances[(u, v, line_key)] = float(median(d_samples))
        else:
            edge_distances[(u, v, line_key)] = (
                haversine_m(raw_stops[u][1], raw_stops[u][2], raw_stops[v][1], raw_stops[v][2]) * 1.1 / 1000.0
            )
        hcounts = edge_headsign_counts.get((u, v, line_key))
        if hcounts:
            edge_headsigns[(u, v, line_key)] = max(hcounts.items(), key=lambda kv: kv[1])[0]

    # Add short walking transfers ONLY between distinct-line stations (e.g. Aqua/Blue, Rapid/Yellow)
    stop_items = list(raw_stops.items())
    for i, (sid_a, (_, lat_a, lon_a)) in enumerate(stop_items):
        lines_a = station_line_keys.get(sid_a, set())
        for sid_b, (_, lat_b, lon_b) in stop_items[i + 1 :]:
            lines_b = station_line_keys.get(sid_b, set())
            if lines_a & lines_b:
                continue
            d_m = haversine_m(lat_a, lon_a, lat_b, lon_b)
            if d_m <= _METRO_WALK_TRANSFER_M:
                walk_sec = max(120, int(round(d_m / 1.1)))
                adj[sid_a].append((sid_b, "WALK", walk_sec))
                adj[sid_b].append((sid_a, "WALK", walk_sec))
                edge_distances[(sid_a, sid_b, "WALK")] = d_m / 1000.0
                edge_distances[(sid_b, sid_a, "WALK")] = d_m / 1000.0

    # Explicit DMRC Skywalk transfer: Durgabai Deshmukh South Campus (Pink) <-> Dhaula Kuan (Airport)
    norm_to_sid = {_norm_station_name(v[0]): k for k, v in raw_stops.items()}
    sid_south_campus = norm_to_sid.get("durgabai deshmukh south campus")
    sid_dhaula_kuan = norm_to_sid.get("dhaula kuan")
    if sid_south_campus and sid_dhaula_kuan:
        existing_nbs = {nxt for nxt, _, _ in adj[sid_south_campus]}
        if sid_dhaula_kuan not in existing_nbs:
            d_m = haversine_m(
                raw_stops[sid_south_campus][1],
                raw_stops[sid_south_campus][2],
                raw_stops[sid_dhaula_kuan][1],
                raw_stops[sid_dhaula_kuan][2],
            )
            adj[sid_south_campus].append((sid_dhaula_kuan, "WALK", 600))
            adj[sid_dhaula_kuan].append((sid_south_campus, "WALK", 600))
            edge_distances[(sid_south_campus, sid_dhaula_kuan, "WALK")] = d_m / 1000.0
            edge_distances[(sid_dhaula_kuan, sid_south_campus, "WALK")] = d_m / 1000.0

    # Build deduplicated Metro line polylines for Map View
    raw_shapes: dict[str, list[tuple[int, float, float]]] = defaultdict(list)
    with (gtfs_dir / "shapes.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            raw_shapes[row["shape_id"].strip()].append(
                (
                    int(row["shape_pt_sequence"]),
                    float(row["shape_pt_lat"]),
                    float(row["shape_pt_lon"]),
                )
            )
    for pts in raw_shapes.values():
        pts.sort(key=lambda x: x[0])

    line_shapes: list[MetroShapeLine] = []
    seen_shape_ids: set[str] = set()
    ordered_rids = sorted(
        route_shape_pick.keys(),
        key=lambda rid: (1 if routes_short.get(rid, "").endswith("_R") else 0, rid),
    )
    seen_line_branches: set[tuple[str, str]] = set()
    for rid in ordered_rids:
        shp_id = route_shape_pick[rid]
        if shp_id in seen_shape_ids or shp_id not in raw_shapes:
            continue
        short_base = routes_short.get(rid, rid).removesuffix("_R")
        line_key = routes_line.get(rid, "METRO")
        if (line_key, short_base) in seen_line_branches:
            continue
        seen_line_branches.add((line_key, short_base))
        seen_shape_ids.add(shp_id)
        pts = [(lat, lon) for _, lat, lon in raw_shapes[shp_id]]
        info = _line_info(line_key)
        line_shapes.append(
            MetroShapeLine(
                line_key=line_key,
                name=info.name,
                color_hex=info.color_hex,
                points=_downsample_shape(pts),
            )
        )

    # Match xlsx station metadata + gates onto GTFS stations
    from difflib import SequenceMatcher

    xlsx_stations, gates_by_code = _read_gates_xlsx(gates_xlsx_path)
    gtfs_by_norm: dict[str, list[str]] = defaultdict(list)
    gtfs_norms: dict[str, str] = {}
    for sid, (sname, _, _) in raw_stops.items():
        n = _norm_station_name(sname)
        gtfs_by_norm[n].append(sid)
        gtfs_norms[sid] = n

    matched_meta: dict[str, dict[str, Any]] = {}
    matched_gates: dict[str, list[MetroGateInfo]] = defaultdict(list)
    for meta in xlsx_stations:
        norm = _norm_station_name(meta["name"])
        raw_code = meta["code"]
        base_code = _base_station_code(raw_code)
        code_gates = gates_by_code.get(raw_code) or gates_by_code.get(base_code) or []

        ref_lat, ref_lon = meta["lat"], meta["lon"]
        if (ref_lat is None or ref_lon is None) and code_gates:
            valid_g = [g for g in code_gates if g.lat != 0.0 and g.lon != 0.0]
            if valid_g:
                ref_lat = sum(g.lat for g in valid_g) / len(valid_g)
                ref_lon = sum(g.lon for g in valid_g) / len(valid_g)

        target_sid = None
        matched_by_name = False
        if norm in gtfs_by_norm:
            matched_by_name = True
            cands = gtfs_by_norm[norm]
            if ref_lat is not None and ref_lon is not None:
                target_sid = min(
                    cands,
                    key=lambda sid: haversine_m(ref_lat, ref_lon, raw_stops[sid][1], raw_stops[sid][2]),
                )
            else:
                target_sid = cands[0]
        else:
            if ref_lat is not None and ref_lon is not None:
                best_sid = min(
                    raw_stops.keys(),
                    key=lambda sid: haversine_m(ref_lat, ref_lon, raw_stops[sid][1], raw_stops[sid][2]),
                )
                if haversine_m(ref_lat, ref_lon, raw_stops[best_sid][1], raw_stops[best_sid][2]) <= 650.0:
                    target_sid = best_sid
            if target_sid is None:
                best_ratio, best_sid = 0.0, None
                for sid, gnorm in gtfs_norms.items():
                    r = SequenceMatcher(None, norm, gnorm).ratio()
                    if r > best_ratio:
                        best_ratio, best_sid = r, sid
                if best_sid is not None and best_ratio >= 0.78:
                    target_sid = best_sid
                    matched_by_name = True

        if target_sid is None:
            continue
        prev = matched_meta.get(target_sid)
        if prev is None:
            matched_meta[target_sid] = dict(meta)
        else:
            if meta["is_interchange"]:
                prev["is_interchange"] = True
            if meta.get("commercial_name") and not prev.get("commercial_name"):
                prev["commercial_name"] = meta["commercial_name"]

        st_lat, st_lon = raw_stops[target_sid][1], raw_stops[target_sid][2]
        for g in code_gates:
            if (g.lat == 0.0 and g.lon == 0.0) or (
                matched_by_name and haversine_m(st_lat, st_lon, g.lat, g.lon) > 2400.0
            ):
                matched_gates[target_sid].append(
                    MetroGateInfo(gate_name=g.gate_name, landmark=g.landmark, lat=st_lat, lon=st_lon)
                )
            elif haversine_m(st_lat, st_lon, g.lat, g.lon) <= 2400.0:
                matched_gates[target_sid].append(g)

    assigned_codes = {m["code"] for m in matched_meta.values()} | {
        _base_station_code(m["code"]) for m in matched_meta.values()
    }
    for code, glist in gates_by_code.items():
        if code in assigned_codes or _base_station_code(code) in assigned_codes or not glist:
            continue
        valid_g = [g for g in glist if g.lat != 0.0 and g.lon != 0.0]
        if not valid_g:
            continue
        avg_lat = sum(g.lat for g in valid_g) / len(valid_g)
        avg_lon = sum(g.lon for g in valid_g) / len(valid_g)
        nearest_sid = min(
            raw_stops.keys(),
            key=lambda sid: haversine_m(avg_lat, avg_lon, raw_stops[sid][1], raw_stops[sid][2]),
        )
        st_lat, st_lon = raw_stops[nearest_sid][1], raw_stops[nearest_sid][2]
        if haversine_m(avg_lat, avg_lon, st_lat, st_lon) <= 500.0:
            for g in glist:
                if g.lat == 0.0 and g.lon == 0.0:
                    matched_gates[nearest_sid].append(
                        MetroGateInfo(gate_name=g.gate_name, landmark=g.landmark, lat=st_lat, lon=st_lon)
                    )
                elif haversine_m(st_lat, st_lon, g.lat, g.lon) <= 650.0:
                    matched_gates[nearest_sid].append(g)

    accessibility_by_sid, pathway_gates_by_sid = _read_pathways_accessibility(pathways_dir, raw_stops)

    stations: dict[str, MetroStationInfo] = {}
    for sid, (sname, slat, slon) in raw_stops.items():
        lkeys = sorted(station_line_keys.get(sid, set()))
        lines = tuple(_line_info(lk) for lk in lkeys)
        meta = matched_meta.get(sid, {})
        dedup_gates: list[MetroGateInfo] = []
        seen_gate_names: set[str] = set()
        for g in matched_gates.get(sid, []):
            key = g.gate_name.lower()
            if key not in seen_gate_names:
                seen_gate_names.add(key)
                dedup_gates.append(g)

        if not dedup_gates and pathway_gates_by_sid.get(sid):
            for pg_name in sorted(set(pathway_gates_by_sid[sid])):
                dedup_gates.append(
                    MetroGateInfo(gate_name=pg_name, landmark="", lat=slat, lon=slon)
                )

        dedup_gates.sort(key=_gate_sort_key)

        commercial = str(meta.get("commercial_name", "")).strip()
        areas: list[str] = []
        seen_areas: set[str] = set()
        if commercial and commercial.lower() != sname.lower():
            c_clean = _clean_area_label(commercial)
            if c_clean:
                areas.append(c_clean)
                seen_areas.add(c_clean.lower())
        for g in dedup_gates:
            if not g.landmark:
                continue
            for chunk in re.split(r"[,/]", g.landmark):
                cl = _clean_area_label(chunk)
                if cl and len(cl) >= 3 and cl.lower() not in seen_areas:
                    seen_areas.add(cl.lower())
                    areas.append(cl)

        # Build per-line timings & directions
        timings_list: list[dict[str, Any]] = []
        line_dirs: list[dict[str, Any]] = []
        for ln in lines:
            wk_times = station_line_times.get((sid, ln.line_key, "weekday"), [])
            first_wk = min(wk_times) if wk_times else 6 * 3600
            last_wk = max(wk_times) if wk_times else 23 * 3600
            sat_times = station_line_times.get((sid, ln.line_key, "saturday"), [])
            first_sat = min(wk_times) if wk_times else (min(sat_times) if sat_times else first_wk)
            last_sat = max(last_wk, max(sat_times) if sat_times else last_wk)

            # Sunday & National Holidays: Phase III lines open ~07:00-08:00 AM, Phase I/II ~06:00 AM
            if ln.line_key == "ORANGE/AIRPORT":
                sun_first = max(first_wk, 5 * 3600)
            elif ln.line_key in _PHASE3_LATE_START_LINES:
                sun_first = max(first_wk, 8 * 3600)
            else:
                sun_first = max(first_wk, 6 * 3600)

            timings_list.append(
                {
                    "line_key": ln.line_key,
                    "line_name": ln.name,
                    "color_hex": ln.color_hex,
                    "weekday_first": _format_time_sec(first_wk),
                    "weekday_last": _format_time_sec(last_wk),
                    "saturday_first": _format_time_sec(first_sat),
                    "saturday_last": _format_time_sec(last_sat),
                    "sunday_holiday_first": _format_time_sec(sun_first),
                    "sunday_holiday_last": _format_time_sec(last_wk),
                    "sunday_is_estimated": True,
                }
            )
            terms = sorted(station_line_terminals.get((sid, ln.line_key), set()))
            line_dirs.append(
                {
                    "line_key": ln.line_key,
                    "line_name": ln.name,
                    "color_hex": ln.color_hex,
                    "terminals": terms,
                }
            )

        wb_ok, lift_cnt = accessibility_by_sid.get(sid, (False, 0))
        stations[sid] = MetroStationInfo(
            stop_id=sid,
            name=sname,
            lat=slat,
            lon=slon,
            lines=lines,
            station_code=str(meta.get("code", "")),
            station_type=str(meta.get("station_type", "")),
            is_interchange=bool(meta.get("is_interchange", len(lines) > 1)),
            gates=tuple(dedup_gates),
            wheelchair_accessible=wb_ok,
            lift_count=lift_cnt,
            commercial_name=commercial,
            nearby_areas=tuple(areas[:10]),
            timings=tuple(timings_list),
            line_directions=tuple(line_dirs),
        )

    schematic = build_schematic_layout(gtfs_dir, stations, _LINE_META)
    return MetroIndex(
        stations=stations,
        line_shapes=line_shapes,
        adj=dict(adj),
        edge_distances=edge_distances,
        edge_headsigns=edge_headsigns,
        schematic=schematic,
    )


def load_or_build_metro_index(
    gtfs_dir: Path,
    gates_xlsx_path: Path,
    cache_path: Path | None = None,
    pathways_dir: Path | None = None,
) -> MetroIndex | None:
    """Load cached MetroIndex if fresh, or build from DMRC GTFS, gates xlsx, and pathways."""
    if not gtfs_dir.is_dir() or not (gtfs_dir / "stops.txt").is_file():
        logger.info("Metro GTFS directory not found at %s; Metro features disabled.", gtfs_dir)
        return None

    source_mtime = max(
        (p.stat().st_mtime for p in (gtfs_dir / "stops.txt", gtfs_dir / "routes.txt", gates_xlsx_path) if p.exists()),
        default=0.0,
    )
    if cache_path and cache_path.is_file() and cache_path.stat().st_mtime >= source_mtime:
        try:
            with cache_path.open("rb") as f:
                payload = pickle.load(f)
            if isinstance(payload, tuple) and len(payload) == 2 and payload[0] == _METRO_CACHE_VERSION:
                return payload[1]
        except Exception as exc:
            logger.warning("Failed reading Metro cache (%s); rebuilding.", exc)

    idx = build_metro_index(gtfs_dir, gates_xlsx_path, pathways_dir=pathways_dir)
    if cache_path:
        try:
            cache_path.parent.mkdir(parents=True, exist_ok=True)
            with cache_path.open("wb") as f:
                pickle.dump((_METRO_CACHE_VERSION, idx), f, protocol=pickle.HIGHEST_PROTOCOL)
        except Exception as exc:
            logger.warning("Failed writing Metro cache (%s).", exc)
    return idx
