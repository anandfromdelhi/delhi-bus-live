from __future__ import annotations

from datetime import datetime, timedelta, timezone
from pathlib import Path
import sqlite3
import threading
import time
from typing import Any, Callable

try:
    import psycopg
except ImportError:  # pragma: no cover - optional when running SQLite-only locally
    psycopg = None  # type: ignore[assignment]

IST = timezone(timedelta(hours=5, minutes=30))
DAILY_LIMIT = 2
MONTHLY_LIMIT = 5
MAX_WORDS = 200
VALID_STATUSES = {"New", "Planned", "Rewarded"}


class FeedbackRateLimitError(ValueError):
    """Raised when a user exceeds the daily or monthly feedback quota."""

    def __init__(self, message: str, quota: dict[str, int]) -> None:
        super().__init__(message)
        self.quota = quota


class AppFeedbackRepository:
    """Stores user ideas/complaints and admin notes in Postgres or SQLite."""

    def __init__(self, database_url: str = "", sqlite_path: Path | None = None) -> None:
        self._database_url = (database_url or "").strip()
        self._sqlite_path = sqlite_path or (Path(__file__).resolve().parent.parent / "data" / "app_feedback.db")
        self._lock = threading.RLock()
        self._pg_conn: Any = None
        self._sqlite_conn: sqlite3.Connection | None = None
        self._is_postgres = bool(self._database_url and self._database_url.startswith("postgres"))
        self._init_storage()

    @property
    def backend_name(self) -> str:
        return "postgres" if self._is_postgres else "sqlite"

    def _pg_dsn(self) -> str:
        if self._database_url.startswith("postgres://"):
            return "postgresql://" + self._database_url[len("postgres://") :]
        return self._database_url

    def _ensure_pg_conn(self) -> None:
        if psycopg is None:
            raise RuntimeError("psycopg is required for PostgreSQL feedback storage")
        if self._pg_conn is not None and not self._pg_conn.closed:
            return
        self._pg_conn = psycopg.connect(self._pg_dsn(), autocommit=True)

    def _run_pg(self, fn: Callable[[Any], Any]) -> Any:
        last_exc: Exception | None = None
        for attempt in range(2):
            try:
                self._ensure_pg_conn()
                return fn(self._pg_conn)
            except Exception as exc:
                last_exc = exc
                if self._pg_conn is not None:
                    try:
                        self._pg_conn.close()
                    except Exception:
                        pass
                    self._pg_conn = None
                if attempt == 0:
                    continue
                raise
        raise last_exc  # pragma: no cover

    def _init_storage(self) -> None:
        with self._lock:
            if self._is_postgres:
                def _init(conn: Any) -> None:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            CREATE TABLE IF NOT EXISTS app_feedback (
                                id SERIAL PRIMARY KEY,
                                user_id TEXT NOT NULL,
                                name TEXT NOT NULL,
                                email TEXT NOT NULL DEFAULT '',
                                phone TEXT NOT NULL DEFAULT '',
                                message TEXT NOT NULL,
                                word_count INTEGER NOT NULL DEFAULT 0,
                                source TEXT NOT NULL DEFAULT 'app',
                                bookmarked BOOLEAN NOT NULL DEFAULT FALSE,
                                status TEXT NOT NULL DEFAULT 'New',
                                created_day TEXT NOT NULL,
                                created_month TEXT NOT NULL,
                                created_at BIGINT NOT NULL
                            )
                            """
                        )
                        cur.execute(
                            "CREATE INDEX IF NOT EXISTS idx_app_feedback_user_day ON app_feedback (user_id, created_day)"
                        )
                        cur.execute(
                            "CREATE INDEX IF NOT EXISTS idx_app_feedback_user_month ON app_feedback (user_id, created_month)"
                        )

                self._run_pg(_init)
            else:
                self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
                self._sqlite_conn = sqlite3.connect(str(self._sqlite_path), check_same_thread=False)
                self._sqlite_conn.execute(
                    """
                    CREATE TABLE IF NOT EXISTS app_feedback (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        user_id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        email TEXT NOT NULL DEFAULT '',
                        phone TEXT NOT NULL DEFAULT '',
                        message TEXT NOT NULL,
                        word_count INTEGER NOT NULL DEFAULT 0,
                        source TEXT NOT NULL DEFAULT 'app',
                        bookmarked INTEGER NOT NULL DEFAULT 0,
                        status TEXT NOT NULL DEFAULT 'New',
                        created_day TEXT NOT NULL,
                        created_month TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    )
                    """
                )
                self._sqlite_conn.execute(
                    "CREATE INDEX IF NOT EXISTS idx_app_feedback_user_day ON app_feedback (user_id, created_day)"
                )
                self._sqlite_conn.execute(
                    "CREATE INDEX IF NOT EXISTS idx_app_feedback_user_month ON app_feedback (user_id, created_month)"
                )
                self._sqlite_conn.commit()

    @staticmethod
    def _ist_keys(now_ist: datetime | None = None) -> tuple[str, str]:
        dt = now_ist or datetime.now(IST)
        return dt.strftime("%Y-%m-%d"), dt.strftime("%Y-%m")

    @staticmethod
    def count_words(text: str) -> int:
        return len([w for w in text.strip().split() if w])

    def get_quota(self, user_id: str, now_ist: datetime | None = None) -> dict[str, int]:
        day_key, month_key = self._ist_keys(now_ist)
        with self._lock:
            if self._is_postgres:
                def _q(conn: Any) -> tuple[int, int]:
                    with conn.cursor() as cur:
                        cur.execute(
                            "SELECT COUNT(*) FROM app_feedback WHERE user_id = %s AND created_day = %s AND source = 'app'",
                            (user_id, day_key),
                        )
                        d_cnt = int(cur.fetchone()[0])
                        cur.execute(
                            "SELECT COUNT(*) FROM app_feedback WHERE user_id = %s AND created_month = %s AND source = 'app'",
                            (user_id, month_key),
                        )
                        m_cnt = int(cur.fetchone()[0])
                        return d_cnt, m_cnt

                daily_used, monthly_used = self._run_pg(_q)
            else:
                assert self._sqlite_conn is not None
                daily_used = int(
                    self._sqlite_conn.execute(
                        "SELECT COUNT(*) FROM app_feedback WHERE user_id = ? AND created_day = ? AND source = 'app'",
                        (user_id, day_key),
                    ).fetchone()[0]
                )
                monthly_used = int(
                    self._sqlite_conn.execute(
                        "SELECT COUNT(*) FROM app_feedback WHERE user_id = ? AND created_month = ? AND source = 'app'",
                        (user_id, month_key),
                    ).fetchone()[0]
                )
        return {
            "daily_used": daily_used,
            "daily_limit": DAILY_LIMIT,
            "daily_remaining": max(0, DAILY_LIMIT - daily_used),
            "monthly_used": monthly_used,
            "monthly_limit": MONTHLY_LIMIT,
            "monthly_remaining": max(0, MONTHLY_LIMIT - monthly_used),
        }

    def submit_feedback(
        self,
        *,
        user_id: str,
        name: str,
        email: str,
        phone: str,
        message: str,
        now_ist: datetime | None = None,
    ) -> tuple[dict[str, Any], dict[str, int]]:
        day_key, month_key = self._ist_keys(now_ist)
        word_count = self.count_words(message)
        if word_count <= 0:
            raise ValueError("Please enter a suggestion or complaint.")
        if word_count > MAX_WORDS:
            raise ValueError(f"Please keep your suggestion within {MAX_WORDS} words.")
        if not name.strip():
            raise ValueError("Please enter your name.")
        if not email.strip() and not phone.strip():
            raise ValueError("Please provide either an email address or a phone number.")

        with self._lock:
            quota = self.get_quota(user_id, now_ist=now_ist)
            if quota["daily_used"] >= DAILY_LIMIT:
                raise FeedbackRateLimitError(
                    f"Daily limit reached ({DAILY_LIMIT} submissions per day). Please try again tomorrow.",
                    quota,
                )
            if quota["monthly_used"] >= MONTHLY_LIMIT:
                raise FeedbackRateLimitError(
                    f"Monthly limit reached ({MONTHLY_LIMIT} submissions per month). Please try again next month.",
                    quota,
                )

            now_ts = int(time.time())
            row = self._insert_row(
                user_id=user_id.strip(),
                name=name.strip(),
                email=email.strip(),
                phone=phone.strip(),
                message=message.strip(),
                word_count=word_count,
                source="app",
                bookmarked=False,
                status="New",
                created_day=day_key,
                created_month=month_key,
                created_at=now_ts,
            )
            updated_quota = self.get_quota(user_id, now_ist=now_ist)
            return row, updated_quota

    def add_admin_note(
        self,
        *,
        name: str,
        message: str,
        email: str = "",
        phone: str = "",
        status: str = "New",
        bookmarked: bool = False,
    ) -> dict[str, Any]:
        day_key, month_key = self._ist_keys()
        word_count = self.count_words(message)
        clean_status = status if status in VALID_STATUSES else "New"
        with self._lock:
            return self._insert_row(
                user_id="admin",
                name=(name.strip() or "Admin Note"),
                email=email.strip(),
                phone=phone.strip(),
                message=message.strip(),
                word_count=word_count,
                source="admin",
                bookmarked=bookmarked,
                status=clean_status,
                created_day=day_key,
                created_month=month_key,
                created_at=int(time.time()),
            )

    def _insert_row(
        self,
        *,
        user_id: str,
        name: str,
        email: str,
        phone: str,
        message: str,
        word_count: int,
        source: str,
        bookmarked: bool,
        status: str,
        created_day: str,
        created_month: str,
        created_at: int,
    ) -> dict[str, Any]:
        if self._is_postgres:
            def _ins(conn: Any) -> dict[str, Any]:
                with conn.cursor() as cur:
                    cur.execute(
                        """
                        INSERT INTO app_feedback (
                            user_id, name, email, phone, message, word_count,
                            source, bookmarked, status, created_day, created_month, created_at
                        ) VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s, %s)
                        RETURNING id, user_id, name, email, phone, message, word_count,
                                  source, bookmarked, status, created_day, created_month, created_at
                        """,
                        (
                            user_id, name, email, phone, message, word_count,
                            source, bookmarked, status, created_day, created_month, created_at,
                        ),
                    )
                    return self._row_to_dict(cur.fetchone())

            return self._run_pg(_ins)
        assert self._sqlite_conn is not None
        cur = self._sqlite_conn.execute(
            """
            INSERT INTO app_feedback (
                user_id, name, email, phone, message, word_count,
                source, bookmarked, status, created_day, created_month, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                user_id, name, email, phone, message, word_count,
                source, int(bookmarked), status, created_day, created_month, created_at,
            ),
        )
        self._sqlite_conn.commit()
        row = self._sqlite_conn.execute(
            """
            SELECT id, user_id, name, email, phone, message, word_count,
                   source, bookmarked, status, created_day, created_month, created_at
            FROM app_feedback WHERE id = ?
            """,
            (cur.lastrowid,),
        ).fetchone()
        return self._row_to_dict(row)

    def list_feedback(self, filter_mode: str = "all", query: str = "") -> list[dict[str, Any]]:
        q_lower = query.strip().lower()
        with self._lock:
            if self._is_postgres:
                def _fetch(conn: Any) -> list[Any]:
                    with conn.cursor() as cur:
                        if filter_mode == "bookmarked":
                            cur.execute(
                                """
                                SELECT id, user_id, name, email, phone, message, word_count,
                                       source, bookmarked, status, created_day, created_month, created_at
                                FROM app_feedback
                                WHERE bookmarked = TRUE
                                ORDER BY created_at DESC, id DESC
                                """
                            )
                        else:
                            cur.execute(
                                """
                                SELECT id, user_id, name, email, phone, message, word_count,
                                       source, bookmarked, status, created_day, created_month, created_at
                                FROM app_feedback
                                ORDER BY created_at DESC, id DESC
                                """
                            )
                        return cur.fetchall()

                rows = self._run_pg(_fetch)
            else:
                assert self._sqlite_conn is not None
                if filter_mode == "bookmarked":
                    rows = self._sqlite_conn.execute(
                        """
                        SELECT id, user_id, name, email, phone, message, word_count,
                               source, bookmarked, status, created_day, created_month, created_at
                        FROM app_feedback
                        WHERE bookmarked = 1
                        ORDER BY created_at DESC, id DESC
                        """
                    ).fetchall()
                else:
                    rows = self._sqlite_conn.execute(
                        """
                        SELECT id, user_id, name, email, phone, message, word_count,
                               source, bookmarked, status, created_day, created_month, created_at
                        FROM app_feedback
                        ORDER BY created_at DESC, id DESC
                        """
                    ).fetchall()
        items = [self._row_to_dict(r) for r in rows]
        if q_lower:
            items = [
                it for it in items
                if q_lower in it["name"].lower()
                or q_lower in it["message"].lower()
                or q_lower in it["email"].lower()
                or q_lower in it["phone"].lower()
                or q_lower in it["status"].lower()
            ]
        return items

    def update_feedback(
        self,
        feedback_id: int,
        *,
        bookmarked: bool | None = None,
        status: str | None = None,
    ) -> dict[str, Any] | None:
        with self._lock:
            if self._is_postgres:
                def _upd(conn: Any) -> dict[str, Any] | None:
                    sets: list[str] = []
                    params: list[Any] = []
                    if bookmarked is not None:
                        sets.append("bookmarked = %s")
                        params.append(bool(bookmarked))
                    if status is not None and status in VALID_STATUSES:
                        sets.append("status = %s")
                        params.append(status)
                    if not sets:
                        return None
                    params.append(feedback_id)
                    with conn.cursor() as cur:
                        cur.execute(
                            f"""
                            UPDATE app_feedback SET {', '.join(sets)}
                            WHERE id = %s
                            RETURNING id, user_id, name, email, phone, message, word_count,
                                      source, bookmarked, status, created_day, created_month, created_at
                            """,
                            tuple(params),
                        )
                        row = cur.fetchone()
                        return self._row_to_dict(row) if row else None

                return self._run_pg(_upd)
            assert self._sqlite_conn is not None
            sets_sql: list[str] = []
            params_sql: list[Any] = []
            if bookmarked is not None:
                sets_sql.append("bookmarked = ?")
                params_sql.append(int(bool(bookmarked)))
            if status is not None and status in VALID_STATUSES:
                sets_sql.append("status = ?")
                params_sql.append(status)
            if not sets_sql:
                return None
            params_sql.append(feedback_id)
            self._sqlite_conn.execute(
                f"UPDATE app_feedback SET {', '.join(sets_sql)} WHERE id = ?",
                tuple(params_sql),
            )
            self._sqlite_conn.commit()
            row = self._sqlite_conn.execute(
                """
                SELECT id, user_id, name, email, phone, message, word_count,
                       source, bookmarked, status, created_day, created_month, created_at
                FROM app_feedback WHERE id = ?
                """,
                (feedback_id,),
            ).fetchone()
            return self._row_to_dict(row) if row else None

    def delete_feedback(self, feedback_id: int) -> bool:
        with self._lock:
            if self._is_postgres:
                def _del(conn: Any) -> bool:
                    with conn.cursor() as cur:
                        cur.execute("DELETE FROM app_feedback WHERE id = %s", (feedback_id,))
                        return cur.rowcount > 0

                return self._run_pg(_del)
            assert self._sqlite_conn is not None
            cur = self._sqlite_conn.execute("DELETE FROM app_feedback WHERE id = ?", (feedback_id,))
            self._sqlite_conn.commit()
            return cur.rowcount > 0

    @staticmethod
    def _row_to_dict(r: Any) -> dict[str, Any]:
        return {
            "id": int(r[0]),
            "user_id": str(r[1]),
            "name": str(r[2]),
            "email": str(r[3] or ""),
            "phone": str(r[4] or ""),
            "message": str(r[5]),
            "word_count": int(r[6]),
            "source": str(r[7] or "app"),
            "bookmarked": bool(r[8]),
            "status": str(r[9] or "New"),
            "created_day": str(r[10]),
            "created_month": str(r[11]),
            "created_at": int(r[12]),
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
