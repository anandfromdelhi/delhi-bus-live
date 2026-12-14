# Privacy Policy — CityZip

**Effective Date:** December 13, 2026

CityZip ("the App") is an independent public transit companion for Delhi-NCR buses and Delhi Metro routes. Your privacy is important to us, and the App is designed to collect as little data as possible.

## 1. Information We Access, Process & Sync
- **Approximate / Precise Location (Optional):**
  - When you search for nearby bus stops, nearby metro stations, view live buses near you, or fetch post-journey exit-gate/feeder context (`/api/stops/end-context`), the App reads your device coordinates to query our backend API (`https://130-210-17-147.sslip.io`).
  - When you explicitly start an active **Live Journey** (Bus or Metro via Route Navigation), the App runs an Android foreground service (`location | dataSync | microphone`, with a persistent ongoing notification and an in-app **End** control) that tracks your location while your screen is locked or while using other apps to estimate stop-by-stop progress, deliver pre-arrival / interchange alerts, and prompt before ending when you reach your destination.
- **Cellular Tower Signals (Optional, During Journeys):** When you grant Fine Location permission and start a live Bus or Metro journey, the App reads nearby cellular serving-tower identifiers (MCC, MNC, TAC/LAC, CID/NCI, radio network type, and signal strength in dBm—never your phone number, SIM serial, or IMSI) to estimate route progress when GPS is unavailable (such as inside underground Metro tunnels). Aggregated, anonymous cell-tower observations and centroids mapped to transit stop IDs (`<stop_id>` or `metro:<station_id>`) are periodically synced to our backend (`/api/cell-towers/upload`) to improve transit positioning for commuters.
- **Microphone for Metro Announcements (Optional, On-Device RAM Only):** If you opt in to **Metro Announcement Listening** after viewing the in-app disclosure and granting `RECORD_AUDIO` permission during an active Metro journey, the App runs a two-stage on-device audio pipeline (an acoustic speech-band pre-filter followed by a bundled offline Sherpa-ONNX Whisper-tiny speech model) strictly in volatile device RAM to detect upcoming Metro stations, door-opening sides (`LEFT` / `RIGHT`), interchanges, and delay announcements. **Raw audio is never recorded, saved to device storage, cached, or uploaded to any server.** Listening stops automatically when you toggle **Mic** off or end your Metro journey. Only anonymous, structured transit observations (Metro `station_id`, line/headsign, `door_side`, optional delay flag, and recognition confidence) may be uploaded (`/api/metro/observations/upload`) to improve station door-side and delay alerts.
- **Display Over Other Apps (Optional):** If you enable the **Floating Journey Alert Bubble** (`SYSTEM_ALERT_WINDOW`), the App draws a compact, draggable, dismissible pill over other apps during an active Bus or Metro journey showing stops/stations remaining, ETA, next-stop arrival flashes, door-side hints, and interchange warnings. No screen contents or touches from other apps are read, logged, or transmitted.
- **Camera (Optional, On-Device Only):** When you use the bus board or metro sign scanner, the App requests Camera permission to run on-device optical character recognition (Google ML Kit). Camera frames are processed strictly on your device and are never saved or uploaded.
- **Notifications & Vibration (Optional):** If you enable a bus arrival watch or live journey alerts (`POST_NOTIFICATIONS`, `VIBRATE`), the App posts local progress notifications (silent updates at regular stops, sound/vibration alerts for interchanges and final approaching stops, and an arrival confirmation prompt).
- **Scheduled Bus Arrival Push Alerts (Optional, Firebase Cloud Messaging):** If you schedule a recurring or next-day bus arrival alert, CityZip registers an anonymous Firebase Cloud Messaging (FCM) device push token paired with your local random installation UUID (`POST /api/push-token`) and your selected route, stop, and time window (`POST /api/bus-alerts`). No Firebase Authentication, Analytics, or Ad SDKs are used, and the push token is used solely to deliver your requested bus arrival alarms.
- **Anonymous Crash & Usage Diagnostics:** The App generates a random local installation UUID in app preferences to report crash stack traces, non-fatal technical errors, device manufacturer/model, Android OS version, and aggregated feature usage counts (without names, contacts, phone numbers, or accounts) to help diagnose bugs and maintain reliability.
- **On-Device Preferences:** Saved trips, frequent stops, language, theme (`Light` / `Dark` / `System`), Metro map preferences (Schematic vs. 3D Delhi Map), alert lead timing, and Floating Bubble / Mic opt-in toggles are stored locally in Android `SharedPreferences`.

## 2. Third-Party Services & External App Links
- **Map Tiles:** Interactive maps are rendered using MapLibre with vector map tiles provided by OpenFreeMap (based on OpenStreetMap data). Standard HTTPS requests for map tiles may expose your IP address to the tile CDN.
- **In-App Announcements, Play Store Updates & Sponsored Banners:** On app launch, CityZip fetches active transit announcements, optional promotional banners labeled **Ads**, and live business contact text from our backend (`/api/app-feed`), and checks Google Play's In-App Updates API when installed via Google Play. Sponsored banners record only anonymous, aggregate per-banner view/click totals (no device identifiers or user profiles). Tapping an ad banner always displays a confirmation prompt before leaving CityZip to an external website or third-party app listing.
- **Ride-Hailing & Navigation Handoffs (Optional User-Initiated Actions):** On the post-journey End Screen, tapping **Rapido**, **Uber**, **Ola**, or **Navigate to Exit Gate** checks package visibility for the selected ride-hailing app (`com.rapido.passenger`, `com.ubercab`, `com.olacabs.customer` declared in `<queries>`) or Google Maps and opens a standard deep link passing your destination / selected exit-gate coordinates only when you tap that button. CityZip receives no account, payment, or trip data back from those third-party apps.

## 3. Information We Do Not Collect
- No user accounts, logins, sign-ups, names, phone numbers, email addresses, or contacts.
- No storage or server upload of microphone recordings or camera images.
- No third-party advertising SDKs, Google Advertising IDs, or cross-app behavioral ad tracking.
- No sale or sharing of personal data with advertisers or data brokers.

## 4. Data Retention & User Controls
- You can deny or revoke Location, Microphone, Overlay, Camera, or Notification permissions at any time in Android System Settings, or pause live Mic listening and Floating Bubbles anytime inside the App.
- Local preferences and history stored on-device can be erased by clearing App storage or uninstalling CityZip.
- Crowdsourced cellular centroids and Metro door-side/delay votes uploaded to the backend contain only anonymous transit stop IDs and hardware-free aggregate counts, with no user or device identity attached.

## 5. Data Source & Disclaimer
CityZip is **not** affiliated with, endorsed by, or operated by Delhi Transport Corporation (DTC), DIMTS, Delhi Metro Rail Corporation (DMRC), the Government of NCT of Delhi, Rapido, Uber, or Ola. Public transit schedules, stops, and real-time bus positions are sourced from Delhi Open Transit Data (OTD) and open GTFS datasets.

## 6. Contact
For privacy questions, data inquiries, or deletion requests, please contact:
- **Email:** mahalaxmiagencydelhi@gmail.com
- **GitHub Issues:** https://github.com/anandfromdelhi/delhi-bus-live/issues
