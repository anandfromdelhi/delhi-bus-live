"""End-to-end tests for GTFS indexing, road-grouped corridors, bus details, and API routes."""

from fastapi.testclient import TestClient
from google.transit import gtfs_realtime_pb2
import pytest

from backend.config import BASE_DIR, Settings
from backend.corridors import (
    _split_polyline_on_jumps,
    build_bus_details_response,
    build_corridors_response,
)
from backend.gtfs_index import GtfsIndex, load_or_build_gtfs_index
from backend.main import app
from backend.realtime import RealtimeTracker


@pytest.fixture(scope="module")
def gtfs_index() -> GtfsIndex:
    zip_path = BASE_DIR / "data" / "delhi_buses_gtfs.zip"
    cache_path = BASE_DIR / "data" / "gtfs_index.pkl"
    return load_or_build_gtfs_index(zip_path, cache_path)


def test_gtfs_index_loaded(gtfs_index: GtfsIndex) -> None:
    assert len(gtfs_index.stops) > 6000
    assert len(gtfs_index.routes) > 2500
    assert len(gtfs_index.patterns) > 2400

    aiims = gtfs_index.search_stops("AIIMS", limit=10)
    assert any("AIIMS" in s.name for s in aiims)
    assert any(s.towards_label.startswith("Towards ") for s in aiims)


def test_shared_road_merges_multiple_routes_and_clusters_buses(gtfs_index: GtfsIndex) -> None:
    # Hauz Khas (2994) -> Kashmere Gate has 502 and 605 sharing the exact same Aurobindo Marg road
    dest_ids = gtfs_index.resolve_destination_stop_ids("Kashmere Gate")
    matches = gtfs_index.find_matching_routes("2994", dest_ids)
    assert len(matches) >= 2

    now = 1_795_936_200
    feed = gtfs_realtime_pb2.FeedMessage()
    feed.header.gtfs_realtime_version = "2.0"
    feed.header.timestamp = now

    def point_at_dist(shape_id: str, target_m: float) -> tuple[float, float]:
        shape = gtfs_index.shapes[shape_id]
        for i in range(len(shape.cum_dist_m) - 1):
            d0, d1 = shape.cum_dist_m[i], shape.cum_dist_m[i + 1]
            if d0 <= target_m <= d1 and d1 > d0:
                t = (target_m - d0) / (d1 - d0)
                return (
                    shape.lats[i] + t * (shape.lats[i + 1] - shape.lats[i]),
                    shape.lons[i] + t * (shape.lons[i + 1] - shape.lons[i]),
                )
        return shape.lats[0], shape.lons[0]

    # Put 2 buses on route 0 (one at 2.8km, one at 1.3km), 1 bus on route 1 at 1.2km (close!),
    # and 1 bus PAST Hauz Khas (excluded)
    pat0, o_idx0, _ = matches[0]
    pat1, o_idx1, _ = matches[1]
    o_dist0 = pat0.stop_dists_m[o_idx0]
    o_dist1 = pat1.stop_dists_m[o_idx1]

    specs = [
        ("DL51EV1001", pat0.route_id, pat0.shape_id, o_dist0 - 2800.0),
        ("DL1PD2002", pat0.route_id, pat0.shape_id, o_dist0 - 1300.0),
        ("DL1PD2003", pat1.route_id, pat1.shape_id, o_dist1 - 1200.0),
        ("DL1PD9999_PASSED", pat0.route_id, pat0.shape_id, o_dist0 + 300.0),
    ]
    for vid, rid, shid, dm in specs:
        lat, lon = point_at_dist(shid, dm)
        ent = feed.entity.add()
        ent.id = vid
        ent.vehicle.trip.route_id = rid
        ent.vehicle.vehicle.id = vid
        ent.vehicle.position.latitude = lat
        ent.vehicle.position.longitude = lon
        ent.vehicle.timestamp = now - 10

    settings = Settings(
        otd_api_key="",
        gtfs_zip_path=BASE_DIR / "data" / "delhi_buses_gtfs.zip",
        gtfs_cache_path=BASE_DIR / "data" / "gtfs_index.pkl",
        local_pb_path=None,
        poll_interval_sec=10,
        max_stale_sec=300,
        max_off_route_m=250.0,
        default_speed_mps=5.0,
    )
    tracker = RealtimeTracker(gtfs_index, settings)
    tracker.ingest_pb_bytes(feed.SerializeToString())

    resp = build_corridors_response(
        index=gtfs_index,
        vehicles_by_route=tracker.vehicles_by_route,
        dest_query="Kashmere Gate",
        origin_stop_id="2994",
        max_km=5.0,
    )

    assert resp["error"] is None
    # Both 502 and 605 share Aurobindo Marg, so they merge onto 1 physical road card!
    assert len(resp["corridors"]) == 1
    road = resp["corridors"][0]
    assert len(road["route_numbers"]) >= 2

    bus_ids = [b["vehicle_id"] for b in road["approaching_buses"]]
    assert bus_ids == ["DL51EV1001", "DL1PD2002", "DL1PD2003"]
    assert "DL1PD9999_PASSED" not in bus_ids
    assert all(b["lat"] is not None and b["lon"] is not None for b in road["approaching_buses"])
    assert all(b["expected_lat"] is not None and b["expected_lon"] is not None for b in road["approaching_buses"])
    assert all(s["lat"] != 0.0 and s["lon"] != 0.0 for s in road["corridor_stops"])

    # Buses from DIFFERENT routes at 1.3 km and 1.2 km cluster side-by-side on the SAME track!
    assert len(road["bus_clusters"]) == 2
    assert [b["vehicle_id"] for b in road["bus_clusters"][1]["buses"]] == ["DL1PD2002", "DL1PD2003"]

    # Check full bus route details endpoint logic
    details = build_bus_details_response(
        index=gtfs_index,
        vehicles_by_route=tracker.vehicles_by_route,
        route_id=pat0.route_id,
        vehicle_id="DL51EV1001",
        origin_stop_id="2994",
        dest_query="Kashmere Gate",
    )
    assert details["error"] is None
    assert details["last_stop_name"]
    assert details["vehicle"]["current_stop_name"]
    assert any(s["is_current_stop"] for s in details["stops"])
    assert any(s["is_origin_stop"] for s in details["stops"])
    assert any(s["is_destination_stop"] for s in details["stops"])
    assert details["stops"][-1]["is_last_stop"] is True


