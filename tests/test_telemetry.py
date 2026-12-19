"""Tests for telemetry ingestion, crash/bug grouping, dashboard analytics, and private admin auth."""

from pathlib import Path

from fastapi.testclient import TestClient

from backend.main import app, state
from backend.telemetry import (
    InstallProfileIn,
    TelemetryCrashIn,
    TelemetryEventIn,
    TelemetryRepository,
)


def _sample_profile(install_id: str = "inst-11112222", lang: str = "HINDI") -> InstallProfileIn:
    return InstallProfileIn(
        install_id=install_id,
        app_version="1.1",
        version_code=2,
        os_sdk=34,
        os_release="14",
        device_manufacturer="Xiaomi",
        device_model="Redmi Note 13",
        app_language=lang,
        theme_mode="DARK",
        view_mode="MAP",
    )


def test_telemetry_repository_ingest_and_summary(tmp_path: Path) -> None:
    repo = TelemetryRepository(database_url="", sqlite_path=tmp_path / "telemetry.db")
    try:
        ev_n, cr_n = repo.ingest_batch(
            profile=_sample_profile("inst-aaaa1111", "HINDI"),
            events=[
                TelemetryEventIn(
                    client_ts_ms=0,
                    session_id="sess-1",
                    event_name="app_open",
                    app_language="HINDI",
                    properties={"view_mode": "MAP"},
                ),
                TelemetryEventIn(
                    client_ts_ms=0,
                    session_id="sess-1",
                    event_name="corridor_search",
                    app_language="HINDI",
                    properties={
                        "origin_name": "Hauz Khas",
                        "dest_name": "Kashmere Gate",
                        "bus_count": 4,
                    },
                ),
                TelemetryEventIn(
                    client_ts_ms=0,
                    session_id="sess-1",
                    event_name="journey_started",
                    app_language="HINDI",
                    properties={"route": "502"},
                ),
            ],
            crashes=[
                TelemetryCrashIn(
                    client_ts_ms=0,
                    app_version="1.1",
                    version_code=2,
                    os_sdk=34,
                    os_release="14",
                    device_model="Redmi Note 13",
                    app_language="HINDI",
                    screen="MAIN_TRACK",
                    is_fatal=True,
                    error_type="java.lang.IllegalStateException",
                    error_message="No ActivityResultRegistryOwner",
                    stack_trace="java.lang.IllegalStateException: No owner\n  at com.cityzip.live.MainActivityKt.App(MainActivity.kt:85)",
                    breadcrumbs=["screen:SETTINGS", "lang:HINDI"],
                    context={"view_mode": "MAP"},
                ),
                TelemetryCrashIn(
                    client_ts_ms=0,
                    app_version="1.1",
                    version_code=2,
                    os_sdk=34,
                    os_release="14",
                    device_model="Redmi Note 13",
                    app_language="HINDI",
                    screen="JOURNEY",
                    is_fatal=False,
                    error_type="ApiHttpException",
                    error_message="HTTP 503 on /api/corridors",
                    stack_trace="at com.cityzip.live.network.CityZipApiClient.executeGet(CityZipApiClient.kt:278)",
                    breadcrumbs=["search:Kashmere Gate"],
                    context={"http_code": 503},
                ),
            ],
        )
        assert ev_n == 3
        assert cr_n == 2

        summary = repo.get_dashboard_summary("today")
        assert summary["range"] == "today"
        assert summary["live"]["active_5m"] == 1
        assert summary["live"]["active_journeys"] == 1
        assert summary["overview"]["active_users"] == 1
        assert summary["overview"]["corridor_searches"] == 1
        assert summary["overview"]["journeys_started"] == 1
        assert summary["overview"]["fatal_crashes"] == 1
        assert summary["overview"]["non_fatal_bugs"] == 1
        assert summary["platforms"]["os_versions"][0]["label"] == "Android 14 (API 34)"
        assert summary["platforms"]["device_brands"][0]["label"] == "Xiaomi"
        assert summary["usage"]["top_destinations"][0]["label"] == "Kashmere Gate"
        assert summary["usage"]["top_corridors"][0]["label"] == "Hauz Khas -> Kashmere Gate"
        assert len(summary["issues"]) == 2

        fp = summary["issues"][0]["fingerprint"]
        repo.set_issue_resolved(fp, True)
        summary_after = repo.get_dashboard_summary("7d")
        resolved_flags = {i["fingerprint"]: i["resolved"] for i in summary_after["issues"]}
        assert resolved_flags[fp] is True
    finally:
        repo.close()


