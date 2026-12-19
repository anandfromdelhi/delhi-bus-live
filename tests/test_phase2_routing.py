"""Tests for Phase 2 direction-aware corridors, auto-switch, multimodal routing, and coord Metro journeys."""

from __future__ import annotations

import asyncio

from fastapi.testclient import TestClient

from backend.config import load_settings
from backend.corridors import build_corridors_response
from backend.gtfs_index import are_similar_stop_names, load_or_build_gtfs_index
from backend.main import app, state
from backend.metro_index import load_or_build_metro_index
from backend.places_index import PlacesIndex
from backend.shared_mobility import load_or_build_shared_mobility_index


def _load_indexes():
    s = load_settings()
    bus_idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)
    metro_idx = load_or_build_metro_index(
        s.metro_gtfs_dir,
        s.metro_gates_xlsx_path,
        s.metro_cache_path,
        pathways_dir=s.metro_pathways_dir,
    )
    sm_idx = load_or_build_shared_mobility_index(
        s.shared_mobility_gtfs_dir, s.shared_mobility_cache_path
    )
    return s, bus_idx, metro_idx, sm_idx


def test_places_dedupes_select_citywalk_alias_and_osm() -> None:
    s, bus_idx, metro_idx, sm_idx = _load_indexes()
    places = PlacesIndex(places_db_path=s.places_db_path, aliases_path=s.aliases_path)
    resp = places.search(
        "Select Citywalk",
        bus_index=bus_idx,
        metro_index=metro_idx,
        shared_mobility_index=sm_idx,
        enable_photon=False,
    )
    citywalk_places = [
        r for r in resp["results"] if r["kind"] == "place" and "select citywalk" in r["name"].lower()
    ]
    assert len(citywalk_places) == 1


def test_wrong_side_explicit_stop_autoswitches_to_opposite_side() -> None:
    _, bus_idx, metro_idx, sm_idx = _load_indexes()

    # Discover a real opposite-side stop pair where stop_a has 0 direct routes to dest_name
    # but same-name sibling stop_b within 350m HAS direct routes.
    found = None
    for pat in list(bus_idx.patterns.values())[:250]:
        if len(pat.stop_ids) < 12:
            continue
        o_sid = pat.stop_ids[2]
        d_sid = pat.stop_ids[min(10, len(pat.stop_ids) - 1)]
        o_stop = bus_idx.stops[o_sid]
        d_stop = bus_idx.stops[d_sid]
        dest_ids = bus_idx.resolve_destination_stop_ids(d_stop.name)
        if not dest_ids:
            continue
        for cand, d_m in bus_idx.nearby_stops(o_stop.lat, o_stop.lon, radius_m=320.0, limit=8):
            if cand.stop_id == o_sid or d_m < 10.0:
                continue
            if not are_similar_stop_names(o_stop.name, cand.name):
                continue
            if not bus_idx.find_matching_routes(cand.stop_id, dest_ids):
                found = (cand, o_stop, d_stop.name)
                break
        if found is not None:
            break

    assert found is not None, "Expected to find a real opposite-side stop pair in Delhi GTFS"
    wrong_stop, right_stop, dest_name = found

    resp = build_corridors_response(
        index=bus_idx,
        vehicles_by_route={},
        dest_query=dest_name,
        origin_stop_id=wrong_stop.stop_id,
        metro_index=metro_idx,
        shared_mobility_index=sm_idx,
    )
    assert resp["error"] is None
    assert resp["auto_direction_switch"] is not None
    assert resp["auto_direction_switch"]["original_stop_id"] == wrong_stop.stop_id
    assert resp["auto_direction_switch"]["selected_stop_id"] != wrong_stop.stop_id
    assert resp["no_direct_bus"] is False
    assert len(resp["corridors"]) >= 1


def test_corridors_supports_dest_lat_lon_direction_aware() -> None:
    _, bus_idx, metro_idx, sm_idx = _load_indexes()
    # Connaught Place -> AIIMS using pure coordinates (no explicit stop IDs!)
    resp = build_corridors_response(
        index=bus_idx,
        vehicles_by_route={},
        dest_query="AIIMS Delhi",
        user_lat=28.6315,
        user_lon=77.2167,
        dest_lat=28.5672,
        dest_lon=77.2100,
        metro_index=metro_idx,
        shared_mobility_index=sm_idx,
    )
    assert resp["error"] is None
    assert resp["origin"] is not None
    assert resp["dest_metro"] is not None
    assert "no_direct_bus" in resp
    assert "fallback_notice" in resp


