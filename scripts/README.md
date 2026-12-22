# Offline database pipeline

The Android app uses three separate SQLite databases. This pipeline builds the two distributable read-mostly databases; it never reads, opens, copies, or changes `user_data.db`.

## Automated data downloads

```bash
python3 scripts/download_hdx_railways.py --output-dir data/hdx
python3 scripts/download_schedule_data.py --output-dir data
```

The HDX downloader resolves the public HOTOSM India Railways dataset metadata and fetches the available railway GeoJSON resource. The current HDX package lists one GeoJSON railway layer and no separate station-point GeoJSON. The DataMeet downloader fetches all three raw public files: `stations.json`, `trains.json`, and `schedules.json`. DataMeet declares the repository data CC0. The dataset is a community snapshot, not a live authoritative timetable; verify its currency before relying on it for actual travel.

OpenCelliD bulk country exports require an account API token. To have the optional script fetch MCC 404 and 405 exports, set `OPENCELLID_API_TOKEN` in your environment (or as a GitHub Actions repository secret) and run:

```bash
python3 scripts/download_opencellid.py --output-dir data
```

The script writes `data/404.csv.gz` and `data/405.csv.gz`. It does not print or store the token.

The workflow also installs KaggleHub and downloads the latest published version of the public India community mirror automatically:

```bash
python3 -m pip install kagglehub
python3 scripts/download_kaggle_towers.py --output-dir data
```

This downloads `sachinxshrivastav/mobile-network-coverage-india` and copies its `404.csv` and `405.csv` into the runner's temporary `data/` directory. It also stages `MCC-MNC India.csv` (when supplied) so the builder can join towers on the exact `mcc,mnc,operator,circle` schema; the optional `states_india.geojson` is retained for audits. Public Kaggle datasets normally do not need credentials; no `KAGGLE_USERNAME` or `KAGGLE_KEY` is required. Set the optional `KAGGLE_API_TOKEN` GitHub Actions secret only if Kaggle itself requires account access or consent. The importer validates MCC/MNC/LAC/CID and coordinate columns before copying files. The known mirror is an April 2023 community snapshot sourced from OpenCelliD, not live tower telemetry or a complete/current operator inventory.

Before snapping, `build_databases.py` drops rows with missing/non-numeric identifiers or coordinates, filters to India bounds (lat 6–37, long 68–98), joins MCC+MNC to the circle/operator lookup, normalizes common labels (AirTel/Airtel, Reliance/Jio, Vodafone/Idea/Vi), and excludes lookup entries explicitly marked as not in use. It applies the notebook's 1st/99th percentile latitude/longitude envelope within each mapped telecom circle when at least 100 rows are available in that circle. Unmapped rows remain eligible after the India-bounds check. The existing 2.5 km HDX corridor test then validates points against available railway edges and snaps accepted cells to timetable segments. The OpenCelliD `range`, `samples`, `changeable`, and `updated` fields are used to resolve duplicate cell observations (fixed-provider location, sample count, smaller range, newer update, then route distance); they are not added to the Room database schema. Radio values are normalized to 2G/3G/4G/5G bands for manifest quality counts. The database still stores the app's existing CID/LAC/MNC key, and the manifest reports any MCC collisions because MCC is not a column in that Room-compatible table.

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
  --trains data/trains.json \
  --hdx-railways data/hdx \
  --output-dir dist/db \
  --copy-assets-dir android/app/src/main/assets \
  --repo-url https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker
```

The Android Actions workflow requires all three DataMeet JSON files and always runs real-data mode; it does not silently fall back to the 54-station/24-train seed. The builder overlays train metadata from `trains.json` on schedule-derived train rows and derives cumulative stop distances from station coordinates when the source schedule does not include `distance_km`. The published DataMeet train feature example documents service type and route metadata but does not guarantee a weekly operating-days field; the importer reads recognized run-day fields when present and otherwise retains the database's existing default run-days mask. The schedule `day` value is a journey day offset, not a weekly operating-day indicator. OpenCelliD MCC 404/405, compatible public tower CSVs, and timestamped crowdsourced ping exports can be merged into `towers.db`. The verifier prints exact row counts and rejects seed-sized timetable databases or an empty tower table.

## Outputs and checks

- `dist/db/timetable.db` and `timetable.db.gz`: stations, trains, schedule stops, coach layouts, platform data, and the FTS5 station index.
- `dist/db/towers.db` and `towers.db.gz`: filtered `cell_towers` lookup keyed by CID/LAC/MNC.
- `dist/db/manifest.json`: versions, GitHub Release URLs, compressed sizes, and SHA-256 checksums.
- The two uncompressed read-only databases are copied to `android/app/src/main/assets/` for first-launch installation.

Run `python3 scripts/verify_databases.py --db-dir dist/db` to decompress both files, check SQLite integrity and required schema/FTS5 access, print exact counts for `stations`, `stations_fts`, `trains`, `schedules`, and `cell_towers`, enforce full-network minimums, and compare hashes, sizes, and manifest row counts.

Run `python3 scripts/verify_android_resources.py` to parse Android XML and verify the 22 configured locale resource folders, including Arabic RTL.

Data licenses: OpenCelliD CC BY-SA 4.0; OpenStreetMap / HOT via HDX ODbL; DataMeet schedule/station data CC0. See [../THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
