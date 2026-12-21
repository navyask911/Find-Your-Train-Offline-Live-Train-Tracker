# Find Your Train — Offline Data Pipeline (`scripts/`)

Generate Room-compatible `timetable.db(.gz)`, `towers.db(.gz)`, and `manifest.json` using **Python 3 standard library only** (no extra `pip` packages or C compilers required).

## 1. Rebuild the bundled seed databases

Creates compact pre-bundled databases synced with the web companion (`54` stations, `24` trains across Bengaluru, Mysuru, Chennai, Mumbai, Delhi, Kolkata, and Hyderabad, plus sequential cell-tower fingerprints):

```bash
python3 scripts/build_databases.py \
  --mode seed \
  --seed-json scripts/seed_indian_railways.json \
  --out-dir scripts/out \
  --copy-assets-dir android/app/src/main/assets \
  --version 202612
```

## 2. Build full real-world India databases (with HDX `hotosm_ind_railways`)

### Step A — Download free open datasets (₹0, no credit card)

1. **HDX India Railways (OpenStreetMap / HOT via HDX):**
   Open [https://data.humdata.org/dataset/hotosm_ind_railways](https://data.humdata.org/dataset/hotosm_ind_railways) and download:
   - **Recommended format:** **GeoJSON** ZIPs (`hotosm_ind_railways_lines_geojson.zip` and `hotosm_ind_railways_points_geojson.zip`; optionally `polygons_geojson.zip` for station/platform footprints).
   - **Also supported directly:** unzipped `.geojson`/`.json`, **GeoPackage** (`.gpkg` / `_gpkg.zip`), and **ESRI Shapefile** (`.shp` / `_shp.zip`). You do not need to unzip the `.zip` files.

2. **OpenCelliD India Cell Towers (CC BY-SA 4.0):**
   Download `MCC 404` and `405` dumps (`404.csv.gz`, `405.csv.gz`) from [opencellid.org](https://opencellid.org/downloads.php).

3. **Indian Railways Timetables & Station Coordinates:**
   Download a public JSON or CSV schedule dump (for example, DataMeet `railways` repository `schedules.json` and `stations.json`).

### Step B — Run the pipeline

```bash
python3 scripts/build_databases.py \
  --mode real \
  --opencellid data/404.csv.gz data/405.csv.gz \
  --schedules data/schedules.json \
  --stations data/stations.json \
  --hdx-railways \
    data/hotosm_ind_railways_lines_geojson.zip \
    data/hotosm_ind_railways_points_geojson.zip \
  --max-dist-km 2.5 \
  --repo-url https://github.com/<your-username>/<your-repo> \
  --version 202613 \
  --out-dir dist_db
```

*(Tip: you can also pass a folder like `--hdx-railways data/hdx/` and the script auto-discovers all lines/points/polygons files inside.)*

### What `--hdx-railways` does automatically
- **Track polylines (`LineString` / `MultiLineString`):** Filters OpenCelliD `MCC 404/405` towers to keep only towers within `--max-dist-km` (default `2.5 km`) of real curved railway track geometry, then snaps each kept tower to the nearest `(Station A → Station B)` schedule segment with `offset_km`.
- **Points & polygons (`station`, `halt`, `platform`):** Cross-matches station codes/names to backfill missing `(lat, lon)` coordinates and extracts `railway=platform` `ref`/`local_ref` tags to seed `platform_data` (`source='OSM'`).
- **Compression & manifest:** Strips raw `lat`/`lon`/`samples`/`range` from `towers.db`, builds `stations_fts` (SQLite FTS5), runs `VACUUM` + `gzip -9`, and writes `dist_db/manifest.json` with SHA-256 hashes and GitHub Release download URLs.

## 3. Publish at ₹0 via GitHub Releases + Pages
1. Create a GitHub Release tagged `v2026.13` and upload `dist_db/timetable.db.gz` and `dist_db/towers.db.gz`.
2. Commit `dist_db/manifest.json` to your GitHub Pages branch (`gh-pages` or `docs/`).
3. Update `DatabaseUpdater.DEFAULT_MANIFEST_URL` in the Android app once to point at your `manifest.json`.
4. Future updates swap `timetable.db` and `towers.db` atomically without touching `user_data.db` (`saved_pnrs`).

*Attribution required: OpenCelliD (CC BY-SA 4.0) and OpenStreetMap / Humanitarian OpenStreetMap Team (HOT) via HDX (ODbL). Privately maintained app; not affiliated with Indian Railways or IRCTC.*
