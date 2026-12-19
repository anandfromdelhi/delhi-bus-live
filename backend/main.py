"""FastAPI server exposing Delhi stop search and swipeable vertical bus corridors."""

import asyncio
from collections import Counter, OrderedDict, defaultdict
from contextlib import asynccontextmanager
from dataclasses import asdict
from datetime import datetime
import gc
import hmac
import json
import logging
import os
from pathlib import Path
import threading
import time
from typing import Any
from zoneinfo import ZoneInfo

from fastapi import FastAPI, File, Form, Header, HTTPException, Query, Request, Response, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse
from pydantic import BaseModel, Field

from backend.admin_auth import (
    ADMIN_SECURITY_HEADERS,
    ADMIN_SESSION_COOKIE,
    LOGIN_PAGE_HTML,
    LoginRateLimiter,
    client_ip_from_request,
    is_admin_authenticated,
    is_https_request,
    require_admin_access,
    sign_admin_token,
)
from backend.app_feed import (
    AD_SLOT_DIMENSIONS,
    ALLOWED_INTERNAL_ROUTES,
    MAX_UPLOAD_BYTES,
    AnnouncementCreateIn,
    AppFeedRepository,
)
from backend.app_feedback import AppFeedbackRepository, FeedbackRateLimitError
from backend.bus_alerts import (
    MAX_ACTIVE_ALERTS_PER_USER,
    BusAlertRepository,
    ScheduledAlertCreateIn,
)
from backend.cell_towers import CellTowerPayload, CellTowerRepository, parse_cell_key
from backend.config import load_settings
from backend.fcm_sender import FcmPushSender
from backend.corridors import (
    build_bus_details_response,
    build_corridors_response,
    build_interchange_suggestions_response,
    build_journey_route_response,
    build_nearby_buses_response,
    build_route_search_response,
)
from backend.gtfs_index import GtfsIndex, load_or_build_gtfs_index
from backend.metro_index import MetroIndex, _clean_area_label, load_or_build_metro_index
from backend.metro_observations import MetroObservationPayload, MetroObservationRepository
from backend.places_index import PlaceGeocodeCache, PlacesIndex
from backend.realtime import RealtimeTracker
from backend.server_metrics import ServerMetricsCollector
from backend.shared_mobility import SharedMobilityIndex, load_or_build_shared_mobility_index
from backend.telemetry import (
    InstallProfileIn,
    TelemetryCrashIn,
    TelemetryEventIn,
    TelemetryRepository,
)

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
# Prevent httpx from logging the OTD_API_KEY query parameter on every poll
logging.getLogger("httpx").setLevel(logging.WARNING)
logging.getLogger("httpcore").setLevel(logging.WARNING)
logger = logging.getLogger(__name__)


class AppState:
    index: GtfsIndex | None = None
    metro_index: MetroIndex | None = None
    shared_mobility_index: SharedMobilityIndex | None = None
    places_index: PlacesIndex | None = None
    places_cache_repo: PlaceGeocodeCache | None = None
    tracker: RealtimeTracker | None = None
    cell_repo: CellTowerRepository | None = None
    metro_obs_repo: MetroObservationRepository | None = None
    telemetry_repo: TelemetryRepository | None = None
    app_feed_repo: AppFeedRepository | None = None
    bus_alert_repo: BusAlertRepository | None = None
    app_feedback_repo: AppFeedbackRepository | None = None
    fcm_sender: FcmPushSender | None = None
    admin_dashboard_key: str = ""
    login_limiter: LoginRateLimiter = LoginRateLimiter()
    server_metrics: ServerMetricsCollector = ServerMetricsCollector(Path(__file__).resolve().parent.parent)
    ready_event: asyncio.Event | None = None
    init_error: str | None = None
    init_task: asyncio.Task[None] | None = None


state = AppState()
_DASHBOARD_HTML_PATH = Path(__file__).resolve().parent / "dashboard.html"
_CELL_DASHBOARD_HTML_PATH = Path(__file__).resolve().parent / "cell_towers_dashboard.html"
_METRO_LOCKS_DASHBOARD_HTML_PATH = Path(__file__).resolve().parent / "metro_locks_dashboard.html"
_TELEMETRY_SUMMARY_CACHE_TTL_SEC = 15.0
_telemetry_summary_cache: dict[tuple[str, int, int, int, int], tuple[float, dict[str, Any], int | None]] = {}
_metro_network_payload_cache: dict[int, bytes] = {}
_PRIVACY_HTML_PATH = Path(__file__).resolve().parent / "privacy_policy.html"
_IST = ZoneInfo("Asia/Kolkata")


def _ensure_telemetry_ready() -> tuple[TelemetryRepository, str]:
    settings = load_settings()
    if state.telemetry_repo is None:
        state.telemetry_repo = TelemetryRepository(settings.database_url, settings.telemetry_db_path)
        _telemetry_summary_cache.clear()
    state.admin_dashboard_key = settings.admin_dashboard_key
    return state.telemetry_repo, state.admin_dashboard_key


def _ensure_app_feed_ready() -> AppFeedRepository:
    if state.app_feed_repo is None:
        settings = load_settings()
        state.app_feed_repo = AppFeedRepository(
            settings.database_url,
            settings.app_feed_db_path,
            settings.ads_media_dir,
        )
    return state.app_feed_repo


def _ensure_cell_repo_ready() -> CellTowerRepository:
    if state.cell_repo is None:
        settings = load_settings()
        state.cell_repo = CellTowerRepository(settings.database_url, settings.cell_db_path)
    return state.cell_repo


def _ensure_metro_obs_repo_ready() -> MetroObservationRepository:
    if state.metro_obs_repo is None:
        settings = load_settings()
        state.metro_obs_repo = MetroObservationRepository(
            settings.database_url, settings.metro_obs_db_path
        )
    return state.metro_obs_repo


def _ensure_bus_alert_repo_ready() -> BusAlertRepository:
    if state.bus_alert_repo is None:
        settings = load_settings()
        state.bus_alert_repo = BusAlertRepository(
            settings.database_url, settings.bus_alerts_db_path
        )
    return state.bus_alert_repo


def _ensure_app_feedback_repo_ready() -> AppFeedbackRepository:
    if state.app_feedback_repo is None:
        settings = load_settings()
        state.app_feedback_repo = AppFeedbackRepository(
            settings.database_url, settings.app_feedback_db_path
        )
    return state.app_feedback_repo


def _on_realtime_vehicles_updated() -> None:
    if state.index is None or state.tracker is None or state.bus_alert_repo is None:
        return
    jobs = state.bus_alert_repo.evaluate_matches_for_snapshot(
        state.index, state.tracker.vehicles_by_route
    )
    if jobs and state.fcm_sender is not None:
        state.fcm_sender.enqueue_many(jobs)


async def _initialize_app() -> None:
    """Load GTFS static index and start OTD poller without blocking ASGI startup."""
    try:
        # Yield briefly so uvicorn finishes binding $PORT and serves /ping and /health immediately.
        await asyncio.sleep(0.05)
        settings = load_settings()
        logger.info("Loading GTFS static index from %s...", settings.gtfs_zip_path)
        index = await asyncio.to_thread(
            load_or_build_gtfs_index, settings.gtfs_zip_path, settings.gtfs_cache_path
        )
        logger.info(
            "GTFS index ready: %d stops, %d routes, %d canonical patterns",
            len(index.stops),
            len(index.routes),
            len(index.patterns),
        )
        tracker = RealtimeTracker(index, settings, on_vehicles_updated=_on_realtime_vehicles_updated)
        await tracker.start()
        cell_repo = await asyncio.to_thread(
            CellTowerRepository, settings.database_url, settings.cell_db_path
        )
        metro_obs_repo = await asyncio.to_thread(
            MetroObservationRepository, settings.database_url, settings.metro_obs_db_path
        )
        bus_alert_repo = await asyncio.to_thread(
            BusAlertRepository, settings.database_url, settings.bus_alerts_db_path
        )
        fcm_sender = FcmPushSender(
            settings.firebase_service_account_path,
            on_unregistered_token=bus_alert_repo.deactivate_token,
        )
        await fcm_sender.start()
        metro_index = None
        try:
            metro_index = await asyncio.to_thread(
                load_or_build_metro_index,
                settings.metro_gtfs_dir,
                settings.metro_gates_xlsx_path,
                settings.metro_cache_path,
                settings.metro_pathways_dir,
            )
            if metro_index is not None:
                logger.info(
                    "Metro index ready: %d stations, %d shape lines",
                    len(metro_index.stations),
                    len(metro_index.line_shapes),
                )
        except Exception as m_exc:
            logger.warning("Metro index initialization failed (%s); continuing bus-only.", m_exc)
        shared_mobility_index = None
        try:
            shared_mobility_index = await asyncio.to_thread(
                load_or_build_shared_mobility_index,
                settings.shared_mobility_gtfs_dir,
                settings.shared_mobility_cache_path,
            )
            if shared_mobility_index is not None:
                logger.info(
                    "Shared mobility index ready: %d feeder routes",
                    len(shared_mobility_index.routes),
                )
        except Exception as sm_exc:
            logger.warning("Shared mobility initialization failed (%s); continuing without feeders.", sm_exc)
        places_cache_repo = None
        places_index = None
        try:
            places_cache_repo = await asyncio.to_thread(
                PlaceGeocodeCache, settings.database_url, settings.places_cache_db_path
            )
            places_index = await asyncio.to_thread(
                PlacesIndex,
                settings.places_db_path,
                settings.aliases_path,
                places_cache_repo,
                settings.photon_url,
                settings.photon_timeout_sec,
            )
            logger.info(
                "Places index ready: %d OSM places, %d aliases, cache=%s",
                places_index.places_count,
                places_index.aliases_count,
                places_cache_repo.backend,
            )
        except Exception as p_exc:
            logger.warning("Places index initialization failed (%s); falling back to stop/station search.", p_exc)
        state.index = index
        state.metro_index = metro_index
        state.shared_mobility_index = shared_mobility_index
        state.places_cache_repo = places_cache_repo
        state.places_index = places_index
        state.tracker = tracker
        state.cell_repo = cell_repo
        state.metro_obs_repo = metro_obs_repo
        state.bus_alert_repo = bus_alert_repo
        state.fcm_sender = fcm_sender
        state.init_error = None
    except asyncio.CancelledError:
        raise
    except Exception as exc:
        state.init_error = str(exc)
        logger.exception("Failed to initialize GTFS index: %s", exc)
    finally:
        if state.ready_event is not None:
            state.ready_event.set()


