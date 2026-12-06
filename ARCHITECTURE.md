# Delhi Bus Live — Architecture & Operations Guide

> Reference documentation covering the system architecture, backend and Android code design, database schema, external service dependencies, configuration, and deployment workflows.

---

## 1. System Overview

**Delhi Bus Live** is a real-time public transit companion for Delhi buses (DTC / Cluster / Electric). Instead of forcing commuters to know exact route numbers beforehand, it groups approaching buses by the **physical approach road** leading to the user's boarding stop, renders live bus positions along swipeable vertical corridors, and provides an in-bus **Journey Mode** with GPS + crowdsourced cell-tower fallback tracking.

```mermaid
flowchart LR
    subgraph Android["Android App (com.delhibus.live)"]
        UI["Jetpack Compose UI\n(CorridorScreen / JourneyScreens)"]
        VM["CorridorViewModel\n(8s polling loop)"]
        FG["JourneyTrackingService\n(Foreground GPS + Cell Estimator)"]
        WM["CellTowerSyncWorker\n(WorkManager 24h sync)"]
        UI <--> VM
        VM <--> FG
    end

    subgraph Backend["FastAPI Backend (backend.main:app)"]
        API["REST Endpoints\n(/api/*, /ping, /health)"]
        GTFS["GtfsIndex\n(data/gtfs_index.pkl)"]
        RT["RealtimeTracker\n(15s async poller)"]
        CORR["Corridor & Journey Builder\n(corridors.py)"]
        CELL["CellTowerRepository\n(cell_towers.py)"]
        API --> GTFS
        API --> CORR
        CORR --> RT
        CORR --> GTFS
        API --> CELL
    end

    subgraph External["External Services"]
        OTD["Delhi OTD API\n(otd.delhi.gov.in GTFS-RT .pb)"]
        NEON["Neon PostgreSQL\n(cell_towers & cell_tower_stops)"]
        GHA["GitHub Actions\n(.github/workflows/wakeup.yml)"]
    end

    VM -->|"HTTPS JSON (OkHttp)"| API
    WM -->|"POST /api/cell-towers/upload"| API
    FG -->|"GET /api/cell-towers/by-stops"| API
    RT -->|"HTTPS GET every POLL_INTERVAL_SEC"| OTD
    CELL -->|"psycopg (DATABASE_URL)"| NEON
    GHA -->|"Daily cron /ping"| API
```

---

## 2. Backend Code Design (`backend/`)

The backend is a **Python 3.12 + FastAPI** application served by **Uvicorn**.

### 2.1 Module Breakdown

| File | Responsibility | Key Symbols |
| :--- | :--- | :--- |
| [main.py](backend/main.py) | FastAPI app initialization, non-blocking startup lifespan, CORS, and HTTP routes. | `lifespan`, `_initialize_app`, `_require_ready`, `AppState` |
| [config.py](backend/config.py) | Loads `.env` and environment variables into an immutable dataclass. | `Settings`, `load_settings` |
| [gtfs_index.py](backend/gtfs_index.py) | Parses `delhi_buses_gtfs.zip`, builds spatial stop lookup, route patterns, monotonic stop projections, stop bearings, and sibling stop grouping; caches to `gtfs_index.pkl`. | `GtfsIndex`, `StopInfo`, `RouteInfo`, `ShapePolyline`, `RoutePattern`, `load_or_build_gtfs_index` |
| [prebuild.py](backend/prebuild.py) | CLI entry point executed at build time so `gtfs_index.pkl` is already warm when the server boots. | `main()` |
| [geo.py](backend/geo.py) | Delhi-calibrated planar meter projection (`DELHI_COS_LAT`), Haversine distance, bearings, polyline interpolation, and fast bounding-box polyline projection. | `PreparedPolyline`, `prepare_polyline`, `project_point_to_prepared`, `approx_dist_m`, `haversine_m` |
| [realtime.py](backend/realtime.py) | Background asyncio loop fetching OTD `VehiclePositions.pb` (or `LOCAL_PB_PATH`), snapping GPS pings onto GTFS route shapes, smoothing bus speed, and redacting secrets in error messages. | `RealtimeTracker`, `LiveVehicle`, `poll_once`, `_sanitize_error` |
| [corridors.py](backend/corridors.py) | Matches origin-to-destination routes, expands across nearby opposite-side/junction stops, merges routes sharing upstream roads into road cards, clusters nearby buses, and builds journey polylines. | `build_corridors_response`, `build_bus_details_response`, `build_journey_route_response` |
| [cell_towers.py](backend/cell_towers.py) | Thread-safe repository for crowdsourced cellular tower centroids and stop links, backed by Neon PostgreSQL (`psycopg`) with automatic SQLite fallback. | `CellTowerRepository`, `CellTowerPayload`, `_is_valid_cell_record` |

