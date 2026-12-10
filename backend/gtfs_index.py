"""Static GTFS parser, spatial stop lookup, and route-pattern index."""

from array import array
from collections import Counter, defaultdict
import csv
from dataclasses import dataclass
from difflib import SequenceMatcher
import gc
import hashlib
import io
import logging
import math
import pickle
import re
from pathlib import Path
from statistics import median
from typing import Callable, Sequence, TypeVar
import zipfile

from backend.geo import (
    approx_dist_m,
    bearing_deg,
    bearing_to_cardinal,
    haversine_m,
    interpolate_shape_point,
    project_point_to_polyline,
)

logger = logging.getLogger(__name__)

_DIR_SUFFIX_RE = re.compile(r"(?:UP|DOWN)$", re.IGNORECASE)
_PAREN_RE = re.compile(r"\([^)]*\)")
_WS_RE = re.compile(r"\s+")
_PUNCT_RE = re.compile(r"[/,\-().]+")
_DIGIT_RE = re.compile(r"\d+")
_ALPHA_NUM_SPLIT_RE = re.compile(r"(?<=[a-z])(?=\d)|(?<=\d)(?=[a-z])")
_CARDINAL_ORDER = {"N": 0, "E": 1, "S": 2, "W": 3}
_T = TypeVar("_T")
_GENERIC_STOP_TOKENS = frozenset(
    {
        "road", "marg", "gate", "stop", "stand", "bus", "depot", "metro",
        "station", "sector", "sec", "block", "phase", "chowk", "more", "mod",
        "crossing", "terminal", "ext", "extension", "opp", "near", "gt", "orr",
    }
)


def _meaningful_stop_tokens(name: str) -> set[str]:
    cleaned = _PAREN_RE.sub("", name.lower()).replace("/", " ").replace("-", " ")
    tokens = [t for t in _WS_RE.sub(" ", cleaned).strip().split() if len(t) >= 3]
    meaningful = {t for t in tokens if t not in _GENERIC_STOP_TOKENS}
    return meaningful or set(tokens)


def _canon_stop_tokens(name: str) -> tuple[str, ...]:
    cleaned = _PUNCT_RE.sub(" ", name.lower())
    cleaned = _ALPHA_NUM_SPLIT_RE.sub(" ", cleaned)
    tokens = [t for t in cleaned.split() if t and t != "and"]
    return tuple(sorted(set(tokens)))


def are_similar_stop_names(name_a: str, name_b: str) -> bool:
    """Return True if two stop names represent the same physical stop / junction."""
    a_l = _WS_RE.sub(" ", name_a.strip().lower())
    b_l = _WS_RE.sub(" ", name_b.strip().lower())
    if a_l == b_l:
        return True
    # Different sector / gate / block numbers must never be grouped together
    if sorted(set(_DIGIT_RE.findall(a_l))) != sorted(set(_DIGIT_RE.findall(b_l))):
        return False
    toks_a = _canon_stop_tokens(a_l)
    toks_b = _canon_stop_tokens(b_l)
    if not toks_a or not toks_b:
        return False
    if toks_a == toks_b:
        return True
    if abs(len(toks_a) - len(toks_b)) > 1:
        return False
    if SequenceMatcher(None, " ".join(toks_a), " ".join(toks_b)).ratio() >= 0.84:
        return True
    short, long = (toks_a, toks_b) if len(toks_a) <= len(toks_b) else (toks_b, toks_a)
    used: set[int] = set()
    for t in short:
        best_j, best_r = -1, 0.0
        for j, u in enumerate(long):
            if j in used:
                continue
            r = 1.0 if t == u else SequenceMatcher(None, t, u).ratio()
            if r > best_r:
                best_r, best_j = r, j
        if best_r < 0.78:
            return False
        used.add(best_j)
    return True


def stops_same_road_group(a: "StopInfo", b: "StopInfo", max_dist_m: float = 600.0) -> bool:
    """Return True if stops a and b are nearby opposite-side / same-junction siblings."""
    if a.stop_id == b.stop_id:
        return True
    if approx_dist_m(a.lat, a.lon, b.lat, b.lon) > max_dist_m:
        return False
    return are_similar_stop_names(a.name, b.name)