def test_different_approach_roads_produce_multiple_swipeable_cards(gtfs_index: GtfsIndex) -> None:
    # Nehru Place (2563) -> ITO has routes coming from Maa Anandmayee Marg (425) AND CR Park (449)
    resp = build_corridors_response(
        index=gtfs_index,
        vehicles_by_route={},
        dest_query="ITO",
        origin_stop_id="2563",
        max_km=5.0,
    )
    assert resp["error"] is None
    assert len(resp["corridors"]) >= 2


def test_fastapi_endpoints() -> None:
    with TestClient(app) as client:
        r_health = client.get("/health")
        assert r_health.status_code == 200

        r_health_head = client.head("/health")
        assert r_health_head.status_code == 200
        assert r_health_head.content == b""

        r_ping_get = client.get("/ping")
        assert r_ping_get.status_code == 200
        assert r_ping_get.json() == {"status": "ok"}

        r_ping_head = client.head("/ping")
        assert r_ping_head.status_code == 200
        assert r_ping_head.content == b""

        r_corr = client.get(
            "/api/corridors",
            params={"lat": 28.56725, "lon": 77.20773, "dest_q": "Kashmere Gate", "max_km": 5.0},
        )
        assert r_corr.status_code == 200
        body = r_corr.json()
        assert body["error"] is None
        assert len(body["corridors"]) >= 1

        route_id = body["corridors"][0]["route_ids"][0]
        r_det = client.get(
            "/api/bus-details",
            params={"route_id": route_id, "origin_stop_id": body["origin"]["stop_id"], "dest_q": "Kashmere Gate"},
        )
        assert r_det.status_code == 200
        assert r_det.json()["total_stops"] >= 2

        r_reach = client.get("/api/stops/reachable", params={"origin_stop_id": "1472", "limit": 40})
        assert r_reach.status_code == 200
        assert len(r_reach.json()["stops"]) >= 10

        r_dest_search = client.get(
            "/api/stops/search",
            params={"q": "Kashmere Gate", "origin_stop_id": "1472", "limit": 20},
        )
        assert r_dest_search.status_code == 200
        kg_ids = {s["stop_id"] for s in r_dest_search.json()["stops"]}
        assert "1072" in kg_ids
        assert len(kg_ids) < 12  # opposite-side stops excluded

        r_journey = client.get(
            "/api/journey-route",
            params={
                "origin_stop_id": body["origin"]["stop_id"],
                "dest_q": "Kashmere Gate",
                "route_ids": ",".join(body["corridors"][0]["route_ids"]),
            },
        )
        assert r_journey.status_code == 200
        j_data = r_journey.json()
        assert j_data["error"] is None
        assert len(j_data["routes"]) >= 1
        first_route = j_data["routes"][0]
        stops = first_route["stops"]
        assert len(stops) >= 2
        assert stops[0]["distance_from_origin_m"] == 0.0
        assert stops[-1]["distance_from_origin_m"] > 0.0
        assert all(
            stops[i]["distance_from_origin_m"] <= stops[i + 1]["distance_from_origin_m"]
            for i in range(len(stops) - 1)
        )
        assert len(first_route["polyline"]) >= 2
        assert first_route["polyline"][0]["dist_m"] == 0.0


