"""Fast geospatial helpers optimized for Delhi coordinates."""

from array import array
from dataclasses import dataclass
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


def bearing_deg(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Return initial true bearing in degrees [0, 360) where 0=North, 90=East, 180=South, 270=West."""
    phi1 = math.radians(lat1)
    phi2 = math.radians(lat2)
    dlon = math.radians(lon2 - lon1)
    y = math.sin(dlon) * math.cos(phi2)
    x = math.cos(phi1) * math.sin(phi2) - math.sin(phi1) * math.cos(phi2) * math.cos(dlon)
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def bearing_to_cardinal(deg: float | None) -> str:
    """Map true bearing [0, 360) to cardinal direction ('N', 'E', 'S', 'W') with North=up."""
    if deg is None or math.isnan(deg):
        return ""
    norm = deg % 360.0
    if norm < 45.0 or norm >= 315.0:
        return "N"
    if norm < 135.0:
        return "E"
    if norm < 225.0:
        return "S"
    return "W"


def interpolate_shape_point(
    lats: Sequence[float],
    lons: Sequence[float],
    cum_dist_m: Sequence[float],
    target_m: float,
) -> tuple[float, float]:
    """Interpolate (lat, lon) along a polyline at cumulative distance target_m."""
    n = len(cum_dist_m)
    if n == 0:
        return 0.0, 0.0
    if target_m <= cum_dist_m[0]:
        return float(lats[0]), float(lons[0])
    if target_m >= cum_dist_m[-1]:
        return float(lats[-1]), float(lons[-1])
    for i in range(n - 1):
        d0 = float(cum_dist_m[i])
        d1 = float(cum_dist_m[i + 1])
        if d0 <= target_m <= d1:
            span = d1 - d0
            t = ((target_m - d0) / span) if span > 1e-6 else 0.0
            lat = float(lats[i]) + t * (float(lats[i + 1]) - float(lats[i]))
            lon = float(lons[i]) + t * (float(lons[i + 1]) - float(lons[i]))
            return lat, lon
    return float(lats[-1]), float(lons[-1])


@dataclass(frozen=True)
class PreparedPolyline:
    """Pre-scaled planar meter polyline with bounding box for fast repeated snapping."""

    xs: array
    ys: array
    cum_dist_m: Sequence[float]
    min_x: float
    max_x: float
    min_y: float
    max_y: float


def prepare_polyline(
    lats: Sequence[float],
    lons: Sequence[float],
    cum_dist_m: Sequence[float],
) -> PreparedPolyline:
    """Pre-scale WGS84 polyline coordinates to local Delhi planar meters."""
    xs = array("d", (lon * METERS_PER_DEG_LON_DELHI for lon in lons))
    ys = array("d", (lat * METERS_PER_DEG_LAT for lat in lats))
    if not xs:
        return PreparedPolyline(xs, ys, cum_dist_m, 0.0, -1.0, 0.0, -1.0)
    return PreparedPolyline(
        xs=xs,
        ys=ys,
        cum_dist_m=cum_dist_m,
        min_x=min(xs),
        max_x=max(xs),
        min_y=min(ys),
        max_y=max(ys),
    )


def _project_planar(
    px: float,
    py: float,
    xs: Sequence[float],
    ys: Sequence[float],
    cum_dist_m: Sequence[float],
) -> tuple[float, float]:
    """Project planar point (px, py) onto planar polyline (xs, ys) and return (along_m, perp_m)."""
    n = len(xs)
    if n == 0:
        return 0.0, float("inf")
    if n == 1:
        return cum_dist_m[0], math.hypot(px - xs[0], py - ys[0])

    best_dist_sq = float("inf")
    best_along_m = 0.0

    for i in range(n - 1):
        ax = xs[i]
        ay = ys[i]
        abx = xs[i + 1] - ax
        aby = ys[i + 1] - ay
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
            best_along_m = cum_dist_m[i] + t * (cum_dist_m[i + 1] - cum_dist_m[i])

    return best_along_m, math.sqrt(best_dist_sq)


def project_point_to_prepared(
    lat: float,
    lon: float,
    prepared: PreparedPolyline,
    max_perp_m: float = float("inf"),
) -> tuple[float, float]:
    """Project (lat, lon) onto a pre-scaled PreparedPolyline with O(1) bbox rejection."""
    if not prepared.xs:
        return 0.0, float("inf")
    px = lon * METERS_PER_DEG_LON_DELHI
    py = lat * METERS_PER_DEG_LAT
    if (
        px < prepared.min_x - max_perp_m
        or px > prepared.max_x + max_perp_m
        or py < prepared.min_y - max_perp_m
        or py > prepared.max_y + max_perp_m
    ):
        return 0.0, float("inf")
    return _project_planar(px, py, prepared.xs, prepared.ys, prepared.cum_dist_m)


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
    xs = [lon_v * METERS_PER_DEG_LON_DELHI for lon_v in lons]
    ys = [lat_v * METERS_PER_DEG_LAT for lat_v in lats]
    return _project_planar(px, py, xs, ys, cum_dist_m)
