"""Pre-build and verify the GTFS cache so server startup is sub-second."""

import logging
from pathlib import Path

from backend.config import BASE_DIR, load_settings
from backend.gtfs_index import load_or_build_gtfs_index
from backend.metro_index import load_or_build_metro_index
from backend.metro_schematic import save_schematic_json
from backend.shared_mobility import load_or_build_shared_mobility_index

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")


def main() -> None:
    settings = load_settings()
    idx = load_or_build_gtfs_index(settings.gtfs_zip_path, settings.gtfs_cache_path)
    logging.info(
        "GTFS index ready at %s: %d stops, %d routes, %d patterns",
        settings.gtfs_cache_path,
        len(idx.stops),
        len(idx.routes),
        len(idx.patterns),
    )
    metro_idx = load_or_build_metro_index(
        settings.metro_gtfs_dir,
        settings.metro_gates_xlsx_path,
        settings.metro_cache_path,
        pathways_dir=settings.metro_pathways_dir,
    )
    if metro_idx is not None:
        logging.info(
            "Metro index ready at %s: %d stations, %d shape lines",
            settings.metro_cache_path,
            len(metro_idx.stations),
            len(metro_idx.line_shapes),
        )
        schematic_payload = metro_idx.schematic_payload()
        save_schematic_json(schematic_payload, BASE_DIR / "data" / "metro" / "schematic_layout.json")
        assets_dir = BASE_DIR / "android" / "app" / "src" / "main" / "assets"
        if (BASE_DIR / "android").is_dir():
            save_schematic_json(schematic_payload, assets_dir / "metro_schematic_fallback.json")
    sm_idx = load_or_build_shared_mobility_index(
        settings.shared_mobility_gtfs_dir,
        settings.shared_mobility_cache_path,
    )
    if sm_idx is not None:
        logging.info(
            "Shared mobility index ready at %s: %d feeder routes",
            settings.shared_mobility_cache_path,
            len(sm_idx.routes),
        )
    if settings.places_db_path.is_file():
        import sqlite3

        with sqlite3.connect(f"file:{settings.places_db_path}?mode=ro", uri=True) as conn:
            cnt = conn.execute("SELECT COUNT(*) FROM places").fetchone()[0]
        logging.info("Places FTS5 DB ready at %s: %d places", settings.places_db_path, cnt)
    else:
        logging.warning(
            "Places FTS5 DB not found at %s (run scripts/build_places_db.py to generate it).",
            settings.places_db_path,
        )


if __name__ == "__main__":
    main()
