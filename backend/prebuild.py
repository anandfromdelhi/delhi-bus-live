"""Pre-build and verify the GTFS cache so server startup is sub-second."""

import logging

from backend.config import load_settings
from backend.gtfs_index import load_or_build_gtfs_index
from backend.metro_index import load_or_build_metro_index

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
    )
    if metro_idx is not None:
        logging.info(
            "Metro index ready at %s: %d stations, %d shape lines",
            settings.metro_cache_path,
            len(metro_idx.stations),
            len(metro_idx.line_shapes),
        )


if __name__ == "__main__":
    main()