def test_sibling_origin_bays_and_side_filtered_destinations(gtfs_index: GtfsIndex) -> None:
    # Wazirabad Crossing GT Road (1472) -> Kashmere Gate should pick up routes from sibling bays (644, 9735)
    resp = build_corridors_response(
        index=gtfs_index,
        vehicles_by_route={},
        dest_query="Kashmere Gate",
        origin_stop_id="1472",
        max_km=7.0,
    )
    assert resp["error"] is None
    all_route_nums = {rn for c in resp["corridors"] for rn in c["route_numbers"]}
    assert "188LINKSTL" in all_route_nums  # on 1472 directly
    assert "261" in all_route_nums  # on sibling bay 644

    # Destination stops from 1472 should exclude opposite-side / behind-origin stops like Burari
    burari_from_1472 = gtfs_index.get_reachable_stops("1472", query="Burari", limit=20)
    assert burari_from_1472 == []

    # From opposite-side 1516, Burari IS reachable
    burari_from_1516 = gtfs_index.get_reachable_stops("1516", query="Burari", limit=20)
    assert len(burari_from_1516) >= 1


def test_multi_shape_variant_snapping(gtfs_index: GtfsIndex) -> None:
    # Find a route with >1 shape variant and test snapping a vehicle onto its non-canonical shape
    multi = [(rid, vars_list) for rid, vars_list in gtfs_index.route_variants.items() if len(vars_list) > 1]
    assert multi
    rid, variants = multi[0]
    canon_pat, alt_pat = variants[0], variants[1]
    shape = gtfs_index.shapes[alt_pat.shape_id]
    mid_idx = len(shape.lats) // 2

    now = 1_795_936_200
    feed = gtfs_realtime_pb2.FeedMessage()
    feed.header.gtfs_realtime_version = "2.0"
    feed.header.timestamp = now
    ent = feed.entity.add()
    ent.id = "DL1PD_VAR"
    ent.vehicle.trip.route_id = rid
    ent.vehicle.vehicle.id = "DL1PD_VAR"
    ent.vehicle.position.latitude = shape.lats[mid_idx]
    ent.vehicle.position.longitude = shape.lons[mid_idx]
    ent.vehicle.timestamp = now - 5

    settings = Settings(
        otd_api_key="",
        gtfs_zip_path=BASE_DIR / "data" / "delhi_buses_gtfs.zip",
        gtfs_cache_path=BASE_DIR / "data" / "gtfs_index.pkl",
        local_pb_path=None,
        poll_interval_sec=10,
        max_stale_sec=360,
        max_off_route_m=1000.0,
        default_speed_mps=5.0,
    )
    tracker = RealtimeTracker(gtfs_index, settings)
    tracker.ingest_pb_bytes(feed.SerializeToString())
    assert len(tracker.vehicles_by_route.get(rid, [])) == 1