def _group_adjacent_stops(
    items: Sequence[_T],
    get_stop: Callable[[_T], "StopInfo"],
    sort_cardinal: bool = True,
) -> list[_T]:
    """Pull nearby opposite-side / similar-name stops into contiguous groups."""
    grouped: list[_T] = []
    used: set[int] = set()
    for i, item in enumerate(items):
        if i in used:
            continue
        anchor = get_stop(item)
        grp: list[_T] = [item]
        used.add(i)
        for j in range(i + 1, len(items)):
            if j in used:
                continue
            cand = get_stop(items[j])
            if stops_same_road_group(anchor, cand):
                grp.append(items[j])
                used.add(j)
        if sort_cardinal and len(grp) > 1:
            grp.sort(
                key=lambda x: (
                    _CARDINAL_ORDER.get(get_stop(x).road_dir, 4),
                    get_stop(x).name.lower(),
                    get_stop(x).stop_id,
                )
            )
        grouped.extend(grp)
    return grouped


@dataclass(frozen=True)
class StopInfo:
    stop_id: str
    stop_code: str
    name: str
    lat: float
    lon: float
    towards_label: str = ""
    bearing_deg: float | None = None
    road_dir: str = ""


@dataclass(frozen=True)
class RouteInfo:
    route_id: str
    agency_id: str
    gtfs_name: str
    display_number: str
    desc: str
    headsign: str


