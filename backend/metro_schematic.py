"""Generate a pure geometric, non-overlapping schematic layout for Delhi Metro.

The schematic uses classic transit-map geometry:
- Octilinear straight lines (0°, 45°, 90°) with smooth circular corner fillets
  only at non-station bend waypoints.
- Concentric circular rings / semi-circles for the Pink Line ring and
  Magenta Line outer arc, plus a circular loop for Rapid Metro.
- Every station lies strictly on its line path (zero post-hoc repulsion
  buckling or skipped control points).
"""

from __future__ import annotations

from collections import defaultdict
import csv
import json
import math
from pathlib import Path
from typing import Any

# Preferred canonical route_short_name chains covering every Metro corridor & branch
_PRIMARY_CHAIN_KEYS: tuple[str, ...] = (
    "R_RS",   # Red: Rithala -> Shaheed Sthal
    "Y_HS",   # Yellow: Huda City Centre -> Samaypur Badli
    "B_DN",   # Blue Main: Dwarka Sec 21 -> Noida Electronic City
    "B_DV",   # Blue Branch: Dwarka Sec 21 -> Yamuna Bank -> Vaishali
    "G_IB",   # Green Main: Inderlok -> Brigadier Hoshiyar Singh
    "G_KB",   # Green Branch: Kirti Nagar -> Ashok Park Main -> Brigadier Hoshiyar Singh
    "G_DD",   # Gray: Dwarka -> Dhansa Bus Stand
    "V_KR",   # Violet: Kashmere Gate -> Raja Nahar Singh
    "P_MS",   # Pink: Majlis Park -> Shiv Vihar (Ring circle + spurs)
    "P_MM",   # Pink Ring Completion: Majlis Park -> Yamuna Vihar -> Maujpur - Babarpur
    "M_JB",   # Magenta: Janak Puri West -> Botanical Garden (Concentric outer arc)
    "M_JK",   # Magenta West Extension: Krishna Park Extension -> Janak Puri West
    "M_DM",   # Magenta North Phase 4: Deepali Chowk -> Majlis Park
    "O_DN",   # Airport Express: Dwarka Sec 21 -> New Delhi
    "A_NN",   # Aqua North: Noida Sec 51 -> Noida Sec 142
    "A_ND",   # Aqua South: Noida Sec 142 -> Depot Station
    "R_SP",   # Rapid Metro: Sector 55-56 -> Sikanderpur -> Phase 3 loop
)

# 8 candidate label directions (dx, dy) in normalized screen space (y down)
_ANCHOR_DIRS: tuple[tuple[float, float], ...] = (
    (1.0, 0.0),       # 0: E
    (0.75, -0.75),    # 1: NE
    (0.0, -1.0),      # 2: N
    (-0.75, -0.75),   # 3: NW
    (-1.0, 0.0),      # 4: W
    (-0.75, 0.75),    # 5: SW
    (0.0, 1.0),       # 6: S
    (0.75, 0.75),     # 7: SE
)

_CX = 520.0
_CY = 390.0
_R_PINK = 205.0
_R_MAG = 300.0


def _dist(a: tuple[float, float], b: tuple[float, float]) -> float:
    return math.hypot(a[0] - b[0], a[1] - b[1])


def _solve_ray_circle(
    origin: tuple[float, float],
    unit_dir: tuple[float, float],
    center: tuple[float, float],
    radius: float,
) -> tuple[float, float]:
    """Return the forward (t > 0) intersection of ray origin + t*unit_dir with a circle."""
    ox, oy = origin[0] - center[0], origin[1] - center[1]
    ux, uy = unit_dir
    a = ux * ux + uy * uy
    b = 2.0 * (ox * ux + oy * uy)
    c = ox * ox + oy * oy - radius * radius
    disc = max(0.0, b * b - 4.0 * a * c)
    t = (-b + math.sqrt(disc)) / (2.0 * a)
    return (origin[0] + t * ux, origin[1] + t * uy)


def _circle_pt(center: tuple[float, float], radius: float, deg: float) -> tuple[float, float]:
    rad = math.radians(deg)
    return (center[0] + radius * math.cos(rad), center[1] + radius * math.sin(rad))


def _circle_deg(center: tuple[float, float], pt: tuple[float, float]) -> float:
    return math.degrees(math.atan2(pt[1] - center[1], pt[0] - center[0]))


def _unwrap_deg(start_deg: float, target_deg: float, ccw: bool) -> float:
    """Return target_deg adjusted by multiples of 360 so direction matches ccw flag."""
    d = target_deg
    if ccw:
        # In screen coords (y down), CCW means decreasing angle
        while d > start_deg:
            d -= 360.0
        while d <= start_deg - 360.0:
            d += 360.0
    else:
        while d < start_deg:
            d += 360.0
        while d >= start_deg + 360.0:
            d -= 360.0
    return d


def _sample_arc_points(
    center: tuple[float, float],
    radius: float,
    start_deg: float,
    end_deg: float,
    step_deg: float = 2.5,
) -> list[tuple[float, float]]:
    span = abs(end_deg - start_deg)
    n = max(2, int(math.ceil(span / step_deg)))
    return [
        _circle_pt(center, radius, start_deg + (end_deg - start_deg) * (i / n))
        for i in range(n + 1)
    ]


