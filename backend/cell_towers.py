"""Crowdsourced cell-tower storage backed by external PostgreSQL (or SQLite fallback)."""

from dataclasses import dataclass
import logging
from pathlib import Path
import sqlite3
import threading
import time
from typing import Any, Callable, Iterable

from backend.geo import approx_dist_m

logger = logging.getLogger(__name__)

_VALID_KEY_PREFIXES = ("LTE:", "NR:", "WCDMA:", "GSM:")
# Delhi NCR bounding box to reject corrupted/out-of-region coordinates
_MIN_LAT, _MAX_LAT = 28.20, 29.05
_MIN_LON, _MAX_LON = 76.75, 77.65
_MAX_SPREAD_M = 2500.0
_MIN_SPREAD_M = 100.0
_MAX_OUTLIER_SHIFT_M = 2500.0
_MAX_STOPS_PER_TOWER = 10

_INDIA_OPERATOR_BY_PLMN: dict[str, str] = {
    # Reliance Jio
    "405-840": "Jio",
    "405-854": "Jio",
    "405-855": "Jio",
    "405-856": "Jio",
    "405-857": "Jio",
    "405-858": "Jio",
    "405-859": "Jio",
    "405-860": "Jio",
    "405-861": "Jio",
    "405-862": "Jio",
    "405-863": "Jio",
    "405-864": "Jio",
    "405-865": "Jio",
    "405-866": "Jio",
    "405-867": "Jio",
    "405-868": "Jio",
    "405-869": "Jio",
    "405-870": "Jio",
    "405-871": "Jio",
    "405-872": "Jio",
    "405-873": "Jio",
    "405-874": "Jio",
    # Bharti Airtel
    "404-02": "Airtel",
    "404-03": "Airtel",
    "404-10": "Airtel",
    "404-16": "Airtel",
    "404-31": "Airtel",
    "404-40": "Airtel",
    "404-45": "Airtel",
    "404-49": "Airtel",
    "404-70": "Airtel",
    "404-90": "Airtel",
    "404-92": "Airtel",
    "404-93": "Airtel",
    "404-94": "Airtel",
    "404-95": "Airtel",
    "404-96": "Airtel",
    "404-97": "Airtel",
    "404-98": "Airtel",
    # Vodafone Idea (Vi)
    "404-01": "Vi",
    "404-05": "Vi",
    "404-11": "Vi",
    "404-13": "Vi",
    "404-15": "Vi",
    "404-20": "Vi",
    "404-22": "Vi",
    "404-24": "Vi",
    "404-27": "Vi",
    "404-30": "Vi",
    "404-43": "Vi",
    "404-46": "Vi",
    "404-60": "Vi",
    "404-84": "Vi",
    "404-86": "Vi",
    "404-88": "Vi",
    "405-66": "Vi",
    "405-67": "Vi",
    "405-70": "Vi",
    "405-750": "Vi",
    "405-751": "Vi",
    "405-752": "Vi",
    "405-753": "Vi",
    "405-754": "Vi",
    "405-755": "Vi",
    "405-756": "Vi",
    "405-799": "Vi",
    # MTNL Delhi
    "404-68": "MTNL Delhi",
    "404-69": "MTNL Delhi",
    # BSNL
    "404-34": "BSNL",
    "404-38": "BSNL",
    "404-51": "BSNL",
    "404-53": "BSNL",
    "404-54": "BSNL",
    "404-55": "BSNL",
    "404-57": "BSNL",
    "404-58": "BSNL",
    "404-59": "BSNL",
    "404-62": "BSNL",
    "404-64": "BSNL",
    "404-66": "BSNL",
    "404-71": "BSNL",
    "404-72": "BSNL",
    "404-73": "BSNL",
    "404-74": "BSNL",
    "404-75": "BSNL",
    "404-76": "BSNL",
    "404-77": "BSNL",
    "404-78": "BSNL",
    "404-79": "BSNL",
    "404-80": "BSNL",
    "404-81": "BSNL",
}


