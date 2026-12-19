"""Tests for Phase 1 unified place/landmark search (Tier 2 FTS5 + Metro gates + Tier 3 Photon)."""

from __future__ import annotations

import asyncio
import json
from pathlib import Path
import sqlite3

from fastapi.testclient import TestClient
import httpx

from backend.config import load_settings
from backend.gtfs_index import load_or_build_gtfs_index
from backend.main import app, state
from backend.metro_index import load_or_build_metro_index
from backend.places_index import PlaceGeocodeCache, PlacesIndex
from backend.shared_mobility import load_or_build_shared_mobility_index


def test_places_db_built_with_fts5_and_trigram() -> None:
    s = load_settings()
    assert s.places_db_path.is_file(), "data/places.db should be built by scripts/build_places_db.py"
    with sqlite3.connect(f"file:{s.places_db_path}?mode=ro", uri=True) as conn:
        count = conn.execute("SELECT COUNT(*) FROM places").fetchone()[0]
        assert count >= 1000
        tables = {
            row[0]
            for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'").fetchall()
        }
        assert "places_fts" in tables
        assert "places_trigram" in tables


def test_metro_search_matches_gate_landmarks_and_areas() -> None:
    s = load_settings()
    metro = load_or_build_metro_index(
        s.metro_gtfs_dir,
        s.metro_gates_xlsx_path,
        s.metro_cache_path,
        pathways_dir=s.metro_pathways_dir,
    )
    assert metro is not None

    # Find a real non-trivial gate landmark word from the loaded DMRC dataset
    sample_station = None
    sample_token = None
    for st in metro.stations.values():
        if sample_station is not None:
            break
        for g in st.gates:
            if not g.landmark:
                continue
            words = [w.strip(".,()/").lower() for w in g.landmark.split()]
            distinctive = [
                w for w in words
                if len(w) >= 7 and w.isalpha() and w not in st.name.lower() and w not in {"road", "market", "colony", "marg", "towards", "sector", "campus", "hospital", "stadium"}
            ]
            if distinctive:
                sample_station = st
                sample_token = distinctive[0]
                break

    assert sample_station is not None and sample_token is not None
    hits = metro.search_stations(sample_token, limit=15)
    assert any(h["stop_id"] == sample_station.stop_id for h in hits)
    matched = next(h for h in hits if h["stop_id"] == sample_station.stop_id)
    assert matched.get("matched_gate") is not None or matched.get("matched_area") is not None


def test_aliases_osm_and_nearest_transit_hints() -> None:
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
    places = PlacesIndex(places_db_path=s.places_db_path, aliases_path=s.aliases_path)
    assert places.places_count >= 1000
    assert places.aliases_count >= 50

    cp = places.search(
        "CP",
        bus_index=bus_idx,
        metro_index=metro_idx,
        shared_mobility_index=sm_idx,
        enable_photon=False,
    )
    assert cp["used_photon"] is False
    assert any(r["kind"] == "place" and "Connaught Place" in r["name"] for r in cp["results"])
    cp_place = next(r for r in cp["results"] if r["kind"] == "place" and "Connaught Place" in r["name"])
    assert cp_place["nearest_metro_station"] is not None
    assert cp_place["nearest_bus_stop"] is not None

    isbt = places.search("kashmiri gate", bus_index=bus_idx, metro_index=metro_idx, enable_photon=False)
    assert any("Kashmere Gate" in r["name"] for r in isbt["results"])

    mall = places.search("Select Citywalk", bus_index=bus_idx, metro_index=metro_idx, enable_photon=False)
    assert any("Select Citywalk" in r["name"] for r in mall["results"])

    # Trigram substring query still returns OSM matches
    sub = places.search("ywalk", bus_index=bus_idx, metro_index=metro_idx, enable_photon=False)
    assert any("citywalk" in r["name"].lower() for r in sub["results"])


