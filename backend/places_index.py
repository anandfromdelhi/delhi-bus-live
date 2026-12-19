"""Unified Delhi-NCR place, landmark, stop, and station search (Tier 2 FTS5 + Tier 3 Photon)."""

from __future__ import annotations

from dataclasses import dataclass
from difflib import SequenceMatcher
import json
import logging
from pathlib import Path
import re
import sqlite3
import threading
import time
from typing import Any

import httpx

from backend.geo import haversine_m
from backend.gtfs_index import GtfsIndex
from backend.metro_index import MetroIndex
from backend.shared_mobility import SharedMobilityIndex

logger = logging.getLogger(__name__)

# Delhi NCR bounding box matching backend/cell_towers.py
NCR_MIN_LAT, NCR_MAX_LAT = 28.20, 29.05
NCR_MIN_LON, NCR_MAX_LON = 76.75, 77.65

DEFAULT_PHOTON_URL = "https://photon.komoot.io/api/"
DEFAULT_PHOTON_TIMEOUT_SEC = 1.5
_PHOTON_USER_AGENT = "cityzip-delhi-bus-live/1.0 (transit-search)"
_CACHE_TTL_SEC = 30 * 24 * 3600  # 30 days
_WS_RE = re.compile(r"\s+")
_NORM_RE = re.compile(r"[^a-z0-9\s]+")
_NOISE_TOKENS = frozenset({"delhi", "new", "near", "the", "of", "in", "at"})


def _normalize_query(text: str) -> str:
    return _WS_RE.sub(" ", _NORM_RE.sub(" ", text.lower())).strip()


def _is_in_ncr(lat: float, lon: float) -> bool:
    return NCR_MIN_LAT <= lat <= NCR_MAX_LAT and NCR_MIN_LON <= lon <= NCR_MAX_LON


@dataclass(frozen=True)
class AliasEntry:
    terms: tuple[str, ...]
    name: str
    area_label: str
    category: str
    lat: float
    lon: float
    priority: int


