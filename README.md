# Find Your Train

**An offline-first Indian Railways journey companion for train and station search, on-device Cell-ID tracking, saved PNRs and destination alerts.**

© 2026 VibeSyncro Technologies Pvt Ltd. All rights reserved.

> **Indian Railways & NTES disclaimer:** Find Your Train is not affiliated with, endorsed by, or an official app of Indian Railways, IRCTC, CRIS, or NTES.

All timetables, routes, station details, PNR handoffs, and estimated train locations are provided "as is" for informational convenience only. Users rely on railway data at their own sole risk. Always verify departures, platforms, delays, cancellations, and PNR status on official Indian Railways/NTES channels.

Find Your Train is privately maintained proprietary software. **NOT open source. NOT free to reuse.** Read the [LICENSE](LICENSE), [Privacy Policy](PRIVACY_POLICY.md) and [Terms and Conditions](TERMS_AND_CONDITIONS.md) before use.

## Features

- **Offline smart train and station search:** bundled timetable data and SQLite FTS5 support local train, station and route searches without a live search service.
- **On-device Cell-ID train tracking:** Android cellular information is matched against the local `towers.db`; optional GPS fixes may improve the local estimate when location permission is granted.
- **Destination alarms:** local tracking progress can trigger a destination alert while a tracking session is running.
- **Saved PNR manager with external-browser handoff:** save 10-digit PNRs locally, review Active and Past Trips, set local departure reminders, and open the official enquiry page. The app copies the PNR digits to the clipboard; the user pastes and submits them in the external browser. The app does not retrieve PNR status itself.
- **Offline database delta updates:** the updater checks a public release manifest and downloads only changed compressed timetable/tower databases, verifying SHA-256 values before replacement.
- **Community platform confirmation:** platform reports are submitted through a protected RPC and promoted after three distinct daily pseudonymous reports; client reads expose aggregate counts only.

## Data, Privacy and Storage

Read the [Privacy Policy](PRIVACY_POLICY.md) and [Terms and Conditions](TERMS_AND_CONDITIONS.md).

The Android app keeps three separate app-private Room/SQLite databases:

| Database | Contents | Update behaviour |
|---|---|---|
| `timetable.db` | Stations, FTS5 station index, trains, schedules and platform data | Bundled at install; eligible for updates from the public `ci-latest` release assets. |
| `towers.db` | Cell-tower fingerprints used for local Cell-ID matching | Bundled at install; eligible for updates from the public `ci-latest` release assets. |
| `user_data.db` | `saved_pnrs`, `saved_live_trains` and `recent_searches` | Local personal data; excluded from the public database update process. |

Saved PNRs (`saved_pnrs`), saved/active train selections (`saved_live_trains`) and recent searches remain 100% local in `user_data.db`; they are never uploaded to Supabase. The tracking service sends live train/cell pings only after the rider explicitly enables **Share live status** for the current session. A fresh GPS fix may be included. Tapping **Arrived** or **Departed** submits only the selected train, station and event type. Platform selections are submitted through the platform-report RPC with a daily rotating SHA-256 pseudonym; platform reads use an aggregate-only RPC and never expose `reporter_hash`.

Live sharing is off by default and is not auto-enabled by the legacy `share_live_status_default` preference. A random per-install salt used to derive the daily platform pseudonym is held in app-private SharedPreferences; no raw device identifier or personal data is sent.

PNR and NTES actions open the official website in the external browser only. The app does not embed railway pages in a WebView or iframe, scrape their content or automate form submission. The Updates/NTES screen displays zero advertising.

**Storage security:** `user_data.db` is a standard Room/SQLite database in the app-private sandbox. This release does not implement SQLCipher or another app-level database encryption layer. Android Auto Backup is disabled in the manifest.

## Offline Databases & Updates

The Android app bundles `timetable.db` and `towers.db` in its assets for first-launch installation. Timetable imports use immutable, checksum-verified CC0 DataMeet and MIT Indian-Railway-Data snapshots only; the build pipeline does not scrape live railway websites or Google Search HTML. The one-command nationwide refresh, 25-number CPT→SBC audit and local unknown-train queue are documented in [docs/ALL_INDIA_TIMETABLE_INGESTION.md](docs/ALL_INDIA_TIMETABLE_INGESTION.md). Unknown trains are saved locally first; optional signed enrichment requires explicit opt-in, HTTPS endpoint, API token and a pinned RSA key. All enrichment and OTA configuration is disabled by default. The in-app updater checks the current public release metadata and obtains verified offline timetable and tower updates inside the app. It validates downloaded data before replacing local databases and never replaces `user_data.db`. Update artifacts are not linked or catalogued in this README. The app also bundles a read-only `rail_corridor.bin` asset generated from the same OSM/HOT extract used for tower filtering; it is not refreshed by the in-app `ci-latest` updater.

The workflow also attempts optional Pages publishing. To enable Pages hosting, open **Settings → Pages → Build and deployment** and set **Source** to **GitHub Actions**.

The offline data pipeline uses DataMeet station/train/schedule data, OpenCelliD cell data where available, and OpenStreetMap/HOT railway geometry distributed through HDX. These community datasets may be incomplete or stale and are not official live railway feeds. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Distribution

Find Your Train is proprietary software. © 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved. It is distributed only through official channels. This README does not provide public compiled-app or offline-database download links.

## Build the Android App

Requirements: Android SDK, JDK 17 and network access for the initial Gradle dependency download.

```bash
cd android
./gradlew test assembleDebug
```

### Separate web preview

The repository also contains a Vite/React web preview in `src/`. It is a separate developer preview, not the native Android application.

```bash
npm install
npm run dev
```

The development server uses port 3000 by default.

This is a Kotlin/Gradle Android application using Jetpack Compose, Room, bundled SQLite with FTS5, Android Telephony and Location APIs, and WorkManager.

## Build and CI Validation

The GitHub Actions workflow **Android Debug APK, Signed Release APK/AAB and Offline Data** is manual-dispatch only. Pushing changes to `main` or opening a pull request does not trigger its heavy Android build.

The workflow builds and verifies the offline databases, validates Android XML and 22 locale resources, runs JVM unit tests, assembles debug and signed release artifacts, checks APK/AAB signatures, and runs the bundled SQLite FTS5 instrumentation test. Updating `ci-latest` and publishing the release are gated on the required validation and signature steps, including successful FTS5 instrumentation.

No local build result is implied by this documentation.

## Data Attribution & Third-Party Notices

- **OpenCelliD:** cell-tower data attribution under CC BY-SA 4.0.
- **OpenStreetMap contributors / Humanitarian OpenStreetMap Team (HOT) via HDX:** railway geometry subject to ODbL.
- **DataMeet:** community timetable and station snapshot identified by its source as CC0.

Full attribution and additional dependency notices: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## License

**Proprietary — All Rights Reserved. NOT open source. NOT free to reuse.** The application, original source code, UI, branding, documentation and compiled APK/AAB artifacts may not be reused, copied, redistributed, modified, reverse-engineered, decompiled, repackaged, sublicensed or published without prior written permission from VibeSyncro Technologies Pvt Ltd.

See [LICENSE](LICENSE).

## Contact

Grievance & Compliance Officer — VibeSyncro Technologies Pvt Ltd