@dataclass(frozen=True)
class RouteScheduleInfo:
    first_bus_time: str
    last_bus_time: str
    avg_headway_min: int | None
    trip_count: int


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
        route_variants: dict[str, list[RoutePattern]] | None = None,
        pattern_by_route_shape: dict[tuple[str, str], RoutePattern] | None = None,
        stop_to_variants: dict[str, list[tuple[str, str, int]]] | None = None,
        trip_to_shape: dict[str, str] | None = None,
        route_schedules: dict[str, RouteScheduleInfo] | None = None,
    ) -> None:
        self.stops = stops
        self.routes = routes
        self.shapes = shapes
        self.patterns = patterns
        self.stop_to_routes = stop_to_routes
        self.route_variants = route_variants or {rid: [pat] for rid, pat in patterns.items()}
        self.pattern_by_route_shape = pattern_by_route_shape or {
            (pat.route_id, pat.shape_id): pat for pat in patterns.values()
        }
        if stop_to_variants is not None:
            self.stop_to_variants = stop_to_variants
        else:
            self.stop_to_variants = {
                sid: [
                    (rid, patterns[rid].shape_id, idx)
                    for rid, idx in entries
                    if rid in patterns
                ]
                for sid, entries in stop_to_routes.items()
            }
        self.trip_to_shape = trip_to_shape or {}
        self.route_schedules = route_schedules or {}
        self._stop_list = list(stops.values())
        self._stops_by_lower_name: dict[str, list[StopInfo]] = defaultdict(list)
        for s in self._stop_list:
            self._stops_by_lower_name[s.name.strip().lower()].append(s)

    def search_routes(self, query: str, limit: int = 30) -> list[RouteInfo]:
        """Search routes by route number / name (exact, prefix, then substring)."""
        q = query.strip().lower()
        if not q:
            return []
        exact: list[RouteInfo] = []
        prefix: list[RouteInfo] = []
        contains: list[RouteInfo] = []
        for rid, route in self.routes.items():
            if rid not in self.patterns:
                continue
            num_l = route.display_number.lower()
            gtfs_l = route.gtfs_name.lower()
            if num_l == q or gtfs_l == q:
                exact.append(route)
            elif num_l.startswith(q) or gtfs_l.startswith(q):
                prefix.append(route)
            elif q in num_l or q in gtfs_l:
                contains.append(route)
        key_fn = lambda r: (len(r.display_number), r.display_number, r.route_id)
        exact.sort(key=key_fn)
        prefix.sort(key=key_fn)
        contains.sort(key=key_fn)
        return (exact + prefix + contains)[:limit]

    def find_reverse_route_id(self, route_id: str) -> str | None:
        """Find the opposite-direction route_id for the same bus route number."""
        cur = self.routes.get(route_id)
        if cur is None:
            return None
        cands = [
            rid
            for rid, r in self.routes.items()
            if rid != route_id
            and rid in self.patterns
            and r.display_number.lower() == cur.display_number.lower()
        ]
        if not cands:
            return None
        cur_pat = self.patterns.get(route_id)
        if cur_pat and len(cur_pat.stop_ids) >= 2:
            cur_end = cur_pat.stop_ids[-1]
            cur_start = cur_pat.stop_ids[0]
            best = max(
                cands,
                key=lambda rid: (
                    1 if self.patterns[rid].stop_ids[0] == cur_end else 0,
                    1 if self.patterns[rid].stop_ids[-1] == cur_start else 0,
                    len(self.patterns[rid].stop_ids),
                ),
            )
            return best
        return cands[0]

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

        candidates = (exact + prefix + contains)[: max(limit * 3, 80)]
        grouped = _group_adjacent_stops(candidates, lambda s: s, sort_cardinal=True)
        return grouped[:limit]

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
        grouped = _group_adjacent_stops(
            candidates[: max(limit * 2, 30)],
            lambda item: item[0],
            sort_cardinal=False,
        )
        return grouped[:limit]

    def find_matching_routes(
        self, origin_stop_id: str, dest_stop_ids: set[str]
    ) -> list[tuple[RoutePattern, int, int]]:
        """Return (pattern, origin_idx, dest_idx) where origin precedes destination."""
        matches: list[tuple[RoutePattern, int, int]] = []
        seen_routes: set[str] = set()
        for route_id, shape_id, origin_idx in self.stop_to_variants.get(origin_stop_id, []):
            if route_id in seen_routes:
                continue
            pattern = self.pattern_by_route_shape.get((route_id, shape_id))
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
                seen_routes.add(route_id)
        return matches

    def _stop_direction_sets(self, stop_id: str) -> tuple[set[str], set[str]]:
        down: set[str] = set()
        up: set[str] = set()
        for route_id, shape_id, o_idx in self.stop_to_variants.get(stop_id, []):
            pat = self.pattern_by_route_shape.get((route_id, shape_id))
            if pat is None:
                continue
            down.update(pat.stop_ids[o_idx + 1 :])
            up.update(pat.stop_ids[:o_idx])
        return down, up

    def get_same_direction_origin_ids(
        self, origin_stop_id: str, max_dist_m: float = 220.0
    ) -> list[str]:
        """Return origin_stop_id plus nearby same-direction sibling bays at the same junction."""
        origin = self.stops.get(origin_stop_id)
        if origin is None:
            return []
        result = [origin_stop_id]
        base_down, base_up = self._stop_direction_sets(origin_stop_id)
        if not base_down:
            return result

        orig_tokens = _meaningful_stop_tokens(origin.name)
        is_terminal = len(base_up) <= 3
        for cand, dist_m in self.nearby_stops(origin.lat, origin.lon, radius_m=max_dist_m, limit=15):
            if cand.stop_id == origin_stop_id:
                continue
            cand_tokens = _meaningful_stop_tokens(cand.name)
            if dist_m > 100.0 and not (orig_tokens & cand_tokens):
                continue
            cand_down, _ = self._stop_direction_sets(cand.stop_id)
            if not cand_down:
                continue
            down_overlap = len(base_down & cand_down)
            down_vs_up = len(base_up & cand_down)
            if is_terminal:
                if down_overlap >= 8 and down_overlap >= down_vs_up:
                    result.append(cand.stop_id)
            elif down_overlap >= 5 and down_overlap > down_vs_up:
                result.append(cand.stop_id)
        return result

    def get_reachable_stops(
        self, origin_stop_id: str, query: str = "", limit: int = 40
    ) -> list[tuple[StopInfo, int, float]]:
        """Return downstream stops on the journey's side of the road as (StopInfo, route_count, min_dist_m)."""
        origin_ids = self.get_same_direction_origin_ids(origin_stop_id)
        if not origin_ids:
            return []
        origin_id_set = set(origin_ids)
        stop_routes: dict[str, set[str]] = defaultdict(set)
        min_dist_by_stop: dict[str, float] = {}

        for oid in origin_ids:
            for route_id, shape_id, o_idx in self.stop_to_variants.get(oid, []):
                pat = self.pattern_by_route_shape.get((route_id, shape_id))
                if pat is None:
                    continue
                origin_dist_m = pat.stop_dists_m[o_idx]
                for i in range(o_idx + 1, len(pat.stop_ids)):
                    sid = pat.stop_ids[i]
                    if sid in origin_id_set:
                        continue
                    dist_m = max(0.0, pat.stop_dists_m[i] - origin_dist_m)
                    if dist_m < 30.0:
                        continue
                    stop_routes[sid].add(route_id)
                    if sid not in min_dist_by_stop or dist_m < min_dist_by_stop[sid]:
                        min_dist_by_stop[sid] = dist_m

        q = query.strip().lower()
        tokens = [t for t in q.split() if t] if q else []

        if not q:
            items = [
                (self.stops[sid], len(rids), min_dist_by_stop[sid])
                for sid, rids in stop_routes.items()
                if sid in self.stops
            ]
            items.sort(key=lambda item: (item[2], -item[1], item[0].name))
            grouped = _group_adjacent_stops(
                items[: max(limit * 2, 120)],
                lambda item: item[0],
                sort_cardinal=True,
            )
            return grouped[:limit]

        exact: list[tuple[StopInfo, int, float]] = []
        prefix: list[tuple[StopInfo, int, float]] = []
        contains: list[tuple[StopInfo, int, float]] = []
        for sid, rids in stop_routes.items():
            stop = self.stops.get(sid)
            if stop is None:
                continue
            name_l = stop.name.lower()
            entry = (stop, len(rids), min_dist_by_stop[sid])
            if name_l == q:
                exact.append(entry)
            elif name_l.startswith(q):
                prefix.append(entry)
            elif all(tok in name_l for tok in tokens):
                contains.append(entry)

        key_fn = lambda item: (-item[1], item[2], item[0].name)
        exact.sort(key=key_fn)
        prefix.sort(key=key_fn)
        contains.sort(key=key_fn)
        candidates = (exact + prefix + contains)[: max(limit * 3, 80)]
        grouped = _group_adjacent_stops(candidates, lambda item: item[0], sort_cardinal=True)
        return grouped[:limit]

    def find_interchange_candidates(
        self,
        origin_stop_id: str,
        dest_stop_ids: set[str],
        limit: int = 8,
    ) -> list[dict]:
        """Find major intermediate stops connecting origin_stop_id to dest_stop_ids in 1 transfer."""
        origin = self.stops.get(origin_stop_id)
        if origin is None or not dest_stop_ids:
            return []

        origin_ids = self.get_same_direction_origin_ids(origin_stop_id) or [origin_stop_id]
        origin_id_set = set(origin_ids)

        # Direct routes already serving origin -> dest (to prefer interchanges that add options)
        direct_route_ids: set[str] = set()
        for oid in origin_ids:
            for pat, _, _ in self.find_matching_routes(oid, dest_stop_ids):
                direct_route_ids.add(pat.route_id)

        # Leg 1: stops reachable downstream from origin
        leg1_routes: dict[str, set[str]] = defaultdict(set)
        leg1_min_dist: dict[str, float] = {}
        for oid in origin_ids:
            for route_id, shape_id, o_idx in self.stop_to_variants.get(oid, []):
                pat = self.pattern_by_route_shape.get((route_id, shape_id))
                if pat is None:
                    continue
                o_dist = pat.stop_dists_m[o_idx]
                for i in range(o_idx + 1, len(pat.stop_ids)):
                    sid = pat.stop_ids[i]
                    if sid in origin_id_set or sid in dest_stop_ids:
                        continue
                    d_m = max(0.0, pat.stop_dists_m[i] - o_dist)
                    if d_m < 300.0:
                        continue
                    leg1_routes[sid].add(route_id)
                    if sid not in leg1_min_dist or d_m < leg1_min_dist[sid]:
                        leg1_min_dist[sid] = d_m

        if not leg1_routes:
            return []

        # Leg 2: stops upstream of destination
        leg2_routes: dict[str, set[str]] = defaultdict(set)
        leg2_min_dist: dict[str, float] = {}
        seen_dest_route_shape: set[tuple[str, str]] = set()
        for did in dest_stop_ids:
            for route_id, shape_id, d_idx in self.stop_to_variants.get(did, []):
                if (route_id, shape_id) in seen_dest_route_shape:
                    continue
                seen_dest_route_shape.add((route_id, shape_id))
                pat = self.pattern_by_route_shape.get((route_id, shape_id))
                if pat is None:
                    continue
                d_dist = pat.stop_dists_m[d_idx]
                for i in range(0, d_idx):
                    sid = pat.stop_ids[i]
                    if sid in origin_id_set or sid in dest_stop_ids:
                        continue
                    d_m = max(0.0, d_dist - pat.stop_dists_m[i])
                    if d_m < 300.0:
                        continue
                    leg2_routes[sid].add(route_id)
                    if sid not in leg2_min_dist or d_m < leg2_min_dist[sid]:
                        leg2_min_dist[sid] = d_m

        if not leg2_routes:
            return []

        dest_stops = [self.stops[did] for did in dest_stop_ids if did in self.stops]
        direct_air_m = min(
            (haversine_m(origin.lat, origin.lon, ds.lat, ds.lon) for ds in dest_stops),
            default=1000.0,
        )

        # Match Leg 1 stops with Leg 2 at same stop or nearby transfer bay (<= 160m)
        leg2_stops_list = [(sid, self.stops[sid]) for sid in leg2_routes if sid in self.stops]
        candidates: list[dict] = []
        for sid, l1_rids in leg1_routes.items():
            stop = self.stops.get(sid)
            if stop is None:
                continue
            # Skip stops right next to origin or destination
            if haversine_m(origin.lat, origin.lon, stop.lat, stop.lon) < 350.0:
                continue
            if any(haversine_m(stop.lat, stop.lon, ds.lat, ds.lon) < 350.0 for ds in dest_stops):
                continue

            l2_rids: set[str] = set(leg2_routes.get(sid, ()))
            l2_dist = leg2_min_dist.get(sid)
            for l2_sid, l2_stop in leg2_stops_list:
                if l2_sid == sid:
                    continue
                if abs(stop.lat - l2_stop.lat) > 0.002 or abs(stop.lon - l2_stop.lon) > 0.002:
                    continue
                if approx_dist_m(stop.lat, stop.lon, l2_stop.lat, l2_stop.lon) <= 160.0:
                    l2_rids |= leg2_routes[l2_sid]
                    d2 = leg2_min_dist.get(l2_sid, float("inf"))
                    if l2_dist is None or d2 < l2_dist:
                        l2_dist = d2

            if not l2_rids or l2_dist is None:
                continue

            l1_dist = leg1_min_dist[sid]
            total_trip_m = l1_dist + l2_dist
            detour_ratio = total_trip_m / max(direct_air_m, 600.0)
            if detour_ratio > 2.6:
                continue

            extra_l1 = l1_rids - direct_route_ids
            if not extra_l1:
                continue
            # Prefer hubs with strong two-leg connectivity and non-direct routes
            effective_l1 = len(extra_l1)
            score = (
                min(effective_l1, len(l2_rids)) * 4.0
                + (len(extra_l1) + len(l2_rids)) * 0.4
                - detour_ratio * 3.0
            )
            candidates.append(
                {
                    "stop": stop,
                    "leg1_route_ids": sorted(l1_rids),
                    "leg2_route_ids": sorted(l2_rids),
                    "extra_leg1_count": len(extra_l1),
                    "leg1_dist_m": l1_dist,
                    "leg2_dist_m": l2_dist,
                    "score": score,
                }
            )

        candidates.sort(key=lambda c: (-c["score"], c["leg1_dist_m"] + c["leg2_dist_m"]))

        # Deduplicate stops at the same junction/name cluster (within 400m)
        deduped: list[dict] = []
        for cand in candidates:
            cs: StopInfo = cand["stop"]
            if any(
                approx_dist_m(cs.lat, cs.lon, kept["stop"].lat, kept["stop"].lon) <= 400.0
                and are_similar_stop_names(cs.name, kept["stop"].name)
                for kept in deduped
            ):
                continue
            deduped.append(cand)
            if len(deduped) >= limit:
                break

        return deduped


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
        all_trip_shapes: dict[str, tuple[str, str]] = {}
        trip_to_route: dict[str, str] = {}

        with z.open("trips.txt") as f:
            for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                rid = row["route_id"].strip()
                shid = row.get("shape_id", "").strip()
                tid = row["trip_id"].strip()
                hs = row.get("trip_headsign", "").strip()
                route_shape_counts[rid][shid] += 1
                trip_to_route[tid] = rid
                if shid:
                    all_trip_shapes[tid] = (rid, shid)
                if (rid, shid) not in rep_trip_for_route_shape:
                    rep_trip_for_route_shape[(rid, shid)] = tid
                if hs:
                    route_headsigns[rid][hs] += 1

        rep_trip_to_key = {tid: key for key, tid in rep_trip_for_route_shape.items()}

        # 4. Stream stop_times.txt for representative trips & route departure timings
        rep_stop_seqs: dict[tuple[str, str], list[tuple[int, str]]] = defaultdict(list)
        route_dep_secs: dict[str, list[int]] = defaultdict(list)
        with z.open("stop_times.txt") as f:
            for row in csv.DictReader(io.TextIOWrapper(f, encoding="utf-8")):
                tid = row["trip_id"].strip()
                seq_raw = row["stop_sequence"].strip()
                key = rep_trip_to_key.get(tid)
                if key is not None:
                    rep_stop_seqs[key].append((int(seq_raw), row["stop_id"].strip()))
                if seq_raw in ("1", "0"):
                    rid = trip_to_route.get(tid)
                    if rid is not None:
                        dep_sec = _parse_gtfs_hms_sec(row.get("departure_time", "") or row.get("arrival_time", ""))
                        if dep_sec is not None:
                            route_dep_secs[rid].append(dep_sec)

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

    # 6. Build all (route_id, shape_id) variants; pick canonical pattern per route_id (longest, then trip count)
    patterns: dict[str, RoutePattern] = {}
    route_variants: dict[str, list[RoutePattern]] = {}
    pattern_by_route_shape: dict[tuple[str, str], RoutePattern] = {}
    stop_to_routes: dict[str, list[tuple[str, int]]] = defaultdict(list)
    stop_to_variants: dict[str, list[tuple[str, str, int]]] = defaultdict(list)
    stop_downstream_counter: dict[str, Counter[str]] = defaultdict(Counter)

    for rid, shape_counter in route_shape_counts.items():
        choices: list[tuple[int, int, str, list[str]]] = []
        for shid, trip_cnt in shape_counter.items():
            seq = rep_stop_seqs.get((rid, shid))
            if not seq:
                continue
            seq.sort(key=lambda x: x[0])
            stop_ids = [sid for _, sid in seq if sid in raw_stops]
            if len(stop_ids) < 2:
                continue
            choices.append((len(stop_ids), trip_cnt, shid, stop_ids))

        if not choices:
            continue

        choices.sort(key=lambda item: (item[0], item[1]), reverse=True)
        variants_for_route: list[RoutePattern] = []

        for var_idx, (_, _, shid, stop_ids) in enumerate(choices):
            shape = shapes.get(shid)
            stop_dists = _project_stops_monotonically(stop_ids, raw_stops, shape)
            stop_index: dict[str, int] = {}
            for idx, sid in enumerate(stop_ids):
                if sid not in stop_index:
                    stop_index[sid] = idx
            pat = RoutePattern(
                route_id=rid,
                shape_id=shid,
                stop_ids=tuple(stop_ids),
                stop_dists_m=stop_dists,
                stop_index=stop_index,
            )
            variants_for_route.append(pat)
            pattern_by_route_shape[(rid, shid)] = pat
            for sid, first_idx in stop_index.items():
                stop_to_variants[sid].append((rid, shid, first_idx))
                if var_idx == 0:
                    stop_to_routes[sid].append((rid, first_idx))

        route_variants[rid] = variants_for_route
        patterns[rid] = variants_for_route[0]

        # Accumulate "Towards ..." labels from canonical pattern's next stops/terminal
        canon_stop_ids = variants_for_route[0].stop_ids
        terminal_name = raw_stops[canon_stop_ids[-1]].name if canon_stop_ids[-1] in raw_stops else ""
        for idx, sid in enumerate(canon_stop_ids[:-1]):
            next_name = raw_stops[canon_stop_ids[min(idx + 2, len(canon_stop_ids) - 1)]].name
            label_target = terminal_name or next_name
            if label_target and label_target != raw_stops[sid].name:
                stop_downstream_counter[sid][label_target] += 1

    # 7. Enrich StopInfo with human-readable "Towards ..." labels and road bearings
    stops: dict[str, StopInfo] = {}
    for sid, s in raw_stops.items():
        top_targets = [name for name, _ in stop_downstream_counter[sid].most_common(2)]
        towards = f"Towards {' / '.join(top_targets)}" if top_targets else ""
        b_deg = _compute_stop_bearing(
            stop_id=sid,
            stops=raw_stops,
            shapes=shapes,
            patterns=patterns,
            pattern_by_route_shape=pattern_by_route_shape,
            stop_to_routes=stop_to_routes,
            stop_to_variants=stop_to_variants,
        )
        stops[sid] = StopInfo(
            stop_id=s.stop_id,
            stop_code=s.stop_code,
            name=s.name,
            lat=s.lat,
            lon=s.lon,
            towards_label=towards,
            bearing_deg=b_deg,
            road_dir=bearing_to_cardinal(b_deg),
        )

    used_shapes = {
        pat.shape_id: shapes[pat.shape_id]
        for variants in route_variants.values()
        for pat in variants
        if pat.shape_id in shapes
    }
    trip_to_shape = {
        tid: shid
        for tid, (rid, shid) in all_trip_shapes.items()
        if rid in patterns and shid != patterns[rid].shape_id and (rid, shid) in pattern_by_route_shape
    }

    route_schedules: dict[str, RouteScheduleInfo] = {}
    for rid, secs in route_dep_secs.items():
        if not secs:
            continue
        sorted_secs = sorted(set(secs))
        first_s = _format_sec_12h(sorted_secs[0])
        last_s = _format_sec_12h(sorted_secs[-1])
        gaps = [
            b - a
            for a, b in zip(sorted_secs, sorted_secs[1:])
            if 120 <= (b - a) <= 7200
        ]
        hw = max(1, round(median(gaps) / 60.0)) if gaps else None
        route_schedules[rid] = RouteScheduleInfo(
            first_bus_time=first_s,
            last_bus_time=last_s,
            avg_headway_min=hw,
            trip_count=len(secs),
        )

    return GtfsIndex(
        stops=stops,
        routes=routes,
        shapes=used_shapes,
        patterns=patterns,
        stop_to_routes=dict(stop_to_routes),
        route_variants=route_variants,
        pattern_by_route_shape=pattern_by_route_shape,
        stop_to_variants=dict(stop_to_variants),
        trip_to_shape=trip_to_shape,
        route_schedules=route_schedules,
    )


