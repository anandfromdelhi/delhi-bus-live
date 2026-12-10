"""Pre-build and verify the GTFS cache so server startup is sub-second."""

import logging

from backend.config import load_settings
from backend.gtfs_index import load_or_build_gtfs_index
from backend.metro_index import load_or_build_metro_index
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


if __name__ == "__main__":
    main()
