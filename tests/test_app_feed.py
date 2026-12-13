"""Tests for app announcements, auto-resized ad banners, live advertise text, and public/admin endpoints."""

import io
from pathlib import Path
import time

from fastapi.testclient import TestClient
from PIL import Image

from backend.app_feed import (
    DEFAULT_ADVERTISE_TEXT,
    AnnouncementCreateIn,
    AppFeedRepository,
)
from backend.main import app, state
from backend.telemetry import TelemetryRepository


def _make_png_bytes(width: int = 800, height: int = 400, color: tuple[int, int, int] = (20, 120, 90)) -> bytes:
    buf = io.BytesIO()
    img = Image.new("RGB", (width, height), color)
    img.save(buf, format="PNG")
    return buf.getvalue()


def _make_animated_gif_bytes(width: int = 640, height: int = 320) -> bytes:
    buf = io.BytesIO()
    f1 = Image.new("RGB", (width, height), (220, 50, 50))
    f2 = Image.new("RGB", (width, height), (40, 140, 220))
    f1.save(buf, format="GIF", save_all=True, append_images=[f2], duration=[80, 80], loop=0)
    return buf.getvalue()


def test_app_feed_resize_gif_and_single_active_ad_per_slot(tmp_path: Path) -> None:
    repo = AppFeedRepository(
        database_url="",
        sqlite_path=tmp_path / "app_feed.db",
        ads_dir=tmp_path / "ads",
    )
    try:
        cfg = repo.get_config()
        assert cfg["advertise_text"] == DEFAULT_ADVERTISE_TEXT
        assert cfg["min_supported_version_code"] == 0

        # Update config live
        updated = repo.update_config(
            advertise_text="Contact mahalaxmiagencydelhi@gmail.com anytime",
            min_supported_version_code=4,
        )
        assert updated["advertise_text"] == "Contact mahalaxmiagencydelhi@gmail.com anytime"
        assert updated["min_supported_version_code"] == 4

        # First home_top static PNG auto-resized to 1080x540
        ad1, adjusted1 = repo.create_ad_banner(
            slot="home_top",
            title="Promo 1",
            target_url="https://example.com/1",
            raw_media_bytes=_make_png_bytes(800, 200),
        )
        assert ad1["width_px"] == 1080
        assert ad1["height_px"] == 540
        assert ad1["is_gif"] is False
        assert adjusted1 is True

        with Image.open(tmp_path / "ads" / ad1["media_filename"]) as saved1:
            assert saved1.size == (1080, 540)

        # Second home_top animated GIF auto-resized to 1080x540; replaces first active slot
        ad2, _ = repo.create_ad_banner(
            slot="home_top",
            title="Promo 2 GIF",
            target_url="market://details?id=com.example.app",
            raw_media_bytes=_make_animated_gif_bytes(640, 320),
        )
        assert ad2["is_gif"] is True
        with Image.open(tmp_path / "ads" / ad2["media_filename"]) as saved2:
            assert saved2.size == (1080, 540)
            assert getattr(saved2, "is_animated", False) is True

        # Global bottom static PNG auto-resized to 1080x150
        ad_bot, _ = repo.create_ad_banner(
            slot="global_bottom",
            title="Bottom Strip",
            target_url="https://example.com/bottom",
            raw_media_bytes=_make_png_bytes(1080, 150),
        )
        assert ad_bot["width_px"] == 1080
        assert ad_bot["height_px"] == 150

        feed = repo.get_public_feed(version_code=4)
        assert feed["ads"]["home_top"]["id"] == ad2["id"]
        assert feed["ads"]["global_bottom"]["id"] == ad_bot["id"]
        assert len([a for a in repo.list_ads() if a["slot"] == "home_top" and a["is_active"]]) == 1

        # Record events
        assert repo.record_ad_event(ad2["id"], "impression") is True
        assert repo.record_ad_event(ad2["id"], "click") is True
        refreshed = next(a for a in repo.list_ads() if a["id"] == ad2["id"])
        assert refreshed["impressions"] == 1
        assert refreshed["clicks"] == 1
    finally:
        repo.close()


