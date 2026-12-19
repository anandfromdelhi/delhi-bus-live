#!/usr/bin/env python3
"""Build data/places.db (SQLite FTS5) for Delhi-NCR areas, localities, and landmarks from OSM.

Usage:
    .venv/bin/python scripts/build_places_db.py
    .venv/bin/python scripts/build_places_db.py --output data/places.db
    .venv/bin/python scripts/build_places_db.py --input cached_osm.json
"""

from __future__ import annotations

import argparse
import json
import logging
import math
from pathlib import Path
import re
import sqlite3
import sys
import time
from typing import Any

import httpx

BASE_DIR = Path(__file__).resolve().parent.parent
if str(BASE_DIR) not in sys.path:
    sys.path.insert(0, str(BASE_DIR))

from backend.geo import haversine_m

logger = logging.getLogger("build_places_db")

# Delhi NCR bounding box matching backend/cell_towers.py
NCR_SOUTH, NCR_WEST, NCR_NORTH, NCR_EAST = 28.20, 76.75, 29.05, 77.65

OVERPASS_MIRRORS = (
    "https://overpass.openstreetmap.fr/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
    "https://overpass-api.de/api/interpreter",
    "https://lz4.overpass-api.de/api/interpreter",
)

USER_AGENT = "cityzip-delhi-bus-live/1.0 (transit-places-builder)"
_WS_RE = re.compile(r"\s+")
_NORM_RE = re.compile(r"[^a-z0-9\s]+")

# Split queries by theme so mirrors stay well inside timeouts and memory limits.
CATEGORY_QUERIES: tuple[tuple[str, str], ...] = (
    (
        "localities",
        f"""
        [out:json][timeout:60];
        (
          nwr["place"~"^(city|town|suburb|quarter|neighbourhood|locality|village|square)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
        );
        out center tags;
        """,
    ),
    (
        "transport_malls_markets",
        f"""
        [out:json][timeout:60];
        (
          nwr["railway"="station"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["aeroway"~"^(terminal|aerodrome)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["amenity"~"^(bus_station|marketplace)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["shop"~"^(mall|department_store)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
        );
        out center tags;
        """,
    ),
    (
        "education_health",
        f"""
        [out:json][timeout:60];
        (
          nwr["amenity"~"^(university|college|hospital)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
        );
        out center tags;
        """,
    ),
    (
        "landmarks_leisure",
        f"""
        [out:json][timeout:60];
        (
          nwr["tourism"~"^(attraction|museum|monument|zoo|theme_park)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["historic"~"^(monument|fort|memorial|palace|ruins|tomb)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["amenity"~"^(courthouse|embassy|townhall|library|theatre)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["leisure"~"^(stadium|water_park)$"]["name"]({NCR_SOUTH},{NCR_WEST},{NCR_NORTH},{NCR_EAST});
          nwr["leisure"="park"]["name"](28.45,77.00,28.80,77.45);
        );
        out center tags;
        """,
    ),
)


def normalize_name(text: str) -> str:
    return _WS_RE.sub(" ", _NORM_RE.sub(" ", text.lower())).strip()


def _extract_area_label(tags: dict[str, Any]) -> str:
    parts: list[str] = []
    for key in ("addr:suburb", "addr:neighbourhood", "addr:district", "addr:city"):
        val = str(tags.get(key) or "").strip()
        if val and val.lower() not in {p.lower() for p in parts}:
            parts.append(val)
    if parts:
        return ", ".join(parts[:2])
    state = str(tags.get("addr:state") or "").strip()
    if state:
        return state
    return ""


def _classify_element(tags: dict[str, Any]) -> tuple[str, int] | None:
    place = str(tags.get("place") or "").strip().lower()
    if place:
        prio_map = {
            "city": 95,
            "town": 88,
            "suburb": 84,
            "quarter": 78,
            "square": 76,
            "neighbourhood": 72,
            "locality": 68,
            "village": 62,
        }
        return ("locality", prio_map.get(place, 60))

    aeroway = str(tags.get("aeroway") or "").strip().lower()
    if aeroway in ("terminal", "aerodrome"):
        return ("airport", 94)

    railway = str(tags.get("railway") or "").strip().lower()
    if railway == "station":
        return ("transport", 88)

    shop = str(tags.get("shop") or "").strip().lower()
    if shop == "mall":
        return ("mall", 86)
    if shop == "department_store":
        return ("market", 70)

    amenity = str(tags.get("amenity") or "").strip().lower()
    if amenity == "bus_station":
        return ("transport", 84)
    if amenity == "hospital":
        return ("hospital", 82)
    if amenity == "university":
        return ("college", 84)
    if amenity == "college":
        return ("college", 74)
    if amenity == "marketplace":
        return ("market", 78)
    if amenity in ("courthouse", "townhall"):
        return ("landmark", 76)
    if amenity in ("embassy", "library", "theatre"):
        return ("landmark", 66)

    tourism = str(tags.get("tourism") or "").strip().lower()
    if tourism in ("attraction", "museum", "monument", "zoo", "theme_park"):
        return ("landmark", 82 if tourism != "attraction" else 76)

    historic = str(tags.get("historic") or "").strip().lower()
    if historic in ("monument", "fort", "memorial", "palace", "ruins", "tomb"):
        return ("landmark", 80)

    leisure = str(tags.get("leisure") or "").strip().lower()
    if leisure == "stadium":
        return ("landmark", 80)
    if leisure == "water_park":
        return ("landmark", 72)
    if leisure == "park":
        return ("park", 60)

    return None