def test_prepared_polyline_and_async_ingest_consistency(gtfs_index: GtfsIndex) -> None:
    import asyncio
    from backend.geo import prepare_polyline, project_point_to_polyline, project_point_to_prepared

    multi = [(rid, vars_list) for rid, vars_list in gtfs_index.route_variants.items() if len(vars_list) > 1]
    rid, variants = multi[0]
    shape = gtfs_index.shapes[variants[0].shape_id]
    mid_idx = len(shape.lats) // 2
    lat, lon = shape.lats[mid_idx], shape.lons[mid_idx]

    prep = prepare_polyline(shape.lats, shape.lons, shape.cum_dist_m)
    d1, p1 = project_point_to_polyline(lat, lon, shape.lats, shape.lons, shape.cum_dist_m)
    d2, p2 = project_point_to_prepared(lat, lon, prep, max_perp_m=1000.0)
    assert d1 == pytest.approx(d2, abs=1e-6)
    assert p1 == pytest.approx(p2, abs=1e-6)

    # Point far outside Delhi bbox should be rejected immediately with inf
    _, p_far = project_point_to_prepared(0.0, 0.0, prep, max_perp_m=1000.0)
    assert p_far == float("inf")

    # Verify async chunked ingestion produces identical results and yields cleanly
    now = 1_795_936_200
    feed = gtfs_realtime_pb2.FeedMessage()
    feed.header.gtfs_realtime_version = "2.0"
    feed.header.timestamp = now
    for idx in range(15):
        ent = feed.entity.add()
        ent.id = f"BUS_{idx}"
        ent.vehicle.trip.route_id = rid
        ent.vehicle.vehicle.id = f"DL1PD{idx:04d}"
        ent.vehicle.position.latitude = lat
        ent.vehicle.position.longitude = lon
        ent.vehicle.timestamp = now - 5

    raw = feed.SerializeToString()
    settings = Settings(
        otd_api_key="",
        gtfs_zip_path=BASE_DIR / "data" / "delhi_buses_gtfs.zip",
        gtfs_cache_path=BASE_DIR / "data" / "gtfs_index.pkl",
        local_pb_path=None,
        poll_interval_sec=15,
        max_stale_sec=360,
        max_off_route_m=1000.0,
        default_speed_mps=5.0,
    )
    sync_tracker = RealtimeTracker(gtfs_index, settings)
    sync_tracker.ingest_pb_bytes(raw)

    async_tracker = RealtimeTracker(gtfs_index, settings)
    asyncio.run(async_tracker.ingest_pb_bytes_async(raw, chunk_size=5))

    assert sync_tracker.total_active_matched == 15
    assert async_tracker.total_active_matched == 15
    assert async_tracker.vehicles_by_route == sync_tracker.vehicles_by_route


def test_corrupt_protobuf_does_not_crash_poller_or_stop(gtfs_index: GtfsIndex, tmp_path) -> None:
    import asyncio

    bad_pb = tmp_path / "corrupt.pb"
    bad_pb.write_bytes(b"<html>502 bad gateway</html>")
    settings = Settings(
        otd_api_key="",
        gtfs_zip_path=BASE_DIR / "data" / "delhi_buses_gtfs.zip",
        gtfs_cache_path=BASE_DIR / "data" / "gtfs_index.pkl",
        local_pb_path=bad_pb,
        poll_interval_sec=15,
        max_stale_sec=360,
        max_off_route_m=1000.0,
        default_speed_mps=5.0,
    )

    async def _run() -> None:
        tracker = RealtimeTracker(gtfs_index, settings)
        await tracker.start()
        await asyncio.sleep(0.05)
        assert tracker.last_error is not None
        assert "OTD ingest failed" in tracker.last_error
        await tracker.stop()

    asyncio.run(_run())


def test_gtfs_cache_ignores_mtime_changes(gtfs_index: GtfsIndex, tmp_path, monkeypatch) -> None:
    import os
    import pickle
    import shutil
    from backend import gtfs_index as gi

    zip_copy = tmp_path / "gtfs.zip"
    shutil.copy2(BASE_DIR / "data" / "delhi_buses_gtfs.zip", zip_copy)
    cache_file = tmp_path / "cache.pkl"

    sig = gi._file_signature(zip_copy)
    with cache_file.open("wb") as f:
        pickle.dump(
            {"version": gi._CACHE_FORMAT_VERSION, "sig": sig, "index": gtfs_index},
            f,
            protocol=pickle.HIGHEST_PROTOCOL,
        )

    # Touch mtime (simulating container layer unpack across Render build -> runtime)
    os.utime(zip_copy, (1_700_000_000, 1_700_000_000))

    def _fail_rebuild(_path):
        raise AssertionError("Should load prebuilt cache instead of rebuilding")

    monkeypatch.setattr(gi, "build_gtfs_index", _fail_rebuild)
    loaded = load_or_build_gtfs_index(zip_copy, cache_file)
    assert len(loaded.stops) == len(gtfs_index.stops)