class PlaceGeocodeCache:
    """Persistent cache for Tier 3 Photon lookups (Neon Postgres with SQLite fallback)."""

    def __init__(self, database_url: str = "", sqlite_path: Path | None = None) -> None:
        self._database_url = (database_url or "").strip()
        self._sqlite_path = sqlite_path
        self._lock = threading.Lock()
        self._pg_conn: Any = None
        self._backend = "none"
        self._init_storage()

    @property
    def backend(self) -> str:
        return self._backend

    def _pg_dsn(self) -> str:
        if self._database_url.startswith("postgres://"):
            return "postgresql://" + self._database_url[len("postgres://") :]
        return self._database_url

    def _run_pg(self, fn: Any) -> Any:
        import psycopg

        for attempt in range(2):
            if self._pg_conn is None or self._pg_conn.closed:
                self._pg_conn = psycopg.connect(
                    self._pg_dsn(),
                    autocommit=True,
                    connect_timeout=5,
                )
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

    def close(self) -> None:
        with self._lock:
            if self._pg_conn is not None:
                try:
                    self._pg_conn.close()
                except Exception:
                    pass
                self._pg_conn = None

    def _init_storage(self) -> None:
        if self._database_url.startswith(("postgres://", "postgresql://")):
            try:
                import psycopg

                self._pg_conn = psycopg.connect(
                    self._pg_dsn(),
                    autocommit=True,
                    connect_timeout=5,
                )
                with self._pg_conn.cursor() as cur:
                    cur.execute(
                        """
                        CREATE TABLE IF NOT EXISTS place_geocode_cache (
                            query_key TEXT PRIMARY KEY,
                            results_json TEXT NOT NULL,
                            updated_at BIGINT NOT NULL
                        )
                        """
                    )
                self._backend = "postgres"
                logger.info("PlaceGeocodeCache using PostgreSQL")
                return
            except Exception as exc:
                logger.warning("PlaceGeocodeCache Postgres init failed (%s); falling back to SQLite.", exc)
                self._pg_conn = None

        if self._sqlite_path is not None:
            try:
                self._sqlite_path.parent.mkdir(parents=True, exist_ok=True)
                with sqlite3.connect(str(self._sqlite_path)) as conn:
                    conn.execute("PRAGMA journal_mode=WAL")
                    conn.execute(
                        """
                        CREATE TABLE IF NOT EXISTS place_geocode_cache (
                            query_key TEXT PRIMARY KEY,
                            results_json TEXT NOT NULL,
                            updated_at INTEGER NOT NULL
                        )
                        """
                    )
                self._backend = "sqlite"
                logger.info("PlaceGeocodeCache using SQLite at %s", self._sqlite_path)
            except Exception as exc:
                logger.warning("PlaceGeocodeCache SQLite init failed (%s); caching disabled.", exc)

    def get(self, query_key: str) -> list[dict[str, Any]] | None:
        now = int(time.time())
        cutoff = now - _CACHE_TTL_SEC
        with self._lock:
            if self._backend == "postgres":
                try:
                    def _read(conn: Any) -> Any:
                        with conn.cursor() as cur:
                            cur.execute(
                                "SELECT results_json, updated_at FROM place_geocode_cache WHERE query_key = %s",
                                (query_key,),
                            )
                            return cur.fetchone()

                    row = self._run_pg(_read)
                    if row and int(row[1]) >= cutoff:
                        return json.loads(row[0])
                    return None
                except Exception as exc:
                    logger.warning("PlaceGeocodeCache Postgres read error: %s", exc)
                    return None
            if self._backend == "sqlite" and self._sqlite_path is not None:
                try:
                    with sqlite3.connect(str(self._sqlite_path)) as conn:
                        row = conn.execute(
                            "SELECT results_json, updated_at FROM place_geocode_cache WHERE query_key = ?",
                            (query_key,),
                        ).fetchone()
                    if row and int(row[1]) >= cutoff:
                        return json.loads(row[0])
                    return None
                except Exception as exc:
                    logger.warning("PlaceGeocodeCache SQLite read error: %s", exc)
                    return None
        return None

    def set(self, query_key: str, results: list[dict[str, Any]]) -> None:
        now = int(time.time())
        payload = json.dumps(results, ensure_ascii=False)
        with self._lock:
            if self._backend == "postgres":
                try:
                    def _write(conn: Any) -> None:
                        with conn.cursor() as cur:
                            cur.execute(
                                """
                                INSERT INTO place_geocode_cache (query_key, results_json, updated_at)
                                VALUES (%s, %s, %s)
                                ON CONFLICT (query_key) DO UPDATE
                                SET results_json = EXCLUDED.results_json, updated_at = EXCLUDED.updated_at
                                """,
                                (query_key, payload, now),
                            )

                    self._run_pg(_write)
                    return
                except Exception as exc:
                    logger.warning("PlaceGeocodeCache Postgres write error: %s", exc)
            if self._backend == "sqlite" and self._sqlite_path is not None:
                try:
                    with sqlite3.connect(str(self._sqlite_path)) as conn:
                        conn.execute(
                            """
                            INSERT INTO place_geocode_cache (query_key, results_json, updated_at)
                            VALUES (?, ?, ?)
                            ON CONFLICT(query_key) DO UPDATE
                            SET results_json = excluded.results_json, updated_at = excluded.updated_at
                            """,
                            (query_key, payload, now),
                        )
                except Exception as exc:
                    logger.warning("PlaceGeocodeCache SQLite write error: %s", exc)


def _load_aliases(aliases_path: Path | None) -> list[AliasEntry]:
    if aliases_path is None or not aliases_path.is_file():
        return []
    try:
        raw = json.loads(aliases_path.read_text(encoding="utf-8"))
        entries: list[AliasEntry] = []
        for item in raw.get("aliases", []):
            lat = float(item["lat"])
            lon = float(item["lon"])
            if not _is_in_ncr(lat, lon):
                continue
            terms = tuple(_normalize_query(t) for t in item.get("terms", []) if _normalize_query(t))
            name = str(item.get("name") or "").strip()
            if not name or not terms:
                continue
            entries.append(
                AliasEntry(
                    terms=terms,
                    name=name,
                    area_label=str(item.get("area_label") or "").strip(),
                    category=str(item.get("category") or "locality").strip(),
                    lat=lat,
                    lon=lon,
                    priority=int(item.get("priority", 90)),
                )
            )
        return entries
    except Exception as exc:
        logger.warning("Failed loading aliases from %s: %s", aliases_path, exc)
        return []


