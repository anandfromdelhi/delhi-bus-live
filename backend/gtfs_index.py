"""Static GTFS parser, spatial stop lookup, and route-pattern index."""

from array import array
from collections import Counter, defaultdict
import csv
from dataclasses import dataclass
import io
import pickle
import re
from pathlib import Path
from typing import Sequence
import zipfile

from backend.geo import approx_dist_m, haversine_m, project_point_to_polyline

_DIR_SUFFIX_RE = re.compile(r"(?:UP|DOWN)$", re.IGNORECASE)


@dataclass(frozen=True)
class StopInfo:
    stop_id: str
    stop_code: str
    name: str
    lat: float
    lon: float
    towards_label: str = ""


@dataclass(frozen=True)
class RouteInfo:
    route_id: str
    agency_id: str
    gtfs_name: str
    display_number: str
    desc: str
    headsign: str


@dataclass(frozen=True)
class ShapePolyline:
    shape_id: str
    lats: Sequence[float]
    lons: Sequence[float]
    cum_dist_m: Sequence[float]
    total_length_m: float


@dataclass(frozen=True)
class RoutePattern:
    route_id: str
    shape_id: str
    stop_ids: tuple[str, ...]
    stop_dists_m: tuple[float, ...]
    stop_index: dict[str, int]


class GtfsIndex:
    """In-memory index over Delhi static GTFS optimized for corridor queries."""

    def __init__(
        self,
        stops: dict[str, StopInfo],
        routes: dict[str, RouteInfo],
        shapes: dict[str, ShapePolyline],
        patterns: dict[str, RoutePattern],
        stop_to_routes: dict[str, list[tuple[str, int]]],
    ) -> None:
        self.stops = stops
        self.routes = routes
        self.shapes = shapes
        self.patterns = patterns
        self.stop_to_routes = stop_to_routes
        self._stop_list = list(stops.values())
        self._stops_by_lower_name: dict[str, list[StopInfo]] = defaultdict(list)
        for s in self._stop_list:
            self._stops_by_lower_name[s.name.strip().lower()].append(s)

    def search_stops(self, query: str, limit: int = 20) -> list[StopInfo]:
        """Search physical stops by case-insensitive token match."""
        q = query.strip().lower()
        if not q:
            return []
        tokens = [t for t in q.split() if t]
        exact: list[StopInfo] = []
        prefix: list[StopInfo] = []
        contains: list[StopInfo] = []

        for s in self._stop_list:
            name_l = s.name.lower()
            if name_l == q:
                exact.append(s)
            elif name_l.startswith(q):
                prefix.append(s)
            elif all(tok in name_l for tok in tokens):
                contains.append(s)

        results = exact + prefix + contains
        return results[:limit]

    def resolve_destination_stop_ids(self, dest_query: str) -> set[str]:
        """Resolve a destination query into all matching physical stop_ids.

        If exact/prefix matches exist for a stop name (e.g., 'Kashmere Gate' or 'Nehru Place'),
        groups all opposite-side / terminal variants containing those tokens.
        """
        q = dest_query.strip().lower()
        if not q:
            return set()
        if q in self._stops_by_lower_name:
            # Include exact matches plus any same-cluster stops whose name contains the full query
            ids = {s.stop_id for s in self._stops_by_lower_name[q]}
            for s in self._stop_list:
                if q in s.name.lower():
                    ids.add(s.stop_id)
            return ids
        tokens = [t for t in q.split() if t]
        return {
            s.stop_id
            for s in self._stop_list
            if all(tok in s.name.lower() for tok in tokens)
        }

    def nearby_stops(
        self, lat: float, lon: float, radius_m: float = 500.0, limit: int = 12
    ) -> list[tuple[StopInfo, float]]:
        """Return stops within radius_m sorted nearest-first with distance in meters."""
        # Fast bounding-box prefilter (~0.009 deg ~ 1 km)
        lat_margin = (radius_m / 111_000.0) * 1.2
        lon_margin = (radius_m / 95_000.0) * 1.2
        candidates: list[tuple[StopInfo, float]] = []
        for s in self._stop_list:
            if abs(s.lat - lat) > lat_margin or abs(s.lon - lon) > lon_margin:
                continue
            d = haversine_m(lat, lon, s.lat, s.lon)
            if d <= radius_m:
                candidates.append((s, d))
        candidates.sort(key=lambda item: item[1])
        return candidates[:limit]

    def find_matching_routes(
        self, origin_stop_id: str, dest_stop_ids: set[str]
    ) -> list[tuple[RoutePattern, int, int]]:
        """Return (pattern, origin_idx, dest_idx) where origin precedes destination."""
        matches: list[tuple[RoutePattern, int, int]] = []
        for route_id, origin_idx in self.stop_to_routes.get(origin_stop_id, []):
            pattern = self.patterns.get(route_id)
            if pattern is None:
                continue
            best_dest_idx: int | None = None
            for did in dest_stop_ids:
                d_idx = pattern.stop_index.get(did)
                if d_idx is not None and d_idx > origin_idx:
                    if best_dest_idx is None or d_idx < best_dest_idx:
                        best_dest_idx = d_idx
            if best_dest_idx is not None:
                matches.append((pattern, origin_idx, best_dest_idx))
        return matches