def test_dashboard_auth_and_rate_limit(monkeypatch, tmp_path: Path) -> None:
    monkeypatch.setenv("DATABASE_URL", "")
    monkeypatch.setenv("TELEMETRY_DB_PATH", str(tmp_path / "api_tel.db"))
    monkeypatch.setenv("CELL_DB_PATH", str(tmp_path / "api_cells.db"))
    monkeypatch.delenv("ADMIN_DASHBOARD_KEY", raising=False)
    state.telemetry_repo = None
    state.cell_repo = None

    with TestClient(app) as client:
        # Disabled by default when ADMIN_DASHBOARD_KEY is unset
        assert client.get("/dashboard").status_code == 404
        assert client.get("/admin/telemetry/summary").status_code == 404

        # Public telemetry ingestion still works
        ingest_resp = client.post(
            "/api/telemetry/batch",
            json={
                "profile": {
                    "install_id": "inst-public-1234",
                    "app_version": "1.1",
                    "version_code": 2,
                    "os_sdk": 33,
                    "os_release": "13",
                    "device_manufacturer": "Samsung",
                    "device_model": "Galaxy M33",
                    "app_language": "ENGLISH",
                    "theme_mode": "LIGHT",
                    "view_mode": "ROAD",
                },
                "events": [
                    {
                        "client_ts_ms": 0,
                        "session_id": "s1",
                        "event_name": "app_open",
                        "app_language": "ENGLISH",
                        "properties": {},
                    }
                ],
                "crashes": [],
            },
        )
        assert ingest_resp.status_code == 200
        assert ingest_resp.json()["accepted_events"] == 1

    # Enable ADMIN_DASHBOARD_KEY and verify strict isolation
    monkeypatch.setenv("ADMIN_DASHBOARD_KEY", "super-secret-owner-key")
    state.telemetry_repo = None

    with TestClient(app) as client:
        # Unauthenticated /dashboard only serves login gate, no data API access
        login_html = client.get("/dashboard")
        assert login_html.status_code == 200
        assert "Enter your admin dashboard key" in login_html.text
        assert "CityZip &middot; Private Console" not in login_html.text
        assert client.get("/admin/telemetry/summary").status_code == 401

        # 5 wrong login attempts trigger 429 lockout
        for _ in range(5):
            r_bad = client.post("/admin/telemetry/login", json={"key": "wrong-key"})
            assert r_bad.status_code == 401
        r_locked = client.post("/admin/telemetry/login", json={"key": "super-secret-owner-key"})
        assert r_locked.status_code == 429

        # Bearer token works cleanly
        r_bearer = client.get(
            "/admin/telemetry/summary?range=30d",
            headers={"Authorization": "Bearer super-secret-owner-key"},
        )
        assert r_bearer.status_code == 200
        assert r_bearer.json()["overview"]["active_users"] >= 1

        # Clear limiter for clean IP login test and verify cookie session + logout
        state.login_limiter.clear("testclient")
        r_ok = client.post("/admin/telemetry/login", json={"key": "super-secret-owner-key"})
        assert r_ok.status_code == 200
        assert "cityzip_admin_session" in r_ok.cookies

        dash_resp = client.get("/dashboard")
        assert dash_resp.status_code == 200
        assert "CityZip &middot; Private Console" in dash_resp.text
        assert "Server Usage &amp; Capacity Limits" in dash_resp.text

        sum_resp = client.get("/admin/telemetry/summary?range=7d")
        assert sum_resp.status_code == 200
        srv = sum_resp.json()["server"]
        assert "overall" in srv
        assert "cpu" in srv and "forecast" in srv["cpu"]
        assert "memory" in srv and "forecast" in srv["memory"]
        assert "disk" in srv and "forecast" in srv["disk"]
        assert "database" in srv and "forecast" in srv["database"]
        assert "traffic" in srv and srv["traffic"]["total_requests"] >= 1
        assert "history" in srv

        logout_resp = client.post("/admin/telemetry/logout")
        assert logout_resp.status_code == 200
        assert client.get("/admin/telemetry/summary").status_code == 401