def parse_cell_key(cell_key: str) -> dict[str, str]:
    """Decode `<RAT>:<MCC>-<MNC>-<TAC/LAC>-<CID>` into structured metadata."""
    rat, _, rest = cell_key.partition(":")
    parts = rest.split("-")
    mcc = parts[0] if len(parts) >= 1 else ""
    mnc = parts[1] if len(parts) >= 2 else ""
    area_code = parts[2] if len(parts) >= 3 else ""
    cell_id = "-".join(parts[3:]) if len(parts) >= 4 else ""
    plmn = f"{mcc}-{mnc}" if mcc and mnc else ""
    operator = _INDIA_OPERATOR_BY_PLMN.get(plmn)
    if not operator and mnc.isdigit():
        # Try zero-padded / unpadded 2-digit MNC normalization (e.g. 02 vs 2)
        operator = _INDIA_OPERATOR_BY_PLMN.get(f"{mcc}-{int(mnc):02d}")
    return {
        "rat": rat or "UNKNOWN",
        "mcc": mcc,
        "mnc": mnc,
        "operator": operator or (f"PLMN {plmn}" if plmn else "Unknown"),
        "area_code": area_code,
        "cell_id": cell_id,
    }


@dataclass(frozen=True)
class CellTowerPayload:
    key: str
    mean_lat: float
    mean_lon: float
    spread_radius_m: float
    sample_count: int
    last_seen_ms: int
    stop_ids: list[str]


def _is_valid_cell_record(rec: CellTowerPayload) -> bool:
    if not rec.key or len(rec.key) > 64 or not rec.key.startswith(_VALID_KEY_PREFIXES):
        return False
    if not (_MIN_LAT <= rec.mean_lat <= _MAX_LAT and _MIN_LON <= rec.mean_lon <= _MAX_LON):
        return False
    if rec.spread_radius_m <= 0.0 or rec.spread_radius_m > 10_000.0:
        return False
    return True