def test_app_feed_announcements_schedule_and_http_routes(tmp_path: Path, monkeypatch) -> None:
    telemetry_repo = TelemetryRepository(database_url="", sqlite_path=tmp_path / "telemetry.db")
    feed_repo = AppFeedRepository(
        database_url="",
        sqlite_path=tmp_path / "app_feed.db",
        ads_dir=tmp_path / "ads",
    )
    monkeypatch.setenv("ADMIN_DASHBOARD_KEY", "secret-admin-key")
    state.telemetry_repo = telemetry_repo
    state.app_feed_repo = feed_repo
    state.admin_dashboard_key = "secret-admin-key"

    try:
        client = TestClient(app)

        # Create active announcement via admin endpoint
        auth_headers = {"Authorization": "Bearer secret-admin-key"}
        res = client.post(
            "/admin/announcements",
            headers=auth_headers,
            json={
                "title": "Metro Phase 4 Live",
                "message": "Check updated interchange routes now.",
                "severity": "info",
                "action_label": "Open Metro",
                "action_route": "METRO_MAP",
            },
        )
        assert res.status_code == 200
        ann_id = res.json()["announcement"]["id"]

        # Create future announcement (should not show in public feed yet)
        now_ms = int(time.time() * 1000)
        feed_repo.create_announcement(
            AnnouncementCreateIn(
                title="Future Notice",
                message="Not yet",
                starts_at_ms=now_ms + 3_600_000,
                ends_at_ms=now_ms + 7_200_000,
            )
        )

        # Upload ad via multipart endpoint
        upload_res = client.post(
            "/admin/ads",
            headers=auth_headers,
            data={
                "slot": "home_top",
                "title": "Launch Ad",
                "target_url": "https://example.org/offer",
                "starts_at_ms": "0",
                "ends_at_ms": "0",
                "is_active": "true",
            },
            files={"media": ("banner.png", _make_png_bytes(1080, 540), "image/png")},
        )
        assert upload_res.status_code == 200
        ad_payload = upload_res.json()["ad"]

        # Public feed returns active announcement, active ad, and default advertise text
        pub = client.get("/api/app-feed?version_code=4")
        assert pub.status_code == 200
        data = pub.json()
        assert data["advertise_text"] == DEFAULT_ADVERTISE_TEXT
        assert len(data["announcements"]) == 1
        assert data["announcements"][0]["id"] == ann_id
        assert data["ads"]["home_top"]["id"] == ad_payload["id"]

        # Fetch media file
        media_res = client.get(ad_payload["media_url"])
        assert media_res.status_code == 200
        assert media_res.headers["content-type"].startswith("image/")

        # Track click event publicly
        ev_res = client.post("/api/app-feed/ad-event", json={"ad_id": ad_payload["id"], "event_type": "click"})
        assert ev_res.status_code == 200

        # Upload bottom bar ad via multipart endpoint and verify both slots live
        bottom_res = client.post(
            "/admin/ads",
            headers=auth_headers,
            data={
                "slot": "global_bottom",
                "title": "Bottom Promo",
                "target_url": "https://example.org/bottom",
                "starts_at_ms": "0",
                "ends_at_ms": "0",
                "is_active": "true",
            },
            files={"media": ("bottom.png", _make_png_bytes(1080, 150), "image/png")},
        )
        assert bottom_res.status_code == 200
        bottom_payload = bottom_res.json()["ad"]
        assert bottom_payload["width_px"] == 1080
        assert bottom_payload["height_px"] == 150

        # Empty title returns clean 400 detail instead of 422
        bad_res = client.post(
            "/admin/ads",
            headers=auth_headers,
            data={"slot": "home_top", "title": "", "target_url": "https://example.org"},
            files={"media": ("banner.png", _make_png_bytes(1080, 540), "image/png")},
        )
        assert bad_res.status_code == 400
        assert "title" in bad_res.json()["detail"].lower()

        # Simulate container disk wipe: media file deleted from ads_dir is restored from DB bytes
        disk_file = tmp_path / "ads" / bottom_payload["media_filename"]
        assert disk_file.is_file()
        disk_file.unlink()
        assert not disk_file.is_file()
        pub2 = client.get("/api/app-feed?version_code=4")
        assert pub2.status_code == 200
        assert pub2.json()["ads"]["global_bottom"]["id"] == bottom_payload["id"]
        assert disk_file.is_file()

        # Dashboard HTML exposes separate upload sections for banner and bottom bar
        dash_res = client.get("/dashboard", headers=auth_headers)
        assert dash_res.status_code == 200
        assert 'id="adHomeFile"' in dash_res.text
        assert 'id="adBottomFile"' in dash_res.text
        assert "Home Top Banner Ad" in dash_res.text
        assert "Other Screens Bottom Bar Ad" in dash_res.text

        # Toggle announcement off
        tog_res = client.post(
            f"/admin/announcements/{ann_id}/toggle",
            headers=auth_headers,
            json={"is_active": False},
        )
        assert tog_res.status_code == 200
        assert len(client.get("/api/app-feed").json()["announcements"]) == 0
    finally:
        telemetry_repo.close()
        feed_repo.close()
        state.telemetry_repo = None
        state.app_feed_repo = None


def test_app_feed_pg_reconnect_on_dropped_connection(tmp_path: Path, monkeypatch) -> None:
    import psycopg

    repo = AppFeedRepository(
        database_url="",
        sqlite_path=tmp_path / "app_feed.db",
        ads_dir=tmp_path / "ads",
    )
    try:
        class FakeConn:
            def __init__(self, fail_once: bool) -> None:
                self.closed = False
                self.fail_once = fail_once

            def cursor(self):
                raise AssertionError("cursor() should not be called directly here")

            def close(self) -> None:
                self.closed = True

        stale_conn = FakeConn(fail_once=True)
        fresh_conn = FakeConn(fail_once=False)
        connect_calls = 0

        def fake_connect(dsn: str, autocommit: bool = True):
            nonlocal connect_calls
            connect_calls += 1
            return fresh_conn

        monkeypatch.setattr(psycopg, "connect", fake_connect)
        repo._pg_conn = stale_conn

        def _op(conn):
            if conn.fail_once:
                raise psycopg.OperationalError("server closed the connection unexpectedly")
            return "ok"

        assert repo._run_pg(_op) == "ok"
        assert stale_conn.closed is True
        assert connect_calls == 1
        assert repo._pg_conn is fresh_conn
    finally:
        repo.close()