def test_ping_and_health_respond_immediately_while_initializing(gtfs_index: GtfsIndex, monkeypatch) -> None:
    import threading
    from backend import main as backend_main

    gate = threading.Event()
    monkeypatch.setattr(
        backend_main,
        "load_or_build_gtfs_index",
        lambda _zip, _cache: (gate.wait(timeout=5.0), gtfs_index)[1],
    )

    with TestClient(app) as client:
        assert client.head("/ping").status_code == 200
        assert client.get("/ping").json() == {"status": "ok"}
        assert client.head("/health").status_code == 200
        health_init = client.get("/health")
        assert health_init.status_code == 200
        assert health_init.json()["status"] == "initializing"

        gate.set()
        # Trigger _require_ready via a lightweight endpoint so background init finishes cleanly
        resp = client.get("/api/stops/search", params={"q": "AIIMS", "limit": 1})
        assert resp.status_code == 200
        assert client.get("/health").json()["status"] == "ok"


def test_cell_tower_repository_and_endpoints(gtfs_index: GtfsIndex, tmp_path, monkeypatch) -> None:
    from backend.cell_towers import CellTowerPayload, CellTowerRepository

    repo = CellTowerRepository(database_url="", sqlite_path=tmp_path / "cells.db")
    try:
        accepted, rejected = repo.merge_observations(
            [
                CellTowerPayload("LTE:404-11-10-101", 28.5672, 77.2077, 180.0, 2, 1000, ["2997", "invalid_stop"]),
                CellTowerPayload("BAD:invalid", 28.5672, 77.2077, 180.0, 1, 1000, ["2997"]),
                CellTowerPayload("LTE:404-11-10-102", 0.0, 0.0, 180.0, 1, 1000, ["2997"]),  # outside Delhi
            ],
            valid_stop_ids=set(gtfs_index.stops.keys()),
        )
        assert accepted == 1
        assert rejected == 2

        rows = repo.get_towers_for_stops(["2997"])
        assert len(rows) == 1
        assert rows[0]["key"] == "LTE:404-11-10-101"
        assert rows[0]["stop_ids"] == ["2997"]
    finally:
        repo.close()

    # Test API endpoints with temp DB via CELL_DB_PATH
    monkeypatch.setenv("CELL_DB_PATH", str(tmp_path / "api_cells.db"))
    monkeypatch.setenv("DATABASE_URL", "")
    with TestClient(app) as client:
        r_up = client.post(
            "/api/cell-towers/upload",
            json={
                "records": [
                    {
                        "key": "NR:404-11-20-5555",
                        "mean_lat": 28.56725,
                        "mean_lon": 77.20773,
                        "spread_radius_m": 210.0,
                        "sample_count": 3,
                        "last_seen_ms": 1700000000000,
                        "stop_ids": ["2997", "3004"],
                    }
                ]
            },
        )
        assert r_up.status_code == 200
        assert r_up.json()["accepted"] == 1

        r_dl = client.get("/api/cell-towers/by-stops", params={"stop_ids": "2997"})
        assert r_dl.status_code == 200
        recs = r_dl.json()["records"]
        assert len(recs) == 1
        assert recs[0]["key"] == "NR:404-11-20-5555"
        assert set(recs[0]["stop_ids"]) == {"2997", "3004"}