async def _require_ready() -> tuple[GtfsIndex, RealtimeTracker]:
    """Wait for initial GTFS index load and return active index and tracker."""
    if state.ready_event is not None and not state.ready_event.is_set():
        await state.ready_event.wait()
    if state.init_error or state.index is None or state.tracker is None:
        raise HTTPException(
            status_code=503,
            detail=state.init_error or "Service is still initializing.",
        )
    return state.index, state.tracker


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = load_settings()
    state.index = None
    state.tracker = None
    state.cell_repo = None
    state.metro_obs_repo = None
    state.telemetry_repo = await asyncio.to_thread(
        TelemetryRepository, settings.database_url, settings.telemetry_db_path
    )
    state.app_feed_repo = await asyncio.to_thread(
        AppFeedRepository,
        settings.database_url,
        settings.app_feed_db_path,
        settings.ads_media_dir,
    )
    state.admin_dashboard_key = settings.admin_dashboard_key
    state.login_limiter = LoginRateLimiter()
    state.init_error = None
    state.ready_event = asyncio.Event()
    state.init_task = asyncio.create_task(_initialize_app())
    try:
        yield
    finally:
        if state.init_task is not None and not state.init_task.done():
            state.init_task.cancel()
            try:
                await state.init_task
            except asyncio.CancelledError:
                pass
        if state.tracker is not None:
            await state.tracker.stop()
        if state.fcm_sender is not None:
            await state.fcm_sender.stop()
        if state.cell_repo is not None:
            state.cell_repo.close()
        if state.metro_obs_repo is not None:
            state.metro_obs_repo.close()
        if state.bus_alert_repo is not None:
            state.bus_alert_repo.close()
        if state.telemetry_repo is not None:
            state.telemetry_repo.close()
        if state.app_feed_repo is not None:
            state.app_feed_repo.close()
        if state.places_cache_repo is not None:
            state.places_cache_repo.close()


class _EndpointRateLimiter:
    """Bounded in-memory per-IP sliding-window rate limiter for public endpoints."""

    def __init__(self, max_requests: int, window_sec: float = 60.0, max_tracked_ips: int = 5000) -> None:
        self._max_requests = max_requests
        self._window_sec = window_sec
        self._max_tracked_ips = max_tracked_ips
        self._buckets: dict[str, list[float]] = defaultdict(list)
        self._lock = threading.Lock()

    def allow(self, client_ip: str) -> bool:
        now = time.monotonic()
        cutoff = now - self._window_sec
        with self._lock:
            if client_ip not in self._buckets and len(self._buckets) >= self._max_tracked_ips:
                stale = [k for k, ts in self._buckets.items() if not ts or ts[-1] < cutoff]
                for k in stale:
                    self._buckets.pop(k, None)
                if len(self._buckets) >= self._max_tracked_ips:
                    oldest = sorted(self._buckets.items(), key=lambda kv: kv[1][-1] if kv[1] else 0.0)[:500]
                    for k, _ in oldest:
                        self._buckets.pop(k, None)
            recent = [t for t in self._buckets.get(client_ip, []) if t >= cutoff]
            if len(recent) >= self._max_requests:
                self._buckets[client_ip] = recent
                return False
            recent.append(now)
            self._buckets[client_ip] = recent
            return True

    def clear(self) -> None:
        with self._lock:
            self._buckets.clear()


class _AdaptiveTtlCache:
    """Bounded LRU+TTL response cache activated automatically during high server load."""

    def __init__(self, max_entries: int = 400) -> None:
        self._max_entries = max_entries
        self._entries: OrderedDict[tuple[Any, ...], tuple[float, Any]] = OrderedDict()
        self._lock = threading.Lock()

    def get(self, key: tuple[Any, ...], ttl_sec: float) -> Any | None:
        if ttl_sec <= 0.0:
            return None
        now = time.monotonic()
        with self._lock:
            item = self._entries.get(key)
            if item is None:
                return None
            stored_at, payload = item
            if (now - stored_at) > ttl_sec:
                self._entries.pop(key, None)
                return None
            self._entries.move_to_end(key)
            return payload

    def set(self, key: tuple[Any, ...], payload: Any) -> None:
        now = time.monotonic()
        with self._lock:
            self._entries[key] = (now, payload)
            self._entries.move_to_end(key)
            while len(self._entries) > self._max_entries:
                self._entries.popitem(last=False)

    def clear(self) -> None:
        with self._lock:
            self._entries.clear()


_PUBLIC_WRITE_PATHS = frozenset({
    "/api/telemetry/batch",
    "/api/cell-towers/upload",
    "/api/metro/observations/upload",
    "/api/app-feed/ad-event",
})
_HEAVY_READ_PATHS = frozenset({
    "/api/corridors",
    "/api/buses/nearby",
    "/api/journey-route",
    "/api/interchanges/suggest",
    "/api/metro/journey",
})
_write_rate_limiter = _EndpointRateLimiter(max_requests=60, window_sec=60.0)
_read_rate_limiter = _EndpointRateLimiter(max_requests=240, window_sec=60.0)
_adaptive_cache = _AdaptiveTtlCache(max_entries=400)
_last_ram_gc_ts = 0.0


_enable_api_docs = os.getenv("ENABLE_API_DOCS", "").strip().lower() in ("1", "true", "yes")

app = FastAPI(
    title="CityZip Corridor API",
    version="0.1.0",
    lifespan=lifespan,
    docs_url="/docs" if _enable_api_docs else None,
    redoc_url="/redoc" if _enable_api_docs else None,
    openapi_url="/openapi.json" if _enable_api_docs else None,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["GET", "POST", "HEAD"],
    allow_headers=["*"],
)


@app.middleware("http")
async def _track_server_metrics(request: Request, call_next: Any) -> Response:
    global _last_ram_gc_ts
    path = request.url.path
    if request.method == "POST" and path in _PUBLIC_WRITE_PATHS:
        if not _write_rate_limiter.allow(client_ip_from_request(request)):
            return JSONResponse({"detail": "Rate limit exceeded. Please slow down."}, status_code=429)
    elif request.method == "GET" and path in _HEAVY_READ_PATHS:
        if not _read_rate_limiter.allow(client_ip_from_request(request)):
            return JSONResponse({"detail": "Too many requests. Please wait a moment."}, status_code=429)

    if state.server_metrics.is_ram_pressure():
        now = time.monotonic()
        if (now - _last_ram_gc_ts) >= 60.0:
            _last_ram_gc_ts = now
            _adaptive_cache.clear()
            await asyncio.to_thread(gc.collect)

    state.server_metrics.begin_request()
    t0 = time.perf_counter()
    status_code = 500
    try:
        response = await call_next(request)
        status_code = response.status_code
        return response
    finally:
        elapsed_ms = (time.perf_counter() - t0) * 1000.0
        route = request.scope.get("route")
        endpoint = getattr(route, "path", None) or request.url.path
        state.server_metrics.end_request(endpoint, status_code, elapsed_ms)


@app.get("/")
def root() -> dict:
    return {
        "service": "CityZip Corridor API",
        "status": "ok",
        "health": "/health",
    }


@app.api_route("/ping", methods=["GET", "HEAD"])
def ping() -> dict[str, str]:
    """Minimal keep-alive endpoint for external cron monitors."""
    return {"status": "ok"}


@app.head("/health")
def health_head() -> Response:
    """Zero-body health check for external cron monitors."""
    return Response(status_code=200)


@app.get("/health")
def health() -> dict:
    if state.index is None or state.tracker is None:
        return {
            "status": "error" if state.init_error else "initializing",
            "error": state.init_error,
        }
    return {
        "status": "ok",
        "stops_count": len(state.index.stops),
        "routes_count": len(state.index.routes),
        "patterns_count": len(state.index.patterns),
        "metro_stations_count": len(state.metro_index.stations) if state.metro_index is not None else 0,
        "feeder_routes_count": len(state.shared_mobility_index.routes) if state.shared_mobility_index is not None else 0,
        "places_count": state.places_index.places_count if state.places_index is not None else 0,
        "aliases_count": state.places_index.aliases_count if state.places_index is not None else 0,
        "realtime": {
            "source_mode": state.tracker.source_mode,
            "raw_entities": state.tracker.total_raw_entities,
            "active_matched_buses": state.tracker.total_active_matched,
            "unmatched": state.tracker.unmatched_counts,
            "unknown_route_ids_count": state.tracker.unknown_route_ids_count,
            "unknown_route_ids_sample": state.tracker.unknown_route_ids_sample,
            "feed_timestamp": state.tracker.feed_timestamp,
            "feed_ok": state.tracker.last_error is None,
        },
    }


