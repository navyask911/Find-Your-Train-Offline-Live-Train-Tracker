# Third-Party Notices

The proprietary Find Your Train application and its offline datasets use or may distribute the following third-party material. The app's proprietary terms do not replace or override the separate licenses that apply to third-party datasets and libraries.

## OpenCelliD — cell-tower data

Cell-tower data derived from OpenCelliD is licensed under **Creative Commons Attribution-ShareAlike 4.0 International (CC BY-SA 4.0)**.

Attribution: “Cell tower data from OpenCellID (https://opencellid.org), licensed under CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/).”

- Source: https://opencellid.org/
- License: https://creativecommons.org/licenses/by-sa/4.0/
- Download guide and attribution requirements: https://docs.opencellid.org/docs/downloads/overview

Modified exports should be identified as derived/filtered data and redistributed under the applicable share-alike terms.

## OpenStreetMap and Humanitarian OpenStreetMap Team (HOT) via HDX

Railway line geometry (and any point features present in the export) is derived from OpenStreetMap contributions and HOT's India railways GeoJSON resource distributed through the Humanitarian Data Exchange (HDX). The current HDX package does not expose a separate station-point GeoJSON; station coordinates in the community timetable build come from the separately credited DataMeet station dataset.

- Dataset: https://data.humdata.org/dataset/hotosm_ind_railways
- OpenStreetMap copyright and attribution: https://www.openstreetmap.org/copyright
- Open Database License (ODbL): https://opendatacommons.org/licenses/odbl/1-0/

Attribution should identify OpenStreetMap contributors and HOT/HDX as the data-export source. OSM database-derived content is subject to ODbL obligations.

## Mozilla Location Service (MLS) — optional archived cell exports

The database builder can optionally ingest locally supplied, archived MLS aggregate cell-network CSV exports. Mozilla's published MLS FAQ states that its aggregated cell-location dataset was released under **CC0 / public-domain dedication**. The MLS download service was retired in 2024; this project does not attempt to download from the retired service. Keep a copy of the original archive/source metadata with any supplied file.

- Original data and licensing FAQ: https://wiki.mozilla.org/Services/Location/FAQ
- MLS data export format: https://github.com/mozilla/ichnaea/blob/main/docs/import_export.rst
- Retirement notice: https://github.com/mozilla/ichnaea/issues/2065


## DataMeet — Indian Railways schedules and stations

The optional DataMeet community railways dataset is declared **CC0** in its source repository.

- Source: https://github.com/datameet/railways
- License statement: https://github.com/datameet/railways

It is a community-maintained snapshot. Its contents may be old or incomplete and should be independently validated before being relied upon for live travel decisions.

## Android and Kotlin libraries

The Android application uses open-source AndroidX/Jetpack components, including Jetpack Compose, Material 3, Room, AppCompat, AndroidX Core, Activity, Lifecycle, Navigation, SQLite, and WorkManager, plus Kotlin Coroutines. These projects are generally distributed under the **Apache License 2.0**.

- AndroidX and Jetpack: https://developer.android.com/jetpack
- Jetpack Compose: https://developer.android.com/compose
- Room: https://developer.android.com/training/data-storage/room
- Kotlin Coroutines: https://github.com/Kotlin/kotlinx.coroutines
- Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0

Material Icons included with the AndroidX Compose Material libraries are distributed under their respective library license terms.

## Web preview libraries

The web preview uses React, React DOM, Vite, Tailwind CSS, and Lucide React. Their respective upstream licenses apply (including MIT for React/Vite/Tailwind and ISC for Lucide).

- React: https://github.com/facebook/react
- Vite: https://github.com/vitejs/vite
- Tailwind CSS: https://github.com/tailwindlabs/tailwindcss
- Lucide: https://github.com/lucide-icons/lucide

Refer to package metadata and upstream repositories for the exact license text of the versions installed in a given build.

## Indian Railway Data — secondary all-India train master and ordered routes

The optional national train-master import uses the public **Indian-Railway-Data** repository by prasenjit-27. Its repository declares the dataset and associated examples under the **MIT License**. The application stores normalized train names, route station codes, published schedule times, journey-day offsets, cumulative distances, and run-day flags in the public timetable database.

- Source: https://github.com/prasenjit-27/Indian-Railway-Data
- Dataset schema: https://github.com/prasenjit-27/Indian-Railway-Data#data-schemas--structure
- License: https://github.com/prasenjit-27/Indian-Railway-Data/blob/main/LICENSE

This is a community-contributed snapshot, not an official real-time Indian Railways feed. Source rows are validated and compared with the existing DataMeet timetable. The importer preserves a longer existing route and records source manifests/SHA-256 hashes for the downloaded files. Users should verify operational timings with official railway channels.


## Pinned all-India timetable data snapshots

- **DataMeet railways** — CC0. This pinned revision is used for public station/train masters and stop schedules:
  - Repository commit: `e0c538a1e41ae5eace454d2818902e1065608e16`
  - Source: https://github.com/datameet/railways
  - License declaration: https://github.com/datameet/railways/blob/e0c538a1e41ae5eace454d2818902e1065608e16/README.md

- **Indian-Railway-Data** by prasenjit-27 — MIT. This pinned revision provides full ordered train routes and station metadata:
  - Repository commit: `1dc0ddbc6a06b09ef69d4825ff3127c1f29640fa`
  - Source: https://github.com/prasenjit-27/Indian-Railway-Data
  - License: https://github.com/prasenjit-27/Indian-Railway-Data/blob/1dc0ddbc6a06b09ef69d4825ff3127c1f29640fa/LICENSE

The downloader checks exact file size and Git blob SHA-1 against the immutable tree and records content SHA-256 values. These datasets are community-maintained snapshots, not official real-time railway feeds.
