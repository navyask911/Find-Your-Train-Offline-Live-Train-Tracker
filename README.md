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
- **Local platform confirmation:** platform suggestions and consensus are handled locally in the current release; platform reports are not uploaded to a community backend.

## Data, Privacy and Storage

Read the [Privacy Policy](PRIVACY_POLICY.md) and [Terms and Conditions](TERMS_AND_CONDITIONS.md).

The Android app keeps three separate app-private Room/SQLite databases:

| Database | Contents | Update behaviour |
|---|---|---|
| `timetable.db` | Stations, FTS5 station index, trains, schedules and platform data | Bundled at install; eligible for updates from the public `ci-latest` release assets. |
| `towers.db` | Cell-tower fingerprints used for local Cell-ID matching | Bundled at install; eligible for updates from the public `ci-latest` release assets. |
| `user_data.db` | `saved_pnrs`, `saved_live_trains` and `recent_searches` | Local personal data; excluded from the public database update process. |

Saved PNRs and saved/active train selections remain on the device. This release does not send PNRs, train identity, GPS/cell pings, manual reports or platform reports to Supabase. The source still contains a Supabase helper with method definitions, but no current Android screen or service invokes its upload/read methods.

**Legacy preference disclosure:** For backward compatibility, the legacy `share_live_status_default` preference may still be stored locally in Android SharedPreferences. It is **not displayed in the Settings UI**, cannot be toggled by the user, and does not transmit any data to Supabase; Supabase upload/read paths are disabled in this release. No train identity, cell metadata, GPS fix or PNR is transmitted to Supabase by the current Android app.

PNR and NTES actions open the official website in the external browser only. The app does not embed railway pages in a WebView or iframe, scrape their content or automate form submission. The Updates/NTES screen displays zero advertising.

**Storage security:** `user_data.db` is a standard Room/SQLite database in the app-private sandbox. This release does not implement SQLCipher or another app-level database encryption layer. Android Auto Backup is disabled in the manifest.

## Offline Databases & Updates

The Android app bundles `timetable.db` and `towers.db` in its assets for first-launch installation. The in-app updater retrieves:

- `manifest.json` from the public `ci-latest` GitHub Release.
- `timetable.db.gz` and `towers.db.gz` from the same GitHub Release.

It verifies compressed-file SHA-256 values from the manifest before replacing the corresponding local databases. It never replaces `user_data.db`.

The updater uses GitHub Release asset URLs directly and does not depend on GitHub Pages. The workflow also attempts optional Pages publishing. The latest verified workflow reported Pages hosting as unavailable. To enable Pages hosting, open **Settings → Pages → Build and deployment** and set **Source** to **GitHub Actions**.

The offline data pipeline uses DataMeet station/train/schedule data, OpenCelliD cell data where available, and OpenStreetMap/HOT railway geometry distributed through HDX. These community datasets may be incomplete or stale and are not official live railway feeds. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Download the Latest CI Release

The [`ci-latest` prerelease](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/tag/ci-latest) contains six assets:

| Asset | Purpose | Download |
|---|---|---|
| `app-release.apk` | Signed Android release APK | [Download APK](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/app-release.apk) |
| `app-release.aab` | Signed Android App Bundle | [Download AAB](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/app-release.aab) |
| `app-debug.apk` | Debug build for testing | [Download debug APK](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/app-debug.apk) |
| `timetable.db.gz` | Compressed offline timetable database | [Download timetable](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/timetable.db.gz) |
| `towers.db.gz` | Compressed offline cell-tower database | [Download towers](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/towers.db.gz) |
| `manifest.json` | Database versions, metadata and SHA-256 values | [Download manifest](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/releases/download/ci-latest/manifest.json) |

The CI workflow verifies the signed release APK with `apksigner` and the AAB with `jarsigner` before publication. The debug APK is intended for testing, not store distribution.

## Build the Android App

Requirements: Android SDK, JDK 17 and network access for the initial Gradle dependency download.

```bash
cd android
./gradlew test assembleDebug
```

The debug APK is produced at:

`android/app/build/outputs/apk/debug/app-debug.apk`

### Separate web preview

The repository also contains a Vite/React web preview in `src/`. It is a separate developer preview, not the native Android application.

```bash
npm install
npm run dev
```

The development server uses port 3000 by default.

This is a Kotlin/Gradle Android application using Jetpack Compose, Room, bundled SQLite with FTS5, Android Telephony and Location APIs, and WorkManager.

## Build and CI Validation

The GitHub Actions workflow **Android Debug APK, Signed Release APK/AAB and Offline Data** runs for pushes to `main` and the configured build branch, and for pull requests targeting `main`.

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
