"""Privacy-safe telemetry, crash/bug ingestion, and admin dashboard analytics store."""

from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass, field
from datetime import datetime, timedelta
import hashlib
import json
import logging
from pathlib import Path
import re
import sqlite3
import threading
import time
from typing import Any
from zoneinfo import ZoneInfo

logger = logging.getLogger(__name__)

IST = ZoneInfo("Asia/Kolkata")
_LIVE_WINDOW_5M_MS = 5 * 60 * 1000
_LIVE_WINDOW_15M_MS = 15 * 60 * 1000
_ACTIVE_JOURNEY_TTL_MS = 45 * 60 * 1000
_RETENTION_DAYS = 90
_PRUNE_INTERVAL_MS = 6 * 60 * 60 * 1000

_INSTALL_ID_RE = re.compile(r"^[A-Za-z0-9_-]{8,64}$")

_ANDROID_CODENAMES: dict[int, str] = {
    26: "Android 8.0",
    27: "Android 8.1",
    28: "Android 9",
    29: "Android 10",
    30: "Android 11",
    31: "Android 12",
    32: "Android 12L",
    33: "Android 13",
    34: "Android 14",
    35: "Android 15",
    36: "Android 16",
}


def _android_version_label(sdk: int, release: str) -> str:
    if sdk in _ANDROID_CODENAMES:
        return f"{_ANDROID_CODENAMES[sdk]} (API {sdk})"
    clean_rel = release.strip()
    if clean_rel:
        return f"Android {clean_rel} (API {sdk})"
    return f"API {sdk}"


def _clean_str(value: Any, max_len: int = 128, default: str = "") -> str:
    if value is None:
        return default
    text = str(value).strip()
    if not text:
        return default
    return text[:max_len]


def _clamp_ts_ms(ts_ms: int, now_ms: int) -> int:
    if ts_ms <= 0:
        return now_ms
    # Reject timestamps wildly in the future (> 24h) or ancient (< 2024)
    if ts_ms > now_ms + 86_400_000 or ts_ms < 1_704_067_200_000:
        return now_ms
    return ts_ms


def compute_crash_fingerprint(
    error_type: str,
    stack_trace: str,
    screen: str,
    context: dict[str, Any] | None = None,
) -> str:
    """Group identical crashes/bugs by exception type and top app stack frames.

    For network/API errors (ApiTimeout, ApiHttp*), group deterministically by
    error type, API path, and HTTP code so R8 obfuscation or screen changes do
    not split identical errors into separate issues.
    """
    clean_err = error_type.strip()
    if clean_err == "ApiTimeout" or clean_err.startswith("ApiHttp"):
        ctx = context if isinstance(context, dict) else {}
        path = str(ctx.get("path") or "").strip() or "unknown_path"
        code = str(ctx.get("code") or "").strip()
        parts = [clean_err, path]
        if code:
            parts.append(code)
        digest_input = "|".join(parts).encode("utf-8", errors="ignore")
        return hashlib.sha256(digest_input).hexdigest()[:16]

    frames: list[str] = []
    for raw_line in stack_trace.splitlines():
        line = raw_line.strip()
        if line.startswith(("at com.cityzip.live.", "at com.delhibus.live.")):
            frames.append(line.split("(", 1)[0])
        elif not frames and line.startswith("at "):
            frames.append(line.split("(", 1)[0])
        if len(frames) >= 4:
            break
    if not frames:
        frames = [screen.strip() or "unknown_screen"]
    digest_input = f"{clean_err}|{'|'.join(frames)}".encode("utf-8", errors="ignore")
    return hashlib.sha256(digest_input).hexdigest()[:16]


@dataclass(frozen=True)
class InstallProfileIn:
    install_id: str
    app_version: str = "1.1"
    version_code: int = 0
    os_sdk: int = 0
    os_release: str = ""
    device_manufacturer: str = ""
    device_model: str = ""
    app_language: str = "SYSTEM"
    theme_mode: str = "SYSTEM"
    view_mode: str = "ROAD"


@dataclass(frozen=True)
class TelemetryEventIn:
    client_ts_ms: int
    session_id: str
    event_name: str
    app_language: str = "SYSTEM"
    properties: dict[str, Any] = field(default_factory=dict)


@dataclass(frozen=True)
class TelemetryCrashIn:
    client_ts_ms: int
    app_version: str
    version_code: int
    os_sdk: int
    os_release: str
    device_model: str
    app_language: str
    screen: str
    is_fatal: bool
    error_type: str
    error_message: str
    stack_trace: str
    breadcrumbs: list[str] = field(default_factory=list)
    context: dict[str, Any] = field(default_factory=dict)