def _parse_gtfs_hms_sec(raw: str) -> int | None:
    parts = raw.strip().split(":")
    if len(parts) != 3:
        return None
    try:
        return int(parts[0]) * 3600 + int(parts[1]) * 60 + int(parts[2])
    except ValueError:
        return None


def _format_sec_12h(sec: int) -> str:
    sec = sec % 86400
    h24 = sec // 3600
    m = (sec % 3600) // 60
    ampm = "AM" if h24 < 12 else "PM"
    h12 = h24 % 12
    if h12 == 0:
        h12 = 12
    return f"{h12:02d}:{m:02d} {ampm}"


def _compute_stop_bearing(
    stop_id: str,
    stops: dict[str, StopInfo],
    shapes: dict[str, ShapePolyline],
    patterns: dict[str, RoutePattern],
    pattern_by_route_shape: dict[tuple[str, str], RoutePattern],
    stop_to_routes: dict[str, list[tuple[str, int]]],
    stop_to_variants: dict[str, list[tuple[str, str, int]]],
) -> float | None:
    """Compute dominant road direction bearing [0, 360) at stop_id from shapes or adjacent stops."""
    angles: list[float] = []

    def _collect(entries: Sequence[tuple[str, str, int]], use_shape: bool) -> None:
        for rid, shid, oidx in entries:
            pat = pattern_by_route_shape.get((rid, shid))
            if pat is None:
                continue
            if use_shape:
                shape = shapes.get(shid)
                if shape is not None and len(shape.lats) >= 2:
                    d = pat.stop_dists_m[oidx]
                    d0 = max(0.0, d - 30.0)
                    d1 = min(shape.total_length_m, d + 60.0)
                    if d1 - d0 < 10.0:
                        d0 = max(0.0, d - 60.0)
                        d1 = min(shape.total_length_m, d + 30.0)
                    if d1 - d0 >= 5.0:
                        lat0, lon0 = interpolate_shape_point(shape.lats, shape.lons, shape.cum_dist_m, d0)
                        lat1, lon1 = interpolate_shape_point(shape.lats, shape.lons, shape.cum_dist_m, d1)
                        if abs(lat1 - lat0) > 1e-7 or abs(lon1 - lon0) > 1e-7:
                            angles.append(bearing_deg(lat0, lon0, lat1, lon1))
            else:
                s = stops.get(stop_id)
                if s is None:
                    continue
                if oidx + 1 < len(pat.stop_ids):
                    ns = stops.get(pat.stop_ids[oidx + 1])
                    if ns and (abs(ns.lat - s.lat) > 1e-7 or abs(ns.lon - s.lon) > 1e-7):
                        angles.append(bearing_deg(s.lat, s.lon, ns.lat, ns.lon))
                elif oidx - 1 >= 0:
                    ps = stops.get(pat.stop_ids[oidx - 1])
                    if ps and (abs(s.lat - ps.lat) > 1e-7 or abs(s.lon - ps.lon) > 1e-7):
                        angles.append(bearing_deg(ps.lat, ps.lon, s.lat, s.lon))

    canon_entries = [
        (rid, patterns[rid].shape_id, oidx)
        for rid, oidx in stop_to_routes.get(stop_id, [])
        if rid in patterns
    ]
    _collect(canon_entries, use_shape=True)
    if not angles:
        _collect(stop_to_variants.get(stop_id, []), use_shape=True)
    if not angles:
        _collect(canon_entries or stop_to_variants.get(stop_id, []), use_shape=False)
    if not angles:
        return None

    sx = sum(math.sin(math.radians(a)) for a in angles)
    cx = sum(math.cos(math.radians(a)) for a in angles)
    if abs(sx) < 1e-9 and abs(cx) < 1e-9:
        return round(angles[0], 1)
    return round((math.degrees(math.atan2(sx, cx)) + 360.0) % 360.0, 1)


