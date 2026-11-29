"""Pre-build and verify the GTFS cache so server startup is sub-second."""

import logging

from backend.config import load_settings
from backend.gtfs_index import load_or_build_gtfs_index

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


if __name__ == "__main__":
    main()
