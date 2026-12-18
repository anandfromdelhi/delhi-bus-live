"""Scheduled bus arrival alerts storage, in-memory matcher, and push-token store (PostgreSQL + SQLite)."""

from __future__ import annotations

from bisect import bisect_right
from dataclasses import dataclass
from datetime import datetime, timedelta
import logging
from pathlib import Path
import sqlite3
import threading
import time
from typing import Any, Callable
from zoneinfo import ZoneInfo

from backend.gtfs_index import GtfsIndex
from backend.realtime import LiveVehicle

logger = logging.getLogger(__name__)

_IST = ZoneInfo("Asia/Kolkata")
MAX_ACTIVE_ALERTS_PER_USER = 10
MAX_WINDOW_MINUTES = 60
MIN_STOPS_BEFORE = 1
MAX_STOPS_BEFORE = 5
ALERT_COOLDOWN_MS = 4 * 60 * 1000  # 4 min cooldown per alert so bunched buses don't double-ring
VALID_SCHEDULE_MODES = ("TOMORROW", "WEEKDAYS", "ALL_WEEK")


def compute_days_mask(schedule_mode: str, now_ist: datetime | None = None) -> tuple[int, str]:
    """Return (days_mask, one_shot_date_ist) for a schedule mode."""
    mode = (schedule_mode or "").strip().upper()
    if mode == "WEEKDAYS":
        return 0b0111111, ""  # Mon..Sat (bits 0..5)
    if mode == "ALL_WEEK":
        return 0b1111111, ""  # Mon..Sun (bits 0..6)
    if mode == "TOMORROW":
        ref = now_ist or datetime.now(tz=_IST)
        tomorrow = ref + timedelta(days=1)
        return (1 << tomorrow.weekday()), tomorrow.strftime("%Y-%m-%d")
    raise ValueError(f"Unsupported schedule_mode: {schedule_mode}")


@dataclass(frozen=True)
class ScheduledAlertCreateIn:
    user_id: str
    route_id: str
    stop_id: str
    schedule_mode: str
    window_start_min: int
    window_end_min: int
    stops_before: int = 2
    stop_after_first: bool = False


@dataclass(frozen=True)
class AlertDispatchJob:
    alert_id: int
    user_id: str
    fcm_token: str
    route_id: str
    route_number: str
    stop_id: str
    stop_name: str
    vehicle_id: str
    stops_away: int
    eta_minutes: int
    near_stop_name: str
    stop_after_first: bool
    schedule_mode: str
    service_date_ist: str


@dataclass
class _CachedAlert:
    id: int
    user_id: str
    route_id: str
    route_number: str
    headsign: str
    stop_id: str
    stop_name: str
    stop_sequence: int
    schedule_mode: str
    days_mask: int
    one_shot_date: str
    window_start_min: int
    window_end_min: int
    stops_before: int
    stop_after_first: bool
    dismissed_date: str
    is_active: bool


