# CityZip — Google Play Console Submission Guide

## 1. Release Bundle & Build Details
- **AAB Path:** `android/app/build/outputs/bundle/release/app-release.aab`
- **Package Name (`applicationId`):** `com.cityzip.live`
- **Version:** `1.3.2` (`versionCode = 7`)
- **SDK:** `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`
- **Signing:** Signed with `key/delhi-bus-live-release.jks` via `android/keystore.properties`
- **Optional CI Optimization:** Pass `-PreleaseMinify=true` to `./gradlew bundleRelease` on higher-RAM machines to enable R8 shrinking/obfuscation.

---

## 2. Store Listing Copy

### App Name (30 chars max)
`CityZip`

### Short Description (80 chars max)
`Live Delhi DTC & Electric bus tracker, Metro map, and stop-by-stop alerts.`
*(74 characters)*

### Full Description (4000 chars max)
```text
CityZip is your real-time public transit companion for Delhi-NCR buses and Delhi Metro. Stop guessing at bus stands—see live GPS-tracked DTC, Electric, DEVI, and Cluster buses approaching your stop, plan Metro + Bus journeys, and get reliable stop-by-stop wake-up alerts.

KEY FEATURES

• Live Approaching Buses & Road Corridors
Select your boarding stand and destination to see every approaching bus grouped cleanly by road corridor, with AC/Non-AC and Electric/CNG badges, distance away, and live ETAs.

• Buses Near You (Live Map)
View live DTC and electric buses moving around your GPS location or any panned area on an interactive Delhi map, with AC and Electric filters.

• Bus Route Search & Timings
Search any Delhi bus route number to inspect all stops, first/last bus timings, headway frequency, and live buses currently on that route.

• Live Bus & Metro Navigation
Start live stop-by-stop tracking with GPS and underground cell-tower fallback. View your route on a timeline, simplified Metro schematic, or 3D Delhi Map with a live speedometer and optional floating alert bubble.

• Arrival & Scheduled Bus Alerts
Set 1-stop-away arrival watches, destination wake-up alarms (works even when your screen is locked), and recurring scheduled bus arrival alerts.

• Offline Bus Board & Metro Sign Scanner
Point your camera at a bus route board or Metro station sign to recognize route numbers and station names completely offline using on-device OCR.

• Optional On-Device Metro Announcement Listener
During Metro rides, optionally enable RAM-only on-device announcement detection to get upcoming station, door-opening side (Left/Right), and delay hints—even inside underground tunnels. Raw audio is never recorded or uploaded.

• Last-Mile Exit Gates & Feeders
View Metro exit gates, nearby areas, and last-mile feeder stands at your destination, with quick handoffs to Maps, Rapido, Uber, or Ola.

• Bilingual Support
Available in English and हिन्दी (Hindi), with Light, Dark, and System themes.

DATA SOURCE & DISCLAIMER
CityZip is an independent commuter utility and is NOT affiliated with, endorsed by, or operated by Delhi Transport Corporation (DTC), DIMTS, Delhi Metro Rail Corporation (DMRC), or the Government of NCT of Delhi. Public transit schedules and real-time vehicle feeds are sourced from Delhi Open Transit Data (OTD) and open GTFS datasets.
```

### Release Notes (`1.3.2` / `versionCode 7`)
```text
• Updated scheduled bus alert "Weekdays" option to cover Monday–Saturday.
• Fixed a startup/OCR scanner crash on certain devices when ML Kit text recognition is unavailable.
• Improved backend response caching for Metro network data.
```

### Release Notes (`1.3.0` / `versionCode 5`)
```text
• Improved Buses Near You map: smoother 5 km launch mode, pan-to-load updates, and GPS recenter controls.
• Added 3D speedometer, smoother navigation pointer, and alert-to-track deep links.
• Increased maximum scheduled bus alerts to 10 with improved retry reliability.
• Added Help & Complaints, App Feedback, and Settings monitor improvements.
```

---

