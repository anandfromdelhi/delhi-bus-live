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
    assert len(metro.stations) == 274
    assert len(metro.line_shapes) >= 10
    assert "527" in metro.stations and metro.stations["527"].name == "Yamuna Vihar"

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
        assert len(body["stations"]) == 274

        near = client.get("/api/metro/stations/nearby?lat=28.6329&lon=77.2196&radius_m=600")
        assert near.status_code == 200
        stations = near.json()["stations"]
        assert len(stations) >= 1
        assert stations[0]["name"] == "Rajiv Chowk"
        assert stations[0]["best_gate"] is not None

        srch = client.get("/api/metro/stations/search?q=Hauz")
        assert srch.status_code == 200
        assert any(st["name"] == "Hauz Khas" for st in srch.json()["stations"])

        schem = client.get("/api/metro/schematic")
        assert schem.status_code == 200
        s_body = schem.json()
        assert len(s_body["stations"]) == 274
        assert len(s_body["lines"]) >= 14
        assert any(st["name"] == "Yamuna Vihar" for st in s_body["stations"])
        assert any(st["name"] == "Krishna Park Extension" for st in s_body["stations"])
        assert any(st["name"] == "Deepali Chowk" for st in s_body["stations"])
        assert all(0.0 <= st["x"] <= 1000.0 and 0.0 <= st["y"] <= 1000.0 for st in s_body["stations"])

        # Every station must lie directly on every line polyline containing it (no floating stops)
        import math

        def _dist_pt_seg(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
            vx, vy = bx - ax, by - ay
            l2 = vx * vx + vy * vy
            if l2 < 1e-9:
                return math.hypot(px - ax, py - ay)
            t = max(0.0, min(1.0, ((px - ax) * vx + (py - ay) * vy) / l2))
            return math.hypot(px - (ax + t * vx), py - (ay + t * vy))

        st_by_id = {st["stop_id"]: st for st in s_body["stations"]}
        for ln in s_body["lines"]:
            pts = ln["points"]
            for sid in ln["station_ids"]:
                st = st_by_id[sid]
                min_d = min(
                    _dist_pt_seg(st["x"], st["y"], pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1])
                    for i in range(len(pts) - 1)
                )
                assert min_d < 0.5, f"{st['name']} is {min_d:.2f}px off {ln['chain_id']}"

        # Minimum pairwise separation so no station dots collide
        all_st = s_body["stations"]
        min_pair = min(
            math.hypot(all_st[i]["x"] - all_st[j]["x"], all_st[i]["y"] - all_st[j]["y"])
            for i in range(len(all_st))
            for j in range(i + 1, len(all_st))
        )
        assert min_pair >= 12.0, f"Stations too close: {min_pair:.2f}"

        # Straight Green main tail (Ashok Park Main -> Brigadier Hoshiyar Singh) must have no zig-zags
        green_main = next(ln for ln in s_body["lines"] if ln["chain_id"] == "G_IB")
        tail_ys = [st_by_id[sid]["y"] for sid in green_main["station_ids"][1:]]
        assert max(tail_ys) - min(tail_ys) < 0.1

        kg_details = client.get("/api/metro/stations/8")
        assert kg_details.status_code == 200
        kg_body = kg_details.json()
        assert kg_body["name"] == "Kashmere Gate"
        assert len(kg_body["timings"]) >= 3
        assert len(kg_body["gates"]) >= 5
        assert any(g["landmark"] for g in kg_body["gates"])
        assert len(kg_body["nearby_areas"]) >= 1

        journey = client.get("/api/metro/journey?from_station_id=8&to_station_id=508")
        assert journey.status_code == 200
        j_body = journey.json()
        assert len(j_body["routes"]) >= 2
        first_route = j_body["routes"][0]
        assert first_route["fare"]["standard_token_inr"] > 0
        assert first_route["fare"]["smart_card_inr"] < first_route["fare"]["standard_token_inr"]
        assert any(lg["kind"] == "WALK" and lg["is_out_of_system"] for lg in first_route["legs"])
        assert len(j_body["to_station"]["gates"]) >= 0
    finally:
        state.index = prev_index
        state.metro_index = prev_metro
        state.tracker = prev_tracker
        state.ready_event = prev_ready