@app.get("/api/places/search")
async def search_places(
    q: str = Query(..., min_length=1, description="Stop, station, area, or landmark query"),
    mode: str = Query("all", description="Ranking/filter mode: all | bus | metro"),
    limit: int = Query(15, ge=1, le=30),
    photon: bool = Query(True, description="Allow cached Tier 3 Photon fallback when local hits are sparse"),
) -> dict:
    index, _ = await _require_ready()
    places_idx = state.places_index
    if places_idx is None:
        settings = load_settings()
        places_idx = PlacesIndex(
            places_db_path=settings.places_db_path,
            aliases_path=settings.aliases_path,
            cache_repo=state.places_cache_repo,
            photon_url=settings.photon_url,
            photon_timeout_sec=settings.photon_timeout_sec,
        )
        state.places_index = places_idx
    return await asyncio.to_thread(
        places_idx.search,
        query=q,
        bus_index=index,
        metro_index=state.metro_index,
        shared_mobility_index=state.shared_mobility_index,
        mode=mode,
        limit=limit,
        enable_photon=photon,
    )


@app.get("/api/stops/search")
async def search_stops(
    q: str = Query(..., min_length=1, description="Stop name search query"),
    limit: int = Query(20, ge=1, le=50),
    origin_stop_id: str | None = Query(
        None,
        description="Optional starting stop_id to restrict results to stops on the journey side of the road",
    ),
) -> dict:
    index, _ = await _require_ready()
    if origin_stop_id and origin_stop_id in index.stops:
        matches = await asyncio.to_thread(index.get_reachable_stops, origin_stop_id, query=q, limit=limit)
        return {
            "query": q,
            "stops": [
                {**asdict(stop), "distance_m": round(dist_m, 1)}
                for stop, _, dist_m in matches
            ],
        }
    stops = await asyncio.to_thread(index.search_stops, q, limit=limit)
    return {"query": q, "stops": [asdict(s) for s in stops]}


@app.get("/api/buses/nearby")
async def get_nearby_buses(
    lat: float = Query(..., ge=-90.0, le=90.0),
    lon: float = Query(..., ge=-180.0, le=180.0),
    radius_m: float = Query(1000.0, ge=200.0, le=5000.0),
    limit: int = Query(45, ge=1, le=80),
) -> JSONResponse:
    index, tracker = await _require_ready()
    ttl = state.server_metrics.adaptive_cache_ttl_sec()
    cache_key = ("nearby", round(lat, 3), round(lon, 3), round(radius_m, 0), limit)
    cached = _adaptive_cache.get(cache_key, ttl)
    if cached is None:
        cached = await asyncio.to_thread(
            build_nearby_buses_response,
            index=index,
            vehicles_by_route=tracker.vehicles_by_route,
            lat=lat,
            lon=lon,
            radius_m=radius_m,
            limit=limit,
        )
        if ttl > 0.0:
            _adaptive_cache.set(cache_key, cached)
    return JSONResponse(
        cached,
        headers={"X-Poll-Interval-Ms": str(state.server_metrics.recommended_poll_ms())},
    )


@app.get("/api/routes/search")
async def search_routes(
    q: str = Query(..., min_length=1, description="Bus route number search query"),
    limit: int = Query(30, ge=1, le=60),
) -> dict:
    index, tracker = await _require_ready()
    return await asyncio.to_thread(
        build_route_search_response,
        index=index,
        vehicles_by_route=tracker.vehicles_by_route,
        query=q,
        limit=limit,
    )


@app.get("/api/stops/reachable")
async def reachable_stops(
    origin_stop_id: str = Query(..., min_length=1, description="Starting stop_id"),
    limit: int = Query(50, ge=1, le=100),
) -> dict:
    index, _ = await _require_ready()
    if origin_stop_id not in index.stops:
        return {"origin_stop_id": origin_stop_id, "stops": []}
    matches = await asyncio.to_thread(index.get_reachable_stops, origin_stop_id, query="", limit=limit)
    return {
        "origin_stop_id": origin_stop_id,
        "stops": [
            {**asdict(stop), "distance_m": round(dist_m, 1)}
            for stop, _, dist_m in matches
        ],
    }


@app.get("/api/stops/nearby")
async def nearby_stops(
    lat: float = Query(..., ge=-90.0, le=90.0),
    lon: float = Query(..., ge=-180.0, le=180.0),
    radius_m: float = Query(500.0, ge=50.0, le=10000.0),
    limit: int = Query(12, ge=1, le=60),
) -> dict:
    index, _ = await _require_ready()
    matches = await asyncio.to_thread(index.nearby_stops, lat, lon, radius_m=radius_m, limit=limit)
    return {
        "lat": lat,
        "lon": lon,
        "stops": [
            {**asdict(stop), "distance_m": round(dist_m, 1)}
            for stop, dist_m in matches
        ],
    }


@app.get("/api/interchanges/suggest")
async def suggest_interchanges(
    origin_stop_id: str = Query(..., min_length=1, description="Current stop_id"),
    dest_q: str = Query("", description="Final destination stop name or query"),
    dest_stop_id: str | None = Query(None, description="Optional exact final destination stop_id"),
    limit: int = Query(5, ge=1, le=10),
) -> dict:
    if not dest_q.strip() and not dest_stop_id:
        return {"error": None, "origin_stop_id": origin_stop_id, "suggestions": []}
    index, tracker = await _require_ready()
    return await asyncio.to_thread(
        build_interchange_suggestions_response,
        index=index,
        vehicles_by_route=tracker.vehicles_by_route,
        origin_stop_id=origin_stop_id,
        dest_query=dest_q,
        dest_stop_id=dest_stop_id,
        limit=limit,
    )


@app.get("/api/corridors")
async def get_corridors(
    dest_q: str = Query(..., min_length=1, description="Destination stop name, area, or landmark query"),
    origin_stop_id: str | None = Query(None, description="Explicit starting stop_id"),
    lat: float | None = Query(None, ge=-90.0, le=90.0),
    lon: float | None = Query(None, ge=-180.0, le=180.0),
    dest_lat: float | None = Query(None, ge=-90.0, le=90.0),
    dest_lon: float | None = Query(None, ge=-180.0, le=180.0),
    max_km: float = Query(5.0, ge=0.5, le=20.0),
    via_stop_id: str | None = Query(None, description="Optional intermediate interchange stop_id"),
    x_install_id: str | None = Header(default=None),
) -> JSONResponse:
    if origin_stop_id is None and (lat is None or lon is None):
        raise HTTPException(
            status_code=400,
            detail="Provide either origin_stop_id or both lat and lon.",
        )
    if state.telemetry_repo is not None and x_install_id:
        state.telemetry_repo.touch_live_presence(x_install_id, in_journey=False)
    index, tracker = await _require_ready()
    ttl = state.server_metrics.adaptive_cache_ttl_sec()
    cache_key = (
        "corridors",
        dest_q.strip().lower(),
        origin_stop_id or "",
        round(lat, 3) if lat is not None else None,
        round(lon, 3) if lon is not None else None,
        round(dest_lat, 3) if dest_lat is not None else None,
        round(dest_lon, 3) if dest_lon is not None else None,
        round(max_km, 1),
        via_stop_id or "",
    )
    cached = _adaptive_cache.get(cache_key, ttl)
    if cached is None:
        cached = await asyncio.to_thread(
            build_corridors_response,
            index=index,
            vehicles_by_route=tracker.vehicles_by_route,
            dest_query=dest_q,
            origin_stop_id=origin_stop_id,
            user_lat=lat,
            user_lon=lon,
            dest_lat=dest_lat,
            dest_lon=dest_lon,
            max_km=max_km,
            via_stop_id=via_stop_id,
            metro_index=state.metro_index,
            shared_mobility_index=state.shared_mobility_index,
        )
        if ttl > 0.0:
            _adaptive_cache.set(cache_key, cached)
    return JSONResponse(
        cached,
        headers={"X-Poll-Interval-Ms": str(state.server_metrics.recommended_poll_ms())},
    )


@app.get("/api/metro/network")
async def get_metro_network() -> Response:
    await _require_ready()
    if state.metro_index is None:
        return JSONResponse({"lines": [], "stations": []})
    cache_key = id(state.metro_index)
    cached_bytes = _metro_network_payload_cache.get(cache_key)
    if cached_bytes is None:
        payload = await asyncio.to_thread(state.metro_index.network_payload)
        cached_bytes = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        _metro_network_payload_cache.clear()
        _metro_network_payload_cache[cache_key] = cached_bytes
    return Response(
        content=cached_bytes,
        media_type="application/json",
        headers={"Cache-Control": "public, max-age=86400"},
    )


@app.get("/api/metro/stations/nearby")
async def get_nearby_metro_stations(
    lat: float = Query(..., ge=-90.0, le=90.0),
    lon: float = Query(..., ge=-180.0, le=180.0),
    radius_m: float = Query(800.0, ge=50.0, le=10000.0),
    limit: int = Query(5, ge=1, le=20),
) -> dict:
    await _require_ready()
    if state.metro_index is None:
        return {"lat": lat, "lon": lon, "stations": []}
    stations = await asyncio.to_thread(
        state.metro_index.nearby_stations, lat, lon, radius_m=radius_m, limit=limit
    )
    return {"lat": lat, "lon": lon, "stations": stations}


@app.get("/api/metro/schematic")
async def get_metro_schematic() -> JSONResponse:
    await _require_ready()
    if state.metro_index is None:
        return JSONResponse({"canvas_width": 1000.0, "canvas_height": 1000.0, "lines": [], "stations": []})
    payload = await asyncio.to_thread(state.metro_index.schematic_payload)
    return JSONResponse(payload, headers={"Cache-Control": "public, max-age=86400"})


@app.get("/api/metro/stations/search")
async def search_metro_stations(
    q: str = Query(..., min_length=1, description="Metro station search query"),
    limit: int = Query(15, ge=1, le=50),
) -> dict:
    await _require_ready()
    if state.metro_index is None:
        return {"query": q, "stations": []}
    stations = await asyncio.to_thread(state.metro_index.search_stations, q, limit=limit)
    return {"query": q, "stations": stations}


