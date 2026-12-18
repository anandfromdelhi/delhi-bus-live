"""Tests for scheduled bus arrival push alerts, limits, and real-time matcher."""

from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

from fastapi.testclient import TestClient

from backend.bus_alerts import BusAlertRepository, ScheduledAlertCreateIn
from backend.gtfs_index import GtfsIndex, RouteInfo, RoutePattern, StopInfo
from backend.main import app, state
from backend.realtime import LiveVehicle

_IST = ZoneInfo("Asia/Kolkata")


def _sample_index() -> GtfsIndex:
    stops = {
        "s1": StopInfo("s1", "S1", "Stop 1", 28.600, 77.200),
        "s2": StopInfo("s2", "S2", "Stop 2", 28.605, 77.200),
        "s3": StopInfo("s3", "S3", "Stop 3", 28.610, 77.200),
        "s4": StopInfo("s4", "S4", "Stop 4", 28.615, 77.200),
    }
    routes = {
        "R962": RouteInfo("R962", "DTC", "962", "962", "", "Target Stop 4"),
    }
    pat = RoutePattern(
        route_id="R962",
        shape_id="SH1",
        stop_ids=("s1", "s2", "s3", "s4"),
        stop_dists_m=(0.0, 500.0, 1000.0, 1500.0),
        stop_index={"s1": 0, "s2": 1, "s3": 2, "s4": 3},
    )
    return GtfsIndex(
        stops=stops,
        routes=routes,
        shapes={},
        patterns={"R962": pat},
        stop_to_routes={"s1": [("R962", 0)], "s2": [("R962", 1)], "s3": [("R962", 2)], "s4": [("R962", 3)]},
        pattern_by_route_shape={("R962", "SH1"): pat},
        route_variants={"R962": [pat]},
    )


def test_bus_alert_validation_limit_and_matching(tmp_path: Path) -> None:
    idx = _sample_index()
    repo = BusAlertRepository(database_url="", sqlite_path=tmp_path / "alerts.db")
    try:
        repo.upsert_push_token("user-uuid-1234", "fcm-token-abcdef1234567890")
        now_mon = datetime(2026, 12, 14, 21, 0, tzinfo=_IST)  # Monday

        # Reject window > 60 min
        try:
            repo.create_alert(
                ScheduledAlertCreateIn("user-uuid-1234", "R962", "s4", "TOMORROW", 480, 541, 2, False),
                idx,
                now_ist=now_mon,
            )
            assert False, "Expected ValueError for > 60 min window"
        except ValueError:
            pass

        a1 = repo.create_alert(
            ScheduledAlertCreateIn("user-uuid-1234", "R962", "s4", "TOMORROW", 480, 540, 2, False),
            idx,
            now_ist=now_mon,
        )
        assert a1["one_shot_date"] == "2026-12-15"

        repo.create_alert(
            ScheduledAlertCreateIn("user-uuid-1234", "R962", "s3", "WEEKDAYS", 500, 530, 1, True),
            idx,
            now_ist=now_mon,
        )

        # Max 10 active alerts per device
        for extra_idx in range(8):
            repo.create_alert(
                ScheduledAlertCreateIn(
                    "user-uuid-1234",
                    "R962",
                    "s4",
                    "ALL_WEEK",
                    600 + extra_idx * 10,
                    630 + extra_idx * 10,
                    1,
                    False,
                ),
                idx,
                now_ist=now_mon,
            )

        try:
            repo.create_alert(
                ScheduledAlertCreateIn("user-uuid-1234", "R962", "s2", "ALL_WEEK", 700, 730, 1, False),
                idx,
                now_ist=now_mon,
            )
            assert False, "Expected ValueError for > 10 active alerts"
        except ValueError as exc:
            assert "Maximum 10" in str(exc)

        # Evaluate on Tuesday 08:25 IST (505 min) with bus at s2 (dist 500m -> 2 stops from s4, 1 stop from s3)
        tue_0825 = datetime(2026, 12, 15, 8, 25, tzinfo=_IST)
        lv1 = LiveVehicle("DL1PC1001", "R962", "T1", 28.605, 77.200, 1000, 5, 500.0, 5.0, 6.0, False, "SH1")
        jobs = repo.evaluate_matches_for_snapshot(idx, {"R962": [lv1]}, now_ist=tue_0825)
        assert len(jobs) == 2
        assert {j.alert_id for j in jobs} == {1, 2}

        # Same vehicle should not re-trigger
        jobs_dup = repo.evaluate_matches_for_snapshot(idx, {"R962": [lv1]}, now_ist=tue_0825)
        assert jobs_dup == []

        # Alert #2 had stop_after_first=True -> dismissed for today; Alert #1 repeats after cooldown on a new bus
        tue_0831 = datetime(2026, 12, 15, 8, 31, tzinfo=_IST)
        lv2 = LiveVehicle("DL1PC1002", "R962", "T2", 28.605, 77.200, 1300, 5, 500.0, 5.0, 6.0, False, "SH1")
        jobs2 = repo.evaluate_matches_for_snapshot(idx, {"R962": [lv2]}, now_ist=tue_0831)
        assert len(jobs2) == 1
        assert jobs2[0].alert_id == 1

        # Dismiss Alert #1 for today -> silent for next bus
        assert repo.dismiss_for_today(1, "user-uuid-1234", today_str="2026-12-15")
        tue_0836 = datetime(2026, 12, 15, 8, 36, tzinfo=_IST)
        lv3 = LiveVehicle("DL1PC1003", "R962", "T3", 28.605, 77.200, 1600, 5, 500.0, 5.0, 6.0, False, "SH1")
        assert repo.evaluate_matches_for_snapshot(idx, {"R962": [lv3]}, now_ist=tue_0836) == []
    finally:
        repo.close()


