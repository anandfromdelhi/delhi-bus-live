"""FastAPI server exposing Delhi stop search and swipeable vertical bus corridors."""

import asyncio
from contextlib import asynccontextmanager
from dataclasses import asdict
import logging

from fastapi import FastAPI, HTTPException, Query, Response
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

from backend.cell_towers import CellTowerPayload, CellTowerRepository
from backend.config import load_settings
from backend.corridors import (
    build_bus_details_response,
    build_corridors_response,
    build_journey_route_response,
)
from backend.gtfs_index import GtfsIndex, load_or_build_gtfs_index
from backend.realtime import RealtimeTracker

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
# Prevent httpx from logging the OTD_API_KEY query parameter on every poll
logging.getLogger("httpx").setLevel(logging.WARNING)
logging.getLogger("httpcore").setLevel(logging.WARNING)
logger = logging.getLogger(__name__)


class AppState:
    index: GtfsIndex | None = None
    tracker: RealtimeTracker | None = None
    cell_repo: CellTowerRepository | None = None
    ready_event: asyncio.Event | None = None
    init_error: str | None = None
    init_task: asyncio.Task[None] | None = None


state = AppState()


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
        tracker = RealtimeTracker(index, settings)
        await tracker.start()
        cell_repo = await asyncio.to_thread(
            CellTowerRepository, settings.database_url, settings.cell_db_path
        )
        state.index = index
        state.tracker = tracker
        state.cell_repo = cell_repo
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
    state.index = None
    state.tracker = None
    state.cell_repo = None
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
        if state.cell_repo is not None:
            state.cell_repo.close()


app = FastAPI(
    title="Delhi Live Bus Corridor API",
    version="0.1.0",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["GET", "POST", "HEAD"],
    allow_headers=["*"],
)


@app.get("/")
def root() -> dict:
    return {
        "service": "Delhi Live Bus Corridor API",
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
        "realtime": {
            "source_mode": state.tracker.source_mode,
            "raw_entities": state.tracker.total_raw_entities,
            "active_matched_buses": state.tracker.total_active_matched,
            "unmatched": state.tracker.unmatched_counts,
            "unknown_route_ids_count": state.tracker.unknown_route_ids_count,
            "unknown_route_ids_sample": state.tracker.unknown_route_ids_sample,
            "feed_timestamp": state.tracker.feed_timestamp,
            "last_error": state.tracker.last_error,
        },
    }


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


@app.get("/api/corridors")
async def get_corridors(
    dest_q: str = Query(..., min_length=1, description="Destination stop name or query"),
    origin_stop_id: str | None = Query(None, description="Explicit starting stop_id"),
    lat: float | None = Query(None, ge=-90.0, le=90.0),
    lon: float | None = Query(None, ge=-180.0, le=180.0),
    max_km: float = Query(5.0, ge=0.5, le=20.0),
) -> dict:
    if origin_stop_id is None and (lat is None or lon is None):
        raise HTTPException(
            status_code=400,
            detail="Provide either origin_stop_id or both lat and lon.",
        )
    index, tracker = await _require_ready()
    return await asyncio.to_thread(
        build_corridors_response,
        index=index,
        vehicles_by_route=tracker.vehicles_by_route,
        dest_query=dest_q,
        origin_stop_id=origin_stop_id,
        user_lat=lat,
        user_lon=lon,
        max_km=max_km,
    )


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


class CellTowerRecordIn(BaseModel):
    key: str
    mean_lat: float
    mean_lon: float
    spread_radius_m: float = 250.0
    sample_count: int = 1
    last_seen_ms: int = 0
    stop_ids: list[str] = Field(default_factory=list)


class CellTowerUploadRequest(BaseModel):
    records: list[CellTowerRecordIn] = Field(default_factory=list, max_length=250)


@app.post("/api/cell-towers/upload")
async def upload_cell_towers(body: CellTowerUploadRequest) -> dict:
    index, _ = await _require_ready()
    if state.cell_repo is None:
        raise HTTPException(status_code=503, detail="Cell tower store unavailable.")
    payloads = [
        CellTowerPayload(
            key=r.key,
            mean_lat=r.mean_lat,
            mean_lon=r.mean_lon,
            spread_radius_m=r.spread_radius_m,
            sample_count=r.sample_count,
            last_seen_ms=r.last_seen_ms,
            stop_ids=r.stop_ids,
        )
        for r in body.records
    ]
    accepted, rejected = await asyncio.to_thread(
        state.cell_repo.merge_observations,
        payloads,
        set(index.stops.keys()),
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


@app.get("/api/journey-route")
async def get_journey_route(
    origin_stop_id: str = Query(..., min_length=1),
    dest_q: str = Query("", description="Destination stop name or query"),
    dest_stop_id: str | None = Query(None, description="Optional exact destination stop_id"),
    route_ids: str | None = Query(None, description="Optional comma-separated route_ids from selected road card"),
) -> dict:
    if not dest_q.strip() and not dest_stop_id:
        raise HTTPException(status_code=400, detail="Provide dest_q or dest_stop_id.")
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


class CellTowerUploadRequest(BaseModel):
    records: list[CellTowerRecordIn] = Field(default_factory=list, max_length=250)


@app.post("/api/cell-towers/upload")
async def upload_cell_towers(body: CellTowerUploadRequest) -> dict:
    index, _ = await _require_ready()
    if state.cell_repo is None:
        raise HTTPException(status_code=503, detail="Cell tower store unavailable.")
    payloads = [
        CellTowerPayload(
            key=r.key,
            mean_lat=r.mean_lat,
            mean_lon=r.mean_lon,
            spread_radius_m=r.spread_radius_m,
            sample_count=r.sample_count,
            last_seen_ms=r.last_seen_ms,
            stop_ids=r.stop_ids,
        )
        for r in body.records
    ]
    accepted, rejected = await asyncio.to_thread(
        state.cell_repo.merge_observations,
        payloads,
        set(index.stops.keys()),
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