### 2.2 Startup & Non-Blocking Initialization

In [main.py](backend/main.py), `lifespan` schedules `_initialize_app()` as a background `asyncio.Task` after yielding briefly (`0.05s`) so Uvicorn binds `$PORT` immediately.
- `/ping` and `/health` respond right away (returning `"initializing"` on `/health` until `ready_event` is set).
- Data routes await `_require_ready()`, returning `503` if initialization failed.
- With `data/gtfs_index.pkl` pre-built by `python -m backend.prebuild`, loading ~6,862 stops and ~2,574 routes takes under a second.

### 2.3 HTTP API Endpoints

| Method & Path | Purpose |
| :--- | :--- |
| `GET /` | Service banner and pointer to `/health`. |
| `GET, HEAD /ping` | Minimal `{"status": "ok"}` keep-alive endpoint for external monitors/cron. |
| `HEAD /health` | Zero-body `200` check for monitors. |
| `GET /health` | Returns index counts (`stops_count`, `routes_count`, `patterns_count`) and live OTD poller diagnostics (`source_mode`, `raw_entities`, `active_matched_buses`, `feed_timestamp`, sanitized `last_error`). |
| `GET /api/stops/search` | Searches stops by name (`q`), optionally filtered to stops reachable from `origin_stop_id`. |
| `GET /api/stops/reachable` | Lists stops reachable from `origin_stop_id`. |
| `GET /api/stops/nearby` | Spatial stop lookup around `(lat, lon)` within `radius_m`. |
| `GET /api/corridors` | Core corridor endpoint: resolves origin (`origin_stop_id` or `lat`/`lon`) + destination (`dest_q`), groups routes by physical approach road (`ROAD_OVERLAP_THRESHOLD = 0.45`), clusters buses within `150m` (`CLUSTER_THRESHOLD_KM = 0.15`), and returns live ETAs. |
| `GET /api/bus-details` | Full stop-by-stop timeline, route classification (`electric`, `ac`, `non_ac`, `devi`), and live coordinates for a route/vehicle. |
| `GET /api/journey-route` | Returns clipped route polylines and ordered stops between origin and destination for in-bus Journey Mode. |
| `POST /api/cell-towers/upload` | Merges up to 250 crowdsourced cell-tower observations into PostgreSQL/SQLite. |
| `GET /api/cell-towers/by-stops` | Fetches mapped cell towers associated with a comma-separated list of `stop_ids` along a journey route. |

### 2.4 Real-Time Matching & Speed Estimation (`realtime.py`)

