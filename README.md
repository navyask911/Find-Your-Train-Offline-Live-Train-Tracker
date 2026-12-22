# Find Your Train

**Offline-first Indian Railways Android companion** built with Kotlin, Jetpack Compose, Room, SQLite FTS5, and a Python offline-data pipeline.

> **Privately maintained app; not affiliated with Indian Railways or IRCTC**

Find Your Train is designed to keep essential journey data available without requiring a constant network connection. Train and station search, local PNR storage, and cell-tower fingerprint matching use on-device SQLite databases. Network access is limited to user-initiated external PNR/NTES enquiries, optional database updates, and explicitly opted-in community reports. The Updates / NTES utilities screen contains no advertising and opens NTES links only in the external browser.

## Features

- **Offline train and station search:** typo-tolerant search backed by SQLite FTS5.
- **Offline cell-tower tracking:** reads cellular identifiers through Android Telephony APIs and looks them up locally; a rolling handover buffer smooths movement estimates and dead-reckoning covers temporary tower gaps.
- **Local journey list:** PNRs, recent searches, and active live-train selections are stored in the separate on-device `user_data.db`. Active trains can be reopened, marked complete, or removed. This local list is never uploaded to the community backend.
- **Manual PNR enquiry:** tapping a saved PNR copies its 10-digit value to the Android clipboard and opens the official Indian Railways PNR enquiry page in the external browser. The rider pastes and submits manually. The app does not embed the page in a WebView or iframe, scrape its HTML, automate captcha entry, or append the PNR to the URL.
- **Destination alarms and reminders:** on-device notifications and WorkManager reminders.
- **Community platform confirmation:** optional, user-triggered reports can contribute to platform consensus.
- **Database updates:** the app can retrieve a small version manifest and replace only the public timetable and tower databases. The personal database is never part of this updater.
- **22 languages:** English, Spanish, Portuguese (Brazil), Hindi, Arabic (RTL), German, French, Japanese, Korean, Italian, Indonesian, Russian, Turkish, Vietnamese, Thai, Simplified Chinese, Dutch, Bengali, Telugu, Tamil, Malayalam, and Kannada.

## Offline architecture and database layout

The Android app keeps three distinct Room/SQLite databases:

| Database | Purpose | Contents | Update policy |
|---|---|---|---|
| `timetable.db` | Read-mostly rail data | `stations`, `stations_fts` (FTS5), `trains`, `schedules`, `coach_layouts`, `platform_data` | Bundled at install; replaceable via signed-off data manifest |
| `towers.db` | Offline cell-fingerprint lookup | `cell_towers` keyed by CID, LAC, and MNC, with route segment and offset | Bundled at install; replaceable via data manifest |
| `user_data.db` | Personal data and active journey shortcuts | `saved_pnrs`, `recent_searches`, `saved_live_trains` | Local read/write only; never uploaded or overwritten by public data updates |

### Cell-tower flow

1. While tracking is enabled, Android provides the serving/observed cell metadata through `TelephonyManager`.
2. The app queries the local `towers.db` by cellular identifiers. The lookup does not require GPS or a network geolocation API.
3. Matched route segments feed the rolling five-cell tracker, which estimates direction, speed, and distance. When GPS and Cell-ID fixes are unavailable or stale, the service checks recent explicitly shared crowdsourced coordinates, then estimates position from the offline DataMeet arrival/departure timetable using Asia/Kolkata (IST). The tracker distinguishes Live (GPS), Live (Cell Tower), Live (Crowdsourced), and Estimated (Timetable), and animates the train marker along the scheduled station route. Dead reckoning is used when no active timetable estimate is available.
4. Sharing a live train ping is a separate opt-in. The default is off. When the rider enables it, the payload contains only train number and cell identifiers (CID/LAC and optional MNC), not a PNR or GPS coordinates.

The live map draws a continuous station-to-station route polyline from geocoded stops in the bundled timetable, with passed/current/upcoming segments and an animated marker. The current Android bundle does not package the raw HDX railway geometry for map rendering; HDX linework is used by the data pipeline for tower-to-rail-corridor validation. The offline matcher depends on the quality and geographic coverage of the cell-tower dataset. An empty or sample-sized tower database cannot provide nationwide live tracking.

## Data sources and current coverage

- **Railway geometry:** OpenStreetMap / Humanitarian OpenStreetMap Team (HOT) railway exports distributed by HDX. The current HDX package exposes a railway GeoJSON layer for linework (and any point features included in that layer). The DataMeet station GeoJSON supplies station point coordinates in the real-timetable build; the current HDX package does not expose a separate point/station GeoJSON resource.
- **Cell towers:** OpenCelliD MCC 404/405 country exports, licensed CC BY-SA 4.0. Bulk exports require an OpenCelliD account API access token; keep that token outside source control.
- **Community timetable option:** DataMeet's Indian Railways schedule/station snapshot is declared CC0 by its source repository. It is community-maintained and may be stale; validate it before operational travel use.