@app.get("/api/metro/stations/{stop_id}")
async def get_metro_station_details(stop_id: str) -> JSONResponse:
    await _require_ready()
    if state.metro_index is None:
        raise HTTPException(status_code=503, detail="Metro index unavailable")
    details = await asyncio.to_thread(
        state.metro_index.station_details_payload,
        stop_id,
        bus_index=state.index,
        shared_mobility_index=state.shared_mobility_index,
    )
    if details is None:
        raise HTTPException(status_code=404, detail="Metro station not found")
    return JSONResponse(details, headers={"Cache-Control": "public, max-age=86400"})


@app.get("/api/metro/journey")
async def plan_metro_journey(
    from_station_id: str | None = Query(None),
    to_station_id: str | None = Query(None),
    from_lat: float | None = Query(None, ge=-90.0, le=90.0),
    from_lon: float | None = Query(None, ge=-180.0, le=180.0),
    from_label: str = Query(""),
    to_lat: float | None = Query(None, ge=-90.0, le=90.0),
    to_lon: float | None = Query(None, ge=-180.0, le=180.0),
    to_label: str = Query(""),
) -> JSONResponse:
    await _require_ready()
    if state.metro_index is None:
        raise HTTPException(status_code=503, detail="Metro index unavailable")
    has_origin = bool(from_station_id) or (from_lat is not None and from_lon is not None)
    has_dest = bool(to_station_id) or (to_lat is not None and to_lon is not None)
    if not has_origin or not has_dest:
        raise HTTPException(
            status_code=400,
            detail="Provide station_id or (lat, lon) for both origin and destination.",
        )
    if from_station_id and to_station_id and from_station_id == to_station_id:
        raise HTTPException(status_code=400, detail="Origin and destination stations must differ")

    def _build() -> dict[str, Any] | None:
        door_lookup = state.metro_obs_repo.get_door_side_lookup() if state.metro_obs_repo else None
        recent_delays = state.metro_obs_repo.get_recent_delays() if state.metro_obs_repo else None
        vehicles = state.tracker.vehicles_by_route if state.tracker is not None else {}
        return state.metro_index.plan_metro_journeys_for_locations(
            from_station_id=from_station_id,
            to_station_id=to_station_id,
            from_lat=from_lat,
            from_lon=from_lon,
            from_label=from_label,
            to_lat=to_lat,
            to_lon=to_lon,
            to_label=to_label,
            bus_index=state.index,
            vehicles_by_route=vehicles,
            shared_mobility_index=state.shared_mobility_index,
            door_side_lookup=door_lookup,
            recent_delays=recent_delays,
        )

    result = await asyncio.to_thread(_build)
    if result is None:
        raise HTTPException(status_code=404, detail="No Metro route found between these locations")
    return JSONResponse(result, headers={"Cache-Control": "public, max-age=120"})


class MetroObservationIn(BaseModel):
    station_id: str = Field(..., min_length=1, max_length=64)
    station_name: str = Field(default="", max_length=100)
    line_key: str = Field(default="", max_length=32)
    direction_headsign: str = Field(default="", max_length=120)
    door_side: str = Field(default="", max_length=16)
    delay_note: str = Field(default="", max_length=200)
    event_kind: str = Field(default="", max_length=32)
    cell_keys: list[str] = Field(default_factory=list, max_length=20)
    source: str = Field(default="audio_announcement", max_length=32)
    observed_at_ms: int = 0


class MetroObservationUploadRequest(BaseModel):
    observations: list[MetroObservationIn] = Field(default_factory=list, max_length=100)


@app.post("/api/metro/observations/upload")
async def upload_metro_observations(body: MetroObservationUploadRequest) -> dict:
    await _require_ready()
    if state.metro_index is None:
        raise HTTPException(status_code=503, detail="Metro index unavailable")
    obs_repo = _ensure_metro_obs_repo_ready()
    payloads = [
        MetroObservationPayload(
            station_id=o.station_id,
            station_name=o.station_name,
            line_key=o.line_key,
            direction_headsign=o.direction_headsign,
            door_side=o.door_side,
            delay_note=o.delay_note,
            event_kind=o.event_kind,
            cell_keys=o.cell_keys,
            source=o.source,
            observed_at_ms=o.observed_at_ms,
        )
        for o in body.observations
    ]
    accepted, rejected = await asyncio.to_thread(
        obs_repo.record_observations,
        payloads,
        set(state.metro_index.stations.keys()),
    )
    return {
        "accepted": accepted,
        "rejected": rejected,
        "backend": obs_repo.backend_name,
    }


@app.get("/api/metro/delays")
async def get_metro_delays(
    max_age_sec: int = Query(1800, ge=60, le=7200),
    limit: int = Query(40, ge=1, le=200),
) -> dict:
    await _require_ready()
    if state.metro_obs_repo is None:
        return {"delays": []}
    delays = await asyncio.to_thread(
        state.metro_obs_repo.get_recent_delays, max_age_sec=max_age_sec, limit=limit
    )
    return {"delays": delays}


@app.get("/api/stops/end-context")
async def get_stop_end_context(
    stop_id: str | None = Query(None, description="Bus GTFS stop_id"),
    lat: float | None = Query(None, ge=-90.0, le=90.0),
    lon: float | None = Query(None, ge=-180.0, le=180.0),
) -> dict:
    index, _ = await _require_ready()
    target_name = ""
    target_lat = lat
    target_lon = lon
    if stop_id:
        st = index.stops.get(stop_id)
        if st is None:
            raise HTTPException(status_code=404, detail="Stop not found")
        target_name = st.name
        target_lat = st.lat
        target_lon = st.lon
    elif target_lat is None or target_lon is None:
        raise HTTPException(status_code=400, detail="Provide stop_id or lat and lon")

    def _compute() -> dict[str, Any]:
        nearby_bus = index.nearby_stops(target_lat, target_lon, radius_m=500.0, limit=8)
        nearby_areas: list[str] = []
        seen: set[str] = set()
        nearby_bus_stops: list[str] = []
        if target_name:
            clean_self = _clean_area_label(target_name)
            if clean_self:
                seen.add(clean_self.lower())
        for bs, _ in nearby_bus:
            clean = _clean_area_label(bs.name)
            if clean and clean not in nearby_bus_stops:
                nearby_bus_stops.append(clean)
            if clean and clean.lower() not in seen and len(nearby_areas) < 8:
                seen.add(clean.lower())
                nearby_areas.append(clean)

        nearby_metro: list[dict[str, Any]] = []
        if state.metro_index is not None:
            nearby_metro = state.metro_index.nearby_stations(
                target_lat, target_lon, radius_m=1800.0, limit=3
            )
            for ms in nearby_metro:
                for area in ms.get("nearby_areas", []):
                    clean_a = _clean_area_label(str(area))
                    if clean_a and clean_a.lower() not in seen and len(nearby_areas) < 10:
                        seen.add(clean_a.lower())
                        nearby_areas.append(clean_a)

        nearby_feeders: list[dict[str, Any]] = []
        if state.shared_mobility_index is not None:
            nearby_feeders = state.shared_mobility_index.nearby_feeders(
                target_lat, target_lon, radius_m=600.0, limit=5
            )

        return {
            "stop_id": stop_id or "",
            "name": target_name,
            "lat": round(float(target_lat), 6),
            "lon": round(float(target_lon), 6),
            "nearby_areas": nearby_areas,
            "nearby_bus_stops": nearby_bus_stops[:6],
            "nearby_metro": nearby_metro,
            "nearby_feeders": nearby_feeders,
        }

    return await asyncio.to_thread(_compute)


@app.get("/api/feeders/nearby")
async def get_nearby_feeders(
    lat: float = Query(..., ge=-90.0, le=90.0),
    lon: float = Query(..., ge=-180.0, le=180.0),
    radius_m: float = Query(600.0, ge=50.0, le=5000.0),
    limit: int = Query(6, ge=1, le=20),
) -> dict:
    await _require_ready()
    if state.shared_mobility_index is None:
        return {"lat": lat, "lon": lon, "feeders": []}
    feeders = await asyncio.to_thread(
        state.shared_mobility_index.nearby_feeders, lat, lon, radius_m=radius_m, limit=limit
    )
    return {"lat": lat, "lon": lon, "feeders": feeders}


@app.get("/api/bus-details")
async def get_bus_details(
    route_id: str = Query(..., min_length=1),
    vehicle_id: str | None = Query(None),
    origin_stop_id: str | None = Query(None),
    dest_q: str | None = Query(None),
) -> dict:
    index, tracker = await _require_ready()
    res = await asyncio.to_thread(
        build_bus_details_response,
        index=index,
        vehicles_by_route=tracker.vehicles_by_route,
        route_id=route_id,
        vehicle_id=vehicle_id,
        origin_stop_id=origin_stop_id,
        dest_query=dest_q,
    )
    if res.get("error"):
        raise HTTPException(status_code=404, detail=res["error"])
    return res


@app.get("/api/journey-route")
async def get_journey_route(
    origin_stop_id: str = Query(..., min_length=1),
    dest_q: str = Query("", description="Destination stop name or query"),
    dest_stop_id: str | None = Query(None, description="Optional exact destination stop_id"),
    route_ids: str | None = Query(None, description="Optional comma-separated route_ids from selected road card"),
    x_install_id: str | None = Header(default=None),
) -> dict:
    if not dest_q.strip() and not dest_stop_id:
        raise HTTPException(status_code=400, detail="Provide dest_q or dest_stop_id.")
    if state.telemetry_repo is not None and x_install_id:
        state.telemetry_repo.touch_live_presence(x_install_id, in_journey=True)
    index, _ = await _require_ready()
    parsed_route_ids = (
        [r.strip() for r in route_ids.split(",") if r.strip()] if route_ids else None
    )
    res = await asyncio.to_thread(
        build_journey_route_response,
        index=index,
        origin_stop_id=origin_stop_id,
        dest_query=dest_q,
        dest_stop_id=dest_stop_id,
        route_ids=parsed_route_ids,
    )
    if res.get("error"):
        raise HTTPException(status_code=404, detail=res["error"])
    return res