def test_metro_fare_calculations() -> None:
    from backend.metro_fares import calculate_metro_journey_fare

    # Short DMRC ride <= 2km -> ₹11 token, ₹9.9 smart card, ₹11 Sunday
    f_short = calculate_metro_journey_fare(
        [{"kind": "METRO", "line_key": "YELLOW", "distance_km": 1.6, "stops_count": 1}]
    )
    assert f_short["standard_token_inr"] == 11
    assert f_short["smart_card_inr"] == 9.9
    assert f_short["sunday_holiday_inr"] == 11

    # Long DMRC ride > 32km -> ₹64 token, ₹57.6 smart card, ₹54 Sunday
    f_long = calculate_metro_journey_fare(
        [{"kind": "METRO", "line_key": "BLUE", "distance_km": 36.0, "stops_count": 28}]
    )
    assert f_long["standard_token_inr"] == 64
    assert f_long["smart_card_inr"] == 57.6
    assert f_long["sunday_holiday_inr"] == 54

    # Aqua Line standalone 8 stops -> ₹30 token, ₹20 Sunday
    f_aqua = calculate_metro_journey_fare(
        [{"kind": "METRO", "line_key": "AQUA", "distance_km": 10.0, "stops_count": 8}]
    )
    assert f_aqua["standard_token_inr"] == 30
    assert f_aqua["sunday_holiday_inr"] == 20