def _clean_route_number(gtfs_name: str) -> str:
    cleaned = _DIR_SUFFIX_RE.sub("", gtfs_name.strip())
    return cleaned or gtfs_name.strip()


def _project_stops_monotonically(
    stop_ids: list[str],
    stops: dict[str, StopInfo],
    shape: ShapePolyline | None,
) -> tuple[float, ...]:
    """Compute cumulative distance along the route shape for each stop in sequence."""
    if not stop_ids:
        return ()

    if shape is None or len(shape.lats) < 2:
        dists = [0.0]
        for i in range(1, len(stop_ids)):
            prev = stops.get(stop_ids[i - 1])
            curr = stops.get(stop_ids[i])
            step = approx_dist_m(prev.lat, prev.lon, curr.lat, curr.lon) if prev and curr else 0.0
            dists.append(dists[-1] + step)
        return tuple(dists)

    dists: list[float] = []
    prev_dist = 0.0
    for sid in stop_ids:
        s = stops.get(sid)
        if s is None:
            dists.append(prev_dist)
            continue
        along_m, _ = project_point_to_polyline(
            s.lat, s.lon, shape.lats, shape.lons, shape.cum_dist_m
        )
        # Enforce non-decreasing stop distances along a single trip
        if along_m < prev_dist:
            along_m = prev_dist
        dists.append(along_m)
        prev_dist = along_m
    return tuple(dists)