def _format_photon_feature(feature: dict[str, Any]) -> dict[str, Any] | None:
    props = feature.get("properties") or {}
    geom = feature.get("geometry") or {}
    coords = geom.get("coordinates") or []
    if len(coords) < 2:
        return None
    try:
        lon, lat = float(coords[0]), float(coords[1])
    except (TypeError, ValueError):
        return None
    if not _is_in_ncr(lat, lon):
        return None
    name = str(props.get("name") or props.get("street") or "").strip()
    if not name:
        return None
    sub_parts: list[str] = []
    for key in ("locality", "district", "county", "city", "state"):
        val = str(props.get(key) or "").strip()
        if val and val.lower() != name.lower() and val.lower() not in {p.lower() for p in sub_parts}:
            sub_parts.append(val)
    subtitle = ", ".join(sub_parts[:2]) or "Delhi NCR"
    osm_key = str(props.get("osm_value") or props.get("osm_key") or "place").strip().lower()
    osm_type = str(props.get("osm_type") or "n").strip().lower()[:1] or "n"
    osm_id = props.get("osm_id") or f"{round(lat, 4)}_{round(lon, 4)}"
    return {
        "place_id": f"photon:{osm_type}{osm_id}",
        "name": name,
        "subtitle": subtitle,
        "category": osm_key,
        "lat": round(lat, 6),
        "lon": round(lon, 6),
        "source": "photon",
    }


def _nearest_transit_hints(
    lat: float,
    lon: float,
    bus_index: GtfsIndex | None,
    metro_index: MetroIndex | None,
) -> tuple[dict[str, Any] | None, dict[str, Any] | None]:
    nearest_bus: dict[str, Any] | None = None
    if bus_index is not None:
        near_bus = bus_index.nearby_stops(lat, lon, radius_m=1200.0, limit=1)
        if near_bus:
            st, d_m = near_bus[0]
            nearest_bus = {
                "stop_id": st.stop_id,
                "name": st.name,
                "distance_m": round(d_m),
            }
    nearest_metro: dict[str, Any] | None = None
    if metro_index is not None:
        near_m = metro_index.nearby_stations(lat, lon, radius_m=2000.0, limit=1)
        if near_m:
            ms = near_m[0]
            nearest_metro = {
                "stop_id": ms["stop_id"],
                "name": ms["name"],
                "distance_m": round(ms["distance_m"]) if ms.get("distance_m") is not None else None,
            }
    return nearest_bus, nearest_metro


