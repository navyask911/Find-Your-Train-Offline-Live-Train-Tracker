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

## Rebuild the bundled nationwide timetable (single command)

```bash
python scripts/refresh_all_india_timetable.py
```

The command downloads the MIT-declared `trains.json` snapshot (documented at approximately 96.6 MB) and companion `stations.json`, streams SHA-256 while writing temporary files, re-reads staged bytes to verify the calculated digest, and records both hashes in `data/indian-railway-data/refresh_source_manifest.json`. For an independently pinned source snapshot, pass `--expected-trains-sha256 <64-hex-digest>` or set `FYTT_TRAINS_SHA256`; a mismatch is rejected. The CLI copies the current bundled `timetable.db` to a staging SQLite file, applies the importer, requires SQLite integrity and all 25 benchmark route/time checks to pass, then atomically replaces the asset. A failed download, import or benchmark leaves the existing asset untouched.

```bash
python scripts/refresh_all_india_timetable.py \
  --database android/app/src/main/assets/timetable.db \
  --output-dir data/indian-railway-data \
  --expected-trains-sha256 <64-hex-digest>
```

The lower-level `scripts/ingest_all_india_timetable.py` remains available for importing an already-downloaded source into a caller-selected database.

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

The patch loader reads the configurable GitHub Pages manifest URL from `BuildConfig.TIMETABLE_PATCH_MANIFEST_URL` and a Base64-encoded DER/X.509 RSA public key from `BuildConfig.TIMETABLE_PATCH_RSA_PUBLIC_KEY`. Both fields are blank by default; a blank or invalid key/endpoint returns a disabled result without a network call. Even when configured, delivery is explicit (not automatically scheduled), HTTPS-only and bounded. The manifest uses schema version 1 and contains absolute HTTPS `patch_url`, `signature_url` and a 64-character `sha256`. The loader checks that digest, verifies `SHA256withRSA`, validates the existing patch overlay schema and atomically installs only verified bytes.

### Generate a signing key and publish a patch

```bash
# Keep the private key off-repository, for example in a protected secret manager.
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out timetable-patch-private.pem
openssl pkey -in timetable-patch-private.pem -pubout -outform DER | base64 -w0 > timetable-patch-public.b64

# Sign the exact UTF-8 patch file that will be published.
openssl dgst -sha256 -sign timetable-patch-private.pem -out timetable_patches.json.sig timetable_patches.json
sha256sum timetable_patches.json
```

Publish `timetable_patches.json`, `timetable_patches.json.sig` and `manifest.json` in a GitHub Pages directory. The manifest format is:

```json
{
  "schema_version": 1,
  "patch_url": "https://OWNER.github.io/REPOSITORY/timetable-patches/timetable_patches.json",
  "signature_url": "https://OWNER.github.io/REPOSITORY/timetable-patches/timetable_patches.json.sig",
  "sha256": "THE_64_HEX_SHA256_OF_THE_EXACT_PATCH_BYTES"
}
```

Set `FYTT_TIMETABLE_PATCH_MANIFEST_URL` and `FYTT_TIMETABLE_PATCH_RSA_PUBLIC_KEY` as Gradle properties or CI environment variables (the latter is Base64 DER public key material, never the private key). Review and pin the public key before distributing a build. Do not publish the private key on GitHub Pages or include it in source control, app configuration or Android artifacts. The manifest is a locator and integrity hint; RSA verification of the patch is the authenticity boundary.

## CPT → SBC smoke-test fixture

`datasets/cpt_sbc_benchmark.json` is marked complete and contains all 25 supplied train numbers. Each row includes its declared origin/destination and supplied departure/arrival; the importer checks the route passes through CPT before reaching the declared destination, resolves historical numbers through `train_aliases`, and compares departure/arrival times. The regression test asserts the full 25-row fixture. The nationwide refresh command additionally requires all 25 imported route/timing checks to pass before promoting the staged `timetable.db`.

## Verification

```bash
python -m py_compile scripts/build_databases.py scripts/download_schedule_data.py scripts/ingest_all_india_timetable.py scripts/verify_databases.py
python scripts/test_all_india_timetable.py
```

The CI verifier additionally checks timetable schema version 2, the historical alias table and `previous_train_no` column, SQLite integrity, manifest checksums and all-India scale minimums.