def test_bus_alerts_http_endpoints(tmp_path: Path) -> None:
    import asyncio
    from types import SimpleNamespace

    idx = _sample_index()
    repo = BusAlertRepository(database_url="", sqlite_path=tmp_path / "alerts_http.db")
    prev_idx, prev_tracker, prev_repo, prev_ready = state.index, state.tracker, state.bus_alert_repo, state.ready_event
    ready = asyncio.Event()
    ready.set()
    state.index = idx
    state.tracker = SimpleNamespace(vehicles_by_route={})
    state.bus_alert_repo = repo
    state.ready_event = ready

    try:
        client = TestClient(app)
        tok = client.post("/api/push-token", json={"user_id": "user-http-1234", "fcm_token": "tok-1234567890abcdef"})
        assert tok.status_code == 200

        cr = client.post(
            "/api/bus-alerts",
            json={
                "user_id": "user-http-1234",
                "route_id": "R962",
                "stop_id": "s4",
                "schedule_mode": "WEEKDAYS",
                "window_start_min": 480,
                "window_end_min": 540,
                "stops_before": 2,
                "stop_after_first": False,
            },
        )
        assert cr.status_code == 200
        aid = cr.json()["alert"]["id"]

        lst = client.get("/api/bus-alerts?user_id=user-http-1234")
        assert lst.status_code == 200
        assert len(lst.json()["alerts"]) == 1
        assert lst.json()["max_active"] == 10

        dis = client.post(f"/api/bus-alerts/{aid}/dismiss-today", json={"user_id": "user-http-1234"})
        assert dis.status_code == 200

        dl = client.delete(f"/api/bus-alerts/{aid}?user_id=user-http-1234")
        assert dl.status_code == 200
        assert client.get("/api/bus-alerts?user_id=user-http-1234").json()["alerts"] == []
    finally:
        state.index = prev_idx
        state.tracker = prev_tracker
        state.bus_alert_repo = prev_repo
        state.ready_event = prev_ready
        repo.close()


def test_weekdays_includes_saturday_excludes_sunday(tmp_path: Path) -> None:
    from backend.bus_alerts import compute_days_mask

    mask, one_shot = compute_days_mask("WEEKDAYS")
    assert mask == 0b0111111
    assert one_shot == ""

    idx = _sample_index()
    repo = BusAlertRepository(database_url="", sqlite_path=tmp_path / "alerts_sat.db")
    try:
        repo.upsert_push_token("user-sat-1234", "fcm-token-sat-123456")
        repo.create_alert(
            ScheduledAlertCreateIn("user-sat-1234", "R962", "s4", "WEEKDAYS", 480, 540, 2, False),
            idx,
        )
        # 2026-12-19 is Saturday, 2026-12-20 is Sunday
        sat_0830 = datetime(2026, 12, 19, 8, 30, tzinfo=_IST)
        sun_0830 = datetime(2026, 12, 20, 8, 30, tzinfo=_IST)
        lv = LiveVehicle("DL1PC2001", "R962", "T1", 28.605, 77.200, 1400, 5, 500.0, 5.0, 6.0, False, "SH1")

        sat_jobs = repo.evaluate_matches_for_snapshot(idx, {"R962": [lv]}, now_ist=sat_0830)
        assert len(sat_jobs) == 1
        sun_jobs = repo.evaluate_matches_for_snapshot(idx, {"R962": [lv]}, now_ist=sun_0830)
        assert sun_jobs == []
    finally:
        repo.close()
