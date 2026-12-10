"""Shared last-mile feeder index (e-Rickshaw, Shared Auto, Gramin-Seva) from GTFS."""

from __future__ import annotations

from collections import defaultdict
import csv
from dataclasses import dataclass
import logging
from pathlib import Path
import pickle
from typing import Any

from backend.geo import haversine_m

logger = logging.getLogger(__name__)

_SHARED_CACHE_VERSION = 1


@dataclass(frozen=True)
class FeederStopInfo:
    stop_id: str
    name: str
    lat: float
    lon: float


@dataclass(frozen=True)
class FeederRouteInfo:
    route_id: str
    mode: str
    hub_name: str
    long_name: str
    service_hours: str
    headway_minutes: int
    stops: tuple[FeederStopInfo, ...]


def _extract_feeder_mode(route_long_name: str) -> str:
    prefix = route_long_name.split(" from ", 1)[0].strip()
    if prefix.lower().startswith("flexible "):
        prefix = prefix[len("flexible ") :].strip()
    return prefix or "Shared Feeder"


def _format_hhmm(raw: str) -> str:
    parts = raw.strip().split(":")
    if len(parts) < 2:
        return raw.strip()
    return f"{parts[0].zfill(2)}:{parts[1].zfill(2)}"


class SharedMobilityIndex:
    """Spatial index over shared last-mile feeder routes and frequency hints."""

    def __init__(self, routes: list[FeederRouteInfo]) -> None:
        self.routes = routes

    def nearby_feeders(
        self,
        lat: float,
        lon: float,
        radius_m: float = 550.0,
        limit: int = 5,
    ) -> list[dict[str, Any]]:
        """Return last-mile feeder routes serving stops within radius_m of (lat, lon)."""
        hits: list[tuple[float, FeederRouteInfo, FeederStopInfo]] = []
        for route in self.routes:
            if not route.stops:
                continue
            nearest = min(route.stops, key=lambda st: haversine_m(lat, lon, st.lat, st.lon))
            d_m = haversine_m(lat, lon, nearest.lat, nearest.lon)
            if d_m <= radius_m:
                hits.append((d_m, route, nearest))

        hits.sort(key=lambda item: (round(item[0] / 50.0), item[1].headway_minutes, item[1].mode))

        seen_keys: set[tuple[str, str]] = set()
        out: list[dict[str, Any]] = []
        for d_m, route, nearest in hits:
            dedup_key = (route.mode.lower(), route.hub_name.lower())
            if dedup_key in seen_keys:
                continue
            seen_keys.add(dedup_key)
            out.append(
                {
                    "route_id": route.route_id,
                    "mode": route.mode,
                    "hub_name": route.hub_name,
                    "long_name": route.long_name,
                    "service_hours": route.service_hours,
                    "headway_minutes": route.headway_minutes,
                    "nearest_stop_name": nearest.name,
                    "distance_m": round(d_m, 1),
                    "stop_names": [st.name for st in route.stops],
                }
            )
            if len(out) >= limit:
                break
        return out


