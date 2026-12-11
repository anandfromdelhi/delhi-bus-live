"""Generate a simplified, smooth, non-overlapping schematic layout for Delhi Metro."""

from __future__ import annotations

from collections import defaultdict
import csv
import json
import math
from pathlib import Path
from typing import Any

# Central reference: Rajiv Chowk (Connaught Place)
_CENTER_LAT = 28.6329
_CENTER_LON = 77.2196
_COS_LAT = math.cos(math.radians(_CENTER_LAT))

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
    "P_MS",   # Pink: Majlis Park -> Shiv Vihar (Ring arc)
    "M_JB",   # Magenta: Janak Puri West -> Botanical Garden
    "O_DN",   # Airport Express: Dwarka Sec 21 -> New Delhi
    "A_NN",   # Aqua North: Noida Sec 51 -> Noida Sec 142
    "A_ND",   # Aqua South: Noida Sec 142 -> Depot Station
    "R_SP",   # Rapid Metro: Sector 55-56 -> Phase 3
)

_CURVED_LINES = {"PINK", "MAGENTA", "RAPID"}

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


def _dist(a: tuple[float, float], b: tuple[float, float]) -> float:
    return math.hypot(a[0] - b[0], a[1] - b[1])


def _catmull_rom(
    p0: tuple[float, float],
    p1: tuple[float, float],
    p2: tuple[float, float],
    p3: tuple[float, float],
    t: float,
) -> tuple[float, float]:
    t2 = t * t
    t3 = t2 * t
    x = 0.5 * (
        (2.0 * p1[0])
        + (-p0[0] + p2[0]) * t
        + (2.0 * p0[0] - 5.0 * p1[0] + 4.0 * p2[0] - p3[0]) * t2
        + (-p0[0] + 3.0 * p1[0] - 3.0 * p2[0] + p3[0]) * t3
    )
    y = 0.5 * (
        (2.0 * p1[1])
        + (-p0[1] + p2[1]) * t
        + (2.0 * p0[1] - 5.0 * p1[1] + 4.0 * p2[1] - p3[1]) * t2
        + (-p0[1] + 3.0 * p1[1] - 3.0 * p2[1] + p3[1]) * t3
    )
    return (x, y)


def _round_polyline_corners(
    pts: list[tuple[float, float]],
    corner_ratio: float = 0.28,
    arc_steps: int = 4,
) -> list[tuple[float, float]]:
    """Replace sharp polyline corners with smooth quadratic Bezier fillets."""
    if len(pts) <= 2:
        return list(pts)
    out: list[tuple[float, float]] = [pts[0]]
    for i in range(1, len(pts) - 1):
        p_prev = pts[i - 1]
        p_curr = pts[i]
        p_next = pts[i + 1]
        d1 = _dist(p_prev, p_curr)
        d2 = _dist(p_curr, p_next)
        if d1 < 1e-3 or d2 < 1e-3:
            continue
        r = min(d1, d2) * corner_ratio
        r = min(r, 14.0)
        q1 = (
            p_curr[0] + (p_prev[0] - p_curr[0]) * (r / d1),
            p_curr[1] + (p_prev[1] - p_curr[1]) * (r / d1),
        )
        q2 = (
            p_curr[0] + (p_next[0] - p_curr[0]) * (r / d2),
            p_curr[1] + (p_next[1] - p_curr[1]) * (r / d2),
        )
        out.append(q1)
        for s in range(1, arc_steps):
            u = s / arc_steps
            inv = 1.0 - u
            bx = inv * inv * q1[0] + 2.0 * inv * u * p_curr[0] + u * u * q2[0]
            by = inv * inv * q1[1] + 2.0 * inv * u * p_curr[1] + u * u * q2[1]
            out.append((bx, by))
        out.append(q2)
    out.append(pts[-1])
    return out


def _sample_spline_chain(
    anchors: list[tuple[float, float]],
    samples_per_seg: int = 8,
) -> list[tuple[float, float]]:
    """Sample a smooth Catmull-Rom spline passing through all anchor points."""
    if len(anchors) <= 2:
        return list(anchors)
    pts: list[tuple[float, float]] = []
    n = len(anchors)
    for i in range(n - 1):
        p0 = anchors[max(0, i - 1)]
        p1 = anchors[i]
        p2 = anchors[i + 1]
        p3 = anchors[min(n - 1, i + 2)]
        for s in range(samples_per_seg):
            pts.append(_catmull_rom(p0, p1, p2, p3, s / samples_per_seg))
    pts.append(anchors[-1])
    return pts


