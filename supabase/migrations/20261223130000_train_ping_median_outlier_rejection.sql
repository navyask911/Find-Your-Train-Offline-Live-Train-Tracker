-- Task 3: robust six-hour coordinate median per (cid, lac, mnc).
-- Review-only migration: it is not applied to the hosted Supabase project.
comment on column public.verified_towers.coordinates_updated_at is
  'Maximum created_at among recent coordinate-bearing train pings represented by the rolling six-hour component-wise median in lat/lon; distinct from last_seen, which also includes GPS-null observations.';

create or replace function public.rollup_and_prune_train_pings()
returns void
language plpgsql
security definer
set search_path = ''
as $rollup_and_prune_train_pings$
declare
  v_last_processed_ping_id bigint;
  v_max_ping_id bigint;
begin
  -- Serialize roll-ups and briefly block inserts while choosing the upper
  -- identity bound. This prevents an in-flight lower ID from being committed
  -- after the cursor has advanced.
  perform pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended('fytt:train_pings:rollup', 0)
  );
  lock table public.train_pings in share mode;

  -- Preserve the idempotent singleton high-water mark across migration runs.
  insert into public.train_ping_rollup_state (singleton, last_processed_ping_id)
  values (true, 0)
  on conflict (singleton) do nothing;

  select state.last_processed_ping_id
    into v_last_processed_ping_id
  from public.train_ping_rollup_state as state
  where state.singleton is true
  for update;

  select coalesce(pg_catalog.max(tp.id), v_last_processed_ping_id)
    into v_max_ping_id
  from public.train_pings as tp;

  if v_max_ping_id > v_last_processed_ping_id then
    -- sample_count and last_seen still account for all observations,
    -- including Cell-ID-only rows whose GPS coordinates are intentionally null.
    with batch_counts as (
      select tp.cid, tp.lac, tp.mnc,
             pg_catalog.count(*)::integer as sample_count,
             pg_catalog.max(tp.created_at) as last_seen
      from public.train_pings as tp
      where tp.id > v_last_processed_ping_id and tp.id <= v_max_ping_id
      group by tp.cid, tp.lac, tp.mnc
    ),
    -- Coordinate outlier rejection: use the component-wise median (P50)
    -- across recent valid GPS rows, not a mean or a single latest fix. One
    -- isolated GPS spike therefore cannot pull a tower location far away.
    -- The six-hour window matches the live location-read retention window.
    -- Null-coordinate observations remain counted above but never enter here.
    recent_median_coordinates as (
      select tp.cid, tp.lac, tp.mnc,
             percentile_cont(0.5) within group (order by tp.lat)::double precision as lat,
             percentile_cont(0.5) within group (order by tp.lon)::double precision as lon,
             pg_catalog.max(tp.created_at) as coordinates_updated_at
      from public.train_pings as tp
      where tp.id <= v_max_ping_id
        and tp.created_at >= pg_catalog.now() - interval '6 hours'
        and tp.lat is not null and tp.lon is not null
        and tp.lat between -90.0 and 90.0
        and tp.lon between -180.0 and 180.0
      group by tp.cid, tp.lac, tp.mnc
    )
    insert into public.verified_towers (
      cid, lac, mnc, lat, lon, sample_count, last_seen, coordinates_updated_at
    )
    select counts.cid, counts.lac, counts.mnc,
           coords.lat, coords.lon, counts.sample_count, counts.last_seen,
           coords.coordinates_updated_at
    from batch_counts as counts
    left join recent_median_coordinates as coords
      on coords.cid = counts.cid and coords.lac = counts.lac and coords.mnc = counts.mnc
    on conflict (cid, lac, mnc)
    do update set
      lat = case
        when excluded.coordinates_updated_at is not null
         and (public.verified_towers.coordinates_updated_at is null
              or excluded.coordinates_updated_at >= public.verified_towers.coordinates_updated_at)
        then excluded.lat else public.verified_towers.lat end,
      lon = case
        when excluded.coordinates_updated_at is not null
         and (public.verified_towers.coordinates_updated_at is null
              or excluded.coordinates_updated_at >= public.verified_towers.coordinates_updated_at)
        then excluded.lon else public.verified_towers.lon end,
      coordinates_updated_at = case
        when excluded.coordinates_updated_at is not null
         and (public.verified_towers.coordinates_updated_at is null
              or excluded.coordinates_updated_at >= public.verified_towers.coordinates_updated_at)
        then excluded.coordinates_updated_at else public.verified_towers.coordinates_updated_at end,
      sample_count = public.verified_towers.sample_count + excluded.sample_count,
      last_seen = greatest(public.verified_towers.last_seen, excluded.last_seen);

    -- Advance the cursor over the entire ID range, so retries do not inflate
    -- sample_count even if the batch contains no GPS coordinates.
    update public.train_ping_rollup_state
    set last_processed_ping_id = v_max_ping_id, updated_at = pg_catalog.now()
    where singleton is true;
  end if;

  delete from public.train_pings
  where created_at < pg_catalog.now() - interval '14 days';
end;
$rollup_and_prune_train_pings$;
