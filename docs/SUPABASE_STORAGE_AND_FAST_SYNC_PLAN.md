# Supabase Storage & Postgres Fast-Sync Plan

© 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved

**Repository:** `navyask911/Find-Your-Train-Offline-Live-Train-Tracker`  
**Branch / PR:** `fix/supabase-live-schema-reconciliation` — [PR #3](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/pull/3), **Draft — do not merge**  
**Initial PR code baseline before the TDR documentation work:** `c68e979a631e7021e791f3fe1bdcdae18ff2c1dc`  
**TDR addition commit:** `f2e65425fe6b6fe262a79a144a8a9f480e6f3f68` (parent: `c68e979a631e7021e791f3fe1bdcdae18ff2c1dc`)  
**Egress arithmetic correction commit:** `748be4235e5feea0384b2a5c639a07feb62dc50a` (parent: `f2e65425fe6b6fe262a79a144a8a9f480e6f3f68`)  
**SupaAgent TDR review baseline:** `748be4235e5feea0384b2a5c639a07feb62dc50a`  
**Main base:** `6b473c4b703443da699b87018230107d19480229`  
**Target Supabase project:** `findyourtrain's Project` — project ref `iqkglamxzvjgjuntojgg`  
**Project region / PostgreSQL:** `ap-south-1` / `17.12`  
**Storage manifest URL:** `https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/manifests/manifest.json`  
**Owner / License:** `© 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved` — Proprietary; NOT open source.  
**Build gate:** `.github/workflows/android-build.yml` is `workflow_dispatch` only. Do not dispatch it or build an APK, AAB, or debug APK.

**Status:** Architecture and repository integration plan. SupaAgent completed a read-only live-project audit on 2026-12-22. Hosted database, Storage and Cron mutations remain pending explicit approval. The project identity above is the only Supabase target for this repository; do not access VibeSync Supabase.

This plan preserves the proprietary software license, the offline-first Android model, the personal-data boundary around `user_data.db`, and the ad-free NTES screen.

---

## 1. Goals and non-negotiable boundaries

1. Move static downloadable bundles and small global snapshots from public GitHub Release assets to a public-read Supabase Storage bucket. This removes the Android updater's runtime dependency on public GitHub Release URLs and makes a later GitHub repository-private transition possible.
2. Keep mutable crowdsourced live reports in Supabase Postgres, accessed through the existing row-level policies and RPCs. Keep public static snapshot reads out of repeated Postgres queries.
3. Keep `user_data.db` on the device only. Its current `saved_pnrs`, `saved_live_trains`, and `recent_searches` tables are not uploaded, queried remotely, exported, or replaced by a timetable update.
4. For a timetable miss or obsolete train number, show an ad-free fallback. The user opens official NTES in an external browser, manually enters/pastes the details they choose to provide, and saves the route locally first.
5. Community correction submission is optional and separate from local save. Every remote correction remains pending until a human verifies it. No client can publish or promote its own correction.
6. No scraping, DOM inspection, HTML extraction, headless browser, WebView, iframe, captcha automation, or automatic form submission is permitted.
7. Do not add a PNR, passenger name, phone number, Android ID, IMEI, advertising ID, or other device identifier to community submissions.
8. This work does not modify signing, release versions, SQLCipher configuration, ads, or the manual-only Android build workflow.

## 2. Current repository facts

The design is based on the current `main` implementation:

| Existing component | Current behaviour | Planned integration |
|---|---|---|
| `DatabaseUpdater.kt` | Reads the default manifest URL from the public `ci-latest` GitHub Release. It currently constructs the timetable/tower asset URLs from a hardcoded GitHub Release base URL instead of using the URL fields supplied in the manifest. It verifies compressed SHA-256 and atomically swaps the database files. | Teach the updater to consume validated Storage URLs from the manifest, while preserving a temporary GitHub fallback during migration. |
| `TimetableDatabase` / `timetable.db` | Offline train, station, schedule and platform reference data. | Continue to own the main offline timetable; never store personal journey data here. |
| `TowersDatabase` / `towers.db` | Offline cell-tower lookup data. | Continue to own the main offline tower data. |
| `UserDataDatabase` / `user_data.db` | Room database, currently version 2, with `saved_pnrs`, `saved_live_trains`, and `recent_searches`. | Remain device-only. Any future manual-route table is an additive local Room migration, not a cloud sync feature. |
| `SupabaseSyncClient.kt` | Uses the client-safe publishable key. Sends opt-in cell pings, manual station reports, and platform reports; fetches live positions and aggregate platform-report results. It does not accept or serialize `user_data.db`. | Add only narrowly scoped community-submission support after the SQL and privacy review. Do not pass the local database or raw pasted text to this client. |
| `get_recent_platform_reports` | Aggregate-only RPC returning platform, report count and last report time. | Continue using this for on-demand pending-report aggregates. Never select `reporter_hash` from the client. |
| `ExternalBrowserLauncher.kt` | Uses Chrome Custom Tabs and an `ACTION_VIEW` fallback. Defines the official NTES URL. | Reuse it for the missing-train fallback; do not add an embedded browser. |
| `SearchScreen.kt` | Performs local timetable train searches and displays the results. | Add the missing/outdated-number fallback card in a later Android-only implementation. |
| `PlatformConsensus.kt` | Treats a user-confirmed platform as fresh for seven days. | Use the same freshness rule when applying a static consensus snapshot. |

The checked-in Android build workflow is currently `workflow_dispatch` only. Keep it that way. This documentation change must not dispatch it.

## 3. Target architecture

~~~mermaid
flowchart TB
    subgraph phone["Android app"]
      search["Search / route UI"]
      updater["DatabaseUpdater"]
      snapshots["Versioned snapshot cache"]
      timetable["timetable.db + towers.db"]
      personal["user_data.db\nsaved_pnrs / saved_live_trains"]
      manual["Manual route entry"]
      sync["SupabaseSyncClient"]
      browser["ExternalBrowserLauncher\nChrome Custom Tab / ACTION_VIEW"]
    end

    subgraph storage["Supabase Storage — public read"]
      manifest["manifests/manifest.json"]
      dbs["Compressed timetable + towers bundles"]
      snapshotsRemote["Platform consensus + renumbered train snapshots"]
    end

    subgraph postgres["Supabase Postgres"]
      live["train_pings / manual_reports"]
      platforms["platform_reports / platform_consensus"]
      rpc["get_recent_platform_reports RPC"]
      pending["community_train_submissions\npending moderation only"]
    end

    search --> timetable
    search --> snapshots
    search --> manual
    updater --> manifest
    updater --> dbs
    updater --> snapshotsRemote
    snapshotsRemote --> snapshots
    manual --> personal
    manual --> browser
    sync --> live
    sync --> platforms
    platforms --> rpc
    sync --> rpc
    manual -. explicit user submit only .-> pending
~~~

### 3.1 Data ownership

| Data layer | Destination | Authoritative purpose |
|---|---|---|
| `timetable.db.gz`, `towers.db.gz`, `manifest.json` | Supabase Storage | Versioned static offline database distribution. |
| `platform_consensus_snapshot.json.gz`, `renumbered_trains.json` | Supabase Storage | Small, cacheable global read models for fast offline/low-query lookup. |
| `train_pings`, `manual_reports`, `platform_reports`, `platform_consensus` | Supabase Postgres | Mutable crowdsourced writes, short-window reports, current consensus and RPC reads. |
| `community_train_submissions` | Supabase Postgres, private to moderators | Untrusted, pending user corrections. Never a source for app display until independently reviewed and promoted. |
| `saved_pnrs`, `saved_live_trains`, `recent_searches`, and future locally saved manual routes | Local `user_data.db` only | Personal journey and user-entered route records. No cloud path. |

**Important:** a public Storage object is publicly readable by anyone who has its URL. Only non-personal, approved, distributable assets belong in this bucket. A public bucket is not a place to store personal backups or pending user submissions.

## 4. Supabase Free-tier capacity and cost controls

Supabase's published Free plan currently lists **1 GB file storage**, **500 MB database size**, **5 GB egress plus 5 GB cached egress**, and a Free-project inactivity pause after one week. The Storage CDN documentation says Storage objects are cached at CDN nodes and public buckets have a high CDN cache-hit ratio. Supabase's separate **Smart CDN** automatic metadata revalidation is listed for Pro and above, so this plan does not assume Smart CDN is available on Free.

References:
- [Supabase pricing](https://supabase.com/pricing)
- [Storage bandwidth and egress](https://supabase.com/docs/guides/storage/serving/bandwidth)
- [Storage CDN fundamentals](https://supabase.com/docs/guides/storage/cdn/fundamentals)
- [Public Storage downloads](https://supabase.com/docs/guides/storage/serving/downloads)
- [Storage upload limits — Free max 50 MB per file](https://supabase.com/docs/guides/storage/uploads/file-limits)
- [Resumable Storage uploads](https://supabase.com/docs/guides/storage/uploads/resumable-uploads)
- [Smart CDN plan availability and cache behaviour](https://supabase.com/docs/guides/storage/cdn/smart-cdn)

### 4.1 Storage budget

The actual compressed bundle sizes must be measured by the publishing pipeline before upload. The repository currently contains uncompressed SQLite assets of approximately 17.8 MiB for `timetable.db` and 74.7 MiB for `towers.db`; their exact gzip sizes have not been measured in this planning change.

| Object class | Target per current version | Retention | Maximum planned allocation |
|---|---:|---:|---:|
| Timetable + tower compressed bundle pair | Target <= 80 MiB combined; hard reject if > 100 MiB combined | Current + 2 previous generations | 300 MiB |
| Platform consensus snapshot | <= 768 KiB compressed | Latest + 20 prior versions | 15 MiB |
| Renumbered-train map | <= 256 KiB | Latest + 20 prior versions | 5 MiB |
| Manifests and checksums | <= 32 KiB each | Current + a small rollback set | 1 MiB |
| Temporary headroom / future compatible snapshots | — | — | 29 MiB |
| **Planned hard storage budget** | | | **350 MiB** |

The plan deliberately caps managed usage at roughly 350 MiB, leaving substantial headroom under the 1 GB file-storage allowance. A publisher must check total bucket usage and refuse to upload if the 350 MiB operating cap would be exceeded. Do not keep unlimited historical database generations.

If a complete compressed DB pair exceeds the 100 MiB hard cap, stop and investigate the artifact. Do not silently remove checksum validation or weaken compression/verification to fit.

### 4.2 Egress budget

The Free plan's cached and uncached egress allowances are separate usage counters. Every downloaded byte still matters. A 100 MiB database refresh delivered to 100 devices is roughly 9.8 GiB of aggregate transfer before cached/uncached accounting; a small snapshot is much cheaper, but a large audience can still exceed the free allowance.

Recommended client policy:

- Fetch the manifest at most once per six hours while online; also fetch on an explicit user refresh.
- Download a database only when its version or compressed SHA-256 changes.
- Fetch small snapshots at most once per six hours by default, with a stale-cache refresh when a relevant search needs the data.
- Do not poll static snapshots continuously.
- Read dynamic reports only when their screen/feature is active. Use indexed filters, small result limits and the existing aggregate RPC.
- Do not open a Realtime subscription for every app installation in the first release. Measure actual message counts and peak connections before considering it.
- Record download byte counts and CDN cache status in operational monitoring; do not introduce user analytics or device identifiers to achieve this.
- Keep the project usage dashboard under review. Stop snapshot publishing or reduce refresh frequency before quotas are reached.

“Zero server cost” means **no paid Supabase subscription while actual use remains within the Free plan limits**. It is not a guarantee of zero egress, permanent availability, or unlimited traffic. Free projects can pause after a week of inactivity; an always-on production service or higher traffic may require a paid plan.

### 4.3 Postgres 500 MB budget

Postgres stores only live/curated relational state and pending corrections. Do not store copies of timetable.db, towers.db, JSON snapshots, or personal journeys in Postgres.

Existing cleanup helper `cleanup_old_pings()` deletes:
- `train_pings` older than 48 hours;
- `manual_reports` older than 48 hours;
- `platform_reports` older than 30 days.

The function exists in `supabase/schema.sql`, but its presence alone does not schedule it. After verifying it exists in the target project, schedule it once daily (for example, 03:15 UTC) using Supabase Cron / pg_cron. Confirm the schedule succeeds and inspect table size and row counts periodically. Do not delete `platform_consensus` as part of raw-report cleanup unless a separate retention policy is approved.

Pending community submissions should be reviewed regularly. Retain a bounded moderation queue; delete or archive rejected/duplicate rows after a documented retention period (suggested 90 days). Approved facts should be promoted into the normal reviewed data pipeline, not served directly from the submission table.

## 5. Storage bucket and exact object layout

Create one bucket in project `iqkglamxzvjgjuntojgg`:

- **Bucket ID:** `fytt-public-assets`
- **Public bucket:** enabled for read/download only.
- **Client upload/update/delete:** disabled. No anonymous object-write policy.
- **Allowed content types:** `application/json`, `application/gzip`, and `application/octet-stream` where the dashboard requires an allow-list.
- **Maximum upload size:** Free projects' global maximum individual upload is 50 MB. Set this bucket's limit to 50 MB or lower and enforce a per-object publisher check. Use resumable/TUS uploads for files larger than 6 MB.

Exact folder layout:

~~~text
fytt-public-assets/
├── manifests/
│   └── manifest.json
├── bundles/
│   ├── timetable/
│   │   └── v202613/<sha256>/timetable.db.gz
│   └── towers/
│       └── v202613/<sha256>/towers.db.gz
└── snapshots/
    ├── platform-consensus/
    │   └── v000001/<sha256>/platform_consensus_snapshot.json.gz
    └── renumbered-trains/
        └── v000001/<sha256>/renumbered_trains.json
~~~

Replace version and SHA directory values on every publish. Never overwrite an immutable versioned object. Upload all new immutable objects first, verify their length and SHA-256, and publish the mutable manifest last. This prevents clients from receiving a manifest that points to an object that has not finished uploading.

### 5.1 Cache metadata

| Object | Suggested Cache-Control on upload | Reason |
|---|---|---|
| `manifests/manifest.json` | `public, max-age=60` | Small mutable pointer. Clients can discover a new generation without keeping an old pointer for a long time. |
| Versioned DB bundles | `public, max-age=31536000, immutable` | Content-addressed path never changes. |
| Versioned platform snapshot | `public, max-age=31536000, immutable` | Content-addressed path never changes. |
| Versioned renumbered-train map | `public, max-age=31536000, immutable` | Content-addressed path never changes. |

For `.gz` files, use the object content type `application/gzip`. Treat the gzip file as the response payload and let the Android updater decompress it. Do not set an HTTP `Content-Encoding: gzip` that causes a client/network stack to transparently decompress the response before the app's gzip validation step.

### 5.2 Free-plan per-object upload limit

The Free project's global maximum individual file upload is 50 MB; a per-bucket limit cannot exceed that global cap. Measure the compressed timetable and tower outputs independently before upload. If both are at or below 50 MB, upload them as the single versioned objects shown above. Files larger than 6 MB should use resumable/TUS upload rather than a basic single-request upload.

If either compressed database exceeds 50 MB, do not try to raise the Free-tier limit or bypass the guard. The publisher may split the already-compressed byte stream into ordered chunks no larger than 40 MB, stored under a sibling `parts/` directory (for example `parts/part-00000.bin`). The manifest must then carry the ordered part URLs, each part's size and SHA-256, and the full compressed file's size and SHA-256. The Android updater must reassemble the exact original gzip byte stream into a temporary file, verify the full size and full SHA-256, and only then decompress and validate SQLite. A partial, missing, reordered, or corrupted chunk must fail closed and preserve the previous database. If chunked download support has not been implemented and tested, stop publication rather than uploading an oversized object.

Supabase CDN nodes can evict objects; a long cache duration is not a guarantee that every regional edge will always have a warm copy. On Free, do not rely on Pro-only Smart CDN automatic revalidation. Versioned paths plus a short-lived manifest are the safe cache-invalidation strategy.

Public object URL pattern:

~~~text
https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/<path>
~~~

Example manifest URL:

~~~text
https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/manifests/manifest.json
~~~

No Supabase service-role key, secret key, upload token, or moderator credential may be embedded in Android. Public object downloads use the public object URL; authenticated writes are reserved for a trusted publisher.

## 6. Manifest contract and Android updater migration

### 6.1 Proposed manifest v2

Keep the existing timetable/tower version and SHA fields for compatibility. Add schema version, explicit object URLs, compressed sizes, and independent snapshot versions. The following is a contract example, not a live manifest:

~~~json
{
  "schema_version": 2,
  "generated_at_utc": "2026-12-22T00:00:00Z",
  "timetable_version": 202613,
  "timetable_url": "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/bundles/timetable/v202613/<sha256>/timetable.db.gz",
  "timetable_sha256": "<64-hex-compressed-sha256>",
  "timetable_size_bytes": 0,
  "towers_version": 202613,
  "towers_url": "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/bundles/towers/v202613/<sha256>/towers.db.gz",
  "towers_sha256": "<64-hex-compressed-sha256>",
  "towers_size_bytes": 0,
  "platform_consensus_snapshot_version": 1,
  "platform_consensus_snapshot_url": "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/snapshots/platform-consensus/v000001/<sha256>/platform_consensus_snapshot.json.gz",
  "platform_consensus_snapshot_sha256": "<64-hex-compressed-sha256>",
  "platform_consensus_snapshot_size_bytes": 0,
  "renumbered_trains_version": 1,
  "renumbered_trains_url": "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/snapshots/renumbered-trains/v000001/<sha256>/renumbered_trains.json",
  "renumbered_trains_sha256": "<64-hex-sha256>",
  "renumbered_trains_size_bytes": 0
}
~~~

The `size_bytes` values are populated with actual artifact sizes during publishing; zero is only a placeholder in this contract example. All SHA values must be calculated from the exact bytes the client will download.

### 6.2 Updater change sequence

1. Add a Supabase Storage manifest URL as the new default for the next Android app release. Keep the existing GitHub manifest URL as a migration fallback only while the repository is public.
2. Update `DbManifest` to parse and require the v2 URL, size and SHA fields. Do not trust a URL merely because it came from JSON: require HTTPS, the exact project host `iqkglamxzvjgjuntojgg.supabase.co`, and the expected `/storage/v1/object/public/fytt-public-assets/` prefix. Reject arbitrary hosts, HTTP, unexpected paths, malformed SHA values and unreasonable sizes.
3. Resolve the URL from the validated manifest. Remove the hardcoded GitHub asset URL construction after the compatibility period. Do not use a URL from a user submission.
4. Download to a temporary file. Enforce connect/read timeouts and a maximum byte count; verify exact compressed size and SHA-256; decompress to a second temporary file; verify non-zero size and SQLite integrity before swapping.
5. Close the corresponding Room database, remove only that database's WAL/SHM files, preserve a rollback copy, and atomically replace only `timetable.db` or `towers.db`. Never touch `user_data.db`.
6. Persist the new version and SHA only after a successful swap. On any network, gzip, size, checksum, SQLite, or rename failure, keep the last known-good file and its version.
7. Keep the updater offline-safe: missing manifest or snapshot means continue with the bundled/cached data and show a non-blocking message.
8. Download each global snapshot independently. A malformed platform snapshot must not block a timetable update; a malformed renumber map must not block a platform snapshot or database update.

### 6.3 Private-repository cutover is a release gate

The existing installed app contains a hardcoded GitHub Release manifest URL. Older installed versions will not automatically discover the new Supabase URL. Making the repository private before a bridge app release would break database updates for those old versions.

Required order:

1. Create the bucket and upload the current verified `timetable.db.gz`, `towers.db.gz`, and a valid v2 manifest while GitHub is still public.
2. Test the public Storage URLs from an Android device and verify every checksum and downloaded database.
3. Ship a Play Store bridge release whose updater prefers Supabase and retains the public-GitHub fallback.
4. Verify the bridge release can update both databases and snapshots from Storage on clean install, upgrade, and offline/retry scenarios.
5. Allow a deliberate compatibility/adoption window. Since older apps do not report their version and no mandatory in-app update mechanism is assumed, there is no reliable way to prove every old install has migrated.
6. Only make GitHub private after accepting that unsupported older app versions may no longer receive database updates, or after providing a separately maintained compatible public manifest/asset mirror. Keep the Storage origin independent of GitHub visibility.

Do not change repository visibility as part of this documentation task.

## 7. Fast global snapshots

The snapshots are read models, not a second source of truth. Postgres remains authoritative.

### 7.1 Platform consensus snapshot

Build `platform_consensus_snapshot.json.gz` from the reviewed `platform_consensus` table. Include only fields needed to render a platform badge:

~~~json
{
  "schema_version": 1,
  "snapshot_version": 1,
  "generated_at_utc": "2026-12-22T00:00:00Z",
  "entries": [
    {
      "train_no": 56227,
      "station_code": "SBC",
      "platform_no": "5",
      "source": "USER_CONFIRMED",
      "confidence_count": 3,
      "last_verified_at_utc": "2026-12-21T18:30:00Z"
    }
  ]
}
~~~

- Generate it only from Postgres consensus rows, not raw reporter identities.
- Preserve the current seven-day freshness rule from `PlatformConsensus`.
- Include no `reporter_hash`, phone number, user name, PNR, device identifier or raw submission content.
- Publish a new versioned object after a moderation/consensus promotion or on a modest scheduled cadence.
- On the Android side, verify size and SHA, decompress, parse, and atomically replace the cached snapshot file.
- Use this snapshot for fast startup/search display. Continue to use `get_recent_platform_reports` when the user opens a platform picker or requests current pending-report counts. Do not replace the existing server-side anti-spam/consensus RPC with client-side voting.
- Treat the snapshot as stale when the entry is older than seven days. Fall back to the existing local timetable estimate/OSM badge and, when online and appropriate, fetch the live aggregate RPC.

### 7.2 Renumbered train snapshot

Publish `renumbered_trains.json` only after human review confirms the old-to-current mapping. Suggested structure:

~~~json
{
  "schema_version": 1,
  "snapshot_version": 1,
  "generated_at_utc": "2026-12-22T00:00:00Z",
  "mappings": [
    {
      "old_train_no": 56226,
      "current_train_no": 56227,
      "official_train_name": "Example Express",
      "effective_date": "2026-12-01",
      "verification_status": "community_verified",
      "verified_at_utc": "2026-12-21T18:30:00Z"
    }
  ]
}
~~~

Rules:

- The map is an override/read model only. Do not mutate the bundled timetable on the phone based on this JSON.
- Key it by the searched/old train number and expose the current number and the verified label.
- When the user searches an old number, show a clear **Train number updated** badge and the current number immediately from the local snapshot.
- Offer a tap to search/open the current number in the existing offline timetable. If the current number is not in the local timetable either, show the manual-route fallback from Section 8.
- Do not infer a mapping from a single community submission or an unverified report.
- Increment the snapshot version and publish a new content-addressed object; update the manifest last.
- Keep the last known-good map when a download or verification fails.

“Milliseconds” describes local lookup/overlay work after the file is cached, not guaranteed network download time. A newly published object must still travel through an HTTPS request and CDN propagation; user connectivity and edge cache state determine actual latency.

### 7.3 Snapshot publishing process

A trusted publisher (a separate small data-publishing job or a controlled moderator operation) should:

1. Query only the approved Postgres source tables/rows.
2. Build deterministic JSON with stable ordering and a schema version.
3. Compress the platform snapshot with gzip; leave `renumbered_trains.json` uncompressed as named.
4. Calculate SHA-256 and byte counts after final serialization/compression.
5. Upload immutable versioned objects with the specified content types/cache headers.
6. Download the public URLs back and verify byte-for-byte checksums.
7. Update `manifests/manifest.json` last.

Any future GitHub Actions publisher must be separate from `.github/workflows/android-build.yml`, must not run Gradle or assemble APK/AAB files, and must keep its upload credential in GitHub Secrets. Only the publisher may write to Storage; no Android client may upload or overwrite public snapshots. Avoid running a full offline-data/APK workflow just to publish a tiny snapshot.

## 8. Missing or renumbered train: compliant user flow

### 8.1 Search fallback card

When a numeric train search returns no local timetable record, check the local renumbered snapshot and then show an **ad-free fallback card**:

- **Open on Official NTES** — open the fixed `ExternalBrowserLauncher.OFFICIAL_NTES_URL` through the existing Chrome Custom Tab / `ACTION_VIEW` path.
- **Submit / Save Route Details** — open the app's native, paste-friendly route form.

Keep the fallback card and this NTES path free of banner, interstitial, rewarded, native, or promotional ads. Do not route the user into an in-app WebView. Pressing Back/Close in the Custom Tab returns to the app's task.

### 8.2 Manual entry and paste

The route form should accept only train facts the user chooses to type or paste after personally viewing the official page:

- searched train number and, when known, the current/correct train number;
- official train/service name;
- origin station name/code;
- destination station name/code;
- ordered station stops with station name/code, arrival time, departure time and day offset where applicable.

A multiline paste field may help the user enter copied route text. Parsing must run locally against that user-supplied text only. Display a review/edit preview before saving. Do not fetch the NTES page, inspect its DOM, read the browser's page content, access an iframe, auto-read the clipboard, or submit any official form. Do not upload raw pasted text; serialize only the validated train/station fields.

Warn the user not to paste ticket, PNR, passenger, account or contact details. The form must not contain passenger name, phone or PNR fields.

### 8.3 Save locally first

The **Save Route Details** action commits immediately to the device, even when offline. The recommended later Room implementation is an additive local table such as `manual_train_routes` inside `user_data.db`, with route stops stored in a separate local child table or validated JSON payload.

- Preserve all existing `saved_pnrs`, `saved_live_trains` and `recent_searches` rows.
- Use a new Room migration from version 2 to version 3; do not delete/recreate `user_data.db`.
- Do not put manual personal route records into `timetable.db` or `towers.db`.
- Resolve manually saved routes locally before showing the missing-train state again.
- Track a manually saved train using its local stop sequence without pretending that the user-entered route is an official verified timetable.
- Local save must succeed independently of network availability and independently of the optional community submission.

This is a proposed future implementation only; no Room entity, migration, or Android code is changed in this commit.

### 8.4 Optional community submission

After a successful local save, offer a separate, explicit **Submit correction to community** action. Explain what fields will be sent and that they will be reviewed. Do not combine local save with automatic upload.

The app sends a typed allow-list payload containing only:
- searched train number;
- optional proposed/current train number;
- official train name;
- origin and destination station names/codes;
- normalized route-stop objects (station name/code, arrival/departure and day offset);
- a Boolean attestation that the user manually entered the route after viewing an official source.

Do not send the raw paste buffer, clipboard contents, PNR, passenger name, phone, account ID, Android ID, IMEI, advertising ID, or a device-derived hash. The proposed SQL intentionally has no reporter-hash or user-identity column.

The current Supabase helper does not accept this payload. A future method must be narrow and typed; it must never accept a `UserDataDatabase`, a `SavedPnrEntity`, or an arbitrary `JSONObject` sourced from clipboard data. Network failure must leave the local route intact and allow the user to retry explicitly.

The anonymous insert does not make content trustworthy. A submission remains `pending`; it is not returned to other clients and cannot update the public snapshot until human verification.

## 9. Proposed additive SQL — moderation queue only

**Proposal only. Do not run this SQL until the live project and the existing schema have been checked in project `iqkglamxzvjgjuntojgg`.** This creates only the new pending-correction table. It does not recreate or alter the existing live-report tables or RPCs.

The app uses the `anon` role because there are no user accounts. The table has RLS enabled, an insert-only policy for `anon`, and no `SELECT`, `UPDATE`, or `DELETE` permission or policy for public clients. The client can insert only the user-facing data columns. Moderation fields remain server-side.

~~~sql
create extension if not exists pgcrypto;

create table if not exists public.community_train_submissions (
  id uuid primary key default gen_random_uuid(),

  searched_train_no integer not null
    check (searched_train_no > 0 and searched_train_no < 100000),

  proposed_train_no integer
    check (
      proposed_train_no is null
      or (proposed_train_no > 0 and proposed_train_no < 100000)
    ),

  official_train_name text not null
    check (char_length(btrim(official_train_name)) between 1 and 160),

  origin_station_name text not null
    check (char_length(btrim(origin_station_name)) between 1 and 120),

  origin_station_code text
    check (
      origin_station_code is null
      or origin_station_code ~ '^[A-Z0-9]{2,6}$'
    ),

  destination_station_name text not null
    check (char_length(btrim(destination_station_name)) between 1 and 120),

  destination_station_code text
    check (
      destination_station_code is null
      or destination_station_code ~ '^[A-Z0-9]{2,6}$'
    ),

  -- Array of ordered objects:
  -- [{station_name, station_code, arrival, departure, day_offset}, ...]
  route_stops jsonb not null
    check (
      case
        when jsonb_typeof(route_stops) = 'array'
        then jsonb_array_length(route_stops) between 2 and 200
             and pg_column_size(route_stops) <= 65536
        else false
      end
    ),

  -- A user attestation, not proof of official verification.
  source_attested boolean not null default false
    check (source_attested is true),

  moderation_status text not null default 'pending'
    check (moderation_status in ('pending', 'approved', 'rejected', 'duplicate')),

  submitted_at timestamptz not null default now(),
  reviewed_at timestamptz,
  moderation_note text
);

create index if not exists idx_community_train_submissions_pending
  on public.community_train_submissions (submitted_at desc)
  where moderation_status = 'pending';

alter table public.community_train_submissions
  enable row level security;

-- Remove any default/public client privileges, then grant only the required
-- insert columns to the anonymous client role.
revoke all privileges
  on table public.community_train_submissions
  from public, anon, authenticated;

grant usage on schema public to anon;

grant insert (
  searched_train_no,
  proposed_train_no,
  official_train_name,
  origin_station_name,
  origin_station_code,
  destination_station_name,
  destination_station_code,
  route_stops,
  source_attested
)
on table public.community_train_submissions
to anon;

drop policy if exists community_train_submissions_anon_insert_pending
  on public.community_train_submissions;

create policy community_train_submissions_anon_insert_pending
  on public.community_train_submissions
  for insert
  to anon
  with check (
    moderation_status = 'pending'
    and source_attested is true
  );
~~~

### 9.1 SQL security notes

- There is deliberately no public raw `SELECT` policy and no `SELECT` grant. Do not add one to show a thank-you or pending queue in the app.
- There is no public `UPDATE` or `DELETE` policy. A submitted row cannot promote itself or change its moderation state.
- The client cannot set `moderation_status`, `submitted_at`, `reviewed_at`, or `moderation_note`; these are defaulted or moderator-controlled fields.
- The app sends the official train/service name, not a person's name. No passenger identity is part of this schema.
- The `source_attested` field records a user's assertion only. Moderators must independently verify every route and number before approval.
- The SQL limits the route JSON to 2–200 stops and 64 KiB. The Android form and moderator process must also validate individual stop fields and times. Do not treat arbitrary JSON as trusted timetable data.
- An anonymous insert endpoint can be spammed. Before broad rollout, add server-side rate/abuse controls (for example a narrow validation Edge Function with a bounded per-request policy) without adding device IDs or accepting arbitrary payloads. The RLS policy is authorization, not rate limiting.
- Supabase infrastructure may process normal network/security request metadata. Do not claim that the provider has no network logs; the guarantee here is that the application payload and this table do not request/store a passenger identity or device identifier.
- Use a moderator-only dashboard/service credential for review. Never put a service-role or secret key in Android.

### 9.2 Promotion gate

A moderator must check that the correction is internally consistent, current, and lawfully publishable. When accepted:

1. Mark the moderation record approved through a privileged moderation path.
2. Add the verified fact through the established data-maintenance pipeline with a reviewer, date, evidence/provenance note and applicable third-party attribution.
3. Rebuild/publish the next reviewed static snapshot (and the next timetable DB generation only when a full DB update is warranted).
4. Run the same data integrity, schema, checksum and source-provenance checks as other static data.
5. Publish the manifest last.

Never copy all pending submissions into `renumbered_trains.json`. Never present a pending correction as official, verified, or community consensus.

## 10. Licensing, attribution and official-source boundaries

Keep this proprietary notice intact in the repository and app materials:

**© 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved**

The license for the app's original software, source code, UI, branding and documentation remains proprietary. A private GitHub repository is a source-code access control change, not a change in ownership or a grant to redistribute third-party data.

The train/station facts and imported source datasets may remain subject to their respective third-party licences and attribution requirements. Do not claim ownership of, or unrestricted redistribution rights over, a third-party database. Treat user corrections as factual, reviewed community corrections with provenance; do not claim that user submission grants rights to reproduce an entire copyrighted railway database.

NTES is an external official verification destination, not an app data feed. The app must never scrape NTES, Indian Railways, or indiarailinfo.com, and must never embed those sites in a WebView/iframe. Do not add a scraper, browser automation or automated copy/export workflow.

The NTES screen remains completely ad-free. The missing-train fallback and manual route form must not introduce ad placements into that flow.

## 11. Supabase Dashboard setup checklist

Perform these actions only while the Dashboard header shows project ref `iqkglamxzvjgjuntojgg`:

1. Open the project directly: [Supabase Dashboard — target project](https://supabase.com/dashboard/project/iqkglamxzvjgjuntojgg). Do not select or inspect any other project.
2. In **Storage → New bucket**, create `fytt-public-assets`, enable **Public bucket**, set the per-bucket file-size limit to 50 MB or lower (the Free project's global maximum is 50 MB) and allow the content types listed in Section 5.
3. Keep Storage writes restricted to the project owner / trusted publisher. Do not create anonymous upload, update, delete, or list policies. Public read is only for the versioned downloadable assets.
4. In **SQL Editor**, first run read-only checks for the existing four tables and the two existing RPCs. In particular, confirm the live definition of `get_recent_platform_reports` returns only `platform_no`, `report_count`, and `last_reported_at`, and does not expose `reporter_hash`.
5. Review the additive SQL in Section 9. Only after the project identity and existing objects are confirmed, run that SQL to create the pending community-submission queue. Do not blindly rerun the whole `supabase/schema.sql` file over an existing live database.
6. In **Database → Extensions**, ensure the scheduling extension needed for Supabase Cron / pg_cron is enabled. Schedule `select public.cleanup_old_pings();` once per day, then verify the scheduled job's last result. The helper is already defined in the repository schema; it is not automatically scheduled merely by creating it.
7. Upload the static objects only after a trusted publisher has produced and independently verified them. Publish immutable assets first and `manifests/manifest.json` last.
8. Test public GETs, SHA-256, gzip decompression, manifest parsing, and a real Android updater test before making any URL or repository-visibility cutover.
9. Monitor **Storage usage**, **Database size**, **Egress**, and scheduled cleanup results. Stay below the 350 MiB Storage operating cap and 500 MB Postgres allowance.

The Supabase connector currently returns a permission-denied response for direct project metadata/database operations even though the Primary connector link reports database scopes. Therefore this commit does not claim that the live bucket, tables, RPCs, or scheduled job have been verified or changed. The Dashboard steps above are the safe handoff until direct access to this exact project is authorized.

## 12. Implementation phases after plan review

| Phase | Scope | Explicitly out of scope |
|---|---|---|
| A — Dashboard provisioning | Create public-read bucket; verify current tables/RPCs; apply only the reviewed additive submission SQL; schedule cleanup. | Android code, APK/AAB builds, repo privacy change. |
| B — Static publisher | Upload existing verified bundles and publish a v2 manifest; checksum and public-download tests. | Android build workflow changes or service credentials in the app. |
| C — Android updater | Support validated Storage manifest URLs, safe gzip/database swaps, snapshot downloads and offline cache. | Any write path from Storage to personal data. |
| D — Renumber overlay | Local old-to-current lookup and immediate verified override badge. | Auto-promoting community submissions. |
| E — Manual route fallback | Native ad-free card, external NTES Custom Tab, typed manual entry, local Room migration and optional explicit pending submission. | WebView, scraping, PNR upload, device identifiers. |
| F — Private repository decision | Complete bridge-release and old-client compatibility checks; only then decide whether to make GitHub private. | Making GitHub private before the bridge release is available. |

### Acceptance criteria before any Android wiring

- Existing database update still works when the device is offline or Storage is unavailable.
- New updater accepts only the approved Supabase Storage host/path, validates compressed size and SHA-256, and preserves last known-good DB files.
- `user_data.db` is byte-for-byte untouched by every timetable/tower/snapshot update test.
- Saved PNRs and saved live trains remain local and absent from all Supabase requests.
- Renumber override is shown only for reviewed mappings; stale snapshots fall back safely.
- A user-entered route is saved locally before any network action.
- Optional submission contains only the defined typed route fields and is invisible to public SELECT.
- An anon client cannot select, update, delete, approve, or promote a community submission.
- A pending or rejected correction never enters the static snapshots or timetable database.
- Official NTES opens only externally; there is no WebView, scraper, iframe, or automated form interaction.
- NTES and its missing-train fallback remain ad-free.
- Proprietary notice and third-party data attributions remain intact.
- The heavy Android workflow remains manual-only. This plan does not trigger it.

---

**Document status:** proposal for review. No Storage bucket was created, no SQL was executed, no Android source was changed, and no APK/AAB/debug APK build was run.



## 13. Verified hosted-project audit — 22 December 2026

SupaAgent reported a direct, read-only catalog audit of the exact project ref `iqkglamxzvjgjuntojgg` on 2026-12-22. This section supersedes earlier assumptions in this proposal about whether the bucket exists and whether the live schema matches this file.

### 13.1 Project and current state

| Item | SupaAgent's inspected result |
|---|---|
| Project | `findyourtrain's Project` |
| Project ref | `iqkglamxzvjgjuntojgg` |
| Region | Mumbai (`ap-south-1`) |
| PostgreSQL | 17.12 |
| Health | `ACTIVE_HEALTHY` |
| Tables | `train_pings`, `manual_reports`, `platform_reports`, `verified_towers` |
| Rows | All four tables were reported as 0 rows |
| Missing tables | `platform_consensus`, `community_train_submissions` |
| Storage | `fytt-public-assets` exists, public, 0 objects |
| Bucket restrictions | Bucket-specific size and MIME restrictions are unset |
| Cron | Existing active weekly `weekly-rollup-train-pings` at 03:00 UTC Sunday; no run history reported |
| Daily cleanup | Missing |
| `pg_cron` | Version 1.6.4 reported installed |
| Migration history | Empty according to the migration-history query |
| Repository main | `6b473c4b703443da699b87018230107d19480229` |

An empty migration history does not prove that the database has never been changed manually through the Dashboard.

### 13.2 Live table contracts

The audited hosted tables use `train_no TEXT` and `created_at TIMESTAMPTZ`, not the integer/`reported_at` structure in the original draft schema.

| Live table | Audited columns relevant to app integration |
|---|---|
| `train_pings` | `id bigint identity`, `train_no text`, `cid bigint`, `lac integer`, `mnc integer`, nullable `lat/lon double precision`, `created_at timestamptz` |
| `manual_reports` | `id bigint identity`, `train_no text`, nullable `station_code text`, required `status_note text`, nullable `delay_min integer`, `created_at timestamptz` |
| `platform_reports` | `id bigint identity`, `train_no text`, `station_code text`, `platform_no text`, `created_at timestamptz`; no `reporter_hash` column yet |
| `verified_towers` | `cid bigint`, `lac integer`, `mnc integer`, nullable `lat/lon`, `sample_count integer`, `last_seen timestamptz`; composite key `(cid,lac,mnc)` |

The repository integration therefore preserves these live identifiers and types:

- Send train numbers as strings to PostgREST and RPC arguments.
- Query `train_pings.created_at` and expose it to Kotlin as the client model's `reportedAtMs`.
- Send manual arrival/departure labels using the existing required `status_note` field. Do not send the missing `event_type` column.
- Add the server-only `reporter_hash` column to `platform_reports` during the approved migration; never give the Android role raw table access.
- Create `platform_consensus` using text train numbers to match the existing related tables.

### 13.3 Audited security problems and approved target model

SupaAgent reported RLS enabled but not forced on all four application tables. It also found broad `anon` and `authenticated` table privileges, permissive anonymous SELECT policies on `platform_reports`, and two SECURITY DEFINER functions with overly broad execute ACLs. `rollup_and_prune_train_pings()` also has no explicit search path.

Target policy model for the repository migration:

- `train_pings`: anon insert for explicitly opted-in pings; recent position reads limited to coordinate-bearing rows and the fields required by the client.
- `manual_reports`: anon insert only for validated `ARRIVED` / `DEPARTED` `status_note` values.
- `platform_reports`: no direct anon/authenticated SELECT or INSERT. All client interaction goes through narrowly scoped SECURITY DEFINER RPCs.
- `platform_consensus`: anon read-only access to the aggregate consensus fields.
- `verified_towers`: preserve public read use, remove broad direct write privileges.
- `community_train_submissions`: anon may insert only the allow-listed route fields; no public SELECT/UPDATE/DELETE or client-controlled moderation fields.

SECURITY DEFINER functions must use `SET search_path = ''`, schema-qualified relations, revoked PUBLIC execution, and explicit execute grants only where the app requires the RPC.

### 13.4 RPC contract for the Android client

The repository migration defines:

```text
public.submit_platform_report(
  p_train_no text,
  p_station_code text,
  p_platform_no text,
  p_reporter_hash text
) returns jsonb

public.get_recent_platform_reports(
  p_train_no text,
  p_station_code text
) returns table (
  platform_no text,
  report_count integer,
  last_reported_at timestamptz
)
```

The aggregate read function uses `platform_reports.created_at` and returns no reporter hash. The raw report table has no direct app grants. The daily reporter token is a random-salt-derived, rotating token, not an Android hardware identifier.

### 13.5 Cleanup and Storage target

The repository migration adds `public.cleanup_old_pings()` with the intended windows:

- `train_pings`: older than 48 hours.
- `manual_reports`: older than 48 hours.
- `platform_reports`: older than 30 days.

It transitions the existing `weekly-rollup-train-pings` job from Sunday-only to daily at 03:00 UTC, then schedules the separately named `fytt-cleanup-old-pings` job at 03:15 UTC. This sequencing aggregates cell observations before raw rows older than 48 hours are removed. The migration checks the audited job name, command, active state and expected old schedule; unexpected drift aborts instead of overwriting an unrelated job.

**Idempotency correction (SupaAgent review):** `rollup_and_prune_train_pings()` now uses the private `train_ping_rollup_state` high-water mark on the live `train_pings.id` identity. It briefly takes a SHARE lock while choosing the upper ID, aggregates only IDs above the committed cursor, and advances the cursor in the same transaction as the `verified_towers` upsert. A retry with no new ping IDs therefore leaves `sample_count` unchanged. Raw pings are not deleted by this cursor; the newest six-hour position window remains queryable and the separate 48-hour cleanup retains its agreed contract. The internal cursor table has RLS enabled and no client grants.

The duplicate-policy correction drops all existing `verified_towers` policies before creating the single canonical anon SELECT policy.

**Cursor-aware 48-hour cleanup (SupaAgent review):** `cleanup_old_pings()` reads the committed `train_ping_rollup_state.last_processed_ping_id` and deletes an old `train_pings` row only when its `id` is at or below that cursor. Rows older than 48 hours but still above the cursor are retained for a later successful roll-up; if the singleton cursor row is unexpectedly absent, train-ping deletion fails closed while independent manual/platform report retention continues. This closes the delayed/missed-roll-up data-loss case in both SQL files.

**Tower coordinate semantics (SupaAgent review):** `verified_towers.sample_count` counts every rolled-up ping, whether or not GPS coordinates are present. `lat/lon` represent the latest coordinate-bearing ping in event-time order (`created_at DESC, id DESC`), not an average of the most recently processed ID batch. The new `coordinates_updated_at` column records the timestamp for that coordinate pair separately from `last_seen`, which tracks the newest ping even when it has no GPS. A roll-up updates coordinates only when its candidate coordinate timestamp is at least as new as the stored coordinate timestamp. The migration backfills this new timestamp from the existing `last_seen` for rows that already have a complete coordinate pair; this is deliberately conservative because the old schema did not retain the coordinate-specific timestamp. The new timestamp is not added to the anon column-level SELECT grant.

The rollback-only regression script `supabase/tests/rollup_idempotency.sql` now covers idempotence, cursor-aware retention and timestamp-safe coordinates: it checks a second no-new-data roll-up leaves `sample_count` unchanged, verifies recent six-hour pings remain, inserts a 72-hour-old ping above the cursor, confirms cleanup retains it, rolls it up without changing the newer stored coordinates or their timestamp, and then confirms cleanup can safely delete it. All fixture, aggregate and cursor changes are rolled back.

The existing public bucket `fytt-public-assets` is empty. The target restrictions remain a maximum 50 MiB per file (subject to the actual project-wide limit) and the JSON/gzip/octet-stream MIME allow-list. Public downloads remain enabled; anonymous writes, updates, deletes and object listing remain disabled.

No static assets or manifest may be uploaded until the publishing pipeline has generated the actual gzip files, measured their sizes, calculated SHA-256 over the exact uploaded bytes, and verified public downloads. The Android updater now supports a versioned Supabase Storage v2 manifest but keeps the GitHub Release fallback while the Storage bucket has no objects.

### 13.6 Approval and execution status

SupaAgent's report stated that its work was read-only and that no SQL, RLS, function, Cron or Storage changes had been applied. The repository migration in this branch is a reviewed draft only. Do not apply it to the hosted project until the user approves the hosted SQL and SupaAgent confirms the final project state.

The Android app still uses the existing build variable names `SUPABASE_URL` and `SUPABASE_ANON_KEY`; the value supplied in the latter must be the client-safe `sb_publishable_` key. No service-role or Supabase secret key belongs in BuildConfig, the Android APK/AAB, or repository files.

## 14. Technical Design Record (TDR)

**Record status:** Implemented in the PR source tree; deployment and runtime validation remain separate approval gates. This record distinguishes Android/SQL/Edge Function code now present in the branch from objects that have not been published or applied to the hosted project.

### 14.0 Repository and target traceability

- **Repository:** navyask911/Find-Your-Train-Offline-Live-Train-Tracker
- **Branch / PR:** fix/supabase-live-schema-reconciliation — [PR #3](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/pull/3), Draft; do not merge without separate approval.
- **Implementation baseline inspected:** 650c610b1c9c4464fbd3ca18ad7a781477d6de55; **main base:** 6b473c4b703443da699b87018230107d19480229.
- **Target Supabase project only:** findyourtrain's Project — ref iqkglamxzvjgjuntojgg, region ap-south-1, PostgreSQL 17.12. VibeSync is explicitly out of scope.
- **Storage manifest:** https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/manifests/manifest.json
- **Owner / license:** © 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved. Proprietary; not open source.
- **Build gate:** .github/workflows/android-build.yml remains workflow_dispatch only. This work does not dispatch or run any APK/AAB/debug APK build.

### 14.1 Context and problem

Rail journeys frequently cross weak, congested, or intermittent mobile-network coverage. Uploads must survive offline periods, reconnects, process restarts, and retries without holding up local tracking. One HTTP request per cell observation also adds avoidable request overhead and egress, while redundant observations increase Postgres writes and retained rows against Supabase quota limits.

The privacy boundary is strict: PNRs, saved live trains, recent searches, station selections, and personal journey records remain private device data. A network outage or backend quota must not make local tracking, offline timetable data, or the user's personal records unavailable.

### 14.2 Decision and implementation status

The decision is a **local-first cell-tower cache, client-side admission filter, bounded durable outbox, compact gzip WorkManager batches, and retry-safe server RPC**. Implementation status in this PR is:

**Implemented in the Android source**

1. **Local-first lookup.** TelephonyTrackerService resolves (cid, lac, mnc) against the bundled route-offset towers.db and the independent verified_towers_cache.db before any upload is queued. If the bundled map has no route entry, cached verified coordinates are snapped to the local timetable route. No network call precedes this local lookup.
2. **Verified tower snapshot cache.** VerifiedTowersSnapshotUpdater reads a versioned, gzip-compressed snapshot into a separate Room database indexed by (cid, lac, mnc), retaining lat, lon, sample_count, and last_seen. It sends If-None-Match, honours response Cache-Control max-age, validates size and SHA-256, and has allow-listed Supabase Storage, GitHub Release, and GitHub Pages locations. This cache is independent from the bundled towers.db and user_data.db.
3. **Conditional low-power GPS and bounded mature-tower verification.** The foreground service requests low-power GPS updates continuously only when a tower is absent from the verified cache or below the configured confidence threshold. A mature tower receives one verification attempt at most every 15 minutes in Balanced mode and every 30 minutes in Conservative/Off; each attempt waits at most two minutes for a GPS fix, then stops the listener and waits until the next interval if no fix arrives. The listener also stops after a successful fix, including when drift is detected. Balanced uses a 1,000 m drift radius; Conservative uses 1,500 m. A drift fix is admitted immediately as a priority coordinate observation, while hourly/trip caps still apply. Off disables uploads but does not disable device GPS needed for local tracking.
4. **User-configurable ping limits.** Settings provide Conservative, Balanced, and Off. Conservative applies a 15-minute minimum interval, at most 4 pings/hour and 60/trip, a 500 m movement threshold, and confidence threshold 8. Balanced applies a 5-minute minimum interval, at most 12 pings/hour and 180/trip, a 300 m movement threshold, and confidence threshold 5. Off queues no cloud pings and clears the pending outbox.
5. **Cell deduplication and movement gating.** A separate local observation-state record tracks the last accepted (cid, lac, mnc), seen_count, last_seen_epoch, last admitted coordinates, hourly count, and trip count. Repeated observations for the last accepted cell update local counters without creating a row. GPS-only observations require movement beyond the mode threshold, a cell change, low cache confidence, or a drift verification. A rate-limited new cell does not replace the last accepted cell identity.
6. **Known-tower GPS suppression.** Coordinates are quantized to 4 decimal places (E4, approximately 11 m latitude resolution) before queueing. When a tower is sufficiently verified, routine GPS coordinates are omitted; coordinates are sent only while confidence is low or drift verification is required.
7. **Durable local outbox and WorkManager.** train_ping_outbox.db is independent from both towers.db and user_data.db. It contains only train number, cell identifiers, event time, optional quantized coordinates, and a random per-observation retry ID. The queue is capped at 500 rows and seven days. The dedicated TrainPingSyncWorker drains batches of up to 100 rows with exponential backoff. Normal flushes are scheduled once 20 rows are queued and prefer unmetered connectivity; trip-end and 500-row-cap flushes accept a connected network.
8. **Compact batch / gzip codec.** The v1 payload groups rows by (train_no, mnc, lac), sends group metadata once, and uses compact t, c, and p arrays. Coordinates use an absolute E4 pair followed by signed integer deltas; a null coordinate resets the delta base. The serialized request body is gzip-compressed. A stable batch ID is derived from random per-ping IDs, not a stable device identifier, so retries can be deduplicated without creating a cross-trip device identity.
9. **Foreground and worker limits share one policy.** The foreground service only admits opt-in observations to the same local repository used by the worker. Admission-state updates and the corresponding outbox insert commit in one Room transaction, so a process death cannot suppress a ping that was never durably queued. Missing/invalid MNC is rejected before it enters the outbox; no nullable MNC is sent.
10. **No personal-data queue.** The sync repository only receives (train_no, cid, lac, mnc, timestamp, optional GPS) as explicitly opted-in crowd observations. It cannot read user_data.db.

**Implemented as repository backend source; not yet deployed**

1. public.submit_train_pings_batch(jsonb) is added to both the upgrade migration and supabase/schema.sql. It uses SECURITY DEFINER, SET search_path = '', validates batch/group arrays, train number, non-null MNC, CID/LAC, timestamps, coordinate deltas, and geographic ranges, then inserts into train_pings. train_no remains text; created_at remains timestamptz.
2. Private public.train_ping_batch_receipts records accepted batch IDs for 30 days. The table has RLS enabled and no PUBLIC, anon, or authenticated table grants. `submit_train_pings_batch(jsonb)` is executable only by `service_role`; PUBLIC, anon, and authenticated are revoked. The obsolete anon INSERT policy and direct client table INSERT grants on `train_pings` are removed. Duplicate batch IDs return a duplicate result without inserting the rows again.
3. `supabase/functions/submit-train-pings-batch/index.ts` is the only client ingestion route. It bounds compressed and expanded bytes, validates the compact envelope, decompresses it, and calls the batch RPC with the server-side `SUPABASE_SERVICE_ROLE_KEY` available inside the Edge Function runtime. The key is never sent to Android or stored in the repository. The Android client has no direct-RPC fallback; an unavailable or throttled function returns failure so WorkManager retries the bounded local outbox.
4. The existing train_ping_rollup_state high-water mark, latest-coordinate timestamp semantics, cursor-aware 48-hour cleanup, six-hour raw live-position window, and single canonical verified_towers SELECT policy remain intact. The roll-up cursor and batch receipts are private; raw platform_reports remains RPC-only.

**Publication and rollout gates still pending**

- No verified-tower snapshot file has been generated from the hosted project or uploaded to Supabase Storage, GitHub Releases, or GitHub Pages. supabase/scripts/export_verified_towers_snapshot.sql and scripts/package_verified_towers_snapshot.sh define a read-only packaging path; the generated manifest fields must be added to the published manifest and the compressed object must be published before clients can populate this cache.
- The Edge Function code and supabase/config.toml are versioned only. The function has not been deployed; the hosting-provided `SUPABASE_SERVICE_ROLE_KEY` must be available to its runtime at deployment.
- **Caller-level ingestion throttling is implemented in source, but is best-effort per Edge Function isolate.** The SQL contract revokes `submit_train_pings_batch(jsonb)` from PUBLIC, anon, and authenticated, grants it only to `service_role`, removes the anon `train_pings` INSERT policy and explicitly revokes its column-level INSERT privileges from client roles. Android sends gzip batches only to the Edge Function; it has no PostgREST RPC fallback. The Edge Function applies a 12-request / 60-second sliding window keyed by a caller-supplied install token and a 120-request / 60-second sliding window per proxy-derived IP before reading or decompressing a request, and returns HTTP 429 with `Retry-After`. The install token is generated by the normal app from a separate random app-private salt, rotates daily, and is used only in the in-memory limiter; it is not a hardware identifier, is not part of the batch payload, and is not stored server-side. **The token is unauthenticated caller input, not a trusted installation identity or quota: a modified client can rotate tokens and evade the per-install bucket.** Each in-memory map is bounded at 4,096 entries. This uses no Redis/Upstash or other paid dependency and does not log or persist client IPs or install tokens. **These maps are local to a runtime isolate and reset when an isolate is replaced; parallel isolates do not share counters. This is a soft abuse throttle, not a globally consistent quota or a substitute for a shared/database-enforced limiter under a determined distributed attacker.** Supabase's existing 48-hour raw-ping cleanup and 30-day receipt cleanup remain retention controls, not rate limits. Configure monitoring for ingest rate, 429 volume, receipt growth, raw-row growth and quota headroom before broad rollout.
- The SQL migration has not been applied to hosted Supabase. Until it is applied, the Edge Function's server-side call to `submit_train_pings_batch(jsonb)` will fail; Android sends only Edge Function requests, and WorkManager retains the bounded local outbox and retries.
- No Android build, unit-test execution, hosted SQL execution, or live network test is claimed by this documentation update.

### 14.3 Compliance and data boundaries

- Preserve the live schema contracts: train_pings.mnc NOT NULL, train_pings.train_no as text, and train_pings.created_at as timestamptz. A device without MNC is rejected and does not enqueue a cloud ping.
- No PNR, passenger identity, selected origin/destination, saved journey, or recent-search data is included in the outbox or RPC. user_data.db (saved_pnrs, saved_live_trains, recent_searches) remains 100% local and is never read by the sync worker.
- Keep raw platform_reports isolated behind narrowly scoped RPCs. No Android/client role receives raw table access or reporter_hash; the aggregate read contract exposes only platform_no, report_count, and last_reported_at.
- No scraping, WebView, iframe, DOM extraction, browser automation, or automated NTES/Indian Railways data collection. Official NTES remains an external user-opened destination.
- NTES screens and their missing-train fallback remain completely ad-free.
- The only Supabase project in scope is findyourtrain's Project (iqkglamxzvjgjuntojgg). No VibeSync access or hosted mutation is implied by this record.
- All local queues, outbox retries, and snapshot metadata are held in app-private storage. The random per-ping ID is only a retry token; it is not a hardware identifier and is not reused as a stable user/device ID.

### 14.4 Consequences and scale estimates

These are planning estimates, not measurements from live production. They model the configured ping modes against a simple two-hour rail-travel baseline and do not assume every movement threshold is crossed.

**Raw ping write assumptions**

- “Users” means installed app instances.
- 10% of installations are assumed to contribute cell pings on a given day.
- The comparison baseline is one ping/minute for a two-hour trip: 120 rows per active contributor-day.
- Balanced allows at most 12 pings/hour, or 24 rows in a two-hour trip (80% fewer rows than the baseline).
- Conservative allows at most 4 pings/hour, or 8 rows in a two-hour trip (93.3% fewer rows than the baseline).
- These are cap-based upper estimates for one two-hour trip per contributor-day. Actual accepted pings should be lower when cell deduplication, movement gating, verified-tower GPS suppression, or Off mode rejects observations.
- 48-hour rows assume a steady daily contributor rate and cleanup at the 48-hour boundary. The table covers train_pings only, not report traffic, indexes, receipts, or verified_towers aggregates.

| Installed users | Active contributors/day (10%) | Naïve 1-min writes/day | Balanced writes/day (max) | Conservative writes/day (max) | Naïve 48h raw rows | Balanced 48h raw rows (max) | Conservative 48h raw rows (max) |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 10,000 | 1,000 | 120,000 | 24,000 | 8,000 | 240,000 | 48,000 | 16,000 |
| 100,000 | 10,000 | 1,200,000 | 240,000 | 80,000 | 2,400,000 | 480,000 | 160,000 |
| 1,000,000 | 100,000 | 12,000,000 | 2,400,000 | 800,000 | 24,000,000 | 4,800,000 | 1,600,000 |

Balanced's configured time/hour caps model an 80% reduction; Conservative models about 93.3%. Compression reduces request bytes and request overhead but does not itself reduce the number of inserted raw rows. Client-side admission and user limits are the raw-write controls. These estimates do not prove that a Supabase Free project can sustain the projected volumes; measure real contributors, row/index size, queue backlog, Cron duration, and quota counters before any broad rollout.

**Storage egress assumptions**

- The bundle pair planning size remains 80 MiB and the verified-tower snapshot target is 1 MiB. They are planning caps/targets, not measured published object sizes.
- Assume 1% of installs download the 1 MiB snapshot once per day and 1% receive one 80 MiB database-bundle refresh per 30-day month.
- The table reports aggregate bytes served to clients. Actual cached/uncached billing split, CDN behaviour, geography, refresh cadence, and published object sizes remain unknown.
- The verified-tower object is not yet published; these numbers remain an estimate until the snapshot is built and delivered.

| Installed users | Snapshot egress/month | DB bundle egress/month | Estimated total Storage egress/month |
|---:|---:|---:|---:|
| 10,000 | 2.93 GiB | 7.81 GiB | **10.74 GiB** |
| 100,000 | 29.30 GiB | 78.13 GiB | **107.42 GiB** |
| 1,000,000 | 292.97 GiB | 781.25 GiB | **1,074.22 GiB (about 1.05 TiB)** |

The snapshot and bundle assumptions scale linearly with the 1% cohorts. If every installation fetches snapshots daily or receives each DB release, actual egress will be substantially higher. Validate actual gzip sizes and CDN/cache counters with a staged rollout, and pause or reduce refreshes before quotas are exhausted.

**Operational consequences**

- Cell deduplication, per-mode rate limits, and movement gates are the primary controls for raw Postgres row volume. Delta encoding and gzip reduce transport bytes; WorkManager reduces request overhead and provides durable retry behaviour.
- The SQL batch receipt prevents a lost response from causing duplicate insertion when a worker retries the same batch. Receipt rows expire after 30 days; the Android outbox is bounded at 500 observations/seven days.
- Roll-up remains idempotent and the 48-hour cleanup deletes only rows at or below the committed high-water cursor. Delayed/unprocessed rows remain until a successful roll-up. The six-hour raw live-position window is preserved.
- Before deployment, review the RPC grants, Edge Function's public endpoint rate/abuse controls, actual published snapshot manifest/object, staged queue/backoff behaviour, and the target project's quota headroom. SQL test scripts are rollback-only but have not been executed.
- Never solve quota pressure by uploading personal records, exposing raw platform reporters, scraping official sites, adding ads to NTES, or shortening the live-position window without a separate product/data decision.

The Android workflow remains workflow_dispatch only. No workflow dispatch, APK/AAB/debug APK build, release-signing change, app-version change, or repository-visibility change is part of this integration.
