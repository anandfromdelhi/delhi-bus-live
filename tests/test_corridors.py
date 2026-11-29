"""End-to-end tests for GTFS indexing, road-grouped corridors, bus details, and API routes."""

from fastapi.testclient import TestClient
from google.transit import gtfs_realtime_pb2
import pytest

from backend.config import BASE_DIR, Settings
from backend.corridors import build_bus_details_response, build_corridors_response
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