class TelemetryRepository:
    """Thread-safe telemetry store backed by Neon PostgreSQL (or SQLite fallback)."""

    def __init__(self, database_url: str = "", sqlite_path: Path | None = None) -> None:
        self._database_url = database_url.strip()
        self._is_postgres = self._database_url.startswith(("postgres://", "postgresql://"))
        self._sqlite_path = sqlite_path or Path("data/telemetry.db")
        self._lock = threading.Lock()
        self._live_lock = threading.Lock()
        self._pg_conn = None
        self._sqlite_conn: sqlite3.Connection | None = None
        self._last_prune_ms = 0

        # Pure in-memory live presence tracker updated on API polls and telemetry ingests
        self._live_seen_ms: dict[str, int] = {}
        self._live_journeys_ms: dict[str, int] = {}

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
                self._create_pg_schema(self._pg_conn)
                logger.info("TelemetryRepository connected to PostgreSQL.")
                return
            except Exception as exc:
                logger.exception(
                    "TelemetryRepository failed connecting to PostgreSQL (%s); using SQLite.",
                    exc,
                )
                self._is_postgres = False
                self._pg_conn = None

        self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
        self._sqlite_conn = sqlite3.connect(str(self._sqlite_path), check_same_thread=False)
        self._sqlite_conn.execute("PRAGMA journal_mode=WAL")
        self._create_sqlite_schema(self._sqlite_conn)
        logger.info("TelemetryRepository using SQLite at %s", self._sqlite_path)

    def _create_pg_schema(self, conn: Any) -> None:
        with conn.cursor() as cur:
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS telemetry_installs (
                    install_id TEXT PRIMARY KEY,
                    first_seen_ms BIGINT NOT NULL,
                    last_seen_ms BIGINT NOT NULL,
                    app_version TEXT NOT NULL,
                    version_code INTEGER NOT NULL,
                    os_sdk INTEGER NOT NULL,
                    os_release TEXT NOT NULL,
                    device_manufacturer TEXT NOT NULL,
                    device_model TEXT NOT NULL,
                    app_language TEXT NOT NULL,
                    theme_mode TEXT NOT NULL,
                    view_mode TEXT NOT NULL
                )
                """
            )
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS telemetry_events (
                    id BIGSERIAL PRIMARY KEY,
                    received_at_ms BIGINT NOT NULL,
                    client_ts_ms BIGINT NOT NULL,
                    install_id TEXT NOT NULL,
                    session_id TEXT NOT NULL,
                    version_code INTEGER NOT NULL,
                    app_language TEXT NOT NULL,
                    event_name TEXT NOT NULL,
                    properties_json JSONB NOT NULL
                )
                """
            )
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS telemetry_crashes (
                    id BIGSERIAL PRIMARY KEY,
                    received_at_ms BIGINT NOT NULL,
                    client_ts_ms BIGINT NOT NULL,
                    install_id TEXT NOT NULL,
                    app_version TEXT NOT NULL,
                    version_code INTEGER NOT NULL,
                    os_sdk INTEGER NOT NULL,
                    os_release TEXT NOT NULL,
                    device_model TEXT NOT NULL,
                    app_language TEXT NOT NULL,
                    screen TEXT NOT NULL,
                    is_fatal BOOLEAN NOT NULL,
                    fingerprint TEXT NOT NULL,
                    error_type TEXT NOT NULL,
                    error_message TEXT NOT NULL,
                    stack_trace TEXT NOT NULL,
                    breadcrumbs_json JSONB NOT NULL,
                    context_json JSONB NOT NULL
                )
                """
            )
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS telemetry_issue_status (
                    fingerprint TEXT PRIMARY KEY,
                    resolved BOOLEAN NOT NULL DEFAULT FALSE,
                    updated_at_ms BIGINT NOT NULL
                )
                """
            )
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_tel_installs_last_seen ON telemetry_installs(last_seen_ms)"
            )
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_tel_events_recv ON telemetry_events(received_at_ms)"
            )
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_tel_events_name_recv ON telemetry_events(event_name, received_at_ms)"
            )
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_tel_events_install_recv ON telemetry_events(install_id, received_at_ms)"
            )
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_tel_crashes_recv ON telemetry_crashes(received_at_ms)"
            )
            cur.execute(
                "CREATE INDEX IF NOT EXISTS idx_tel_crashes_fp_recv ON telemetry_crashes(fingerprint, received_at_ms)"
            )

    def _create_sqlite_schema(self, conn: sqlite3.Connection) -> None:
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS telemetry_installs (
                install_id TEXT PRIMARY KEY,
                first_seen_ms INTEGER NOT NULL,
                last_seen_ms INTEGER NOT NULL,
                app_version TEXT NOT NULL,
                version_code INTEGER NOT NULL,
                os_sdk INTEGER NOT NULL,
                os_release TEXT NOT NULL,
                device_manufacturer TEXT NOT NULL,
                device_model TEXT NOT NULL,
                app_language TEXT NOT NULL,
                theme_mode TEXT NOT NULL,
                view_mode TEXT NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS telemetry_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                received_at_ms INTEGER NOT NULL,
                client_ts_ms INTEGER NOT NULL,
                install_id TEXT NOT NULL,
                session_id TEXT NOT NULL,
                version_code INTEGER NOT NULL,
                app_language TEXT NOT NULL,
                event_name TEXT NOT NULL,
                properties_json TEXT NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS telemetry_crashes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                received_at_ms INTEGER NOT NULL,
                client_ts_ms INTEGER NOT NULL,
                install_id TEXT NOT NULL,
                app_version TEXT NOT NULL,
                version_code INTEGER NOT NULL,
                os_sdk INTEGER NOT NULL,
                os_release TEXT NOT NULL,
                device_model TEXT NOT NULL,
                app_language TEXT NOT NULL,
                screen TEXT NOT NULL,
                is_fatal INTEGER NOT NULL,
                fingerprint TEXT NOT NULL,
                error_type TEXT NOT NULL,
                error_message TEXT NOT NULL,
                stack_trace TEXT NOT NULL,
                breadcrumbs_json TEXT NOT NULL,
                context_json TEXT NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS telemetry_issue_status (
                fingerprint TEXT PRIMARY KEY,
                resolved INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL
            )
            """
        )
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tel_installs_last_seen ON telemetry_installs(last_seen_ms)"
        )
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tel_events_recv ON telemetry_events(received_at_ms)"
        )
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tel_events_name_recv ON telemetry_events(event_name, received_at_ms)"
        )
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tel_events_install_recv ON telemetry_events(install_id, received_at_ms)"
        )
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tel_crashes_recv ON telemetry_crashes(received_at_ms)"
        )
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tel_crashes_fp_recv ON telemetry_crashes(fingerprint, received_at_ms)"
        )
        conn.commit()

    def _run_pg(self, fn: Any) -> Any:
        import psycopg

        for attempt in range(2):
            if self._pg_conn is None or self._pg_conn.closed:
                self._pg_conn = psycopg.connect(self._pg_dsn(), autocommit=True)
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

    def touch_live_presence(self, install_id: str | None, in_journey: bool = False) -> None:
        """Record active API poll presence in memory without hitting DB on every request."""
        if not install_id or not _INSTALL_ID_RE.match(install_id):
            return
        now_ms = int(time.time() * 1000)
        with self._live_lock:
            self._live_seen_ms[install_id] = now_ms
            if in_journey:
                self._live_journeys_ms[install_id] = now_ms
            if len(self._live_seen_ms) > 5000:
                cutoff = now_ms - _LIVE_WINDOW_15M_MS
                self._live_seen_ms = {k: v for k, v in self._live_seen_ms.items() if v >= cutoff}
                self._live_journeys_ms = {
                    k: v for k, v in self._live_journeys_ms.items() if v >= now_ms - _ACTIVE_JOURNEY_TTL_MS
                }

    def ingest_batch(
        self,
        profile: InstallProfileIn,
        events: list[TelemetryEventIn],
        crashes: list[TelemetryCrashIn],
    ) -> tuple[int, int]:
        """Store install metadata, usage events, and crash/bug reports."""
        if not _INSTALL_ID_RE.match(profile.install_id):
            raise ValueError("Invalid install_id format.")

        now_ms = int(time.time() * 1000)
        install_id = profile.install_id
        app_version = _clean_str(profile.app_version, 32, "1.1")
        version_code = max(0, min(1_000_000, int(profile.version_code)))
        os_sdk = max(0, min(100, int(profile.os_sdk)))
        os_release = _clean_str(profile.os_release, 32)
        manufacturer = _clean_str(profile.device_manufacturer, 48)
        model = _clean_str(profile.device_model, 64)
        app_language = _clean_str(profile.app_language, 16, "SYSTEM")
        theme_mode = _clean_str(profile.theme_mode, 16, "SYSTEM")
        view_mode = _clean_str(profile.view_mode, 16, "ROAD")

        norm_events: list[tuple[int, int, str, str, int, str, str, str]] = []
        for ev in events[:100]:
            ev_name = _clean_str(ev.event_name, 64)
            if not ev_name:
                continue
            ev_ts = _clamp_ts_ms(ev.client_ts_ms, now_ms)
            sess_id = _clean_str(ev.session_id, 64, "default")
            ev_lang = _clean_str(ev.app_language, 16, app_language)
            props = ev.properties if isinstance(ev.properties, dict) else {}
            props_json = json.dumps(props, ensure_ascii=False, separators=(",", ":"))[:4096]
            norm_events.append((now_ms, ev_ts, install_id, sess_id, version_code, ev_lang, ev_name, props_json))

        norm_crashes: list[tuple[Any, ...]] = []
        for cr in crashes[:25]:
            err_type = _clean_str(cr.error_type, 160, "UnknownError")
            err_msg = _clean_str(cr.error_message, 512, "")
            stack = _clean_str(cr.stack_trace, 12000, "")
            screen = _clean_str(cr.screen, 64, "UNKNOWN")
            cr_ts = _clamp_ts_ms(cr.client_ts_ms, now_ms)
            cr_ver = _clean_str(cr.app_version, 32, app_version)
            cr_ver_code = max(0, min(1_000_000, int(cr.version_code or version_code)))
            cr_sdk = max(0, min(100, int(cr.os_sdk or os_sdk)))
            cr_rel = _clean_str(cr.os_release, 32, os_release)
            cr_model = _clean_str(cr.device_model, 64, model)
            cr_lang = _clean_str(cr.app_language, 16, app_language)
            ctx = cr.context if isinstance(cr.context, dict) else {}
            fp = compute_crash_fingerprint(err_type, stack, screen, context=ctx)
            crumbs = [ _clean_str(c, 160) for c in cr.breadcrumbs[-25:] if _clean_str(c, 160) ]
            crumbs_json = json.dumps(crumbs, ensure_ascii=False, separators=(",", ":"))[:4096]
            ctx_json = json.dumps(ctx, ensure_ascii=False, separators=(",", ":"))[:4096]
            norm_crashes.append(
                (
                    now_ms,
                    cr_ts,
                    install_id,
                    cr_ver,
                    cr_ver_code,
                    cr_sdk,
                    cr_rel,
                    cr_model,
                    cr_lang,
                    screen,
                    bool(cr.is_fatal),
                    fp,
                    err_type,
                    err_msg,
                    stack,
                    crumbs_json,
                    ctx_json,
                )
            )

        with self._live_lock:
            self._live_seen_ms[install_id] = now_ms
            for ev in norm_events:
                if ev[6] == "journey_started":
                    self._live_journeys_ms[install_id] = now_ms
                elif ev[6] == "journey_ended":
                    self._live_journeys_ms.pop(install_id, None)

        with self._lock:
            if self._is_postgres:
                def _pg_write(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            INSERT INTO telemetry_installs (
                                install_id, first_seen_ms, last_seen_ms, app_version, version_code,
                                os_sdk, os_release, device_manufacturer, device_model,
                                app_language, theme_mode, view_mode
                            )
                            VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                            ON CONFLICT (install_id) DO UPDATE SET
                                last_seen_ms = GREATEST(telemetry_installs.last_seen_ms, EXCLUDED.last_seen_ms),
                                app_version = EXCLUDED.app_version,
                                version_code = EXCLUDED.version_code,
                                os_sdk = EXCLUDED.os_sdk,
                                os_release = EXCLUDED.os_release,
                                device_manufacturer = CASE
                                    WHEN EXCLUDED.device_manufacturer <> '' THEN EXCLUDED.device_manufacturer
                                    ELSE telemetry_installs.device_manufacturer
                                END,
                                device_model = CASE
                                    WHEN EXCLUDED.device_model <> '' THEN EXCLUDED.device_model
                                    ELSE telemetry_installs.device_model
                                END,
                                app_language = EXCLUDED.app_language,
                                theme_mode = EXCLUDED.theme_mode,
                                view_mode = EXCLUDED.view_mode
                            """,
                            (
                                install_id,
                                now_ms,
                                now_ms,
                                app_version,
                                version_code,
                                os_sdk,
                                os_release,
                                manufacturer,
                                model,
                                app_language,
                                theme_mode,
                                view_mode,
                            ),
                        )
                        if norm_events:
                            cur.executemany(
                                """
                                INSERT INTO telemetry_events (
                                    received_at_ms, client_ts_ms, install_id, session_id,
                                    version_code, app_language, event_name, properties_json
                                )
                                VALUES (%s, %s, %s, %s, %s, %s, %s, %s::jsonb)
                                """,
                                norm_events,
                            )
                        if norm_crashes:
                            cur.executemany(
                                """
                                INSERT INTO telemetry_crashes (
                                    received_at_ms, client_ts_ms, install_id, app_version, version_code,
                                    os_sdk, os_release, device_model, app_language, screen, is_fatal,
                                    fingerprint, error_type, error_message, stack_trace,
                                    breadcrumbs_json, context_json
                                )
                                VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s::jsonb, %s::jsonb)
                                """,
                                norm_crashes,
                            )
                            for cr_row in norm_crashes:
                                cur.execute(
                                    """
                                    INSERT INTO telemetry_issue_status (fingerprint, resolved, updated_at_ms)
                                    VALUES (%s, FALSE, %s)
                                    ON CONFLICT (fingerprint) DO UPDATE SET
                                        resolved = FALSE,
                                        updated_at_ms = EXCLUDED.updated_at_ms
                                    """,
                                    (cr_row[11], now_ms),
                                )

                self._run_pg(_pg_write)
            else:
                assert self._sqlite_conn is not None
                conn = self._sqlite_conn
                conn.execute(
                    """
                    INSERT INTO telemetry_installs (
                        install_id, first_seen_ms, last_seen_ms, app_version, version_code,
                        os_sdk, os_release, device_manufacturer, device_model,
                        app_language, theme_mode, view_mode
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (install_id) DO UPDATE SET
                        last_seen_ms = MAX(telemetry_installs.last_seen_ms, excluded.last_seen_ms),
                        app_version = excluded.app_version,
                        version_code = excluded.version_code,
                        os_sdk = excluded.os_sdk,
                        os_release = excluded.os_release,
                        device_manufacturer = CASE
                            WHEN excluded.device_manufacturer <> '' THEN excluded.device_manufacturer
                            ELSE telemetry_installs.device_manufacturer
                        END,
                        device_model = CASE
                            WHEN excluded.device_model <> '' THEN excluded.device_model
                            ELSE telemetry_installs.device_model
                        END,
                        app_language = excluded.app_language,
                        theme_mode = excluded.theme_mode,
                        view_mode = excluded.view_mode
                    """,
                    (
                        install_id,
                        now_ms,
                        now_ms,
                        app_version,
                        version_code,
                        os_sdk,
                        os_release,
                        manufacturer,
                        model,
                        app_language,
                        theme_mode,
                        view_mode,
                    ),
                )
                if norm_events:
                    conn.executemany(
                        """
                        INSERT INTO telemetry_events (
                            received_at_ms, client_ts_ms, install_id, session_id,
                            version_code, app_language, event_name, properties_json
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        norm_events,
                    )
                if norm_crashes:
                    sqlite_crashes = [
                        cr[:10] + (1 if cr[10] else 0,) + cr[11:] for cr in norm_crashes
                    ]
                    conn.executemany(
                        """
                        INSERT INTO telemetry_crashes (
                            received_at_ms, client_ts_ms, install_id, app_version, version_code,
                            os_sdk, os_release, device_model, app_language, screen, is_fatal,
                            fingerprint, error_type, error_message, stack_trace,
                            breadcrumbs_json, context_json
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        sqlite_crashes,
                    )
                    for cr_row in norm_crashes:
                        conn.execute(
                            """
                            INSERT INTO telemetry_issue_status (fingerprint, resolved, updated_at_ms)
                            VALUES (?, 0, ?)
                            ON CONFLICT (fingerprint) DO UPDATE SET
                                resolved = 0,
                                updated_at_ms = excluded.updated_at_ms
                            """,
                            (cr_row[11], now_ms),
                        )
                conn.commit()

            if now_ms - self._last_prune_ms >= _PRUNE_INTERVAL_MS:
                self._last_prune_ms = now_ms
                self._prune_old_rows(now_ms)

        return len(norm_events), len(norm_crashes)

    def _prune_old_rows(self, now_ms: int) -> None:
        cutoff_ms = now_ms - (_RETENTION_DAYS * 86_400_000)
        try:
            if self._is_postgres:
                def _pg_prune(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute("DELETE FROM telemetry_events WHERE received_at_ms < %s", (cutoff_ms,))
                        cur.execute("DELETE FROM telemetry_crashes WHERE received_at_ms < %s", (cutoff_ms,))

                self._run_pg(_pg_prune)
            elif self._sqlite_conn is not None:
                self._sqlite_conn.execute(
                    "DELETE FROM telemetry_events WHERE received_at_ms < ?", (cutoff_ms,)
                )
                self._sqlite_conn.execute(
                    "DELETE FROM telemetry_crashes WHERE received_at_ms < ?", (cutoff_ms,)
                )
                self._sqlite_conn.commit()
        except Exception:
            logger.exception("Failed pruning old telemetry rows")

    def set_issue_resolved(self, fingerprint: str, resolved: bool) -> None:
        now_ms = int(time.time() * 1000)
        clean_fp = _clean_str(fingerprint, 32)
        if not clean_fp:
            return
        with self._lock:
            if self._is_postgres:
                def _pg_update(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            INSERT INTO telemetry_issue_status (fingerprint, resolved, updated_at_ms)
                            VALUES (%s, %s, %s)
                            ON CONFLICT (fingerprint) DO UPDATE SET
                                resolved = EXCLUDED.resolved,
                                updated_at_ms = EXCLUDED.updated_at_ms
                            """,
                            (clean_fp, resolved, now_ms),
                        )

                self._run_pg(_pg_update)
            elif self._sqlite_conn is not None:
                self._sqlite_conn.execute(
                    """
                    INSERT INTO telemetry_issue_status (fingerprint, resolved, updated_at_ms)
                    VALUES (?, ?, ?)
                    ON CONFLICT (fingerprint) DO UPDATE SET
                        resolved = excluded.resolved,
                        updated_at_ms = excluded.updated_at_ms
                    """,
                    (clean_fp, 1 if resolved else 0, now_ms),
                )
                self._sqlite_conn.commit()

    def _window_bounds_ms(self, range_key: str, now_ms: int) -> tuple[str, int, list[str]]:
        now_ist = datetime.fromtimestamp(now_ms / 1000.0, tz=IST)
        today_start = now_ist.replace(hour=0, minute=0, second=0, microsecond=0)
        if range_key == "today":
            labels = [f"{h:02d}:00" for h in range(24)]
            return "today", int(today_start.timestamp() * 1000), labels
        if range_key == "30d":
            start = today_start - timedelta(days=29)
            labels = [(start + timedelta(days=i)).strftime("%Y-%m-%d") for i in range(30)]
            return "30d", int(start.timestamp() * 1000), labels
        # Default: 7d
        start = today_start - timedelta(days=6)
        labels = [(start + timedelta(days=i)).strftime("%Y-%m-%d") for i in range(7)]
        return "7d", int(start.timestamp() * 1000), labels

    def _parse_json_field(self, raw: Any, fallback: Any) -> Any:
        if isinstance(raw, (dict, list)):
            return raw
        if isinstance(raw, str):
            try:
                return json.loads(raw)
            except Exception:
                return fallback
        return fallback

    def get_dashboard_summary(self, range_key: str = "7d") -> dict[str, Any]:
        """Compute live, historical, platform, feature, and crash summaries for the dashboard."""
        now_ms = int(time.time() * 1000)
        norm_range, start_ms, bucket_labels = self._window_bounds_ms(range_key.lower().strip(), now_ms)
        live_5m_cutoff = now_ms - _LIVE_WINDOW_5M_MS
        live_15m_cutoff = now_ms - _LIVE_WINDOW_15M_MS
        journey_cutoff = now_ms - _ACTIVE_JOURNEY_TTL_MS

        with self._live_lock:
            mem_5m = {k for k, ts in self._live_seen_ms.items() if ts >= live_5m_cutoff}
            mem_15m = {k for k, ts in self._live_seen_ms.items() if ts >= live_15m_cutoff}
            mem_journeys = {k for k, ts in self._live_journeys_ms.items() if ts >= journey_cutoff}

        with self._lock:
            if self._is_postgres:
                def _pg_fetch(conn: Any) -> tuple[list[tuple[Any, ...]], list[tuple[Any, ...]], list[tuple[Any, ...]], dict[str, bool], int]:
                    with conn.cursor() as cur:
                        cur.execute(
                            "SELECT COUNT(*) FROM telemetry_installs"
                        )
                        total_installs = int(cur.fetchone()[0])
                        cur.execute(
                            """
                            SELECT install_id, first_seen_ms, last_seen_ms, app_version, version_code,
                                   os_sdk, os_release, device_manufacturer, device_model,
                                   app_language, theme_mode, view_mode
                            FROM telemetry_installs
                            WHERE last_seen_ms >= %s
                            """,
                            (min(start_ms, live_15m_cutoff),),
                        )
                        install_rows = cur.fetchall()
                        cur.execute(
                            """
                            SELECT received_at_ms, install_id, session_id, event_name, properties_json
                            FROM telemetry_events
                            WHERE received_at_ms >= %s
                            ORDER BY received_at_ms DESC
                            LIMIT 50000
                            """,
                            (min(start_ms, journey_cutoff),),
                        )
                        event_rows = cur.fetchall()
                        cur.execute(
                            """
                            SELECT received_at_ms, install_id, app_version, version_code, os_sdk,
                                   os_release, device_model, app_language, screen, is_fatal,
                                   fingerprint, error_type, error_message, stack_trace,
                                   breadcrumbs_json, context_json
                            FROM telemetry_crashes
                            WHERE received_at_ms >= %s
                            ORDER BY received_at_ms DESC
                            LIMIT 5000
                            """,
                            (start_ms,),
                        )
                        crash_rows = cur.fetchall()
                        cur.execute("SELECT fingerprint, resolved FROM telemetry_issue_status")
                        issue_status = {str(r[0]): bool(r[1]) for r in cur.fetchall()}
                        return install_rows, event_rows, crash_rows, issue_status, total_installs

                install_rows, event_rows, crash_rows, issue_status, total_installs = self._run_pg(_pg_fetch)
            else:
                assert self._sqlite_conn is not None
                conn = self._sqlite_conn
                total_installs = int(
                    conn.execute("SELECT COUNT(*) FROM telemetry_installs").fetchone()[0]
                )
                install_rows = conn.execute(
                    """
                    SELECT install_id, first_seen_ms, last_seen_ms, app_version, version_code,
                           os_sdk, os_release, device_manufacturer, device_model,
                           app_language, theme_mode, view_mode
                    FROM telemetry_installs
                    WHERE last_seen_ms >= ?
                    """,
                    (min(start_ms, live_15m_cutoff),),
                ).fetchall()
                event_rows = conn.execute(
                    """
                    SELECT received_at_ms, install_id, session_id, event_name, properties_json
                    FROM telemetry_events
                    WHERE received_at_ms >= ?
                    ORDER BY received_at_ms DESC
                    LIMIT 50000
                    """,
                    (min(start_ms, journey_cutoff),),
                ).fetchall()
                crash_rows = conn.execute(
                    """
                    SELECT received_at_ms, install_id, app_version, version_code, os_sdk,
                           os_release, device_model, app_language, screen, is_fatal,
                           fingerprint, error_type, error_message, stack_trace,
                           breadcrumbs_json, context_json
                    FROM telemetry_crashes
                    WHERE received_at_ms >= ?
                    ORDER BY received_at_ms DESC
                    LIMIT 5000
                    """,
                    (start_ms,),
                ).fetchall()
                issue_status = {
                    str(r[0]): bool(r[1])
                    for r in conn.execute("SELECT fingerprint, resolved FROM telemetry_issue_status").fetchall()
                }

        # Aggregate live & platform stats from installs
        db_5m: set[str] = set()
        db_15m: set[str] = set()
        active_install_ids: set[str] = set()
        new_install_ids: set[str] = set()

        os_counts: dict[str, int] = defaultdict(int)
        brand_counts: dict[str, int] = defaultdict(int)
        model_counts: dict[str, int] = defaultdict(int)
        version_counts: dict[str, int] = defaultdict(int)
        language_counts: dict[str, int] = defaultdict(int)
        theme_counts: dict[str, int] = defaultdict(int)
        view_counts: dict[str, int] = defaultdict(int)

        for row in install_rows:
            (
                iid,
                first_seen_ms,
                last_seen_ms,
                app_ver,
                ver_code,
                os_sdk,
                os_rel,
                mfr,
                mdl,
                lang,
                theme,
                view,
            ) = row
            if last_seen_ms >= live_5m_cutoff:
                db_5m.add(iid)
            if last_seen_ms >= live_15m_cutoff:
                db_15m.add(iid)
            if last_seen_ms >= start_ms:
                active_install_ids.add(iid)
                if first_seen_ms >= start_ms:
                    new_install_ids.add(iid)
                os_counts[_android_version_label(int(os_sdk), str(os_rel))] += 1
                brand_label = (str(mfr).strip().title() or "Unknown")
                brand_counts[brand_label] += 1
                model_label = f"{brand_label} {str(mdl).strip()}".strip() if str(mdl).strip() else brand_label
                model_counts[model_label] += 1
                version_counts[f"v{app_ver} ({ver_code})"] += 1
                language_counts[str(lang or "SYSTEM")] += 1
                theme_counts[str(theme or "SYSTEM")] += 1
                view_counts[str(view or "ROAD")] += 1

        # Aggregate events, time-series buckets, journeys, features, and top corridors
        bucket_users: dict[str, set[str]] = {label: set() for label in bucket_labels}
        bucket_events: dict[str, int] = {label: 0 for label in bucket_labels}
        bucket_crashes: dict[str, int] = {label: 0 for label in bucket_labels}

        sessions: set[str] = set()
        crashing_sessions_users: set[str] = set()
        feature_counts: dict[str, int] = defaultdict(int)
        feature_users: dict[str, set[str]] = defaultdict(set)
        screen_counts: dict[str, int] = defaultdict(int)
        dest_counts: dict[str, int] = defaultdict(int)
        corridor_counts: dict[str, int] = defaultdict(int)

        recent_journey_state: dict[str, str] = {}
        corridor_searches = 0
        journeys_started = 0

        for recv_ms, iid, sess_id, ev_name, raw_props in event_rows:
            if recv_ms >= journey_cutoff and iid not in recent_journey_state:
                if ev_name in ("journey_started", "journey_ended"):
                    recent_journey_state[iid] = ev_name
            if recv_ms < start_ms:
                continue

            active_install_ids.add(iid)
            if sess_id:
                sessions.add(f"{iid}:{sess_id}")

            dt_ist = datetime.fromtimestamp(recv_ms / 1000.0, tz=IST)
            b_key = dt_ist.strftime("%H:00") if norm_range == "today" else dt_ist.strftime("%Y-%m-%d")
            if b_key in bucket_users:
                bucket_users[b_key].add(iid)
                bucket_events[b_key] += 1

            props = self._parse_json_field(raw_props, {})
            if ev_name == "screen_view":
                scr = _clean_str(props.get("screen"), 64)
                if scr:
                    screen_counts[scr] += 1
            else:
                feature_counts[ev_name] += 1
                feature_users[ev_name].add(iid)

            if ev_name == "corridor_search":
                corridor_searches += 1
                dest_label = _clean_str(props.get("dest_name") or props.get("dest_query"), 80)
                orig_label = _clean_str(props.get("origin_name") or props.get("origin_stop_id"), 80)
                if dest_label:
                    dest_counts[dest_label] += 1
                if orig_label and dest_label:
                    corridor_counts[f"{orig_label} -> {dest_label}"] += 1
            elif ev_name == "journey_started":
                journeys_started += 1

        db_active_journeys = {
            iid for iid, state in recent_journey_state.items() if state == "journey_started"
        }

        # Aggregate crashes & non-fatal bugs grouped by fingerprint
        fatal_count = 0
        non_fatal_count = 0
        grouped: dict[str, dict[str, Any]] = {}

        for row in crash_rows:
            (
                recv_ms,
                iid,
                app_ver,
                ver_code,
                os_sdk,
                os_rel,
                mdl,
                lang,
                screen,
                is_fatal,
                fp,
                err_type,
                err_msg,
                stack,
                raw_crumbs,
                raw_ctx,
            ) = row
            fatal_flag = bool(is_fatal)
            if fatal_flag:
                fatal_count += 1
                crashing_sessions_users.add(iid)
                dt_ist = datetime.fromtimestamp(recv_ms / 1000.0, tz=IST)
                b_key = dt_ist.strftime("%H:00") if norm_range == "today" else dt_ist.strftime("%Y-%m-%d")
                if b_key in bucket_crashes:
                    bucket_crashes[b_key] += 1
            else:
                non_fatal_count += 1

            entry = grouped.get(fp)
            recv_ist_str = datetime.fromtimestamp(recv_ms / 1000.0, tz=IST).strftime("%d %b %I:%M %p IST")
            if entry is None:
                crumbs = self._parse_json_field(raw_crumbs, [])
                ctx = self._parse_json_field(raw_ctx, {})
                grouped[fp] = {
                    "fingerprint": fp,
                    "is_fatal": fatal_flag,
                    "resolved": issue_status.get(fp, False),
                    "error_type": err_type,
                    "error_message": err_msg,
                    "screen": screen,
                    "occurrences": 1,
                    "affected_users_set": {iid},
                    "first_seen_ms": recv_ms,
                    "last_seen_ms": recv_ms,
                    "first_seen_ist": recv_ist_str,
                    "last_seen_ist": recv_ist_str,
                    "app_versions_set": {f"v{app_ver} ({ver_code})"},
                    "sample_device": f"{mdl} (API {os_sdk})" if mdl else f"API {os_sdk}",
                    "sample_locale": lang,
                    "stack_trace": stack,
                    "breadcrumbs": crumbs if isinstance(crumbs, list) else [],
                    "context": ctx if isinstance(ctx, dict) else {},
                }
            else:
                entry["occurrences"] += 1
                entry["affected_users_set"].add(iid)
                entry["app_versions_set"].add(f"v{app_ver} ({ver_code})")
                if fatal_flag:
                    entry["is_fatal"] = True
                if recv_ms < entry["first_seen_ms"]:
                    entry["first_seen_ms"] = recv_ms
                    entry["first_seen_ist"] = recv_ist_str

        issues_out: list[dict[str, Any]] = []
        for entry in grouped.values():
            issues_out.append(
                {
                    "fingerprint": entry["fingerprint"],
                    "is_fatal": entry["is_fatal"],
                    "resolved": entry["resolved"],
                    "error_type": entry["error_type"],
                    "error_message": entry["error_message"],
                    "screen": entry["screen"],
                    "occurrences": entry["occurrences"],
                    "affected_users": len(entry["affected_users_set"]),
                    "first_seen_ist": entry["first_seen_ist"],
                    "last_seen_ist": entry["last_seen_ist"],
                    "last_seen_ms": entry["last_seen_ms"],
                    "app_versions": sorted(entry["app_versions_set"]),
                    "sample_device": entry["sample_device"],
                    "sample_locale": entry["sample_locale"],
                    "stack_trace": entry["stack_trace"],
                    "breadcrumbs": entry["breadcrumbs"],
                    "context": entry["context"],
                }
            )
        issues_out.sort(key=lambda x: (1 if x["resolved"] else 0, -x["last_seen_ms"]))

        active_user_count = len(active_install_ids)
        crash_free_pct = (
            100.0
            if active_user_count == 0
            else round(max(0.0, (active_user_count - len(crashing_sessions_users)) / active_user_count * 100.0), 1)
        )

        def _top_list(counts: dict[str, int], limit: int = 10) -> list[dict[str, Any]]:
            return [
                {"label": k, "count": v}
                for k, v in sorted(counts.items(), key=lambda kv: (-kv[1], kv[0]))[:limit]
            ]

        return {
            "range": norm_range,
            "generated_at_ist": datetime.fromtimestamp(now_ms / 1000.0, tz=IST).strftime("%d %b %Y, %I:%M:%S %p IST"),
            "backend": self.backend_name,
            "live": {
                "active_5m": len(mem_5m | db_5m),
                "active_15m": len(mem_15m | db_15m),
                "active_journeys": len(mem_journeys | db_active_journeys),
            },
            "overview": {
                "active_users": active_user_count,
                "new_installs": len(new_install_ids),
                "returning_users": max(0, active_user_count - len(new_install_ids)),
                "total_installs_all_time": total_installs,
                "sessions": len(sessions),
                "corridor_searches": corridor_searches,
                "journeys_started": journeys_started,
                "fatal_crashes": fatal_count,
                "non_fatal_bugs": non_fatal_count,
                "crash_free_users_pct": crash_free_pct,
            },
            "timeseries": {
                "labels": bucket_labels,
                "active_users": [len(bucket_users[l]) for l in bucket_labels],
                "events": [bucket_events[l] for l in bucket_labels],
                "crashes": [bucket_crashes[l] for l in bucket_labels],
            },
            "platforms": {
                "os_versions": _top_list(os_counts, 10),
                "device_brands": _top_list(brand_counts, 10),
                "device_models": _top_list(model_counts, 10),
                "app_versions": _top_list(version_counts, 10),
                "languages": _top_list(language_counts, 5),
                "themes": _top_list(theme_counts, 5),
                "view_modes": _top_list(view_counts, 5),
            },
            "usage": {
                "top_features": [
                    {
                        "event": k,
                        "count": v,
                        "users": len(feature_users[k]),
                    }
                    for k, v in sorted(feature_counts.items(), key=lambda kv: (-kv[1], kv[0]))[:15]
                ],
                "top_screens": _top_list(screen_counts, 10),
                "top_destinations": _top_list(dest_counts, 12),
                "top_corridors": _top_list(corridor_counts, 12),
            },
            "issues": issues_out[:40],
        }

    def get_database_size_bytes(self) -> int | None:
        """Return total PostgreSQL database size in bytes, or None when using SQLite."""
        if not self._is_postgres:
            return None
        try:
            def _pg_size(conn: Any) -> int:
                with conn.cursor() as cur:
                    cur.execute("SELECT pg_database_size(current_database())")
                    row = cur.fetchone()
                    return int(row[0]) if row and row[0] is not None else 0

            with self._lock:
                return int(self._run_pg(_pg_size))
        except Exception:
            logger.exception("Failed querying PostgreSQL database size")
            return None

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
