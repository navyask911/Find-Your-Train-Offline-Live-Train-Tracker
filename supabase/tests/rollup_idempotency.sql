-- Regression test for idempotent daily tower aggregation.
-- Run against a disposable/local database after applying supabase/schema.sql
-- or the upgrade migration. All test rows and cursor changes are rolled back.
--
-- Example:
--   psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f supabase/tests/rollup_idempotency.sql

begin;

do $train_ping_ingestion_acl_test$
declare
  v_column_name text;
begin
  if pg_catalog.has_function_privilege(
    'anon', 'public.submit_train_pings_batch(jsonb)', 'EXECUTE'
  ) then
    raise exception 'anon must not be able to execute submit_train_pings_batch(jsonb).';
  end if;

  if pg_catalog.has_function_privilege(
    'authenticated', 'public.submit_train_pings_batch(jsonb)', 'EXECUTE'
  ) then
    raise exception 'authenticated clients must not be able to execute submit_train_pings_batch(jsonb) directly.';
  end if;

  if not pg_catalog.has_function_privilege(
    'service_role', 'public.submit_train_pings_batch(jsonb)', 'EXECUTE'
  ) then
    raise exception 'service_role must be able to execute submit_train_pings_batch(jsonb) from the Edge Function.';
  end if;

  if pg_catalog.has_table_privilege('anon', 'public.train_pings', 'INSERT')
     or pg_catalog.has_table_privilege('authenticated', 'public.train_pings', 'INSERT') then
    raise exception 'Client roles must not have table-level INSERT privileges on train_pings.';
  end if;

  -- Column-level INSERT rights are independent of table-level rights.
  -- Check every column that the former anon grant exposed; checking both
  -- client roles also detects privileges inherited from PUBLIC.
  foreach v_column_name in array array['train_no', 'cid', 'lac', 'mnc', 'lat', 'lon']
  loop
    if pg_catalog.has_column_privilege(
      'anon', 'public.train_pings', v_column_name, 'INSERT'
    ) then
      raise exception 'anon retains column-level INSERT on public.train_pings.%', v_column_name;
    end if;

    if pg_catalog.has_column_privilege(
      'authenticated', 'public.train_pings', v_column_name, 'INSERT'
    ) then
      raise exception 'authenticated retains column-level INSERT on public.train_pings.%', v_column_name;
    end if;
  end loop;

  if exists (
    select 1
    from pg_catalog.pg_policies
    where schemaname = 'public'
      and tablename = 'train_pings'
      and policyname = 'train_pings_anon_insert'
  ) then
    raise exception 'The obsolete anon train_pings INSERT policy must be absent.';
  end if;
end;
$train_ping_ingestion_acl_test$;