- Polls `https://otd.delhi.gov.in/api/realtime/VehiclePositions.pb?key=...` every `POLL_INTERVAL_SEC` (15s in production configs; 10s default in `config.py`).
- Filters stale pings older than `MAX_STALE_SEC` (360s) and off-route points farther than `MAX_OFF_ROUTE_M` (1000m in `render.yaml` / `Dockerfile`; 450m in `.env.example`).
- Retains previously matched buses for `MISSING_GRACE_SEC = 45.0` if OTD drops 1–2 updates.
- Clamps estimated speeds between `MIN_SPEED_MPS = 2.5` (9 km/h) and `MAX_SPEED_MPS = 14.0` (50 km/h) using smoothed history across consecutive pings.
- Redacts `OTD_API_KEY` via `_sanitize_error` before writing `last_error` so `/health` never exposes the API key.

### 2.5 Persistence: Neon PostgreSQL & SQLite Fallback (`cell_towers.py`)

When `DATABASE_URL` begins with `postgres://` or `postgresql://`, `CellTowerRepository` connects via `psycopg` (`autocommit=True`) and ensures two tables exist:

- **`cell_towers`**:
  - `cell_key TEXT PRIMARY KEY` (prefixed `LTE:`, `NR:`, `WCDMA:`, or `GSM:`)
  - `mean_lat DOUBLE PRECISION`, `mean_lon DOUBLE PRECISION` (validated within Delhi NCR bounding box `28.20..29.05` lat, `76.75..77.65` lon)
  - `spread_radius_m DOUBLE PRECISION` (clamped `100.0..2500.0` m)
  - `sample_count INTEGER`, `updated_at BIGINT`
- **`cell_tower_stops`**:
  - `(cell_key, stop_id)` composite primary key referencing `cell_towers(cell_key) ON DELETE CASCADE`
  - Indexed on `stop_id` (`idx_cell_tower_stops_stop_id`)

If `DATABASE_URL` is empty or unreachable, it falls back automatically to local SQLite (`data/cell_towers.db`, WAL mode). **Because container disks on Render and Hugging Face Spaces are ephemeral, `DATABASE_URL` (Neon Postgres) is required in production so crowdsourced cell-tower data survives restarts.**

---

## 3. Android App Code Design (`android/`)

Built with **Kotlin 21**, **Jetpack Compose + Material 3**, **OkHttp**, **kotlinx.serialization**, **Play Services Location**, and **WorkManager** (`minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, `applicationId = "com.delhibus.live"`).

### 3.1 Package Structure (`android/app/src/main/kotlin/com/delhibus/live/`)

| Package / File | Responsibility |
| :--- | :--- |
| `MainActivity.kt`, `Navigation.kt`, `NavigationKeys.kt` | Single-activity Compose entry point hosting `MainNavigation` -> `CorridorRoute`. |
| `ui/corridor/CorridorViewModel.kt` | Central `AndroidViewModel` managing `CorridorUiState` across 5 steps (`ORIGIN_SETUP`, `DESTINATION_SETUP`, `MAIN_TRACK`, `JOURNEY_TRACK`, `JOURNEY_END`), `SharedPreferences` (`"delhi_bus_prefs"`), frequent stops/trip history, arrival alarms, and an 8-second (`POLL_INTERVAL_MS`) live corridor polling coroutine. |
| `ui/corridor/CorridorScreen.kt`, `VerticalRoadLane.kt`, `StopGrouping.kt`, `SettingsScreens.kt` | Main UI: origin/destination selectors, swipeable physical approach-road cards (`VerticalRoadLane`), side-by-side bus clusters, settings (including custom server URL override and theme mode), and about screen. |
| `ui/journey/JourneyScreens.kt` | In-bus Journey Mode route chooser, live progress view, and trip end summary. |
| `network/DelhiBusApiClient.kt` | OkHttp client (15s connect, 70s read timeout to tolerate cold starts) + JSON deserialization into DTOs in `model/CorridorModels.kt`. |
| `location/LocationHelper.kt` | Fused location wrapper and runtime permission checks (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`). |
| `location/JourneyPositionEstimator.kt` | Pure-Kotlin 1D route-snapped estimator combining GPS polyline projection, alpha-beta velocity smoothing, dead reckoning between fixes, cell-tower fallback localization, and a 20-second grace window (`DEFAULT_LOSS_GRACE_MS`). |
| `location/CellTowerScanner.kt` | Reads serving and neighbor cellular IDs (LTE, 5G NR, WCDMA, GSM) via `TelephonyManager` using `ACCESS_FINE_LOCATION` (no `READ_PHONE_STATE` required). |
| `location/CellTowerStore.kt` | Bounded on-device JSON store caching observed cell-tower centroids and stop associations; marks records for upload. |
| `location/CellTowerSyncWorker.kt` | `CoroutineWorker` scheduled periodically every 24 hours via WorkManager to batch-upload up to 200 pending cell-tower observations to `/api/cell-towers/upload`. |
| `notifications/JourneyTrackingService.kt` | Foreground service (`foregroundServiceType="location"`) driving `JourneyPositionEstimator`, downloading route cell towers via `/api/cell-towers/by-stops`, scanning nearby towers when GPS is locked, and publishing state to `CorridorViewModel` via `JourneySessionBridge`. |
| `notifications/JourneyNotifier.kt`, `JourneyAlertEvaluator.kt`, `BusAlarmNotifier.kt` | Ongoing journey progress notification, stop-proximity alerts (1-stop-away banner/alarm), and bus arrival alarms. |

