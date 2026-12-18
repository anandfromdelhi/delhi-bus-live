"""In-app feed store: scheduled announcements, server-managed ad banners, and app config."""

from __future__ import annotations

from dataclasses import dataclass
import io
import logging
from pathlib import Path
import re
import sqlite3
import threading
import time
from typing import Any
import uuid

from PIL import Image, ImageOps, ImageSequence

logger = logging.getLogger(__name__)

AD_SLOT_DIMENSIONS: dict[str, tuple[int, int]] = {
    "home_top": (1080, 540),
    "global_bottom": (1080, 150),
}

ALLOWED_INTERNAL_ROUTES: tuple[str, ...] = (
    "",
    "HOME",
    "UPCOMING_BUSES",
    "NEARBY_BUSES",
    "ROUTE_SEARCH",
    "BUS_JOURNEY_PLANNER",
    "METRO_MAP",
    "METRO_JOURNEY_PLANNER",
    "SETTINGS",
)

ALLOWED_SEVERITIES: tuple[str, ...] = ("info", "warning", "critical")

DEFAULT_ADVERTISE_TEXT = "email us at mahalaxmiagencydelhi@gmail.com for quotes"
MAX_UPLOAD_BYTES = 6 * 1024 * 1024
MAX_GIF_FRAMES = 120
Image.MAX_IMAGE_PIXELS = 25_000_000
_FILENAME_RE = re.compile(r"^[A-Za-z0-9_-]+\.(?:gif|webp|png|jpg)$")


def _clean_text(value: Any, max_len: int = 500, default: str = "") -> str:
    if value is None:
        return default
    text = str(value).strip()
    if not text:
        return default
    return text[:max_len]


def validate_external_url(url: str) -> str:
    clean = _clean_text(url, max_len=1000)
    lower = clean.lower()
    if not (lower.startswith("https://") or lower.startswith("http://") or lower.startswith("market://")):
        raise ValueError("Ad URL must start with https://, http://, or market://")
    return clean


def validate_server_url_override(url: str | None) -> str:
    if url is None:
        return ""
    clean = _clean_text(url, max_len=256)
    if not clean:
        return ""
    lower = clean.lower()
    if not lower.startswith("https://"):
        raise ValueError("Server URL override must start with https://")
    return clean.rstrip("/")


def process_and_save_ad_media(
    raw_bytes: bytes,
    slot: str,
    ads_dir: Path,
    ad_id: str | None = None,
) -> tuple[str, str, int, int, bool, bool]:
    """Validate and auto-resize uploaded static image or GIF to exact slot pixel dimensions.

    Returns (filename, mime_type, width_px, height_px, is_gif, aspect_adjusted).
    """
    if slot not in AD_SLOT_DIMENSIONS:
        raise ValueError(f"Unsupported ad slot: {slot}")
    if not raw_bytes:
        raise ValueError("Uploaded file is empty")
    if len(raw_bytes) > MAX_UPLOAD_BYTES:
        raise ValueError("Uploaded image exceeds 6 MB limit")

    target_w, target_h = AD_SLOT_DIMENSIONS[slot]
    ads_dir.mkdir(parents=True, exist_ok=True)
    stem = ad_id or uuid.uuid4().hex[:12]

    try:
        with Image.open(io.BytesIO(raw_bytes)) as img:
            src_w, src_h = img.size
            if src_w <= 0 or src_h <= 0:
                raise ValueError("Invalid image dimensions")
            src_ratio = src_w / float(src_h)
            target_ratio = target_w / float(target_h)
            aspect_adjusted = abs(src_ratio - target_ratio) / target_ratio > 0.25

            is_gif = (img.format or "").upper() == "GIF" and getattr(img, "is_animated", False) and img.n_frames > 1
            if is_gif:
                if img.n_frames > MAX_GIF_FRAMES:
                    raise ValueError(f"Animated GIF exceeds {MAX_GIF_FRAMES} frames limit")
                frames: list[Image.Image] = []
                durations: list[int] = []
                loop = int(img.info.get("loop", 0) or 0)
                for raw_frame in ImageSequence.Iterator(img):
                    rgba = raw_frame.convert("RGBA")
                    fitted = ImageOps.fit(
                        rgba,
                        (target_w, target_h),
                        method=Image.Resampling.LANCZOS,
                        centering=(0.5, 0.5),
                    )
                    frames.append(fitted.convert("P", palette=Image.Palette.ADAPTIVE))
                    durations.append(max(20, int(raw_frame.info.get("duration", img.info.get("duration", 100)) or 100)))

                filename = f"{slot}_{stem}.gif"
                out_path = ads_dir / filename
                frames[0].save(
                    out_path,
                    format="GIF",
                    save_all=True,
                    append_images=frames[1:],
                    duration=durations,
                    loop=loop,
                    optimize=True,
                    disposal=2,
                )
                return filename, "image/gif", target_w, target_h, True, aspect_adjusted

            transposed = ImageOps.exif_transpose(img)
            mode = "RGBA" if transposed.mode in ("RGBA", "LA", "P") else "RGB"
            converted = transposed.convert(mode)
            fitted_static = ImageOps.fit(
                converted,
                (target_w, target_h),
                method=Image.Resampling.LANCZOS,
                centering=(0.5, 0.5),
            )
            filename = f"{slot}_{stem}.webp"
            out_path = ads_dir / filename
            fitted_static.save(out_path, format="WEBP", quality=90, method=4)
            return filename, "image/webp", target_w, target_h, False, aspect_adjusted
    except ValueError:
        raise
    except Exception as exc:
        raise ValueError(f"Could not decode uploaded image/GIF: {exc}") from exc


