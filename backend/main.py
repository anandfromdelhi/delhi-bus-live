"""FastAPI server exposing Delhi stop search and swipeable vertical bus corridors."""

from contextlib import asynccontextmanager
from dataclasses import asdict
import logging

from fastapi import FastAPI, HTTPException, Query, Response
from fastapi.middleware.cors import CORSMiddleware

from backend.config import load_settings
from backend.corridors import build_bus_details_response, build_corridors_response
from backend.gtfs_index import GtfsIndex, load_or_build_gtfs_index
from backend.realtime import RealtimeTracker

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
# Prevent httpx from logging the OTD_API_KEY query parameter on every poll
logging.getLogger("httpx").setLevel(logging.WARNING)
logging.getLogger("httpcore").setLevel(logging.WARNING)
logger = logging.getLogger(__name__)


class AppState:
    index: GtfsIndex
    tracker: RealtimeTracker


state = AppState()


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = load_settings()
    logger.info("Loading GTFS static index from %s...", settings.gtfs_zip_path)
    state.index = load_or_build_gtfs_index(settings.gtfs_zip_path, settings.gtfs_cache_path)
    logger.info(
        "GTFS index ready: %d stops, %d routes, %d canonical patterns",
        len(state.index.stops),
        len(state.index.routes),
        len(state.index.patterns),
    )
    state.tracker = RealtimeTracker(state.index, settings)
    await state.tracker.start()
    try:
        yield
    finally:
        await state.tracker.stop()


app = FastAPI(
    title="Delhi Live Bus Corridor API",
    version="0.1.0",
    lifespan=lifespan,
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["GET", "HEAD"],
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
def search_stops(
    q: str = Query(..., min_length=1, description="Stop name search query"),
    limit: int = Query(20, ge=1, le=50),
    origin_stop_id: str | None = Query(
        None,
        description="Optional starting stop_id to restrict results to stops on the journey side of the road",
    ),
) -> dict:
    if origin_stop_id and origin_stop_id in state.index.stops:
        matches = state.index.get_reachable_stops(origin_stop_id, query=q, limit=limit)
        return {
            "query": q,
            "stops": [
                {**asdict(stop), "distance_m": round(dist_m, 1)}
                for stop, _, dist_m in matches
            ],
        }
    stops = state.index.search_stops(q, limit=limit)
    return {"query": q, "stops": [asdict(s) for s in stops]}


@app.get("/api/stops/reachable")
def reachable_stops(
    origin_stop_id: str = Query(..., min_length=1, description="Starting stop_id"),
    limit: int = Query(50, ge=1, le=100),
) -> dict:
    if origin_stop_id not in state.index.stops:
        return {"origin_stop_id": origin_stop_id, "stops": []}
    matches = state.index.get_reachable_stops(origin_stop_id, query="", limit=limit)
    return {
        "origin_stop_id": origin_stop_id,
        "stops": [
            {**asdict(stop), "distance_m": round(dist_m, 1)}
            for stop, _, dist_m in matches
        ],
    }


@app.get("/api/stops/nearby")
def nearby_stops(
    lat: float = Query(..., ge=-90.0, le=90.0),
    lon: float = Query(..., ge=-180.0, le=180.0),
    radius_m: float = Query(500.0, ge=50.0, le=10000.0),
    limit: int = Query(12, ge=1, le=60),
) -> dict:
    matches = state.index.nearby_stops(lat, lon, radius_m=radius_m, limit=limit)
    return {
        "lat": lat,
        "lon": lon,
        "stops": [
            {**asdict(stop), "distance_m": round(dist_m, 1)}
            for stop, dist_m in matches
        ],
    }


@app.get("/api/corridors")
def get_corridors(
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
    return build_corridors_response(
        index=state.index,
        vehicles_by_route=state.tracker.vehicles_by_route,
        dest_query=dest_q,
        origin_stop_id=origin_stop_id,
        user_lat=lat,
        user_lon=lon,
        max_km=max_km,
    )


@app.get("/api/bus-details")
def get_bus_details(
    route_id: str = Query(..., min_length=1),
    vehicle_id: str | None = Query(None),
    origin_stop_id: str | None = Query(None),
    dest_q: str | None = Query(None),
) -> dict:
    res = build_bus_details_response(
        index=state.index,
        vehicles_by_route=state.tracker.vehicles_by_route,
        route_id=route_id,
        vehicle_id=vehicle_id,
        origin_stop_id=origin_stop_id,
        dest_query=dest_q,
    )
    if res.get("error"):
        raise HTTPException(status_code=404, detail=res["error"])
    return res