def test_photon_fallback_filters_ncr_and_caches(tmp_path: Path) -> None:
    calls: list[str] = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(str(request.url))
        payload = {
            "type": "FeatureCollection",
            "features": [
                {
                    "type": "Feature",
                    "properties": {
                        "osm_type": "N",
                        "osm_id": 1001,
                        "osm_key": "amenity",
                        "osm_value": "cafe",
                        "name": "Zorba Secret Lane",
                        "locality": "Vasant Kunj",
                        "district": "South Delhi",
                    },
                    "geometry": {"type": "Point", "coordinates": [77.152, 28.529]},
                },
                {
                    "type": "Feature",
                    "properties": {
                        "osm_type": "N",
                        "osm_id": 1002,
                        "osm_key": "place",
                        "osm_value": "city",
                        "name": "Zorba Secret Mumbai",
                        "state": "Maharashtra",
                    },
                    # Outside NCR bounding box — must be rejected
                    "geometry": {"type": "Point", "coordinates": [72.8777, 19.0760]},
                },
            ],
        }
        return httpx.Response(200, json=payload)

    cache = PlaceGeocodeCache(database_url="", sqlite_path=tmp_path / "places_cache.db")
    assert cache.backend == "sqlite"
    client = httpx.Client(transport=httpx.MockTransport(handler))
    places = PlacesIndex(
        places_db_path=tmp_path / "missing_places.db",  # also verifies graceful missing DB
        aliases_path=tmp_path / "missing_aliases.json",
        cache_repo=cache,
        http_client=client,
    )

    first = places.search("Zorba Secret", enable_photon=True)
    assert first["used_photon"] is True
    assert len(calls) == 1
    names = [r["name"] for r in first["results"]]
    assert "Zorba Secret Lane" in names
    assert "Zorba Secret Mumbai" not in names

    # Second call should serve from SQLite cache without hitting Photon again
    second = places.search("zorba secret", enable_photon=True)
    assert second["used_photon"] is True
    assert len(calls) == 1
    assert any(r["name"] == "Zorba Secret Lane" for r in second["results"])


def test_photon_timeout_degrades_gracefully(tmp_path: Path) -> None:
    def failing_handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("timed out", request=request)

    client = httpx.Client(transport=httpx.MockTransport(failing_handler))
    places = PlacesIndex(
        places_db_path=tmp_path / "missing.db",
        aliases_path=None,
        http_client=client,
    )
    resp = places.search("obscure random xyz", enable_photon=True)
    assert resp["used_photon"] is False
    assert resp["results"] == []


def test_api_places_search_endpoint() -> None:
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
    places = PlacesIndex(places_db_path=s.places_db_path, aliases_path=s.aliases_path)

    class _DummyTracker:
        vehicles_by_route: dict = {}

    prev = (
        state.index,
        state.metro_index,
        state.shared_mobility_index,
        state.places_index,
        state.tracker,
        state.ready_event,
        state.init_error,
    )
    ready = asyncio.Event()
    ready.set()
    state.index = bus_idx
    state.metro_index = metro_idx
    state.shared_mobility_index = sm_idx
    state.places_index = places
    state.tracker = _DummyTracker()  # type: ignore[assignment]
    state.ready_event = ready
    state.init_error = None
    try:
        client = TestClient(app)
        resp = client.get("/api/places/search?q=aiims&mode=all&photon=false")
        assert resp.status_code == 200
        data = resp.json()
        assert data["query"] == "aiims"
        assert len(data["results"]) >= 1
        kinds = {r["kind"] for r in data["results"]}
        assert "place" in kinds or "metro_station" in kinds

        metro_only = client.get("/api/places/search?q=rajiv%20chowk&mode=metro&photon=false")
        assert metro_only.status_code == 200
        assert metro_only.json()["results"][0]["kind"] == "metro_station"
    finally:
        (
            state.index,
            state.metro_index,
            state.shared_mobility_index,
            state.places_index,
            state.tracker,
            state.ready_event,
            state.init_error,
        ) = prev


def test_place_geocode_cache_reconnects_after_pg_drop(monkeypatch) -> None:
    import json
    import time
    import psycopg

    calls = {"connect": 0, "execute": 0}
    now = int(time.time())

    class _FakeCursor:
        def __init__(self, conn: "_FakeConn") -> None:
            self._conn = conn

        def __enter__(self) -> "_FakeCursor":
            return self

        def __exit__(self, *args) -> None:
            return None

        def execute(self, sql: str, params=None) -> None:
            calls["execute"] += 1
            if "SELECT results_json" in sql and self._conn.fail_once:
                self._conn.fail_once = False
                raise psycopg.OperationalError("terminating connection due to administrator command")

        def fetchone(self):
            return (json.dumps([{"name": "AIIMS", "lat": 28.567, "lon": 77.21}]), now)

    class _FakeConn:
        def __init__(self, fail_once: bool = False) -> None:
            self.closed = False
            self.fail_once = fail_once

        def cursor(self) -> _FakeCursor:
            return _FakeCursor(self)

        def close(self) -> None:
            self.closed = True

    def _fake_connect(*args, **kwargs):
        calls["connect"] += 1
        # First connection fails on first read; second succeeds
        return _FakeConn(fail_once=(calls["connect"] == 1))

    monkeypatch.setattr(psycopg, "connect", _fake_connect)

    cache = PlaceGeocodeCache(database_url="postgres://user:pass@host/db")
    assert cache.backend == "postgres"
    assert calls["connect"] == 1

    res = cache.get("aiims")
    assert res == [{"name": "AIIMS", "lat": 28.567, "lon": 77.21}]
    assert calls["connect"] == 2
    cache.close()