def test_cell_tower_postgres_reconnects_on_dropped_connection(monkeypatch) -> None:
    import psycopg
    from backend.cell_towers import CellTowerRepository

    class _FakeCursor:
        def __init__(self, fail_first_query: bool) -> None:
            self._fail_first_query = fail_first_query
            self._last_sql = ""

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def execute(self, sql, params=None) -> None:
            self._last_sql = sql
            if self._fail_first_query and "FROM cell_towers" in sql:
                raise psycopg.OperationalError("server closed the connection unexpectedly")

        def fetchall(self):
            if "FROM cell_towers" in self._last_sql:
                return [("LTE:405-872-1-1", 28.6139, 77.2090, 150.0, 4, 1700000000000)]
            if "FROM cell_tower_stops" in self._last_sql:
                return [("LTE:405-872-1-1", "2997")]
            return []

    class _FakeConn:
        def __init__(self, fail_on_query: bool) -> None:
            self.fail_on_query = fail_on_query
            self.closed = False

        def cursor(self):
            return _FakeCursor(self.fail_on_query)

        def close(self) -> None:
            self.closed = True

    conns = [_FakeConn(fail_on_query=True), _FakeConn(fail_on_query=False)]
    connect_calls: list[str] = []

    def _fake_connect(dsn, autocommit=True):
        connect_calls.append(dsn)
        return conns.pop(0)

    monkeypatch.setattr(psycopg, "connect", _fake_connect)

    repo = CellTowerRepository(database_url="postgres://user:pass@host/db")
    try:
        rows = repo.get_towers_for_stops(["2997"])
        assert len(connect_calls) == 2
        assert connect_calls[0].startswith("postgresql://")
        assert len(rows) == 1
        assert rows[0]["key"] == "LTE:405-872-1-1"
        assert rows[0]["stop_ids"] == ["2997"]
    finally:
        repo.close()


def test_stop_road_direction_and_opposite_side_grouping(gtfs_index: GtfsIndex) -> None:
    from backend.geo import bearing_deg, bearing_to_cardinal

    assert bearing_to_cardinal(0.0) == "N"
    assert bearing_to_cardinal(350.0) == "N"
    assert bearing_to_cardinal(90.0) == "E"
    assert bearing_to_cardinal(114.4) == "E"
    assert bearing_to_cardinal(180.0) == "S"
    assert bearing_to_cardinal(270.0) == "W"
    assert bearing_to_cardinal(293.6) == "W"
    assert bearing_deg(28.60, 77.20, 28.61, 77.20) == pytest.approx(0.0, abs=0.5)
    assert bearing_deg(28.60, 77.20, 28.60, 77.21) == pytest.approx(90.0, abs=0.5)

    # Rama Vihar opposite sides: Eastbound (60) and Westbound (7553)
    rama = gtfs_index.search_stops("Rama Vihar", limit=10)
    rama_dirs = {s.stop_id: s.road_dir for s in rama}
    assert rama_dirs["60"] == "E"
    assert rama_dirs["7553"] == "W"
    assert [s.stop_id for s in rama[:2]] == ["60", "7553"]

    # Swapped slash names at AIIMS / Safdurjung Hospital must be grouped adjacently
    aiims = gtfs_index.search_stops("AIIMS", limit=20)
    aiims_ids = [s.stop_id for s in aiims]
    idx_2997 = aiims_ids.index("2997")
    idx_3004 = aiims_ids.index("3004")
    assert abs(idx_2997 - idx_3004) == 1
    assert gtfs_index.stops["2997"].road_dir == "N"
    assert gtfs_index.stops["3004"].road_dir == "S"

    # Distant neighborhoods with identical names (ESI Hospital) must NOT be grouped together
    esi = gtfs_index.search_stops("ESI Hospital", limit=20)
    assert len(esi) >= 4
    # First group is a nearby pair (<600m), not merged with far-away ESI Hospital stops
    from backend.geo import haversine_m
    assert haversine_m(esi[0].lat, esi[0].lon, esi[1].lat, esi[1].lon) < 600.0
    if len(esi) >= 3:
        assert haversine_m(esi[0].lat, esi[0].lon, esi[2].lat, esi[2].lon) > 600.0

    # Minor spelling variants (Janakpuri vs Jankpuri, Jalib vs Zalib) on opposite sides group together
    janak = gtfs_index.search_stops("Janakpuri East Metro Station", limit=10)
    janak_ids = [s.stop_id for s in janak]
    assert abs(janak_ids.index("7752") - janak_ids.index("6244")) == 1

    # API payloads expose bearing_deg and road_dir
    with TestClient(app) as client:
        r_search = client.get("/api/stops/search", params={"q": "Rama Vihar", "limit": 5})
        assert r_search.status_code == 200
        stops = r_search.json()["stops"]
        assert stops[0]["road_dir"] == "E"
        assert stops[1]["road_dir"] == "W"
        assert isinstance(stops[0]["bearing_deg"], float)

        r_near = client.get("/api/stops/nearby", params={"lat": 28.7287, "lon": 77.0458, "radius_m": 400, "limit": 5})
        assert r_near.status_code == 200
        near_ids = [s["stop_id"] for s in r_near.json()["stops"]]
        assert abs(near_ids.index("60") - near_ids.index("7553")) == 1


