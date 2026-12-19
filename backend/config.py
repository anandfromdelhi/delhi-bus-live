"""Application configuration loaded from environment and .env."""

from dataclasses import dataclass
import os
from pathlib import Path
from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")


DEFAULT_OTD_REALTIME_URL = (
    "https://dts-backend.transportstack.in/api/dataset/otd/get-file"
    "?agency=delhi-buses&category=realtime_gtfs&filename=VehiclePositions.pb"
)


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
    database_url: str = ""
    cell_db_path: Path = BASE_DIR / "data" / "cell_towers.db"
    metro_obs_db_path: Path = BASE_DIR / "data" / "metro_observations.db"
    telemetry_db_path: Path = BASE_DIR / "data" / "telemetry.db"
    app_feed_db_path: Path = BASE_DIR / "data" / "app_feed.db"
    bus_alerts_db_path: Path = BASE_DIR / "data" / "bus_alerts.db"
    app_feedback_db_path: Path = BASE_DIR / "data" / "app_feedback.db"
    ads_media_dir: Path = BASE_DIR / "data" / "ads"
    firebase_service_account_path: Path | None = None
    metro_gtfs_dir: Path = BASE_DIR / "data" / "metro" / "dmrc_static_gtfs_v1"
    metro_gates_xlsx_path: Path = BASE_DIR / "data" / "metro" / "dmrc_station_and_gate_locations.xlsx"
    metro_pathways_dir: Path = BASE_DIR / "data" / "metro" / "pathways"
    metro_cache_path: Path = BASE_DIR / "data" / "metro_index.pkl"
    shared_mobility_gtfs_dir: Path = BASE_DIR / "data" / "shared_mobility" / "shared_mobility_gtfs_v1"
    shared_mobility_cache_path: Path = BASE_DIR / "data" / "shared_mobility_index.pkl"
    places_db_path: Path = BASE_DIR / "data" / "places.db"
    places_cache_db_path: Path = BASE_DIR / "data" / "places_cache.db"
    aliases_path: Path = BASE_DIR / "data" / "delhi_aliases.json"
    photon_url: str = "https://photon.komoot.io/api/"
    photon_timeout_sec: float = 1.5
    admin_dashboard_key: str = ""
    otd_realtime_url: str = DEFAULT_OTD_REALTIME_URL