def test_cell_towers_dashboard_auth_and_payload(monkeypatch, tmp_path: Path) -> None:
    from backend.cell_towers import CellTowerPayload, CellTowerRepository, parse_cell_key

    assert parse_cell_key("LTE:405-872-14-2848533") == {
        "rat": "LTE",
        "mcc": "405",
        "mnc": "872",
        "operator": "Jio",
        "area_code": "14",
        "cell_id": "2848533",
    }
    assert parse_cell_key("NR:404-10-20-999")["operator"] == "Airtel"

    monkeypatch.setenv("DATABASE_URL", "")
    monkeypatch.setenv("TELEMETRY_DB_PATH", str(tmp_path / "tel.db"))
    monkeypatch.setenv("CELL_DB_PATH", str(tmp_path / "cells.db"))
    monkeypatch.setenv("ADMIN_DASHBOARD_KEY", "cell-admin-key")
    state.telemetry_repo = None
    state.cell_repo = None

    with TestClient(app) as client:
        # Unauthenticated requests are blocked / redirected to login gate
        assert client.get("/admin/telemetry/cell-towers").status_code == 401
        login_page = client.get("/dashboard/cell-towers")
        assert login_page.status_code == 200
        assert "Enter your admin dashboard key" in login_page.text

        # Seed a captured tower via CellTowerRepository
        from backend.main import _ensure_cell_repo_ready

        repo = _ensure_cell_repo_ready()
        assert isinstance(repo, CellTowerRepository)
        repo.merge_observations(
            [
                CellTowerPayload(
                    key="LTE:405-872-14-2848533",
                    mean_lat=28.6779,
                    mean_lon=77.1066,
                    spread_radius_m=145.0,
                    sample_count=4,
                    last_seen_ms=1_750_000_000_000,
                    stop_ids=["1284"],
                )
            ]
        )

        # Authenticated API returns enriched tower + stop details
        headers = {"Authorization": "Bearer cell-admin-key"}
        resp = client.get("/admin/telemetry/cell-towers", headers=headers)
        assert resp.status_code == 200
        data = resp.json()
        assert data["total_towers"] == 1
        assert data["total_observations"] == 4
        assert data["unique_stops_covered"] == 1
        assert data["by_rat"]["LTE"] == 1
        assert data["by_operator"]["Jio"] == 1
        tower = data["towers"][0]
        assert tower["operator"] == "Jio"
        assert tower["cell_id"] == "2848533"
        assert tower["area_code"] == "14"
        assert len(tower["stops"]) == 1
        assert tower["stops"][0]["stop_id"] == "1284"

        # Telemetry summary also includes total tower count
        sum_resp = client.get("/admin/telemetry/summary?range=7d", headers=headers)
        assert sum_resp.status_code == 200
        assert sum_resp.json()["overview"]["cell_towers_total"] == 1

        # Authenticated HTML page serves the cell towers & map dashboard
        state.login_limiter.clear("testclient")
        assert client.post("/admin/telemetry/login", json={"key": "cell-admin-key"}).status_code == 200
        html_resp = client.get("/dashboard/cell-towers")
        assert html_resp.status_code == 200
        assert "Captured Cell Towers" in html_resp.text
        assert "delhiMap" in html_resp.text


def test_api_error_fingerprinting_ignores_screen_and_r8_frames() -> None:
    from backend.telemetry import compute_crash_fingerprint

    fp_timeout_a = compute_crash_fingerprint(
        "ApiTimeout",
        "java.net.SocketTimeoutException: timeout\n\tat id.v.k(r8-map-id-abc:12)",
        "MAIN_TRACK",
        context={"path": "/api/corridors"},
    )
    fp_timeout_b = compute_crash_fingerprint(
        "ApiTimeout",
        "java.net.SocketTimeoutException: failed to connect\n\tat okhttp3.RealCall.execute(RealCall.kt:1)",
        "ROUTE_MAP",
        context={"path": "/api/corridors"},
    )
    fp_timeout_other_path = compute_crash_fingerprint(
        "ApiTimeout",
        "java.net.SocketTimeoutException: timeout\n\tat id.v.k(r8-map-id-abc:12)",
        "MAIN_TRACK",
        context={"path": "/api/bus-details"},
    )
    assert fp_timeout_a == fp_timeout_b
    assert fp_timeout_a != fp_timeout_other_path

    fp_504_a = compute_crash_fingerprint(
        "ApiHttp504",
        "",
        "HOME",
        context={"path": "/api/metro/network", "code": "504"},
    )
    fp_504_b = compute_crash_fingerprint(
        "ApiHttp504",
        "",
        "ROUTE_DETAILS",
        context={"path": "/api/metro/network", "code": "504"},
    )
    assert fp_504_a == fp_504_b
