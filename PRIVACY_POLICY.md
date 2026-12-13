# Privacy Policy — CityZip

**Effective Date:** December 13, 2026

CityZip ("the App") is an independent public transit companion for buses and metro services in Delhi-NCR, India. Your privacy is important to us, and the App is designed to collect as little data as possible.

## 1. Information We Access & Collect
- **Approximate / Precise Location (Optional):**
  - When you search for nearby bus stops, nearby metro stations, or view live buses near you, the App reads your device coordinates to query our backend API (`https://130-210-17-147.sslip.io`).
  - When you explicitly start an active **Live Journey**, the App runs a foreground service (with an ongoing notification) that continuously tracks your location—including while your screen is locked—to estimate stop-by-stop progress and trigger destination wake-up alerts.
- **Cellular Tower Signals (Optional, During Journeys):** When you grant fine location permission and track a journey, the App reads nearby cellular tower identifiers (LTE/5G NR/WCDMA/GSM cell IDs and signal strength—never your phone number, SIM serial, or IMSI) to estimate your position along the route when GPS is weak. Aggregated, anonymous cell-tower location centroids associated with transit stops are periodically synced to our backend to improve transit positioning for all commuters.
- **Camera (Optional, On-Device Only):** When you use the bus board or metro sign scanner, the App requests Camera permission to run on-device optical character recognition (ML Kit). Camera frames are processed strictly on your device and are never saved or uploaded.
- **Anonymous Crash & Usage Diagnostics:** The App generates a random installation ID in local preferences to report crash stack traces, non-fatal technical errors, device manufacturer/model, Android OS version, and aggregated screen/feature usage (without names, contacts, phone numbers, or personal accounts) to help fix bugs and improve reliability.
- **On-Device Preferences:** Your frequently selected starting and destination bus stops, saved trips, language, and theme preference (Light / Dark / System) are stored locally on your device using Android `SharedPreferences`.
- **Notifications (Optional):** If you enable a bus arrival alert or start a live journey, the App requests notification permission strictly to deliver local progress and arrival alerts on your device.

## 2. Third-Party Services
- **Map Tiles:** Interactive maps are rendered using MapLibre with map tiles provided by OpenFreeMap (based on OpenStreetMap data). Standard network requests to load map tiles may expose your IP address to the tile server.

## 3. Information We Do Not Collect
- No user accounts, sign-ups, names, phone numbers, email addresses, or contacts.
- No third-party advertising SDKs or behavioral ad tracking.
- No sale or sharing of personal data with advertisers or data brokers.

## 4. Data Source & Disclaimer
CityZip is **not** affiliated with, endorsed by, or operated by Delhi Transport Corporation (DTC), DIMTS, DMRC, or the Government of NCT of Delhi. Public transit routes and real-time vehicle positions are sourced from Delhi Open Transit Data (OTD).

## 5. Contact
For questions, data deletion requests, or feedback regarding this Privacy Policy, please contact:
- **Email:** mahalaxmiagencydelhi@gmail.com
- **GitHub Issues:** https://github.com/anandfromdelhi/delhi-bus-live/issues