def test_phase1_metro_cell_towers_observations_and_bus_end_context(tmp_path: Path) -> None:
    import asyncio
    from backend.cell_towers import CellTowerPayload, CellTowerRepository
    from backend.metro_observations import MetroObservationRepository

    s = load_settings()
    bus_idx = load_or_build_gtfs_index(s.gtfs_zip_path, s.gtfs_cache_path)
    metro_idx = load_or_build_metro_index(
        s.metro_gtfs_dir,
        s.metro_gates_xlsx_path,
        s.metro_cache_path,
        pathways_dir=s.metro_pathways_dir,
    )
    sm = load_or_build_shared_mobility_index(
        s.shared_mobility_gtfs_dir, s.shared_mobility_cache_path
    )
    assert metro_idx is not None

    cell_repo = CellTowerRepository(database_url="", sqlite_path=tmp_path / "cells.db")
    obs_repo = MetroObservationRepository(database_url="", sqlite_path=tmp_path / "obs.db")

    # 1. Surface GPS centroid isolation: establish GPS tower, then add audio-tagged metro link
    rc = metro_idx.stations["50"]  # Rajiv Chowk
    accepted, rejected = cell_repo.merge_observations(
        [
            CellTowerPayload(
                key="LTE:404-10-1234-99901",
                mean_lat=28.6330,
                mean_lon=77.2190,
                spread_radius_m=220.0,
                sample_count=5,
                last_seen_ms=1_750_000_000_000,
                stop_ids=[],
                source="gps",
            )
        ],
        valid_stop_ids=set(bus_idx.stops.keys()) | {f"metro:{sid}" for sid in metro_idx.stations},
    )
    assert (accepted, rejected) == (1, 0)

    # Audio announcement anchors metro:50 without shifting established GPS coordinates
    cell_repo.merge_observations(
        [
            CellTowerPayload(
                key="LTE:404-10-1234-99901",
                mean_lat=rc.lat + 0.004,
                mean_lon=rc.lon + 0.004,
                spread_radius_m=800.0,
                sample_count=2,
                last_seen_ms=1_750_000_060_000,
                stop_ids=["metro:50"],
                source="audio_announcement",
            )
        ],
        valid_stop_ids=set(bus_idx.stops.keys()) | {f"metro:{sid}" for sid in metro_idx.stations},
    )
    linked = cell_repo.get_towers_for_stops(["metro:50"])
    assert len(linked) == 1
    assert linked[0]["mean_lat"] == 28.633
    assert linked[0]["mean_lon"] == 77.219
    assert "metro:50" in linked[0]["stop_ids"]

    class _DummyTracker:
        vehicles_by_route: dict = {}

    prev_index = state.index
    prev_metro = state.metro_index
    prev_sm = state.shared_mobility_index
    prev_tracker = state.tracker
    prev_cell = state.cell_repo
    prev_obs = state.metro_obs_repo
    prev_ready = state.ready_event

    ready = asyncio.Event()
    ready.set()
    state.index = bus_idx
    state.metro_index = metro_idx
    state.shared_mobility_index = sm
    state.tracker = _DummyTracker()
    state.cell_repo = cell_repo
    state.metro_obs_repo = obs_repo
    state.ready_event = ready

    try:
        client = TestClient(app)

        # 2. Upload underground Metro cell observation via HTTP
        up_resp = client.post(
            "/api/cell-towers/upload",
            json={
                "records": [
                    {
                        "key": "NR:405-872-10-55511",
                        "mean_lat": rc.lat,
                        "mean_lon": rc.lon,
                        "spread_radius_m": 900.0,
                        "sample_count": 1,
                        "last_seen_ms": 1_750_000_100_000,
                        "stop_ids": ["metro:50", "invalid_stop_xyz"],
                        "source": "audio_announcement",
                    }
                ]
            },
        )
        assert up_resp.status_code == 200
        assert up_resp.json()["accepted"] == 1
        by_stop = client.get("/api/cell-towers/by-stops?stop_ids=metro:50").json()["records"]
        nr_rec = next(r for r in by_stop if r["key"] == "NR:405-872-10-55511")
        assert nr_rec["source"] == "audio_announcement"
        assert nr_rec["spread_radius_m"] <= 400.0
        assert nr_rec["stop_ids"] == ["metro:50"]

        # 3. Upload Metro door-side & delay observations and verify journey enrichment
        obs_resp = client.post(
            "/api/metro/observations/upload",
            json={
                "observations": [
                    {
                        "station_id": "50",
                        "line_key": "YELLOW",
                        "direction_headsign": "Towards Millennium City Centre Gurugram",
                        "door_side": "RIGHT",
                        "delay_note": "Train held briefly due to signalling",
                        "source": "audio_announcement",
                    }
                ]
            },
        )
        assert obs_resp.status_code == 200
        assert obs_resp.json()["accepted"] == 1

        delays_resp = client.get("/api/metro/delays")
        assert delays_resp.status_code == 200
        assert any(d["station_id"] == "50" and d["line_key"] == "YELLOW" for d in delays_resp.json()["delays"])

        j_resp = client.get("/api/metro/journey?from_station_id=8&to_station_id=59")
        assert j_resp.status_code == 200
        j_body = j_resp.json()
        assert len(j_body["to_station"]["nearby_areas"]) >= 1
        assert len(j_body["active_delays"]) >= 1
        rc_stop = next(
            st
            for lg in j_body["routes"][0]["legs"]
            for st in lg["stops"]
            if st["stop_id"] == "50"
        )
        assert rc_stop["door_side"] == "RIGHT"

        # 4. Bus stop end-context endpoint
        kg_bus = bus_idx.search_stops("Kashmere Gate")[0]
        end_resp = client.get(f"/api/stops/end-context?stop_id={kg_bus.stop_id}")
        assert end_resp.status_code == 200
        end_body = end_resp.json()
        assert end_body["stop_id"] == kg_bus.stop_id
        assert len(end_body["nearby_areas"]) >= 1
        assert len(end_body["nearby_metro"]) >= 1
    finally:
        cell_repo.close()
        obs_repo.close()
        state.index = prev_index
        state.metro_index = prev_metro
        state.shared_mobility_index = prev_sm
        state.tracker = prev_tracker
        state.cell_repo = prev_cell
        state.metro_obs_repo = prev_obs
        state.ready_event = prev_ready