def test_expected_location_extrapolation(gtfs_index: GtfsIndex) -> None:
    from backend.realtime import LiveVehicle

    dest_ids = gtfs_index.resolve_destination_stop_ids("Kashmere Gate")
    matches = gtfs_index.find_matching_routes("2994", dest_ids)
    pat, o_idx, _ = matches[0]
    o_dist = pat.stop_dists_m[o_idx]

    # Bus was 1800m upstream 120 seconds ago, route speed = 5.0 m/s -> moved 600m closer (1200m left)
    lv = LiveVehicle(
        vehicle_id="DL1PC0001",
        route_id=pat.route_id,
        trip_id="t1",
        lat=28.5,
        lon=77.2,
        timestamp=1_795_936_000,
        age_sec=120,
        dist_along_m=o_dist - 1800.0,
        perp_dist_m=5.0,
        speed_mps=5.0,
        is_electric=False,
        shape_id=pat.shape_id,
    )
    vehicles = {pat.route_id: [lv]}
    resp = build_corridors_response(
        index=gtfs_index,
        vehicles_by_route=vehicles,
        dest_query="Kashmere Gate",
        origin_stop_id="2994",
        max_km=5.0,
    )
    bus = resp["corridors"][0]["approaching_buses"][0]
    assert bus["distance_km"] == pytest.approx(1.8, abs=0.05)
    assert bus["expected_distance_km"] == pytest.approx(1.2, abs=0.05)
    assert bus["avg_speed_mps"] == pytest.approx(5.0, abs=0.01)
    assert bus["expected_eta_minutes"] < bus["eta_minutes"]

    details = build_bus_details_response(
        index=gtfs_index,
        vehicles_by_route=vehicles,
        route_id=pat.route_id,
        vehicle_id="DL1PC0001",
        origin_stop_id="2994",
        dest_query="Kashmere Gate",
    )
    assert details["vehicle"]["distance_to_origin_km"] == pytest.approx(1.8, abs=0.05)
    assert details["vehicle"]["expected_distance_to_origin_km"] == pytest.approx(1.2, abs=0.05)


def test_realtime_poller_uses_x_api_key_for_transport_stack(gtfs_index: GtfsIndex, monkeypatch) -> None:
    import asyncio
    from google.transit import gtfs_realtime_pb2
    from backend import realtime as rt_mod

    feed = gtfs_realtime_pb2.FeedMessage()
    feed.header.gtfs_realtime_version = "2.0"
    feed.header.timestamp = 1_796_560_949
    raw_feed = feed.SerializeToString()

    captured_calls: list[dict] = []

    class _FakeResp:
        content = raw_feed

        def raise_for_status(self) -> None:
            return None

    class _FakeClient:
        def __init__(self, *args, **kwargs) -> None:
            pass

        async def __aenter__(self):
            return self

        async def __aexit__(self, exc_type, exc, tb) -> None:
            return None

        async def get(self, url, **kwargs):
            captured_calls.append({"url": url, **kwargs})
            return _FakeResp()

    monkeypatch.setattr(rt_mod.httpx, "AsyncClient", _FakeClient)

    ts_settings = Settings(
        otd_api_key="test_secret_key",
        gtfs_zip_path=BASE_DIR / "data" / "delhi_buses_gtfs.zip",
        gtfs_cache_path=BASE_DIR / "data" / "gtfs_index.pkl",
        local_pb_path=None,
        poll_interval_sec=15,
        max_stale_sec=360,
        max_off_route_m=1000.0,
        default_speed_mps=5.0,
    )
    tracker = RealtimeTracker(gtfs_index, ts_settings)
    asyncio.run(tracker.poll_once())

    assert len(captured_calls) == 1
    assert "dts-backend.transportstack.in" in captured_calls[0]["url"]
    assert captured_calls[0]["headers"] == {"x-api-key": "test_secret_key"}
    assert "params" not in captured_calls[0]
    assert tracker.source_mode == "otd_live"
    assert tracker.last_error is None

    legacy_settings = Settings(
        otd_api_key="test_secret_key",
        gtfs_zip_path=BASE_DIR / "data" / "delhi_buses_gtfs.zip",
        gtfs_cache_path=BASE_DIR / "data" / "gtfs_index.pkl",
        local_pb_path=None,
        poll_interval_sec=15,
        max_stale_sec=360,
        max_off_route_m=1000.0,
        default_speed_mps=5.0,
        otd_realtime_url="https://otd.delhi.gov.in/api/realtime/VehiclePositions.pb",
    )
    legacy_tracker = RealtimeTracker(gtfs_index, legacy_settings)
    asyncio.run(legacy_tracker.poll_once())
    assert captured_calls[1]["params"] == {"key": "test_secret_key"}
    assert "headers" not in captured_calls[1]


