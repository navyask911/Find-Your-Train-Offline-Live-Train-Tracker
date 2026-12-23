-- Run read-only with psql against the approved Find Your Train project.
-- Exports only aggregate cell IDs, verified coordinates and confidence metadata.
-- Never reads PNRs, personal journeys, manual reports, platform reports or hashes.
select pg_catalog.jsonb_build_object(
  'schema_version', 1,
  'generated_at_utc',
    pg_catalog.to_char(pg_catalog.now() at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
  'verified_towers',
    coalesce(
      pg_catalog.jsonb_agg(
        pg_catalog.jsonb_build_object(
          'cid', cid,
          'lac', lac,
          'mnc', mnc,
          'lat', lat,
          'lon', lon,
          'sample_count', sample_count,
          'last_seen_epoch', pg_catalog.floor(extract(epoch from last_seen))::bigint
        )
        order by cid, lac, mnc
      ),
      '[]'::jsonb
    )
)::text
from public.verified_towers
where mnc is not null
  and lat is not null
  and lon is not null;
