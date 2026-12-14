"""Tests for security hardening (XSS/cell_key, proxy IP spoofing, rate limits, upload caps, delay pruning) and load-adaptive scaling."""

from pathlib import Path
import time

from fastapi.testclient import TestClient
from starlette.requests import Request

from backend.admin_auth import ADMIN_SECURITY_HEADERS, LoginRateLimiter, client_ip_from_request
from backend.app_feed import MAX_UPLOAD_BYTES, AppFeedRepository
from backend.cell_towers import CellTowerPayload, _is_valid_cell_record
from backend.main import _EndpointRateLimiter, _read_rate_limiter, _write_rate_limiter, app, state
from backend.metro_observations import MetroObservationPayload, MetroObservationRepository
from backend.server_metrics import ServerMetricsCollector, _ReqSample
from backend.telemetry import TelemetryRepository


def test_cell_key_rejects_xss_and_invalid_characters() -> None:
    assert _is_valid_cell_record(
        CellTowerPayload("LTE:404-11-10-101", 28.6139, 77.2090, 150.0, 1, 1000, [])
    )
    assert _is_valid_cell_record(
        CellTowerPayload("NR:405-872-1234-99901", 28.6139, 77.2090, 150.0, 1, 1000, [])
    )
    for bad_key in (
        "LTE:');alert(1);//",
        "LTE:404-11-10-101<script>",
        'LTE:404-11-10-101"onclick="alert(1)',
        "LTE:invalid-key",
    ):
        assert not _is_valid_cell_record(
            CellTowerPayload(bad_key, 28.6139, 77.2090, 150.0, 1, 1000, [])
        )


def test_admin_security_headers_and_dashboard_escaping() -> None:
    csp = ADMIN_SECURITY_HEADERS.get("Content-Security-Policy", "")
    assert "frame-ancestors 'none'" in csp
    assert "script-src 'self'" in csp

    for html_path in (
        Path("backend/dashboard.html"),
        Path("backend/cell_towers_dashboard.html"),
        Path("backend/metro_locks_dashboard.html"),
    ):
        text = html_path.read_text(encoding="utf-8")
        assert ".replace(/'/g, '&#39;')" in text
        assert 'onclick="' not in text


def _make_request(peer_host: str, headers: list[tuple[bytes, bytes]]) -> Request:
    scope = {
        "type": "http",
        "method": "POST",
        "path": "/admin/telemetry/login",
        "headers": headers,
        "client": (peer_host, 54321),
        "scheme": "https",
        "server": ("example.com", 443),
    }
    return Request(scope)


def test_client_ip_ignores_spoofed_xff_from_untrusted_peer_and_limiter_is_bounded() -> None:
    untrusted = _make_request(
        "203.0.113.99",
        [(b"x-forwarded-for", b"1.2.3.4"), (b"x-real-ip", b"5.6.7.8")],
    )
    assert client_ip_from_request(untrusted) == "203.0.113.99"

    trusted = _make_request(
        "127.0.0.1",
        [(b"x-forwarded-for", b"1.2.3.4, 198.51.100.7")],
    )
    assert client_ip_from_request(trusted) == "198.51.100.7"

    limiter = LoginRateLimiter(max_fails=3, window_sec=60.0, max_tracked_ips=64)
    for i in range(120):
        limiter.record_failure(f"192.0.2.{i}")
    assert len(limiter._fails) <= 64