def test_interchange_suggestions_and_via_corridors(gtfs_index: GtfsIndex) -> None:
    from backend.corridors import build_interchange_suggestions_response

    # Pick an origin and destination (e.g. AIIMS 2994 -> Kashmere Gate)
    sugg_res = build_interchange_suggestions_response(
        index=gtfs_index,
        vehicles_by_route={},
        origin_stop_id="2994",
        dest_query="Kashmere Gate",
        limit=4,
    )
    assert sugg_res["error"] is None
    suggestions = sugg_res["suggestions"]
    assert len(suggestions) >= 1
    first_via = suggestions[0]
    assert first_via["leg1_route_count"] >= 1
    assert first_via["leg2_route_count"] >= 1
    via_stop_id = first_via["stop"]["stop_id"]

    # Passing via_stop_id to build_corridors_response includes interchange metadata and Leg-1 corridors
    corr_res = build_corridors_response(
        index=gtfs_index,
        vehicles_by_route={},
        dest_query="Kashmere Gate",
        origin_stop_id="2994",
        via_stop_id=via_stop_id,
    )
    assert corr_res["error"] is None
    assert corr_res["interchange"] is not None
    assert corr_res["interchange"]["stop_id"] == via_stop_id
    assert any(c["corridor_kind"] == "interchange" for c in corr_res["corridors"])

    with TestClient(app) as client:
        r_sugg = client.get(
            "/api/interchanges/suggest",
            params={"origin_stop_id": "2994", "dest_q": "Kashmere Gate", "limit": 3},
        )
        assert r_sugg.status_code == 200
        assert len(r_sugg.json()["suggestions"]) >= 1

        r_corr = client.get(
            "/api/corridors",
            params={"origin_stop_id": "2994", "dest_q": "Kashmere Gate", "via_stop_id": via_stop_id},
        )
        assert r_corr.status_code == 200
        assert r_corr.json()["interchange"]["stop_id"] == via_stop_id


def test_corridor_polylines_separate_branches_without_zigzag(gtfs_index: GtfsIndex) -> None:
    resp = build_corridors_response(
        index=gtfs_index,
        vehicles_by_route={},
        dest_query="Gagan Cinema",
        origin_stop_id="9103",
        max_km=7.0,
    )
    assert resp["error"] is None
    assert len(resp["corridors"]) >= 1
    polylines_seen = [c.get("corridor_polylines", []) for c in resp["corridors"]]
    assert any(len(p) >= 2 for p in polylines_seen)
    for polys in polylines_seen:
        for branch in polys:
            assert len(branch) >= 2
            for pt in branch:
                assert len(pt) == 2
                assert 28.0 <= pt[0] <= 29.8
                assert 76.5 <= pt[1] <= 77.8


def test_split_polyline_on_jumps_removes_anomalous_chords() -> None:
    poly = [
        [28.730, 77.010],
        [28.731, 77.014],
        [28.682, 77.024],  # > 5 km jump
        [28.684, 77.028],
    ]
    segs = _split_polyline_on_jumps(poly, max_jump_m=1500.0)
    assert len(segs) == 2
    assert segs[0] == [[28.730, 77.010], [28.731, 77.014]]
    assert segs[1] == [[28.682, 77.024], [28.684, 77.028]]
