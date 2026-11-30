"""Application configuration loaded from environment and .env."""

from dataclasses import dataclass
import os
from pathlib import Path
from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")


@dataclass(frozen=True)
class Settings:
    """Runtime settings for GTFS static data and OTD realtime polling."""

    otd_api_key: str
    gtfs_zip_path: Path
    gtfs_cache_path: Path
    local_pb_path: Path | None
    poll_interval_sec: int
    max_stale_sec: int
    max_off_route_m: float
    default_speed_mps: float
    otd_realtime_url: str = "https://otd.delhi.gov.in/api/realtime/VehiclePositions.pb"


def load_settings() -> Settings:
    """Build Settings from environment variables with sensible defaults."""
    local_pb_raw = os.getenv("LOCAL_PB_PATH", "").strip()
    return Settings(
        otd_api_key=os.getenv("OTD_API_KEY", "").strip(),
        gtfs_zip_path=BASE_DIR / os.getenv("GTFS_ZIP_PATH", "data/delhi_buses_gtfs.zip"),
        gtfs_cache_path=BASE_DIR / os.getenv("GTFS_CACHE_PATH", "data/gtfs_index.pkl"),
        local_pb_path=Path(local_pb_raw) if local_pb_raw else None,
        poll_interval_sec=int(os.getenv("POLL_INTERVAL_SEC", "10")),
        max_stale_sec=int(os.getenv("MAX_STALE_SEC", "360")),
        max_off_route_m=float(os.getenv("MAX_OFF_ROUTE_M", "1000.0")),
        default_speed_mps=float(os.getenv("DEFAULT_SPEED_MPS", "5.0")),
    )
