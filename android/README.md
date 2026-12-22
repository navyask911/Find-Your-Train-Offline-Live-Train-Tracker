# Android app

Native Android client built with Kotlin, Jetpack Compose, Room, AndroidX bundled SQLite, and FTS5.

> Privately maintained app; not affiliated with Indian Railways or IRCTC

## Build

Use JDK 17 and Android SDK. From this folder:

```bash
./gradlew test assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The repository's Gradle wrapper pins Gradle 8.9 for Android Gradle Plugin 8.7.3.

The timetable Room database uses `androidx.sqlite:sqlite-bundled` and `BundledSQLiteDriver` because Android's platform SQLite does not guarantee FTS5. This lets the same prebuilt `timetable.db` FTS5 index be opened across devices. An Android instrumentation test queries the bundled FTS5 index.

## Three database files

- `timetable.db`: stations, FTS5 station search index, trains, schedules, coach layouts, and platform hints.
- `towers.db`: offline cell-fingerprint lookup indexed by CID/LAC/MNC and route segment.
- `user_data.db`: `saved_pnrs` and `recent_searches`, stored locally. The app manifest disables Android backup, and public database updates never touch this file.

Only the first two databases are installed from assets and eligible for manifest-based replacement. The personal database is separate and is not part of the data build, upload, or update workflow.

## Data build

The root scripts download the available HDX railway GeoJSON layer and the optional DataMeet community timetable/station snapshot, then write Room-compatible SQLite databases. The current HDX package does not expose a separate station-point GeoJSON; DataMeet station features supply station coordinates in real timetable mode. See [../scripts/README.md](../scripts/README.md).

To regenerate the bundled full-India real-source assets locally:

```bash
python3 ../scripts/download_hdx_railways.py --output-dir ../data/hdx
python3 ../scripts/build_databases.py --hdx-railways ../data/hdx --output-dir ../dist/db --copy-assets-dir app/src/main/assets --repo-url https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker
python3 ../scripts/verify_databases.py --db-dir ../dist/db
```

The app does not ship demo-sized or synthetic train, station, schedule, or cell-tower data. Bundled databases are generated only after full DataMeet timetable, HDX railway geometry and real MCC 404/405 tower data verification. Missing real sources cause CI to fail rather than insert demo rows.

## Update manifest

The app's default manifest URL is:

`https://navyask911.github.io/Find-Your-Train-Offline-Live-Train-Tracker/manifest.json`

GitHub Pages must be enabled and the manifest published there; the compressed database download URLs inside the manifest must also point to published files (the default builder emits GitHub Release asset URLs).

## Localization

22 Android per-app locales are declared in `res/xml/locales_config.xml`, including Arabic RTL. The resource validation script parses all Android XML and ensures the language folders declared by the web preview exist.
