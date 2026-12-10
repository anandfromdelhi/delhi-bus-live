"""Tests for DMRC Metro index, gate matching, Bus+Metro routing, and Metro API endpoints."""

from __future__ import annotations

from pathlib import Path

from fastapi.testclient import TestClient

from backend.config import load_settings
from backend.corridors import build_corridors_response
from backend.gtfs_index import load_or_build_gtfs_index
from backend.main import app, state
from backend.metro_index import load_or_build_metro_index
from backend.shared_mobility import load_or_build_shared_mobility_index

BASE_DIR = Path(__file__).resolve().parent.parent


def test_metro_index_loads_stations_gates_and_routes() -> None:
    s = load_settings()
    metro = load_or_build_metro_index(
        s.metro_gtfs_dir,
        s.metro_gates_xlsx_path,
        s.metro_cache_path,
        pathways_dir=s.metro_pathways_dir,
    )
    assert metro is not None
    assert len(metro.stations) == 262
    assert len(metro.line_shapes) >= 10

    # Rajiv Chowk is an interchange with exit gates matched
    rc = metro.stations["50"]
    assert rc.name == "Rajiv Chowk"
    assert rc.is_interchange is True
    assert len(rc.gates) >= 4

    # Central Secretariat / Hauz Khas have pathways accessibility & lifts
    hk = metro.stations["59"]
    assert hk.wheelchair_accessible is True
    assert hk.lift_count >= 1

    # Shortest path Kashmere Gate (8) -> Hauz Khas (59) on Yellow Line
    path = metro.shortest_metro_path("8", "59")
    assert path is not None
    assert path["stops_count"] == 13
    assert path["legs"][0]["line_key"] == "YELLOW"
    assert path["total_minutes"] >= 15


def test_corridors_includes_metro_context_and_bus_metro_suggestions() -> None:
    s = load_settings()
    bus_idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)
    metro_idx = load_or_build_metro_index(s.metro_gtfs_dir, s.metro_gates_xlsx_path, s.metro_cache_path)
    assert metro_idx is not None

    origin = bus_idx.search_stops("Sukhbeer Nagar")[0]
    resp = build_corridors_response(
        index=bus_idx,
        vehicles_by_route={},
        dest_query="Rajiv Chowk",
        origin_stop_id=origin.stop_id,
        metro_index=metro_idx,
    )
    assert resp["error"] is None
    assert resp["dest_metro"] is not None
    assert resp["dest_metro"]["name"] == "Rajiv Chowk"
    assert resp["dest_metro"]["best_gate"] is not None
    assert len(resp["metro_suggestions"]) >= 1
    first = resp["metro_suggestions"][0]
    assert first["entry_station"]["name"]
    assert first["exit_station"]["name"] == "Rajiv Chowk"
    assert len(first["metro_legs"]) >= 1


def test_shared_mobility_feeders_and_endpoint() -> None:
    import asyncio

    s = load_settings()
    sm = load_or_build_shared_mobility_index(
        s.shared_mobility_gtfs_dir, s.shared_mobility_cache_path
    )
    assert sm is not None
    assert len(sm.routes) == 316

    # Near Govind Puri (28.5444, 77.2643) should return e-Rickshaw / Cycle Rickshaw feeders
    feeders = sm.nearby_feeders(28.5444, 77.2643, radius_m=500.0, limit=5)
    assert len(feeders) >= 1
    assert feeders[0]["headway_minutes"] >= 1
    assert feeders[0]["service_hours"]

    bus_idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)
    metro_idx = load_or_build_metro_index(
        s.metro_gtfs_dir,
        s.metro_gates_xlsx_path,
        s.metro_cache_path,
        pathways_dir=s.metro_pathways_dir,
    )
    origin = bus_idx.search_stops("Kashmere Gate")[0]
    corr = build_corridors_response(
        index=bus_idx,
        vehicles_by_route={},
        dest_query="Govind Puri",
        origin_stop_id=origin.stop_id,
        metro_index=metro_idx,
        shared_mobility_index=sm,
    )
    assert len(corr["dest_feeders"]) >= 1

    prev_sm, prev_ready = state.shared_mobility_index, state.ready_event
    ready = asyncio.Event()
    ready.set()
    state.shared_mobility_index = sm
    state.ready_event = ready
    try:
        client = TestClient(app)
        resp = client.get("/api/feeders/nearby?lat=28.5444&lon=77.2643&radius_m=500")
        assert resp.status_code == 200
        assert len(resp.json()["feeders"]) >= 1
    finally:
        state.shared_mobility_index = prev_sm
        state.ready_event = prev_ready


def test_metro_endpoints_return_network_nearby_and_search() -> None:
    import asyncio

    s = load_settings()
    metro_idx = load_or_build_metro_index(s.metro_gtfs_dir, s.metro_gates_xlsx_path, s.metro_cache_path)
    bus_idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)

    class _DummyTracker:
        vehicles_by_route = {}
        source_mode = "test"
        total_raw_entities = 0
        total_active_matched = 0
        unmatched_counts = {}
        unknown_route_ids_count = 0
        unknown_route_ids_sample = []
        feed_timestamp = None
        last_error = None

    prev_index, prev_metro, prev_tracker, prev_ready = (
        state.index,
        state.metro_index,
        state.tracker,
        state.ready_event,
    )
    ready = asyncio.Event()
    ready.set()
    state.index = bus_idx
    state.metro_index = metro_idx
    state.tracker = _DummyTracker()  # type: ignore[assignment]
    state.ready_event = ready

    try:
        client = TestClient(app)
        net = client.get("/api/metro/network")
        assert net.status_code == 200
        body = net.json()
        assert len(body["lines"]) >= 10
        assert len(body["stations"]) == 262

        near = client.get("/api/metro/stations/nearby?lat=28.6329&lon=77.2196&radius_m=600")
        assert near.status_code == 200
        stations = near.json()["stations"]
        assert len(stations) >= 1
        assert stations[0]["name"] == "Rajiv Chowk"
        assert stations[0]["best_gate"] is not None

        srch = client.get("/api/metro/stations/search?q=Hauz")
        assert srch.status_code == 200
        assert any(st["name"] == "Hauz Khas" for st in srch.json()["stations"])
    finally:
        state.index = prev_index
        state.metro_index = prev_metro
        state.tracker = prev_tracker
        state.ready_event = prev_ready