do $rollup_idempotency_test$
declare
  v_cid bigint := 9223372036854770000;
  v_lac integer := 2147483000;
  v_mnc integer := 404;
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
  v_gps_missing_seen_at timestamptz;
  v_gps_missing_ping_id bigint;
  v_gps_missing_count integer;
  v_gps_missing_last_seen timestamptz;
  v_gps_missing_lat double precision;
  v_gps_missing_lon double precision;
  v_gps_missing_coordinates_updated_at timestamptz;
  v_batch_id uuid := pg_catalog.gen_random_uuid();
  v_batch_payload jsonb;
  v_invalid_batch_payload jsonb;
  v_batch_result jsonb;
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
    ('99999', v_cid, v_lac, v_mnc, 12.9000, 77.6000, pg_catalog.now() - interval '2 minutes'),
    ('99999', v_cid, v_lac, v_mnc, 12.9010, 77.6010, pg_catalog.now() - interval '1 minute'),
    ('99999', v_cid, v_lac, v_mnc, 12.9020, 77.6020, pg_catalog.now()),
    -- Deliberate GPS spike: the P50 estimate should remain near the three
    -- consistent positions rather than averaging this outlier into the tower.
    ('99999', v_cid, v_lac, v_mnc, 28.0000, 88.0000, pg_catalog.now() + interval '30 seconds');

  -- First run aggregates the three new pings exactly once.
  perform public.rollup_and_prune_train_pings();

  select sample_count
    into v_first_count
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_first_count is distinct from 4 then
    raise exception 'First roll-up expected sample_count=4, got %.', v_first_count;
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

  -- percentile_cont returns binary floating-point values; allow sub-micrometre
  -- representation noise while still requiring the component-wise median.
  if pg_catalog.abs(v_initial_lat - 12.9015::double precision) > 0.000001
     or pg_catalog.abs(v_initial_lon - 77.6015::double precision) > 0.000001 then
    raise exception 'Initial median-coordinate selection expected approximately (12.9015, 77.6015), outlier suppressed; got (%, %).',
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

  if v_count_after_old_ping_rollup is distinct from 4 then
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

  if v_count_after_old_ping_rollup is distinct from 5 then
    raise exception 'Delayed roll-up expected sample_count=5, got %.',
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

  -- A later ping without GPS must still advance sample_count and last_seen,
  -- while retaining the latest coordinate-bearing observation unchanged.
  v_gps_missing_seen_at := pg_catalog.date_trunc('milliseconds', v_initial_last_seen) + interval '1 second';
  insert into public.train_pings (
    train_no, cid, lac, mnc, lat, lon, created_at
  )
  values (
    '99999', v_cid, v_lac, v_mnc, null, null, v_gps_missing_seen_at
  )
  returning id into v_gps_missing_ping_id;

  perform public.rollup_and_prune_train_pings();

  select sample_count, last_seen, lat, lon, coordinates_updated_at
    into v_gps_missing_count, v_gps_missing_last_seen,
         v_gps_missing_lat, v_gps_missing_lon, v_gps_missing_coordinates_updated_at
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_gps_missing_count is distinct from 6 then
    raise exception 'GPS-missing ping should advance sample_count to 6, got %.', v_gps_missing_count;
  end if;
  if v_gps_missing_last_seen is distinct from v_gps_missing_seen_at
     or v_gps_missing_last_seen <= v_initial_last_seen then
    raise exception 'GPS-missing ping should advance last_seen without GPS, expected %, got %.',
      v_gps_missing_seen_at, v_gps_missing_last_seen;
  end if;
  if v_gps_missing_lat is distinct from v_initial_lat
     or v_gps_missing_lon is distinct from v_initial_lon then
    raise exception 'GPS-missing ping changed the existing tower coordinate pair.';
  end if;
  if v_gps_missing_coordinates_updated_at is distinct from v_initial_coordinates_updated_at then
    raise exception 'GPS-missing ping changed coordinates_updated_at.';
  end if;

  -- A compact group with no MNC must be rejected before any insert.
  v_invalid_batch_payload := pg_catalog.jsonb_build_object(
    'v', 1,
    'b', pg_catalog.gen_random_uuid()::text,
    'g', pg_catalog.jsonb_build_array(
      pg_catalog.jsonb_build_object(
        'n', '99999',
        'l', v_lac,
        't', pg_catalog.jsonb_build_array(
          (extract(epoch from (v_gps_missing_seen_at + interval '1 second')) * 1000)::bigint
        ),
        'c', pg_catalog.jsonb_build_array(v_cid),
        'p', pg_catalog.jsonb_build_array('null'::jsonb)
      )
    )
  );
  begin
    perform public.submit_train_pings_batch(v_invalid_batch_payload);
    raise exception 'Batch RPC accepted a group with no MNC.' using errcode = 'P0001';
  exception
    when sqlstate '22023' then
      null;
  end;

  -- Exercise the new batched RPC. It accepts GPS + GPS-missing rows, is
  -- idempotent by batch ID, and still enforces the table's non-null MNC.
  v_batch_payload := pg_catalog.jsonb_build_object(
    'v', 1,
    'b', v_batch_id::text,
    'g', pg_catalog.jsonb_build_array(
      pg_catalog.jsonb_build_object(
        'n', '99999',
        'm', v_mnc,
        'l', v_lac,
        't', pg_catalog.jsonb_build_array(
          (extract(epoch from (v_gps_missing_seen_at + interval '1 second')) * 1000)::bigint,
          (extract(epoch from (v_gps_missing_seen_at + interval '2 seconds')) * 1000)::bigint
        ),
        'c', pg_catalog.jsonb_build_array(v_cid, v_cid),
        'p', pg_catalog.jsonb_build_array(
          pg_catalog.jsonb_build_array(129040, 776040),
          'null'::jsonb
        )
      )
    )
  );

  v_batch_result := public.submit_train_pings_batch(v_batch_payload);
  if v_batch_result ->> 'duplicate' is distinct from 'false'
     or (v_batch_result ->> 'accepted')::integer is distinct from 2 then
    raise exception 'Batch RPC should accept exactly two rows, got %.', v_batch_result;
  end if;

  v_batch_result := public.submit_train_pings_batch(v_batch_payload);
  if v_batch_result ->> 'duplicate' is distinct from 'true'
     or (v_batch_result ->> 'accepted')::integer is distinct from 0 then
    raise exception 'Repeated batch ID should be idempotent, got %.', v_batch_result;
  end if;

  perform public.rollup_and_prune_train_pings();
  select sample_count, last_seen, lat, lon, coordinates_updated_at
    into v_gps_missing_count, v_gps_missing_last_seen,
         v_gps_missing_lat, v_gps_missing_lon, v_gps_missing_coordinates_updated_at
  from public.verified_towers
  where cid = v_cid and lac = v_lac and mnc = v_mnc;

  if v_gps_missing_count is distinct from 8 then
    raise exception 'Batched RPC should add exactly two observations, expected sample_count=8; got %.',
      v_gps_missing_count;
  end if;
  if v_gps_missing_last_seen is distinct from (v_gps_missing_seen_at + interval '2 seconds') then
    raise exception 'Batched GPS-missing ping did not advance last_seen to the newest event timestamp.';
  end if;
  if v_gps_missing_lat is distinct from 12.9020::double precision
     or v_gps_missing_lon is distinct from 77.6020::double precision then
    raise exception 'Median aggregation did not suppress the coordinate outlier.';
  end if;
  if v_gps_missing_coordinates_updated_at is distinct from (v_gps_missing_seen_at + interval '1 second') then
    raise exception 'Batch RPC coordinate-bearing event timestamp is incorrect.';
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

  if v_recent_ping_count <> 7 then
    raise exception 'Roll-up did not preserve the newest six-hour ping rows (expected seven, got %).', v_recent_ping_count;
  end if;
end;
$rollup_idempotency_test$;

rollback;