class BusAlertRepository:
    """Thread-safe repository and in-memory matcher for scheduled bus arrival alerts."""

    def __init__(self, database_url: str = "", sqlite_path: Path | None = None) -> None:
        self._database_url = database_url.strip()
        self._is_postgres = self._database_url.startswith(("postgres://", "postgresql://"))
        self._sqlite_path = sqlite_path or Path("data/bus_alerts.db")
        self._lock = threading.Lock()
        self._pg_conn = None
        self._sqlite_conn: sqlite3.Connection | None = None

        self._alerts_by_route: dict[str, list[_CachedAlert]] = {}
        self._tokens_by_user: dict[str, str] = {}
        self._dispatched_keys: set[tuple[int, str, str]] = set()
        self._last_alert_ms: dict[int, int] = {}
        self._sent_today_date: str = ""
        self._sent_today_count: int = 0

        self._init_storage()
        self.refresh_cache()

    @property
    def backend_name(self) -> str:
        return "postgres" if self._is_postgres else "sqlite"

    def _pg_dsn(self) -> str:
        dsn = self._database_url
        if dsn.startswith("postgres://"):
            return "postgresql://" + dsn[len("postgres://") :]
        return dsn

    def _init_storage(self) -> None:
        if self._is_postgres:
            try:
                import psycopg

                self._pg_conn = psycopg.connect(self._pg_dsn(), autocommit=True)
                with self._pg_conn.cursor() as cur:
                    cur.execute(
                        """
                        CREATE TABLE IF NOT EXISTS push_tokens (
                            user_id TEXT PRIMARY KEY,
                            fcm_token TEXT NOT NULL,
                            updated_at BIGINT NOT NULL
                        )
                        """
                    )
                    cur.execute(
                        """
                        CREATE TABLE IF NOT EXISTS scheduled_bus_alerts (
                            id BIGSERIAL PRIMARY KEY,
                            user_id TEXT NOT NULL,
                            route_id TEXT NOT NULL,
                            route_number TEXT NOT NULL DEFAULT '',
                            headsign TEXT NOT NULL DEFAULT '',
                            stop_id TEXT NOT NULL,
                            stop_name TEXT NOT NULL DEFAULT '',
                            stop_sequence INTEGER NOT NULL,
                            schedule_mode TEXT NOT NULL,
                            days_mask INTEGER NOT NULL,
                            one_shot_date TEXT NOT NULL DEFAULT '',
                            window_start_min INTEGER NOT NULL,
                            window_end_min INTEGER NOT NULL,
                            stops_before INTEGER NOT NULL DEFAULT 2,
                            stop_after_first BOOLEAN NOT NULL DEFAULT FALSE,
                            dismissed_date TEXT NOT NULL DEFAULT '',
                            is_active BOOLEAN NOT NULL DEFAULT TRUE,
                            created_at BIGINT NOT NULL,
                            updated_at BIGINT NOT NULL
                        )
                        """
                    )
                    cur.execute(
                        "CREATE INDEX IF NOT EXISTS idx_bus_alerts_user ON scheduled_bus_alerts(user_id)"
                    )
                    cur.execute(
                        "CREATE INDEX IF NOT EXISTS idx_bus_alerts_active_route ON scheduled_bus_alerts(is_active, route_id)"
                    )
                    cur.execute(
                        "UPDATE scheduled_bus_alerts SET days_mask = 63 WHERE schedule_mode = 'WEEKDAYS' AND days_mask = 31"
                    )
                logger.info("BusAlertRepository connected to external PostgreSQL database.")
                return
            except Exception as exc:
                logger.exception(
                    "Failed to connect BusAlertRepository to PostgreSQL (%s); falling back to SQLite.",
                    exc,
                )
                self._is_postgres = False
                self._pg_conn = None

        self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
        self._sqlite_conn = sqlite3.connect(str(self._sqlite_path), check_same_thread=False)
        self._sqlite_conn.execute("PRAGMA journal_mode=WAL")
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS push_tokens (
                user_id TEXT PRIMARY KEY,
                fcm_token TEXT NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """
        )
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS scheduled_bus_alerts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id TEXT NOT NULL,
                route_id TEXT NOT NULL,
                route_number TEXT NOT NULL DEFAULT '',
                headsign TEXT NOT NULL DEFAULT '',
                stop_id TEXT NOT NULL,
                stop_name TEXT NOT NULL DEFAULT '',
                stop_sequence INTEGER NOT NULL,
                schedule_mode TEXT NOT NULL,
                days_mask INTEGER NOT NULL,
                one_shot_date TEXT NOT NULL DEFAULT '',
                window_start_min INTEGER NOT NULL,
                window_end_min INTEGER NOT NULL,
                stops_before INTEGER NOT NULL DEFAULT 2,
                stop_after_first INTEGER NOT NULL DEFAULT 0,
                dismissed_date TEXT NOT NULL DEFAULT '',
                is_active INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """
        )
        self._sqlite_conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_bus_alerts_user ON scheduled_bus_alerts(user_id)"
        )
        self._sqlite_conn.execute(
            "UPDATE scheduled_bus_alerts SET days_mask = 63 WHERE schedule_mode = 'WEEKDAYS' AND days_mask = 31"
        )
        self._sqlite_conn.commit()
        logger.info("BusAlertRepository using local SQLite at %s", self._sqlite_path)

    def _ensure_pg_conn(self) -> None:
        if not self._is_postgres:
            return
        if self._pg_conn is None or self._pg_conn.closed:
            import psycopg

            self._pg_conn = psycopg.connect(self._pg_dsn(), autocommit=True)

    def _run_pg(self, fn: Callable[[Any], Any]) -> Any:
        import psycopg

        for attempt in range(2):
            self._ensure_pg_conn()
            assert self._pg_conn is not None
            try:
                return fn(self._pg_conn)
            except (psycopg.OperationalError, psycopg.InterfaceError):
                try:
                    if self._pg_conn is not None:
                        self._pg_conn.close()
                except Exception:
                    pass
                self._pg_conn = None
                if attempt == 1:
                    raise

    def upsert_push_token(self, user_id: str, fcm_token: str) -> None:
        uid = user_id.strip()
        tok = fcm_token.strip()
        if len(uid) < 8 or len(tok) < 16:
            raise ValueError("Invalid user_id or fcm_token")
        now_ms = int(time.time() * 1000)

        with self._lock:
            if self._is_postgres:
                def _write(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            INSERT INTO push_tokens (user_id, fcm_token, updated_at)
                            VALUES (%s, %s, %s)
                            ON CONFLICT (user_id) DO UPDATE SET
                                fcm_token = EXCLUDED.fcm_token,
                                updated_at = EXCLUDED.updated_at
                            """,
                            (uid, tok, now_ms),
                        )

                self._run_pg(_write)
            else:
                assert self._sqlite_conn is not None
                self._sqlite_conn.execute(
                    """
                    INSERT INTO push_tokens (user_id, fcm_token, updated_at)
                    VALUES (?, ?, ?)
                    ON CONFLICT(user_id) DO UPDATE SET
                        fcm_token = excluded.fcm_token,
                        updated_at = excluded.updated_at
                    """,
                    (uid, tok, now_ms),
                )
                self._sqlite_conn.commit()
            self._tokens_by_user[uid] = tok

    def deactivate_token(self, fcm_token: str) -> None:
        """Remove an unregistered FCM token and pause its alerts."""
        tok = fcm_token.strip()
        if not tok:
            return
        with self._lock:
            dead_users = [uid for uid, t in self._tokens_by_user.items() if t == tok]
            for uid in dead_users:
                self._tokens_by_user.pop(uid, None)
            if self._is_postgres:
                def _clean(conn: Any) -> None:
                    with conn.transaction(), conn.cursor() as cur:
                        cur.execute("DELETE FROM push_tokens WHERE fcm_token = %s", (tok,))
                        if dead_users:
                            cur.execute(
                                "UPDATE scheduled_bus_alerts SET is_active = FALSE WHERE user_id = ANY(%s)",
                                (dead_users,),
                            )

                self._run_pg(_clean)
            else:
                assert self._sqlite_conn is not None
                self._sqlite_conn.execute("DELETE FROM push_tokens WHERE fcm_token = ?", (tok,))
                if dead_users:
                    ph = ",".join("?" for _ in dead_users)
                    self._sqlite_conn.execute(
                        f"UPDATE scheduled_bus_alerts SET is_active = 0 WHERE user_id IN ({ph})",
                        tuple(dead_users),
                    )
                self._sqlite_conn.commit()
        self.refresh_cache()

    def create_alert(
        self,
        data: ScheduledAlertCreateIn,
        index: GtfsIndex,
        now_ist: datetime | None = None,
    ) -> dict[str, Any]:
        uid = data.user_id.strip()
        rid = data.route_id.strip()
        sid = data.stop_id.strip()
        mode = data.schedule_mode.strip().upper()

        if len(uid) < 8:
            raise ValueError("Invalid user_id")
        if mode not in VALID_SCHEDULE_MODES:
            raise ValueError("schedule_mode must be TOMORROW, WEEKDAYS, or ALL_WEEK")
        if not (0 <= data.window_start_min < data.window_end_min <= 1439):
            raise ValueError("Time window must be within a single day (00:00–23:59)")
        if (data.window_end_min - data.window_start_min) > MAX_WINDOW_MINUTES:
            raise ValueError("Time window cannot exceed 1 hour (60 minutes)")
        if not (MIN_STOPS_BEFORE <= data.stops_before <= MAX_STOPS_BEFORE):
            raise ValueError("stops_before must be between 1 and 5")

        route_info = index.routes.get(rid)
        pattern = index.patterns.get(rid)
        stop_info = index.stops.get(sid)
        if route_info is None or pattern is None or stop_info is None:
            raise ValueError("Selected bus route or stop was not found")
        if sid not in pattern.stop_ids:
            raise ValueError("Selected stop is not on this bus route direction")

        stop_seq = pattern.stop_ids.index(sid) + 1
        last_stop = index.stops.get(pattern.stop_ids[-1]) if pattern.stop_ids else None
        headsign = route_info.headsign or (last_stop.name if last_stop else "")
        days_mask, one_shot_date = compute_days_mask(mode, now_ist=now_ist)
        now_ms = int(time.time() * 1000)

        with self._lock:
            active_cnt = self._count_active_for_user_locked(uid)
            if active_cnt >= MAX_ACTIVE_ALERTS_PER_USER:
                raise ValueError(
                    f"Maximum {MAX_ACTIVE_ALERTS_PER_USER} active bus alerts allowed per device. Delete or pause one first."
                )

            if self._is_postgres:
                def _insert(conn: Any) -> int:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            INSERT INTO scheduled_bus_alerts (
                                user_id, route_id, route_number, headsign,
                                stop_id, stop_name, stop_sequence,
                                schedule_mode, days_mask, one_shot_date,
                                window_start_min, window_end_min, stops_before,
                                stop_after_first, dismissed_date, is_active,
                                created_at, updated_at
                            )
                            VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, '', TRUE, %s, %s)
                            RETURNING id
                            """,
                            (
                                uid, rid, route_info.display_number, headsign,
                                sid, stop_info.name, stop_seq,
                                mode, days_mask, one_shot_date,
                                data.window_start_min, data.window_end_min, data.stops_before,
                                bool(data.stop_after_first), now_ms, now_ms,
                            ),
                        )
                        return int(cur.fetchone()[0])

                new_id = self._run_pg(_insert)
            else:
                assert self._sqlite_conn is not None
                cur = self._sqlite_conn.execute(
                    """
                    INSERT INTO scheduled_bus_alerts (
                        user_id, route_id, route_number, headsign,
                        stop_id, stop_name, stop_sequence,
                        schedule_mode, days_mask, one_shot_date,
                        window_start_min, window_end_min, stops_before,
                        stop_after_first, dismissed_date, is_active,
                        created_at, updated_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '', 1, ?, ?)
                    """,
                    (
                        uid, rid, route_info.display_number, headsign,
                        sid, stop_info.name, stop_seq,
                        mode, days_mask, one_shot_date,
                        data.window_start_min, data.window_end_min, data.stops_before,
                        1 if data.stop_after_first else 0, now_ms, now_ms,
                    ),
                )
                self._sqlite_conn.commit()
                new_id = int(cur.lastrowid)

        self.refresh_cache()
        alerts = self.list_user_alerts(uid)
        for al in alerts:
            if al["id"] == new_id:
                return al
        return {"id": new_id}

    def _count_active_for_user_locked(self, user_id: str) -> int:
        if self._is_postgres:
            def _cnt(conn: Any) -> int:
                with conn.cursor() as cur:
                    cur.execute(
                        "SELECT COUNT(*) FROM scheduled_bus_alerts WHERE user_id = %s AND is_active = TRUE",
                        (user_id,),
                    )
                    return int(cur.fetchone()[0] or 0)

            return self._run_pg(_cnt)
        assert self._sqlite_conn is not None
        row = self._sqlite_conn.execute(
            "SELECT COUNT(*) FROM scheduled_bus_alerts WHERE user_id = ? AND is_active = 1",
            (user_id,),
        ).fetchone()
        return int(row[0] or 0)

    def list_user_alerts(self, user_id: str) -> list[dict[str, Any]]:
        uid = user_id.strip()
        if not uid:
            return []
        with self._lock:
            if self._is_postgres:
                def _fetch(conn: Any) -> list[Any]:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            SELECT id, user_id, route_id, route_number, headsign,
                                   stop_id, stop_name, stop_sequence,
                                   schedule_mode, days_mask, one_shot_date,
                                   window_start_min, window_end_min, stops_before,
                                   stop_after_first, dismissed_date, is_active,
                                   created_at, updated_at
                            FROM scheduled_bus_alerts
                            WHERE user_id = %s
                            ORDER BY created_at DESC, id DESC
                            """,
                            (uid,),
                        )
                        return cur.fetchall()

                rows = self._run_pg(_fetch)
            else:
                assert self._sqlite_conn is not None
                rows = self._sqlite_conn.execute(
                    """
                    SELECT id, user_id, route_id, route_number, headsign,
                           stop_id, stop_name, stop_sequence,
                           schedule_mode, days_mask, one_shot_date,
                           window_start_min, window_end_min, stops_before,
                           stop_after_first, dismissed_date, is_active,
                           created_at, updated_at
                    FROM scheduled_bus_alerts
                    WHERE user_id = ?
                    ORDER BY created_at DESC, id DESC
                    """,
                    (uid,),
                ).fetchall()
        return [self._row_to_dict(r) for r in rows]

    def set_alert_active(self, alert_id: int, user_id: str, is_active: bool) -> bool:
        uid = user_id.strip()
        now_ms = int(time.time() * 1000)
        with self._lock:
            if is_active:
                # Verify user won't exceed max active alerts
                if self._is_postgres:
                    def _check_and_enable(conn: Any) -> bool:
                        with conn.cursor() as cur:
                            cur.execute(
                                "SELECT is_active FROM scheduled_bus_alerts WHERE id = %s AND user_id = %s",
                                (alert_id, uid),
                            )
                            row = cur.fetchone()
                            if row is None:
                                return False
                            if not bool(row[0]) and self._count_active_for_user_locked(uid) >= MAX_ACTIVE_ALERTS_PER_USER:
                                raise ValueError(
                                    f"Maximum {MAX_ACTIVE_ALERTS_PER_USER} active bus alerts allowed per device."
                                )
                            cur.execute(
                                "UPDATE scheduled_bus_alerts SET is_active = TRUE, updated_at = %s WHERE id = %s AND user_id = %s",
                                (now_ms, alert_id, uid),
                            )
                            return cur.rowcount > 0

                    ok = self._run_pg(_check_and_enable)
                else:
                    assert self._sqlite_conn is not None
                    row = self._sqlite_conn.execute(
                        "SELECT is_active FROM scheduled_bus_alerts WHERE id = ? AND user_id = ?",
                        (alert_id, uid),
                    ).fetchone()
                    if row is None:
                        return False
                    if not bool(row[0]) and self._count_active_for_user_locked(uid) >= MAX_ACTIVE_ALERTS_PER_USER:
                        raise ValueError(
                            f"Maximum {MAX_ACTIVE_ALERTS_PER_USER} active bus alerts allowed per device."
                        )
                    cur = self._sqlite_conn.execute(
                        "UPDATE scheduled_bus_alerts SET is_active = 1, updated_at = ? WHERE id = ? AND user_id = ?",
                        (now_ms, alert_id, uid),
                    )
                    self._sqlite_conn.commit()
                    ok = cur.rowcount > 0
            else:
                if self._is_postgres:
                    def _disable(conn: Any) -> bool:
                        with conn.cursor() as cur:
                            cur.execute(
                                "UPDATE scheduled_bus_alerts SET is_active = FALSE, updated_at = %s WHERE id = %s AND user_id = %s",
                                (now_ms, alert_id, uid),
                            )
                            return cur.rowcount > 0

                    ok = self._run_pg(_disable)
                else:
                    assert self._sqlite_conn is not None
                    cur = self._sqlite_conn.execute(
                        "UPDATE scheduled_bus_alerts SET is_active = 0, updated_at = ? WHERE id = ? AND user_id = ?",
                        (now_ms, alert_id, uid),
                    )
                    self._sqlite_conn.commit()
                    ok = cur.rowcount > 0
        if ok:
            self.refresh_cache()
        return ok

    def dismiss_for_today(self, alert_id: int, user_id: str = "", today_str: str | None = None) -> bool:
        today = today_str or datetime.now(tz=_IST).strftime("%Y-%m-%d")
        now_ms = int(time.time() * 1000)
        uid = user_id.strip()
        with self._lock:
            if self._is_postgres:
                def _upd(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        if uid:
                            cur.execute(
                                "UPDATE scheduled_bus_alerts SET dismissed_date = %s, updated_at = %s WHERE id = %s AND user_id = %s",
                                (today, now_ms, alert_id, uid),
                            )
                        else:
                            cur.execute(
                                "UPDATE scheduled_bus_alerts SET dismissed_date = %s, updated_at = %s WHERE id = %s",
                                (today, now_ms, alert_id),
                            )
                        return cur.rowcount > 0

                ok = self._run_pg(_upd)
            else:
                assert self._sqlite_conn is not None
                if uid:
                    cur = self._sqlite_conn.execute(
                        "UPDATE scheduled_bus_alerts SET dismissed_date = ?, updated_at = ? WHERE id = ? AND user_id = ?",
                        (today, now_ms, alert_id, uid),
                    )
                else:
                    cur = self._sqlite_conn.execute(
                        "UPDATE scheduled_bus_alerts SET dismissed_date = ?, updated_at = ? WHERE id = ?",
                        (today, now_ms, alert_id),
                    )
                self._sqlite_conn.commit()
                ok = cur.rowcount > 0
        if ok:
            self.refresh_cache()
        return ok

    def delete_alert(self, alert_id: int, user_id: str) -> bool:
        uid = user_id.strip()
        with self._lock:
            if self._is_postgres:
                def _del(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        cur.execute(
                            "DELETE FROM scheduled_bus_alerts WHERE id = %s AND user_id = %s",
                            (alert_id, uid),
                        )
                        return cur.rowcount > 0

                ok = self._run_pg(_del)
            else:
                assert self._sqlite_conn is not None
                cur = self._sqlite_conn.execute(
                    "DELETE FROM scheduled_bus_alerts WHERE id = ? AND user_id = ?",
                    (alert_id, uid),
                )
                self._sqlite_conn.commit()
                ok = cur.rowcount > 0
        if ok:
            self.refresh_cache()
        return ok

    def _deactivate_expired_oneshots(self, ids: list[int]) -> None:
        if not ids:
            return
        now_ms = int(time.time() * 1000)
        with self._lock:
            if self._is_postgres:
                def _upd(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute(
                            "UPDATE scheduled_bus_alerts SET is_active = FALSE, updated_at = %s WHERE id = ANY(%s)",
                            (now_ms, ids),
                        )

                self._run_pg(_upd)
            else:
                assert self._sqlite_conn is not None
                ph = ",".join("?" for _ in ids)
                self._sqlite_conn.execute(
                    f"UPDATE scheduled_bus_alerts SET is_active = 0, updated_at = ? WHERE id IN ({ph})",
                    (now_ms, *ids),
                )
                self._sqlite_conn.commit()

    def refresh_cache(self) -> None:
        with self._lock:
            if self._is_postgres:
                def _fetch(conn: Any) -> tuple[list[Any], list[Any]]:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            SELECT id, user_id, route_id, route_number, headsign,
                                   stop_id, stop_name, stop_sequence,
                                   schedule_mode, days_mask, one_shot_date,
                                   window_start_min, window_end_min, stops_before,
                                   stop_after_first, dismissed_date, is_active
                            FROM scheduled_bus_alerts
                            WHERE is_active = TRUE
                            """
                        )
                        alerts = cur.fetchall()
                        cur.execute("SELECT user_id, fcm_token FROM push_tokens")
                        tokens = cur.fetchall()
                        return alerts, tokens

                alert_rows, token_rows = self._run_pg(_fetch)
            else:
                assert self._sqlite_conn is not None
                alert_rows = self._sqlite_conn.execute(
                    """
                    SELECT id, user_id, route_id, route_number, headsign,
                           stop_id, stop_name, stop_sequence,
                           schedule_mode, days_mask, one_shot_date,
                           window_start_min, window_end_min, stops_before,
                           stop_after_first, dismissed_date, is_active
                    FROM scheduled_bus_alerts
                    WHERE is_active = 1
                    """
                ).fetchall()
                token_rows = self._sqlite_conn.execute(
                    "SELECT user_id, fcm_token FROM push_tokens"
                ).fetchall()

            by_route: dict[str, list[_CachedAlert]] = {}
            for r in alert_rows:
                al = _CachedAlert(
                    id=int(r[0]),
                    user_id=str(r[1]),
                    route_id=str(r[2]),
                    route_number=str(r[3] or ""),
                    headsign=str(r[4] or ""),
                    stop_id=str(r[5]),
                    stop_name=str(r[6] or ""),
                    stop_sequence=int(r[7]),
                    schedule_mode=str(r[8]),
                    days_mask=int(r[9]),
                    one_shot_date=str(r[10] or ""),
                    window_start_min=int(r[11]),
                    window_end_min=int(r[12]),
                    stops_before=int(r[13]),
                    stop_after_first=bool(r[14]),
                    dismissed_date=str(r[15] or ""),
                    is_active=bool(r[16]),
                )
                by_route.setdefault(al.route_id, []).append(al)

            self._alerts_by_route = by_route
            self._tokens_by_user = {str(u): str(t) for u, t in token_rows if u and t}

    def evaluate_matches_for_snapshot(
        self,
        index: GtfsIndex,
        vehicles_by_route: dict[str, list[LiveVehicle]],
        now_ist: datetime | None = None,
    ) -> list[AlertDispatchJob]:
        """Evaluate in-memory alerts against current live vehicles; returns push jobs to send."""
        now_dt = now_ist or datetime.now(tz=_IST)
        today_str = now_dt.strftime("%Y-%m-%d")
        weekday_bit = 1 << now_dt.weekday()
        minute_of_day = now_dt.hour * 60 + now_dt.minute
        now_ms = int(now_dt.timestamp() * 1000)

        jobs: list[AlertDispatchJob] = []
        expired_oneshot_ids: list[int] = []
        dismiss_after_first_ids: list[int] = []

        with self._lock:
            if self._sent_today_date != today_str:
                self._sent_today_date = today_str
                self._sent_today_count = 0
                self._dispatched_keys = {k for k in self._dispatched_keys if k[2] == today_str}

            if not self._alerts_by_route:
                return []

            for route_id, alerts in self._alerts_by_route.items():
                vehicles = vehicles_by_route.get(route_id)
                for al in alerts:
                    if not al.is_active:
                        continue
                    if al.schedule_mode == "TOMORROW" and al.one_shot_date:
                        if al.one_shot_date < today_str or (
                            al.one_shot_date == today_str and minute_of_day > al.window_end_min
                        ):
                            expired_oneshot_ids.append(al.id)
                            continue
                        if al.one_shot_date != today_str:
                            continue
                    else:
                        if (al.days_mask & weekday_bit) == 0:
                            continue

                    if al.dismissed_date == today_str:
                        continue
                    if not (al.window_start_min <= minute_of_day <= al.window_end_min):
                        continue
                    if not vehicles:
                        continue

                    fcm_token = self._tokens_by_user.get(al.user_id)
                    if not fcm_token:
                        continue

                    last_ms = self._last_alert_ms.get(al.id, 0)
                    if (now_ms - last_ms) < ALERT_COOLDOWN_MS:
                        continue

                    for lv in vehicles:
                        dispatch_key = (al.id, lv.vehicle_id, today_str)
                        if dispatch_key in self._dispatched_keys:
                            continue

                        pattern = index.pattern_by_route_shape.get((lv.route_id, lv.shape_id)) or index.patterns.get(lv.route_id)
                        if pattern is None or not pattern.stop_ids or not pattern.stop_dists_m:
                            continue

                        try:
                            target_idx = pattern.stop_ids.index(al.stop_id)
                        except ValueError:
                            target_idx = al.stop_sequence - 1
                        if not (0 <= target_idx < len(pattern.stop_ids)):
                            continue

                        bus_stop_idx = max(0, bisect_right(pattern.stop_dists_m, lv.dist_along_m + 30.0) - 1)
                        stops_away = target_idx - bus_stop_idx
                        if not (0 <= stops_away <= al.stops_before):
                            continue

                        target_cum_m = pattern.stop_dists_m[target_idx]
                        dist_rem_m = max(0.0, target_cum_m - lv.dist_along_m)
                        eta_min = max(1, round(dist_rem_m / max(lv.speed_mps, 3.0) / 60.0))
                        near_stop = index.stops.get(pattern.stop_ids[bus_stop_idx])
                        near_stop_name = near_stop.name if near_stop else ""

                        self._dispatched_keys.add(dispatch_key)
                        self._last_alert_ms[al.id] = now_ms
                        self._sent_today_count += 1

                        jobs.append(
                            AlertDispatchJob(
                                alert_id=al.id,
                                user_id=al.user_id,
                                fcm_token=fcm_token,
                                route_id=al.route_id,
                                route_number=al.route_number,
                                stop_id=al.stop_id,
                                stop_name=al.stop_name,
                                vehicle_id=lv.vehicle_id,
                                stops_away=stops_away,
                                eta_minutes=eta_min,
                                near_stop_name=near_stop_name,
                                stop_after_first=al.stop_after_first,
                                schedule_mode=al.schedule_mode,
                                service_date_ist=today_str,
                            )
                        )
                        if al.stop_after_first:
                            dismiss_after_first_ids.append(al.id)
                            if al.schedule_mode == "TOMORROW":
                                expired_oneshot_ids.append(al.id)
                        break  # Respect cooldown per alert per poll

        if dismiss_after_first_ids:
            for aid in dismiss_after_first_ids:
                self.dismiss_for_today(aid, today_str=today_str)
        if expired_oneshot_ids:
            self._deactivate_expired_oneshots(expired_oneshot_ids)
            self.refresh_cache()

        return jobs

    @staticmethod
    def _format_window_label(start_min: int, end_min: int) -> str:
        sh, sm = divmod(max(0, start_min), 60)
        eh, em = divmod(max(0, end_min), 60)
        return f"{sh:02d}:{sm:02d}–{eh:02d}:{em:02d}"

    def get_dashboard_stats(self) -> dict[str, Any]:
        with self._lock:
            active_alerts = sum(len(v) for v in self._alerts_by_route.values())
            push_devices = len(self._tokens_by_user)
            sent_today = self._sent_today_count
            by_mode: dict[str, int] = {}
            route_counts: dict[str, int] = {}
            timing_counts: dict[str, int] = {}
            for alerts in self._alerts_by_route.values():
                for al in alerts:
                    mode_key = (al.schedule_mode or "UNKNOWN").upper()
                    by_mode[mode_key] = by_mode.get(mode_key, 0) + 1
                    route_label = (
                        f"{al.route_number} · {al.headsign}".strip(" ·")
                        if al.route_number or al.headsign
                        else al.route_id
                    )
                    route_counts[route_label] = route_counts.get(route_label, 0) + 1
                    win_label = self._format_window_label(al.window_start_min, al.window_end_min)
                    timing_counts[win_label] = timing_counts.get(win_label, 0) + 1
        top_routes = [
            {"label": label, "count": count}
            for label, count in sorted(route_counts.items(), key=lambda kv: (-kv[1], kv[0]))[:5]
        ]
        top_timings = [
            {"label": label, "count": count}
            for label, count in sorted(timing_counts.items(), key=lambda kv: (-kv[1], kv[0]))[:5]
        ]
        return {
            "active_scheduled_alerts": active_alerts,
            "push_devices": push_devices,
            "alerts_sent_today": sent_today,
            "by_mode": by_mode,
            "top_routes": top_routes,
            "top_timings": top_timings,
        }

    @staticmethod
    def _row_to_dict(r: Any) -> dict[str, Any]:
        return {
            "id": int(r[0]),
            "user_id": str(r[1]),
            "route_id": str(r[2]),
            "route_number": str(r[3] or ""),
            "headsign": str(r[4] or ""),
            "stop_id": str(r[5]),
            "stop_name": str(r[6] or ""),
            "stop_sequence": int(r[7]),
            "schedule_mode": str(r[8]),
            "days_mask": int(r[9]),
            "one_shot_date": str(r[10] or ""),
            "window_start_min": int(r[11]),
            "window_end_min": int(r[12]),
            "stops_before": int(r[13]),
            "stop_after_first": bool(r[14]),
            "dismissed_date": str(r[15] or ""),
            "is_active": bool(r[16]),
            "created_at": int(r[17]),
            "updated_at": int(r[18]),
        }

    def close(self) -> None:
        with self._lock:
            if self._pg_conn is not None:
                try:
                    self._pg_conn.close()
                except Exception:
                    pass
                self._pg_conn = None
            if self._sqlite_conn is not None:
                try:
                    self._sqlite_conn.close()
                except Exception:
                    pass
                self._sqlite_conn = None