class CellTowerRecordIn(BaseModel):
    key: str
    mean_lat: float
    mean_lon: float
    spread_radius_m: float = 250.0
    sample_count: int = 1
    last_seen_ms: int = 0
    stop_ids: list[str] = Field(default_factory=list)
    source: str = Field(default="gps", max_length=32)


class CellTowerUploadRequest(BaseModel):
    records: list[CellTowerRecordIn] = Field(default_factory=list, max_length=250)


@app.post("/api/cell-towers/upload")
async def upload_cell_towers(body: CellTowerUploadRequest) -> dict:
    index, _ = await _require_ready()
    if state.cell_repo is None:
        raise HTTPException(status_code=503, detail="Cell tower store unavailable.")
    valid_stop_ids = set(index.stops.keys())
    if state.metro_index is not None:
        valid_stop_ids |= {f"metro:{sid}" for sid in state.metro_index.stations.keys()}
    payloads = [
        CellTowerPayload(
            key=r.key,
            mean_lat=r.mean_lat,
            mean_lon=r.mean_lon,
            spread_radius_m=r.spread_radius_m,
            sample_count=r.sample_count,
            last_seen_ms=r.last_seen_ms,
            stop_ids=r.stop_ids,
            source=r.source,
        )
        for r in body.records
    ]
    accepted, rejected = await asyncio.to_thread(
        state.cell_repo.merge_observations,
        payloads,
        valid_stop_ids,
    )
    return {
        "accepted": accepted,
        "rejected": rejected,
        "backend": state.cell_repo.backend_name,
    }


@app.get("/api/cell-towers/by-stops")
async def get_cell_towers_by_stops(
    stop_ids: str = Query(..., min_length=1, description="Comma-separated stop_ids along the route"),
    limit: int = Query(250, ge=1, le=500),
) -> dict:
    await _require_ready()
    if state.cell_repo is None:
        return {"records": []}
    parsed_ids = [s.strip() for s in stop_ids.split(",") if s.strip()]
    records = await asyncio.to_thread(state.cell_repo.get_towers_for_stops, parsed_ids, limit)
    return {"records": records}


class TelemetryInstallProfileDto(BaseModel):
    install_id: str = Field(..., min_length=8, max_length=64)
    app_version: str = Field(default="1.1", max_length=32)
    version_code: int = Field(default=0, ge=0)
    os_sdk: int = Field(default=0, ge=0, le=100)
    os_release: str = Field(default="", max_length=32)
    device_manufacturer: str = Field(default="", max_length=48)
    device_model: str = Field(default="", max_length=64)
    app_language: str = Field(default="SYSTEM", max_length=16)
    theme_mode: str = Field(default="SYSTEM", max_length=16)
    view_mode: str = Field(default="ROAD", max_length=16)


class TelemetryEventDto(BaseModel):
    client_ts_ms: int = 0
    session_id: str = Field(default="default", max_length=64)
    event_name: str = Field(..., min_length=1, max_length=64)
    app_language: str = Field(default="SYSTEM", max_length=16)
    properties: dict[str, Any] = Field(default_factory=dict)


class TelemetryCrashDto(BaseModel):
    client_ts_ms: int = 0
    app_version: str = Field(default="1.1", max_length=32)
    version_code: int = Field(default=0, ge=0)
    os_sdk: int = Field(default=0, ge=0, le=100)
    os_release: str = Field(default="", max_length=32)
    device_model: str = Field(default="", max_length=64)
    app_language: str = Field(default="SYSTEM", max_length=16)
    screen: str = Field(default="UNKNOWN", max_length=64)
    is_fatal: bool = False
    error_type: str = Field(..., min_length=1, max_length=160)
    error_message: str = Field(default="", max_length=1000)
    stack_trace: str = Field(default="", max_length=20000)
    breadcrumbs: list[str] = Field(default_factory=list, max_length=30)
    context: dict[str, Any] = Field(default_factory=dict)


class TelemetryBatchRequest(BaseModel):
    profile: TelemetryInstallProfileDto
    events: list[TelemetryEventDto] = Field(default_factory=list, max_length=100)
    crashes: list[TelemetryCrashDto] = Field(default_factory=list, max_length=25)


class AdminLoginRequest(BaseModel):
    key: str = Field(..., min_length=1, max_length=256)


class ResolveIssueRequest(BaseModel):
    resolved: bool = True


@app.post("/api/telemetry/batch")
async def ingest_telemetry_batch(body: TelemetryBatchRequest) -> dict:
    repo, _ = _ensure_telemetry_ready()
    profile = InstallProfileIn(
        install_id=body.profile.install_id,
        app_version=body.profile.app_version,
        version_code=body.profile.version_code,
        os_sdk=body.profile.os_sdk,
        os_release=body.profile.os_release,
        device_manufacturer=body.profile.device_manufacturer,
        device_model=body.profile.device_model,
        app_language=body.profile.app_language,
        theme_mode=body.profile.theme_mode,
        view_mode=body.profile.view_mode,
    )
    events = [
        TelemetryEventIn(
            client_ts_ms=e.client_ts_ms,
            session_id=e.session_id,
            event_name=e.event_name,
            app_language=e.app_language,
            properties=e.properties,
        )
        for e in body.events
    ]
    crashes = [
        TelemetryCrashIn(
            client_ts_ms=c.client_ts_ms,
            app_version=c.app_version,
            version_code=c.version_code,
            os_sdk=c.os_sdk,
            os_release=c.os_release,
            device_model=c.device_model,
            app_language=c.app_language,
            screen=c.screen,
            is_fatal=c.is_fatal,
            error_type=c.error_type,
            error_message=c.error_message,
            stack_trace=c.stack_trace,
            breadcrumbs=c.breadcrumbs,
            context=c.context,
        )
        for c in body.crashes
    ]
    try:
        ev_count, cr_count = await asyncio.to_thread(repo.ingest_batch, profile, events, crashes)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {
        "accepted_events": ev_count,
        "accepted_crashes": cr_count,
        "backend": repo.backend_name,
    }


@app.get("/dashboard", response_class=HTMLResponse)
@app.get("/dashboard/ads", response_class=HTMLResponse)
@app.get("/dashboard/crashes", response_class=HTMLResponse)
@app.get("/dashboard/server", response_class=HTMLResponse)
@app.get("/dashboard/feedback", response_class=HTMLResponse)
async def telemetry_dashboard(request: Request) -> Response:
    _, admin_key = _ensure_telemetry_ready()
    if not admin_key:
        raise HTTPException(status_code=404, detail="Not found")
    if not is_admin_authenticated(request, admin_key):
        return HTMLResponse(content=LOGIN_PAGE_HTML, status_code=200, headers=ADMIN_SECURITY_HEADERS)
    if not _DASHBOARD_HTML_PATH.is_file():
        raise HTTPException(status_code=500, detail="Dashboard template missing.")
    html = await asyncio.to_thread(_DASHBOARD_HTML_PATH.read_text, encoding="utf-8")
    return HTMLResponse(content=html, status_code=200, headers=ADMIN_SECURITY_HEADERS)


@app.get("/dashboard/cell-towers", response_class=HTMLResponse)
async def cell_towers_dashboard(request: Request) -> Response:
    _, admin_key = _ensure_telemetry_ready()
    if not admin_key:
        raise HTTPException(status_code=404, detail="Not found")
    if not is_admin_authenticated(request, admin_key):
        return HTMLResponse(content=LOGIN_PAGE_HTML, status_code=200, headers=ADMIN_SECURITY_HEADERS)
    if not _CELL_DASHBOARD_HTML_PATH.is_file():
        raise HTTPException(status_code=500, detail="Cell towers dashboard template missing.")
    html = await asyncio.to_thread(_CELL_DASHBOARD_HTML_PATH.read_text, encoding="utf-8")
    return HTMLResponse(content=html, status_code=200, headers=ADMIN_SECURITY_HEADERS)


@app.get("/dashboard/metro-locks", response_class=HTMLResponse)
async def metro_locks_dashboard(request: Request) -> Response:
    _, admin_key = _ensure_telemetry_ready()
    if not admin_key:
        raise HTTPException(status_code=404, detail="Not found")
    if not is_admin_authenticated(request, admin_key):
        return HTMLResponse(content=LOGIN_PAGE_HTML, status_code=200, headers=ADMIN_SECURITY_HEADERS)
    if not _METRO_LOCKS_DASHBOARD_HTML_PATH.is_file():
        raise HTTPException(status_code=500, detail="Metro locks dashboard template missing.")
    html = await asyncio.to_thread(_METRO_LOCKS_DASHBOARD_HTML_PATH.read_text, encoding="utf-8")
    return HTMLResponse(content=html, status_code=200, headers=ADMIN_SECURITY_HEADERS)


@app.get("/privacy", response_class=HTMLResponse)
@app.get("/privacy-policy", response_class=HTMLResponse)
async def privacy_policy() -> Response:
    if not _PRIVACY_HTML_PATH.is_file():
        raise HTTPException(status_code=500, detail="Privacy policy template missing.")
    html = await asyncio.to_thread(_PRIVACY_HTML_PATH.read_text, encoding="utf-8")
    return HTMLResponse(content=html, status_code=200)


