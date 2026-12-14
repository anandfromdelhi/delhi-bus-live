"""Crowdsourced Metro door-side and delay observation storage (PostgreSQL + SQLite fallback)."""

from __future__ import annotations

from dataclasses import dataclass, field
import json
import logging
from pathlib import Path
import re
import sqlite3
import threading
import time
from typing import Any, Callable, Iterable

logger = logging.getLogger(__name__)

_VALID_DOOR_SIDES = ("LEFT", "RIGHT")
_VALID_OBS_SOURCES = ("audio_announcement", "manual", "gps")
_VALID_EVENT_KINDS = ("approaching", "arrived", "delay", "station_lock")
_CELL_KEY_RE = re.compile(r"^(?:LTE|NR|WCDMA|GSM):[0-9]{1,4}-[0-9]{1,4}-[0-9]{1,12}-[0-9]{1,16}$")
_MAX_DELAY_AGE_SEC = 1800  # 30 minutes
_DELAY_RETENTION_MS = 24 * 60 * 60 * 1000
_DELAY_PRUNE_INTERVAL_MS = 30 * 60 * 1000


def normalize_headsign(raw: str | None) -> str:
    """Normalize direction headsigns (strip 'Towards ' prefix, collapse spaces, uppercase)."""
    text = " ".join((raw or "").strip().split())
    if text.lower().startswith("towards "):
        text = text[8:].strip()
    return text[:80].upper()


@dataclass(frozen=True)
class MetroObservationPayload:
    """Single crowdsourced Metro observation captured during a ride."""

    station_id: str
    station_name: str = ""
    line_key: str = ""
    direction_headsign: str = ""
    door_side: str = ""
    delay_note: str = ""
    event_kind: str = ""
    cell_keys: tuple[str, ...] | list[str] = field(default_factory=tuple)
    source: str = "audio_announcement"
    observed_at_ms: int = 0