def build_shared_mobility_index(gtfs_dir: Path) -> SharedMobilityIndex:
    """Parse shared_mobility_gtfs_v1 into a SharedMobilityIndex."""
    stops_by_id: dict[str, FeederStopInfo] = {}
    with (gtfs_dir / "stops.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            sid = row["stop_id"].strip()
            try:
                lat = float(row["stop_lat"])
                lon = float(row["stop_lon"])
            except ValueError:
                continue
            stops_by_id[sid] = FeederStopInfo(
                stop_id=sid,
                name=row["stop_name"].strip(),
                lat=lat,
                lon=lon,
            )

    route_meta: dict[str, tuple[str, str, str]] = {}
    with (gtfs_dir / "routes.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            rid = row["route_id"].strip()
            short_name = row.get("route_short_name", "").strip()
            long_name = row.get("route_long_name", "").strip()
            route_meta[rid] = (_extract_feeder_mode(long_name), short_name, long_name)

    route_to_trips: dict[str, list[str]] = defaultdict(list)
    with (gtfs_dir / "trips.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            route_to_trips[row["route_id"].strip()].append(row["trip_id"].strip())

    freq_by_trip: dict[str, tuple[str, int]] = {}
    freq_path = gtfs_dir / "frequencies.txt"
    if freq_path.is_file():
        with freq_path.open(encoding="utf-8-sig", newline="") as f:
            for row in csv.DictReader(f):
                tid = row["trip_id"].strip()
                hours = f"{_format_hhmm(row.get('start_time', '06:00:00'))} - {_format_hhmm(row.get('end_time', '21:00:00'))}"
                try:
                    hw_min = max(1, round(int(row.get("headway_secs", "300")) / 60.0))
                except ValueError:
                    hw_min = 5
                freq_by_trip[tid] = (hours, hw_min)

    stops_by_trip: dict[str, list[tuple[int, FeederStopInfo]]] = defaultdict(list)
    with (gtfs_dir / "stop_times.txt").open(encoding="utf-8-sig", newline="") as f:
        for row in csv.DictReader(f):
            tid = row["trip_id"].strip()
            sid = row["stop_id"].strip()
            st = stops_by_id.get(sid)
            if st is None:
                continue
            try:
                seq = int(row["stop_sequence"])
            except ValueError:
                seq = 0
            stops_by_trip[tid].append((seq, st))

    routes_out: list[FeederRouteInfo] = []
    for rid, (mode, hub_name, long_name) in route_meta.items():
        tids = route_to_trips.get(rid, [])
        if not tids:
            continue
        best_tid = max(tids, key=lambda t: len(stops_by_trip.get(t, [])))
        ordered = [st for _, st in sorted(stops_by_trip.get(best_tid, []), key=lambda x: x[0])]
        if not ordered:
            continue
        hours, hw_min = freq_by_trip.get(best_tid, ("06:00 - 21:00", 5))
        routes_out.append(
            FeederRouteInfo(
                route_id=rid,
                mode=mode,
                hub_name=hub_name or ordered[0].name,
                long_name=long_name or f"{mode} from {ordered[0].name}",
                service_hours=hours,
                headway_minutes=hw_min,
                stops=tuple(ordered),
            )
        )

    return SharedMobilityIndex(routes=routes_out)


def load_or_build_shared_mobility_index(
    gtfs_dir: Path,
    cache_path: Path | None = None,
) -> SharedMobilityIndex | None:
    """Load cached SharedMobilityIndex if fresh, or build from shared_mobility_gtfs_v1."""
    if not gtfs_dir.is_dir() or not (gtfs_dir / "routes.txt").is_file():
        logger.info("Shared mobility GTFS not found at %s; feeders disabled.", gtfs_dir)
        return None

    source_mtime = max(
        (p.stat().st_mtime for p in (gtfs_dir / "routes.txt", gtfs_dir / "stops.txt") if p.exists()),
        default=0.0,
    )
    if cache_path and cache_path.is_file() and cache_path.stat().st_mtime >= source_mtime:
        try:
            with cache_path.open("rb") as f:
                payload = pickle.load(f)
            if isinstance(payload, tuple) and len(payload) == 2 and payload[0] == _SHARED_CACHE_VERSION:
                return payload[1]
        except Exception as exc:
            logger.warning("Failed reading SharedMobility cache (%s); rebuilding.", exc)

    idx = build_shared_mobility_index(gtfs_dir)
    if cache_path:
        try:
            cache_path.parent.mkdir(parents=True, exist_ok=True)
            with cache_path.open("wb") as f:
                pickle.dump((_SHARED_CACHE_VERSION, idx), f, protocol=pickle.HIGHEST_PROTOCOL)
        except Exception as exc:
            logger.warning("Failed writing SharedMobility cache (%s).", exc)
    return idx