@app.post("/admin/telemetry/login")
async def admin_telemetry_login(request: Request, body: AdminLoginRequest) -> Response:
    _, admin_key = _ensure_telemetry_ready()
    if not admin_key:
        raise HTTPException(status_code=404, detail="Not found")
    client_ip = client_ip_from_request(request)
    if state.login_limiter.is_blocked(client_ip):
        raise HTTPException(
            status_code=429,
            detail="Too many failed attempts. Please wait a few minutes and try again.",
        )
    if not hmac.compare_digest(body.key.strip(), admin_key):
        state.login_limiter.record_failure(client_ip)
        raise HTTPException(status_code=401, detail="Invalid admin key")

    state.login_limiter.clear(client_ip)
    token = sign_admin_token(admin_key)
    resp = JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)
    resp.set_cookie(
        key=ADMIN_SESSION_COOKIE,
        value=token,
        max_age=7 * 24 * 60 * 60,
        httponly=True,
        secure=is_https_request(request),
        samesite="strict",
        path="/",
    )
    return resp


@app.post("/admin/telemetry/logout")
async def admin_telemetry_logout(request: Request) -> Response:
    _, admin_key = _ensure_telemetry_ready()
    if not admin_key:
        raise HTTPException(status_code=404, detail="Not found")
    resp = JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)
    resp.delete_cookie(key=ADMIN_SESSION_COOKIE, path="/")
    return resp


@app.get("/admin/telemetry/summary")
async def admin_telemetry_summary(
    request: Request,
    range: str = Query("7d", pattern="^(today|7d|30d)$"),
) -> JSONResponse:
    repo, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)

    now_mono = time.monotonic()
    cache_key = (
        range,
        id(repo),
        id(state.cell_repo),
        id(state.metro_obs_repo),
        id(state.bus_alert_repo),
    )
    cached = _telemetry_summary_cache.get(cache_key)
    if cached is not None and (now_mono - cached[0]) < _TELEMETRY_SUMMARY_CACHE_TTL_SEC:
        summary = dict(cached[1])
        db_bytes = cached[2]
    else:
        def _fetch_main_and_db_size() -> tuple[dict[str, Any], int | None]:
            main_summary = repo.get_dashboard_summary(range)
            try:
                size_bytes = repo.get_database_size_bytes()
            except Exception as exc:
                logger.warning("Failed to fetch database size: %s", exc)
                size_bytes = None
            return main_summary, size_bytes

        async def _safe_cell() -> dict[str, Any] | None:
            try:
                cell_repo = _ensure_cell_repo_ready()
                return await asyncio.to_thread(cell_repo.get_dashboard_summary, 1)
            except Exception as exc:
                logger.warning("Failed to fetch cell tower count for telemetry summary: %s", exc)
                return None

        async def _safe_metro() -> dict[str, Any] | None:
            try:
                obs_repo = _ensure_metro_obs_repo_ready()
                return await asyncio.to_thread(obs_repo.get_station_locks_summary, 1)
            except Exception as exc:
                logger.warning("Failed to fetch metro lock count for telemetry summary: %s", exc)
                return None

        async def _safe_alerts() -> dict[str, Any] | None:
            try:
                alert_repo = _ensure_bus_alert_repo_ready()
                return await asyncio.to_thread(alert_repo.get_dashboard_stats)
            except Exception as exc:
                logger.warning("Failed to fetch scheduled alert stats: %s", exc)
                return None

        (summary, db_bytes), cell_summary, metro_summary, alert_stats = await asyncio.gather(
            asyncio.to_thread(_fetch_main_and_db_size),
            _safe_cell(),
            _safe_metro(),
            _safe_alerts(),
        )
        overview = summary.setdefault("overview", {})
        if cell_summary is not None:
            overview["cell_towers_total"] = cell_summary["total_towers"]
            overview["cell_stops_covered"] = cell_summary["unique_stops_covered"]
        if metro_summary is not None:
            overview["metro_locks_total"] = metro_summary["total_audio_locks"]
            overview["metro_stations_locked"] = metro_summary["unique_stations_locked"]
        if alert_stats is not None:
            overview["scheduled_alerts_active"] = alert_stats["active_scheduled_alerts"]
            overview["push_devices_total"] = alert_stats["push_devices"]
            overview["alerts_sent_today"] = alert_stats["alerts_sent_today"]
            summary["scheduled_alerts"] = alert_stats
        _telemetry_summary_cache[cache_key] = (now_mono, dict(summary), db_bytes)

    try:
        realtime_stats = None
        if state.tracker is not None:
            feed_ts = state.tracker.feed_timestamp
            feed_age_sec = max(0, int(time.time() - feed_ts)) if feed_ts else None
            realtime_stats = {
                "source_mode": state.tracker.source_mode,
                "active_matched_buses": state.tracker.total_active_matched,
                "raw_entities": state.tracker.total_raw_entities,
                "feed_age_sec": feed_age_sec,
                "last_error": state.tracker.last_error,
            }
        summary["server"] = await asyncio.to_thread(
            state.server_metrics.snapshot,
            db_backend=repo.backend_name,
            db_used_bytes=db_bytes,
            realtime_stats=realtime_stats,
        )
    except Exception as exc:
        logger.warning("Failed to collect server usage metrics: %s", exc)
    return JSONResponse(summary, headers=ADMIN_SECURITY_HEADERS)