def _point_along_polyline(
    pts: list[tuple[float, float]],
    frac: float,
) -> tuple[float, float]:
    if not pts:
        return (500.0, 500.0)
    if len(pts) == 1 or frac <= 0.0:
        return pts[0]
    if frac >= 1.0:
        return pts[-1]
    cum = [0.0]
    for i in range(1, len(pts)):
        cum.append(cum[-1] + _dist(pts[i - 1], pts[i]))
    total = cum[-1]
    if total < 1e-6:
        return pts[0]
    target = frac * total
    for i in range(1, len(cum)):
        if cum[i] >= target:
            seg_len = cum[i] - cum[i - 1]
            if seg_len < 1e-6:
                return pts[i]
            u = (target - cum[i - 1]) / seg_len
            return (
                pts[i - 1][0] + u * (pts[i][0] - pts[i - 1][0]),
                pts[i - 1][1] + u * (pts[i][1] - pts[i - 1][1]),
            )
    return pts[-1]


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

    for short in ("R_RS", "Y_HS", "B_DN", "G_IB", "G_DD", "V_KR", "P_MS", "M_JB", "O_DN", "R_SP"):
        if short in by_short:
            lk, sids = by_short[short]
            chains.append({"chain_id": short, "line_key": lk, "station_ids": sids})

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

    # Green branch tail: from Ashok Park Main -> Kirti Nagar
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