_CACHE_FORMAT_VERSION = 6


def _file_signature(path: Path) -> tuple[int, str]:
    """Return content-based (size_bytes, sha256) signature stable across container builds."""
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return (path.stat().st_size, h.hexdigest())


def load_or_build_gtfs_index(zip_path: Path, cache_path: Path) -> GtfsIndex:
    """Load cached GtfsIndex if fresh relative to zip_path, else rebuild and cache."""
    sig = _file_signature(zip_path)

    if cache_path.exists():
        try:
            gc_was_enabled = gc.isenabled()
            gc.disable()
            try:
                with cache_path.open("rb") as f:
                    payload = pickle.load(f)
            finally:
                if gc_was_enabled:
                    gc.enable()
            if payload.get("version") == _CACHE_FORMAT_VERSION and payload.get("sig") == sig:
                logger.info("Loaded prebuilt GTFS cache from %s", cache_path)
                return payload["index"]
            logger.warning(
                "GTFS cache mismatch at %s (version=%s); rebuilding from %s",
                cache_path,
                payload.get("version"),
                zip_path,
            )
        except Exception as exc:
            logger.warning("Failed to load GTFS cache %s (%s); rebuilding from %s", cache_path, exc, zip_path)
    else:
        logger.info("No GTFS cache at %s; building from %s", cache_path, zip_path)

    index = build_gtfs_index(zip_path)
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    with cache_path.open("wb") as f:
        pickle.dump(
            {"version": _CACHE_FORMAT_VERSION, "sig": sig, "index": index},
            f,
            protocol=pickle.HIGHEST_PROTOCOL,
        )
    return index
