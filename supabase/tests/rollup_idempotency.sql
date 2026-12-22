-- Regression test for idempotent daily tower aggregation.
-- Run against a disposable/local database after applying supabase/schema.sql
-- or the upgrade migration. All test rows and cursor changes are rolled back.
--
-- Example:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f supabase/tests/rollup_idempotency.sql

begin;

do $rollup_idempotency_test$
declare
  v_cid bigint := 9223372036854770000;
  v_lac integer := 2147483000;
  v_mnc integer := 2147483000;
  v_first_count integer;
  v_second_count integer;
  v_cursor_after_first bigint;
  v_cursor_after_second bigint;
  v_unprocessed_ping_id bigint;
  v_count_after_old_ping_rollup integer;
  v_cursor_after_old_ping_rollup bigint;
  v_initial_lat double precision;
  v_initial_lon double precision;
  v_initial_coordinates_updated_at timestamptz;
  v_initial_last_seen timestamptz;
  v_after_lat double precision;
  v_after_lon double precision;
  v_after_coordinates_updated_at timestamptz;
  v_after_last_seen timestamptz;
  v_recent_ping_count integer;
begin
  if exists (
    select 1
    from public.verified_towers
    where cid = v_cid and lac = v_lac and mnc = v_mnc
  ) then
    raise exception 'The reserved test cell key already exists; choose a different sentinel.';
  end if;

  insert into public.train_pings (
    train_no, cid, lac, mnc, lat, lon, created_at
  )
  values
    ('99999', v_cid, v_lac, v_mnc, 12.9000, 77.6000, pg_catalog.now()),
    ('99999', v_cid, v_lac, v_mnc, 12.9010, 77.6010, pg_catalog.now()),
    ('99999', v_cid, v_lac, v_mnc, 12.9020, 77.6020, pg_catalog.now());

  -- First run aggregates the three new pings exactly once.
  perform public.rollup_and_prune_train_pings();

  select sample_count
    into v_first_count
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_first_count is distinct from 3 then
    raise exception 'First roll-up expected sample_count=3, got %.', v_first_count;
  end if;

  select last_processed_ping_id
    into v_cursor_after_first
  from public.train_ping_rollup_state
  where singleton is true;

  select lat, lon, coordinates_updated_at, last_seen
    into v_initial_lat, v_initial_lon,
         v_initial_coordinates_updated_at, v_initial_last_seen
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_initial_lat is distinct from 12.9020::double precision
     or v_initial_lon is distinct from 77.6020::double precision then
    raise exception 'Initial latest-coordinate selection expected (12.9020, 77.6020), got (%, %).',
      v_initial_lat, v_initial_lon;
  end if;

  if v_initial_coordinates_updated_at is null
     or v_initial_coordinates_updated_at is distinct from v_initial_last_seen then
    raise exception 'Initial coordinate timestamp should match the newest coordinate-bearing ping.';
  end if;

  -- No new rows have been inserted. A second run must not change either
  -- sample_count or the high-water mark.
  perform public.rollup_and_prune_train_pings();

  select sample_count
    into v_second_count
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  select last_processed_ping_id
    into v_cursor_after_second
  from public.train_ping_rollup_state
  where singleton is true;

  if v_second_count is distinct from v_first_count then
    raise exception 'Second roll-up changed sample_count: first %, second %.',
      v_first_count, v_second_count;
  end if;

  if v_cursor_after_second is distinct from v_cursor_after_first then
    raise exception 'Second roll-up advanced the cursor without new pings.';
  end if;

  -- Simulate a delayed/missed roll-up: this ping is already older than the
  -- 48-hour raw retention window but has an ID beyond the committed cursor.
  insert into public.train_pings (
    train_no, cid, lac, mnc, lat, lon, created_at
  )
  values (
    '99999', v_cid, v_lac, v_mnc, 12.9030, 77.6030,
    pg_catalog.now() - interval '72 hours'
  )
  returning id into v_unprocessed_ping_id;

  if v_unprocessed_ping_id <= v_cursor_after_second then
    raise exception 'Test fixture did not create a ping above the roll-up cursor.';
  end if;

  -- Cleanup must retain an old row while it is still above the cursor.
  perform public.cleanup_old_pings();

  if not exists (
    select 1 from public.train_pings where id = v_unprocessed_ping_id
  ) then
    raise exception '48-hour cleanup deleted an old ping that was not rolled up.';
  end if;

  select sample_count
    into v_count_after_old_ping_rollup
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_count_after_old_ping_rollup is distinct from 3 then
    raise exception 'Cleanup changed the tower aggregate before roll-up.';
  end if;

  select last_processed_ping_id
    into v_cursor_after_old_ping_rollup
  from public.train_ping_rollup_state
  where singleton is true;

  if v_cursor_after_old_ping_rollup is distinct from v_cursor_after_second then
    raise exception 'Cleanup unexpectedly advanced the roll-up cursor.';
  end if;

  -- The next roll-up must consume the retained old row exactly once.
  perform public.rollup_and_prune_train_pings();

  select sample_count
    into v_count_after_old_ping_rollup
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_count_after_old_ping_rollup is distinct from 4 then
    raise exception 'Delayed roll-up expected sample_count=4, got %.',
      v_count_after_old_ping_rollup;
  end if;

  select lat, lon, coordinates_updated_at, last_seen
    into v_after_lat, v_after_lon,
         v_after_coordinates_updated_at, v_after_last_seen
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_after_lat is distinct from v_initial_lat
     or v_after_lon is distinct from v_initial_lon then
    raise exception 'Delayed older ping regressed tower coordinates from (%, %) to (%, %).',
      v_initial_lat, v_initial_lon, v_after_lat, v_after_lon;
  end if;

  if v_after_coordinates_updated_at is distinct from v_initial_coordinates_updated_at then
    raise exception 'Delayed older ping regressed coordinates_updated_at.';
  end if;

  if v_after_last_seen is distinct from v_initial_last_seen then
    raise exception 'Delayed older ping regressed last_seen.';
  end if;

  select last_processed_ping_id
    into v_cursor_after_old_ping_rollup
  from public.train_ping_rollup_state
  where singleton is true;

  if v_cursor_after_old_ping_rollup < v_unprocessed_ping_id then
    raise exception 'Roll-up did not advance past the retained old ping.';
  end if;

  -- Once its ID is covered by the cursor, the old ping is safe to prune.
  perform public.cleanup_old_pings();

  if exists (
    select 1 from public.train_pings where id = v_unprocessed_ping_id
  ) then
    raise exception 'Cleanup did not prune the old ping after successful roll-up.';
  end if;

  -- The client needs six hours of raw coordinates for live position reads.
  select pg_catalog.count(*)::integer
    into v_recent_ping_count
  from public.train_pings
  where cid = v_cid
    and lac = v_lac
    and mnc = v_mnc
    and created_at > pg_catalog.now() - interval '6 hours';

  if v_recent_ping_count <> 3 then
    raise exception 'Roll-up did not preserve the newest six-hour ping rows.';
  end if;
end;
$rollup_idempotency_test$;

rollback;