### 3.2 Important Client URL Detail

`DEFAULT_SERVER_URL` (`"https://130-210-17-147.sslip.io"`) is defined in [CorridorViewModel.kt](android/app/src/main/kotlin/com/delhibus/live/ui/corridor/CorridorViewModel.kt#L113).
- `resolveInitialServerUrl()` caches the server URL in `SharedPreferences` (`KEY_SERVER_URL`) and uses a one-time `KEY_MIGRATED_OCI = "migrated_oci_v1"` flag to migrate existing installs off the legacy Render URL (`https://delhi-bus-live-api.onrender.com`) without overwriting custom user URLs.

---

## 4. External Services & Infrastructure Dependencies

| Service | Role | Tier / Limits & Notes |
| :--- | :--- | :--- |
| **Delhi OTD Portal (`otd.delhi.gov.in`)** | Source of GTFS static feed (`delhi_buses_gtfs.zip`) and live `VehiclePositions.pb` protobuf feed. | Requires a valid `OTD_API_KEY`. If the key expires or is revoked, `/health` reports `401 Unauthorized` and live buses drop to `0` (static route/stop search still works). |
| **Neon (`neon.tech`)** | Managed serverless PostgreSQL hosting `cell_towers` and `cell_tower_stops`. | Persistent across backend container restarts/redeploys. Connected via `DATABASE_URL` secret. |
| **Hugging Face Spaces (Docker)** | Paid container host (`PRO` plan required for Docker/Gradio; only Static Spaces are free). | Supports port `7860` via [Dockerfile](Dockerfile), but compute-backed Spaces are no longer free. |
| **Oracle Cloud / GCP Always Free VM** | Recommended true 24/7 always-on Linux VM (`OCI` Ampere/AMD or `GCP` `e2-micro`). | Never sleeps, runs [Dockerfile](Dockerfile) or `uvicorn` directly via `systemd`; requires card verification (no charge on Always Free). |
| **Render (`render.yaml`)** | Current free PaaS host (`singapore` region, `free` plan: 512 MB RAM, 750 hrs/month). | Spins down after **15 minutes** of inactivity; keep awake using a 5-min pinger (e.g. UptimeRobot) on `/ping` if this is your only Render free web service. |
| **GitHub Actions (`.github/workflows/wakeup.yml`)** | Scheduled daily HTTP keep-alive pinging `/ping` and `/health` at `23:15 UTC` (`04:45 IST`). | Daily morning wakeup check; insufficient by itself for Render's 15-minute idle timeout. |

---

## 5. Configuration & Environment Variables

| Variable | Default (`config.py` / `Dockerfile`) | Purpose |
| :--- | :--- | :--- |
| `OTD_API_KEY` | `""` (required for live buses) | API key passed to `otd.delhi.gov.in` as `?key=...`. **Secret.** |
| `DATABASE_URL` | `""` (falls back to SQLite) | Neon PostgreSQL connection string (`postgresql://...?sslmode=require`). **Secret.** |
| `GTFS_ZIP_PATH` | `data/delhi_buses_gtfs.zip` | Path to static GTFS zip archive (~29 MB). |
| `GTFS_CACHE_PATH` | `data/gtfs_index.pkl` | Pre-built pickled `GtfsIndex` (~30 MB). |
| `LOCAL_PB_PATH` | `None` | Optional offline `.pb` snapshot used when `OTD_API_KEY` is empty. |
| `POLL_INTERVAL_SEC` | `15` (Docker/Render) / `10` (`config.py`) | Seconds between OTD GTFS-RT polls. |
| `MAX_STALE_SEC` | `360` | Maximum vehicle ping age before ignoring. |
| `MAX_OFF_ROUTE_M` | `1000.0` (Docker/Render) / `450.0` (`.env.example`) | Maximum perpendicular distance (m) from shape polyline to match a vehicle. |
| `DEFAULT_SPEED_MPS` | `5.0` | Fallback bus speed (m/s) when history is unavailable. |
| `CELL_DB_PATH` | `data/cell_towers.db` | Local SQLite path when `DATABASE_URL` is unset. |

---

## 6. Live Production Deployment (Oracle Cloud Always Free)

The backend is deployed 24×7 on an **Oracle Cloud Infrastructure (OCI) Always Free** VM:

- **HTTPS Base URL:** `https://130-210-17-147.sslip.io`
- **Tenancy / Region:** `anandtextme` / `ap-mumbai-1` (India West — Mumbai, `AD-1`)
- **Instance:** `delhi-bus-live-api` (`VM.Standard.E2.1.Micro`, Canonical Ubuntu 24.04, 1 GB RAM + 2 GB `/swapfile`, 46.6 GB boot volume)
- **Public IPv4:** `130.210.17.147`
- **Networking / Firewall:** VCN `delhi-bus-vcn` (`Default Security List`) and guest `iptables` (`netfilter-persistent`) allow TCP `22`, `80`, and `443`.
- **Services on VM:**
  - `delhi-bus-api.service` (`/etc/systemd/system/delhi-bus-api.service`): runs `/home/ubuntu/delhi-bus-live/.venv/bin/uvicorn backend.main:app --host 127.0.0.1 --port 8000` with `/home/ubuntu/delhi-bus-live/.env` (`OTD_API_KEY` + Neon `DATABASE_URL`).
  - `caddy.service` (`/etc/caddy/Caddyfile`): terminates automatic Let's Encrypt HTTPS for `130-210-17-147.sslip.io` and reverse-proxies to `127.0.0.1:8000`.
- **Common Admin Commands (from local dev machine using `~/.ssh/oci_delhi_bus`):**
  ```bash
  # SSH into the server
  ssh -i ~/.ssh/oci_delhi_bus ubuntu@130.210.17.147

  # Check service status & logs
  ssh -i ~/.ssh/oci_delhi_bus ubuntu@130.210.17.147 "sudo systemctl status delhi-bus-api caddy --no-pager && journalctl -u delhi-bus-api -n 30 --no-pager"

  # Update backend code & restart
  tar --exclude='__pycache__' --exclude='*.pyc' -czf - backend requirements.txt | ssh -i ~/.ssh/oci_delhi_bus ubuntu@130.210.17.147 "tar -xzf - -C /home/ubuntu/delhi-bus-live && /home/ubuntu/delhi-bus-live/.venv/bin/pip install -q -r /home/ubuntu/delhi-bus-live/requirements.txt && sudo systemctl restart delhi-bus-api"
  ```

---

## 7. Alternate Docker / Hugging Face Spaces (PRO) Guide

The repository also includes [Dockerfile](Dockerfile), [.dockerignore](.dockerignore), and HF Space metadata in [README.md](README.md). *(Note: Hugging Face now requires a paid **PRO** subscription to create Docker or Gradio Spaces; the OCI VM above runs 24×7 for free.)*

### Step 1: Create the Space
1. Sign in to Hugging Face and create a new **Space**:
   - **SDK:** `Docker` (Blank template)
   - **Hardware:** `CPU basic (2 vCPU · 16 GB · FREE)`
   - **Visibility:** `Public` *(required so the Android app can call `/api/...` without HF auth headers)*.

### Step 2: Configure Secrets on Hugging Face
In your Space **Settings → Variables and secrets**, add two **Repository secrets**:
- `OTD_API_KEY` = your active Delhi OTD API key
- `DATABASE_URL` = your Neon PostgreSQL connection string (from `.env`)

*(Never commit `.env` or put secrets in `README.md` or `Dockerfile`.)*

### Step 3: Push Code + `data/delhi_buses_gtfs.zip`
Because `data/delhi_buses_gtfs.zip` is **29 MB** (above Hugging Face's 10 MB regular Git limit), push using `huggingface_hub` (which handles LFS automatically without needing `git-lfs` installed locally):

```bash
# Inside your project directory (or using a clean venv)
pip install huggingface_hub
huggingface-cli login   # paste an HF Write access token

# Upload only the backend files needed by Docker (respecting .dockerignore-style exclusions)
huggingface-cli upload <hf-username>/<space-name> Dockerfile Dockerfile --repo-type=space
huggingface-cli upload <hf-username>/<space-name> README.md README.md --repo-type=space
huggingface-cli upload <hf-username>/<space-name> requirements.txt requirements.txt --repo-type=space
huggingface-cli upload <hf-username>/<space-name> backend backend --repo-type=space
huggingface-cli upload <hf-username>/<space-name> data/delhi_buses_gtfs.zip data/delhi_buses_gtfs.zip --repo-type=space
```

*(Alternatively, install `git-lfs`, clone the Space repo, copy `Dockerfile`, `README.md`, `requirements.txt`, `backend/`, and `data/delhi_buses_gtfs.zip`, track `*.zip` with `git lfs track "*.zip"`, and `git push`.)*

### Step 4: Verify Live Endpoints
Once the Space builds and shows **Running**, your base URL is:
`https://<hf-username>-<space-name>.hf.space`

Verify:
- `GET https://<hf-username>-<space-name>.hf.space/ping` -> `{"status":"ok"}`
- `GET https://<hf-username>-<space-name>.hf.space/health` -> `"status": "ok"`, check `realtime.source_mode == "otd_live"`
- `POST/GET /api/cell-towers/...` -> confirms `"backend": "postgres"` (Neon connected)

### Step 5: Point Android App & Daily Wakeup Workflow to HF Space
1. Update the URL in [.github/workflows/wakeup.yml](.github/workflows/wakeup.yml) from `onrender.com` to `https://<hf-username>-<space-name>.hf.space`.
2. Update `DEFAULT_SERVER_URL` (and add a `migrated_hf_v1` migration flag in `resolveInitialServerUrl()`) in [CorridorViewModel.kt](android/app/src/main/kotlin/com/delhibus/live/ui/corridor/CorridorViewModel.kt).

---

## 8. Local Development & Testing

- **Run backend locally:**
  ```bash
  ./start_server.sh
  ```
- **Run backend test suite (`tests/test_corridors.py`):**
  ```bash
  .venv/bin/pytest -q
  ```
- **Build Docker image locally (optional):**
  ```bash
  docker build -t delhi-bus-live .
  docker run --rm -p 7860:7860 --env-file .env delhi-bus-live
  ```