def test_metro_delay_reports_prune_old_entries(tmp_path: Path) -> None:
    repo = MetroObservationRepository(database_url="", sqlite_path=tmp_path / "metro_obs.db")
    try:
        old_ms = int(time.time() * 1000) - (48 * 60 * 60 * 1000)
        assert repo._sqlite_conn is not None
        repo._sqlite_conn.execute(
            """
            INSERT INTO metro_delay_reports (station_id, line_key, direction_headsign, delay_note, source, reported_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            ("50", "YELLOW", "SAMAYPUR BADLI", "Old delay", "manual", old_ms),
        )
        repo._sqlite_conn.commit()

        accepted, rejected = repo.record_observations(
            [MetroObservationPayload(station_id="50", line_key="YELLOW", delay_note="Fresh delay")],
            valid_station_ids={"50"},
        )
        assert accepted == 1 and rejected == 0

        remaining = repo._sqlite_conn.execute("SELECT delay_note FROM metro_delay_reports").fetchall()
        assert [r[0] for r in remaining] == ["Fresh delay"]
    finally:
        repo.close()


def test_ad_upload_rejects_oversized_file_and_app_feed_server_url_override(
    tmp_path: Path, monkeypatch
) -> None:
    telemetry_repo = TelemetryRepository(database_url="", sqlite_path=tmp_path / "tel.db")
    feed_repo = AppFeedRepository(
        database_url="",
        sqlite_path=tmp_path / "feed.db",
        ads_dir=tmp_path / "ads",
    )
    monkeypatch.setenv("ADMIN_DASHBOARD_KEY", "test-owner-secret")
    state.telemetry_repo = telemetry_repo
    state.app_feed_repo = feed_repo
    state.admin_dashboard_key = "test-owner-secret"
    _write_rate_limiter.clear()
    _read_rate_limiter.clear()

    try:
        client = TestClient(app)
        auth = {"Authorization": "Bearer test-owner-secret"}

        oversized = b"0" * (MAX_UPLOAD_BYTES + 1024)
        res = client.post(
            "/admin/ads",
            headers=auth,
            data={"slot": "home_top", "title": "Too Big", "target_url": "https://example.com"},
            files={"media": ("big.png", oversized, "image/png")},
        )
        assert res.status_code == 413

        bad_url = client.post(
            "/admin/app-config",
            headers=auth,
            json={"server_url": "http://insecure.example.com"},
        )
        assert bad_url.status_code == 400

        ok_url = client.post(
            "/admin/app-config",
            headers=auth,
            json={"server_url": "https://new-api.example.com/"},
        )
        assert ok_url.status_code == 200
        assert ok_url.json()["config"]["server_url"] == "https://new-api.example.com"

        feed = client.get("/api/app-feed?version_code=4")
        assert feed.status_code == 200
        assert feed.json()["server_url"] == "https://new-api.example.com"
    finally:
        telemetry_repo.close()
        feed_repo.close()


def test_adaptive_polling_and_cache_ttl_scale_with_load(tmp_path: Path, monkeypatch) -> None:
    collector = ServerMetricsCollector(tmp_path)
    monkeypatch.setattr(collector, "_quick_ram_pct", lambda: 40.0)
    assert collector.recommended_poll_ms() == 8_000
    assert collector.adaptive_cache_ttl_sec() == 0.0
    assert collector.adaptive_mode_label() == "normal"

    now = time.time()
    with collector._lock:
        for i in range(160):
            collector._req_samples.append(_ReqSample(ts=now, endpoint="/api/corridors", status_code=200, duration_ms=10.0))

    assert collector.recommended_poll_ms() == 12_000
    assert collector.adaptive_cache_ttl_sec() == 5.0
    assert collector.adaptive_mode_label() == "elevated"

    with collector._lock:
        for i in range(260):
            collector._req_samples.append(_ReqSample(ts=now, endpoint="/api/corridors", status_code=200, duration_ms=10.0))

    assert collector.recommended_poll_ms() == 16_000
    assert collector.adaptive_cache_ttl_sec() == 10.0
    assert collector.adaptive_mode_label() == "spike"


def test_endpoint_rate_limiter_enforces_limit_and_bounds_memory() -> None:
    rl = _EndpointRateLimiter(max_requests=3, window_sec=60.0, max_tracked_ips=10)
    assert rl.allow("10.0.0.1") is True
    assert rl.allow("10.0.0.1") is True
    assert rl.allow("10.0.0.1") is True
    assert rl.allow("10.0.0.1") is False

    for i in range(25):
        rl.allow(f"10.0.1.{i}")
    assert len(rl._buckets) <= 10


def test_metro_station_locks_recording_and_admin_endpoint(tmp_path: Path, monkeypatch) -> None:
    from backend.cell_towers import CellTowerRepository

    telemetry_repo = TelemetryRepository(database_url="", sqlite_path=tmp_path / "tel.db")
    obs_repo = MetroObservationRepository(database_url="", sqlite_path=tmp_path / "obs.db")
    cell_repo = CellTowerRepository(database_url="", sqlite_path=tmp_path / "cells.db")
    monkeypatch.setenv("ADMIN_DASHBOARD_KEY", "test-owner-secret")

    prev_tel, prev_obs, prev_cell, prev_key = (
        state.telemetry_repo,
        state.metro_obs_repo,
        state.cell_repo,
        state.admin_dashboard_key,
    )
    state.telemetry_repo = telemetry_repo
    state.metro_obs_repo = obs_repo
    state.cell_repo = cell_repo
    state.admin_dashboard_key = "test-owner-secret"
    _write_rate_limiter.clear()
    _read_rate_limiter.clear()

    try:
        accepted, rejected = obs_repo.record_observations(
            [
                MetroObservationPayload(
                    station_id="50",
                    station_name="Rajiv Chowk",
                    line_key="YELLOW",
                    direction_headsign="SAMAYPUR BADLI",
                    door_side="LEFT",
                    event_kind="approaching",
                    cell_keys=["LTE:405-872-169-2147856", "invalid<script>"],
                    source="audio_announcement",
                )
            ],
            valid_station_ids={"50"},
        )
        assert accepted == 1 and rejected == 0

        cell_repo.merge_observations(
            [
                CellTowerPayload(
                    key="LTE:405-872-169-2147856",
                    mean_lat=28.6329,
                    mean_lon=77.2196,
                    spread_radius_m=220.0,
                    sample_count=1,
                    last_seen_ms=int(time.time() * 1000),
                    stop_ids=["metro:50"],
                    source="audio_announcement",
                )
            ],
            valid_stop_ids={"metro:50"},
        )

        client = TestClient(app)
        auth = {"Authorization": "Bearer test-owner-secret"}

        page = client.get("/dashboard/metro-locks", headers=auth)
        assert page.status_code == 200
        assert "Metro Sound Engine" in page.text

        res = client.get("/admin/telemetry/metro-locks", headers=auth)
        assert res.status_code == 200
        body = res.json()
        assert body["total_audio_locks"] == 1
        assert body["unique_stations_locked"] == 1
        assert body["metro_cell_towers_count"] == 1
        assert body["audio_cell_towers_count"] == 1
        assert len(body["stations"]) == 1
        assert body["stations"][0]["station_name"] == "Rajiv Chowk"
        assert body["stations"][0]["door_votes_left"] == 1
        assert body["stations"][0]["cell_towers"][0]["key"] == "LTE:405-872-169-2147856"
        # Invalid cell key must have been sanitized out
        assert body["recent_events"][0]["cell_keys"] == ["LTE:405-872-169-2147856"]
    finally:
        state.telemetry_repo = prev_tel
        state.metro_obs_repo = prev_obs
        state.cell_repo = prev_cell
        state.admin_dashboard_key = prev_key
        telemetry_repo.close()
        obs_repo.close()
        cell_repo.close()