def load_settings() -> Settings:
    """Build Settings from environment variables with sensible defaults."""
    local_pb_raw = os.getenv("LOCAL_PB_PATH", "").strip()
    cell_db_raw = os.getenv("CELL_DB_PATH", "").strip()
    metro_obs_db_raw = os.getenv("METRO_OBS_DB_PATH", "").strip()
    telemetry_db_raw = os.getenv("TELEMETRY_DB_PATH", "").strip()
    app_feed_db_raw = os.getenv("APP_FEED_DB_PATH", "").strip()
    bus_alerts_db_raw = os.getenv("BUS_ALERTS_DB_PATH", "").strip()
    app_feedback_db_raw = os.getenv("APP_FEEDBACK_DB_PATH", "").strip()
    ads_media_raw = os.getenv("ADS_MEDIA_DIR", "").strip()
    firebase_sa_raw = os.getenv("FIREBASE_SERVICE_ACCOUNT_PATH", "").strip()
    metro_gtfs_raw = os.getenv("METRO_GTFS_DIR", "").strip()
    metro_gates_raw = os.getenv("METRO_GATES_XLSX_PATH", "").strip()
    metro_pathways_raw = os.getenv("METRO_PATHWAYS_DIR", "").strip()
    metro_cache_raw = os.getenv("METRO_CACHE_PATH", "").strip()
    sm_gtfs_raw = os.getenv("SHARED_MOBILITY_GTFS_DIR", "").strip()
    sm_cache_raw = os.getenv("SHARED_MOBILITY_CACHE_PATH", "").strip()
    places_db_raw = os.getenv("PLACES_DB_PATH", "").strip()
    places_cache_db_raw = os.getenv("PLACES_CACHE_DB_PATH", "").strip()
    aliases_raw = os.getenv("ALIASES_PATH", "").strip()
    photon_url_raw = os.getenv("PHOTON_URL", "").strip()
    realtime_url_raw = os.getenv("OTD_REALTIME_URL", "").strip()
    return Settings(
        otd_api_key=os.getenv("OTD_API_KEY", "").strip(),
        gtfs_zip_path=BASE_DIR / os.getenv("GTFS_ZIP_PATH", "data/delhi_buses_gtfs.zip"),
        gtfs_cache_path=BASE_DIR / os.getenv("GTFS_CACHE_PATH", "data/gtfs_index.pkl"),
        local_pb_path=Path(local_pb_raw) if local_pb_raw else None,
        poll_interval_sec=int(os.getenv("POLL_INTERVAL_SEC", "10")),
        max_stale_sec=int(os.getenv("MAX_STALE_SEC", "360")),
        max_off_route_m=float(os.getenv("MAX_OFF_ROUTE_M", "1000.0")),
        default_speed_mps=float(os.getenv("DEFAULT_SPEED_MPS", "5.0")),
        database_url=os.getenv("DATABASE_URL", "").strip(),
        cell_db_path=Path(cell_db_raw) if cell_db_raw else (BASE_DIR / "data" / "cell_towers.db"),
        metro_obs_db_path=(
            Path(metro_obs_db_raw)
            if metro_obs_db_raw
            else (BASE_DIR / "data" / "metro_observations.db")
        ),
        telemetry_db_path=(
            Path(telemetry_db_raw) if telemetry_db_raw else (BASE_DIR / "data" / "telemetry.db")
        ),
        app_feed_db_path=(
            Path(app_feed_db_raw) if app_feed_db_raw else (BASE_DIR / "data" / "app_feed.db")
        ),
        bus_alerts_db_path=(
            Path(bus_alerts_db_raw) if bus_alerts_db_raw else (BASE_DIR / "data" / "bus_alerts.db")
        ),
        app_feedback_db_path=(
            Path(app_feedback_db_raw) if app_feedback_db_raw else (BASE_DIR / "data" / "app_feedback.db")
        ),
        ads_media_dir=(
            Path(ads_media_raw) if ads_media_raw else (BASE_DIR / "data" / "ads")
        ),
        firebase_service_account_path=(
            (BASE_DIR / firebase_sa_raw)
            if (firebase_sa_raw and not Path(firebase_sa_raw).is_absolute())
            else (Path(firebase_sa_raw) if firebase_sa_raw else None)
        ),
        metro_gtfs_dir=(
            Path(metro_gtfs_raw)
            if metro_gtfs_raw
            else (BASE_DIR / "data" / "metro" / "dmrc_static_gtfs_v1")
        ),
        metro_gates_xlsx_path=(
            Path(metro_gates_raw)
            if metro_gates_raw
            else (BASE_DIR / "data" / "metro" / "dmrc_station_and_gate_locations.xlsx")
        ),
        metro_pathways_dir=(
            Path(metro_pathways_raw)
            if metro_pathways_raw
            else (BASE_DIR / "data" / "metro" / "pathways")
        ),
        metro_cache_path=(
            Path(metro_cache_raw)
            if metro_cache_raw
            else (BASE_DIR / "data" / "metro_index.pkl")
        ),
        shared_mobility_gtfs_dir=(
            Path(sm_gtfs_raw)
            if sm_gtfs_raw
            else (BASE_DIR / "data" / "shared_mobility" / "shared_mobility_gtfs_v1")
        ),
        shared_mobility_cache_path=(
            Path(sm_cache_raw)
            if sm_cache_raw
            else (BASE_DIR / "data" / "shared_mobility_index.pkl")
        ),
        places_db_path=(
            Path(places_db_raw) if places_db_raw else (BASE_DIR / "data" / "places.db")
        ),
        places_cache_db_path=(
            Path(places_cache_db_raw)
            if places_cache_db_raw
            else (BASE_DIR / "data" / "places_cache.db")
        ),
        aliases_path=(
            Path(aliases_raw) if aliases_raw else (BASE_DIR / "data" / "delhi_aliases.json")
        ),
        photon_url=photon_url_raw or "https://photon.komoot.io/api/",
        photon_timeout_sec=float(os.getenv("PHOTON_TIMEOUT_SEC", "1.5")),
        admin_dashboard_key=os.getenv("ADMIN_DASHBOARD_KEY", "").strip(),
        otd_realtime_url=realtime_url_raw or DEFAULT_OTD_REALTIME_URL,
    )