def test_multimodal_metro_suggestions_include_fare_and_new_kinds() -> None:
    _, bus_idx, metro_idx, sm_idx = _load_indexes()
    assert metro_idx is not None

    # Use two real locations with bus+metro options
    suggs = metro_idx.find_bus_to_metro_suggestions(
        bus_index=bus_idx,
        vehicles_by_route={},
        origin_lat=28.7495,  # DTU area (far from Metro walk)
        origin_lon=77.1183,
        dest_lat=28.5285,  # Select Citywalk Saket (>1km from Saket Metro)
        dest_lon=77.2191,
        shared_mobility_index=sm_idx,
        limit=4,
    )
    assert len(suggs) >= 1
    assert any(s["kind"] in {"bus_metro", "metro_bus", "bus_metro_bus", "walk_metro"} for s in suggs)
    first = suggs[0]
    assert first.get("metro_fare_estimate") is not None
    assert first["metro_fare_estimate"]["standard_token_inr"] >= 10
    assert first["entry_station"]["best_gate"] is not None
    assert first["exit_station"]["best_gate"] is not None


def test_metro_journey_endpoint_with_coordinates_and_connectors() -> None:
    _, bus_idx, metro_idx, sm_idx = _load_indexes()
    assert metro_idx is not None

    class _DummyTracker:
        vehicles_by_route: dict = {}

    prev = (
        state.index,
        state.metro_index,
        state.shared_mobility_index,
        state.tracker,
        state.ready_event,
        state.init_error,
    )
    ready = asyncio.Event()
    ready.set()
    state.index = bus_idx
    state.metro_index = metro_idx
    state.shared_mobility_index = sm_idx
    state.tracker = _DummyTracker()  # type: ignore[assignment]
    state.ready_event = ready
    state.init_error = None
    try:
        client = TestClient(app)
        # 1. Close landmark pair (CP -> Hauz Khas) — both stations have gate coordinates
        r_close = client.get(
            "/api/metro/journey",
            params={
                "from_lat": 28.6315,
                "from_lon": 77.2167,
                "from_label": "Connaught Place",
                "to_lat": 28.5433,
                "to_lon": 77.2066,
                "to_label": "Hauz Khas",
            },
        )
        assert r_close.status_code == 200
        dc = r_close.json()
        assert dc["origin_label"] == "Connaught Place"
        assert dc["dest_label"] == "Hauz Khas"
        assert dc["origin_entry_gate"] is not None
        assert dc["dest_exit_gate"] is not None
        assert len(dc["routes"]) >= 1

        # 2. Far landmark (> 1 km from Metro -> triggers fallback_notice + connector_suggestions)
        r_far = client.get(
            "/api/metro/journey",
            params={
                "from_lat": 28.7501,
                "from_lon": 77.1177,
                "from_label": "DTU",
                "to_lat": 28.5450,
                "to_lon": 77.1926,
                "to_label": "IIT Delhi",
            },
        )
        assert r_far.status_code == 200
        df = r_far.json()
        assert df["fallback_notice"] is not None
        assert "No Metro station within walking distance" in df["fallback_notice"]
        assert len(df["connector_suggestions"]) >= 1

        # 3. /api/corridors with dest_lat & dest_lon
        r_corr = client.get(
            "/api/corridors",
            params={
                "dest_q": "AIIMS Delhi",
                "lat": 28.6315,
                "lon": 77.2167,
                "dest_lat": 28.5672,
                "dest_lon": 77.2100,
            },
        )
        assert r_corr.status_code == 200
        dcorr = r_corr.json()
        assert dcorr["error"] is None
        assert "no_direct_bus" in dcorr
    finally:
        (
            state.index,
            state.metro_index,
            state.shared_mobility_index,
            state.tracker,
            state.ready_event,
            state.init_error,
        ) = prev