HDX contains railway geometry; it does not supply train stop times, and the current package listing has no separate station-point GeoJSON. The pipeline uses the DataMeet station GeoJSON for station coordinates. The build pipeline contains no seed timetable, synthetic train schedule, or demonstration cell-tower fallback. GitHub Actions requires full DataMeet station/train/schedule JSON and HDX railway linework. Real MCC 404/405 towers must come from KaggleHub, OpenCelliD, compatible local data/ CSV files, or eligible opt-in train_pings; without real tower observations the build fails. The verifier requires explicit source provenance and rejects demo/mock/seed/synthetic/sample-tagged rows. DataMeet is a CC0 community snapshot and is not live authoritative railway data; verify timetable currency before travel. The published DataMeet train-feature schema does not document a guaranteed weekly run-days field: the builder imports recognized run-day fields when present, while absent values retain the existing default all-days mask. The schedule `day` field is a journey-day offset, not a weekly operating-day flag.

## v2.0 ideas (not part of the v1 launch)

- **Offline Bluetooth / Nearby Train Chat:** a future peer-to-peer messaging experiment for riders on the same train, designed to exchange short messages over Bluetooth / Nearby Connections in tunnels and rural corridors without a hosted chat backend. This is a roadmap idea only; it is **not implemented or enabled in v1**.

## Build and test the Android app

Requirements: Android SDK, JDK 17, and a network connection for the first Gradle dependency download.

```bash
cd android
./gradlew test assembleDebug
```

The debug APK is written to:

`android/app/build/outputs/apk/debug/app-debug.apk`

The repository includes a Gradle 8.9 wrapper, which is compatible with Android Gradle Plugin 8.7.x. The app uses Java 17.

## Download the APK from GitHub Actions

A workflow named **Android Debug APK** runs on every push to `main`, on pull requests targeting `main`, and when manually dispatched.

1. Open the repository's **Actions** tab: [GitHub Actions](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions).
2. Select the latest successful **Android Debug APK** run.
3. In the run summary, scroll to **Artifacts** and choose **app-debug-apk**.
4. Download the ZIP, extract it, and install `app-debug.apk` on your Android phone. You may need to allow installation from the browser or file manager you used.

This is a debug-signed APK for testing, not a Play Store release. The workflow also uploads an `offline-database-bundle` artifact containing the generated databases and manifest.

## Offline database pipeline

See [scripts/README.md](scripts/README.md) for download and build commands. The automated workflow fetches the available public HDX railway GeoJSON layer and the complete available DataMeet stations, train-master, and schedule snapshot, then builds and verifies SQLite databases. OpenCelliD MCC 404/405 CSV files are downloaded when the repository secret is configured; compatible public cell datasets and supplied crowdsourced ping exports can also be merged. The workflow prints exact row counts and enforces full-network minimums before assembling the APK.

The Android **Update Timetable** utility checks `manifest.json` and the `timetable.db.gz` / `towers.db.gz` assets from the public `ci-latest` GitHub Release. It compares the manifest SHA-256 values so refreshed database bundles are detected even when the numeric dataset version is unchanged. The downloaded compressed files are hash-checked before they can replace the installed databases. This update path does not require GitHub Pages to be enabled and never modifies `user_data.db`; saved PNRs, recent searches, and active trains remain on-device.

## Project phases

| Phase | Scope |
|---|---|
| 1 — Foundation & offline timetable | Android project, Room schema, station/train search, SQLite FTS5 |
| 2 — PNR manager & autofill | Separate local PNR vault, archive rules, official enquiry hand-off |
| 3 — Data pipeline & updater | Python builders, OpenCelliD/HDX ingestion, compressed database manifest |
| 4 — Offline tracking & alarms | Telephony cell matching, smoothing, dead-reckoning, destination alerts |
| 5 — Community confirmation | Opt-in live pings, manual station events, platform verification |
| 6 — Field testing | Device and corridor coverage testing, data-quality review |
| 7 — Compliance & release | Privacy/legal review, optional ads integration, release signing and store preparation |

## Configuration

The Android offline features do not need Supabase, AdMob, or a release keystore.

Optional build configuration:
- `SUPABASE_URL` and `SUPABASE_ANON_KEY`: supplied from GitHub Actions repository secrets to Android Gradle and embedded as `BuildConfig` strings. The key value must be a Supabase **publishable** key (`sb_publishable_...`), not a secret/service-role key. When either value is blank, community sync remains disabled. Publishable keys are client-visible by design; database access must remain protected by RLS.
- Local builds can provide the same values as Gradle project properties/environment variables. Without them, the app stays in offline no-op mode.
- `ADMOB_APP_ID` and `ADMOB_BANNER_AD_UNIT_ID`: future AdMob integration values. The current Android source contains an ad-slot placeholder and does not ship the Google Mobile Ads SDK.
- `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`: required GitHub Actions secrets for the signed release APK and AAB. Keep the keystore and passwords out of source control. No release keystore is needed for the debug APK.

Never commit private tokens, keystore files, or passwords.

## Web preview

The `src/` directory contains a Vite/React preview of the product experience and its 22-language copy. It is separate from the native Android app.

```bash
npm install
npm run dev
```

## Privacy, attribution, and licensing

- Personal PNR data remains in `user_data.db` on-device. Android backup is disabled in the app manifest.
- Cell-tower matching runs against the bundled local database; community transmission is separately opt-in.
- No personal data is sold.
- OpenCelliD data is CC BY-SA 4.0. OpenStreetMap / HOT data distributed by HDX is ODbL. The DataMeet schedule snapshot is CC0 as declared by its repository.
- App source code is covered by the MIT License. Third-party data and library terms remain separate.

Read [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), and [LICENSE](LICENSE) before redistribution.
