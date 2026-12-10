"""Tests for Tile 2 (nearby live buses) and Tile 3 (route search, schedule & details)."""

from __future__ import annotations

import asyncio

from fastapi.testclient import TestClient

from backend.config import load_settings
from backend.corridors import build_nearby_buses_response, build_route_search_response
from backend.gtfs_index import load_or_build_gtfs_index
from backend.main import app, state
from backend.realtime import LiveVehicle


def test_route_search_schedules_and_reverse_direction() -> None:
    s = load_settings()
    idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)

    resp = build_route_search_response(idx, {}, "741", limit=10)
    routes = resp["routes"]
    assert len(routes) >= 2
    first = routes[0]
    assert first["route_number"] == "741"
    assert first["first_stop_name"]
    assert first["last_stop_name"]
    assert first["reverse_route_id"] is not None
    assert first["schedule"] is not None
    assert first["schedule"]["first_bus_time"]
    assert first["schedule"]["last_bus_time"]


def test_nearby_buses_and_route_details_endpoints() -> None:
    s = load_settings()
    idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)

    sample_rid = next(iter(idx.patterns.keys()))
    pat = idx.patterns[sample_rid]
    sample_stop = idx.stops[pat.stop_ids[0]]

    fake_lv = LiveVehicle(
        vehicle_id="DL51EV9999",
        route_id=sample_rid,
        trip_id="T1",
        lat=sample_stop.lat,
        lon=sample_stop.lon,
        timestamp=1_796_867_200,
        age_sec=8,
        dist_along_m=150.0,
        perp_dist_m=10.0,
        speed_mps=6.5,
        is_electric=True,
        shape_id=pat.shape_id,
    )
    vehicles = {sample_rid: [fake_lv]}

    nearby = build_nearby_buses_response(
        idx, vehicles, sample_stop.lat, sample_stop.lon, radius_m=1000.0
    )
    assert nearby["total_nearby"] == 1
    assert nearby["buses"][0]["vehicle_id"] == "DL51EV9999"

    class _DummyTracker:
        vehicles_by_route = vehicles
        source_mode = "test"
        total_raw_entities = 1
        total_active_matched = 1
        unmatched_counts = {}
        unknown_route_ids_count = 0
        unknown_route_ids_sample = []
        feed_timestamp = 1_796_867_200
        last_error = None

    prev_idx, prev_tr, prev_ready = state.index, state.tracker, state.ready_event
    ready = asyncio.Event()
    ready.set()
    state.index = idx
    state.tracker = _DummyTracker()  # type: ignore[assignment]
    state.ready_event = ready

    try:
        client = TestClient(app)
        r_near = client.get(f"/api/buses/nearby?lat={sample_stop.lat}&lon={sample_stop.lon}&radius_m=1000")
        assert r_near.status_code == 200
        assert len(r_near.json()["buses"]) == 1

        r_srch = client.get("/api/routes/search?q=741")
        assert r_srch.status_code == 200
        assert len(r_srch.json()["routes"]) >= 2

        r_det = client.get(f"/api/bus-details?route_id={sample_rid}")
        assert r_det.status_code == 200
        det = r_det.json()
        assert len(det["polyline"]) >= 2
        assert len(det["active_vehicles"]) == 1
    finally:
        state.index = prev_idx
        state.tracker = prev_tr
        state.ready_event = prev_ready
