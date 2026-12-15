from datetime import datetime, timedelta, timezone
from pathlib import Path
import tempfile

import pytest

from backend.app_feedback import AppFeedbackRepository, FeedbackRateLimitError
from backend.bus_alerts import BusAlertRepository, ScheduledAlertCreateIn
from tests.test_bus_alerts import _sample_index

IST = timezone(timedelta(hours=5, minutes=30))


def test_app_feedback_quota_and_admin_actions() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        repo = AppFeedbackRepository(sqlite_path=Path(tmp) / "fb.db")
        try:
            day1 = datetime(2026, 12, 15, 9, 0, tzinfo=IST)
            day2 = datetime(2026, 12, 16, 9, 0, tzinfo=IST)
            day3 = datetime(2026, 12, 17, 9, 0, tzinfo=IST)

            # 2 per day allowed
            _, q1 = repo.submit_feedback(
                user_id="user_12345678",
                name="Anand",
                email="anand@example.com",
                phone="",
                message="Please add dark mode map tiles.",
                now_ist=day1,
            )
            assert q1["daily_used"] == 1
            assert q1["monthly_used"] == 1

            _, q2 = repo.submit_feedback(
                user_id="user_12345678",
                name="Anand",
                email="",
                phone="9876543210",
                message="Add route 502 live frequency.",
                now_ist=day1,
            )
            assert q2["daily_used"] == 2
            assert q2["daily_remaining"] == 0

            # 3rd on same day fails
            with pytest.raises(FeedbackRateLimitError):
                repo.submit_feedback(
                    user_id="user_12345678",
                    name="Anand",
                    email="anand@example.com",
                    phone="",
                    message="Third today should fail.",
                    now_ist=day1,
                )

            # 2 more on day2 (total 4), 1 more on day3 (total 5)
            repo.submit_feedback(
                user_id="user_12345678", name="Anand", email="a@b.com", phone="", message="Three", now_ist=day2
            )
            repo.submit_feedback(
                user_id="user_12345678", name="Anand", email="a@b.com", phone="", message="Four", now_ist=day2
            )
            _, q5 = repo.submit_feedback(
                user_id="user_12345678", name="Anand", email="a@b.com", phone="", message="Five", now_ist=day3
            )
            assert q5["monthly_used"] == 5
            assert q5["monthly_remaining"] == 0

            # 6th in same month fails
            with pytest.raises(FeedbackRateLimitError):
                repo.submit_feedback(
                    user_id="user_12345678", name="Anand", email="a@b.com", phone="", message="Six", now_ist=day3
                )

            # Admin add, bookmark, status, filter, delete
            note = repo.add_admin_note(name="Admin", message="Review Metro timings", bookmarked=True, status="Planned")
            assert note["bookmarked"] is True
            assert note["status"] == "Planned"

            bookmarked = repo.list_feedback(filter_mode="bookmarked")
            assert len(bookmarked) == 1
            assert bookmarked[0]["id"] == note["id"]

            updated = repo.update_feedback(note["id"], bookmarked=False, status="Rewarded")
            assert updated is not None
            assert updated["bookmarked"] is False
            assert updated["status"] == "Rewarded"

            assert repo.delete_feedback(note["id"]) is True
        finally:
            repo.close()


def test_bus_alerts_dashboard_top_routes_and_timings() -> None:
    idx = _sample_index()
    with tempfile.TemporaryDirectory() as tmp:
        repo = BusAlertRepository(sqlite_path=Path(tmp) / "alerts.db")
        try:
            repo.upsert_push_token("user_a1111111", "tok_a_1234567890123456")
            repo.create_alert(
                ScheduledAlertCreateIn("user_a1111111", "R962", "s4", "TOMORROW", 8 * 60, 9 * 60, 2, False),
                idx,
            )
            repo.create_alert(
                ScheduledAlertCreateIn("user_b2222222", "R962", "s3", "ALL_WEEK", 8 * 60, 9 * 60, 2, True),
                idx,
            )
            stats = repo.get_dashboard_stats()
            assert stats["active_scheduled_alerts"] == 2
            assert stats["by_mode"]["TOMORROW"] == 1
            assert stats["by_mode"]["ALL_WEEK"] == 1
            assert stats["top_routes"][0] == {"label": "962 · Target Stop 4", "count": 2}
            assert stats["top_timings"][0] == {"label": "08:00–09:00", "count": 2}
        finally:
            repo.close()