## 3. Store Graphics Checklist
- **App Icon (512×512 PNG):** `store_assets/ic_launcher_512.png`
- **Feature Graphic (1024×500 PNG):** `store_assets/feature_graphic_1024x500.png`
- **Phone Screenshots:** `app-screenshots/` (16 PNGs, `1080×2400` — pick up to 8 for Play Console phone screenshots) and legacy `screenshots/` (5 JPEGs)

---

## 4. Privacy Policy URL
- **Endpoint added to backend:** `/privacy` (and `/privacy-policy`), backed by `backend/privacy_policy.html`.
- **Live URL (once backend is deployed):** `https://130-210-17-147.sslip.io/privacy`

---

## 5. App Content & Play Console Declarations

### Government Apps
- **Is this a government app?** **No** (Independent transit utility; disclaimer is included in Store Listing, In-App About screen, and Privacy Policy).

### Ads
- **Does your app contain ads?** **Yes** (CityZip displays optional promotional banners labeled **Ads** fetched from `/api/app-feed`, with a confirmation dialog before opening external links; no third-party Ad SDKs or Advertising IDs are used).

### Data Safety Form
- **Does your app collect or share any of the required user data types?** **Yes**
- **Is all user data collected encrypted in transit?** **Yes** (HTTPS)
- **Do you provide a way for users to request that their data is deleted?** **Yes** (via email `mahalaxmiagencydelhi@gmail.com` or GitHub Issues; no user accounts exist).

**Data Types Collected:**
1. **Location — Approximate / Precise location**
   - *Collected:* Yes (ephemeral queries for nearby stops/buses; active foreground journey tracking; anonymous cell-tower centroids mapped to stop IDs).
   - *Shared:* No.
   - *Purpose:* App functionality, Analytics (aggregated transit positioning).
   - *Optional:* Yes (user can deny permission or type stops manually).
2. **App activity — App interactions**
   - *Collected:* Yes (aggregated feature usage counts, ad banner view/click totals).
   - *Shared:* No.
   - *Purpose:* Analytics.
3. **App info and performance — Crash logs & Diagnostics**
   - *Collected:* Yes (crash stack traces, non-fatal technical errors).
   - *Shared:* No.
   - *Purpose:* App functionality, Analytics.
4. **Device or other IDs**
   - *Collected:* Yes (random local installation UUID + FCM push token when scheduling bus alerts).
   - *Shared:* No.
   - *Purpose:* App functionality (push alarm delivery & crash diagnostics).

*Not collected:* Personal info (name, email, phone, address), Audio files (processed strictly in volatile RAM), Photos/Videos (camera OCR is strictly on-device), Contacts, Financial info.

### Foreground Service Permissions (`AndroidManifest.xml`)
Play Console will ask for justification (and short screen-recording demos) for each declared `foregroundServiceType`:
1. **`location`** (`JourneyTrackingService`):
   - *Use case:* Real-time turn-by-turn / stop-by-stop Bus and Metro journey navigation while the user's screen is locked or while using other apps, delivering pre-arrival and destination wake-up alerts.
2. **`dataSync`** (`JourneyTrackingService`, `BusArrivalWatchService`):
   - *Use case:* Polling live approaching bus positions for a user-initiated 1-stop-away bus arrival watch, and syncing anonymous transit cell-tower/metro observations during active journeys.
3. **`microphone`** (`JourneyTrackingService`):
   - *Use case:* User-opted-in, RAM-only on-device speech recognition (Sherpa-ONNX) during active Metro journeys to detect station announcements, door-opening side, and delays inside underground tunnels. Stops automatically when toggled off or when the journey ends.

### Other Sensitive Permissions
- **`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`:** Foreground-only (no `ACCESS_BACKGROUND_LOCATION` requested). Used for nearest stops, nearby buses map, and active foreground-service journey tracking.
- **`SYSTEM_ALERT_WINDOW`:** Optional Floating Journey Alert Bubble showing stops remaining and arrival flashes over other apps during an active trip.
- **`CAMERA`:** Optional offline ML Kit OCR scanner for bus route boards and Metro station signs.
- **`RECORD_AUDIO`:** Optional RAM-only Metro announcement listener (with prominent in-app disclosure dialog before prompting).
- **`POST_NOTIFICATIONS`:** Journey progress, destination wake-up alarms, and scheduled bus arrival push alerts.