@dataclass(frozen=True)
class AnnouncementCreateIn:
    title: str
    message: str
    severity: str = "info"
    action_label: str = ""
    action_route: str = ""
    starts_at_ms: int = 0
    ends_at_ms: int = 0
    min_version_code: int = 0
    max_version_code: int = 0
    is_active: bool = True


class AppFeedRepository:
    """Thread-safe repository for app announcements, ad banners, and live app config."""

    def __init__(
        self,
        database_url: str = "",
        sqlite_path: Path | None = None,
        ads_dir: Path | None = None,
    ) -> None:
        self._database_url = database_url.strip()
        self._is_postgres = self._database_url.startswith(("postgres://", "postgresql://"))
        self._sqlite_path = sqlite_path or Path("data/app_feed.db")
        self._ads_dir = ads_dir or Path("data/ads")
        self._ads_dir.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._pg_conn = None
        self._sqlite_conn: sqlite3.Connection | None = None
        self._init_storage()

    @property
    def backend_name(self) -> str:
        return "postgres" if self._is_postgres else "sqlite"

    @property
    def ads_dir(self) -> Path:
        return self._ads_dir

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
                self._seed_defaults()
                logger.info("AppFeedRepository connected to PostgreSQL.")
                return
            except Exception as exc:
                logger.exception(
                    "AppFeedRepository failed connecting to PostgreSQL (%s); using SQLite.",
                    exc,
                )
                self._is_postgres = False
                self._pg_conn = None

        self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
        self._sqlite_conn = sqlite3.connect(str(self._sqlite_path), check_same_thread=False)
        self._sqlite_conn.execute("PRAGMA journal_mode=WAL")
        self._create_sqlite_schema(self._sqlite_conn)
        self._seed_defaults()
        logger.info("AppFeedRepository using SQLite at %s", self._sqlite_path)

    def _create_pg_schema(self, conn: Any) -> None:
        with conn.cursor() as cur:
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS app_feed_config (
                    config_key TEXT PRIMARY KEY,
                    config_value TEXT NOT NULL,
                    updated_at_ms BIGINT NOT NULL
                )
                """
            )
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS app_announcements (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    message TEXT NOT NULL,
                    severity TEXT NOT NULL,
                    action_label TEXT NOT NULL,
                    action_route TEXT NOT NULL,
                    starts_at_ms BIGINT NOT NULL,
                    ends_at_ms BIGINT NOT NULL,
                    min_version_code INTEGER NOT NULL,
                    max_version_code INTEGER NOT NULL,
                    is_active BOOLEAN NOT NULL,
                    created_at_ms BIGINT NOT NULL
                )
                """
            )
            cur.execute(
                """
                CREATE TABLE IF NOT EXISTS app_ad_banners (
                    id TEXT PRIMARY KEY,
                    slot TEXT NOT NULL,
                    title TEXT NOT NULL,
                    target_url TEXT NOT NULL,
                    media_filename TEXT NOT NULL,
                    media_mime TEXT NOT NULL,
                    width_px INTEGER NOT NULL,
                    height_px INTEGER NOT NULL,
                    is_gif BOOLEAN NOT NULL,
                    starts_at_ms BIGINT NOT NULL,
                    ends_at_ms BIGINT NOT NULL,
                    is_active BOOLEAN NOT NULL,
                    impressions BIGINT NOT NULL DEFAULT 0,
                    clicks BIGINT NOT NULL DEFAULT 0,
                    created_at_ms BIGINT NOT NULL,
                    media_bytes BYTEA
                )
                """
            )
            cur.execute(
                "ALTER TABLE app_ad_banners ADD COLUMN IF NOT EXISTS media_bytes BYTEA"
            )

    def _create_sqlite_schema(self, conn: sqlite3.Connection) -> None:
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS app_feed_config (
                config_key TEXT PRIMARY KEY,
                config_value TEXT NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS app_announcements (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                message TEXT NOT NULL,
                severity TEXT NOT NULL,
                action_label TEXT NOT NULL,
                action_route TEXT NOT NULL,
                starts_at_ms INTEGER NOT NULL,
                ends_at_ms INTEGER NOT NULL,
                min_version_code INTEGER NOT NULL,
                max_version_code INTEGER NOT NULL,
                is_active INTEGER NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """
        )
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS app_ad_banners (
                id TEXT PRIMARY KEY,
                slot TEXT NOT NULL,
                title TEXT NOT NULL,
                target_url TEXT NOT NULL,
                media_filename TEXT NOT NULL,
                media_mime TEXT NOT NULL,
                width_px INTEGER NOT NULL,
                height_px INTEGER NOT NULL,
                is_gif INTEGER NOT NULL,
                starts_at_ms INTEGER NOT NULL,
                ends_at_ms INTEGER NOT NULL,
                is_active INTEGER NOT NULL,
                impressions INTEGER NOT NULL DEFAULT 0,
                clicks INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL,
                media_bytes BLOB
            )
            """
        )
        cols = {row[1] for row in conn.execute("PRAGMA table_info(app_ad_banners)").fetchall()}
        if "media_bytes" not in cols:
            conn.execute("ALTER TABLE app_ad_banners ADD COLUMN media_bytes BLOB")
        conn.commit()

    def _ensure_pg_conn(self) -> None:
        import psycopg

        if self._pg_conn is None or self._pg_conn.closed:
            self._pg_conn = psycopg.connect(self._pg_dsn(), autocommit=True)

    def _run_pg(self, fn: Any) -> Any:
        """Execute a Postgres operation, reconnecting once if an idle connection dropped."""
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

    def _seed_defaults(self) -> None:
        now_ms = int(time.time() * 1000)
        defaults = {
            "advertise_text": DEFAULT_ADVERTISE_TEXT,
            "min_supported_version_code": "0",
            "server_url": "",
            "home_top_ad_provider": "custom",
            "home_top_admob_unit_id": "",
            "home_top_admob_format": "native",
            "global_bottom_ad_provider": "custom",
            "global_bottom_admob_unit_id": "",
            "global_bottom_admob_format": "anchored_adaptive",
        }
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> None:
                    with conn.cursor() as cur:
                        for key, val in defaults.items():
                            cur.execute(
                                """
                                INSERT INTO app_feed_config (config_key, config_value, updated_at_ms)
                                VALUES (%s, %s, %s)
                                ON CONFLICT (config_key) DO NOTHING
                                """,
                                (key, val, now_ms),
                            )

                self._run_pg(_op)
            elif self._sqlite_conn is not None:
                for key, val in defaults.items():
                    self._sqlite_conn.execute(
                        """
                        INSERT OR IGNORE INTO app_feed_config (config_key, config_value, updated_at_ms)
                        VALUES (?, ?, ?)
                        """,
                        (key, val, now_ms),
                    )
                self._sqlite_conn.commit()

    def _get_config_map_locked(self) -> dict[str, str]:
        rows: list[tuple[str, str]] = []
        if self._is_postgres:
            def _op(conn: Any) -> list[tuple[str, str]]:
                with conn.cursor() as cur:
                    cur.execute("SELECT config_key, config_value FROM app_feed_config")
                    return list(cur.fetchall())

            rows = self._run_pg(_op)
        elif self._sqlite_conn is not None:
            rows = self._sqlite_conn.execute(
                "SELECT config_key, config_value FROM app_feed_config"
            ).fetchall()
        result = {str(k): str(v) for k, v in rows}
        result.setdefault("advertise_text", DEFAULT_ADVERTISE_TEXT)
        result.setdefault("min_supported_version_code", "0")
        result.setdefault("server_url", "")
        result.setdefault("home_top_ad_provider", "custom")
        result.setdefault("home_top_admob_unit_id", "")
        result.setdefault("home_top_admob_format", "native")
        result.setdefault("global_bottom_ad_provider", "custom")
        result.setdefault("global_bottom_admob_unit_id", "")
        result.setdefault("global_bottom_admob_format", "anchored_adaptive")
        return result

    def get_config(self) -> dict[str, Any]:
        with self._lock:
            cfg = self._get_config_map_locked()
        try:
            min_ver = max(0, int(cfg.get("min_supported_version_code", "0") or 0))
        except ValueError:
            min_ver = 0
        return {
            "advertise_text": cfg.get("advertise_text", DEFAULT_ADVERTISE_TEXT) or DEFAULT_ADVERTISE_TEXT,
            "min_supported_version_code": min_ver,
            "server_url": cfg.get("server_url", "") or "",
            "home_top_ad_provider": cfg.get("home_top_ad_provider", "custom") or "custom",
            "home_top_admob_unit_id": cfg.get("home_top_admob_unit_id", "") or "",
            "home_top_admob_format": cfg.get("home_top_admob_format", "native") or "native",
            "global_bottom_ad_provider": cfg.get("global_bottom_ad_provider", "custom") or "custom",
            "global_bottom_admob_unit_id": cfg.get("global_bottom_admob_unit_id", "") or "",
            "global_bottom_admob_format": cfg.get("global_bottom_admob_format", "anchored_adaptive") or "anchored_adaptive",
        }

    def update_config(
        self,
        advertise_text: str | None = None,
        min_supported_version_code: int | None = None,
        server_url: str | None = None,
        home_top_ad_provider: str | None = None,
        home_top_admob_unit_id: str | None = None,
        home_top_admob_format: str | None = None,
        global_bottom_ad_provider: str | None = None,
        global_bottom_admob_unit_id: str | None = None,
        global_bottom_admob_format: str | None = None,
    ) -> dict[str, Any]:
        now_ms = int(time.time() * 1000)
        updates: dict[str, str] = {}
        if advertise_text is not None:
            clean = str(advertise_text).strip()[:4000]
            updates["advertise_text"] = clean or DEFAULT_ADVERTISE_TEXT
        if min_supported_version_code is not None:
            updates["min_supported_version_code"] = str(max(0, int(min_supported_version_code)))
        if server_url is not None:
            updates["server_url"] = validate_server_url_override(server_url)
        if home_top_ad_provider is not None:
            val = home_top_ad_provider.strip().lower()
            if val not in {"custom", "admob", "off"}:
                raise ValueError("Invalid home_top_ad_provider")
            updates["home_top_ad_provider"] = val
        if home_top_admob_unit_id is not None:
            updates["home_top_admob_unit_id"] = home_top_admob_unit_id.strip()[:128]
        if home_top_admob_format is not None:
            val = home_top_admob_format.strip().lower()
            if val not in {"native", "inline_adaptive", "medium_rectangle"}:
                raise ValueError("Invalid home_top_admob_format")
            updates["home_top_admob_format"] = val
        if global_bottom_ad_provider is not None:
            val = global_bottom_ad_provider.strip().lower()
            if val not in {"custom", "admob", "off"}:
                raise ValueError("Invalid global_bottom_ad_provider")
            updates["global_bottom_ad_provider"] = val
        if global_bottom_admob_unit_id is not None:
            updates["global_bottom_admob_unit_id"] = global_bottom_admob_unit_id.strip()[:128]
        if global_bottom_admob_format is not None:
            val = global_bottom_admob_format.strip().lower()
            if val not in {"anchored_adaptive", "banner"}:
                raise ValueError("Invalid global_bottom_admob_format")
            updates["global_bottom_admob_format"] = val

        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> None:
                    with conn.cursor() as cur:
                        for key, val in updates.items():
                            cur.execute(
                                """
                                INSERT INTO app_feed_config (config_key, config_value, updated_at_ms)
                                VALUES (%s, %s, %s)
                                ON CONFLICT (config_key) DO UPDATE SET
                                    config_value = EXCLUDED.config_value,
                                    updated_at_ms = EXCLUDED.updated_at_ms
                                """,
                                (key, val, now_ms),
                            )

                self._run_pg(_op)
            elif self._sqlite_conn is not None:
                for key, val in updates.items():
                    self._sqlite_conn.execute(
                        """
                        INSERT INTO app_feed_config (config_key, config_value, updated_at_ms)
                        VALUES (?, ?, ?)
                        ON CONFLICT(config_key) DO UPDATE SET
                            config_value = excluded.config_value,
                            updated_at_ms = excluded.updated_at_ms
                        """,
                        (key, val, now_ms),
                    )
                self._sqlite_conn.commit()
        return self.get_config()

    def create_announcement(self, item: AnnouncementCreateIn) -> dict[str, Any]:
        title = _clean_text(item.title, max_len=120)
        message = _clean_text(item.message, max_len=600)
        if not title or not message:
            raise ValueError("Title and message are required")
        severity = item.severity if item.severity in ALLOWED_SEVERITIES else "info"
        action_route = item.action_route.strip()
        if action_route not in ALLOWED_INTERNAL_ROUTES:
            raise ValueError(f"Unsupported internal route: {action_route}")
        action_label = _clean_text(item.action_label, max_len=40) if action_route else ""
        if action_route and not action_label:
            action_label = "Open"
        now_ms = int(time.time() * 1000)
        starts_at_ms = item.starts_at_ms if item.starts_at_ms > 0 else now_ms
        ends_at_ms = max(0, int(item.ends_at_ms))
        if ends_at_ms > 0 and ends_at_ms < starts_at_ms:
            raise ValueError("End time must be after start time")
        ann_id = f"ann_{uuid.uuid4().hex[:10]}"

        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            INSERT INTO app_announcements (
                                id, title, message, severity, action_label, action_route,
                                starts_at_ms, ends_at_ms, min_version_code, max_version_code,
                                is_active, created_at_ms
                            ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                            """,
                            (
                                ann_id,
                                title,
                                message,
                                severity,
                                action_label,
                                action_route,
                                starts_at_ms,
                                ends_at_ms,
                                max(0, item.min_version_code),
                                max(0, item.max_version_code),
                                bool(item.is_active),
                                now_ms,
                            ),
                        )

                self._run_pg(_op)
            elif self._sqlite_conn is not None:
                self._sqlite_conn.execute(
                    """
                    INSERT INTO app_announcements (
                        id, title, message, severity, action_label, action_route,
                        starts_at_ms, ends_at_ms, min_version_code, max_version_code,
                        is_active, created_at_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        ann_id,
                        title,
                        message,
                        severity,
                        action_label,
                        action_route,
                        starts_at_ms,
                        ends_at_ms,
                        max(0, item.min_version_code),
                        max(0, item.max_version_code),
                        1 if item.is_active else 0,
                        now_ms,
                    ),
                )
                self._sqlite_conn.commit()
        return self._row_to_announcement(
            (
                ann_id,
                title,
                message,
                severity,
                action_label,
                action_route,
                starts_at_ms,
                ends_at_ms,
                max(0, item.min_version_code),
                max(0, item.max_version_code),
                bool(item.is_active),
                now_ms,
            ),
            now_ms,
        )

    def toggle_announcement(self, ann_id: str, is_active: bool) -> bool:
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        cur.execute(
                            "UPDATE app_announcements SET is_active = %s WHERE id = %s",
                            (bool(is_active), ann_id),
                        )
                        return cur.rowcount > 0

                return bool(self._run_pg(_op))
            if self._sqlite_conn is not None:
                cur = self._sqlite_conn.execute(
                    "UPDATE app_announcements SET is_active = ? WHERE id = ?",
                    (1 if is_active else 0, ann_id),
                )
                self._sqlite_conn.commit()
                return cur.rowcount > 0
        return False

    def delete_announcement(self, ann_id: str) -> bool:
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        cur.execute("DELETE FROM app_announcements WHERE id = %s", (ann_id,))
                        return cur.rowcount > 0

                return bool(self._run_pg(_op))
            if self._sqlite_conn is not None:
                cur = self._sqlite_conn.execute("DELETE FROM app_announcements WHERE id = ?", (ann_id,))
                self._sqlite_conn.commit()
                return cur.rowcount > 0
        return False

    def list_announcements(self) -> list[dict[str, Any]]:
        now_ms = int(time.time() * 1000)
        with self._lock:
            rows = self._query_announcements_locked()
        return [self._row_to_announcement(r, now_ms) for r in rows]

    def _query_announcements_locked(self) -> list[tuple[Any, ...]]:
        sql = (
            "SELECT id, title, message, severity, action_label, action_route, "
            "starts_at_ms, ends_at_ms, min_version_code, max_version_code, is_active, created_at_ms "
            "FROM app_announcements ORDER BY created_at_ms DESC"
        )
        if self._is_postgres:
            def _op(conn: Any) -> list[tuple[Any, ...]]:
                with conn.cursor() as cur:
                    cur.execute(sql)
                    return list(cur.fetchall())

            return self._run_pg(_op)
        if self._sqlite_conn is not None:
            return list(self._sqlite_conn.execute(sql).fetchall())
        return []

    def _row_to_announcement(self, row: tuple[Any, ...], now_ms: int) -> dict[str, Any]:
        starts_ms = int(row[6])
        ends_ms = int(row[7])
        active_flag = bool(row[10])
        if not active_flag:
            live_status = "paused"
        elif starts_ms > now_ms:
            live_status = "scheduled"
        elif ends_ms > 0 and ends_ms < now_ms:
            live_status = "expired"
        else:
            live_status = "live"
        return {
            "id": str(row[0]),
            "title": str(row[1]),
            "message": str(row[2]),
            "severity": str(row[3]),
            "action_label": str(row[4]),
            "action_route": str(row[5]),
            "starts_at_ms": starts_ms,
            "ends_at_ms": ends_ms,
            "min_version_code": int(row[8]),
            "max_version_code": int(row[9]),
            "is_active": active_flag,
            "created_at_ms": int(row[11]),
            "live_status": live_status,
        }

    def create_ad_banner(
        self,
        slot: str,
        title: str,
        target_url: str,
        raw_media_bytes: bytes,
        starts_at_ms: int = 0,
        ends_at_ms: int = 0,
        is_active: bool = True,
    ) -> tuple[dict[str, Any], bool]:
        if slot not in AD_SLOT_DIMENSIONS:
            raise ValueError(f"Unsupported ad slot: {slot}")
        clean_title = _clean_text(title, max_len=100)
        if not clean_title:
            raise ValueError("Ad title is required")
        clean_url = validate_external_url(target_url)
        now_ms = int(time.time() * 1000)
        effective_start = starts_at_ms if starts_at_ms > 0 else now_ms
        effective_end = max(0, int(ends_at_ms))
        if effective_end > 0 and effective_end < effective_start:
            raise ValueError("End time must be after start time")

        ad_id = f"ad_{uuid.uuid4().hex[:10]}"
        filename, mime, width_px, height_px, is_gif, aspect_adjusted = process_and_save_ad_media(
            raw_media_bytes,
            slot=slot,
            ads_dir=self._ads_dir,
            ad_id=ad_id,
        )
        media_bytes = (self._ads_dir / filename).read_bytes()

        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> None:
                    with conn.cursor() as cur:
                        # Enforce one immediate active ad per slot at a time
                        if is_active and effective_start <= now_ms:
                            cur.execute(
                                "UPDATE app_ad_banners SET is_active = FALSE WHERE slot = %s AND is_active = TRUE",
                                (slot,),
                            )
                        cur.execute(
                            """
                            INSERT INTO app_ad_banners (
                                id, slot, title, target_url, media_filename, media_mime,
                                width_px, height_px, is_gif, starts_at_ms, ends_at_ms,
                                is_active, impressions, clicks, created_at_ms, media_bytes
                            ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, 0, 0, %s, %s)
                            """,
                            (
                                ad_id,
                                slot,
                                clean_title,
                                clean_url,
                                filename,
                                mime,
                                width_px,
                                height_px,
                                bool(is_gif),
                                effective_start,
                                effective_end,
                                bool(is_active),
                                now_ms,
                                media_bytes,
                            ),
                        )

                self._run_pg(_op)
            elif self._sqlite_conn is not None:
                if is_active and effective_start <= now_ms:
                    self._sqlite_conn.execute(
                        "UPDATE app_ad_banners SET is_active = 0 WHERE slot = ? AND is_active = 1",
                        (slot,),
                    )
                self._sqlite_conn.execute(
                    """
                    INSERT INTO app_ad_banners (
                        id, slot, title, target_url, media_filename, media_mime,
                        width_px, height_px, is_gif, starts_at_ms, ends_at_ms,
                        is_active, impressions, clicks, created_at_ms, media_bytes
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?)
                    """,
                    (
                        ad_id,
                        slot,
                        clean_title,
                        clean_url,
                        filename,
                        mime,
                        width_px,
                        height_px,
                        1 if is_gif else 0,
                        effective_start,
                        effective_end,
                        1 if is_active else 0,
                        now_ms,
                        media_bytes,
                    ),
                )
                self._sqlite_conn.commit()

        row = (
            ad_id,
            slot,
            clean_title,
            clean_url,
            filename,
            mime,
            width_px,
            height_px,
            bool(is_gif),
            effective_start,
            effective_end,
            bool(is_active),
            0,
            0,
            now_ms,
        )
        return self._row_to_ad(row, now_ms), aspect_adjusted

    def toggle_ad_banner(self, ad_id: str, is_active: bool) -> bool:
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        cur.execute("SELECT slot FROM app_ad_banners WHERE id = %s", (ad_id,))
                        row = cur.fetchone()
                        if row is None:
                            return False
                        slot = str(row[0])
                        if is_active:
                            cur.execute(
                                "UPDATE app_ad_banners SET is_active = FALSE WHERE slot = %s AND is_active = TRUE",
                                (slot,),
                            )
                        cur.execute(
                            "UPDATE app_ad_banners SET is_active = %s WHERE id = %s",
                            (bool(is_active), ad_id),
                        )
                        return cur.rowcount > 0

                return bool(self._run_pg(_op))
            if self._sqlite_conn is not None:
                row = self._sqlite_conn.execute(
                    "SELECT slot FROM app_ad_banners WHERE id = ?",
                    (ad_id,),
                ).fetchone()
                if row is None:
                    return False
                slot = str(row[0])
                if is_active:
                    self._sqlite_conn.execute(
                        "UPDATE app_ad_banners SET is_active = 0 WHERE slot = ? AND is_active = 1",
                        (slot,),
                    )
                cur = self._sqlite_conn.execute(
                    "UPDATE app_ad_banners SET is_active = ? WHERE id = ?",
                    (1 if is_active else 0, ad_id),
                )
                self._sqlite_conn.commit()
                return cur.rowcount > 0
        return False

    def delete_ad_banner(self, ad_id: str) -> bool:
        filename = ""
        deleted = False
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> tuple[bool, str]:
                    with conn.cursor() as cur:
                        cur.execute("SELECT media_filename FROM app_ad_banners WHERE id = %s", (ad_id,))
                        row = cur.fetchone()
                        if row is None:
                            return False, ""
                        fname = str(row[0])
                        cur.execute("DELETE FROM app_ad_banners WHERE id = %s", (ad_id,))
                        return cur.rowcount > 0, fname

                deleted, filename = self._run_pg(_op)
            elif self._sqlite_conn is not None:
                row = self._sqlite_conn.execute(
                    "SELECT media_filename FROM app_ad_banners WHERE id = ?",
                    (ad_id,),
                ).fetchone()
                if row is None:
                    return False
                filename = str(row[0])
                cur = self._sqlite_conn.execute("DELETE FROM app_ad_banners WHERE id = ?", (ad_id,))
                self._sqlite_conn.commit()
                deleted = cur.rowcount > 0

        if deleted and filename and _FILENAME_RE.match(filename):
            media_path = self._ads_dir / filename
            if media_path.is_file():
                try:
                    media_path.unlink()
                except OSError:
                    pass
        return deleted

    def record_ad_event(self, ad_id: str, event_type: str) -> bool:
        col = "clicks" if event_type == "click" else "impressions" if event_type == "impression" else ""
        if not col:
            return False
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        cur.execute(
                            f"UPDATE app_ad_banners SET {col} = {col} + 1 WHERE id = %s",
                            (ad_id,),
                        )
                        return cur.rowcount > 0

                return bool(self._run_pg(_op))
            if self._sqlite_conn is not None:
                cur = self._sqlite_conn.execute(
                    f"UPDATE app_ad_banners SET {col} = {col} + 1 WHERE id = ?",
                    (ad_id,),
                )
                self._sqlite_conn.commit()
                return cur.rowcount > 0
        return False

    def list_ads(self) -> list[dict[str, Any]]:
        now_ms = int(time.time() * 1000)
        with self._lock:
            rows = self._query_ads_locked()
        return [self._row_to_ad(r, now_ms) for r in rows]

    def _query_ads_locked(self) -> list[tuple[Any, ...]]:
        sql = (
            "SELECT id, slot, title, target_url, media_filename, media_mime, "
            "width_px, height_px, is_gif, starts_at_ms, ends_at_ms, is_active, "
            "impressions, clicks, created_at_ms FROM app_ad_banners ORDER BY created_at_ms DESC"
        )
        if self._is_postgres:
            def _op(conn: Any) -> list[tuple[Any, ...]]:
                with conn.cursor() as cur:
                    cur.execute(sql)
                    return list(cur.fetchall())

            return self._run_pg(_op)
        if self._sqlite_conn is not None:
            return list(self._sqlite_conn.execute(sql).fetchall())
        return []

    def _row_to_ad(self, row: tuple[Any, ...], now_ms: int) -> dict[str, Any]:
        starts_ms = int(row[9])
        ends_ms = int(row[10])
        active_flag = bool(row[11])
        if not active_flag:
            live_status = "paused"
        elif starts_ms > now_ms:
            live_status = "scheduled"
        elif ends_ms > 0 and ends_ms < now_ms:
            live_status = "expired"
        else:
            live_status = "live"
        return {
            "id": str(row[0]),
            "slot": str(row[1]),
            "title": str(row[2]),
            "target_url": str(row[3]),
            "media_filename": str(row[4]),
            "media_url": f"/api/ads/media/{row[4]}",
            "media_mime": str(row[5]),
            "width_px": int(row[6]),
            "height_px": int(row[7]),
            "is_gif": bool(row[8]),
            "starts_at_ms": starts_ms,
            "ends_at_ms": ends_ms,
            "is_active": active_flag,
            "impressions": int(row[12]),
            "clicks": int(row[13]),
            "created_at_ms": int(row[14]),
            "live_status": live_status,
        }

    def get_public_feed(self, version_code: int = 0) -> dict[str, Any]:
        """Return currently active announcements, max 1 ad per slot, and live config."""
        now_ms = int(time.time() * 1000)
        with self._lock:
            cfg = self._get_config_map_locked()
            ann_rows = self._query_announcements_locked()
            ad_rows = self._query_ads_locked()

        active_announcements: list[dict[str, Any]] = []
        for row in ann_rows:
            ann = self._row_to_announcement(row, now_ms)
            if ann["live_status"] != "live":
                continue
            min_v = ann["min_version_code"]
            max_v = ann["max_version_code"]
            if version_code > 0:
                if min_v > 0 and version_code < min_v:
                    continue
                if max_v > 0 and version_code > max_v:
                    continue
            active_announcements.append(ann)

        home_provider = (cfg.get("home_top_ad_provider", "custom") or "custom").strip().lower()
        if home_provider not in {"custom", "admob", "off"}:
            home_provider = "custom"
        home_unit_id = (cfg.get("home_top_admob_unit_id", "") or "").strip()
        home_format = (cfg.get("home_top_admob_format", "native") or "native").strip().lower()

        bottom_provider = (cfg.get("global_bottom_ad_provider", "custom") or "custom").strip().lower()
        if bottom_provider not in {"custom", "admob", "off"}:
            bottom_provider = "custom"
        bottom_unit_id = (cfg.get("global_bottom_admob_unit_id", "") or "").strip()
        bottom_format = (cfg.get("global_bottom_admob_format", "anchored_adaptive") or "anchored_adaptive").strip().lower()

        home_top_ad: dict[str, Any] | None = None
        global_bottom_ad: dict[str, Any] | None = None
        for row in ad_rows:
            ad = self._row_to_ad(row, now_ms)
            if ad["live_status"] != "live":
                continue
            if self.resolve_media_path(ad["media_filename"]) is None:
                continue
            if ad["slot"] == "home_top" and home_provider == "custom" and home_top_ad is None:
                home_top_ad = ad
            elif ad["slot"] == "global_bottom" and bottom_provider == "custom" and global_bottom_ad is None:
                global_bottom_ad = ad
            if home_top_ad is not None and global_bottom_ad is not None:
                break

        try:
            min_ver = max(0, int(cfg.get("min_supported_version_code", "0") or 0))
        except ValueError:
            min_ver = 0

        return {
            "generated_at_ms": now_ms,
            "min_supported_version_code": min_ver,
            "advertise_text": cfg.get("advertise_text", DEFAULT_ADVERTISE_TEXT) or DEFAULT_ADVERTISE_TEXT,
            "server_url": (cfg.get("server_url", "") or "").strip(),
            "announcements": active_announcements,
            "ads": {
                "home_top": home_top_ad,
                "global_bottom": global_bottom_ad,
            },
            "ad_configs": {
                "home_top": {
                    "provider": home_provider,
                    "admob_unit_id": home_unit_id,
                    "admob_format": home_format,
                },
                "global_bottom": {
                    "provider": bottom_provider,
                    "admob_unit_id": bottom_unit_id,
                    "admob_format": bottom_format,
                },
            },
        }

    def resolve_media_path(self, filename: str) -> Path | None:
        if not _FILENAME_RE.match(filename):
            return None
        ads_root = self._ads_dir.resolve()
        path = (self._ads_dir / filename).resolve()
        if path.parent != ads_root:
            return None
        if path.is_file():
            return path

        # Restore from DB media_bytes when ephemeral container disk was reset
        raw_bytes: bytes | None = None
        with self._lock:
            if self._is_postgres:
                def _op(conn: Any) -> bytes | None:
                    with conn.cursor() as cur:
                        cur.execute(
                            "SELECT media_bytes FROM app_ad_banners WHERE media_filename = %s LIMIT 1",
                            (filename,),
                        )
                        row = cur.fetchone()
                        return bytes(row[0]) if row and row[0] is not None else None

                raw_bytes = self._run_pg(_op)
            elif self._sqlite_conn is not None:
                row = self._sqlite_conn.execute(
                    "SELECT media_bytes FROM app_ad_banners WHERE media_filename = ? LIMIT 1",
                    (filename,),
                ).fetchone()
                raw_bytes = bytes(row[0]) if row and row[0] is not None else None

        if raw_bytes:
            self._ads_dir.mkdir(parents=True, exist_ok=True)
            path.write_bytes(raw_bytes)
            return path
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