class CellTowerRepository:
    """Thread-safe repository storing crowdsourced cell-tower centroids and stop links."""

    def __init__(self, database_url: str = "", sqlite_path: Path | None = None) -> None:
        self._database_url = database_url.strip()
        self._is_postgres = self._database_url.startswith(("postgres://", "postgresql://"))
        self._sqlite_path = sqlite_path or Path("data/cell_towers.db")
        self._lock = threading.Lock()
        self._pg_conn = None
        self._sqlite_conn: sqlite3.Connection | None = None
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
                        CREATE TABLE IF NOT EXISTS cell_towers (
                            cell_key TEXT PRIMARY KEY,
                            mean_lat DOUBLE PRECISION NOT NULL,
                            mean_lon DOUBLE PRECISION NOT NULL,
                            spread_radius_m DOUBLE PRECISION NOT NULL,
                            sample_count INTEGER NOT NULL,
                            updated_at BIGINT NOT NULL
                        )
                        """
                    )
                    cur.execute(
                        """
                        CREATE TABLE IF NOT EXISTS cell_tower_stops (
                            cell_key TEXT NOT NULL REFERENCES cell_towers(cell_key) ON DELETE CASCADE,
                            stop_id TEXT NOT NULL,
                            PRIMARY KEY (cell_key, stop_id)
                        )
                        """
                    )
                    cur.execute(
                        "CREATE INDEX IF NOT EXISTS idx_cell_tower_stops_stop_id ON cell_tower_stops(stop_id)"
                    )
                logger.info("CellTowerRepository connected to external PostgreSQL database.")
                return
            except Exception as exc:
                logger.exception(
                    "Failed to connect to external PostgreSQL (%s); falling back to SQLite.", exc
                )
                self._is_postgres = False
                self._pg_conn = None

        self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
        self._sqlite_conn = sqlite3.connect(str(self._sqlite_path), check_same_thread=False)
        self._sqlite_conn.execute("PRAGMA journal_mode=WAL")
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS cell_towers (
                cell_key TEXT PRIMARY KEY,
                mean_lat REAL NOT NULL,
                mean_lon REAL NOT NULL,
                spread_radius_m REAL NOT NULL,
                sample_count INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """
        )
        self._sqlite_conn.execute(
            """
            CREATE TABLE IF NOT EXISTS cell_tower_stops (
                cell_key TEXT NOT NULL,
                stop_id TEXT NOT NULL,
                PRIMARY KEY (cell_key, stop_id)
            )
            """
        )
        self._sqlite_conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_cell_tower_stops_stop_id ON cell_tower_stops(stop_id)"
        )
        self._sqlite_conn.commit()
        logger.info("CellTowerRepository using local SQLite at %s", self._sqlite_path)

    def _ensure_pg_conn(self) -> None:
        if not self._is_postgres:
            return
        if self._pg_conn is None or self._pg_conn.closed:
            import psycopg

            self._pg_conn = psycopg.connect(self._pg_dsn(), autocommit=True)

    def _run_pg(self, fn: Callable[[Any], Any]) -> Any:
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

    def merge_observations(
        self,
        records: Iterable[CellTowerPayload],
        valid_stop_ids: set[str] | frozenset[str] | None = None,
    ) -> tuple[int, int]:
        """Validate and merge crowdsourced cell-tower observations. Returns (accepted, rejected)."""
        accepted = 0
        rejected = 0
        now_ms = int(time.time() * 1000)

        with self._lock:
            for rec in records:
                if not _is_valid_cell_record(rec):
                    rejected += 1
                    continue

                filtered_stops = [
                    sid
                    for sid in dict.fromkeys(rec.stop_ids)
                    if sid and (valid_stop_ids is None or sid in valid_stop_ids)
                ][:_MAX_STOPS_PER_TOWER]

                clamped_spread = max(_MIN_SPREAD_M, min(_MAX_SPREAD_M, rec.spread_radius_m))
                upload_weight = max(1, min(10, rec.sample_count))

                existing = self._get_tower_locked(rec.key)
                if existing is None:
                    self._upsert_tower_locked(
                        cell_key=rec.key,
                        mean_lat=rec.mean_lat,
                        mean_lon=rec.mean_lon,
                        spread_radius_m=clamped_spread,
                        sample_count=upload_weight,
                        updated_at=now_ms,
                        stop_ids=filtered_stops,
                    )
                    accepted += 1
                    continue

                ex_lat, ex_lon, ex_spread, ex_count, ex_stops = existing
                shift_m = approx_dist_m(ex_lat, ex_lon, rec.mean_lat, rec.mean_lon)
                if ex_count >= 5 and shift_m > _MAX_OUTLIER_SHIFT_M:
                    rejected += 1
                    continue

                eff_n = float(min(ex_count, 100))
                w = float(upload_weight)
                new_lat = (ex_lat * eff_n + rec.mean_lat * w) / (eff_n + w)
                new_lon = (ex_lon * eff_n + rec.mean_lon * w) / (eff_n + w)
                new_spread = max(
                    _MIN_SPREAD_M,
                    min(_MAX_SPREAD_M, (ex_spread * eff_n + max(clamped_spread, shift_m) * w) / (eff_n + w)),
                )
                merged_stops = list(dict.fromkeys(ex_stops + filtered_stops))[:_MAX_STOPS_PER_TOWER]

                self._upsert_tower_locked(
                    cell_key=rec.key,
                    mean_lat=new_lat,
                    mean_lon=new_lon,
                    spread_radius_m=new_spread,
                    sample_count=min(100_000, ex_count + upload_weight),
                    updated_at=now_ms,
                    stop_ids=merged_stops,
                )
                accepted += 1

            if self._sqlite_conn is not None:
                self._sqlite_conn.commit()

        return accepted, rejected

    def get_towers_for_stops(self, stop_ids: list[str], limit: int = 250) -> list[dict]:
        """Fetch cell towers linked to any of the given route stop_ids."""
        clean_ids = list(dict.fromkeys(s.strip() for s in stop_ids if s.strip()))[:120]
        if not clean_ids:
            return []

        with self._lock:
            if self._is_postgres:
                def _query(conn: Any) -> tuple[list[Any], dict[str, list[str]]]:
                    with conn.cursor() as cur:
                        cur.execute(
                            """
                            SELECT t.cell_key, t.mean_lat, t.mean_lon, t.spread_radius_m, t.sample_count, t.updated_at
                            FROM cell_towers t
                            WHERE t.cell_key IN (
                                SELECT DISTINCT cell_key FROM cell_tower_stops WHERE stop_id = ANY(%s)
                            )
                            ORDER BY t.sample_count DESC, t.updated_at DESC
                            LIMIT %s
                            """,
                            (clean_ids, limit),
                        )
                        fetched_rows = cur.fetchall()
                        if not fetched_rows:
                            return [], {}
                        keys = [r[0] for r in fetched_rows]
                        cur.execute(
                            "SELECT cell_key, stop_id FROM cell_tower_stops WHERE cell_key = ANY(%s)",
                            (keys,),
                        )
                        stops_by_key: dict[str, list[str]] = {}
                        for ck, sid in cur.fetchall():
                            stops_by_key.setdefault(ck, []).append(sid)
                        return fetched_rows, stops_by_key

                rows, stop_map = self._run_pg(_query)
                if not rows:
                    return []
            else:
                assert self._sqlite_conn is not None
                placeholders = ",".join("?" for _ in clean_ids)
                rows = self._sqlite_conn.execute(
                    f"""
                    SELECT t.cell_key, t.mean_lat, t.mean_lon, t.spread_radius_m, t.sample_count, t.updated_at
                    FROM cell_towers t
                    WHERE t.cell_key IN (
                        SELECT DISTINCT cell_key FROM cell_tower_stops WHERE stop_id IN ({placeholders})
                    )
                    ORDER BY t.sample_count DESC, t.updated_at DESC
                    LIMIT ?
                    """,
                    (*clean_ids, limit),
                ).fetchall()
                if not rows:
                    return []
                keys = [r[0] for r in rows]
                k_ph = ",".join("?" for _ in keys)
                stop_map = {}
                for ck, sid in self._sqlite_conn.execute(
                    f"SELECT cell_key, stop_id FROM cell_tower_stops WHERE cell_key IN ({k_ph})",
                    tuple(keys),
                ).fetchall():
                    stop_map.setdefault(ck, []).append(sid)

            return [
                {
                    "key": r[0],
                    "mean_lat": round(float(r[1]), 6),
                    "mean_lon": round(float(r[2]), 6),
                    "spread_radius_m": round(float(r[3]), 1),
                    "sample_count": int(r[4]),
                    "last_seen_ms": int(r[5]),
                    "stop_ids": stop_map.get(r[0], []),
                }
                for r in rows
            ]

    def _get_tower_locked(
        self, cell_key: str
    ) -> tuple[float, float, float, int, list[str]] | None:
        if self._is_postgres:
            def _fetch(conn: Any) -> tuple[float, float, float, int, list[str]] | None:
                with conn.cursor() as cur:
                    cur.execute(
                        "SELECT mean_lat, mean_lon, spread_radius_m, sample_count FROM cell_towers WHERE cell_key = %s",
                        (cell_key,),
                    )
                    row = cur.fetchone()
                    if row is None:
                        return None
                    cur.execute("SELECT stop_id FROM cell_tower_stops WHERE cell_key = %s", (cell_key,))
                    stops = [s[0] for s in cur.fetchall()]
                    return float(row[0]), float(row[1]), float(row[2]), int(row[3]), stops

            return self._run_pg(_fetch)

        assert self._sqlite_conn is not None
        row = self._sqlite_conn.execute(
            "SELECT mean_lat, mean_lon, spread_radius_m, sample_count FROM cell_towers WHERE cell_key = ?",
            (cell_key,),
        ).fetchone()
        if row is None:
            return None
        stops = [
            s[0]
            for s in self._sqlite_conn.execute(
                "SELECT stop_id FROM cell_tower_stops WHERE cell_key = ?", (cell_key,)
            ).fetchall()
        ]
        return float(row[0]), float(row[1]), float(row[2]), int(row[3]), stops

    def _upsert_tower_locked(
        self,
        cell_key: str,
        mean_lat: float,
        mean_lon: float,
        spread_radius_m: float,
        sample_count: int,
        updated_at: int,
        stop_ids: list[str],
    ) -> None:
        if self._is_postgres:
            def _upsert(conn: Any) -> None:
                with conn.transaction(), conn.cursor() as cur:
                    cur.execute(
                        """
                        INSERT INTO cell_towers (cell_key, mean_lat, mean_lon, spread_radius_m, sample_count, updated_at)
                        VALUES (%s, %s, %s, %s, %s, %s)
                        ON CONFLICT (cell_key) DO UPDATE SET
                            mean_lat = EXCLUDED.mean_lat,
                            mean_lon = EXCLUDED.mean_lon,
                            spread_radius_m = EXCLUDED.spread_radius_m,
                            sample_count = EXCLUDED.sample_count,
                            updated_at = EXCLUDED.updated_at
                        """,
                        (cell_key, mean_lat, mean_lon, spread_radius_m, sample_count, updated_at),
                    )
                    for sid in stop_ids:
                        cur.execute(
                            """
                            INSERT INTO cell_tower_stops (cell_key, stop_id)
                            VALUES (%s, %s)
                            ON CONFLICT (cell_key, stop_id) DO NOTHING
                            """,
                            (cell_key, sid),
                        )

            self._run_pg(_upsert)
            return

        assert self._sqlite_conn is not None
        self._sqlite_conn.execute(
            """
            INSERT INTO cell_towers (cell_key, mean_lat, mean_lon, spread_radius_m, sample_count, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(cell_key) DO UPDATE SET
                mean_lat = excluded.mean_lat,
                mean_lon = excluded.mean_lon,
                spread_radius_m = excluded.spread_radius_m,
                sample_count = excluded.sample_count,
                updated_at = excluded.updated_at
            """,
            (cell_key, mean_lat, mean_lon, spread_radius_m, sample_count, updated_at),
        )
        for sid in stop_ids:
            self._sqlite_conn.execute(
                "INSERT OR IGNORE INTO cell_tower_stops (cell_key, stop_id) VALUES (?, ?)",
                (cell_key, sid),
            )

    def get_dashboard_summary(self, limit: int = 2000) -> dict[str, Any]:
        """Return aggregate counts and captured cell towers for the admin dashboard."""
        safe_limit = max(1, min(5000, int(limit)))

        with self._lock:
            if self._is_postgres:
                def _query(conn: Any) -> tuple[int, int, int, int, list[Any], dict[str, list[str]]]:
                    with conn.cursor() as cur:
                        cur.execute(
                            "SELECT COUNT(*), COALESCE(SUM(sample_count), 0) FROM cell_towers"
                        )
                        tot_row = cur.fetchone()
                        total_towers = int(tot_row[0] or 0)
                        total_obs = int(tot_row[1] or 0)

                        cur.execute(
                            "SELECT COUNT(*), COUNT(DISTINCT stop_id) FROM cell_tower_stops"
                        )
                        stop_row = cur.fetchone()
                        total_links = int(stop_row[0] or 0)
                        unique_stops = int(stop_row[1] or 0)

                        cur.execute(
                            """
                            SELECT cell_key, mean_lat, mean_lon, spread_radius_m, sample_count, updated_at
                            FROM cell_towers
                            ORDER BY sample_count DESC, updated_at DESC
                            LIMIT %s
                            """,
                            (safe_limit,),
                        )
                        rows = cur.fetchall()
                        stop_map: dict[str, list[str]] = {}
                        if rows:
                            keys = [r[0] for r in rows]
                            cur.execute(
                                "SELECT cell_key, stop_id FROM cell_tower_stops WHERE cell_key = ANY(%s) ORDER BY stop_id",
                                (keys,),
                            )
                            for ck, sid in cur.fetchall():
                                stop_map.setdefault(ck, []).append(sid)
                        return total_towers, total_obs, total_links, unique_stops, rows, stop_map

                total_towers, total_obs, total_links, unique_stops, rows, stop_map = self._run_pg(_query)
            else:
                assert self._sqlite_conn is not None
                tot_row = self._sqlite_conn.execute(
                    "SELECT COUNT(*), COALESCE(SUM(sample_count), 0) FROM cell_towers"
                ).fetchone()
                total_towers = int(tot_row[0] or 0)
                total_obs = int(tot_row[1] or 0)

                stop_row = self._sqlite_conn.execute(
                    "SELECT COUNT(*), COUNT(DISTINCT stop_id) FROM cell_tower_stops"
                ).fetchone()
                total_links = int(stop_row[0] or 0)
                unique_stops = int(stop_row[1] or 0)

                rows = self._sqlite_conn.execute(
                    """
                    SELECT cell_key, mean_lat, mean_lon, spread_radius_m, sample_count, updated_at
                    FROM cell_towers
                    ORDER BY sample_count DESC, updated_at DESC
                    LIMIT ?
                    """,
                    (safe_limit,),
                ).fetchall()
                stop_map = {}
                if rows:
                    keys = [r[0] for r in rows]
                    ph = ",".join("?" for _ in keys)
                    for ck, sid in self._sqlite_conn.execute(
                        f"SELECT cell_key, stop_id FROM cell_tower_stops WHERE cell_key IN ({ph}) ORDER BY stop_id",
                        tuple(keys),
                    ).fetchall():
                        stop_map.setdefault(ck, []).append(sid)

        towers = [
            {
                "key": r[0],
                "mean_lat": round(float(r[1]), 6),
                "mean_lon": round(float(r[2]), 6),
                "spread_radius_m": round(float(r[3]), 1),
                "sample_count": int(r[4]),
                "last_seen_ms": int(r[5]),
                "stop_ids": stop_map.get(r[0], []),
            }
            for r in rows
        ]
        return {
            "backend": self.backend_name,
            "total_towers": total_towers,
            "total_observations": total_obs,
            "total_stop_links": total_links,
            "unique_stops_covered": unique_stops,
            "towers": towers,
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