class PlacesIndex:
    """Unified place, landmark, stop, and station search backed by SQLite FTS5 + cached Photon."""

    def __init__(
        self,
        places_db_path: Path | None = None,
        aliases_path: Path | None = None,
        cache_repo: PlaceGeocodeCache | None = None,
        photon_url: str = DEFAULT_PHOTON_URL,
        photon_timeout_sec: float = DEFAULT_PHOTON_TIMEOUT_SEC,
        http_client: httpx.Client | None = None,
    ) -> None:
        self._places_db_path = places_db_path
        self._has_places_db = bool(places_db_path and places_db_path.is_file())
        self._places_count = 0
        self._has_trigram = False
        if self._has_places_db:
            self._inspect_places_db()
        self._aliases = _load_aliases(aliases_path)
        self._cache = cache_repo
        self._photon_url = (photon_url or DEFAULT_PHOTON_URL).strip()
        self._photon_timeout_sec = photon_timeout_sec
        self._http_client = http_client

    @property
    def places_count(self) -> int:
        return self._places_count

    @property
    def aliases_count(self) -> int:
        return len(self._aliases)

    def _inspect_places_db(self) -> None:
        if not self._places_db_path or not self._places_db_path.is_file():
            self._has_places_db = False
            return
        try:
            with sqlite3.connect(f"file:{self._places_db_path}?mode=ro", uri=True) as conn:
                row = conn.execute("SELECT COUNT(*) FROM places").fetchone()
                self._places_count = int(row[0]) if row else 0
                tri = conn.execute(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='places_trigram'"
                ).fetchone()
                self._has_trigram = tri is not None
        except Exception as exc:
            logger.warning("Places DB at %s unreadable (%s); disabling OSM FTS5.", self._places_db_path, exc)
            self._has_places_db = False

    def _search_aliases(self, q_norm: str, limit: int = 8) -> tuple[list[tuple[float, dict[str, Any]]], bool]:
        if not q_norm or not self._aliases:
            return [], False
        q_tokens = q_norm.split()
        hits: list[tuple[float, dict[str, Any]]] = []
        has_strong = False
        for entry in self._aliases:
            name_norm = _normalize_query(entry.name)
            score = 0.0
            if q_norm in entry.terms or q_norm == name_norm:
                score = 120.0 + entry.priority * 0.1
                has_strong = True
            elif any(t.startswith(q_norm) for t in entry.terms) or name_norm.startswith(q_norm):
                score = 102.0 + entry.priority * 0.1
                has_strong = True
            elif all(tok in name_norm or any(tok in t for t in entry.terms) for tok in q_tokens):
                score = 86.0 + entry.priority * 0.1
            elif len(q_norm) >= 4:
                best_ratio = max(
                    SequenceMatcher(None, q_norm, cand).ratio()
                    for cand in (name_norm, *entry.terms)
                )
                if best_ratio >= 0.80:
                    score = 72.0 + best_ratio * 10.0
            if score > 0:
                hits.append(
                    (
                        score,
                        {
                            "kind": "place",
                            "place_id": f"alias:{name_norm.replace(' ', '_')}",
                            "name": entry.name,
                            "subtitle": entry.area_label or "Delhi NCR",
                            "category": entry.category,
                            "lat": round(entry.lat, 6),
                            "lon": round(entry.lon, 6),
                            "source": "alias",
                        },
                    )
                )
        hits.sort(key=lambda item: -item[0])
        return hits[:limit], has_strong

    def _search_osm_db(self, q_norm: str, limit: int = 10) -> list[tuple[float, dict[str, Any]]]:
        if not self._has_places_db or not self._places_db_path or not q_norm:
            return []
        tokens = [t for t in q_norm.split() if t]
        if not tokens:
            return []

        rows_by_id: dict[str, tuple[float, dict[str, Any]]] = {}
        try:
            with sqlite3.connect(f"file:{self._places_db_path}?mode=ro", uri=True) as conn:
                conn.row_factory = sqlite3.Row
                # 1. FTS5 unicode61 prefix match
                fts_expr = " AND ".join(f'"{t}"*' for t in tokens[:6])
                try:
                    fts_rows = conn.execute(
                        """
                        SELECT p.place_id, p.name, p.alt_name, p.norm_name, p.category,
                               p.area_label, p.lat, p.lon, p.priority
                        FROM places_fts f
                        JOIN places p ON p.id = f.rowid
                        WHERE places_fts MATCH ?
                        ORDER BY p.priority DESC
                        LIMIT ?
                        """,
                        (fts_expr, max(limit * 3, 25)),
                    ).fetchall()
                except sqlite3.OperationalError:
                    fts_rows = []

                for r in fts_rows:
                    score = self._score_osm_row(q_norm, tokens, r["norm_name"], int(r["priority"]), is_trigram=False)
                    rows_by_id[r["place_id"]] = (
                        score,
                        {
                            "kind": "place",
                            "place_id": r["place_id"],
                            "name": r["name"],
                            "subtitle": r["area_label"] or r["category"].title(),
                            "category": r["category"],
                            "lat": round(float(r["lat"]), 6),
                            "lon": round(float(r["lon"]), 6),
                            "source": "osm",
                        },
                    )

                # 2. Trigram substring fallback when FTS prefix returned sparse results
                if self._has_trigram and len(rows_by_id) < limit and len(q_norm) >= 3:
                    tri_expr = f'"{q_norm}"'
                    try:
                        tri_rows = conn.execute(
                            """
                            SELECT p.place_id, p.name, p.alt_name, p.norm_name, p.category,
                                   p.area_label, p.lat, p.lon, p.priority
                            FROM places_trigram t
                            JOIN places p ON p.id = t.rowid
                            WHERE places_trigram MATCH ?
                            ORDER BY p.priority DESC
                            LIMIT ?
                            """,
                            (tri_expr, max(limit * 2, 15)),
                        ).fetchall()
                    except sqlite3.OperationalError:
                        tri_rows = []
                    for r in tri_rows:
                        if r["place_id"] in rows_by_id:
                            continue
                        score = self._score_osm_row(q_norm, tokens, r["norm_name"], int(r["priority"]), is_trigram=True)
                        rows_by_id[r["place_id"]] = (
                            score,
                            {
                                "kind": "place",
                                "place_id": r["place_id"],
                                "name": r["name"],
                                "subtitle": r["area_label"] or r["category"].title(),
                                "category": r["category"],
                                "lat": round(float(r["lat"]), 6),
                                "lon": round(float(r["lon"]), 6),
                                "source": "osm",
                            },
                        )
        except Exception as exc:
            logger.warning("OSM places search error: %s", exc)
            return []

        results = sorted(rows_by_id.values(), key=lambda item: -item[0])
        return results[:limit]

    @staticmethod
    def _score_osm_row(
        q_norm: str,
        tokens: list[str],
        norm_name: str,
        priority: int,
        is_trigram: bool,
    ) -> float:
        base = priority * 0.15
        if norm_name == q_norm:
            return 108.0 + base
        if norm_name.startswith(q_norm):
            return 94.0 + base - min(len(norm_name) - len(q_norm), 25) * 0.2
        if all(tok in norm_name for tok in tokens):
            return (64.0 if is_trigram else 76.0) + base
        return 52.0 + base

    def _search_feeders(
        self,
        q_norm: str,
        shared_mobility_index: SharedMobilityIndex | None,
        limit: int = 3,
    ) -> list[tuple[float, dict[str, Any]]]:
        if shared_mobility_index is None or len(q_norm) < 3:
            return []
        tokens = [t for t in q_norm.split() if t not in _NOISE_TOKENS]
        if not tokens:
            return []
        hits: list[tuple[float, dict[str, Any]]] = []
        seen: set[str] = set()
        for route in shared_mobility_index.routes:
            for st in route.stops:
                sn = _normalize_query(st.name)
                if not sn or sn in seen:
                    continue
                if sn == q_norm or sn.startswith(q_norm) or all(tok in sn for tok in tokens):
                    seen.add(sn)
                    score = 78.0 if sn == q_norm else (66.0 if sn.startswith(q_norm) else 56.0)
                    hits.append(
                        (
                            score,
                            {
                                "kind": "place",
                                "place_id": f"feeder:{st.stop_id}",
                                "name": st.name,
                                "subtitle": f"{route.mode} hub · ~every {route.headway_minutes} min",
                                "category": "feeder_hub",
                                "lat": round(st.lat, 6),
                                "lon": round(st.lon, 6),
                                "source": "feeder",
                            },
                        )
                    )
                    if len(hits) >= limit * 2:
                        break
            if len(hits) >= limit * 2:
                break
        hits.sort(key=lambda item: -item[0])
        return hits[:limit]

    def _query_photon(self, raw_query: str, q_norm: str, limit: int = 6) -> list[dict[str, Any]]:
        if self._cache is not None:
            cached = self._cache.get(q_norm)
            if cached is not None:
                return cached[:limit]

        params = {
            "q": raw_query.strip(),
            "bbox": f"{NCR_MIN_LON},{NCR_MIN_LAT},{NCR_MAX_LON},{NCR_MAX_LAT}",
            "limit": str(limit),
            "lang": "en",
        }
        headers = {"User-Agent": _PHOTON_USER_AGENT, "Accept": "application/json"}
        try:
            if self._http_client is not None:
                resp = self._http_client.get(
                    self._photon_url, params=params, headers=headers, timeout=self._photon_timeout_sec
                )
            else:
                with httpx.Client(timeout=self._photon_timeout_sec, headers=headers) as client:
                    resp = client.get(self._photon_url, params=params)
            if resp.status_code != 200:
                logger.warning("Photon returned HTTP %d for '%s'", resp.status_code, q_norm)
                return []
            data = resp.json()
        except Exception as exc:
            logger.debug("Photon lookup failed for '%s': %s", q_norm, exc)
            return []

        results: list[dict[str, Any]] = []
        seen_names: set[str] = set()
        for feat in data.get("features") or []:
            item = _format_photon_feature(feat)
            if item is None:
                continue
            key = _normalize_query(item["name"])
            if key in seen_names:
                continue
            seen_names.add(key)
            results.append(item)

        if self._cache is not None and results:
            self._cache.set(q_norm, results)
        return results[:limit]

    def search(
        self,
        query: str,
        bus_index: GtfsIndex | None = None,
        metro_index: MetroIndex | None = None,
        shared_mobility_index: SharedMobilityIndex | None = None,
        mode: str = "all",
        limit: int = 15,
        enable_photon: bool = True,
    ) -> dict[str, Any]:
        """Search across aliases, Metro stations/gates, Bus stops, OSM FTS5 places, and cached Photon."""
        raw_q = query.strip()
        q_norm = _normalize_query(raw_q)
        mode_l = mode.strip().lower()
        if mode_l not in ("all", "bus", "metro"):
            mode_l = "all"
        if not q_norm:
            return {"query": raw_q, "mode": mode_l, "used_photon": False, "results": []}

        scored_items: list[tuple[float, dict[str, Any]]] = []

        # 1. Aliases (Tier 1/2 boost for CP, ISBT, T3, AIIMS, DU, etc.)
        alias_hits, _ = self._search_aliases(q_norm, limit=6)
        scored_items.extend(alias_hits)

        # 2. Metro stations (now includes gate landmarks, commercial_name, nearby_areas!)
        if metro_index is not None:
            metro_hits = metro_index.search_stations(raw_q, limit=8)
            for idx, ms in enumerate(metro_hits):
                name_norm = _normalize_query(ms["name"])
                if name_norm == q_norm:
                    score = 115.0
                elif name_norm.startswith(q_norm):
                    score = 98.0
                elif ms.get("matched_gate") or ms.get("matched_area"):
                    score = 88.0 - idx * 0.5
                else:
                    score = 82.0 - idx * 0.5
                if mode_l == "metro":
                    score += 8.0
                scored_items.append(
                    (
                        score,
                        {
                            "kind": "metro_station",
                            "stop_id": ms["stop_id"],
                            "name": ms["name"],
                            "subtitle": ms.get("matched_area") or ", ".join(ln["name"] for ln in ms.get("lines", [])[:2]),
                            "lat": ms["lat"],
                            "lon": ms["lon"],
                            "lines": ms.get("lines", []),
                            "station_code": ms.get("station_code", ""),
                            "is_interchange": bool(ms.get("is_interchange", False)),
                            "matched_gate": ms.get("matched_gate"),
                            "matched_area": ms.get("matched_area"),
                            "source": "metro",
                        },
                    )
                )

        # 3. Bus stops
        if bus_index is not None and mode_l in ("all", "bus"):
            bus_hits = bus_index.search_stops(raw_q, limit=12)
            for idx, bs in enumerate(bus_hits):
                name_norm = _normalize_query(bs.name)
                if name_norm == q_norm:
                    score = 114.0
                elif name_norm.startswith(q_norm):
                    score = 97.0 - idx * 0.2
                else:
                    score = 78.0 - idx * 0.3
                if mode_l == "bus":
                    score += 6.0
                scored_items.append(
                    (
                        score,
                        {
                            "kind": "bus_stop",
                            "stop_id": bs.stop_id,
                            "name": bs.name,
                            "subtitle": bs.towards_label or "Delhi Bus Stop",
                            "lat": round(bs.lat, 6),
                            "lon": round(bs.lon, 6),
                            "towards_label": bs.towards_label,
                            "road_dir": bs.road_dir,
                            "stop_code": bs.stop_code,
                            "source": "bus",
                        },
                    )
                )

        # 4. Local OSM FTS5 places & landmarks
        osm_hits = self._search_osm_db(q_norm, limit=10)
        scored_items.extend(osm_hits)

        # 5. Feeder hub names
        if mode_l in ("all", "bus"):
            scored_items.extend(self._search_feeders(q_norm, shared_mobility_index, limit=3))

        # Deduplicate local hits first to decide whether Photon fallback is needed
        deduped = self._dedupe_scored(scored_items)
        strong_local = sum(1 for sc, _ in deduped if sc >= 85.0)
        used_photon = False

        # 6. Tier 3 Photon fallback when local results are sparse/weak
        if enable_photon and len(q_norm) >= 3 and strong_local < 3 and len(deduped) < 5:
            photon_hits = self._query_photon(raw_q, q_norm, limit=6)
            if photon_hits:
                used_photon = True
                for idx, item in enumerate(photon_hits):
                    name_norm = _normalize_query(item["name"])
                    if name_norm == q_norm:
                        sc = 92.0
                    elif name_norm.startswith(q_norm):
                        sc = 80.0 - idx * 0.4
                    else:
                        sc = 68.0 - idx * 0.4
                    scored_items.append((sc, {"kind": "place", **item}))
                deduped = self._dedupe_scored(scored_items)

        final_results: list[dict[str, Any]] = []
        for _, item in deduped[:limit]:
            if item["kind"] == "place":
                near_bus, near_metro = _nearest_transit_hints(
                    item["lat"], item["lon"], bus_index, metro_index
                )
                item = {
                    **item,
                    "nearest_bus_stop": near_bus,
                    "nearest_metro_station": near_metro,
                }
            final_results.append(item)

        return {
            "query": raw_q,
            "mode": mode_l,
            "used_photon": used_photon,
            "results": final_results,
        }

    @staticmethod
    def _dedupe_scored(scored: list[tuple[float, dict[str, Any]]]) -> list[tuple[float, dict[str, Any]]]:
        scored_sorted = sorted(scored, key=lambda pair: -pair[0])
        kept: list[tuple[float, dict[str, Any]]] = []
        seen_bus_ids: set[str] = set()
        seen_by_kind: dict[str, list[tuple[str, set[str], float, float]]] = {}
        generic = {"mall", "market", "road", "sector", "sec", "delhi", "new", "metro", "station", "noida", "temple", "hospital", "college"}
        for sc, item in scored_sorted:
            kind = item["kind"]
            name_key = _normalize_query(item["name"])
            # For bus stops preserve opposite-side bays (distinct stop_id)
            if kind == "bus_stop":
                sid = item.get("stop_id", name_key)
                if sid in seen_bus_ids:
                    continue
                seen_bus_ids.add(sid)
                kept.append((sc, item))
                continue
            toks = {t for t in name_key.split() if len(t) >= 2 and t not in generic} or set(name_key.split())
            lat, lon = float(item["lat"]), float(item["lon"])
            prev_list = seen_by_kind.get(kind, [])
            is_dup = False
            for p_name, p_toks, plat, plon in prev_list:
                d_m = haversine_m(lat, lon, plat, plon)
                if d_m > 350.0:
                    continue
                if p_name == name_key or (toks and p_toks and (toks <= p_toks or p_toks <= toks)):
                    is_dup = True
                    break
            if is_dup:
                continue
            seen_by_kind.setdefault(kind, []).append((name_key, toks, lat, lon))
            kept.append((sc, item))
        return kept
