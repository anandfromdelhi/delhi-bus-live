"""Fast geospatial helpers optimized for Delhi coordinates."""

import math
from typing import Sequence

EARTH_RADIUS_M = 6_371_000.0
# Cosine of Delhi's approximate latitude (~28.61 deg) for fast local meter projection.
DELHI_COS_LAT = math.cos(math.radians(28.6139))
METERS_PER_DEG_LAT = 111_132.92
METERS_PER_DEG_LON_DELHI = 111_412.84 * DELHI_COS_LAT


def haversine_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Return great-circle distance in meters between two WGS84 points."""
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dphi = math.radians(lat2 - lat1)
    dlambda = math.radians(lon2 - lon1)
    a = math.sin(dphi * 0.5) ** 2 + math.cos(phi1) * math.cos(phi2) * math.sin(dlambda * 0.5) ** 2
    return 2.0 * EARTH_RADIUS_M * math.asin(min(1.0, math.sqrt(a)))


def approx_dist_m(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Fast local planar distance in meters (accurate to <0.5% across Delhi NCR)."""
    dx = (lon2 - lon1) * METERS_PER_DEG_LON_DELHI
    dy = (lat2 - lat1) * METERS_PER_DEG_LAT
    return math.hypot(dx, dy)


def project_point_to_polyline(
    lat: float,
    lon: float,
    lats: Sequence[float],
    lons: Sequence[float],
    cum_dist_m: Sequence[float],
) -> tuple[float, float]:
    """Project (lat, lon) onto a polyline and return (dist_along_m, perp_dist_m).

    Uses local equirectangular coordinates around Delhi for sub-millisecond snapping.
    """
    n = len(lats)
    if n == 0:
        return 0.0, float("inf")
    if n == 1:
        return cum_dist_m[0], approx_dist_m(lat, lon, lats[0], lons[0])

    px = lon * METERS_PER_DEG_LON_DELHI
    py = lat * METERS_PER_DEG_LAT

    best_dist_sq = float("inf")
    best_along_m = 0.0

    for i in range(n - 1):
        ax = lons[i] * METERS_PER_DEG_LON_DELHI
        ay = lats[i] * METERS_PER_DEG_LAT
        bx = lons[i + 1] * METERS_PER_DEG_LON_DELHI
        by = lats[i + 1] * METERS_PER_DEG_LAT

        abx = bx - ax
        aby = by - ay
        ab_len_sq = abx * abx + aby * aby
        if ab_len_sq <= 1e-6:
            t = 0.0
            cx, cy = ax, ay
        else:
            t = ((px - ax) * abx + (py - ay) * aby) / ab_len_sq
            if t < 0.0:
                t = 0.0
            elif t > 1.0:
                t = 1.0
            cx = ax + t * abx
            cy = ay + t * aby

        dx = px - cx
        dy = py - cy
        d_sq = dx * dx + dy * dy
        if d_sq < best_dist_sq:
            best_dist_sq = d_sq
            seg_len_m = cum_dist_m[i + 1] - cum_dist_m[i]
            best_along_m = cum_dist_m[i] + t * seg_len_m

    return best_along_m, math.sqrt(best_dist_sq)