def _fillet_corner(
    p_prev: tuple[float, float],
    p_corner: tuple[float, float],
    p_next: tuple[float, float],
    radius: float = 18.0,
    steps: int = 8,
) -> list[tuple[float, float]]:
    """Return smooth quadratic Bezier arc replacing a sharp non-station corner."""
    d1 = _dist(p_prev, p_corner)
    d2 = _dist(p_corner, p_next)
    if d1 < 1e-3 or d2 < 1e-3:
        return [p_corner]
    r = min(radius, d1 * 0.42, d2 * 0.42)
    q1 = (
        p_corner[0] + (p_prev[0] - p_corner[0]) * (r / d1),
        p_corner[1] + (p_prev[1] - p_corner[1]) * (r / d1),
    )
    q2 = (
        p_corner[0] + (p_next[0] - p_corner[0]) * (r / d2),
        p_corner[1] + (p_next[1] - p_corner[1]) * (r / d2),
    )
    pts: list[tuple[float, float]] = [q1]
    for s in range(1, steps):
        u = s / steps
        inv = 1.0 - u
        pts.append(
            (
                inv * inv * q1[0] + 2.0 * inv * u * p_corner[0] + u * u * q2[0],
                inv * inv * q1[1] + 2.0 * inv * u * p_corner[1] + u * u * q2[1],
            )
        )
    pts.append(q2)
    return pts


def _place_on_polyline(
    vertices: list[tuple[float, float]],
    station_ids: list[str],
    pos: dict[str, tuple[float, float]],
    fillet_indices: set[int] | None = None,
    fillet_radius: float = 18.0,
) -> list[tuple[float, float]]:
    """Place stations evenly along a piecewise-linear path, returning smooth render points.

    If `fillet_indices` is given, each vertex index in that set is rounded via a
    quadratic corner fillet and stations are placed evenly along the filleted path
    so every station remains strictly on the rendered curve.
    """
    if fillet_indices:
        dense: list[tuple[float, float]] = [vertices[0]]
        for i in range(1, len(vertices) - 1):
            if i in fillet_indices:
                dense.extend(_fillet_corner(vertices[i - 1], vertices[i], vertices[i + 1], radius=fillet_radius))
            else:
                dense.append(vertices[i])
        dense.append(vertices[-1])
        path_pts = dense
    else:
        path_pts = list(vertices)

    cum = [0.0]
    for i in range(1, len(path_pts)):
        cum.append(cum[-1] + _dist(path_pts[i - 1], path_pts[i]))
    total = cum[-1]

    n = len(station_ids)
    if n == 1 or total < 1e-6:
        pos[station_ids[0]] = path_pts[0]
        return path_pts

    for idx, sid in enumerate(station_ids):
        target = (idx / (n - 1)) * total
        if idx == 0:
            pos[sid] = path_pts[0]
        elif idx == n - 1:
            pos[sid] = path_pts[-1]
        else:
            for seg_i in range(1, len(cum)):
                if cum[seg_i] >= target - 1e-9:
                    seg_len = cum[seg_i] - cum[seg_i - 1]
                    u = 0.0 if seg_len < 1e-9 else (target - cum[seg_i - 1]) / seg_len
                    u = max(0.0, min(1.0, u))
                    pos[sid] = (
                        path_pts[seg_i - 1][0] + u * (path_pts[seg_i][0] - path_pts[seg_i - 1][0]),
                        path_pts[seg_i - 1][1] + u * (path_pts[seg_i][1] - path_pts[seg_i - 1][1]),
                    )
                    break

    return path_pts


def _place_on_arc(
    center: tuple[float, float],
    radius: float,
    start_deg: float,
    end_deg: float,
    station_ids: list[str],
    pos: dict[str, tuple[float, float]],
) -> list[tuple[float, float]]:
    """Place stations at equal angular intervals along a circular arc."""
    n = len(station_ids)
    for idx, sid in enumerate(station_ids):
        frac = 0.0 if n <= 1 else idx / (n - 1)
        deg = start_deg + frac * (end_deg - start_deg)
        pos[sid] = _circle_pt(center, radius, deg)
    return _sample_arc_points(center, radius, start_deg, end_deg)


def _append_pts(dst: list[tuple[float, float]], seg: list[tuple[float, float]]) -> None:
    if not seg:
        return
    if not dst:
        dst.extend(seg)
    elif _dist(dst[-1], seg[0]) < 1e-3:
        dst.extend(seg[1:])
    else:
        dst.extend(seg)


