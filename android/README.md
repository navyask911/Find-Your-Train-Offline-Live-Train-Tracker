# Find Your Train — Android (Kotlin + Jetpack Compose + Room)

Offline-first Indian Railways companion app built to operate at **₹0 infrastructure cost** with **no credit card required**.

> **Disclaimer:** *Privately maintained app; not affiliated with Indian Railways or IRCTC.*

## Project Structure

- `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts` — Gradle config with Jetpack Compose BOM, Material 3, Room + KSP, SQLite FTS5, Coroutines, and WorkManager.
- `app/src/main/AndroidManifest.xml` — Permissions (`INTERNET`, `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`), `PnrWebViewActivity`, and `TelephonyTrackerService`.
- `data/timetable/` — `timetable.db` (`stations`, `stations_fts` FTS5 virtual table, `trains`, `schedules`, `coach_layouts`, `platform_data`).
- `data/towers/` — `towers.db` (`cell_towers` indexed by `route_segment_id`).
- `data/user/` — `user_data.db` (`saved_pnrs` with 48h auto-archiving & `recent_searches`, strictly local).
- `core/updater/DatabaseUpdater.kt` — Checks GitHub Pages `manifest.json`, downloads `.db.gz` from GitHub Releases into `.tmp`, closes Room safely, removes `-wal`/`-shm` sidecars, and swaps atomically (with rollback on error). Never touches `user_data.db`.
- `core/tracking/RollingCellTracker.kt` — Rolling 5-cell handover buffer, direction/speed smoothing, dead-reckoning fallback, and destination alarm math.
- `core/tracking/TelephonyTrackerService.kt` — Foreground location service reading `CellInfo` offline via `TelephonyManager`/`TelephonyCallback`, firing high-priority Destination Alarm notifications.
- `core/pnr/PnrWebViewActivity.kt` — Sandboxed official portal WebView with saved PNR chips that inject **only** the 10-digit input field via `evaluateJavascript()` (manual captcha) plus Copy fallback.
- `core/work/PnrReminderWorker.kt` — Local WorkManager reminder 3 hours before departure.
- `ui/` — Jetpack Compose screens (`SearchScreen`, `LiveTrackerScreen`, `SavedPnrsScreen`, `UpdatesAboutScreen`) and `PlatformPickerSheet`.

## Opening in Android Studio

1. Open the `android/` folder in **Android Studio Ladybug** (or newer) with JDK 17.
2. Let Gradle sync.
3. Update `DatabaseUpdater.DEFAULT_MANIFEST_URL` to point to your GitHub Pages `manifest.json`.
4. Pre-built `app/src/main/assets/timetable.db` and `app/src/main/assets/towers.db` (54 stations, 24 trains, 574 towers) are already bundled and automatically installed on first launch by `DatabaseUpdater.ensureBundledDatabasesInstalled()`. To swap in full India data, run `scripts/build_databases.py --mode real` (see `scripts/README.md`).
5. Run on a physical Android device to test real `TelephonyManager` Cell ID handovers and location permissions.

## Sample `manifest.json` (GitHub Pages)

```json
{
  "timetable_version": 202612,
  "timetable_url": "https://github.com/<your-username>/<your-repo>/releases/download/v2026.12/timetable.db.gz",
  "towers_version": 202612,
  "towers_url": "https://github.com/<your-username>/<your-repo>/releases/download/v2026.12/towers.db.gz"
}
```

## Attribution & Data Safety

- **OpenCelliD** (CC BY-SA 4.0) for `MCC 404 / 405` cell tower mapping.
- **OpenStreetMap / Humanitarian OpenStreetMap Team (HOT) via HDX** (ODbL) for railway polylines, stations, and platform tags.
- `saved_pnrs` are stored 100% on-device and declared as **not collected** in Play Console Data Safety.
