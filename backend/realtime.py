"""GTFS-Realtime poller, route-snapping, and speed estimation."""

import asyncio
from collections import defaultdict
from dataclasses import dataclass
import hashlib
import logging
from pathlib import Path
import time
from typing import Any

from google.transit import gtfs_realtime_pb2
import httpx

from backend.config import Settings
from backend.geo import PreparedPolyline, prepare_polyline, project_point_to_prepared
from backend.gtfs_index import GtfsIndex

logger = logging.getLogger(__name__)

MIN_SPEED_MPS = 2.5   # 9 km/h floor so crawling traffic doesn't produce infinite ETAs
MAX_SPEED_MPS = 14.0  # 50 km/h cap
# Keep a previously tracked on-route bus for a brief grace window if OTD misses 1-2 pings
# or GPS momentarily spikes off-route near a flyover/underpass.
MISSING_GRACE_SEC = 45.0


@dataclass(frozen=True)
class LiveVehicle:
    vehicle_id: str
    route_id: str
    trip_id: str
    lat: float
    lon: float
    timestamp: int
    age_sec: int
    dist_along_m: float
    perp_dist_m: float
    speed_mps: float
    is_electric: bool
    shape_id: str = ""


@dataclass
class _VehicleHistory:
    dist_along_m: float
    timestamp: int
    smoothed_speed_mps: float


