# All-India timetable ingestion and local learning

## Data sources and trust boundary

The full timetable build combines:

- DataMeet `railways` stations/trains/schedules (CC0 community snapshot).
- `prasenjit-27/Indian-Railway-Data` train-master `trains.json` and `stations.json` (MIT-declared community snapshot), including ordered stop routes, journey-day offsets, stop arrival/departure, cumulative distance, service type and running weekdays.
- The reviewed historical-to-current train number mapping in `datasets/train_aliases.json`, with effective date and source URL per mapping.

The MIT dataset is not an official real-time railway authority feed. A source manifest records the download URL, size and SHA-256. The ingestion rejects malformed route rows, missing times, non-monotonic stop sequence, invalid distances, alias cycles and duplicate alias mappings. It preserves a longer route already in the timetable rather than replacing it with a shorter source route. Same-length routes are updated when their ordered stations, times or distance differ.

No railway site is crawled. The normalizer reads local JSON and SQLite files only. The build workflow downloads public, license-declared data snapshots over HTTPS; the shipped app uses its bundled SQLite timetable and does not require a remote service.

## Re-run the source download

```bash
python scripts/download_schedule_data.py --output-dir data
```

This keeps the DataMeet files in `data/` and the secondary all-India files in `data/indian-railway-data/`. Downloaded source files are written through temporary files and hashed into source manifests. The downloader does not fetch NTES or other railway operational pages.

## Re-run the national diff against an existing SQLite timetable

```bash
python scripts/ingest_all_india_timetable.py \
  --database android/app/src/main/assets/timetable.db \
  --trains data/indian-railway-data/trains.json \
  --stations data/indian-railway-data/stations.json \
  --aliases datasets/train_aliases.json \
  --benchmark datasets/cpt_sbc_benchmark.json
```

The report includes stations/trains/stops totals, trains/stops added/updated/removed, alias counts, run-day unknown counts and service-type/numbering-band breakdowns. SQLite `quick_check` must return `ok`.

The all-in-one `scripts/build_databases.py` path invokes the same importer after writing the DataMeet timetable. It requires the all-India train source by default; `--skip-all-india-ingestion` is an explicit escape hatch for a deliberately DataMeet-only build, not the full-network path.

## Number aliases

`train_aliases` maps each historical number to one canonical number and retains `effective_from`, `effective_to` and `source_url`. `trains.previous_train_no` preserves the primary predecessor on the canonical train. Train search resolves old numbers to the canonical train and suppresses duplicate historical-number rows in all-train, route and station-board listings.

Alias examples in the reviewed mapping include the SWR renumberings (including 20676 → 16275 effective 2027-01-01 and 20623 → 16123 effective 2027-01-01) and other published SWR/SR renumberings. The alias list is not inferred by number-pattern heuristics; each row must include a source URL.

## Run days

The existing train `run_days` column is the 7-bit `MTWTFSS` mask: Monday is bit 0 and Sunday bit 6. A source that explicitly says daily sets all seven bits. Missing/unknown weekday data is stored as zero (unknown), not falsely treated as daily.

## Local-only observations

`train_observations` lives in `user_data.db`, not in the replaceable public timetable database. This keeps learned arrival/departure observations through timetable updates and ensures the observation store is never part of the public data bundle. Its stop uniqueness key is `(train_no, station_code, stop_sequence)`; source values are `USER_ENTRY`, `GPS_MATCH` and `CELL_ID`. Queries filter by the seven-bit run-day mask. No API uploads are defined for these observations.

The Room migration from user database version 3 to 4 adds the local observation table and indexes without deleting saved PNRs, searches or learned tower data.

## Optional signed timetable delta

`TimetableDeltaPatchLoader` is a bounded, explicit HTTPS installer for the existing `timetable_patches.json` overlay format. The caller must supply HTTPS URLs and a pinned RSA public key; the loader verifies SHA-256/RSA signature before parsing and atomic installation. No endpoint, key or automatic background check is configured by default. The feature must remain disabled until the application pins a reviewed public key corresponding to the patch signing key. Invalid/unsigned patches are rejected and the bundled timetable remains the fallback.

## CPT → SBC smoke-test fixture

`datasets/cpt_sbc_benchmark.json` captures all visible service numbers/times from the task prompt and checks direction (CPT before SBC/SMVB), full intermediate-stop count, corridor distance and CPT/departure plus terminal/arrival timings. The supplied prompt ended mid-entry at train number prefix `665…`; therefore the fixture is intentionally marked `complete: false` and `expected_total_services: 25`. It does not fabricate the remaining rows. Complete the fixture with the remaining 9 service rows before treating the 25-service benchmark as a pass.

## Verification

```bash
python -m py_compile scripts/build_databases.py scripts/download_schedule_data.py scripts/ingest_all_india_timetable.py scripts/verify_databases.py
python scripts/test_all_india_timetable.py
```

The CI verifier additionally checks timetable schema version 2, the historical alias table and `previous_train_no` column, SQLite integrity, manifest checksums and all-India scale minimums.