class MetroObservationRepository:
    """Thread-safe store for crowdsourced Metro door-opening sides and recent delay reports."""

    def __init__(self, database_url: str = "", sqlite_path: Path | None = None) -> None:
        self._database_url = database_url.strip()
        self._is_postgres = self._database_url.startswith(("postgres://", "postgresql://"))
        self._sqlite_path = sqlite_path or Path("data/metro_observations.db")
        self._lock = threading.Lock()
        self._pg_conn = None
        self._sqlite_conn: sqlite3.Connection | None = None
        self._last_prune_ms = 0
        self._init_storage()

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
                        CREATE TABLE IF NOT EXISTS metro_door_votes (
                            station_id TEXT NOT NULL,
                            line_key TEXT NOT NULL,
                            direction_headsign TEXT NOT NULL DEFAULT '',
                            door_side TEXT NOT NULL,
                            vote_count INTEGER NOT NULL DEFAULT 0,
                            updated_at BIGINT NOT NULL,
                            PRIMARY KEY (station_id, line_key, direction_headsign, door_side)
                        )
                        """
                    )
                    cur.execute(
                        """
                        CREATE TABLE IF NOT EXISTS metro_delay_reports (
                            id BIGSERIAL PRIMARY KEY,
                            station_id TEXT NOT NULL,
                            line_key TEXT NOT NULL DEFAULT '',
                            direction_headsign TEXT NOT NULL DEFAULT '',
                            delay_note TEXT NOT NULL DEFAULT '',
                            source TEXT NOT NULL DEFAULT 'audio_announcement',
                            reported_at BIGINT NOT NULL
                        )
                        """
                    )
                    cur.execute(
                        "CREATE INDEX IF NOT EXISTS idx_metro_delays_reported_at ON metro_delay_reports(reported_at DESC)"
                    )
                    cur.execute(
                        """
                        CREATE TABLE IF NOT EXISTS metro_station_locks (
                            id BIGSERIAL PRIMARY KEY,
                            station_id TEXT NOT NULL,
                            station_name TEXT NOT NULL DEFAULT '',
                            line_key TEXT NOT NULL DEFAULT '',
                            direction_headsign TEXT NOT NULL DEFAULT '',
                            event_kind TEXT NOT NULL DEFAULT 'station_lock',
                            door_side TEXT NOT NULL DEFAULT '',
                            delay_note TEXT NOT NULL DEFAULT '',
                            cell_keys_json TEXT NOT NULL DEFAULT '[]',
                            cell_count INTEGER NOT NULL DEFAULT 0,
                            source TEXT NOT NULL DEFAULT 'audio_announcement',
                            observed_at BIGINT NOT NULL
                        )
                        """
                    )
                    cur.execute(
                        "CREATE INDEX IF NOT EXISTS idx_metro_station_locks_ts ON metro_station_locks(observed_at DESC)"
                    )
                logger.info("MetroObservationRepository connected to external PostgreSQL database.")
                return
            except Exception as exc:
                logger.exception(
                    "Failed to connect MetroObservationRepository to PostgreSQL (%s); falling back to SQLite.",
                    exc,
                )
                self._is_postgres = False
                self._pg_conn = None

        self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
        self._sqlite_conn = sqlite3.connect(str(self._sqlite_path), check_same_thread=False)
        self._sqlite_conn.execute("PRAGMA journal_mode=WAL")
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS metro_door_votes (
                station_id TEXT NOT NULL,
                line_key TEXT NOT NULL,
                direction_headsign TEXT NOT NULL DEFAULT '',
                door_side TEXT NOT NULL,
                vote_count INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (station_id, line_key, direction_headsign, door_side)
            )
            """
        )
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS metro_delay_reports (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                station_id TEXT NOT NULL,
                line_key TEXT NOT NULL DEFAULT '',
                direction_headsign TEXT NOT NULL DEFAULT '',
                delay_note TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT 'audio_announcement',
                reported_at INTEGER NOT NULL
            )
            """
        )
        self._sqlite_conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_metro_delays_reported_at ON metro_delay_reports(reported_at DESC)"
        )
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS metro_station_locks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                station_id TEXT NOT NULL,
                station_name TEXT NOT NULL DEFAULT '',
                line_key TEXT NOT NULL DEFAULT '',
                direction_headsign TEXT NOT NULL DEFAULT '',
                event_kind TEXT NOT NULL DEFAULT 'station_lock',
                door_side TEXT NOT NULL DEFAULT '',
                delay_note TEXT NOT NULL DEFAULT '',
                cell_keys_json TEXT NOT NULL DEFAULT '[]',
                cell_count INTEGER NOT NULL DEFAULT 0,
                source TEXT NOT NULL DEFAULT 'audio_announcement',
                observed_at INTEGER NOT NULL
            )
            """
        )
        self._sqlite_conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_metro_station_locks_ts ON metro_station_locks(observed_at DESC)"
        )
        self._sqlite_conn.commit()
        logger.info("MetroObservationRepository using local SQLite at %s", self._sqlite_path)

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

    def record_observations(
        self,
        observations: Iterable[MetroObservationPayload],
        valid_station_ids: set[str] | frozenset[str] | None = None,
    ) -> tuple[int, int]:
        """Validate and record crowdsourced Metro door-side and delay observations."""
        accepted = 0
        rejected = 0
        now_ms = int(time.time() * 1000)

        door_rows: list[tuple[str, str, str, str, int]] = []
        delay_rows: list[tuple[str, str, str, str, str, int]] = []
        lock_rows: list[tuple[str, str, str, str, str, str, str, str, int, str, int]] = []

        for obs in observations:
            sid = (obs.station_id or "").strip()
            if sid.startswith("metro:"):
                sid = sid[6:]
            if not sid or (valid_station_ids is not None and sid not in valid_station_ids):
                rejected += 1
                continue

            station_name = " ".join((obs.station_name or "").strip().split())[:100]
            line_key = (obs.line_key or "").strip().upper()[:32]
            headsign = normalize_headsign(obs.direction_headsign)
            door_side = (obs.door_side or "").strip().upper()
            delay_note = " ".join((obs.delay_note or "").strip().split())[:160]
            event_kind = (obs.event_kind or "").strip().lower()
            clean_cells = [
                ck.strip()
                for ck in dict.fromkeys(obs.cell_keys or ())
                if ck and _CELL_KEY_RE.match(ck.strip())
            ][:20]
            source = obs.source.strip().lower() if obs.source else "audio_announcement"
            if source not in _VALID_OBS_SOURCES:
                source = "audio_announcement"
            ts_ms = obs.observed_at_ms if 1_704_067_200_000 <= obs.observed_at_ms <= now_ms + 86_400_000 else now_ms

            has_valid_door = door_side in _VALID_DOOR_SIDES and bool(line_key)
            has_delay = bool(delay_note)
            has_station_lock = (event_kind in _VALID_EVENT_KINDS) or bool(clean_cells)
            if not has_valid_door and not has_delay and not has_station_lock:
                rejected += 1
                continue

            if event_kind not in _VALID_EVENT_KINDS:
                event_kind = "delay" if has_delay else "station_lock"

            if has_valid_door:
                door_rows.append((sid, line_key, headsign, door_side, ts_ms))
            if has_delay:
                delay_rows.append((sid, line_key, headsign, delay_note, source, ts_ms))
            if has_station_lock or has_valid_door or has_delay:
                lock_rows.append(
                    (
                        sid,
                        station_name,
                        line_key,
                        headsign,
                        event_kind,
                        door_side if door_side in _VALID_DOOR_SIDES else "",
                        delay_note,
                        json.dumps(clean_cells),
                        len(clean_cells),
                        source,
                        ts_ms,
                    )
                )
            accepted += 1

        if not door_rows and not delay_rows and not lock_rows:
            return accepted, rejected

        with self._lock:
            if self._is_postgres:
                def _write(conn: Any) -> None:
                    with conn.transaction(), conn.cursor() as cur:
                        for sid, lk, hs, ds, ts_ms in door_rows:
                            cur.execute(
                                """
                                INSERT INTO metro_door_votes (station_id, line_key, direction_headsign, door_side, vote_count, updated_at)
                                VALUES (%s, %s, %s, %s, 1, %s)
                                ON CONFLICT (station_id, line_key, direction_headsign, door_side) DO UPDATE SET
                                    vote_count = metro_door_votes.vote_count + 1,
                                    updated_at = GREATEST(metro_door_votes.updated_at, EXCLUDED.updated_at)
                                """,
                                (sid, lk, hs, ds, ts_ms),
                            )
                        for sid, lk, hs, note, src, ts_ms in delay_rows:
                            cur.execute(
                                """
                                INSERT INTO metro_delay_reports (station_id, line_key, direction_headsign, delay_note, source, reported_at)
                                VALUES (%s, %s, %s, %s, %s, %s)
                                """,
                                (sid, lk, hs, note, src, ts_ms),
                            )
                        for sid, sname, lk, hs, ekind, ds, note, cjson, ccnt, src, ts_ms in lock_rows:
                            cur.execute(
                                """
                                INSERT INTO metro_station_locks (
                                    station_id, station_name, line_key, direction_headsign,
                                    event_kind, door_side, delay_note, cell_keys_json, cell_count, source, observed_at
                                )
                                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                                """,
                                (sid, sname, lk, hs, ekind, ds, note, cjson, ccnt, src, ts_ms),
                            )

                self._run_pg(_write)
            else:
                assert self._sqlite_conn is not None
                for sid, lk, hs, ds, ts_ms in door_rows:
                    self._sqlite_conn.execute(
                        """
                        INSERT INTO metro_door_votes (station_id, line_key, direction_headsign, door_side, vote_count, updated_at)
                        VALUES (?, ?, ?, ?, 1, ?)
                        ON CONFLICT(station_id, line_key, direction_headsign, door_side) DO UPDATE SET
                            vote_count = metro_door_votes.vote_count + 1,
                            updated_at = MAX(metro_door_votes.updated_at, excluded.updated_at)
                        """,
                        (sid, lk, hs, ds, ts_ms),
                    )
                for sid, lk, hs, note, src, ts_ms in delay_rows:
                    self._sqlite_conn.execute(
                        """
                        INSERT INTO metro_delay_reports (station_id, line_key, direction_headsign, delay_note, source, reported_at)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                        (sid, lk, hs, note, src, ts_ms),
                    )
                for sid, sname, lk, hs, ekind, ds, note, cjson, ccnt, src, ts_ms in lock_rows:
                    self._sqlite_conn.execute(
                        """
                        INSERT INTO metro_station_locks (
                            station_id, station_name, line_key, direction_headsign,
                            event_kind, door_side, delay_note, cell_keys_json, cell_count, source, observed_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        (sid, sname, lk, hs, ekind, ds, note, cjson, ccnt, src, ts_ms),
                    )
                self._sqlite_conn.commit()

            if delay_rows and (now_ms - self._last_prune_ms) >= _DELAY_PRUNE_INTERVAL_MS:
                self._last_prune_ms = now_ms
                self._prune_old_delays_locked(now_ms)

        return accepted, rejected

    def _prune_old_delays_locked(self, now_ms: int) -> None:
        cutoff_ms = now_ms - _DELAY_RETENTION_MS
        try:
            if self._is_postgres:
                def _prune(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute("DELETE FROM metro_delay_reports WHERE reported_at < %s", (cutoff_ms,))

                self._run_pg(_prune)
            elif self._sqlite_conn is not None:
                self._sqlite_conn.execute(
                    "DELETE FROM metro_delay_reports WHERE reported_at < ?",
                    (cutoff_ms,),
                )
                self._sqlite_conn.commit()
        except Exception:
            logger.exception("Failed pruning old Metro delay reports")

    def get_door_side_lookup(self) -> dict[tuple[str, str, str], dict[str, Any]]:
        """Aggregate door-side votes into a fast lookup keyed by (station_id, line_key, norm_headsign)."""
        with self._lock:
            if self._is_postgres:
                def _fetch(conn: Any) -> list[Any]:
                    with conn.cursor() as cur:
                        cur.execute(
                            "SELECT station_id, line_key, direction_headsign, door_side, vote_count FROM metro_door_votes"
                        )
                        return cur.fetchall()

                rows = self._run_pg(_fetch)
            else:
                assert self._sqlite_conn is not None
                rows = self._sqlite_conn.execute(
                    "SELECT station_id, line_key, direction_headsign, door_side, vote_count FROM metro_door_votes"
                ).fetchall()

        buckets: dict[tuple[str, str, str], dict[str, int]] = {}
        line_totals: dict[tuple[str, str, str], dict[str, int]] = {}
        for sid, lk, hs, ds, cnt in rows:
            if ds not in _VALID_DOOR_SIDES or int(cnt) <= 0:
                continue
            key = (str(sid), str(lk).upper(), str(hs).upper())
            b = buckets.setdefault(key, {"LEFT": 0, "RIGHT": 0})
            b[ds] += int(cnt)
            fb_key = (str(sid), str(lk).upper(), "")
            fb = line_totals.setdefault(fb_key, {"LEFT": 0, "RIGHT": 0})
            fb[ds] += int(cnt)

        result: dict[tuple[str, str, str], dict[str, Any]] = {}
        for map_src in (line_totals, buckets):
            for key, counts in map_src.items():
                left = counts["LEFT"]
                right = counts["RIGHT"]
                total = left + right
                if total <= 0 or left == right:
                    continue
                winner = "LEFT" if left > right else "RIGHT"
                top = max(left, right)
                conf = round(top / total, 2)
                if total == 1 or conf >= 0.65:
                    result[key] = {
                        "door_side": winner,
                        "door_side_confidence": conf,
                        "door_side_votes": total,
                    }
        return result

    def get_recent_delays(self, max_age_sec: int = _MAX_DELAY_AGE_SEC, limit: int = 40) -> list[dict[str, Any]]:
        """Return recent crowdsourced Metro delay reports within max_age_sec."""
        cutoff_ms = int(time.time() * 1000) - max(60, max_age_sec) * 1000
        safe_limit = max(1, min(200, int(limit)))

        with self._lock:
            if self._is_postgres:
                def _fetch(conn: Any) -> list[Any]:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            SELECT station_id, line_key, direction_headsign, delay_note, source, reported_at
                            FROM metro_delay_reports
                            WHERE reported_at >= %s
                            ORDER BY reported_at DESC
                            LIMIT %s
                            """,
                            (cutoff_ms, safe_limit),
                        )
                        return cur.fetchall()

                rows = self._run_pg(_fetch)
            else:
                assert self._sqlite_conn is not None
                rows = self._sqlite_conn.execute(
                    """
                    SELECT station_id, line_key, direction_headsign, delay_note, source, reported_at
                    FROM metro_delay_reports
                    WHERE reported_at >= ?
                    ORDER BY reported_at DESC
                    LIMIT ?
                    """,
                    (cutoff_ms, safe_limit),
                ).fetchall()

        return [
            {
                "station_id": str(r[0]),
                "line_key": str(r[1]),
                "direction_headsign": str(r[2]),
                "delay_note": str(r[3]),
                "source": str(r[4]),
                "reported_at_ms": int(r[5]),
            }
            for r in rows
        ]

    def get_station_locks_summary(self, limit: int = 250) -> dict[str, Any]:
        """Return station-by-station Metro sound-engine lock logs and door-vote totals."""
        safe_limit = max(1, min(1000, int(limit)))
        with self._lock:
            if self._is_postgres:
                def _fetch(conn: Any) -> tuple[int, int, int, int, list[Any], list[Any]]:
                    with conn.cursor() as cur:
                        cur.execute(
                            "SELECT COUNT(*), COUNT(DISTINCT station_id) FROM metro_station_locks"
                        )
                        lrow = cur.fetchone()
                        cur.execute(
                            "SELECT COALESCE(SUM(vote_count), 0) FROM metro_door_votes"
                        )
                        dv_row = cur.fetchone()
                        cur.execute("SELECT COUNT(*) FROM metro_delay_reports")
                        dl_row = cur.fetchone()
                        cur.execute(
                            """
                            SELECT station_id, station_name, line_key, direction_headsign,
                                   event_kind, door_side, delay_note, cell_keys_json,
                                   cell_count, source, observed_at
                            FROM metro_station_locks
                            ORDER BY observed_at DESC, id DESC
                            LIMIT %s
                            """,
                            (safe_limit,),
                        )
                        recent = cur.fetchall()
                        cur.execute(
                            """
                            SELECT station_id, line_key, direction_headsign, door_side, vote_count, updated_at
                            FROM metro_door_votes
                            ORDER BY vote_count DESC, updated_at DESC
                            LIMIT 300
                            """
                        )
                        doors = cur.fetchall()
                        return (
                            int(lrow[0] or 0),
                            int(lrow[1] or 0),
                            int(dv_row[0] or 0),
                            int(dl_row[0] or 0),
                            recent,
                            doors,
                        )

                total_locks, unique_stations, total_door_votes, total_delays, recent_rows, door_rows = self._run_pg(_fetch)
            else:
                assert self._sqlite_conn is not None
                lrow = self._sqlite_conn.execute(
                    "SELECT COUNT(*), COUNT(DISTINCT station_id) FROM metro_station_locks"
                ).fetchone()
                dv_row = self._sqlite_conn.execute(
                    "SELECT COALESCE(SUM(vote_count), 0) FROM metro_door_votes"
                ).fetchone()
                dl_row = self._sqlite_conn.execute(
                    "SELECT COUNT(*) FROM metro_delay_reports"
                ).fetchone()
                recent_rows = self._sqlite_conn.execute(
                    """
                    SELECT station_id, station_name, line_key, direction_headsign,
                           event_kind, door_side, delay_note, cell_keys_json,
                           cell_count, source, observed_at
                    FROM metro_station_locks
                    ORDER BY observed_at DESC, id DESC
                    LIMIT ?
                    """,
                    (safe_limit,),
                ).fetchall()
                door_rows = self._sqlite_conn.execute(
                    """
                    SELECT station_id, line_key, direction_headsign, door_side, vote_count, updated_at
                    FROM metro_door_votes
                    ORDER BY vote_count DESC, updated_at DESC
                    LIMIT 300
                    """
                ).fetchall()
                total_locks = int(lrow[0] or 0)
                unique_stations = int(lrow[1] or 0)
                total_door_votes = int(dv_row[0] or 0)
                total_delays = int(dl_row[0] or 0)

        recent_locks: list[dict[str, Any]] = []
        for r in recent_rows:
            try:
                ckeys = json.loads(r[7] or "[]")
                if not isinstance(ckeys, list):
                    ckeys = []
            except Exception:
                ckeys = []
            recent_locks.append(
                {
                    "station_id": str(r[0]),
                    "station_name": str(r[1] or ""),
                    "line_key": str(r[2] or ""),
                    "direction_headsign": str(r[3] or ""),
                    "event_kind": str(r[4] or "station_lock"),
                    "door_side": str(r[5] or ""),
                    "delay_note": str(r[6] or ""),
                    "cell_keys": [str(k) for k in ckeys],
                    "cell_count": int(r[8] or len(ckeys)),
                    "source": str(r[9] or "audio_announcement"),
                    "observed_at_ms": int(r[10] or 0),
                }
            )

        door_votes = [
            {
                "station_id": str(d[0]),
                "line_key": str(d[1] or ""),
                "direction_headsign": str(d[2] or ""),
                "door_side": str(d[3] or ""),
                "vote_count": int(d[4] or 0),
                "updated_at_ms": int(d[5] or 0),
            }
            for d in door_rows
        ]
        return {
            "backend": self.backend_name,
            "total_audio_locks": total_locks,
            "unique_stations_locked": unique_stations,
            "total_door_votes": total_door_votes,
            "total_delay_reports": total_delays,
            "recent_locks": recent_locks,
            "door_votes": door_votes,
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