def build_gtfs_index(zip_path: Path) -> GtfsIndex:
    """Parse static GTFS zip into a fast GtfsIndex."""
    with zipfile.ZipFile(zip_path) as z:
        # 1. Stops
        raw_stops: dict[str, StopInfo] = {}
        with z.open("stops.txt") as f:
            for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                sid = row["stop_id"].strip()
                raw_stops[sid] = StopInfo(
                    stop_id=sid,
                    stop_code=row.get("stop_code", "").strip(),
                    name=row["stop_name"].strip(),
                    lat=float(row["stop_lat"]),
                    lon=float(row["stop_lon"]),
                )

        # 2. Shapes
        shape_pts: dict[str, list[tuple[int, float, float, float | None]]] = defaultdict(list)
        if "shapes.txt" in z.namelist():
            with z.open("shapes.txt") as f:
                for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                    shid = row["shape_id"].strip()
                    seq = int(row["shape_pt_sequence"])
                    lat = float(row["shape_pt_lat"])
                    lon = float(row["shape_pt_lon"])
                    dist_raw = row.get("shape_dist_traveled", "").strip()
                    dist_m = float(dist_raw) if dist_raw else None
                    shape_pts[shid].append((seq, lat, lon, dist_m))

        shapes: dict[str, ShapePolyline] = {}
        for shid, pts in shape_pts.items():
            pts.sort(key=lambda p: p[0])
            lats = array("d", (p[1] for p in pts))
            lons = array("d", (p[2] for p in pts))
            has_valid_dist = all(p[3] is not None for p in pts) and (pts[-1][3] or 0.0) > 0.0
            if has_valid_dist:
                cum_arr = array("d")
                prev_d = 0.0
                for _, _, _, d in pts:
                    val = float(d) if d is not None else prev_d
                    if val < prev_d:
                        val = prev_d
                    cum_arr.append(val)
                    prev_d = val
            else:
                cum_arr = array("d", [0.0])
                for i in range(1, len(pts)):
                    cum_arr.append(
                        cum_arr[-1] + approx_dist_m(lats[i - 1], lons[i - 1], lats[i], lons[i])
                    )
            shapes[shid] = ShapePolyline(
                shape_id=shid,
                lats=lats,
                lons=lons,
                cum_dist_m=cum_arr,
                total_length_m=cum_arr[-1] if cum_arr else 0.0,
            )

        # 3. Trips: pick 1 representative trip_id per (route_id, shape_id) + headsign
        route_shape_counts: dict[str, Counter[str]] = defaultdict(Counter)
        rep_trip_for_route_shape: dict[tuple[str, str], str] = {}
        route_headsigns: dict[str, Counter[str]] = defaultdict(Counter)

        with z.open("trips.txt") as f:
            for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                rid = row["route_id"].strip()
                shid = row.get("shape_id", "").strip()
                tid = row["trip_id"].strip()
                hs = row.get("trip_headsign", "").strip()
                route_shape_counts[rid][shid] += 1
                if (rid, shid) not in rep_trip_for_route_shape:
                    rep_trip_for_route_shape[(rid, shid)] = tid
                if hs:
                    route_headsigns[rid][hs] += 1

        rep_trip_to_key = {tid: key for key, tid in rep_trip_for_route_shape.items()}

        # 4. Stream stop_times.txt ONLY for representative trips
        rep_stop_seqs: dict[tuple[str, str], list[tuple[int, str]]] = defaultdict(list)
        with z.open("stop_times.txt") as f:
            for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                tid = row["trip_id"].strip()
                key = rep_trip_to_key.get(tid)
                if key is not None:
                    rep_stop_seqs[key].append((int(row["stop_sequence"]), row["stop_id"].strip()))

        # 5. Routes
        routes: dict[str, RouteInfo] = {}
        with z.open("routes.txt") as f:
            for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                rid = row["route_id"].strip()
                gtfs_name = (row.get("route_short_name") or row.get("route_long_name") or rid).strip()
                top_hs = ""
                if route_headsigns.get(rid):
                    top_hs = route_headsigns[rid].most_common(1)[0][0]
                routes[rid] = RouteInfo(
                    route_id=rid,
                    agency_id=row.get("agency_id", "").strip(),
                    gtfs_name=gtfs_name,
                    display_number=_clean_route_number(gtfs_name),
                    desc=row.get("route_desc", "").strip(),
                    headsign=top_hs,
                )

    # 6. Pick canonical pattern per route_id (longest stop sequence, tie-broken by trip count)
    patterns: dict[str, RoutePattern] = {}
    stop_to_routes: dict[str, list[tuple[str, int]]] = defaultdict(list)
    stop_downstream_counter: dict[str, Counter[str]] = defaultdict(Counter)

    for rid, shape_counter in route_shape_counts.items():
        best_choice: tuple[int, int, str, list[str]] | None = None
        for shid, trip_cnt in shape_counter.items():
            seq = rep_stop_seqs.get((rid, shid))
            if not seq:
                continue
            seq.sort(key=lambda x: x[0])
            stop_ids = [sid for _, sid in seq if sid in raw_stops]
            if len(stop_ids) < 2:
                continue
            score = (len(stop_ids), trip_cnt)
            if best_choice is None or score > (best_choice[0], best_choice[1]):
                best_choice = (len(stop_ids), trip_cnt, shid, stop_ids)

        if best_choice is None:
            continue

        _, _, best_shid, stop_ids = best_choice
        shape = shapes.get(best_shid)
        stop_dists = _project_stops_monotonically(stop_ids, raw_stops, shape)
        stop_index: dict[str, int] = {}
        for idx, sid in enumerate(stop_ids):
            if sid not in stop_index:
                stop_index[sid] = idx
            stop_to_routes[sid].append((rid, idx))

        patterns[rid] = RoutePattern(
            route_id=rid,
            shape_id=best_shid,
            stop_ids=tuple(stop_ids),
            stop_dists_m=stop_dists,
            stop_index=stop_index,
        )

        # Accumulate "Towards ..." labels from next stops/terminal
        terminal_name = raw_stops[stop_ids[-1]].name if stop_ids[-1] in raw_stops else ""
        for idx, sid in enumerate(stop_ids[:-1]):
            next_name = raw_stops[stop_ids[min(idx + 2, len(stop_ids) - 1)]].name
            label_target = terminal_name or next_name
            if label_target and label_target != raw_stops[sid].name:
                stop_downstream_counter[sid][label_target] += 1

    # 7. Enrich StopInfo with human-readable "Towards ..." labels
    stops: dict[str, StopInfo] = {}
    for sid, s in raw_stops.items():
        top_targets = [name for name, _ in stop_downstream_counter[sid].most_common(2)]
        towards = f"Towards {' / '.join(top_targets)}" if top_targets else ""
        stops[sid] = StopInfo(
            stop_id=s.stop_id,
            stop_code=s.stop_code,
            name=s.name,
            lat=s.lat,
            lon=s.lon,
            towards_label=towards,
        )

    used_shapes = {
        pat.shape_id: shapes[pat.shape_id]
        for pat in patterns.values()
        if pat.shape_id in shapes
    }

    return GtfsIndex(
        stops=stops,
        routes=routes,
        shapes=used_shapes,
        patterns=patterns,
        stop_to_routes=dict(stop_to_routes),
    )


_CACHE_FORMAT_VERSION = 2


def load_or_build_gtfs_index(zip_path: Path, cache_path: Path) -> GtfsIndex:
    """Load cached GtfsIndex if fresh relative to zip_path, else rebuild and cache."""
    stat = zip_path.stat()
    sig = (stat.st_mtime_ns, stat.st_size)

    if cache_path.exists():
        try:
            with cache_path.open("rb") as f:
                payload = pickle.load(f)
            if payload.get("version") == _CACHE_FORMAT_VERSION and payload.get("sig") == sig:
                return payload["index"]
        except Exception:
            pass

    index = build_gtfs_index(zip_path)
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    with cache_path.open("wb") as f:
        pickle.dump(
            {"version": _CACHE_FORMAT_VERSION, "sig": sig, "index": index},
            f,
            protocol=pickle.HIGHEST_PROTOCOL,
        )
    return index