def _extract_line_chains(gtfs_dir: Path) -> list[dict[str, Any]]:
    """Read canonical station sequences per line & branch from DMRC static GTFS."""
    routes_meta: dict[str, tuple[str, str]] = {}
    with (gtfs_dir / "routes.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            short = row.get("route_short_name", "").strip()
            long_name = row.get("route_long_name", "").strip()
            if short in _PRIMARY_CHAIN_KEYS:
                routes_meta[row["route_id"].strip()] = (short, long_name)

    route_trip: dict[str, str] = {}
    with (gtfs_dir / "trips.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            rid = row["route_id"].strip()
            if rid in routes_meta and rid not in route_trip:
                route_trip[rid] = row["trip_id"].strip()

    want_trips = set(route_trip.values())
    trip_stops: dict[str, list[tuple[int, str]]] = defaultdict(list)
    with (gtfs_dir / "stop_times.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            tid = row["trip_id"].strip()
            if tid in want_trips:
                trip_stops[tid].append((int(row["stop_sequence"]), row["stop_id"].strip()))

    by_short: dict[str, tuple[str, list[str]]] = {}
    for rid, (short, long_name) in routes_meta.items():
        seq = sorted(trip_stops.get(route_trip.get(rid, ""), []))
        sids = [sid for _, sid in seq]
        if len(sids) >= 2:
            line_key = long_name.split("_", 1)[0].strip().upper()
            by_short[short] = (line_key, sids)

    chains: list[dict[str, Any]] = []
    # Merge Aqua A_NN + A_ND into a single continuous line
    if "A_NN" in by_short and "A_ND" in by_short:
        a_nn = by_short["A_NN"][1]
        a_nd = by_short["A_ND"][1]
        merged_aqua = a_nn + (a_nd[1:] if a_nd and a_nd[0] == a_nn[-1] else a_nd)
        chains.append({"chain_id": "AQUA_MAIN", "line_key": "AQUA", "station_ids": merged_aqua})

    for short in ("R_RS", "Y_HS", "B_DN", "G_IB", "G_DD", "V_KR", "P_MS", "P_MM", "M_DM", "O_DN", "R_SP"):
        if short in by_short:
            lk, sids = by_short[short]
            chains.append({"chain_id": short, "line_key": lk, "station_ids": sids})

    # Merge Magenta West extension (M_JK: Krishna Park Extension -> Janak Puri West) into M_JB
    if "M_JB" in by_short:
        lk, jb_sids = by_short["M_JB"]
        if "M_JK" in by_short:
            jk_sids = by_short["M_JK"][1]
            if jk_sids and jb_sids and jk_sids[-1] == jb_sids[0]:
                jb_sids = jk_sids[:-1] + jb_sids
        chains.append({"chain_id": "M_JB", "line_key": lk, "station_ids": jb_sids})

    # Blue branch tail: from Yamuna Bank -> Vaishali
    if "B_DV" in by_short and "B_DN" in by_short:
        dn_set = set(by_short["B_DN"][1])
        dv_sids = by_short["B_DV"][1]
        fork_idx = 0
        for i, sid in enumerate(dv_sids):
            if sid in dn_set:
                fork_idx = i
        if fork_idx < len(dv_sids) - 1:
            chains.append(
                {
                    "chain_id": "B_DV_BRANCH",
                    "line_key": "BLUE",
                    "station_ids": dv_sids[fork_idx:],
                }
            )

    # Green branch tail: from Kirti Nagar -> Ashok Park Main
    if "G_KB" in by_short and "G_IB" in by_short:
        ib_set = set(by_short["G_IB"][1])
        kb_sids = by_short["G_KB"][1]
        fork_idx = len(kb_sids) - 1
        for i, sid in enumerate(kb_sids):
            if sid in ib_set:
                fork_idx = i
                break
        if fork_idx > 0:
            chains.append(
                {
                    "chain_id": "G_KB_BRANCH",
                    "line_key": "GREEN",
                    "station_ids": kb_sids[: fork_idx + 1],
                }
            )

    return chains


def _build_geometric_network(
    chains: list[dict[str, Any]],
    stations: dict[str, Any],
) -> tuple[dict[str, tuple[float, float]], dict[str, list[tuple[float, float]]]]:
    """Build exact octilinear + circular schematic coordinates and line polylines."""
    name_to_sid: dict[str, str] = {st.name: sid for sid, st in stations.items()}
    chain_map: dict[str, list[str]] = {c["chain_id"]: c["station_ids"] for c in chains}

    # Verify all expected DMRC chains & key hubs exist; otherwise caller uses fallback
    required_chains = {
        "R_RS", "Y_HS", "B_DN", "B_DV_BRANCH", "G_IB", "G_KB_BRANCH",
        "G_DD", "V_KR", "P_MS", "M_JB", "O_DN", "AQUA_MAIN", "R_SP",
    }
    if not required_chains.issubset(chain_map.keys()):
        return {}, {}

    center = (_CX, _CY)
    inv_sqrt2 = 1.0 / math.sqrt(2.0)

    # Exact geometric hub coordinates
    pt_kashmere_gate = (_CX, 265.0)
    pt_inderlok = (425.0, 265.0)
    pt_new_delhi = (_CX, 340.0)
    pt_rajiv_chowk = (_CX, _CY)
    pt_central_sec = (_CX, 462.0)
    pt_kirti_nagar = (380.0, _CY)
    pt_mandi_house = (585.0, _CY)
    pt_yamuna_bank = (650.0, _CY)
    pt_ashok_park = (390.0, 285.0)

    # Exact circle-ray intersections on Pink Ring (R = 205) & Magenta Arc (R = 300)
    pt_azadpur = _solve_ray_circle(pt_kashmere_gate, (-inv_sqrt2, -inv_sqrt2), center, _R_PINK)
    pt_nsp = _solve_ray_circle(pt_inderlok, (-inv_sqrt2, -inv_sqrt2), center, _R_PINK)
    pt_welcome = (_CX + math.sqrt(_R_PINK**2 - (265.0 - _CY) ** 2), 265.0)
    pt_rajouri = (_CX - _R_PINK, _CY)
    pt_ina = (_CX, _CY + _R_PINK)
    pt_lajpat = _solve_ray_circle(pt_central_sec, (inv_sqrt2, inv_sqrt2), center, _R_PINK)
    pt_mayur_vihar = _solve_ray_circle(pt_yamuna_bank, (inv_sqrt2, inv_sqrt2), center, _R_PINK)

    pt_anand_vihar = _circle_pt(center, _R_PINK, -7.0)
    pt_karkarduma = _circle_pt(center, _R_PINK, -15.0)
    pt_south_campus = _circle_pt(center, _R_PINK, 135.0)

    pt_krishna_park = _circle_pt(center, _R_MAG, 172.0)
    pt_janakpuri_west = _solve_ray_circle(pt_rajouri, (-inv_sqrt2, inv_sqrt2), center, _R_MAG)
    pt_hauz_khas = (_CX, _CY + _R_MAG)
    pt_kalkaji = _solve_ray_circle(pt_central_sec, (inv_sqrt2, inv_sqrt2), center, _R_MAG)
    pt_botanical = _solve_ray_circle(pt_yamuna_bank, (inv_sqrt2, inv_sqrt2), center, _R_MAG)

    # Outer terminals & branch hubs
    pt_samaypur = (pt_azadpur[0] - 85.0, pt_azadpur[1] - 85.0)
    pt_rithala = (pt_nsp[0] - 85.0, pt_nsp[1] - 85.0)
    pt_shaheed_sthal = (935.0, 265.0)
    pt_majlis_park = (pt_azadpur[0], 145.0)
    pt_shiv_vihar = (pt_welcome[0], 115.0)
    pt_bahadurgarh = (40.0, 285.0)

    pt_dwarka = (130.0, pt_janakpuri_west[1])
    pt_dhansa = (42.0, pt_janakpuri_west[1])
    pt_dwarka_corner = (130.0, 555.0)
    pt_dwarka_21 = (200.0, 625.0)
    pt_dhaula_kuan = _circle_pt(center, _R_PINK + 28.0, 135.0)
    pt_o_bend_inner = (412.0, 448.0)
    pt_o_bend_outer_1 = (230.0, 655.0)
    pt_o_bend_outer_2 = (328.0, 655.0)

    pt_noida_52 = (pt_botanical[0] + 54.0, pt_botanical[1] - 54.0)
    pt_noida_ec = (pt_noida_52[0], 405.0)
    pt_vaishali = (792.0, pt_anand_vihar[1])

    pt_noida_51 = (pt_noida_52[0] + 28.0, pt_noida_52[1] + 6.0)
    pt_aqua_bend = (pt_noida_51[0], 776.0)
    pt_depot = (min(938.0, pt_aqua_bend[0] + 82.0), pt_aqua_bend[1] - 82.0)

    pt_sikanderpur = (375.0, 835.0)
    pt_huda = (305.0, 905.0)
    pt_sector_55_56 = (460.0, 920.0)
    pt_rapid_center = (318.0, 772.0)
    pt_rapid_r = 40.0

    pt_violet_bend_n = (585.0, 330.0)
    pt_violet_bend_s = (pt_kalkaji[0] + 55.0, pt_kalkaji[1] + 55.0)
    pt_raja_nahar = (pt_violet_bend_s[0], 955.0)

    pos: dict[str, tuple[float, float]] = {}
    line_pts: dict[str, list[tuple[float, float]]] = {}

    def sub(sids: list[str], start_name: str, end_name: str) -> list[str]:
        s_id = name_to_sid[start_name]
        e_id = name_to_sid[end_name]
        i0 = sids.index(s_id)
        i1 = sids.index(e_id)
        return sids[i0 : i1 + 1]

    # 1. RED LINE (45° NW Rithala -> NSP -> Inderlok, then 0° East -> Kashmere Gate -> Welcome -> Shaheed Sthal)
    r_sids = chain_map["R_RS"]
    r_pts: list[tuple[float, float]] = []
    _append_pts(r_pts, _place_on_polyline([pt_rithala, pt_nsp], sub(r_sids, "Rithala", "Netaji Subash Place"), pos))
    _append_pts(r_pts, _place_on_polyline([pt_nsp, pt_inderlok], sub(r_sids, "Netaji Subash Place", "Inderlok"), pos))
    _append_pts(r_pts, _place_on_polyline([pt_inderlok, pt_kashmere_gate], sub(r_sids, "Inderlok", "Kashmere Gate"), pos))
    _append_pts(r_pts, _place_on_polyline([pt_kashmere_gate, pt_welcome], sub(r_sids, "Kashmere Gate", "Welcome"), pos))
    _append_pts(r_pts, _place_on_polyline([pt_welcome, pt_shaheed_sthal], sub(r_sids, "Welcome", "Shaheed Sthal (New Bus Adda)"), pos))
    line_pts["R_RS"] = r_pts

    # 2. YELLOW LINE (45° NE Huda -> Sikanderpur -> Hauz Khas, 90° N -> Kashmere Gate, 45° NW -> Azadpur -> Samaypur Badli)
    y_sids = chain_map["Y_HS"]
    y_pts: list[tuple[float, float]] = []
    _append_pts(y_pts, _place_on_polyline([pt_huda, pt_sikanderpur], sub(y_sids, "Huda City Centre", "Sikanderpur"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_sikanderpur, pt_hauz_khas], sub(y_sids, "Sikanderpur", "Hauz Khas"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_hauz_khas, pt_ina], sub(y_sids, "Hauz Khas", "Dilli Haat - INA"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_ina, pt_central_sec], sub(y_sids, "Dilli Haat - INA", "Central Secretariat"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_central_sec, pt_rajiv_chowk], sub(y_sids, "Central Secretariat", "Rajiv Chowk"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_rajiv_chowk, pt_new_delhi], sub(y_sids, "Rajiv Chowk", "New Delhi"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_new_delhi, pt_kashmere_gate], sub(y_sids, "New Delhi", "Kashmere Gate"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_kashmere_gate, pt_azadpur], sub(y_sids, "Kashmere Gate", "Azadpur"), pos))
    _append_pts(y_pts, _place_on_polyline([pt_azadpur, pt_samaypur], sub(y_sids, "Azadpur", "Samaypur Badli"), pos))
    line_pts["Y_HS"] = y_pts

    # 3. BLUE MAIN (Dwarka Sec 21 -> Dwarka -> Janak Puri West -> Rajouri -> Kirti Nagar -> Rajiv Chowk -> Mandi House -> Yamuna Bank -> Mayur Vihar -> Botanical -> Noida Sec 52 -> Noida EC)
    b_sids = chain_map["B_DN"]
    b_pts: list[tuple[float, float]] = []
    _append_pts(
        b_pts,
        _place_on_polyline(
            [pt_dwarka_21, pt_dwarka_corner, pt_dwarka],
            sub(b_sids, "Dwarka Sector - 21", "Dwarka-Kakrola"),
            pos,
            fillet_indices={1},
            fillet_radius=20.0,
        ),
    )
    _append_pts(b_pts, _place_on_polyline([pt_dwarka, pt_janakpuri_west], sub(b_sids, "Dwarka-Kakrola", "Janak Puri West"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_janakpuri_west, pt_rajouri], sub(b_sids, "Janak Puri West", "Rajouri Garden"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_rajouri, pt_kirti_nagar], sub(b_sids, "Rajouri Garden", "Kirti Nagar"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_kirti_nagar, pt_rajiv_chowk], sub(b_sids, "Kirti Nagar", "Rajiv Chowk"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_rajiv_chowk, pt_mandi_house], sub(b_sids, "Rajiv Chowk", "Mandi House"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_mandi_house, pt_yamuna_bank], sub(b_sids, "Mandi House", "Yamuna Bank"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_yamuna_bank, pt_mayur_vihar], sub(b_sids, "Yamuna Bank", "Mayur Vihar-I"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_mayur_vihar, pt_botanical], sub(b_sids, "Mayur Vihar-I", "Botanical Garden"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_botanical, pt_noida_52], sub(b_sids, "Botanical Garden", "Noida Sec-52"), pos))
    _append_pts(b_pts, _place_on_polyline([pt_noida_52, pt_noida_ec], sub(b_sids, "Noida Sec-52", "Noida Electronic City"), pos))
    line_pts["B_DN"] = b_pts

    # 4. BLUE BRANCH (Yamuna Bank -> Karkarduma -> Anand Vihar -> Vaishali)
    bv_sids = chain_map["B_DV_BRANCH"]
    bv_pts: list[tuple[float, float]] = []
    _append_pts(bv_pts, _place_on_polyline([pt_yamuna_bank, pt_karkarduma], sub(bv_sids, "Yamuna Bank", "Karkarduma"), pos))
    _append_pts(bv_pts, _place_on_polyline([pt_karkarduma, pt_anand_vihar], sub(bv_sids, "Karkarduma", "Anand Vihar"), pos))
    _append_pts(bv_pts, _place_on_polyline([pt_anand_vihar, pt_vaishali], sub(bv_sids, "Anand Vihar", "Vaishali"), pos))
    line_pts["B_DV_BRANCH"] = bv_pts

    # 5. GREEN MAIN & BRANCH (Inderlok -> Ashok Park Main -> horizontal West to Bahadurgarh; Kirti Nagar -> Ashok Park Main)
    g_sids = chain_map["G_IB"]
    g_pts: list[tuple[float, float]] = []
    _append_pts(g_pts, _place_on_polyline([pt_inderlok, pt_ashok_park], sub(g_sids, "Inderlok", "Ashok Park Main"), pos))
    _append_pts(g_pts, _place_on_polyline([pt_ashok_park, pt_bahadurgarh], sub(g_sids, "Ashok Park Main", "Brigadier Hoshiyar Singh"), pos))
    line_pts["G_IB"] = g_pts

    gk_sids = chain_map["G_KB_BRANCH"]
    line_pts["G_KB_BRANCH"] = _place_on_polyline(
        [pt_kirti_nagar, pt_ashok_park],
        sub(gk_sids, "Kirti Nagar", "Ashok Park Main"),
        pos,
    )

    # 6. GRAY LINE (Dwarka -> straight West -> Dhansa Bus Stand)
    gd_sids = chain_map["G_DD"]
    line_pts["G_DD"] = _place_on_polyline(
        [pt_dwarka, pt_dhansa],
        sub(gd_sids, "Dwarka-Kakrola", "Dhansa Bus Stand"),
        pos,
    )

    # 7. VIOLET LINE (Kashmere Gate -> 45° SE + rounded 90° S -> Mandi House -> Central Secretariat -> 45° SE Lajpat -> Kalkaji -> rounded 90° S -> Raja Nahar Singh)
    v_sids = chain_map["V_KR"]
    v_pts: list[tuple[float, float]] = []
    _append_pts(
        v_pts,
        _place_on_polyline(
            [pt_kashmere_gate, pt_violet_bend_n, pt_mandi_house],
            sub(v_sids, "Kashmere Gate", "Mandi House"),
            pos,
            fillet_indices={1},
            fillet_radius=20.0,
        ),
    )
    _append_pts(v_pts, _place_on_polyline([pt_mandi_house, pt_central_sec], sub(v_sids, "Mandi House", "Central Secretariat"), pos))
    _append_pts(v_pts, _place_on_polyline([pt_central_sec, pt_lajpat], sub(v_sids, "Central Secretariat", "Lajpat Nagar"), pos))
    _append_pts(v_pts, _place_on_polyline([pt_lajpat, pt_kalkaji], sub(v_sids, "Lajpat Nagar", "Kalkaji Mandir"), pos))
    _append_pts(
        v_pts,
        _place_on_polyline(
            [pt_kalkaji, pt_violet_bend_s, pt_raja_nahar],
            sub(v_sids, "Kalkaji Mandir", "Raja Nahar Singh"),
            pos,
            fillet_indices={1},
            fillet_radius=24.0,
        ),
    )
    line_pts["V_KR"] = v_pts

    # 8. PINK LINE (Majlis Park -> Azadpur vertical spur, true Ring Circle CCW Azadpur -> Welcome, Welcome -> Shiv Vihar vertical spur)
    p_sids = chain_map["P_MS"]
    p_pts: list[tuple[float, float]] = []
    _append_pts(p_pts, _place_on_polyline([pt_majlis_park, pt_azadpur], sub(p_sids, "Majlis Park", "Azadpur"), pos))

    pink_ring_stops = [
        ("Azadpur", pt_azadpur),
        ("Netaji Subash Place", pt_nsp),
        ("Rajouri Garden", pt_rajouri),
        ("Durgabai Deshmukh South Campus", pt_south_campus),
        ("Dilli Haat - INA", pt_ina),
        ("Lajpat Nagar", pt_lajpat),
        ("Mayur Vihar-I", pt_mayur_vihar),
        ("Anand Vihar", pt_anand_vihar),
        ("Karkarduma", pt_karkarduma),
        ("Welcome", pt_welcome),
    ]
    for k in range(len(pink_ring_stops) - 1):
        s_name, s_pt = pink_ring_stops[k]
        e_name, e_pt = pink_ring_stops[k + 1]
        a0 = _circle_deg(center, s_pt)
        a1 = _unwrap_deg(a0, _circle_deg(center, e_pt), ccw=True)
        _append_pts(p_pts, _place_on_arc(center, _R_PINK, a0, a1, sub(p_sids, s_name, e_name), pos))

    _append_pts(p_pts, _place_on_polyline([pt_welcome, pt_shiv_vihar], sub(p_sids, "Welcome", "Shiv Vihar"), pos))
    line_pts["P_MS"] = p_pts

    # 8b. PINK LINE RING COMPLETION (Majlis Park -> Burari -> ... -> Yamuna Vihar -> Maujpur - Babarpur)
    if "P_MM" in chain_map:
        p_mm_sids = chain_map["P_MM"]
        pt_maujpur = pos[name_to_sid["Maujpur - Babarpur"]]
        pt_pink_ring_bend = (pt_welcome[0] - (pt_maujpur[1] - pt_majlis_park[1]), pt_majlis_park[1])
        line_pts["P_MM"] = _place_on_polyline(
            [pt_majlis_park, pt_pink_ring_bend, pt_maujpur],
            p_mm_sids,
            pos,
            fillet_indices={1},
            fillet_radius=24.0,
        )

    # 9. MAGENTA LINE (Concentric outer semi-circle R = 300: Krishna Park Ext -> Janak Puri West -> Hauz Khas -> Kalkaji Mandir -> Botanical Garden)
    m_sids = chain_map["M_JB"]
    m_pts: list[tuple[float, float]] = []
    mag_stops = [
        ("Krishna Park Extension", pt_krishna_park),
        ("Janak Puri West", pt_janakpuri_west),
        ("Hauz Khas", pt_hauz_khas),
        ("Kalkaji Mandir", pt_kalkaji),
        ("Botanical Garden", pt_botanical),
    ]
    if name_to_sid.get("Krishna Park Extension") not in m_sids:
        mag_stops = mag_stops[1:]
    for k in range(len(mag_stops) - 1):
        s_name, s_pt = mag_stops[k]
        e_name, e_pt = mag_stops[k + 1]
        a0 = _circle_deg(center, s_pt)
        a1 = _unwrap_deg(a0, _circle_deg(center, e_pt), ccw=True)
        _append_pts(m_pts, _place_on_arc(center, _R_MAG, a0, a1, sub(m_sids, s_name, e_name), pos))
    line_pts["M_JB"] = m_pts

    # 9b. MAGENTA LINE NORTH PHASE 4 (Deepali Chowk -> Madhuban Chowk -> Haiderpur Badli Mor -> Majlis Park)
    if "M_DM" in chain_map:
        m_dm_sids = chain_map["M_DM"]
        pt_madhuban = pos[name_to_sid["Madhuban Chowk"]]
        pt_haiderpur_bm = pos[name_to_sid["Haiderpur Badli Mor"]]
        pt_deepali = (pt_madhuban[0] - 32.0, pt_madhuban[1] + 32.0)
        m_dm_pts: list[tuple[float, float]] = []
        _append_pts(m_dm_pts, _place_on_polyline([pt_deepali, pt_madhuban], sub(m_dm_sids, "Deepali Chowk", "Madhuban Chowk"), pos))
        _append_pts(m_dm_pts, _place_on_polyline([pt_madhuban, pt_haiderpur_bm], sub(m_dm_sids, "Madhuban Chowk", "Haiderpur Badli Mor"), pos))
        _append_pts(m_dm_pts, _place_on_polyline([pt_haiderpur_bm, pt_majlis_park], sub(m_dm_sids, "Haiderpur Badli Mor", "Majlis Park"), pos))
        line_pts["M_DM"] = m_dm_pts

    # 10. AIRPORT EXPRESS (Dwarka Sec 21 -> rounded 0°/45° -> Dhaula Kuan -> rounded 45° NE -> New Delhi)
    o_sids = chain_map["O_DN"]
    o_pts: list[tuple[float, float]] = []
    _append_pts(
        o_pts,
        _place_on_polyline(
            [pt_dwarka_21, pt_o_bend_outer_1, pt_o_bend_outer_2, pt_dhaula_kuan],
            sub(o_sids, "Dwarka Sector - 21", "Dhaula Kuan"),
            pos,
            fillet_indices={1, 2},
            fillet_radius=20.0,
        ),
    )
    _append_pts(
        o_pts,
        _place_on_polyline(
            [pt_dhaula_kuan, pt_o_bend_inner, pt_new_delhi],
            sub(o_sids, "Dhaula Kuan", "New Delhi"),
            pos,
            fillet_indices={1},
            fillet_radius=22.0,
        ),
    )
    line_pts["O_DN"] = o_pts

    # 11. AQUA LINE (Noida Sector 51 -> straight South -> rounded corner -> 45° NE -> Depot Station)
    a_sids = chain_map["AQUA_MAIN"]
    line_pts["AQUA_MAIN"] = _place_on_polyline(
        [pt_noida_51, pt_aqua_bend, pt_depot],
        a_sids,
        pos,
        fillet_indices={1},
        fillet_radius=24.0,
    )

    # 12. RAPID METRO (45° NW stem Sector 55-56 -> Sikanderpur, then smooth circular loop -> Phase 3)
    rp_sids = chain_map["R_SP"]
    rp_pts: list[tuple[float, float]] = []
    _append_pts(rp_pts, _place_on_polyline([pt_sector_55_56, pt_sikanderpur], sub(rp_sids, "Sector 55-56 (Rapid Metro)", "Sikanderpur"), pos))
    # Entry on circle at 45° (SE side of loop circle, facing Sikanderpur)
    loop_entry_deg = 45.0
    pt_rapid_entry = _circle_pt(pt_rapid_center, pt_rapid_r, loop_entry_deg)
    _append_pts(rp_pts, [pt_sikanderpur, pt_rapid_entry])
    # Place Sikanderpur (Rapid Metro) -> ... -> Phase 3 evenly around a 295° CCW circle arc
    loop_sids = sub(rp_sids, "Sikanderpur (Rapid Metro)", "Phase 3 (Rapid Metro)")
    _append_pts(
        rp_pts,
        _place_on_arc(
            pt_rapid_center,
            pt_rapid_r,
            loop_entry_deg,
            loop_entry_deg - 295.0,
            loop_sids,
            pos,
        ),
    )
    line_pts["R_SP"] = rp_pts

    return pos, line_pts


def _build_fallback_layout(
    chains: list[dict[str, Any]],
    stations: dict[str, Any],
) -> tuple[dict[str, tuple[float, float]], dict[str, list[tuple[float, float]]]]:
    """Simple fallback radial layout for synthetic/non-DMRC GTFS test inputs."""
    pos: dict[str, tuple[float, float]] = {}
    lats = [st.lat for st in stations.values()] or [28.6]
    lons = [st.lon for st in stations.values()] or [77.2]
    c_lat = sum(lats) / len(lats)
    c_lon = sum(lons) / len(lons)
    cos_lat = math.cos(math.radians(c_lat))
    raw: dict[str, tuple[float, float]] = {}
    for sid, st in stations.items():
        raw[sid] = ((st.lon - c_lon) * 111.32 * cos_lat, -(st.lat - c_lat) * 110.57)
    xs = [p[0] for p in raw.values()]
    ys = [p[1] for p in raw.values()]
    span = max(1e-3, max(max(xs) - min(xs), max(ys) - min(ys)))
    scale = 880.0 / span
    mx = 0.5 * (min(xs) + max(xs))
    my = 0.5 * (min(ys) + max(ys))
    for sid, (rx, ry) in raw.items():
        pos[sid] = (round(500.0 + (rx - mx) * scale, 2), round(500.0 + (ry - my) * scale, 2))
    line_pts: dict[str, list[tuple[float, float]]] = {}
    for ch in chains:
        line_pts[ch["chain_id"]] = [pos[sid] for sid in ch["station_ids"] if sid in pos]
    return pos, line_pts


def build_schematic_layout(
    gtfs_dir: Path,
    stations: dict[str, Any],
    line_meta_lookup: dict[str, tuple[str, str]],
) -> dict[str, Any]:
    """Build a pure geometric, non-overlapping schematic map layout in [40..960] canvas space."""
    chains = _extract_line_chains(gtfs_dir)

    terminal_ids: set[str] = set()
    station_chains: dict[str, set[str]] = defaultdict(set)
    for ch in chains:
        sids = ch["station_ids"]
        if sids:
            terminal_ids.add(sids[0])
            terminal_ids.add(sids[-1])
        for sid in sids:
            station_chains[sid].add(ch["line_key"])

    interchange_ids = {
        sid
        for sid, st in stations.items()
        if st.is_interchange or len(station_chains.get(sid, set())) > 1
    }

    norm_pos, line_pts = _build_geometric_network(chains, stations)
    if not norm_pos or len(norm_pos) < len(stations):
        norm_pos, line_pts = _build_fallback_layout(chains, stations)

    # Round final coordinates cleanly within [0..1000]
    norm_pos = {
        sid: (round(pt[0], 2), round(pt[1], 2))
        for sid, pt in norm_pos.items()
    }

    schematic_lines: list[dict[str, Any]] = []
    for ch in chains:
        cid = ch["chain_id"]
        lk = ch["line_key"]
        name, color_hex = line_meta_lookup.get(lk, (lk.title(), "#0284C7"))
        pts = line_pts.get(cid, [norm_pos[sid] for sid in ch["station_ids"] if sid in norm_pos])
        schematic_lines.append(
            {
                "chain_id": cid,
                "line_key": lk,
                "name": name,
                "color_hex": color_hex,
                "station_ids": ch["station_ids"],
                "points": [[round(pt[0], 2), round(pt[1], 2)] for pt in pts],
            }
        )

    # Compute priority_tier & collision-aware label_anchor per station
    tier2_ids: set[str] = set()
    for ch in chains:
        sids = ch["station_ids"]
        for i, sid in enumerate(sids):
            if i % 4 == 0 and sid not in interchange_ids and sid not in terminal_ids:
                tier2_ids.add(sid)

    incident_dirs: dict[str, list[tuple[float, float]]] = defaultdict(list)
    for ch in chains:
        sids = ch["station_ids"]
        for i, sid in enumerate(sids):
            p = norm_pos.get(sid)
            if p is None:
                continue
            for nb_i in (i - 1, i + 1):
                if 0 <= nb_i < len(sids):
                    np = norm_pos.get(sids[nb_i])
                    if np is not None:
                        dx, dy = np[0] - p[0], np[1] - p[1]
                        d = math.hypot(dx, dy)
                        if d > 1e-3:
                            incident_dirs[sid].append((dx / d, dy / d))

    station_layout: dict[str, dict[str, Any]] = {}
    for sid, st in stations.items():
        sx, sy = norm_pos.get(sid, (500.0, 500.0))
        is_term = sid in terminal_ids
        is_inter = sid in interchange_ids
        if is_term or is_inter:
            tier = 1
        elif sid in tier2_ids or "airport" in st.name.lower():
            tier = 2
        else:
            tier = 3

        inc = incident_dirs.get(sid, [])
        best_anchor = 0
        best_score = -1e9
        for a_idx, (ax, ay) in enumerate(_ANCHOR_DIRS):
            norm_a = math.hypot(ax, ay)
            ux, uy = ax / norm_a, ay / norm_a
            track_clear = min((1.0 - abs(ux * tx + uy * ty) for tx, ty in inc), default=1.0)
            horiz_bonus = 0.14 if a_idx in (0, 4) else (0.08 if a_idx in (1, 3, 5, 7) else 0.0)
            edge_bonus = 0.0
            if sx < 140 and ux < 0:
                edge_bonus -= 0.8
            if sx > 860 and ux > 0:
                edge_bonus -= 0.8
            if sy < 110 and uy < 0:
                edge_bonus -= 0.8
            if sy > 890 and uy > 0:
                edge_bonus -= 0.8
            score = track_clear * 2.0 + horiz_bonus + edge_bonus
            if score > best_score:
                best_score = score
                best_anchor = a_idx

        station_layout[sid] = {
            "x": sx,
            "y": sy,
            "priority_tier": tier,
            "is_terminal": is_term,
            "is_interchange": is_inter,
            "label_anchor": best_anchor,
        }

    return {
        "canvas_width": 1000.0,
        "canvas_height": 1000.0,
        "lines": schematic_lines,
        "stations": station_layout,
    }


def save_schematic_json(layout: dict[str, Any], out_path: Path) -> None:
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(layout, separators=(",", ":")), encoding="utf-8")
