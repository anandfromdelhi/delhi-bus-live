"""Corridor matching, physical approach-road grouping, and full bus route details."""

from dataclasses import asdict, dataclass, field
import re
from typing import Any

from backend.geo import approx_dist_m, haversine_m, interpolate_shape_point
from backend.gtfs_index import GtfsIndex, RoutePattern, StopInfo, _meaningful_stop_tokens
from backend.realtime import LiveVehicle

# Buses within 150m on the same road corridor are grouped horizontally side-by-side
CLUSTER_THRESHOLD_KM = 0.15
# Small buffer past origin stop to tolerate GPS jitter right at the bus shelter
PASSED_TOLERANCE_M = 50.0
# Minimum upstream stop overlap ratio to merge two routes onto the same road card
ROAD_OVERLAP_THRESHOLD = 0.45

_PAREN_RE = re.compile(r"\([^)]*\)")
_WS_RE = re.compile(r"\s+")


def _normalize_stop_name(name: str) -> str:
    cleaned = _PAREN_RE.sub("", name.lower())
    cleaned = cleaned.replace("/", " ").replace("-", " ")
    return _WS_RE.sub(" ", cleaned).strip()


@dataclass(frozen=True)
class StopView:
    stop_id: str
    name: str
    lat: float
    lon: float
    towards_label: str
    distance_from_user_m: float | None = None
    bearing_deg: float | None = None
    road_dir: str = ""


def _stop_to_view(stop: StopInfo, distance_m: float | None = None) -> StopView:
    return StopView(
        stop_id=stop.stop_id,
        name=stop.name,
        lat=stop.lat,
        lon=stop.lon,
        towards_label=stop.towards_label,
        distance_from_user_m=round(distance_m, 1) if distance_m is not None else None,
        bearing_deg=stop.bearing_deg,
        road_dir=stop.road_dir,
    )


@dataclass(frozen=True)
class CorridorStopView:
    stop_id: str
    name: str
    distance_km: float
    lat: float = 0.0
    lon: float = 0.0


@dataclass(frozen=True)
class ApproachingBusView:
    vehicle_id: str
    route_id: str
    route_number: str
    agency_id: str
    bus_type: str
    bus_type_label: str
    is_ac: bool
    fuel_type: str
    headsign: str
    last_stop_name: str
    destination_stop_name: str
    distance_km: float
    eta_minutes: int
    near_stop: str
    last_ping_sec: int
    is_electric: bool
    avg_speed_mps: float = 5.0
    expected_distance_km: float | None = None
    expected_eta_minutes: int | None = None
    expected_near_stop: str = ""
    lat: float | None = None
    lon: float | None = None
    expected_lat: float | None = None
    expected_lon: float | None = None


def _route_avg_speed_mps(vehicles: list[LiveVehicle], fallback_mps: float = 5.0) -> float:
    """Compute average active vehicle speed along a route in m/s."""
    if not vehicles:
        return fallback_mps
    return sum(v.speed_mps for v in vehicles) / len(vehicles)


def _eta_minutes_for_distance(remaining_m: float, speed_mps: float) -> int:
    if remaining_m <= 40.0:
        return 0
    return max(1, int(round((remaining_m / max(1.0, speed_mps)) / 60.0)))


@dataclass(frozen=True)
class BusClusterView:
    """Horizontal side-by-side group of buses at nearly the same distance."""

    anchor_distance_km: float
    buses: list[ApproachingBusView]


@dataclass(frozen=True)
class RoadCorridorView:
    """A single physical incoming road shared by one or more routes."""

    corridor_id: str
    road_label: str
    route_numbers: list[str]
    route_ids: list[str]
    soonest_eta_min: int | None
    corridor_stops: list[CorridorStopView]
    approaching_buses: list[ApproachingBusView]
    bus_clusters: list[BusClusterView]
    corridor_kind: str = "direct"
    interchange_stop: StopView | None = None
    onward_route_numbers: list[str] = field(default_factory=list)
    onward_live_buses_count: int = 0
    corridor_polylines: list[list[list[float]]] = field(default_factory=list)


def _classify_bus_type(
    vehicle_id: str, agency_id: str, is_electric: bool, route_name: str = ""
) -> tuple[str, str, bool, str]:
    vid = vehicle_id.upper()
    rname = route_name.upper()
    if vid.startswith("DL51GD"):
        return "green_devi", "DEVI Electric Mini Bus", True, "Electric"
    if is_electric or vid.startswith("DL51EV") or vid.startswith("DL1PE"):
        return "blue_electric", "DTC Electric Bus", True, "Electric"
    is_ac = "AC" in rname
    if agency_id.upper() == "DIMTS":
        return "orange_cluster", "Cluster Orange Bus", is_ac, "CNG"
    return "green_dtc", "DTC Green CNG Bus", is_ac, "CNG"


def _nearest_preceding_stop(
    index: GtfsIndex, pattern: RoutePattern, dist_along_m: float
) -> tuple[str, str, int]:
    """Return (stop_id, stop_name, stop_idx) for the bus's current/last passed stop."""
    best_idx = 0
    for idx, (sid, sd) in enumerate(zip(pattern.stop_ids, pattern.stop_dists_m)):
        if sd <= dist_along_m + 60.0:
            best_idx = idx
        else:
            break
    if not pattern.stop_ids:
        return "", "", 0
    sid = pattern.stop_ids[best_idx]
    stop = index.stops.get(sid)
    return sid, (stop.name if stop else ""), best_idx


def _cluster_buses(buses: list[ApproachingBusView]) -> list[BusClusterView]:
    """Group buses sorted furthest->nearest into side-by-side horizontal clusters."""
    if not buses:
        return []
    clusters: list[list[ApproachingBusView]] = [[buses[0]]]
    for b in buses[1:]:
        anchor = clusters[-1][0].distance_km
        if abs(anchor - b.distance_km) <= CLUSTER_THRESHOLD_KM:
            clusters[-1].append(b)
        else:
            clusters.append([b])

    return [
        BusClusterView(
            anchor_distance_km=round(sum(x.distance_km for x in grp) / len(grp), 2),
            buses=grp,
        )
        for grp in clusters
    ]


@dataclass
class _RouteMatchData:
    pattern: RoutePattern
    origin_idx: int
    dest_idx: int
    route_number: str
    agency_id: str
    headsign: str
    last_stop_name: str
    dest_stop_name: str
    upstream_stops: list[CorridorStopView]
    upstream_norm_names: set[str]
    near_upstream_norm_names: set[str]
    approaching: list[ApproachingBusView]
    upstream_polyline: list[list[float]] = field(default_factory=list)


def _overlap_score(a: set[str], b: set[str]) -> float:
    if not a or not b:
        return 0.0
    common = len(a & b)
    return common / min(len(a), len(b))


def _merge_corridor_stops(group: list[_RouteMatchData]) -> list[CorridorStopView]:
    """Merge upstream stops across routes sharing the same physical road, deduplicating close names."""
    # Start with the route that has the richest upstream stop coverage as the spine
    ordered = sorted(group, key=lambda g: len(g.upstream_stops), reverse=True)
    merged: list[CorridorStopView] = []
    seen_norms: list[tuple[str, float]] = []

    for r in ordered:
        for s in r.upstream_stops:
            norm = _normalize_stop_name(s.name)
            duplicate = any(
                (prev_norm == norm or norm in prev_norm or prev_norm in norm)
                and abs(prev_d - s.distance_km) <= 0.35
                for prev_norm, prev_d in seen_norms
            )
            if not duplicate:
                merged.append(s)
                seen_norms.append((norm, s.distance_km))

    merged.sort(key=lambda s: s.distance_km, reverse=True)
    return merged


