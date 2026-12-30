# All-India timetable refresh and local unknown-train learning

## Offline-first policy

The installed Android app reads its bundled Room/SQLite `timetable.db`, local `user_data.db`, and bundled OSM/HOT corridor asset. No timetable lookup is required to run the app. The build-time data refresh is a developer/maintainer operation; the running app never scrapes eRail, NTES, Google Search HTML, or railway websites.

Only pinned public data with a declared compatible license is imported here:
- DataMeet `datameet/railways`: CC0 trains, stops and station points.
- `prasenjit-27/Indian-Railway-Data`: MIT train master with complete ordered routes and station directory.
- Existing HOT/OSM route geometry remains separately attributed under ODbL.
- Reviewed train-number aliases retain their own provenance URL.

No additional GitHub timetable source is merged unless its license, immutable revision and file checksums can be verified. Explicit freight/goods/parcel/depot-only records are excluded. Unknown service category is not automatically treated as freight, but a row needs a valid multi-stop passenger route to import.

## Immutable source revisions and integrity

`scripts/download_schedule_data.py` downloads every input using immutable commit URLs, verifies exact byte size and GitHub Git-blob SHA-1, and calculates SHA-256 over the exact downloaded bytes. It checks the pinned DataMeet README still says CC0 and the pinned MIT LICENSE contains the MIT License text. It writes `pinned_open_data_manifest.json` with both commit SHAs, file blob hashes, byte sizes and SHA-256 hashes, and writes compatibility source manifests for the existing offline builder.

Pinned revisions used by this branch:

| Source | License | Immutable commit |
|---|---|---|
| `datameet/railways` | CC0 | `e0c538a1e41ae5eace454d2818902e1065608e16` |
| `prasenjit-27/Indian-Railway-Data` | MIT | `1dc0ddbc6a06b09ef69d4825ff3127c1f29640fa` |

The pinned source file sizes and Git blob hashes are generated in `data/open-data/pinned_open_data_manifest.json`. The 96.6 MB MIT `trains.json` is pinned to its exact blob and 96,667,263-byte size; the downloader fails closed if the fetched contents differ.

## Refresh the bundled timetable

Run the one-command refresh from the repository root:

```bash
python scripts/refresh_all_india_timetable.py
```

Equivalent explicit command:

```bash
python scripts/refresh_all_india_timetable.py \
  --database android/app/src/main/assets/timetable.db \
  --output-dir data/open-data \
  --aliases datasets/train_aliases.json \
  --benchmark datasets/cpt_sbc_benchmark.json
```

This downloads pinned DataMeet `trains.json`, `schedules.json`, `stations.json`, and the MIT `trains.json`, `stations.json`, `LICENSE`; verifies each file against the pinned Git blob and calculates SHA-256; imports the two route sources into a staging copy of the current timetable; applies reviewed train-number aliases; validates SQLite `quick_check`; and writes a machine-readable before/after report. The asset is promoted with same-filesystem `os.replace` only after the full refresh is structurally successful. Any failed download, checksum, import or database integrity check leaves the original bundled timetable untouched.

The manual `offline-data.yml` job exposes the same operation with `refresh_nationwide_timetable=true`. The refresh job is restricted to branch `feat/all-india-self-learning-db`; after passing the import/benchmark gate it commits only `android/app/src/main/assets/timetable.db` back to that feature branch. It never writes to `main`, and it is not an Android release workflow.

## Source reconciliation and route quality

The MIT dataset is preferred for complete ordered stop data, journey-day offsets, stop timing and published cumulative distances. DataMeet adds passenger services and schedules absent from the MIT route snapshot. DataMeet `schedules.json` provides station sequence and arrival/departure times but not a per-stop chainage field. Where it supplies a train's overall distance and station coordinates, the importer derives inter-stop cumulative distances from station-to-station geodesic lengths, scaled to the published overall route distance. These DataMeet-derived stop distances are approximations, not surveyed chainages; the import report identifies the candidate source and route changes. Existing routes with richer stop/time/distance coverage are retained rather than replaced by a shorter route.

Schedule rows are keyed/deduplicated by `(train_no, station_code, stop_sequence)`; stop sequences must be strictly increasing after exact duplicate removal. Midnight transitions and `journeyDay` offsets are retained as minutes beyond midnight. The train `run_days` value is the seven-bit `MTWTFSS` mask (Monday is bit 0, Sunday bit 6); a source that does not provide run days is stored as zero/unknown, not incorrectly marked daily. Halt duration is recoverable from the full arrival/departure pair at each stop. The importer reports type and number-band counts including MEMU/DEMU, Passenger and 0xxxx special trains so coverage gaps can be audited.