@app.get("/admin/telemetry/cell-towers")
async def admin_cell_towers(
    request: Request,
    limit: int = Query(2000, ge=1, le=5000),
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    cell_repo = _ensure_cell_repo_ready()
    raw = await asyncio.to_thread(cell_repo.get_dashboard_summary, limit)

    stops_lookup = state.index.stops if state.index is not None else {}
    metro_lookup = state.metro_index.stations if state.metro_index is not None else {}
    rat_counts: Counter[str] = Counter()
    operator_counts: Counter[str] = Counter()
    enriched: list[dict[str, Any]] = []

    for tower in raw["towers"]:
        meta = parse_cell_key(tower["key"])
        rat_counts[meta["rat"]] += 1
        operator_counts[meta["operator"]] += 1

        last_ms = int(tower.get("last_seen_ms") or 0)
        last_ist = (
            datetime.fromtimestamp(last_ms / 1000.0, tz=_IST).strftime("%d %b %I:%M %p IST")
            if last_ms > 0
            else "Unknown"
        )

        stop_details: list[dict[str, Any]] = []
        for sid in tower.get("stop_ids", []):
            if sid.startswith("metro:"):
                ms = metro_lookup.get(sid[6:])
                if ms is not None:
                    stop_details.append(
                        {
                            "stop_id": sid,
                            "name": f"{ms.name} (Metro)",
                            "lat": round(float(ms.lat), 6),
                            "lon": round(float(ms.lon), 6),
                        }
                    )
                    continue
            stop = stops_lookup.get(sid)
            if stop is not None:
                stop_details.append(
                    {
                        "stop_id": sid,
                        "name": stop.name,
                        "lat": round(float(stop.lat), 6),
                        "lon": round(float(stop.lon), 6),
                    }
                )
            else:
                stop_details.append({"stop_id": sid, "name": f"Stop {sid}", "lat": None, "lon": None})

        enriched.append(
            {
                **tower,
                **meta,
                "last_seen_ist": last_ist,
                "stops": stop_details,
            }
        )

    payload = {
        "backend": raw["backend"],
        "generated_at_ist": datetime.now(tz=_IST).strftime("%d %b %Y, %I:%M:%S %p IST"),
        "total_towers": raw["total_towers"],
        "total_observations": raw["total_observations"],
        "total_stop_links": raw["total_stop_links"],
        "unique_stops_covered": raw["unique_stops_covered"],
        "by_rat": dict(rat_counts.most_common()),
        "by_operator": dict(operator_counts.most_common()),
        "towers": enriched,
    }
    return JSONResponse(payload, headers=ADMIN_SECURITY_HEADERS)


@app.get("/admin/telemetry/metro-locks")
async def admin_metro_locks(
    request: Request,
    limit: int = Query(300, ge=1, le=1000),
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    obs_repo = _ensure_metro_obs_repo_ready()
    cell_repo = _ensure_cell_repo_ready()

    locks_raw = await asyncio.to_thread(obs_repo.get_station_locks_summary, limit)
    cells_raw = await asyncio.to_thread(cell_repo.get_dashboard_summary, 5000)
    metro_lookup = state.metro_index.stations if state.metro_index is not None else {}

    def fmt_ist(ts_ms: int) -> str:
        if ts_ms <= 0:
            return "Unknown"
        return datetime.fromtimestamp(ts_ms / 1000.0, tz=_IST).strftime("%d %b %I:%M %p IST")

    # Station-by-station aggregation combining sound-engine locks, door votes, and cell-tower links
    stations_map: dict[str, dict[str, Any]] = {}

    def ensure_station(sid: str, fallback_name: str = "", line_key: str = "") -> dict[str, Any]:
        clean_id = sid[6:] if sid.startswith("metro:") else sid
        entry = stations_map.get(clean_id)
        if entry is None:
            ms = metro_lookup.get(clean_id)
            st_name = (ms.name if ms is not None else "") or fallback_name or f"Station {clean_id}"
            lines = (
                [ln.get("line_name") or ln.get("line_key", "") for ln in ms.lines]
                if ms is not None and hasattr(ms, "lines") and isinstance(ms.lines, list)
                else ([line_key] if line_key else [])
            )
            entry = {
                "station_id": clean_id,
                "station_name": st_name,
                "line_key": line_key or (lines[0] if lines else ""),
                "audio_lock_count": 0,
                "door_votes_left": 0,
                "door_votes_right": 0,
                "delay_count": 0,
                "cell_towers": {},
                "last_seen_ms": 0,
            }
            stations_map[clean_id] = entry
        elif line_key and not entry["line_key"]:
            entry["line_key"] = line_key
        return entry

    recent_events: list[dict[str, Any]] = []
    for ev in locks_raw["recent_locks"]:
        sid = ev["station_id"]
        st = ensure_station(sid, ev["station_name"], ev["line_key"])
        st["audio_lock_count"] += 1
        if ev["event_kind"] == "delay" or ev["delay_note"]:
            st["delay_count"] += 1
        if ev["observed_at_ms"] > st["last_seen_ms"]:
            st["last_seen_ms"] = ev["observed_at_ms"]
        for ck in ev["cell_keys"]:
            meta = parse_cell_key(ck)
            st["cell_towers"].setdefault(
                ck,
                {
                    "key": ck,
                    "operator": meta["operator"],
                    "rat": meta["rat"],
                    "source": ev["source"],
                    "samples": 1,
                },
            )
        recent_events.append(
            {
                **ev,
                "station_name": st["station_name"],
                "observed_at_ist": fmt_ist(ev["observed_at_ms"]),
                "cells": [
                    {**parse_cell_key(ck), "key": ck}
                    for ck in ev["cell_keys"]
                ],
            }
        )

    for dv in locks_raw["door_votes"]:
        st = ensure_station(dv["station_id"], "", dv["line_key"])
        if dv["door_side"] == "LEFT":
            st["door_votes_left"] += dv["vote_count"]
        elif dv["door_side"] == "RIGHT":
            st["door_votes_right"] += dv["vote_count"]
        if dv["updated_at_ms"] > st["last_seen_ms"]:
            st["last_seen_ms"] = dv["updated_at_ms"]

    metro_cell_towers_count = 0
    audio_cell_towers_count = 0
    for tower in cells_raw["towers"]:
        is_audio = tower.get("source") == "audio_announcement"
        metro_sids = [s for s in tower.get("stop_ids", []) if str(s).startswith("metro:")]
        if is_audio:
            audio_cell_towers_count += 1
        if metro_sids:
            metro_cell_towers_count += 1
        for msid in metro_sids:
            st = ensure_station(msid)
            meta = parse_cell_key(tower["key"])
            st["cell_towers"][tower["key"]] = {
                "key": tower["key"],
                "operator": meta["operator"],
                "rat": meta["rat"],
                "source": tower.get("source", "gps"),
                "samples": tower.get("sample_count", 1),
            }
            if int(tower.get("last_seen_ms") or 0) > st["last_seen_ms"]:
                st["last_seen_ms"] = int(tower.get("last_seen_ms") or 0)

    stations_out = []
    for st in stations_map.values():
        towers_list = sorted(st["cell_towers"].values(), key=lambda x: x["samples"], reverse=True)
        stations_out.append(
            {
                "station_id": st["station_id"],
                "station_name": st["station_name"],
                "line_key": st["line_key"],
                "audio_lock_count": st["audio_lock_count"],
                "door_votes_left": st["door_votes_left"],
                "door_votes_right": st["door_votes_right"],
                "delay_count": st["delay_count"],
                "cell_tower_count": len(towers_list),
                "cell_towers": towers_list,
                "last_seen_ms": st["last_seen_ms"],
                "last_seen_ist": fmt_ist(st["last_seen_ms"]),
            }
        )
    stations_out.sort(key=lambda s: (s["last_seen_ms"], s["audio_lock_count"], s["cell_tower_count"]), reverse=True)

    payload = {
        "backend": locks_raw["backend"],
        "generated_at_ist": datetime.now(tz=_IST).strftime("%d %b %Y, %I:%M:%S %p IST"),
        "total_audio_locks": locks_raw["total_audio_locks"],
        "unique_stations_locked": len(stations_out),
        "total_door_votes": locks_raw["total_door_votes"],
        "total_delay_reports": locks_raw["total_delay_reports"],
        "metro_cell_towers_count": metro_cell_towers_count,
        "audio_cell_towers_count": audio_cell_towers_count,
        "stations": stations_out,
        "recent_events": recent_events,
    }
    return JSONResponse(payload, headers=ADMIN_SECURITY_HEADERS)


@app.post("/admin/telemetry/issues/{fingerprint}/resolve")
async def admin_resolve_issue(
    request: Request,
    fingerprint: str,
    body: ResolveIssueRequest,
) -> JSONResponse:
    repo, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    await asyncio.to_thread(repo.set_issue_resolved, fingerprint, body.resolved)
    _telemetry_summary_cache.clear()
    return JSONResponse({"ok": True, "fingerprint": fingerprint, "resolved": body.resolved}, headers=ADMIN_SECURITY_HEADERS)


class AdEventRequest(BaseModel):
    ad_id: str = Field(..., min_length=3, max_length=64)
    event_type: str = Field(..., pattern="^(impression|click)$")


class AnnouncementCreateRequest(BaseModel):
    title: str = Field(..., min_length=1, max_length=120)
    message: str = Field(..., min_length=1, max_length=600)
    severity: str = Field("info", max_length=16)
    action_label: str = Field("", max_length=40)
    action_route: str = Field("", max_length=64)
    starts_at_ms: int = 0
    ends_at_ms: int = 0
    min_version_code: int = 0
    max_version_code: int = 0
    is_active: bool = True


class ToggleActiveRequest(BaseModel):
    is_active: bool


class AppConfigUpdateRequest(BaseModel):
    advertise_text: str | None = Field(None, max_length=4000)
    min_supported_version_code: int | None = Field(None, ge=0, le=99999999)
    server_url: str | None = Field(None, max_length=256)
    home_top_ad_provider: str | None = Field(None, max_length=32)
    home_top_admob_unit_id: str | None = Field(None, max_length=128)
    home_top_admob_format: str | None = Field(None, max_length=32)
    global_bottom_ad_provider: str | None = Field(None, max_length=32)
    global_bottom_admob_unit_id: str | None = Field(None, max_length=128)
    global_bottom_admob_format: str | None = Field(None, max_length=32)


@app.get("/api/app-feed")
async def get_public_app_feed(
    version_code: int = Query(0, ge=0),
) -> JSONResponse:
    repo = _ensure_app_feed_ready()
    feed = await asyncio.to_thread(repo.get_public_feed, version_code)
    return JSONResponse(feed, headers={"Cache-Control": "no-store"})


@app.post("/api/app-feed/ad-event")
async def post_ad_event(body: AdEventRequest) -> dict[str, Any]:
    repo = _ensure_app_feed_ready()
    updated = await asyncio.to_thread(repo.record_ad_event, body.ad_id, body.event_type)
    if not updated:
        raise HTTPException(status_code=404, detail="Ad not found")
    return {"ok": True}


@app.get("/api/ads/media/{filename}")
async def get_ad_media(filename: str) -> Response:
    repo = _ensure_app_feed_ready()
    media_path = await asyncio.to_thread(repo.resolve_media_path, filename)
    if media_path is None:
        raise HTTPException(status_code=404, detail="Media not found")
    media_type = "image/gif" if media_path.suffix.lower() == ".gif" else "image/webp"
    return FileResponse(
        path=str(media_path),
        media_type=media_type,
        headers={"Cache-Control": "public, max-age=86400"},
    )


@app.get("/admin/app-feed/overview")
async def admin_app_feed_overview(request: Request) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    cfg = await asyncio.to_thread(repo.get_config)
    announcements = await asyncio.to_thread(repo.list_announcements)
    ads = await asyncio.to_thread(repo.list_ads)
    return JSONResponse(
        {
            "config": cfg,
            "announcements": announcements,
            "ads": ads,
            "slot_dimensions": {
                k: {"width": v[0], "height": v[1]} for k, v in AD_SLOT_DIMENSIONS.items()
            },
            "allowed_routes": list(ALLOWED_INTERNAL_ROUTES),
        },
        headers=ADMIN_SECURITY_HEADERS,
    )


@app.post("/admin/app-config")
async def admin_update_app_config(request: Request, body: AppConfigUpdateRequest) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    try:
        cfg = await asyncio.to_thread(
            repo.update_config,
            advertise_text=body.advertise_text,
            min_supported_version_code=body.min_supported_version_code,
            server_url=body.server_url,
            home_top_ad_provider=body.home_top_ad_provider,
            home_top_admob_unit_id=body.home_top_admob_unit_id,
            home_top_admob_format=body.home_top_admob_format,
            global_bottom_ad_provider=body.global_bottom_ad_provider,
            global_bottom_admob_unit_id=body.global_bottom_admob_unit_id,
            global_bottom_admob_format=body.global_bottom_admob_format,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return JSONResponse({"ok": True, "config": cfg}, headers=ADMIN_SECURITY_HEADERS)


@app.post("/admin/announcements")
async def admin_create_announcement(request: Request, body: AnnouncementCreateRequest) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    try:
        item = await asyncio.to_thread(
            repo.create_announcement,
            AnnouncementCreateIn(
                title=body.title,
                message=body.message,
                severity=body.severity,
                action_label=body.action_label,
                action_route=body.action_route,
                starts_at_ms=body.starts_at_ms,
                ends_at_ms=body.ends_at_ms,
                min_version_code=body.min_version_code,
                max_version_code=body.max_version_code,
                is_active=body.is_active,
            ),
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return JSONResponse({"ok": True, "announcement": item}, headers=ADMIN_SECURITY_HEADERS)


@app.post("/admin/announcements/{ann_id}/toggle")
async def admin_toggle_announcement(
    request: Request,
    ann_id: str,
    body: ToggleActiveRequest,
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    ok = await asyncio.to_thread(repo.toggle_announcement, ann_id, body.is_active)
    if not ok:
        raise HTTPException(status_code=404, detail="Announcement not found")
    return JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)


@app.post("/admin/announcements/{ann_id}/delete")
async def admin_delete_announcement(request: Request, ann_id: str) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    ok = await asyncio.to_thread(repo.delete_announcement, ann_id)
    if not ok:
        raise HTTPException(status_code=404, detail="Announcement not found")
    return JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)


@app.post("/admin/ads")
async def admin_create_ad(
    request: Request,
    slot: str = Form(...),
    title: str = Form(""),
    target_url: str = Form(""),
    starts_at_ms: int = Form(0),
    ends_at_ms: int = Form(0),
    is_active: bool = Form(True),
    media: UploadFile = File(...),
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    chunks: list[bytes] = []
    total_read = 0
    while True:
        chunk = await media.read(65_536)
        if not chunk:
            break
        total_read += len(chunk)
        if total_read > MAX_UPLOAD_BYTES:
            raise HTTPException(status_code=413, detail="Uploaded image exceeds 6 MB limit")
        chunks.append(chunk)
    raw_bytes = b"".join(chunks)
    try:
        ad, aspect_adjusted = await asyncio.to_thread(
            repo.create_ad_banner,
            slot=slot.strip(),
            title=title,
            target_url=target_url,
            raw_media_bytes=raw_bytes,
            starts_at_ms=starts_at_ms,
            ends_at_ms=ends_at_ms,
            is_active=is_active,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return JSONResponse(
        {"ok": True, "ad": ad, "aspect_adjusted": aspect_adjusted},
        headers=ADMIN_SECURITY_HEADERS,
    )


@app.post("/admin/ads/{ad_id}/toggle")
async def admin_toggle_ad(
    request: Request,
    ad_id: str,
    body: ToggleActiveRequest,
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    ok = await asyncio.to_thread(repo.toggle_ad_banner, ad_id, body.is_active)
    if not ok:
        raise HTTPException(status_code=404, detail="Ad not found")
    return JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)


class PushTokenRegisterRequest(BaseModel):
    user_id: str = Field(..., min_length=8, max_length=64)
    fcm_token: str = Field(..., min_length=16, max_length=512)


class BusAlertCreateRequest(BaseModel):
    user_id: str = Field(..., min_length=8, max_length=64)
    route_id: str = Field(..., min_length=1, max_length=64)
    stop_id: str = Field(..., min_length=1, max_length=64)
    schedule_mode: str = Field(..., pattern="^(TOMORROW|WEEKDAYS|ALL_WEEK)$")
    window_start_min: int = Field(..., ge=0, le=1438)
    window_end_min: int = Field(..., ge=1, le=1439)
    stops_before: int = Field(2, ge=1, le=5)
    stop_after_first: bool = False


class BusAlertToggleRequest(BaseModel):
    user_id: str = Field(..., min_length=8, max_length=64)
    is_active: bool


class BusAlertDismissRequest(BaseModel):
    user_id: str = Field(default="", max_length=64)


@app.post("/api/push-token")
async def register_push_token(body: PushTokenRegisterRequest) -> dict[str, Any]:
    repo = _ensure_bus_alert_repo_ready()
    try:
        await asyncio.to_thread(repo.upsert_push_token, body.user_id, body.fcm_token)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {"ok": True}


@app.get("/api/bus-alerts")
async def list_bus_alerts(user_id: str = Query(..., min_length=8, max_length=64)) -> dict[str, Any]:
    repo = _ensure_bus_alert_repo_ready()
    alerts = await asyncio.to_thread(repo.list_user_alerts, user_id)
    tracker = state.tracker
    for al in alerts:
        al["live_bus_count"] = len(tracker.vehicles_by_route.get(al["route_id"], [])) if tracker else 0
    return {
        "alerts": alerts,
        "max_active": MAX_ACTIVE_ALERTS_PER_USER,
    }


@app.post("/api/bus-alerts")
async def create_bus_alert(body: BusAlertCreateRequest) -> dict[str, Any]:
    index, _ = await _require_ready()
    repo = _ensure_bus_alert_repo_ready()
    try:
        alert = await asyncio.to_thread(
            repo.create_alert,
            ScheduledAlertCreateIn(
                user_id=body.user_id,
                route_id=body.route_id,
                stop_id=body.stop_id,
                schedule_mode=body.schedule_mode,
                window_start_min=body.window_start_min,
                window_end_min=body.window_end_min,
                stops_before=body.stops_before,
                stop_after_first=body.stop_after_first,
            ),
            index,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {"ok": True, "alert": alert}


@app.patch("/api/bus-alerts/{alert_id}")
async def toggle_bus_alert(alert_id: int, body: BusAlertToggleRequest) -> dict[str, Any]:
    repo = _ensure_bus_alert_repo_ready()
    try:
        ok = await asyncio.to_thread(repo.set_alert_active, alert_id, body.user_id, body.is_active)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    if not ok:
        raise HTTPException(status_code=404, detail="Scheduled alert not found")
    return {"ok": True}


@app.post("/api/bus-alerts/{alert_id}/dismiss-today")
async def dismiss_bus_alert_today(
    alert_id: int,
    body: BusAlertDismissRequest | None = None,
) -> dict[str, Any]:
    repo = _ensure_bus_alert_repo_ready()
    uid = body.user_id if body is not None else ""
    ok = await asyncio.to_thread(repo.dismiss_for_today, alert_id, uid)
    if not ok:
        raise HTTPException(status_code=404, detail="Scheduled alert not found")
    return {"ok": True}


@app.delete("/api/bus-alerts/{alert_id}")
async def delete_bus_alert(
    alert_id: int,
    user_id: str = Query(..., min_length=8, max_length=64),
) -> dict[str, Any]:
    repo = _ensure_bus_alert_repo_ready()
    ok = await asyncio.to_thread(repo.delete_alert, alert_id, user_id)
    if not ok:
        raise HTTPException(status_code=404, detail="Scheduled alert not found")
    return {"ok": True}


@app.post("/admin/ads/{ad_id}/delete")
async def admin_delete_ad(request: Request, ad_id: str) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feed_ready()
    ok = await asyncio.to_thread(repo.delete_ad_banner, ad_id)
    if not ok:
        raise HTTPException(status_code=404, detail="Ad not found")
    return JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)


class AppFeedbackSubmitRequest(BaseModel):
    user_id: str = Field(..., min_length=8, max_length=64)
    name: str = Field(..., min_length=1, max_length=80)
    email: str = Field(default="", max_length=160)
    phone: str = Field(default="", max_length=24)
    message: str = Field(..., min_length=1, max_length=2000)


class AdminFeedbackCreateRequest(BaseModel):
    name: str = Field(default="Admin Note", max_length=80)
    email: str = Field(default="", max_length=160)
    phone: str = Field(default="", max_length=24)
    message: str = Field(..., min_length=1, max_length=2000)
    status: str = Field(default="New", max_length=20)
    bookmarked: bool = False


class AdminFeedbackUpdateRequest(BaseModel):
    bookmarked: bool | None = None
    status: str | None = None


@app.get("/api/app-feedback/quota")
async def get_app_feedback_quota(
    user_id: str = Query(..., min_length=8, max_length=64),
) -> dict[str, Any]:
    repo = _ensure_app_feedback_repo_ready()
    quota = await asyncio.to_thread(repo.get_quota, user_id)
    return {"ok": True, "quota": quota}


@app.post("/api/app-feedback")
async def submit_app_feedback(body: AppFeedbackSubmitRequest) -> dict[str, Any]:
    repo = _ensure_app_feedback_repo_ready()
    try:
        item, quota = await asyncio.to_thread(
            repo.submit_feedback,
            user_id=body.user_id,
            name=body.name,
            email=body.email,
            phone=body.phone,
            message=body.message,
        )
    except FeedbackRateLimitError as exc:
        raise HTTPException(status_code=429, detail=str(exc)) from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    return {"ok": True, "item": item, "quota": quota}


@app.get("/admin/feedback")
async def admin_list_feedback(
    request: Request,
    filter_mode: str = Query(default="all", alias="filter"),
    q: str = Query(default=""),
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feedback_repo_ready()
    items = await asyncio.to_thread(repo.list_feedback, filter_mode, q)
    return JSONResponse({"items": items}, headers=ADMIN_SECURITY_HEADERS)


@app.post("/admin/feedback")
async def admin_create_feedback(
    request: Request,
    body: AdminFeedbackCreateRequest,
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feedback_repo_ready()
    item = await asyncio.to_thread(
        repo.add_admin_note,
        name=body.name,
        message=body.message,
        email=body.email,
        phone=body.phone,
        status=body.status,
        bookmarked=body.bookmarked,
    )
    return JSONResponse({"ok": True, "item": item}, headers=ADMIN_SECURITY_HEADERS)


@app.patch("/admin/feedback/{feedback_id}")
async def admin_update_feedback(
    request: Request,
    feedback_id: int,
    body: AdminFeedbackUpdateRequest,
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feedback_repo_ready()
    item = await asyncio.to_thread(
        repo.update_feedback,
        feedback_id,
        bookmarked=body.bookmarked,
        status=body.status,
    )
    if item is None:
        raise HTTPException(status_code=404, detail="Feedback item not found")
    return JSONResponse({"ok": True, "item": item}, headers=ADMIN_SECURITY_HEADERS)


@app.delete("/admin/feedback/{feedback_id}")
async def admin_delete_feedback(
    request: Request,
    feedback_id: int,
) -> JSONResponse:
    _, admin_key = _ensure_telemetry_ready()
    require_admin_access(request, admin_key)
    repo = _ensure_app_feedback_repo_ready()
    ok = await asyncio.to_thread(repo.delete_feedback, feedback_id)
    if not ok:
        raise HTTPException(status_code=404, detail="Feedback item not found")
    return JSONResponse({"ok": True}, headers=ADMIN_SECURITY_HEADERS)