def _element_lat_lon(el: dict[str, Any]) -> tuple[float, float] | None:
    if "lat" in el and "lon" in el:
        lat, lon = float(el["lat"]), float(el["lon"])
    elif "center" in el and isinstance(el["center"], dict):
        lat, lon = float(el["center"]["lat"]), float(el["center"]["lon"])
    else:
        return None
    if not (math.isfinite(lat) and math.isfinite(lon)):
        return None
    if not (NCR_SOUTH <= lat <= NCR_NORTH and NCR_WEST <= lon <= NCR_EAST):
        return None
    return lat, lon


def _fallback_area_from_coords(lat: float, lon: float) -> str:
    if lon >= 77.31 and 28.42 <= lat <= 28.64:
        return "Noida / Greater Noida"
    if lon >= 77.32 and lat > 28.64:
        return "Ghaziabad"
    if lat <= 28.51 and lon <= 77.15:
        return "Gurugram"
    if lat <= 28.48 and lon > 77.20:
        return "Faridabad"
    if lat >= 28.69:
        return "North Delhi"
    if lat <= 28.56:
        return "South Delhi"
    if lon >= 77.26:
        return "East Delhi"
    if lon <= 77.14:
        return "West Delhi"
    return "Central Delhi"


def parse_osm_elements(elements: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Extract, normalize, and deduplicate named NCR places from Overpass elements."""
    raw_records: list[dict[str, Any]] = []
    for el in elements:
        tags = el.get("tags") or {}
        if not isinstance(tags, dict):
            continue
        name = str(tags.get("name:en") or tags.get("name") or "").strip()
        if not name or len(name) < 2 or len(name) > 100:
            continue
        # Skip overly noisy unnamed/numbered generic markers
        if name.isdigit():
            continue
        norm = normalize_name(name)
        if not norm or len(norm) < 2:
            continue
        cls = _classify_element(tags)
        if cls is None:
            continue
        coords = _element_lat_lon(el)
        if coords is None:
            continue
        lat, lon = coords
        category, priority = cls
        # Slight boost for entries with English name or wikipedia/wikidata tag
        if tags.get("wikipedia") or tags.get("wikidata"):
            priority += 8
        if tags.get("name:en"):
            priority += 2
        area = _extract_area_label(tags) or _fallback_area_from_coords(lat, lon)
        alt_name = str(tags.get("alt_name") or tags.get("short_name") or tags.get("loc_name") or "").strip()
        osm_key = f"osm:{el.get('type', 'n')[0]}{el.get('id', '')}"
        raw_records.append(
            {
                "place_id": osm_key,
                "name": name,
                "alt_name": alt_name[:120],
                "norm_name": norm,
                "category": category,
                "area_label": area,
                "lat": round(lat, 6),
                "lon": round(lon, 6),
                "priority": priority,
            }
        )

    # Sort highest priority first, then deduplicate same normalized name within 400m
    raw_records.sort(key=lambda r: (-r["priority"], len(r["name"]), r["name"]))
    kept_by_norm: dict[str, list[dict[str, Any]]] = {}
    deduped: list[dict[str, Any]] = []
    for rec in raw_records:
        existing = kept_by_norm.get(rec["norm_name"], [])
        if any(haversine_m(rec["lat"], rec["lon"], prev["lat"], prev["lon"]) <= 400.0 for prev in existing):
            continue
        kept_by_norm.setdefault(rec["norm_name"], []).append(rec)
        deduped.append(rec)
    return deduped


def fetch_overpass_elements(mirrors: tuple[str, ...] = OVERPASS_MIRRORS) -> list[dict[str, Any]]:
    all_elements: list[dict[str, Any]] = []
    headers = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    with httpx.Client(timeout=75.0, headers=headers) as client:
        for group_name, query in CATEGORY_QUERIES:
            fetched = False
            for mirror in mirrors:
                try:
                    logger.info("Fetching OSM group '%s' from %s ...", group_name, mirror)
                    resp = client.post(mirror, data={"data": query})
                    if resp.status_code != 200:
                        logger.warning("Mirror %s returned HTTP %d for %s", mirror, resp.status_code, group_name)
                        continue
                    data = resp.json()
                    els = data.get("elements") or []
                    logger.info("Got %d raw elements for '%s' from %s", len(els), group_name, mirror)
                    all_elements.extend(els)
                    fetched = True
                    break
                except Exception as exc:
                    logger.warning("Mirror %s failed for %s: %s", mirror, group_name, exc)
            if not fetched:
                logger.warning("Could not fetch group '%s' from any Overpass mirror.", group_name)
            time.sleep(1.0)
    return all_elements


def write_places_db(records: list[dict[str, Any]], output_path: Path) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = output_path.with_suffix(".db.tmp")
    if tmp_path.exists():
        tmp_path.unlink()

    conn = sqlite3.connect(str(tmp_path))
    try:
        conn.execute("PRAGMA journal_mode=OFF")
        conn.execute("PRAGMA synchronous=OFF")
        conn.execute(
            """
            CREATE TABLE places (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                place_id TEXT UNIQUE NOT NULL,
                name TEXT NOT NULL,
                alt_name TEXT NOT NULL DEFAULT '',
                norm_name TEXT NOT NULL,
                category TEXT NOT NULL,
                area_label TEXT NOT NULL DEFAULT '',
                lat REAL NOT NULL,
                lon REAL NOT NULL,
                priority INTEGER NOT NULL DEFAULT 50
            )
            """
        )
        conn.execute("CREATE INDEX idx_places_norm ON places(norm_name)")
        conn.execute("CREATE INDEX idx_places_priority ON places(priority DESC)")
        conn.execute(
            """
            CREATE VIRTUAL TABLE places_fts USING fts5(
                name,
                alt_name,
                area_label,
                content='places',
                content_rowid='id',
                tokenize='unicode61 remove_diacritics 2'
            )
            """
        )
        conn.execute(
            """
            CREATE VIRTUAL TABLE places_trigram USING fts5(
                name,
                alt_name,
                content='places',
                content_rowid='id',
                tokenize='trigram'
            )
            """
        )
        conn.executemany(
            """
            INSERT OR IGNORE INTO places
                (place_id, name, alt_name, norm_name, category, area_label, lat, lon, priority)
            VALUES
                (:place_id, :name, :alt_name, :norm_name, :category, :area_label, :lat, :lon, :priority)
            """,
            records,
        )
        conn.execute("INSERT INTO places_fts(places_fts) VALUES('rebuild')")
        conn.execute("INSERT INTO places_trigram(places_trigram) VALUES('rebuild')")
        conn.execute(
            """
            CREATE TABLE metadata (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """
        )
        conn.execute(
            "INSERT INTO metadata(key, value) VALUES ('built_at', ?), ('count', ?)",
            (str(int(time.time())), str(len(records))),
        )
        conn.commit()
        conn.execute("VACUUM")
    finally:
        conn.close()

    tmp_path.replace(output_path)


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    parser = argparse.ArgumentParser(description="Build SQLite FTS5 places index for Delhi-NCR.")
    parser.add_argument(
        "--output",
        type=Path,
        default=BASE_DIR / "data" / "places.db",
        help="Output SQLite DB path (default: data/places.db)",
    )
    parser.add_argument(
        "--input",
        type=Path,
        default=None,
        help="Optional local Overpass JSON file instead of querying Overpass API.",
    )
    parser.add_argument(
        "--save-raw",
        type=Path,
        default=None,
        help="Optional path to save fetched raw Overpass JSON.",
    )
    args = parser.parse_args()

    if args.input is not None:
        raw = json.loads(args.input.read_text(encoding="utf-8"))
        elements = raw.get("elements", raw) if isinstance(raw, dict) else raw
    else:
        elements = fetch_overpass_elements()
        if args.save_raw is not None:
            args.save_raw.parent.mkdir(parents=True, exist_ok=True)
            args.save_raw.write_text(json.dumps({"elements": elements}), encoding="utf-8")

    if not elements:
        logger.error("No OSM elements fetched; aborting without overwriting %s", args.output)
        sys.exit(1)

    records = parse_osm_elements(elements)
    logger.info("Deduplicated %d raw elements -> %d unique NCR places", len(elements), len(records))
    write_places_db(records, args.output)
    size_mb = args.output.stat().st_size / (1024 * 1024)
    logger.info("Wrote %s (%.2f MB, %d places)", args.output, size_mb, len(records))


if __name__ == "__main__":
    main()
