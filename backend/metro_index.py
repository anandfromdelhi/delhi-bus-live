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

logger = logging.getLogger(__name__)

_METRO_CACHE_VERSION = 2
_NCR_LAT_MIN, _NCR_LAT_MAX = 28.1, 29.0
_NCR_LON_MIN, _NCR_LON_MAX = 76.7, 77.7
_TRANSFER_PENALTY_SEC = 240
_WALK_INTERCHANGE_SEC = 180
_METRO_WALK_TRANSFER_M = 260.0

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
    return re.sub(r"\s+", " ", cleaned)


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
        if not code or not gate_name or lat is None or lon is None:
            continue
        gates_by_code[code].append(
            MetroGateInfo(gate_name=gate_name, landmark=landmark, lat=lat, lon=lon)
        )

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
    """In-memory index of DMRC Metro lines, stations, gates, and shortest-path routing."""

    def __init__(
        self,
        stations: dict[str, MetroStationInfo],
        line_shapes: list[MetroShapeLine],
        adj: dict[str, list[tuple[str, str, int]]],
    ) -> None:
        self.stations = stations
        self.line_shapes = line_shapes
        self.adj = adj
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

    def shortest_metro_path(
        self,
        from_station_id: str,
        to_station_id: str,
    ) -> dict[str, Any] | None:
        """Find fastest Metro route between two stations with realistic line-switch penalty."""
        if from_station_id == to_station_id:
            return None
        if from_station_id not in self.stations or to_station_id not in self.stations:
            return None

        # State: (cost_sec, current_station, current_line_key)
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
                penalty = (
                    _TRANSFER_PENALTY_SEC
                    if (cur_line and edge_line != cur_line)
                    else 0
                )
                ncost = cost + dt_sec + penalty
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
) -> dict[str, tuple[bool, int]]:
    """Map GTFS station stop_id -> (wheelchair_accessible, lift_count) from GTFS Pathways."""
    if pathways_dir is None or not (pathways_dir / "stops.txt").is_file():
        return {}
    parents: dict[str, tuple[str, float | None, float | None, bool]] = {}
    lifts_by_parent: dict[str, int] = defaultdict(int)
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

    gtfs_by_norm = {_norm_station_name(v[0]): k for k, v in raw_stops.items()}
    out: dict[str, tuple[bool, int]] = {}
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
    return out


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
    trip_shape: dict[str, str] = {}
    route_shape_pick: dict[str, str] = {}
    with (gtfs_dir / "trips.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            tid = row["trip_id"].strip()
            rid = row["route_id"].strip()
            shp = row.get("shape_id", "").strip()
            trip_route[tid] = rid
            trip_shape[tid] = shp
            if rid not in route_shape_pick and shp:
                route_shape_pick[rid] = shp

    # Collect ordered stop_times per trip
    trip_stops: dict[str, list[tuple[int, str, int | None, int | None]]] = defaultdict(list)
    with (gtfs_dir / "stop_times.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            tid = row["trip_id"].strip()
            sid = row["stop_id"].strip()
            if sid not in raw_stops or tid not in trip_route:
                continue
            seq = int(row["stop_sequence"])
            arr = _parse_gtfs_time_sec(row.get("arrival_time", ""))
            dep = _parse_gtfs_time_sec(row.get("departure_time", ""))
            trip_stops[tid].append((seq, sid, arr, dep))

    station_line_keys: dict[str, set[str]] = defaultdict(set)
    edge_samples: dict[tuple[str, str, str], list[int]] = defaultdict(list)
    for tid, entries in trip_stops.items():
        entries.sort(key=lambda x: x[0])
        line_key = routes_line.get(trip_route[tid], "METRO")
        for idx, (_, sid, _, _) in enumerate(entries):
            station_line_keys[sid].add(line_key)
            if idx + 1 < len(entries):
                _, nxt_sid, nxt_arr, _ = entries[idx + 1]
                cur_dep = entries[idx][3] if entries[idx][3] is not None else entries[idx][2]
                dt = (
                    (nxt_arr - cur_dep)
                    if (nxt_arr is not None and cur_dep is not None and 30 <= nxt_arr - cur_dep <= 900)
                    else 120
                )
                edge_samples[(sid, nxt_sid, line_key)].append(dt)

    adj: dict[str, list[tuple[str, str, int]]] = defaultdict(list)
    for (u, v, line_key), samples in edge_samples.items():
        adj[u].append((v, line_key, max(60, int(median(samples)))))

    # Add short walking transfers between nearby distinct Metro stop_ids (e.g. Aqua/Blue)
    stop_items = list(raw_stops.items())
    for i, (sid_a, (_, lat_a, lon_a)) in enumerate(stop_items):
        for sid_b, (_, lat_b, lon_b) in stop_items[i + 1 :]:
            if haversine_m(lat_a, lon_a, lat_b, lon_b) <= _METRO_WALK_TRANSFER_M:
                adj[sid_a].append((sid_b, "WALK", _WALK_INTERCHANGE_SEC))
                adj[sid_b].append((sid_a, "WALK", _WALK_INTERCHANGE_SEC))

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
    # Prefer forward (_R absent) shapes first, then any remaining distinct branch shapes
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
        ref_lat, ref_lon = meta["lat"], meta["lon"]
        if (ref_lat is None or ref_lon is None) and gates_by_code.get(meta["code"]):
            glist = gates_by_code[meta["code"]]
            ref_lat = sum(g.lat for g in glist) / len(glist)
            ref_lon = sum(g.lon for g in glist) / len(glist)

        target_sid = None
        if norm in gtfs_by_norm:
            cands = gtfs_by_norm[norm]
            if ref_lat is not None and ref_lon is not None:
                target_sid = min(
                    cands,
                    key=lambda sid: haversine_m(ref_lat, ref_lon, raw_stops[sid][1], raw_stops[sid][2]),
                )
            else:
                target_sid = cands[0]
        else:
            # Prefer closest station within 650m, or strong name similarity (>= 0.80)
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
                if best_sid is not None and best_ratio >= 0.80:
                    target_sid = best_sid

        if target_sid is None:
            continue
        prev = matched_meta.get(target_sid)
        if prev is None:
            matched_meta[target_sid] = dict(meta)
        elif meta["is_interchange"]:
            prev["is_interchange"] = True

        st_lat, st_lon = raw_stops[target_sid][1], raw_stops[target_sid][2]
        for g in gates_by_code.get(meta["code"], []):
            if haversine_m(st_lat, st_lon, g.lat, g.lon) <= 1500.0:
                matched_gates[target_sid].append(g)

    assigned_codes = {m["code"] for m in matched_meta.values()}
    for code, glist in gates_by_code.items():
        if code in assigned_codes or not glist:
            continue
        avg_lat = sum(g.lat for g in glist) / len(glist)
        avg_lon = sum(g.lon for g in glist) / len(glist)
        nearest_sid = min(
            raw_stops.keys(),
            key=lambda sid: haversine_m(avg_lat, avg_lon, raw_stops[sid][1], raw_stops[sid][2]),
        )
        st_lat, st_lon = raw_stops[nearest_sid][1], raw_stops[nearest_sid][2]
        if haversine_m(avg_lat, avg_lon, st_lat, st_lon) <= 450.0:
            for g in glist:
                if haversine_m(st_lat, st_lon, g.lat, g.lon) <= 600.0:
                    matched_gates[nearest_sid].append(g)

    accessibility_by_sid = _read_pathways_accessibility(pathways_dir, raw_stops)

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
        )

    return MetroIndex(stations=stations, line_shapes=line_shapes, adj=dict(adj))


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