def build_schematic_layout(
    gtfs_dir: Path,
    stations: dict[str, Any],
    line_meta_lookup: dict[str, tuple[str, str]],
) -> dict[str, Any]:
    """Build a simplified, smooth, non-overlapping schematic map layout in [40..960] canvas space."""
    chains = _extract_line_chains(gtfs_dir)

    # Identify terminals & interchanges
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

    # 1. Initial radially-compressed projection around Rajiv Chowk
    anchor_pos: dict[str, tuple[float, float]] = {}
    pos: dict[str, list[float]] = {}
    for sid, st in stations.items():
        dx_km = (st.lon - _CENTER_LON) * 111.32 * _COS_LAT
        dy_km = -(st.lat - _CENTER_LAT) * 110.57
        r = math.hypot(dx_km, dy_km)
        if r < 1e-4:
            sx, sy = 0.0, 0.0
        else:
            r_new = (r ** 0.64) * 56.0
            scale = r_new / r
            sx, sy = dx_km * scale, dy_km * scale
        anchor_pos[sid] = (sx, sy)
        pos[sid] = [sx, sy]

    # Fix zero-gap overlapping GTFS stops (e.g. Bhikaji Cama Place & Sarojini Nagar) before relaxation
    for ch in chains:
        sids = ch["station_ids"]
        for i in range(1, len(sids) - 1):
            p_prev = pos[sids[i - 1]]
            p_curr = pos[sids[i]]
            p_next = pos[sids[i + 1]]
            if math.hypot(p_curr[0] - p_prev[0], p_curr[1] - p_prev[1]) < 4.0:
                pos[sids[i]][0] = 0.5 * (p_prev[0] + p_next[0])
                pos[sids[i]][1] = 0.5 * (p_prev[1] + p_next[1])
                anchor_pos[sids[i]] = (pos[sids[i]][0], pos[sids[i]][1])

    # 2. Force-directed relaxation: enforce minimum node separation & even chain spacing
    all_sids = list(stations.keys())
    edges: list[tuple[str, str]] = []
    for ch in chains:
        sids = ch["station_ids"]
        for i in range(len(sids) - 1):
            edges.append((sids[i], sids[i + 1]))

    min_sep = 23.0
    ideal_edge = 24.0
    for _ in range(42):
        forces: dict[str, list[float]] = {sid: [0.0, 0.0] for sid in all_sids}
        # Mild anchor tether keeps Delhi's compass topology faithful
        for sid in all_sids:
            ax, ay = anchor_pos[sid]
            cx, cy = pos[sid]
            tether = 0.16 if (sid in interchange_ids or sid in terminal_ids) else 0.06
            forces[sid][0] += (ax - cx) * tether
            forces[sid][1] += (ay - cy) * tether

        # Chain edge springs
        for u, v in edges:
            dx = pos[v][0] - pos[u][0]
            dy = pos[v][1] - pos[u][1]
            d = math.hypot(dx, dy)
            if d < 1e-4:
                dx, dy, d = 1.0, 0.0, 1.0
            diff = (d - ideal_edge) * 0.18
            fx = (dx / d) * diff
            fy = (dy / d) * diff
            forces[u][0] += fx
            forces[u][1] += fy
            forces[v][0] -= fx
            forces[v][1] -= fy

        # Pairwise repulsion so no two stations sit on top of each other
        for i in range(len(all_sids)):
            u = all_sids[i]
            ux, uy = pos[u]
            for j in range(i + 1, len(all_sids)):
                v = all_sids[j]
                dx = pos[v][0] - ux
                dy = pos[v][1] - uy
                d2 = dx * dx + dy * dy
                if d2 < min_sep * min_sep:
                    d = math.sqrt(d2) if d2 > 1e-5 else 0.01
                    push = (min_sep - d) * 0.42
                    fx = (dx / d) * push
                    fy = (dy / d) * push
                    forces[u][0] -= fx
                    forces[u][1] -= fy
                    forces[v][0] += fx
                    forces[v][1] += fy

        for sid in all_sids:
            pos[sid][0] += max(-12.0, min(12.0, forces[sid][0]))
            pos[sid][1] += max(-12.0, min(12.0, forces[sid][1]))

    # 3. Smooth intermediate stops between anchor nodes on each chain
    # Fixed anchors = interchanges + terminals
    for ch in chains:
        sids = ch["station_ids"]
        lk = ch["line_key"]
        anchor_indices = [
            i
            for i, sid in enumerate(sids)
            if i == 0 or i == len(sids) - 1 or sid in interchange_ids
        ]
        if lk in _CURVED_LINES and len(anchor_indices) >= 3:
            # Add gentle midpoints on long Pink/Magenta arcs so circular shape holds
            expanded_anchors: list[int] = [anchor_indices[0]]
            for idx_pos in range(len(anchor_indices) - 1):
                a = anchor_indices[idx_pos]
                b = anchor_indices[idx_pos + 1]
                if b - a >= 6:
                    expanded_anchors.append((a + b) // 2)
                expanded_anchors.append(b)
            anchor_pts = [(pos[sids[i]][0], pos[sids[i]][1]) for i in expanded_anchors]
            spline_pts = _sample_spline_chain(anchor_pts, samples_per_seg=10)
            # Re-seat intermediate stations evenly along the smooth spline sub-arcs
            total_segs = len(expanded_anchors) - 1
            for seg_idx in range(total_segs):
                i_start = expanded_anchors[seg_idx]
                i_end = expanded_anchors[seg_idx + 1]
                span = i_end - i_start
                if span <= 1:
                    continue
                sub_pts = spline_pts[seg_idx * 10 : (seg_idx + 1) * 10 + 1]
                for k in range(1, span):
                    sid = sids[i_start + k]
                    if sid in interchange_ids or sid in terminal_ids:
                        continue
                    pt = _point_along_polyline(sub_pts, k / span)
                    pos[sid][0], pos[sid][1] = pt
        else:
            # Straight, evenly-spaced segments between consecutive interchanges/terminals
            for seg_idx in range(len(anchor_indices) - 1):
                i_start = anchor_indices[seg_idx]
                i_end = anchor_indices[seg_idx + 1]
                span = i_end - i_start
                if span <= 1:
                    continue
                p_start = pos[sids[i_start]]
                p_end = pos[sids[i_end]]
                # If a long tail bends noticeably (e.g. Red/Blue outer curve), keep 1 midpoint hinge
                if span >= 9:
                    mid_i = (i_start + i_end) // 2
                    p_mid = pos[sids[mid_i]]
                    # Check perpendicular deviation of midpoint
                    vx, vy = p_end[0] - p_start[0], p_end[1] - p_start[1]
                    seg_d = math.hypot(vx, vy)
                    if seg_d > 1e-3:
                        perp = abs((p_mid[0] - p_start[0]) * vy - (p_mid[1] - p_start[1]) * vx) / seg_d
                        if perp > 38.0:
                            # Smooth 2-part polyline through midpoint
                            for k in range(1, mid_i - i_start):
                                sid = sids[i_start + k]
                                if sid in interchange_ids or sid in terminal_ids:
                                    continue
                                f = k / (mid_i - i_start)
                                pos[sid][0] = p_start[0] + f * (p_mid[0] - p_start[0])
                                pos[sid][1] = p_start[1] + f * (p_mid[1] - p_start[1])
                            for k in range(1, i_end - mid_i):
                                sid = sids[mid_i + k]
                                if sid in interchange_ids or sid in terminal_ids:
                                    continue
                                f = k / (i_end - mid_i)
                                pos[sid][0] = p_mid[0] + f * (p_end[0] - p_mid[0])
                                pos[sid][1] = p_mid[1] + f * (p_end[1] - p_mid[1])
                            continue
                for k in range(1, span):
                    sid = sids[i_start + k]
                    if sid in interchange_ids or sid in terminal_ids:
                        continue
                    f = k / span
                    pos[sid][0] = p_start[0] + f * (p_end[0] - p_start[0])
                    pos[sid][1] = p_start[1] + f * (p_end[1] - p_start[1])

    # 3b. Gentle post-smoothing repulsion so no intermediate stop sits too close to another station
    post_min_sep = 26.0
    for _ in range(24):
        moved = False
        for i in range(len(all_sids)):
            u = all_sids[i]
            ux, uy = pos[u]
            for j in range(i + 1, len(all_sids)):
                v = all_sids[j]
                dx = pos[v][0] - ux
                dy = pos[v][1] - uy
                d2 = dx * dx + dy * dy
                if d2 < post_min_sep * post_min_sep:
                    d = math.sqrt(d2) if d2 > 1e-5 else 0.01
                    push = (post_min_sep - d) * 0.45
                    fx, fy = (dx / d) * push, (dy / d) * push
                    u_fixed = u in interchange_ids or u in terminal_ids
                    v_fixed = v in interchange_ids or v in terminal_ids
                    if not u_fixed and not v_fixed:
                        pos[u][0] -= fx
                        pos[u][1] -= fy
                        pos[v][0] += fx
                        pos[v][1] += fy
                        moved = True
                    elif not u_fixed:
                        pos[u][0] -= fx * 1.8
                        pos[u][1] -= fy * 1.8
                        moved = True
                    elif not v_fixed:
                        pos[v][0] += fx * 1.8
                        pos[v][1] += fy * 1.8
                        moved = True
        if not moved:
            break

    # 4. Normalize all coordinates into [45..955] x [45..955] preserving aspect ratio
    xs = [p[0] for p in pos.values()]
    ys = [p[1] for p in pos.values()]
    min_x, max_x = min(xs), max(xs)
    min_y, max_y = min(ys), max(ys)
    span_x = max(1.0, max_x - min_x)
    span_y = max(1.0, max_y - min_y)
    scale_norm = 910.0 / max(span_x, span_y)
    off_x = 500.0 - 0.5 * (min_x + max_x) * scale_norm
    off_y = 500.0 - 0.5 * (min_y + max_y) * scale_norm

    norm_pos: dict[str, tuple[float, float]] = {
        sid: (round(p[0] * scale_norm + off_x, 2), round(p[1] * scale_norm + off_y, 2))
        for sid, p in pos.items()
    }

    # 5. Build smooth line polylines from normalized anchor/station paths
    schematic_lines: list[dict[str, Any]] = []
    for ch in chains:
        lk = ch["line_key"]
        name, color_hex = line_meta_lookup.get(lk, (lk.title(), "#0284C7"))
        sids = ch["station_ids"]
        raw_pts = [norm_pos[sid] for sid in sids if sid in norm_pos]
        if lk in _CURVED_LINES and len(raw_pts) >= 4:
            # Sample smooth spline through sparse control points
            ctrl_indices = [0]
            for i in range(1, len(raw_pts) - 1):
                if sids[i] in interchange_ids or (i - ctrl_indices[-1]) >= 4:
                    ctrl_indices.append(i)
            if ctrl_indices[-1] != len(raw_pts) - 1:
                ctrl_indices.append(len(raw_pts) - 1)
            smooth_pts = _sample_spline_chain([raw_pts[i] for i in ctrl_indices], samples_per_seg=6)
        else:
            smooth_pts = _round_polyline_corners(raw_pts, corner_ratio=0.30, arc_steps=4)

        schematic_lines.append(
            {
                "chain_id": ch["chain_id"],
                "line_key": lk,
                "name": name,
                "color_hex": color_hex,
                "station_ids": sids,
                "points": [[round(pt[0], 2), round(pt[1], 2)] for pt in smooth_pts],
            }
        )

    # 6. Compute priority_tier & collision-aware label_anchor per station
    # Tier 1: interchanges + terminals; Tier 2: periodic hubs along chains; Tier 3: remaining stops
    tier2_ids: set[str] = set()
    for ch in chains:
        sids = ch["station_ids"]
        for i, sid in enumerate(sids):
            if i % 4 == 0 and sid not in interchange_ids and sid not in terminal_ids:
                tier2_ids.add(sid)

    # Build incident unit vectors per station to avoid placing labels along track directions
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

        # Score each of the 8 anchor directions: maximize angular distance from track vectors
        inc = incident_dirs.get(sid, [])
        best_anchor = 0
        best_score = -1e9
        for a_idx, (ax, ay) in enumerate(_ANCHOR_DIRS):
            norm_a = math.hypot(ax, ay)
            ux, uy = ax / norm_a, ay / norm_a
            # Minimum angular clearance from any track segment leaving this station
            track_clear = min((1.0 - abs(ux * tx + uy * ty) for tx, ty in inc), default=1.0)
            # Slight preference for E/NE/SE/W horizontal-friendly labels over pure N/S
            horiz_bonus = 0.14 if a_idx in (0, 4) else (0.08 if a_idx in (1, 3, 5, 7) else 0.0)
            # Push away from canvas edges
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