def _split_polyline_on_jumps(
    poly: list[list[float]],
    max_jump_m: float = 1500.0,
) -> list[list[list[float]]]:
    """Split a polyline at anomalous coordinate jumps so malformed GTFS shapes do not draw zig-zags."""
    if len(poly) < 2:
        return []
    segments: list[list[list[float]]] = []
    cur: list[list[float]] = [poly[0]]
    for pt in poly[1:]:
        prev = cur[-1]
        if approx_dist_m(prev[0], prev[1], pt[0], pt[1]) > max_jump_m:
            if len(cur) >= 2:
                segments.append(cur)
            cur = [pt]
        else:
            cur.append(pt)
    if len(cur) >= 2:
        segments.append(cur)
    return segments


def _merge_corridor_polylines(
    group: list[_RouteMatchData],
    max_branches: int = 6,
    cover_radius_m: float = 180.0,
) -> list[list[list[float]]]:
    """Keep distinct road-following upstream branch polylines without zig-zagging across branches."""
    ordered = sorted(group, key=lambda g: len(g.upstream_polyline), reverse=True)
    kept: list[list[list[float]]] = []
    for r in ordered:
        for poly in _split_polyline_on_jumps(r.upstream_polyline):
            if kept:
                stride = max(1, len(poly) // 25)
                samples = poly[::stride]
                if samples[-1] != poly[-1]:
                    samples = [*samples, poly[-1]]
                covered = all(
                    any(
                        approx_dist_m(pt[0], pt[1], kp[0], kp[1]) <= cover_radius_m
                        for kpoly in kept
                        for kp in kpoly
                    )
                    for pt in samples
                )
                if covered:
                    continue
            kept.append(poly)
            if len(kept) >= max_branches:
                return kept
    return kept


def _build_road_label(stops: list[CorridorStopView], route_numbers: list[str]) -> str:
    if len(stops) >= 2:
        # Furthest landmark + closest landmark before user's stand
        far_name = stops[0].name
        near_name = stops[-1].name
        if far_name != near_name:
            return f"via {far_name} → {near_name}"
        return f"via {near_name}"
    if len(stops) == 1:
        return f"via {stops[0].name}"
    return f"Originates here ({', '.join(route_numbers[:3])})"


def _group_routes_by_physical_road(
    matches: list[_RouteMatchData],
    corridor_kind: str = "direct",
    interchange_stop: StopView | None = None,
    onward_route_numbers: list[str] | None = None,
    onward_live_buses_count: int = 0,
) -> list[RoadCorridorView]:
    """Merge routes that approach from the same physical road into one track."""
    if not matches:
        return []

    # Process routes with longest upstream stop chains first so terminals anchor cleanly
    sorted_matches = sorted(matches, key=lambda m: len(m.upstream_stops), reverse=True)
    groups: list[list[_RouteMatchData]] = []

    for m in sorted_matches:
        best_idx: int | None = None
        best_score = 0.0

        for idx, grp in enumerate(groups):
            # Compare against the final ~3 km / last 5 stops approaching the stand
            grp_near: set[str] = set()
            for member in grp:
                grp_near |= member.near_upstream_norm_names
            score = _overlap_score(m.near_upstream_norm_names, grp_near)
            if score >= ROAD_OVERLAP_THRESHOLD and score > best_score:
                best_score = score
                best_idx = idx

        if best_idx is not None:
            groups[best_idx].append(m)
        elif not m.upstream_stops and groups:
            # Route starts directly at origin/terminal with 0 upstream stops: attach to primary road
            groups[0].append(m)
        else:
            groups.append([m])

    corridors: list[RoadCorridorView] = []
    prefix = "via" if corridor_kind == "interchange" else "road"
    for idx, grp in enumerate(groups):
        merged_stops = _merge_corridor_stops(grp)
        all_buses: list[ApproachingBusView] = []
        route_numbers: list[str] = []
        route_ids: list[str] = []
        seen_nums: set[str] = set()

        for m in grp:
            all_buses.extend(m.approaching)
            route_ids.append(m.pattern.route_id)
            if m.route_number not in seen_nums:
                seen_nums.add(m.route_number)
                route_numbers.append(m.route_number)

        # Furthest at top, nearest at bottom
        all_buses.sort(key=lambda b: b.distance_km, reverse=True)
        soonest_eta = min((b.eta_minutes for b in all_buses), default=None)

        corridors.append(
            RoadCorridorView(
                corridor_id=f"{prefix}_{idx}_{'_'.join(route_ids[:3])}",
                road_label=_build_road_label(merged_stops, route_numbers),
                route_numbers=route_numbers,
                route_ids=route_ids,
                soonest_eta_min=soonest_eta,
                corridor_stops=merged_stops,
                approaching_buses=all_buses,
                bus_clusters=_cluster_buses(all_buses),
                corridor_kind=corridor_kind,
                interchange_stop=interchange_stop,
                onward_route_numbers=list(onward_route_numbers or []),
                onward_live_buses_count=onward_live_buses_count,
                corridor_polylines=_merge_corridor_polylines(grp),
            )
        )

    # Sort road cards so the road with the soonest arriving bus appears first
    corridors.sort(
        key=lambda c: (
            0 if c.soonest_eta_min is not None else 1,
            c.soonest_eta_min if c.soonest_eta_min is not None else 9999,
            -len(c.route_numbers),
        )
    )
    return corridors


def _expand_sibling_origin_routes(
    index: GtfsIndex,
    selected_origin: StopInfo,
    dest_stop_ids: set[str],
    base_matches: list[tuple[RoutePattern, int, int]],
) -> tuple[list[tuple[RoutePattern, int, int]], set[str]]:
    """Include routes from nearby same-junction bays that also reach dest_stop_ids."""
    seen_routes = {pat.route_id for pat, _, _ in base_matches}
    combined = list(base_matches)
    absorbed_ids: set[str] = set()

    same_dir_ids = set(index.get_same_direction_origin_ids(selected_origin.stop_id))
    orig_tokens = _meaningful_stop_tokens(selected_origin.name)

    for cand, dist_m in index.nearby_stops(
        selected_origin.lat, selected_origin.lon, radius_m=220.0, limit=15
    ):
        if cand.stop_id == selected_origin.stop_id:
            continue
        is_same_dir = cand.stop_id in same_dir_ids
        if not is_same_dir:
            cand_tokens = _meaningful_stop_tokens(cand.name)
            if dist_m > 100.0 and not (orig_tokens & cand_tokens):
                continue
        for pat, oi, di in index.find_matching_routes(cand.stop_id, dest_stop_ids):
            if pat.route_id not in seen_routes:
                combined.append((pat, oi, di))
                seen_routes.add(pat.route_id)
                absorbed_ids.add(cand.stop_id)
        if is_same_dir:
            absorbed_ids.add(cand.stop_id)

    return combined, absorbed_ids


def _build_alternate_origins(
    index: GtfsIndex,
    selected_origin: StopInfo,
    dest_stop_ids: set[str],
    absorbed_ids: set[str],
) -> list[StopView]:
    """Return opposite-side / alternate stands sorted with same-name opposite stops first."""
    sel_norm = _normalize_stop_name(selected_origin.name)
    sel_tokens = _meaningful_stop_tokens(selected_origin.name)
    near = index.nearby_stops(selected_origin.lat, selected_origin.lon, radius_m=300.0, limit=14)
    ranked: list[tuple[int, float, StopView]] = []

    for cand_stop, d_m in near:
        if cand_stop.stop_id == selected_origin.stop_id or cand_stop.stop_id in absorbed_ids:
            continue
        cand_norm = _normalize_stop_name(cand_stop.name)
        cand_tokens = _meaningful_stop_tokens(cand_stop.name)
        same_name = cand_norm == sel_norm
        shares_name = bool(sel_tokens & cand_tokens)
        cand_routes = index.find_matching_routes(cand_stop.stop_id, dest_stop_ids)
        if not cand_routes and not same_name and not shares_name:
            continue
        priority = 0 if same_name else (1 if shares_name else 2)
        ranked.append((priority, d_m, _stop_to_view(cand_stop, d_m)))

    ranked.sort(key=lambda item: (item[0], item[1]))
    return [item[2] for item in ranked]


def _pick_best_opposite_side_origin(
    index: GtfsIndex,
    origin: StopInfo,
    dest_stop_ids: set[str],
    vehicles_by_route: dict[str, list[LiveVehicle]] | None = None,
    max_dist_m: float = 350.0,
) -> tuple[StopInfo, float, list[tuple[RoutePattern, int, int]]] | None:
    """Find a nearby opposite-side / same-junction stop with direct routes to dest_stop_ids."""
    from backend.gtfs_index import are_similar_stop_names

    best_score: tuple[int, int, float] | None = None
    best_result: tuple[StopInfo, float, list[tuple[RoutePattern, int, int]]] | None = None
    for cand, d_m in index.nearby_stops(origin.lat, origin.lon, radius_m=max_dist_m, limit=14):
        if cand.stop_id == origin.stop_id:
            continue
        if not are_similar_stop_names(origin.name, cand.name) and d_m > 180.0:
            continue
        matches = index.find_matching_routes(cand.stop_id, dest_stop_ids)
        if not matches:
            continue
        live_cnt = (
            sum(len(vehicles_by_route.get(pat.route_id, ())) for pat, _, _ in matches)
            if vehicles_by_route is not None
            else 0
        )
        # Prefer same-name match with more routes/live buses, then closest across the road
        name_bonus = 1 if are_similar_stop_names(origin.name, cand.name) else 0
        score = (name_bonus, len(matches) * 3 + live_cnt, -d_m)
        if best_score is None or score > best_score:
            best_score = score
            best_result = (cand, d_m, matches)
    return best_result


def _resolve_origin_and_routes(
    index: GtfsIndex,
    dest_stop_ids: set[str],
    origin_stop_id: str | None,
    user_lat: float | None,
    user_lon: float | None,
    nearby_radius_m: float,
    vehicles_by_route: dict[str, list[LiveVehicle]] | None = None,
    dest_dist_by_id: dict[str, float] | None = None,
    allow_direction_autoswitch: bool = False,
) -> tuple[
    StopInfo | None,
    float | None,
    list[StopView],
    list[tuple[RoutePattern, int, int]],
    dict | None,
    str | None,
]:
    selected_origin: StopInfo | None = None
    selected_dist_m: float | None = None
    alternate_origins: list[StopView] = []
    matched_routes: list[tuple[RoutePattern, int, int]] = []
    auto_switch: dict | None = None

    if origin_stop_id:
        selected_origin = index.stops.get(origin_stop_id)
        if selected_origin is None:
            return None, None, [], [], None, f"Unknown origin_stop_id '{origin_stop_id}'."
        base_matches = index.find_matching_routes(origin_stop_id, dest_stop_ids)
        if not base_matches and allow_direction_autoswitch and dest_stop_ids:
            switched = _pick_best_opposite_side_origin(
                index,
                selected_origin,
                dest_stop_ids,
                vehicles_by_route=vehicles_by_route,
                max_dist_m=350.0,
            )
            if switched is not None:
                orig_stop = selected_origin
                alt_stop, alt_d_m, alt_matches = switched
                selected_origin = alt_stop
                selected_dist_m = alt_d_m
                base_matches = alt_matches
                auto_switch = {
                    "original_stop_id": orig_stop.stop_id,
                    "original_stop_name": orig_stop.name,
                    "original_road_dir": orig_stop.road_dir,
                    "selected_stop_id": alt_stop.stop_id,
                    "selected_stop_name": alt_stop.name,
                    "selected_road_dir": alt_stop.road_dir,
                    "distance_m": round(alt_d_m),
                    "side": "origin",
                    "reason": (
                        f"Switched to {alt_stop.name}"
                        + (f" ({alt_stop.road_dir})" if alt_stop.road_dir else "")
                        + f" ~{round(alt_d_m)}m away for direct buses toward your destination."
                    ),
                }
        matched_routes, absorbed_ids = _expand_sibling_origin_routes(
            index, selected_origin, dest_stop_ids, base_matches
        )
        alternate_origins = _build_alternate_origins(
            index, selected_origin, dest_stop_ids, absorbed_ids
        )
        return selected_origin, selected_dist_m, alternate_origins, matched_routes, auto_switch, None

    if user_lat is not None and user_lon is not None:
        near = index.nearby_stops(user_lat, user_lon, radius_m=nearby_radius_m, limit=12)
        if not near:
            return None, None, [], [], None, f"No bus stops found within {int(nearby_radius_m)}m of your location."
        # Direction-aware scoring across all nearby origin candidates (picks right road side & shortest combined walk)
        best_rank: tuple[int, int, float] | None = None
        best_choice: tuple[StopInfo, float, list[tuple[RoutePattern, int, int]]] | None = None
        for cand_stop, d_m in near:
            cand_routes = index.find_matching_routes(cand_stop.stop_id, dest_stop_ids)
            if not cand_routes:
                continue
            live_cnt = (
                sum(len(vehicles_by_route.get(pat.route_id, ())) for pat, _, _ in cand_routes)
                if vehicles_by_route is not None
                else 0
            )
            best_dest_walk = 0.0
            if dest_dist_by_id:
                matched_dest_walks = [
                    dest_dist_by_id[pat.stop_ids[d_idx]]
                    for pat, _, d_idx in cand_routes
                    if pat.stop_ids[d_idx] in dest_dist_by_id
                ]
                if matched_dest_walks:
                    best_dest_walk = min(matched_dest_walks)
            total_walk = d_m + best_dest_walk
            rank = (1 if live_cnt > 0 else 0, len(cand_routes) * 2 + min(live_cnt, 5), -total_walk)
            if best_rank is None or rank > best_rank:
                best_rank = rank
                best_choice = (cand_stop, d_m, cand_routes)

        if best_choice is not None:
            selected_origin, selected_dist_m, cand_routes = best_choice
            matched_routes, absorbed_ids = _expand_sibling_origin_routes(
                index, selected_origin, dest_stop_ids, cand_routes
            )
            alternate_origins = _build_alternate_origins(
                index, selected_origin, dest_stop_ids, absorbed_ids
            )
        else:
            selected_origin, selected_dist_m = near[0]
            alternate_origins = [_stop_to_view(s, d_m) for s, d_m in near[1:6]]
        return selected_origin, selected_dist_m, alternate_origins, matched_routes, None, None

    return None, None, [], [], None, "Provide either origin_stop_id or (lat, lon)."


def _collect_route_matches(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    selected_origin: StopInfo,
    matched_routes: list[tuple[RoutePattern, int, int]],
    fallback_dest_label: str,
    max_m: float,
) -> list[_RouteMatchData]:
    """Build _RouteMatchData entries with upstream stops and approaching live buses."""
    route_matches: list[_RouteMatchData] = []
    for pattern, origin_idx, dest_idx in matched_routes:
        route_info = index.routes.get(pattern.route_id)
        if route_info is None:
            continue

        origin_dist_m = pattern.stop_dists_m[origin_idx]
        min_corridor_m = max(0.0, origin_dist_m - max_m)

        upstream_stops: list[CorridorStopView] = []
        upstream_norm_names: set[str] = set()
        for idx in range(origin_idx):
            sd = pattern.stop_dists_m[idx]
            if sd < min_corridor_m:
                continue
            stop = index.stops.get(pattern.stop_ids[idx])
            if stop is None:
                continue
            upstream_stops.append(
                CorridorStopView(
                    stop_id=stop.stop_id,
                    name=stop.name,
                    distance_km=round((origin_dist_m - sd) / 1000.0, 2),
                    lat=round(stop.lat, 6),
                    lon=round(stop.lon, 6),
                )
            )
            upstream_norm_names.add(_normalize_stop_name(stop.name))
        upstream_stops.sort(key=lambda s: s.distance_km, reverse=True)
        near_upstream_norm_names = {
            _normalize_stop_name(s.name)
            for s in upstream_stops[-5:]
            if s.distance_km <= 3.5
        } or upstream_norm_names

        last_stop = index.stops.get(pattern.stop_ids[-1]) if pattern.stop_ids else None
        last_stop_name = last_stop.name if last_stop else (route_info.headsign or route_info.desc)
        dest_stop = index.stops.get(pattern.stop_ids[dest_idx])
        dest_stop_name = dest_stop.name if dest_stop else fallback_dest_label

        matched_origin_sid = pattern.stop_ids[origin_idx]
        origin_stop = index.stops.get(matched_origin_sid)
        fallback_poly_stops = []
        for idx in range(origin_idx):
            if pattern.stop_dists_m[idx] < min_corridor_m:
                continue
            seq_stop = index.stops.get(pattern.stop_ids[idx])
            if seq_stop is not None:
                fallback_poly_stops.append(
                    {"lat": seq_stop.lat, "lon": seq_stop.lon, "distance_from_origin_m": 0.0}
                )
        if origin_stop is not None:
            fallback_poly_stops.append(
                {"lat": origin_stop.lat, "lon": origin_stop.lon, "distance_from_origin_m": 0.0}
            )
        upstream_polyline: list[list[float]] = []
        if origin_dist_m > min_corridor_m:
            raw_poly = _clip_route_polyline(
                index=index,
                shape_id=pattern.shape_id,
                start_m=min_corridor_m,
                end_m=origin_dist_m,
                fallback_stops=fallback_poly_stops,
                min_spacing_m=60.0,
            )
            for pt in raw_poly:
                pair = [round(float(pt["lat"]), 5), round(float(pt["lon"]), 5)]
                if pair[0] == 0.0 and pair[1] == 0.0:
                    continue
                if not upstream_polyline or upstream_polyline[-1] != pair:
                    upstream_polyline.append(pair)
            if len(upstream_polyline) < 2:
                upstream_polyline = []

        route_vehicles = vehicles_by_route.get(pattern.route_id, [])
        route_avg_speed_mps = _route_avg_speed_mps(route_vehicles)
        approaching: list[ApproachingBusView] = []
        for lv in route_vehicles:
            veh_pattern = pattern
            veh_origin_dist_m = origin_dist_m
            if lv.shape_id and lv.shape_id != pattern.shape_id:
                alt_pat = index.pattern_by_route_shape.get((pattern.route_id, lv.shape_id))
                if alt_pat is not None:
                    alt_oidx = alt_pat.stop_index.get(matched_origin_sid)
                    if alt_oidx is None:
                        alt_oidx = alt_pat.stop_index.get(selected_origin.stop_id)
                    if alt_oidx is None:
                        continue
                    veh_pattern = alt_pat
                    veh_origin_dist_m = alt_pat.stop_dists_m[alt_oidx]

            if lv.dist_along_m > veh_origin_dist_m + PASSED_TOLERANCE_M:
                continue
            remaining_m = max(0.0, veh_origin_dist_m - lv.dist_along_m)
            if remaining_m > max_m:
                continue
            eta_min = _eta_minutes_for_distance(remaining_m, lv.speed_mps)
            _, near_stop_name, _ = _nearest_preceding_stop(index, veh_pattern, lv.dist_along_m)

            elapsed_sec = max(0, lv.age_sec)
            expected_advance_m = route_avg_speed_mps * elapsed_sec
            expected_remaining_m = max(0.0, remaining_m - expected_advance_m)
            expected_dist_along_m = min(veh_origin_dist_m, lv.dist_along_m + expected_advance_m)
            expected_eta_min = _eta_minutes_for_distance(expected_remaining_m, route_avg_speed_mps)
            _, expected_near_stop_name, _ = _nearest_preceding_stop(
                index, veh_pattern, expected_dist_along_m
            )
            veh_shape = index.shapes.get(veh_pattern.shape_id)
            if veh_shape is not None and len(veh_shape.lats) >= 2:
                exp_lat, exp_lon = interpolate_shape_point(
                    veh_shape.lats, veh_shape.lons, veh_shape.cum_dist_m, expected_dist_along_m
                )
            else:
                exp_lat, exp_lon = lv.lat, lv.lon

            bus_type, bus_type_label, is_ac, fuel_type = _classify_bus_type(
                lv.vehicle_id, route_info.agency_id, lv.is_electric, route_info.gtfs_name
            )
            approaching.append(
                ApproachingBusView(
                    vehicle_id=lv.vehicle_id,
                    route_id=pattern.route_id,
                    route_number=route_info.display_number,
                    agency_id=route_info.agency_id,
                    bus_type=bus_type,
                    bus_type_label=bus_type_label,
                    is_ac=is_ac,
                    fuel_type=fuel_type,
                    headsign=route_info.headsign or route_info.desc,
                    last_stop_name=last_stop_name,
                    destination_stop_name=dest_stop_name,
                    distance_km=round(remaining_m / 1000.0, 2),
                    eta_minutes=eta_min,
                    near_stop=near_stop_name,
                    last_ping_sec=lv.age_sec,
                    is_electric=(fuel_type == "Electric"),
                    avg_speed_mps=round(route_avg_speed_mps, 2),
                    expected_distance_km=round(expected_remaining_m / 1000.0, 2),
                    expected_eta_minutes=expected_eta_min,
                    expected_near_stop=expected_near_stop_name,
                    lat=round(lv.lat, 6),
                    lon=round(lv.lon, 6),
                    expected_lat=round(exp_lat, 6),
                    expected_lon=round(exp_lon, 6),
                )
            )

        route_matches.append(
            _RouteMatchData(
                pattern=pattern,
                origin_idx=origin_idx,
                dest_idx=dest_idx,
                route_number=route_info.display_number,
                agency_id=route_info.agency_id,
                headsign=route_info.headsign or route_info.desc,
                last_stop_name=last_stop_name,
                dest_stop_name=dest_stop_name,
                upstream_stops=upstream_stops,
                upstream_norm_names=upstream_norm_names,
                near_upstream_norm_names=near_upstream_norm_names,
                approaching=approaching,
                upstream_polyline=upstream_polyline,
            )
        )
    return route_matches


def _summarize_onward_leg(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    via_stop: StopInfo,
    dest_stop_ids: set[str],
) -> tuple[list[str], int]:
    """Return (route_numbers, live_buses_count) for routes going from via_stop cluster to dest_stop_ids."""
    via_ids = {via_stop.stop_id}
    for cand, d_m in index.nearby_stops(via_stop.lat, via_stop.lon, radius_m=160.0, limit=10):
        if d_m <= 160.0:
            via_ids.add(cand.stop_id)

    seen_rids: set[str] = set()
    route_nums: list[str] = []
    seen_nums: set[str] = set()
    live_count = 0
    for vid in via_ids:
        for pat, o_idx, _ in index.find_matching_routes(vid, dest_stop_ids):
            if pat.route_id in seen_rids:
                continue
            seen_rids.add(pat.route_id)
            r_info = index.routes.get(pat.route_id)
            if r_info and r_info.display_number not in seen_nums:
                seen_nums.add(r_info.display_number)
                route_nums.append(r_info.display_number)
            o_dist = pat.stop_dists_m[o_idx]
            for lv in vehicles_by_route.get(pat.route_id, []):
                if lv.dist_along_m <= o_dist + PASSED_TOLERANCE_M:
                    live_count += 1
    return route_nums[:8], live_count


def build_interchange_suggestions_response(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    origin_stop_id: str,
    dest_query: str = "",
    dest_stop_id: str | None = None,
    dest_lat: float | None = None,
    dest_lon: float | None = None,
    limit: int = 5,
) -> dict:
    """Suggest major intermediate transfer stops between origin_stop_id and destination."""
    if origin_stop_id not in index.stops:
        return {"error": f"Unknown origin_stop_id '{origin_stop_id}'.", "suggestions": []}

    dest_stop_ids: set[str] = set()
    if dest_stop_id and dest_stop_id in index.stops:
        dest_stop_ids.add(dest_stop_id)
    if dest_lat is not None and dest_lon is not None:
        for st, _ in index.nearby_stops(dest_lat, dest_lon, radius_m=1200.0, limit=12):
            dest_stop_ids.add(st.stop_id)
    if not dest_stop_ids and dest_query.strip():
        dest_stop_ids |= index.resolve_destination_stop_ids(dest_query)
    if not dest_stop_ids:
        return {"error": None, "origin_stop_id": origin_stop_id, "suggestions": []}

    raw_cands = index.find_interchange_candidates(origin_stop_id, dest_stop_ids, limit=max(limit * 2, 8))
    suggestions: list[dict] = []
    for cand in raw_cands:
        stop: StopInfo = cand["stop"]
        l1_rids: list[str] = cand["leg1_route_ids"]
        l2_rids: list[str] = cand["leg2_route_ids"]

        l1_nums = list(dict.fromkeys(
            index.routes[rid].display_number for rid in l1_rids if rid in index.routes
        ))
        l2_nums = list(dict.fromkeys(
            index.routes[rid].display_number for rid in l2_rids if rid in index.routes
        ))
        l1_live = sum(len(vehicles_by_route.get(rid, ())) for rid in l1_rids)
        l2_live = sum(len(vehicles_by_route.get(rid, ())) for rid in l2_rids)

        suggestions.append(
            {
                "stop": asdict(_stop_to_view(stop)),
                "leg1_route_count": len(l1_rids),
                "leg2_route_count": len(l2_rids),
                "extra_leg1_count": cand["extra_leg1_count"],
                "leg1_live_buses": l1_live,
                "leg2_live_buses": l2_live,
                "leg1_route_numbers": l1_nums[:5],
                "leg2_route_numbers": l2_nums[:5],
                "leg1_distance_km": round(cand["leg1_dist_m"] / 1000.0, 1),
                "leg2_distance_km": round(cand["leg2_dist_m"] / 1000.0, 1),
                "_sort_score": cand["score"] + min(l1_live, 4) * 1.5 + min(l2_live, 4) * 1.5,
            }
        )

    suggestions.sort(key=lambda s: -s["_sort_score"])
    for item in suggestions:
        item.pop("_sort_score", None)

    return {
        "error": None,
        "origin_stop_id": origin_stop_id,
        "destination_query": dest_query,
        "suggestions": suggestions[:limit],
    }


def build_corridors_response(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    dest_query: str,
    origin_stop_id: str | None = None,
    user_lat: float | None = None,
    user_lon: float | None = None,
    dest_lat: float | None = None,
    dest_lon: float | None = None,
    max_km: float = 5.0,
    nearby_radius_m: float = 1200.0,
    via_stop_id: str | None = None,
    metro_index: Any | None = None,
    shared_mobility_index: Any | None = None,
) -> dict:
    """Compute physical road corridors (each merging shared-road routes) for origin -> dest (and optional interchange)."""
    dest_dist_by_id: dict[str, float] = {}
    if dest_lat is not None and dest_lon is not None:
        near_dest = index.nearby_stops(dest_lat, dest_lon, radius_m=1200.0, limit=12)
        dest_stop_ids = {s.stop_id for s, _ in near_dest}
        dest_dist_by_id = {s.stop_id: d_m for s, d_m in near_dest}
    else:
        dest_stop_ids = index.resolve_destination_stop_ids(dest_query)

    if not dest_stop_ids:
        metro_dest_ids = (
            {m["stop_id"] for m in metro_index.nearby_stations(dest_lat, dest_lon, radius_m=2000.0, limit=3)}
            if (metro_index is not None and dest_lat is not None and dest_lon is not None)
            else (metro_index.resolve_station_ids(dest_query) if metro_index is not None else set())
        )
        if not metro_dest_ids:
            return {
                "error": f"No destination stops found matching '{dest_query}'.",
                "origin": None,
                "alternate_origins": [],
                "interchange": None,
                "suggested_interchanges": [],
                "origin_metro": None,
                "dest_metro": None,
                "metro_suggestions": [],
                "origin_feeders": [],
                "dest_feeders": [],
                "auto_direction_switch": None,
                "no_direct_bus": True,
                "fallback_notice": None,
                "destination_query": dest_query,
                "max_km": max_km,
                "total_matching_routes": 0,
                "corridors": [],
            }

    selected_origin, selected_dist_m, alternate_origins, matched_routes, auto_switch, err = (
        _resolve_origin_and_routes(
            index,
            dest_stop_ids,
            origin_stop_id,
            user_lat,
            user_lon,
            nearby_radius_m,
            vehicles_by_route=vehicles_by_route,
            dest_dist_by_id=dest_dist_by_id or None,
            allow_direction_autoswitch=(via_stop_id is None),
        )
    )
    if err or selected_origin is None:
        return {
            "error": err,
            "origin": None,
            "alternate_origins": [],
            "interchange": None,
            "suggested_interchanges": [],
            "origin_metro": None,
            "dest_metro": None,
            "metro_suggestions": [],
            "origin_feeders": [],
            "dest_feeders": [],
            "auto_direction_switch": None,
            "no_direct_bus": True,
            "fallback_notice": None,
            "destination_query": dest_query,
            "max_km": max_km,
            "total_matching_routes": 0,
            "corridors": [],
        }

    max_m = max_km * 1000.0
    direct_matches = _collect_route_matches(
        index=index,
        vehicles_by_route=vehicles_by_route,
        selected_origin=selected_origin,
        matched_routes=matched_routes,
        fallback_dest_label=dest_query,
        max_m=max_m,
    )
    corridors = _group_routes_by_physical_road(direct_matches, corridor_kind="direct")
    total_routes = len(direct_matches)

    interchange_view: StopView | None = None
    via_stop = index.stops.get(via_stop_id) if via_stop_id else None
    if via_stop is not None and via_stop.stop_id != selected_origin.stop_id:
        interchange_view = _stop_to_view(via_stop)
        via_target_ids = {via_stop.stop_id}
        for cand, d_m in index.nearby_stops(via_stop.lat, via_stop.lon, radius_m=160.0, limit=8):
            if d_m <= 160.0:
                via_target_ids.add(cand.stop_id)

        direct_route_ids = {m.pattern.route_id for m in direct_matches}
        _, _, _, raw_via_matches, _, _ = _resolve_origin_and_routes(
            index, via_target_ids, selected_origin.stop_id, None, None, nearby_radius_m
        )
        # Keep interchange leg routes that aren't already direct to final destination
        extra_via_matches = [m for m in raw_via_matches if m[0].route_id not in direct_route_ids]
        via_route_matches = _collect_route_matches(
            index=index,
            vehicles_by_route=vehicles_by_route,
            selected_origin=selected_origin,
            matched_routes=extra_via_matches,
            fallback_dest_label=via_stop.name,
            max_m=max_m,
        )
        onward_nums, onward_live = _summarize_onward_leg(
            index, vehicles_by_route, via_stop, dest_stop_ids
        )
        via_corridors = _group_routes_by_physical_road(
            via_route_matches,
            corridor_kind="interchange",
            interchange_stop=interchange_view,
            onward_route_numbers=onward_nums,
            onward_live_buses_count=onward_live,
        )
        total_routes += len(via_route_matches)
        corridors.extend(via_corridors)
        corridors.sort(
            key=lambda c: (
                0 if c.soonest_eta_min is not None else 1,
                c.soonest_eta_min if c.soonest_eta_min is not None else 9999,
                0 if c.corridor_kind == "direct" else 1,
                -len(c.route_numbers),
            )
        )

    suggested_interchanges: list[dict] = []
    if via_stop is None:
        suggested_interchanges = build_interchange_suggestions_response(
            index=index,
            vehicles_by_route=vehicles_by_route,
            origin_stop_id=selected_origin.stop_id,
            dest_query=dest_query,
            dest_lat=dest_lat,
            dest_lon=dest_lon,
            limit=4,
        ).get("suggestions", [])

    origin_view = _stop_to_view(selected_origin, selected_dist_m)

    origin_metro = None
    dest_metro = None
    metro_suggestions: list[dict] = []
    if metro_index is not None:
        near_origin = metro_index.nearby_stations(
            selected_origin.lat, selected_origin.lon, radius_m=1000.0, limit=1
        )
        origin_metro = near_origin[0] if near_origin else None

        dest_stops = [index.stops[did] for did in dest_stop_ids if did in index.stops]
        if dest_lat is not None and dest_lon is not None:
            near_dest = metro_index.nearby_stations(dest_lat, dest_lon, radius_m=1200.0, limit=1)
            dest_metro = near_dest[0] if near_dest else None
        elif dest_stops:
            best_dest_metro = None
            for ds in dest_stops[:10]:
                cands = metro_index.nearby_stations(ds.lat, ds.lon, radius_m=1000.0, limit=1)
                if cands and (
                    best_dest_metro is None
                    or (cands[0]["distance_m"] or 1e9) < (best_dest_metro["distance_m"] or 1e9)
                ):
                    best_dest_metro = cands[0]
            dest_metro = best_dest_metro
        else:
            m_ids = metro_index.resolve_station_ids(dest_query)
            if m_ids:
                first_ms = metro_index.stations[next(iter(m_ids))]
                near_dest = metro_index.nearby_stations(
                    first_ms.lat, first_ms.lon, radius_m=100.0, limit=1
                )
                dest_metro = near_dest[0] if near_dest else None

        metro_suggestions = metro_index.find_bus_to_metro_suggestions(
            bus_index=index,
            vehicles_by_route=vehicles_by_route,
            origin_stop_id=selected_origin.stop_id,
            dest_query=dest_query,
            origin_lat=user_lat,
            origin_lon=user_lon,
            dest_lat=dest_lat,
            dest_lon=dest_lon,
            shared_mobility_index=shared_mobility_index,
            limit=4,
        )

    origin_feeders: list[dict] = []
    dest_feeders: list[dict] = []
    if shared_mobility_index is not None:
        origin_feeders = shared_mobility_index.nearby_feeders(
            selected_origin.lat, selected_origin.lon, radius_m=550.0, limit=4
        )
        dest_ref_lat: float | None = dest_lat
        dest_ref_lon: float | None = dest_lon
        if dest_ref_lat is None or dest_ref_lon is None:
            dest_stops = [index.stops[did] for did in dest_stop_ids if did in index.stops]
            if dest_stops:
                dest_ref_lat, dest_ref_lon = dest_stops[0].lat, dest_stops[0].lon
            elif dest_metro is not None:
                dest_ref_lat, dest_ref_lon = dest_metro["lat"], dest_metro["lon"]
        if dest_ref_lat is not None and dest_ref_lon is not None:
            dest_feeders = shared_mobility_index.nearby_feeders(
                dest_ref_lat, dest_ref_lon, radius_m=600.0, limit=4
            )

    no_direct_bus = len(direct_matches) == 0
    fallback_notice: str | None = None
    if no_direct_bus and via_stop is None:
        if suggested_interchanges or metro_suggestions:
            fallback_notice = (
                f"No direct buses available from {selected_origin.name} to {dest_query}. "
                "Showing interchange and Bus + Metro options."
            )
        else:
            fallback_notice = f"No direct buses available from {selected_origin.name} to {dest_query}."

    return {
        "error": None,
        "origin": asdict(origin_view),
        "alternate_origins": [asdict(a) for a in alternate_origins],
        "interchange": asdict(interchange_view) if interchange_view else None,
        "suggested_interchanges": suggested_interchanges,
        "origin_metro": origin_metro,
        "dest_metro": dest_metro,
        "metro_suggestions": metro_suggestions,
        "origin_feeders": origin_feeders,
        "dest_feeders": dest_feeders,
        "auto_direction_switch": auto_switch,
        "no_direct_bus": no_direct_bus,
        "fallback_notice": fallback_notice,
        "destination_query": dest_query,
        "max_km": max_km,
        "total_matching_routes": total_routes,
        "corridors": [asdict(c) for c in corridors],
    }


def build_bus_details_response(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    route_id: str,
    vehicle_id: str | None = None,
    origin_stop_id: str | None = None,
    dest_query: str | None = None,
) -> dict:
    """Return full ordered route stop list, last stop, and bus's current stop position."""
    pattern = index.patterns.get(route_id)
    route_info = index.routes.get(route_id)
    if pattern is None or route_info is None:
        return {"error": f"Unknown route_id '{route_id}'."}

    route_vehicles = vehicles_by_route.get(route_id, [])
    live_vehicle: LiveVehicle | None = None
    if vehicle_id:
        for lv in route_vehicles:
            if lv.vehicle_id == vehicle_id:
                live_vehicle = lv
                break

    if live_vehicle is not None and live_vehicle.shape_id and live_vehicle.shape_id != pattern.shape_id:
        pattern = index.pattern_by_route_shape.get((route_id, live_vehicle.shape_id)) or pattern

    route_avg_speed_mps = _route_avg_speed_mps(
        route_vehicles, fallback_mps=(live_vehicle.speed_mps if live_vehicle is not None else 5.0)
    )

    current_idx: int | None = None
    current_stop_name = ""
    expected_current_idx: int | None = None
    expected_current_stop_name = ""
    if live_vehicle is not None:
        _, current_stop_name, current_idx = _nearest_preceding_stop(
            index, pattern, live_vehicle.dist_along_m
        )
        max_dist_m = pattern.stop_dists_m[-1] if pattern.stop_dists_m else live_vehicle.dist_along_m
        exp_dist_along_m = min(
            max_dist_m,
            live_vehicle.dist_along_m + route_avg_speed_mps * max(0, live_vehicle.age_sec),
        )
        _, expected_current_stop_name, expected_current_idx = _nearest_preceding_stop(
            index, pattern, exp_dist_along_m
        )

    origin_idx = pattern.stop_index.get(origin_stop_id) if origin_stop_id else None
    dest_idx: int | None = None
    if dest_query:
        dest_ids = index.resolve_destination_stop_ids(dest_query)
        for did in dest_ids:
            di = pattern.stop_index.get(did)
            if di is not None and (origin_idx is None or di > origin_idx):
                if dest_idx is None or di < dest_idx:
                    dest_idx = di

    distance_to_origin_km: float | None = None
    eta_minutes: int | None = None
    expected_distance_to_origin_km: float | None = None
    expected_eta_minutes: int | None = None
    if live_vehicle is not None and origin_idx is not None:
        rem_m = max(0.0, pattern.stop_dists_m[origin_idx] - live_vehicle.dist_along_m)
        distance_to_origin_km = round(rem_m / 1000.0, 2)
        eta_minutes = _eta_minutes_for_distance(rem_m, live_vehicle.speed_mps)
        exp_rem_m = max(0.0, rem_m - route_avg_speed_mps * max(0, live_vehicle.age_sec))
        expected_distance_to_origin_km = round(exp_rem_m / 1000.0, 2)
        expected_eta_minutes = _eta_minutes_for_distance(exp_rem_m, route_avg_speed_mps)

    first_stop = index.stops.get(pattern.stop_ids[0]) if pattern.stop_ids else None
    last_stop = index.stops.get(pattern.stop_ids[-1]) if pattern.stop_ids else None

    stops_out: list[dict] = []
    total = len(pattern.stop_ids)
    for idx, (sid, dist_m) in enumerate(zip(pattern.stop_ids, pattern.stop_dists_m)):
        s = index.stops.get(sid)
        if s is None:
            continue
        if current_idx is not None:
            if idx < current_idx:
                state = "passed"
            elif idx == current_idx:
                state = "current"
            else:
                state = "upcoming"
        else:
            state = "upcoming"

        stops_out.append(
            {
                "stop_id": sid,
                "name": s.name,
                "sequence": idx + 1,
                "distance_from_start_km": round(dist_m / 1000.0, 2),
                "state": state,
                "is_current_stop": idx == current_idx,
                "is_origin_stop": idx == origin_idx,
                "is_destination_stop": idx == dest_idx,
                "is_last_stop": idx == (total - 1),
            }
        )

    vehicle_payload = None
    if live_vehicle is not None:
        bt, btl, is_ac, fuel_type = _classify_bus_type(
            live_vehicle.vehicle_id, route_info.agency_id, live_vehicle.is_electric, route_info.gtfs_name
        )
        vehicle_payload = {
            "vehicle_id": live_vehicle.vehicle_id,
            "is_electric": fuel_type == "Electric",
            "bus_type": bt,
            "bus_type_label": btl,
            "is_ac": is_ac,
            "fuel_type": fuel_type,
            "current_stop_name": current_stop_name,
            "current_stop_sequence": (current_idx + 1) if current_idx is not None else None,
            "distance_to_origin_km": distance_to_origin_km,
            "eta_minutes": eta_minutes,
            "last_ping_sec": live_vehicle.age_sec,
            "avg_speed_mps": round(route_avg_speed_mps, 2),
            "expected_current_stop_name": expected_current_stop_name,
            "expected_current_stop_sequence": (expected_current_idx + 1) if expected_current_idx is not None else None,
            "expected_distance_to_origin_km": expected_distance_to_origin_km,
            "expected_eta_minutes": expected_eta_minutes,
        }

    sched = index.route_schedules.get(route_id)
    schedule_payload = asdict(sched) if sched is not None else None
    polyline_pts = _clip_route_polyline(
        index=index,
        shape_id=pattern.shape_id,
        start_m=0.0,
        end_m=pattern.stop_dists_m[-1] if pattern.stop_dists_m else 0.0,
        fallback_stops=[
            {
                "stop_id": sid,
                "lat": index.stops[sid].lat,
                "lon": index.stops[sid].lon,
                "distance_from_start_km": round(d_m / 1000.0, 2),
            }
            for sid, d_m in zip(pattern.stop_ids, pattern.stop_dists_m)
            if sid in index.stops
        ],
        min_spacing_m=35.0,
    )
    polyline_coords = [[round(pt["lat"], 5), round(pt["lon"], 5)] for pt in polyline_pts]

    active_vehicles: list[dict] = []
    for lv in route_vehicles:
        lv_pat = index.pattern_by_route_shape.get((route_id, lv.shape_id)) or pattern
        _, cur_sname, cur_sidx = _nearest_preceding_stop(index, lv_pat, lv.dist_along_m)
        l_bt, l_btl, l_ac, l_fuel = _classify_bus_type(
            lv.vehicle_id, route_info.agency_id, lv.is_electric, route_info.gtfs_name
        )
        active_vehicles.append(
            {
                "vehicle_id": lv.vehicle_id,
                "bus_type": l_bt,
                "bus_type_label": l_btl,
                "is_ac": l_ac,
                "fuel_type": l_fuel,
                "current_stop_name": cur_sname,
                "current_stop_sequence": (cur_sidx + 1) if cur_sidx is not None else None,
                "lat": round(lv.lat, 6),
                "lon": round(lv.lon, 6),
                "last_ping_sec": lv.age_sec,
            }
        )

    return {
        "error": None,
        "route_id": route_id,
        "route_number": route_info.display_number,
        "gtfs_name": route_info.gtfs_name,
        "agency_id": route_info.agency_id,
        "route_desc": route_info.desc,
        "headsign": route_info.headsign,
        "first_stop_name": first_stop.name if first_stop else "",
        "last_stop_name": last_stop.name if last_stop else "",
        "total_stops": len(stops_out),
        "reverse_route_id": index.find_reverse_route_id(route_id),
        "schedule": schedule_payload,
        "polyline": polyline_coords,
        "active_vehicles": active_vehicles,
        "vehicle": vehicle_payload,
        "stops": stops_out,
    }


def build_nearby_buses_response(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    lat: float,
    lon: float,
    radius_m: float = 1000.0,
    limit: int = 45,
) -> dict:
    """Return live buses currently within radius_m of (lat, lon), sorted closest-first."""
    hits: list[tuple[float, LiveVehicle]] = []
    for route_vehicles in vehicles_by_route.values():
        for lv in route_vehicles:
            d_m = haversine_m(lat, lon, lv.lat, lv.lon)
            if d_m <= radius_m:
                hits.append((d_m, lv))

    hits.sort(key=lambda item: item[0])
    total_nearby = len(hits)

    buses_out: list[dict] = []
    for d_m, lv in hits[:limit]:
        route_info = index.routes.get(lv.route_id)
        pattern = index.pattern_by_route_shape.get((lv.route_id, lv.shape_id)) or index.patterns.get(lv.route_id)
        if route_info is None or pattern is None:
            continue
        _, near_stop_name, _ = _nearest_preceding_stop(index, pattern, lv.dist_along_m)
        first_stop = index.stops.get(pattern.stop_ids[0]) if pattern.stop_ids else None
        last_stop = index.stops.get(pattern.stop_ids[-1]) if pattern.stop_ids else None
        bt, btl, is_ac, fuel_type = _classify_bus_type(
            lv.vehicle_id, route_info.agency_id, lv.is_electric, route_info.gtfs_name
        )
        buses_out.append(
            {
                "vehicle_id": lv.vehicle_id,
                "route_id": lv.route_id,
                "route_number": route_info.display_number,
                "agency_id": route_info.agency_id,
                "bus_type": bt,
                "bus_type_label": btl,
                "is_ac": is_ac,
                "fuel_type": fuel_type,
                "is_electric": fuel_type == "Electric",
                "headsign": route_info.headsign or (last_stop.name if last_stop else ""),
                "first_stop_name": first_stop.name if first_stop else "",
                "last_stop_name": last_stop.name if last_stop else "",
                "near_stop": near_stop_name,
                "distance_m": round(d_m, 1),
                "lat": round(lv.lat, 6),
                "lon": round(lv.lon, 6),
                "last_ping_sec": lv.age_sec,
                "avg_speed_mps": round(lv.speed_mps, 2),
            }
        )

    return {
        "lat": lat,
        "lon": lon,
        "radius_m": radius_m,
        "total_nearby": total_nearby,
        "buses": buses_out,
    }


def build_route_search_response(
    index: GtfsIndex,
    vehicles_by_route: dict[str, list[LiveVehicle]],
    query: str,
    limit: int = 30,
) -> dict:
    """Search bus route numbers and return first/last stops, bus type, schedule, and live count."""
    matches = index.search_routes(query, limit=limit)
    routes_out: list[dict] = []
    for route in matches:
        pat = index.patterns.get(route.route_id)
        if pat is None or len(pat.stop_ids) < 2:
            continue
        first_stop = index.stops.get(pat.stop_ids[0])
        last_stop = index.stops.get(pat.stop_ids[-1])
        live_list = vehicles_by_route.get(route.route_id, [])
        sample_vid = live_list[0].vehicle_id if live_list else ""
        sample_elec = any(lv.is_electric for lv in live_list)
        bt, btl, is_ac, fuel_type = _classify_bus_type(
            sample_vid, route.agency_id, sample_elec, route.gtfs_name
        )
        sched = index.route_schedules.get(route.route_id)
        routes_out.append(
            {
                "route_id": route.route_id,
                "route_number": route.display_number,
                "gtfs_name": route.gtfs_name,
                "agency_id": route.agency_id,
                "bus_type": bt,
                "bus_type_label": btl,
                "is_ac": is_ac,
                "fuel_type": fuel_type,
                "first_stop_name": first_stop.name if first_stop else "",
                "last_stop_name": last_stop.name if last_stop else "",
                "stop_count": len(pat.stop_ids),
                "live_bus_count": len(live_list),
                "reverse_route_id": index.find_reverse_route_id(route.route_id),
                "schedule": asdict(sched) if sched is not None else None,
            }
        )
    return {
        "query": query,
        "routes": routes_out,
    }


def _clip_route_polyline(
    index: GtfsIndex,
    shape_id: str,
    start_m: float,
    end_m: float,
    fallback_stops: list[dict],
    min_spacing_m: float = 20.0,
) -> list[dict]:
    """Return clipped polyline points from start_m..end_m shifted to 0..total_m."""
    shape = index.shapes.get(shape_id)
    if shape is None or len(shape.lats) < 2 or end_m <= start_m:
        return [
            {
                "lat": round(s["lat"], 6),
                "lon": round(s["lon"], 6),
                "dist_m": round(s["distance_from_origin_m"], 1),
            }
            for s in fallback_stops
        ]

    start_lat, start_lon = interpolate_shape_point(shape.lats, shape.lons, shape.cum_dist_m, start_m)
    points: list[dict] = [{"lat": round(start_lat, 6), "lon": round(start_lon, 6), "dist_m": 0.0}]
    last_kept_m = start_m

    for lat, lon, cd in zip(shape.lats, shape.lons, shape.cum_dist_m):
        if cd <= start_m or cd >= end_m:
            continue
        if (cd - last_kept_m) < min_spacing_m:
            continue
        points.append(
            {
                "lat": round(float(lat), 6),
                "lon": round(float(lon), 6),
                "dist_m": round(float(cd - start_m), 1),
            }
        )
        last_kept_m = float(cd)

    end_lat, end_lon = interpolate_shape_point(shape.lats, shape.lons, shape.cum_dist_m, end_m)
    points.append(
        {
            "lat": round(end_lat, 6),
            "lon": round(end_lon, 6),
            "dist_m": round(float(end_m - start_m), 1),
        }
    )
    return points


def build_journey_route_response(
    index: GtfsIndex,
    origin_stop_id: str,
    dest_query: str = "",
    dest_stop_id: str | None = None,
    route_ids: list[str] | None = None,
) -> dict:
    """Return ordered downstream stops (with lat/lon) and clipped polyline for live journey tracking."""
    if origin_stop_id not in index.stops:
        return {"error": f"Unknown origin_stop_id '{origin_stop_id}'.", "routes": []}

    dest_stop_ids: set[str] = set()
    if dest_stop_id and dest_stop_id in index.stops:
        dest_stop_ids.add(dest_stop_id)
    if dest_query.strip():
        dest_stop_ids |= index.resolve_destination_stop_ids(dest_query)
    if not dest_stop_ids:
        return {"error": "No matching destination stop found.", "routes": []}

    origin_ids = index.get_same_direction_origin_ids(origin_stop_id) or [origin_stop_id]
    matches: list[tuple[RoutePattern, int, int]] = []
    seen_route_ids: set[str] = set()
    for oid in origin_ids:
        for pat, oi, di in index.find_matching_routes(oid, dest_stop_ids):
            if pat.route_id not in seen_route_ids:
                # Prefer exact dest_stop_id if it appears downstream of oi on this pattern
                best_di = di
                if dest_stop_id and dest_stop_id in pat.stop_index:
                    exact_di = pat.stop_index[dest_stop_id]
                    if exact_di > oi:
                        best_di = exact_di
                matches.append((pat, oi, best_di))
                seen_route_ids.add(pat.route_id)

    if not matches:
        return {"error": "No direct route found between selected stops.", "routes": []}

    requested_order = {rid: idx for idx, rid in enumerate(route_ids or [])}
    if requested_order:
        filtered = [m for m in matches if m[0].route_id in requested_order]
        if filtered:
            matches = filtered
        matches.sort(key=lambda m: (requested_order.get(m[0].route_id, 9999), m[2] - m[1]))
    else:
        matches.sort(key=lambda m: m[2] - m[1])

    routes_out: list[dict] = []
    for pat, oi, di in matches[:6]:
        route_info = index.routes.get(pat.route_id)
        if route_info is None:
            continue
        origin_dist_m = pat.stop_dists_m[oi]
        dest_dist_m = pat.stop_dists_m[di]
        stops_out: list[dict] = []
        for seq_idx, idx in enumerate(range(oi, di + 1)):
            sid = pat.stop_ids[idx]
            stop = index.stops.get(sid)
            if stop is None:
                continue
            stops_out.append(
                {
                    "stop_id": sid,
                    "name": stop.name,
                    "lat": round(stop.lat, 6),
                    "lon": round(stop.lon, 6),
                    "sequence": seq_idx + 1,
                    "distance_from_origin_m": round(max(0.0, pat.stop_dists_m[idx] - origin_dist_m), 1),
                }
            )
        if len(stops_out) < 2:
            continue

        polyline = _clip_route_polyline(
            index=index,
            shape_id=pat.shape_id,
            start_m=origin_dist_m,
            end_m=dest_dist_m,
            fallback_stops=stops_out,
        )
        routes_out.append(
            {
                "route_id": pat.route_id,
                "route_number": route_info.display_number,
                "headsign": route_info.headsign or route_info.desc,
                "total_distance_m": round(max(0.0, dest_dist_m - origin_dist_m), 1),
                "stops": stops_out,
                "polyline": polyline,
            }
        )

    if not routes_out:
        return {"error": "No valid downstream stops found for journey.", "routes": []}

    return {
        "error": None,
        "origin_stop_id": origin_stop_id,
        "destination_query": dest_query,
        "routes": routes_out,
    }
