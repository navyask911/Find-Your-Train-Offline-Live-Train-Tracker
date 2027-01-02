# Bus seed input directory

Keep one subdirectory per independently licensed dataset. Each source folder
contains `source.json` and any available `operators`, `stops`, `routes`,
`trips`, and `schedules` CSV/JSON files (GTFS `.txt` tables are read as CSV).
A minimal source descriptor looks like:

```json
{
  "source_code": "approved_operator_feed",
  "source_name": "Official operator feed",
  "source_url": "https://operator.example/data",
  "source_format": "CSV",
  "license_name": "CC-BY-4.0",
  "attribution_text": "Required source attribution",
  "redistribution_allowed": true,
  "files": {
    "operators": "operators.csv",
    "stops": "stops.csv",
    "routes": "routes.csv",
    "trips": "trips.csv",
    "schedules": "schedules.csv"
  }
}
```

The builder accepts common aliases such as `operator_code`/`agency_id`,
`stop_id`/`source_stop_key`, `route_id`/`source_route_key`, `trip_id`,
`stop_sequence`, `arrival_time`, and `departure_time`. Every source must
explicitly document its licence, attribution and redistribution permission.
Feeds without permission are rejected before any route or timetable record is
imported. Never put Kaggle credentials in this directory.

Do not scrape BusPe, BusScan or WIMB. Prefer official operator/open-data feeds
with redistribution rights. Missing coordinates and times remain NULL; no
GPS coordinate, stop time, or route is invented or interpolated. Synthetic
test rows exist only in temporary test folders and are not production seeds.
The future Kaggle adapter is guarded by `KAGGLE_API_TOKEN` and
`BUS_KAGGLE_LICENSE_VERIFIED=1`; it is intentionally not called by the weekly
workflow until dataset licensing and column mappings have been reviewed.