Historical aliases are applied from `datasets/train_aliases.json`, never inferred by number pattern. The pairs `20676 → 16275` and `20623 → 16123` are represented as old-number aliases to their canonical schedule, so the benchmark still checks all 25 supplied train-number inputs without duplicating one physical train route.

## CPT → SBC 25-number benchmark

`datasets/cpt_sbc_benchmark.json` represents 25 input train numbers in 23 service groups (two pairs are historical-number aliases). It includes all numbers from the request:

`66580`, `16586`, `16552`, `66536`, `66554`, `16215`, `16275/20676`, `16123/20623`, `56281`, `17307`, `66552`, `20659`, `56230`, `16535`, `66540`, `16219`, `17290`, `16236`, `16592`, `16227`, `66598`, `16022`, `56231`.

The importer resolves aliases and checks each number's declared origin-to-terminal ordered route and supplied departure/arrival. The 14 earlier entries use the Bengaluru terminal set `SBC` or `SMVB`; the final nine rows retain the exact origin/destination and departure/arrival values supplied in the prompt. The report distinguishes:
- `PASS`: route present and supplied start/departure plus terminal/arrival match.
- `MISSING_IN_OPEN_DATA`: no corresponding ordered origin-to-terminal route in the pinned CC0/MIT snapshots.
- `TIMING_MISMATCH`: route present but at least one supplied time differs.

A complete fixture means exactly 25 train-number inputs are accounted for. It does not claim all 25 are present in public sources; exact pass vs missing numbers are generated in `timetable_refresh_report.json`.

## Unknown train pipeline (local by default)

When a valid numeric train query is absent from the bundled timetable, the search screen immediately writes `missing_train_queue` in `user_data.db` with `source=USER_ENTRY`, `status=PENDING_ENRICHMENT`, the original timestamp, and an origin code if already known. The UI displays:

> Train not in offline database yet — saved for schedule update.

Once GPS or Cell-ID matching identifies a nearby station for the unknown train, that station code is added to the same local queue row. GPS/Cell-ID stop arrival/departure observations continue to be saved locally in `train_observations`. Neither queue nor observation table is uploaded as part of timetable, analytics, or personal journey sync.

An optional `UnknownTrainEnrichmentService` interface and WorkManager worker are included for a future signed-data endpoint. It is disabled unless the rider explicitly opts in and the app is deliberately built with an HTTPS endpoint, public-client API token, and pinned RSA verification key. The worker only sends train numbers (not PNRs, GPS, cell IDs or journey history), requires a network connection, verifies the signed response, validates stop ordering/days/run-distance/source-license and persists verified schedules through a Room transaction. Missing endpoint/key/consent means no work is enqueued and no network request occurs. The app never fetches search-engine HTML or scrapes railway websites.

The on-device `user_data.db` schema v6 adds `missing_train_queue` using a non-destructive 5→6 migration; previous PNR, saved-train, recent-search, learned-tower and train-observation records are preserved.

## Signed timetable deltas

The independent OTA overlay loader is separately disabled by default. `TIMETABLE_PATCH_MANIFEST_URL` and `TIMETABLE_PATCH_RSA_PUBLIC_KEY` BuildConfig fields remain blank unless explicitly configured. A configured patch requires a HTTPS manifest, SHA-256 match, RSA `SHA256withRSA` signature, and existing overlay schema validation before atomic install.

To create a signing keypair and publish a patch:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out timetable-patch-private.pem
openssl pkey -in timetable-patch-private.pem -pubout -outform DER | base64 -w0 > timetable-patch-public.b64
openssl dgst -sha256 -sign timetable-patch-private.pem -out timetable_patches.json.sig timetable_patches.json
sha256sum timetable_patches.json
```

Publish the patch, detached signature and schema-v1 manifest in a GitHub Pages directory. Configure only the Base64 DER public key in the app build. The private key must remain off-repository and off the Android device.

## Verification

```bash
python -m py_compile scripts/build_databases.py scripts/download_schedule_data.py scripts/ingest_all_india_timetable.py scripts/refresh_all_india_timetable.py scripts/verify_databases.py
python scripts/test_all_india_timetable.py
```

PR Verification additionally exports Room schemas using KSP and runs Android JVM tests, local PostgreSQL regressions and Deno tests. The nationwide download/import is a separate explicit manual workflow operation.