class RealtimeTracker:
    """Polls OTD GTFS-RT VehiclePositions.pb and maintains snapped vehicles in memory."""

    def __init__(
        self,
        index: GtfsIndex,
        settings: Settings,
        on_vehicles_updated: Any = None,
    ) -> None:
        self.index = index
        self.settings = settings
        self._on_vehicles_updated = on_vehicles_updated
        self.vehicles_by_route: dict[str, list[LiveVehicle]] = {}
        self.total_raw_entities: int = 0
        self.total_active_matched: int = 0
        self.unmatched_counts: dict[str, int] = {}
        self.unknown_route_ids_count: int = 0
        self.unknown_route_ids_sample: list[str] = []
        self.feed_timestamp: int = 0
        self.last_poll_wall_ts: float = 0.0
        self.last_error: str | None = None
        self.source_mode: str = "uninitialized"
        self._history: dict[str, _VehicleHistory] = {}
        self._last_good: dict[str, tuple[LiveVehicle, float]] = {}
        self._prepared_shapes: dict[str, PreparedPolyline] = {}
        self._last_pb_sha256: bytes | None = None
        self._http_client: httpx.AsyncClient | None = None
        self._task: asyncio.Task[None] | None = None
        self._stop_event = asyncio.Event()

    def _get_prepared_shape(self, shape_id: str) -> PreparedPolyline | None:
        """Lazily build and cache pre-scaled planar coordinates for a GTFS shape."""
        prep = self._prepared_shapes.get(shape_id)
        if prep is not None:
            return prep
        shape = self.index.shapes.get(shape_id)
        if shape is None:
            return None
        prep = prepare_polyline(shape.lats, shape.lons, shape.cum_dist_m)
        self._prepared_shapes[shape_id] = prep
        return prep

    async def start(self) -> None:
        """Start the background polling loop immediately without blocking port binding."""
        self._stop_event.clear()
        self._task = asyncio.create_task(self._poll_loop())

    async def stop(self) -> None:
        """Stop the background polling loop cleanly."""
        self._stop_event.set()
        if self._task is not None:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
            except Exception as exc:
                logger.warning("Realtime poll loop exited with error during stop: %s", exc)
            self._task = None
        if self._http_client is not None:
            try:
                await self._http_client.aclose()
            except Exception as exc:
                logger.warning("Realtime HTTP client close warning: %s", exc)
            self._http_client = None

    def _get_http_client(self) -> httpx.AsyncClient:
        if self._http_client is None or self._http_client.is_closed:
            self._http_client = httpx.AsyncClient(
                timeout=15.0,
                limits=httpx.Limits(max_connections=4, max_keepalive_connections=2),
            )
        return self._http_client

    async def _safe_poll_once(self) -> None:
        try:
            await self.poll_once()
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            self.last_error = self._sanitize_error(f"OTD poll error: {exc}")
            logger.warning(self.last_error)

    def _sanitize_error(self, message: str) -> str:
        """Redact OTD_API_KEY from error strings before logging or exposing on /health."""
        key = self.settings.otd_api_key
        if key and key in message:
            return message.replace(key, "***")
        return message

    async def _poll_loop(self) -> None:
        await self._safe_poll_once()
        while not self._stop_event.is_set():
            try:
                await asyncio.wait_for(
                    self._stop_event.wait(), timeout=self.settings.poll_interval_sec
                )
            except asyncio.TimeoutError:
                await self._safe_poll_once()

    async def poll_once(self) -> None:
        """Fetch latest VehiclePositions.pb from OTD (or local snapshot) and process."""
        raw_bytes: bytes | None = None
        if self.settings.otd_api_key:
            last_exc: Exception | None = None
            client = self._get_http_client()
            for attempt in range(2):
                try:
                    url = self.settings.otd_realtime_url
                    if "otd.delhi.gov.in" in url:
                        resp = await client.get(
                            url,
                            params={"key": self.settings.otd_api_key},
                        )
                    else:
                        resp = await client.get(
                            url,
                            headers={"x-api-key": self.settings.otd_api_key},
                        )
                    resp.raise_for_status()
                    raw_bytes = resp.content
                    self.source_mode = "otd_live"
                    last_exc = None
                    break
                except Exception as exc:
                    last_exc = exc
                    if attempt == 0:
                        await asyncio.sleep(0.5)
            if last_exc is not None:
                self.last_error = self._sanitize_error(f"OTD poll failed: {last_exc}")
                logger.warning(self.last_error)
        elif self.settings.local_pb_path and self.settings.local_pb_path.exists():
            raw_bytes = self.settings.local_pb_path.read_bytes()
            self.source_mode = f"local_snapshot:{self.settings.local_pb_path}"
        else:
            self.source_mode = "no_api_key"
            self.last_error = "Set OTD_API_KEY (or LOCAL_PB_PATH) in .env to enable live tracking."

        if raw_bytes:
            try:
                digest = hashlib.blake2b(raw_bytes, digest_size=16).digest()
                if digest == self._last_pb_sha256 and self.vehicles_by_route:
                    self.last_poll_wall_ts = time.time()
                    self.last_error = None
                    return
                await self.ingest_pb_bytes_async(raw_bytes)
                self._last_pb_sha256 = digest
                self.last_poll_wall_ts = time.time()
                self.last_error = None
                if self._on_vehicles_updated is not None:
                    try:
                        await asyncio.to_thread(self._on_vehicles_updated)
                    except Exception as cb_exc:
                        logger.warning("Alert matcher hook error: %s", cb_exc)
            except Exception as exc:
                self.last_error = f"OTD ingest failed: {exc}"
                logger.warning(self.last_error)

    @staticmethod
    def _parse_feed(raw_bytes: bytes) -> tuple[gtfs_realtime_pb2.FeedMessage, int]:
        # Strip accidental HTTP headers if someone captured a snapshot with `curl -i`
        if raw_bytes.startswith(b"HTTP/") and b"\r\n\r\n" in raw_bytes[:2048]:
            raw_bytes = raw_bytes.split(b"\r\n\r\n", 1)[1]

        feed = gtfs_realtime_pb2.FeedMessage()
        feed.ParseFromString(raw_bytes)
        feed_ts = int(feed.header.timestamp) if feed.header.timestamp else int(time.time())
        return feed, feed_ts

    def _process_entity(
        self,
        entity: gtfs_realtime_pb2.FeedEntity,
        feed_ts: int,
        now_wall: float,
        by_route: dict[str, list[LiveVehicle]],
        seen_ids: set[str],
        unmatched: dict[str, int],
        unknown_rids: set[str],
    ) -> int:
        """Snap a single GTFS-RT entity onto its route shape; returns 1 if matched else 0."""
        if not entity.HasField("vehicle"):
            unmatched["no_vehicle"] += 1
            return 0
        vp = entity.vehicle
        route_id = vp.trip.route_id.strip()
        if not route_id or not vp.HasField("position"):
            unmatched["missing_route_or_pos"] += 1
            return 0

        variants = self.index.route_variants.get(route_id)
        if not variants:
            canon = self.index.patterns.get(route_id)
            variants = [canon] if canon is not None else []
        if not variants:
            unmatched["unknown_route_id"] += 1
            unknown_rids.add(route_id)
            return 0

        ts = int(vp.timestamp) if vp.timestamp else feed_ts
        age_sec = max(0, feed_ts - ts)
        if age_sec > self.settings.max_stale_sec:
            unmatched["stale"] += 1
            return 0

        lat = float(vp.position.latitude)
        lon = float(vp.position.longitude)
        trip_id = vp.trip.trip_id.strip()
        preferred_shid = self.index.trip_to_shape.get(trip_id)

        best_shape_id = ""
        best_dist_along_m = 0.0
        best_perp_dist_m = float("inf")
        saw_shape = False
        max_off_route_m = self.settings.max_off_route_m

        if preferred_shid:
            pref_prep = self._get_prepared_shape(preferred_shid)
            if pref_prep is not None:
                saw_shape = True
                d_along, p_dist = project_point_to_prepared(
                    lat, lon, pref_prep, max_perp_m=max_off_route_m
                )
                if p_dist <= max_off_route_m:
                    best_shape_id = preferred_shid
                    best_dist_along_m = d_along
                    best_perp_dist_m = p_dist

        if best_perp_dist_m > max_off_route_m:
            for pat in variants:
                if pat.shape_id == preferred_shid:
                    continue
                prep = self._get_prepared_shape(pat.shape_id)
                if prep is None:
                    continue
                saw_shape = True
                d_along, p_dist = project_point_to_prepared(
                    lat, lon, prep, max_perp_m=max_off_route_m
                )
                if p_dist < best_perp_dist_m:
                    best_shape_id = pat.shape_id
                    best_dist_along_m = d_along
                    best_perp_dist_m = p_dist

        if not saw_shape:
            unmatched["missing_shape"] += 1
            return 0
        if not best_shape_id or best_perp_dist_m > max_off_route_m:
            unmatched["off_route"] += 1
            return 0

        vehicle_id = (vp.vehicle.id or vp.vehicle.label or entity.id).strip()
        speed_mps = self._estimate_speed(
            vehicle_id, best_dist_along_m, ts, float(vp.position.speed)
        )

        lv = LiveVehicle(
            vehicle_id=vehicle_id,
            route_id=route_id,
            trip_id=trip_id,
            lat=lat,
            lon=lon,
            timestamp=ts,
            age_sec=age_sec,
            dist_along_m=best_dist_along_m,
            perp_dist_m=best_perp_dist_m,
            speed_mps=speed_mps,
            is_electric=("EV" in vehicle_id.upper()),
            shape_id=best_shape_id,
        )
        by_route[route_id].append(lv)
        self._last_good[vehicle_id] = (lv, now_wall)
        seen_ids.add(vehicle_id)
        return 1

    def _finalize_ingest(
        self,
        feed_ts: int,
        raw_entities_count: int,
        now_wall: float,
        matched_count: int,
        by_route: dict[str, list[LiveVehicle]],
        seen_ids: set[str],
        unmatched: dict[str, int],
        unknown_rids: set[str],
    ) -> None:
        # Keep recently seen buses during brief GPS spikes / missing snapshots
        for vid in list(self._last_good.keys()):
            if vid in seen_ids:
                continue
            prev_lv, prev_wall = self._last_good[vid]
            elapsed = now_wall - prev_wall
            if elapsed <= MISSING_GRACE_SEC and (prev_lv.age_sec + int(elapsed)) <= self.settings.max_stale_sec:
                carried = LiveVehicle(
                    vehicle_id=prev_lv.vehicle_id,
                    route_id=prev_lv.route_id,
                    trip_id=prev_lv.trip_id,
                    lat=prev_lv.lat,
                    lon=prev_lv.lon,
                    timestamp=prev_lv.timestamp,
                    age_sec=prev_lv.age_sec + int(elapsed),
                    dist_along_m=prev_lv.dist_along_m,
                    perp_dist_m=prev_lv.perp_dist_m,
                    speed_mps=prev_lv.speed_mps,
                    is_electric=prev_lv.is_electric,
                    shape_id=prev_lv.shape_id,
                )
                by_route[carried.route_id].append(carried)
                matched_count += 1
            else:
                self._last_good.pop(vid, None)

        self.feed_timestamp = feed_ts
        self.total_raw_entities = raw_entities_count
        self.vehicles_by_route = dict(by_route)
        self.total_active_matched = matched_count
        self.unmatched_counts = dict(unmatched)
        self.unknown_route_ids_count = len(unknown_rids)
        self.unknown_route_ids_sample = sorted(unknown_rids)[:15]

    def ingest_pb_bytes(self, raw_bytes: bytes) -> None:
        """Parse a GTFS-RT FeedMessage payload and update vehicles_by_route synchronously."""
        feed, feed_ts = self._parse_feed(raw_bytes)
        by_route: dict[str, list[LiveVehicle]] = defaultdict(list)
        matched_count = 0
        now_wall = time.time()
        seen_ids: set[str] = set()
        unmatched: dict[str, int] = defaultdict(int)
        unknown_rids: set[str] = set()

        for entity in feed.entity:
            matched_count += self._process_entity(
                entity, feed_ts, now_wall, by_route, seen_ids, unmatched, unknown_rids
            )

        self._finalize_ingest(
            feed_ts, len(feed.entity), now_wall, matched_count, by_route, seen_ids, unmatched, unknown_rids
        )

    async def ingest_pb_bytes_async(self, raw_bytes: bytes, chunk_size: int = 30) -> None:
        """Parse GTFS-RT payload while yielding periodically so HTTP health checks never stall."""
        feed, feed_ts = self._parse_feed(raw_bytes)
        await asyncio.sleep(0)
        by_route: dict[str, list[LiveVehicle]] = defaultdict(list)
        matched_count = 0
        now_wall = time.time()
        seen_ids: set[str] = set()
        unmatched: dict[str, int] = defaultdict(int)
        unknown_rids: set[str] = set()

        for idx, entity in enumerate(feed.entity, start=1):
            matched_count += self._process_entity(
                entity, feed_ts, now_wall, by_route, seen_ids, unmatched, unknown_rids
            )
            if idx % chunk_size == 0:
                await asyncio.sleep(0)

        self._finalize_ingest(
            feed_ts, len(feed.entity), now_wall, matched_count, by_route, seen_ids, unmatched, unknown_rids
        )

    def _estimate_speed(
        self, vehicle_id: str, dist_along_m: float, ts: int, reported_speed: float
    ) -> float:
        """Estimate bus speed from consecutive pings (OTD feed reports speed=0.0)."""
        if reported_speed > 0.5:
            return min(MAX_SPEED_MPS, max(MIN_SPEED_MPS, reported_speed))

        prev = self._history.get(vehicle_id)
        default_v = self.settings.default_speed_mps
        if prev is None:
            self._history[vehicle_id] = _VehicleHistory(dist_along_m, ts, default_v)
            return default_v

        dt = ts - prev.timestamp
        dd = dist_along_m - prev.dist_along_m
        if 5 <= dt <= 180 and 0.0 <= dd <= 3000.0:
            inst_v = dd / dt
            if inst_v > 0.3:
                clamped = min(MAX_SPEED_MPS, max(MIN_SPEED_MPS, inst_v))
                smoothed = 0.6 * prev.smoothed_speed_mps + 0.4 * clamped
                self._history[vehicle_id] = _VehicleHistory(dist_along_m, ts, smoothed)
                return smoothed
        elif dt > 300 or dd < -200.0:
            # Reset history if vehicle jumped/restarted a trip
            self._history[vehicle_id] = _VehicleHistory(dist_along_m, ts, default_v)
            return default_v

        return prev.smoothed_speed_mps
