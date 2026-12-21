# Offline database pipeline

The Android app uses three separate SQLite databases. This pipeline builds the two distributable read-mostly databases; it never reads, opens, copies, or changes `user_data.db`.

## Automated data downloads

```bash
python3 scripts/download_hdx_railways.py --output-dir data/hdx
python3 scripts/download_schedule_data.py --output-dir data
```

The HDX downloader resolves the public HOTOSM India Railways dataset metadata and fetches the available railway GeoJSON resource. The current HDX package lists one GeoJSON railway layer and no separate station-point GeoJSON. The DataMeet station JSON/GeoJSON supplies station coordinates in real timetable mode and declares that dataset CC0. The DataMeet timetable is not live authoritative railway data; verify its currency and completeness before relying on it for actual travel.

OpenCelliD bulk country exports require an account API token. To have the optional script fetch MCC 404 and 405 exports, set `OPENCELLID_API_TOKEN` in your environment (or as a GitHub Actions repository secret) and run:

```bash
python3 scripts/download_opencellid.py --output-dir data
```

The script writes `data/404.csv.gz` and `data/405.csv.gz`. It does not print or store the token. Coverage is community-contributed, not a complete inventory of all radio cells. Use the smallest country exports appropriate for the project.

## One-command seed + HDX build

```bash
python3 scripts/build_databases.py \
  --hdx-railways data/hdx \
  --output-dir dist/db \
  --copy-assets-dir android/app/src/main/assets \
  --repo-url https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker
python3 scripts/verify_databases.py --db-dir dist/db
```

The builder accepts either `--out-dir` or `--output-dir`. It automatically discovers MCC 404/405 CSV or CSV.GZ files under `data/`. With no OpenCelliD exports, seed mode retains only the bundled demo cell fingerprints and labels this clearly in build output. The HDX GeoJSON is ingested for railway linework and any point features it contains. The DataMeet stations GeoJSON provides station coordinates for the real timetable; if a future HDX point export is published, the downloader will also ingest it.

## Full timetable build

HDX provides railway geometry, not train stop times. For a broader schedule database, fetch the DataMeet snapshot (above), then run:

```bash
python3 scripts/build_databases.py \
  --mode real \
  --schedules data/schedules.json \
  --stations data/stations.json \
  --hdx-railways data/hdx \
  --output-dir dist/db \
  --copy-assets-dir android/app/src/main/assets \
  --repo-url https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker
```

If MCC 404/405 CSVs exist under `data/`, they are automatically filtered and included. Without them, the real timetable is still generated, but `towers.db` is valid and empty; offline cell matching will not be available until real cell exports are added. Do not describe an empty tower database or the seed data as nationwide coverage.

## Outputs and checks

- `dist/db/timetable.db` and `timetable.db.gz`: stations, trains, schedule stops, coach layouts, platform data, and the FTS5 station index.
- `dist/db/towers.db` and `towers.db.gz`: filtered `cell_towers` lookup keyed by CID/LAC/MNC.
- `dist/db/manifest.json`: versions, GitHub Release URLs, compressed sizes, and SHA-256 checksums.
- The two uncompressed read-only databases are copied to `android/app/src/main/assets/` for first-launch installation.

Run `python3 scripts/verify_databases.py --db-dir dist/db` to decompress both files, check SQLite integrity and required schema/FTS5 access, and compare hashes and sizes with the manifest.

Run `python3 scripts/verify_android_resources.py` to parse Android XML and verify the 22 configured locale resource folders, including Arabic RTL.

Data licenses: OpenCelliD CC BY-SA 4.0; OpenStreetMap / HOT via HDX ODbL; DataMeet schedule/station data CC0. See [../THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
