-- Reconcile the existing hosted Find Your Train schema without dropping tables
-- or rewriting existing rows.
-- © 2026 VibeSyncro Technologies Pvt Ltd — All Rights Reserved
--
-- TARGET ONLY: iqkglamxzvjgjuntojgg
-- Apply only after SupaAgent/user approval. Do not run against another project.
-- This migration intentionally keeps live train_no TEXT and created_at columns.
-- It transitions the existing weekly roll-up job to daily before 48-hour cleanup.

begin;

do $preflight$
begin
  if to_regclass('public.train_pings') is null
     or to_regclass('public.manual_reports') is null
     or to_regclass('public.platform_reports') is null
     or to_regclass('public.verified_towers') is null then
    raise exception 'Live Find Your Train tables are missing; stop and inspect before reconciling.';
  end if;

  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'train_pings'
      and column_name = 'id' and data_type = 'bigint' and is_identity = 'YES'
  ) then
    raise exception 'train_pings.id is not the audited bigint identity column; stop and inspect.';
  end if;

  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'train_pings'
      and column_name = 'train_no' and data_type = 'text'
  ) or not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'train_pings'
      and column_name = 'created_at' and data_type = 'timestamp with time zone'
  ) then
    raise exception 'train_pings does not match the audited TEXT/created_at contract.';
  end if;

  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'train_pings'
      and column_name = 'mnc' and data_type = 'integer' and is_nullable = 'NO'
  ) then
    raise exception 'train_pings.mnc is not the audited NOT NULL integer column; stop and inspect.';
  end if;

  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'manual_reports'
      and column_name = 'train_no' and data_type = 'text'
  ) or not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'manual_reports'
      and column_name = 'status_note'
  ) or not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'manual_reports'
      and column_name = 'created_at' and data_type = 'timestamp with time zone'
  ) then
    raise exception 'manual_reports does not match the audited TEXT/status_note/created_at contract.';
  end if;

  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'platform_reports'
      and column_name = 'train_no' and data_type = 'text'
  ) or not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'platform_reports'
      and column_name = 'created_at' and data_type = 'timestamp with time zone'
  ) then
    raise exception 'platform_reports does not match the audited TEXT/created_at contract.';
  end if;

  if not exists (
    select 1 from information_schema.columns
    where table_schema = 'public' and table_name = 'verified_towers'
      and column_name = 'sample_count'
  ) then
    raise exception 'verified_towers is not the audited tower rollup table.';
  end if;

  if not exists (
    select 1 from pg_extension where extname = 'pg_cron'
  ) then
    raise exception 'pg_cron is not installed; stop and configure Cron separately.';
  end if;
end;
$preflight$;

-- Preserve the audited mnc integer NOT NULL invariant. Android fails closed when MNC is absent.
alter table public.train_pings
  add column if not exists lat double precision;
alter table public.train_pings
  add column if not exists lon double precision;

do $train_constraints$
begin
  if not exists (
    select 1 from pg_catalog.pg_constraint
    where conname = 'train_pings_lat_check'
      and conrelid = 'public.train_pings'::regclass
  ) then
    alter table public.train_pings
      add constraint train_pings_lat_check
      check (lat is null or lat between -90 and 90) not valid;
  end if;
  if not exists (
    select 1 from pg_catalog.pg_constraint
    where conname = 'train_pings_lon_check'
      and conrelid = 'public.train_pings'::regclass
  ) then
    alter table public.train_pings
      add constraint train_pings_lon_check
      check (lon is null or lon between -180 and 180) not valid;
  end if;
  if not exists (
    select 1 from pg_catalog.pg_constraint
    where conname = 'train_pings_coordinates_pair'
      and conrelid = 'public.train_pings'::regclass
  ) then
    alter table public.train_pings
      add constraint train_pings_coordinates_pair
      check ((lat is null) = (lon is null)) not valid;
  end if;
end;
$train_constraints$;

-- Add the reporter token column for RPC-only raw report writes. It remains
-- nullable for legacy rows; every new RPC insertion requires a 64-char token.
alter table public.platform_reports
  add column if not exists reporter_hash text;

-- platform_consensus does not exist in the audited hosted schema.
create table if not exists public.platform_consensus (
  train_no text not null,
  station_code text not null,
  platform_no text not null,
  source text not null check (source in ('OSM', 'USER_CONFIRMED', 'ESTIMATED')),
  confidence_count integer not null default 1 check (confidence_count >= 1),
  last_verified_at timestamptz not null default pg_catalog.now(),
  primary key (train_no, station_code)
);

-- Internal cursor only: no client grants or API policies are provided.
create table if not exists public.train_ping_rollup_state (
  singleton boolean primary key default true check (singleton is true),
  last_processed_ping_id bigint not null default 0 check (last_processed_ping_id >= 0),
  updated_at timestamptz not null default pg_catalog.now()
);

insert into public.train_ping_rollup_state (singleton, last_processed_ping_id)
values (true, 0)
on conflict (singleton) do nothing;

-- Private 30-day receipt ledger makes retrying the same gzip batch idempotent.
create table if not exists public.train_ping_batch_receipts (
  batch_id uuid primary key,
  row_count integer not null default 0 check (row_count between 0 and 100),
  received_at timestamptz not null default pg_catalog.now()
);
create index if not exists idx_train_ping_batch_receipts_received_at
  on public.train_ping_batch_receipts (received_at);
alter table public.train_ping_batch_receipts enable row level security;
revoke all privileges on table public.train_ping_batch_receipts from public, anon, authenticated;

-- Coordinates are the latest coordinate-bearing observation, not a
-- per-rollup-batch average. Keep the observation timestamp separately from
-- last_seen (which includes pings that have no GPS coordinates).
alter table public.verified_towers
  add column if not exists coordinates_updated_at timestamptz;

-- Older versions did not retain a coordinate-specific timestamp. Seeding it
-- from last_seen is conservative: an older delayed ping cannot replace an
-- existing coordinate whose precise source timestamp is not recoverable.
update public.verified_towers
set coordinates_updated_at = last_seen
where coordinates_updated_at is null
  and lat is not null
  and lon is not null;

comment on column public.verified_towers.coordinates_updated_at is
  'created_at of the latest coordinate-bearing train ping applied to lat/lon; distinct from last_seen, which includes pings without GPS.';

alter table public.train_ping_rollup_state enable row level security;
revoke all privileges on table public.train_ping_rollup_state from public, anon, authenticated;

-- Pending user corrections are private to moderators and write-only for anon.
create table if not exists public.community_train_submissions (
  id uuid primary key default gen_random_uuid(),
  searched_train_no integer not null
    check (searched_train_no > 0 and searched_train_no < 100000),
  proposed_train_no integer
    check (proposed_train_no is null or (proposed_train_no > 0 and proposed_train_no < 100000)),
  official_train_name text not null
    check (char_length(btrim(official_train_name)) between 1 and 160),
  origin_station_name text not null
    check (char_length(btrim(origin_station_name)) between 1 and 120),
  origin_station_code text
    check (origin_station_code is null or origin_station_code ~ '^[A-Z0-9]{2,6}$'),
  destination_station_name text not null
    check (char_length(btrim(destination_station_name)) between 1 and 120),
  destination_station_code text
    check (destination_station_code is null or destination_station_code ~ '^[A-Z0-9]{2,6}$'),
  route_stops jsonb not null
    check (
      case
        when jsonb_typeof(route_stops) = 'array'
        then jsonb_array_length(route_stops) between 2 and 200
             and pg_column_size(route_stops) <= 65536
        else false
      end
    ),
  source_attested boolean not null default false check (source_attested is true),
  moderation_status text not null default 'pending'
    check (moderation_status in ('pending', 'approved', 'rejected', 'duplicate')),
  submitted_at timestamptz not null default pg_catalog.now(),
  reviewed_at timestamptz,
  moderation_note text
);

create index if not exists idx_train_pings_lookup
  on public.train_pings (train_no, created_at desc);
create index if not exists idx_manual_reports_lookup
  on public.manual_reports (train_no, created_at desc);
create index if not exists idx_platform_reports_lookup
  on public.platform_reports (train_no, station_code, platform_no, created_at desc);
create index if not exists idx_platform_reports_reporter_day
  on public.platform_reports (train_no, station_code, reporter_hash, created_at desc)
  where reporter_hash is not null;
create index if not exists idx_community_train_submissions_pending
  on public.community_train_submissions (submitted_at desc)
  where moderation_status = 'pending';

-- Replace all existing app-facing policies on these tables with the narrow
-- intended policy set. In particular, platform_reports receives no client
-- SELECT or INSERT policy.
do $drop_policies$
declare
  item record;
begin
  for item in
    select schemaname, tablename, policyname
    from pg_catalog.pg_policies
    where schemaname = 'public'
      and tablename in (
        'train_pings',
        'manual_reports',
        'platform_reports',
        'platform_consensus',
        'community_train_submissions',
        'verified_towers',
        'train_ping_rollup_state'
      )
  loop
    execute pg_catalog.format(
      'drop policy if exists %I on %I.%I',
      item.policyname, item.schemaname, item.tablename
    );
  end loop;
end;
$drop_policies$;

alter table public.train_pings enable row level security;
alter table public.manual_reports enable row level security;
alter table public.platform_reports enable row level security;
alter table public.platform_consensus enable row level security;
alter table public.community_train_submissions enable row level security;
alter table public.verified_towers enable row level security;

drop policy if exists train_pings_anon_insert on public.train_pings;

create policy train_pings_anon_recent_position_read
  on public.train_pings for select to anon
  using (
    created_at > pg_catalog.now() - interval '6 hours'
    and lat is not null
    and lon is not null
  );

create policy manual_reports_anon_insert
  on public.manual_reports for insert to anon
  with check (
    train_no ~ '^[0-9]{1,5}$'
    and status_note in ('ARRIVED', 'DEPARTED')
  );

create policy platform_consensus_anon_read
  on public.platform_consensus for select to anon
  using (true);

create policy community_train_submissions_anon_insert_pending
  on public.community_train_submissions
  for insert to anon
  with check (moderation_status = 'pending' and source_attested is true);

-- The reset loop removes every legacy verified_towers policy, including the
-- prior "Allow anon read verified_towers" policy. Recreate exactly one.
create policy verified_towers_anon_read
  on public.verified_towers for select to anon
  using (true);

grant usage on schema public to anon, authenticated;

revoke all privileges on table public.train_pings from public, anon, authenticated;
-- Column-level INSERT grants survive table-level REVOKE ALL, so revoke
-- them explicitly from every client-facing role and PUBLIC.
revoke insert (train_no, cid, lac, mnc, lat, lon)
  on table public.train_pings from public, anon, authenticated;
revoke all privileges on table public.manual_reports from public, anon, authenticated;
revoke all privileges on table public.platform_reports from public, anon, authenticated;
revoke all privileges on table public.platform_consensus from public, anon, authenticated;
revoke all privileges on table public.verified_towers from public, anon, authenticated;
revoke all privileges on table public.community_train_submissions from public, anon, authenticated;

grant select (train_no, lat, lon, created_at)
  on public.train_pings to anon;
grant insert (train_no, station_code, status_note)
  on public.manual_reports to anon;
-- Intentionally no direct grants on platform_reports.
grant select (train_no, station_code, platform_no, source, confidence_count, last_verified_at)
  on public.platform_consensus to anon;
grant select (cid, lac, mnc, lat, lon, sample_count, last_seen)
  on public.verified_towers to anon;
grant insert (
  searched_train_no, proposed_train_no, official_train_name,
  origin_station_name, origin_station_code,
  destination_station_name, destination_station_code,
  route_stops, source_attested
)
  on public.community_train_submissions to anon;

-- SECURITY DEFINER functions use an empty search_path and fully qualified relations.
create or replace function public.submit_platform_report(
  p_train_no text, p_station_code text, p_platform_no text, p_reporter_hash text
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $submit_platform_report$
declare
  v_train_no text := p_train_no;
  v_station_code text := pg_catalog.upper(pg_catalog.btrim(p_station_code));
  v_platform_no text := pg_catalog.upper(pg_catalog.btrim(p_platform_no));
  v_inserted integer := 0;
  v_day_start timestamptz;
  v_already_reported boolean := false;
  v_existing_platform text;
  v_existing_count integer;
  v_match_count integer := 0;
begin
  if v_train_no is null or v_train_no !~ '^[0-9]{1,5}$' then
    raise exception 'Invalid train number' using errcode = '22023';
  end if;
  if v_station_code !~ '^[A-Z0-9]{2,6}$' then
    raise exception 'Invalid station code' using errcode = '22023';
  end if;
  if v_platform_no !~ '^[A-Z0-9-]{1,6}$' then
    raise exception 'Invalid platform number' using errcode = '22023';
  end if;
  if p_reporter_hash is null or p_reporter_hash !~ '^[A-Fa-f0-9]{64}$' then
    raise exception 'Invalid daily reporter token' using errcode = '22023';
  end if;

  perform pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended(v_train_no || ':' || v_station_code, 0)
  );

  v_day_start :=
    pg_catalog.date_trunc('day', pg_catalog.now() at time zone 'UTC') at time zone 'UTC';

  select exists (
    select 1 from public.platform_reports as prior
    where prior.train_no = v_train_no
      and prior.station_code = v_station_code
      and prior.reporter_hash = p_reporter_hash
      and prior.created_at >= v_day_start
      and prior.created_at < v_day_start + interval '1 day'
  )
  into v_already_reported;

  if not v_already_reported then
    insert into public.platform_reports (train_no, station_code, platform_no, reporter_hash)
    values (v_train_no, v_station_code, v_platform_no, p_reporter_hash);
    v_inserted := 1;
  end if;

  select pc.platform_no, pc.confidence_count
    into v_existing_platform, v_existing_count
  from public.platform_consensus as pc
  where pc.train_no = v_train_no and pc.station_code = v_station_code
  for update;

  if found and v_existing_platform = v_platform_no then
    if v_inserted > 0 then
      update public.platform_consensus
      set source = 'USER_CONFIRMED',
          confidence_count = v_existing_count + 1,
          last_verified_at = pg_catalog.now()
      where train_no = v_train_no and station_code = v_station_code;
      v_existing_count := v_existing_count + 1;
    end if;
    return pg_catalog.jsonb_build_object(
      'promoted', true, 'platform_no', v_platform_no, 'count', v_existing_count
    );
  end if;

  select pg_catalog.count(distinct pr.reporter_hash)::integer
    into v_match_count
  from public.platform_reports as pr
  where pr.train_no = v_train_no
    and pr.station_code = v_station_code
    and pr.platform_no = v_platform_no
    and pr.created_at > pg_catalog.now() - interval '24 hours';

  if v_inserted > 0 and v_match_count >= 3 then
    insert into public.platform_consensus (
      train_no, station_code, platform_no, source, confidence_count, last_verified_at
    )
    values (
      v_train_no, v_station_code, v_platform_no, 'USER_CONFIRMED', v_match_count, pg_catalog.now()
    )
    on conflict (train_no, station_code) do update
      set platform_no = excluded.platform_no,
          source = 'USER_CONFIRMED',
          confidence_count = excluded.confidence_count,
          last_verified_at = pg_catalog.now();
    return pg_catalog.jsonb_build_object(
      'promoted', true, 'platform_no', v_platform_no, 'count', v_match_count
    );
  end if;

  return pg_catalog.jsonb_build_object(
    'promoted', false, 'platform_no', coalesce(v_existing_platform, v_platform_no),
    'count', v_match_count
  );
end;
$submit_platform_report$;

create or replace function public.get_recent_platform_reports(
  p_train_no text,
  p_station_code text
)
returns table (
  platform_no text,
  report_count integer,
  last_reported_at timestamptz
)
language sql
stable
security definer
set search_path = ''
as $get_recent_platform_reports$
  select
    pr.platform_no,
    pg_catalog.count(distinct pr.reporter_hash)::integer as report_count,
    pg_catalog.max(pr.created_at) as last_reported_at
  from public.platform_reports as pr
  where pr.train_no = p_train_no
    and pr.station_code = pg_catalog.upper(pg_catalog.btrim(p_station_code))
    and pr.created_at > pg_catalog.now() - interval '24 hours'
  group by pr.platform_no
  order by pr.platform_no;
$get_recent_platform_reports$;

create or replace function public.submit_train_pings_batch(p_payload jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $submit_train_pings_batch$
declare
  v_batch_id_text text;
  v_batch_id uuid;
  v_groups jsonb;
  v_group jsonb;
  v_train_no text;
  v_mnc integer;
  v_lac integer;
  v_times jsonb;
  v_cids jsonb;
  v_positions jsonb;
  v_index integer;
  v_group_rows integer;
  v_total_rows integer := 0;
  v_inserted_rows integer := 0;
  v_time_value jsonb;
  v_cid_value jsonb;
  v_position jsonb;
  v_time_ms bigint;
  v_cid bigint;
  v_first_coordinate bigint;
  v_second_coordinate bigint;
  v_lat_e4 bigint;
  v_lon_e4 bigint;
  v_previous_lat_e4 bigint;
  v_previous_lon_e4 bigint;
  v_lat double precision;
  v_lon double precision;
begin
  if p_payload is null or pg_catalog.jsonb_typeof(p_payload) is distinct from 'object'
     or p_payload ->> 'v' is distinct from '1' then
    raise exception 'Invalid train-ping batch envelope' using errcode = '22023';
  end if;
  v_batch_id_text := p_payload ->> 'b';
  if v_batch_id_text is null or v_batch_id_text !~
    '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$' then
    raise exception 'Invalid train-ping batch identifier' using errcode = '22023';
  end if;
  v_batch_id := v_batch_id_text::uuid;
  v_groups := p_payload -> 'g';
  if pg_catalog.jsonb_typeof(v_groups) is distinct from 'array' then
    raise exception 'Train-ping groups must be a JSON array' using errcode = '22023';
  end if;
  if pg_catalog.jsonb_array_length(v_groups) not between 1 and 100 then
    raise exception 'Train-ping batch groups must contain 1..100 entries' using errcode = '22023';
  end if;
  perform pg_catalog.pg_advisory_xact_lock(
    pg_catalog.hashtextextended('fytt:train-ping-batch:' || v_batch_id::text, 0)
  );
  insert into public.train_ping_batch_receipts (batch_id, row_count, received_at)
  values (v_batch_id, 0, pg_catalog.now())
  on conflict (batch_id) do nothing;
  if not found then
    return pg_catalog.jsonb_build_object(
      'batch_id', v_batch_id, 'duplicate', true, 'accepted', 0
    );
  end if;
  for v_group in
    select element.value from pg_catalog.jsonb_array_elements(v_groups) as element(value)
  loop
    if pg_catalog.jsonb_typeof(v_group) is distinct from 'object' then
      raise exception 'Invalid compact train-ping group' using errcode = '22023';
    end if;
    v_train_no := v_group ->> 'n';
    if v_train_no is null or v_train_no !~ '^[0-9]{1,5}$' then
      raise exception 'Invalid train number in batch' using errcode = '22023';
    end if;
    if coalesce(v_group ->> 'm', '') !~ '^[0-9]{1,3}$'
       or coalesce(v_group ->> 'l', '') !~ '^[0-9]{1,10}$' then
      raise exception 'Invalid MNC/LAC in batch' using errcode = '22023';
    end if;
    v_mnc := (v_group ->> 'm')::integer;
    v_lac := (v_group ->> 'l')::integer;
    if v_mnc not between 0 and 999 or v_lac not between 0 and 2147483647 then
      raise exception 'MNC/LAC out of range' using errcode = '22023';
    end if;
    v_times := v_group -> 't';
    v_cids := v_group -> 'c';
    v_positions := v_group -> 'p';
    if pg_catalog.jsonb_typeof(v_times) is distinct from 'array'
       or pg_catalog.jsonb_typeof(v_cids) is distinct from 'array'
       or pg_catalog.jsonb_typeof(v_positions) is distinct from 'array' then
      raise exception 'Batch t/c/p fields must be arrays' using errcode = '22023';
    end if;
    v_group_rows := pg_catalog.jsonb_array_length(v_times);
    if v_group_rows < 1
       or v_group_rows <> pg_catalog.jsonb_array_length(v_cids)
       or v_group_rows <> pg_catalog.jsonb_array_length(v_positions) then
      raise exception 'Batch arrays have inconsistent lengths' using errcode = '22023';
    end if;
    v_total_rows := v_total_rows + v_group_rows;
    if v_total_rows > 100 then
      raise exception 'Train-ping batch exceeds the 100-row cap' using errcode = '22023';
    end if;
    v_previous_lat_e4 := null;
    v_previous_lon_e4 := null;
    for v_index in 0..(v_group_rows - 1) loop
      v_time_value := v_times -> v_index;
      v_cid_value := v_cids -> v_index;
      if pg_catalog.jsonb_typeof(v_time_value) is distinct from 'number'
         or pg_catalog.jsonb_typeof(v_cid_value) is distinct from 'number' then
        raise exception 'Timestamp/CID values must be integers' using errcode = '22023';
      end if;
      if (v_time_value #>> '{}') !~ '^[0-9]{1,16}$'
         or (v_cid_value #>> '{}') !~ '^[0-9]{1,19}$' then
        raise exception 'Timestamp/CID values are out of range' using errcode = '22023';
      end if;
      v_time_ms := (v_time_value #>> '{}')::bigint;
      v_cid := (v_cid_value #>> '{}')::bigint;
      if v_time_ms not between 946684800000 and 4102444800000 or v_cid < 0 then
        raise exception 'Timestamp/CID values are outside accepted bounds' using errcode = '22023';
      end if;
      v_position := v_positions -> v_index;
      v_lat := null;
      v_lon := null;
      if pg_catalog.jsonb_typeof(v_position) = 'null' then
        v_previous_lat_e4 := null;
        v_previous_lon_e4 := null;
      else
        if pg_catalog.jsonb_typeof(v_position) is distinct from 'array' then
          raise exception 'Coordinate delta must be null or a two-integer array' using errcode = '22023';
        end if;
        if pg_catalog.jsonb_array_length(v_position) <> 2 then
          raise exception 'Coordinate delta must contain exactly two integers' using errcode = '22023';
        end if;
        if pg_catalog.jsonb_typeof(v_position -> 0) is distinct from 'number'
           or pg_catalog.jsonb_typeof(v_position -> 1) is distinct from 'number' then
          raise exception 'Coordinate delta values must be integers' using errcode = '22023';
        end if;
        if (v_position ->> 0) !~ '^-?[0-9]{1,12}$'
           or (v_position ->> 1) !~ '^-?[0-9]{1,12}$' then
          raise exception 'Coordinate delta is out of range' using errcode = '22023';
        end if;
        v_first_coordinate := (v_position ->> 0)::bigint;
        v_second_coordinate := (v_position ->> 1)::bigint;
        if v_previous_lat_e4 is null or v_previous_lon_e4 is null then
          v_lat_e4 := v_first_coordinate;
          v_lon_e4 := v_second_coordinate;
        else
          v_lat_e4 := v_previous_lat_e4 + v_first_coordinate;
          v_lon_e4 := v_previous_lon_e4 + v_second_coordinate;
        end if;
        if v_lat_e4 not between -900000 and 900000
           or v_lon_e4 not between -1800000 and 1800000 then
          raise exception 'Decoded coordinates are outside geographic ranges' using errcode = '22023';
        end if;
        v_lat := v_lat_e4::double precision / 10000.0;
        v_lon := v_lon_e4::double precision / 10000.0;
        v_previous_lat_e4 := v_lat_e4;
        v_previous_lon_e4 := v_lon_e4;
      end if;
      insert into public.train_pings (train_no, cid, lac, mnc, lat, lon, created_at)
      values (v_train_no, v_cid, v_lac, v_mnc, v_lat, v_lon,
        pg_catalog.to_timestamp(v_time_ms::double precision / 1000.0));
      v_inserted_rows := v_inserted_rows + 1;
    end loop;
  end loop;
  update public.train_ping_batch_receipts
  set row_count = v_inserted_rows, received_at = pg_catalog.now()
  where batch_id = v_batch_id;
  return pg_catalog.jsonb_build_object(
    'batch_id', v_batch_id, 'duplicate', false, 'accepted', v_inserted_rows
  );
end;
$submit_train_pings_batch$;

create or replace function public.cleanup_old_pings()
returns void
language plpgsql
security definer
set search_path = ''
as $cleanup_old_pings$
declare
  v_last_processed_ping_id bigint;
begin
  -- Only raw pings already covered by the committed roll-up cursor are safe
  -- to delete. Keep old rows above the cursor so a delayed/missed roll-up can
  -- still aggregate them later. A missing state row fails closed for pings.
  select state.last_processed_ping_id
    into v_last_processed_ping_id
  from public.train_ping_rollup_state as state
  where state.singleton is true;

  delete from public.train_pings as ping
  where ping.created_at < pg_catalog.now() - interval '48 hours'
    and v_last_processed_ping_id is not null
    and ping.id <= v_last_processed_ping_id;

  delete from public.manual_reports
  where created_at < pg_catalog.now() - interval '48 hours';

  delete from public.platform_reports
  where created_at < pg_catalog.now() - interval '30 days';

  delete from public.train_ping_batch_receipts
  where received_at < pg_catalog.now() - interval '30 days';
end;
$cleanup_old_pings$;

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

  -- Aggregate each identity once. Updating the tower table and advancing the
  -- cursor are one transaction, so retries cannot inflate sample_count.
  if v_max_ping_id > v_last_processed_ping_id then
    -- sample_count includes every accepted ping. Coordinates are instead
    -- the latest coordinate-bearing observation, selected by created_at then
    -- identity ID. This keeps optional GPS rows from affecting coordinates.
    with batch_counts as (
      select
        tp.cid,
        tp.lac,
        tp.mnc,
        pg_catalog.count(*)::integer as sample_count,
        pg_catalog.max(tp.created_at) as last_seen
      from public.train_pings as tp
      where tp.id > v_last_processed_ping_id
        and tp.id <= v_max_ping_id
      group by tp.cid, tp.lac, tp.mnc
    ),
    latest_coordinates as (
      select distinct on (tp.cid, tp.lac, tp.mnc)
        tp.cid,
        tp.lac,
        tp.mnc,
        tp.lat,
        tp.lon,
        tp.created_at as coordinates_updated_at
      from public.train_pings as tp
      where tp.id > v_last_processed_ping_id
        and tp.id <= v_max_ping_id
        and tp.lat is not null
        and tp.lon is not null
      order by tp.cid, tp.lac, tp.mnc, tp.created_at desc, tp.id desc
    )
    insert into public.verified_towers (
      cid, lac, mnc, lat, lon, sample_count, last_seen, coordinates_updated_at
    )
    select
      counts.cid,
      counts.lac,
      counts.mnc,
      coords.lat,
      coords.lon,
      counts.sample_count,
      counts.last_seen,
      coords.coordinates_updated_at
    from batch_counts as counts
    left join latest_coordinates as coords
      on coords.cid = counts.cid
     and coords.lac = counts.lac
     and coords.mnc = counts.mnc
    on conflict (cid, lac, mnc)
    do update set
      lat = case
        when excluded.coordinates_updated_at is not null
         and (
           public.verified_towers.coordinates_updated_at is null
           or excluded.coordinates_updated_at >= public.verified_towers.coordinates_updated_at
         )
          then excluded.lat
        else public.verified_towers.lat
      end,
      lon = case
        when excluded.coordinates_updated_at is not null
         and (
           public.verified_towers.coordinates_updated_at is null
           or excluded.coordinates_updated_at >= public.verified_towers.coordinates_updated_at
         )
          then excluded.lon
        else public.verified_towers.lon
      end,
      coordinates_updated_at = case
        when excluded.coordinates_updated_at is not null
         and (
           public.verified_towers.coordinates_updated_at is null
           or excluded.coordinates_updated_at >= public.verified_towers.coordinates_updated_at
         )
          then excluded.coordinates_updated_at
        else public.verified_towers.coordinates_updated_at
      end,
      sample_count = public.verified_towers.sample_count + excluded.sample_count,
      last_seen = greatest(public.verified_towers.last_seen, excluded.last_seen);

    update public.train_ping_rollup_state
    set last_processed_ping_id = v_max_ping_id,
        updated_at = pg_catalog.now()
    where singleton is true;
  end if;

  -- Keep the legacy 14-day emergency prune. The scheduled 48-hour cleanup
  -- normally removes rows sooner; recent rows are never deleted by roll-up.
  delete from public.train_pings
  where created_at < pg_catalog.now() - interval '14 days';
end;
$rollup_and_prune_train_pings$;

-- Only the trusted Edge Function may call the SECURITY DEFINER ingestion RPC.
-- PUBLIC, anon and authenticated are all denied direct RPC execution.
revoke all on function public.submit_train_pings_batch(jsonb)
  from public, anon, authenticated;
grant execute on function public.submit_train_pings_batch(jsonb)
  to service_role;

revoke all on function public.submit_platform_report(text, text, text, text)
  from public, anon, authenticated;
grant execute on function public.submit_platform_report(text, text, text, text)
  to anon;

revoke all on function public.get_recent_platform_reports(text, text)
  from public, anon, authenticated;
grant execute on function public.get_recent_platform_reports(text, text)
  to anon;

revoke all on function public.cleanup_old_pings()
  from public, anon, authenticated;

revoke all on function public.rollup_and_prune_train_pings()
  from public, anon, authenticated;

-- rls_auto_enable is a pre-existing event-trigger function in the audited
-- live project. A clean local schema may not have it; guard the ACL change
-- instead of making a fresh install fail on a missing function.
do $revoke_rls_auto_enable$
begin
  if pg_catalog.to_regprocedure('public.rls_auto_enable()') is not null then
    execute 'revoke all on function public.rls_auto_enable() from public, anon, authenticated';
  end if;
end;
$revoke_rls_auto_enable$;


-- Restrict the pre-existing event trigger's callable ACL without removing the
-- event trigger. Its DDL-triggered execution does not require a client grant.

-- The existing roll-up must run daily at 03:00 UTC before 48-hour cleanup at 03:15.
-- Change only the audited job definition; abort if it has drifted.
do $schedule_jobs$
declare
  v_rollup_count integer;
  v_rollup_job record;
  v_cleanup_count integer;
  v_cleanup_job record;
begin
  select pg_catalog.count(*)::integer into v_rollup_count
  from cron.job where jobname = 'weekly-rollup-train-pings';
  if v_rollup_count <> 1 then
    raise exception 'Expected exactly one weekly-rollup-train-pings job; found %. Inspect Cron manually.', v_rollup_count;
  end if;

  select jobid, schedule, command, active into v_rollup_job
  from cron.job where jobname = 'weekly-rollup-train-pings' limit 1;
  if v_rollup_job.command <> 'select public.rollup_and_prune_train_pings();'
     or v_rollup_job.active is not true then
    raise exception 'Existing weekly roll-up job has unexpected command/status; inspect Cron manually.';
  end if;

  if v_rollup_job.schedule = '0 3 * * 0' then
    perform cron.alter_job(v_rollup_job.jobid, '0 3 * * *');
  elsif v_rollup_job.schedule <> '0 3 * * *' then
    raise exception 'Existing roll-up schedule is unexpected (%); inspect Cron manually.', v_rollup_job.schedule;
  end if;

  select pg_catalog.count(*)::integer into v_cleanup_count
  from cron.job where jobname = 'fytt-cleanup-old-pings';
  if v_cleanup_count = 0 then
    perform cron.schedule(
      'fytt-cleanup-old-pings', '15 3 * * *',
      'select public.cleanup_old_pings();'
    );
  elsif v_cleanup_count = 1 then
    select schedule, command, active into v_cleanup_job
    from cron.job where jobname = 'fytt-cleanup-old-pings' limit 1;
    if v_cleanup_job.schedule <> '15 3 * * *'
       or v_cleanup_job.command <> 'select public.cleanup_old_pings();'
       or v_cleanup_job.active is not true then
      raise exception 'Cron job fytt-cleanup-old-pings exists with unexpected settings; inspect it manually.';
    end if;
  else
    raise exception 'Multiple fytt-cleanup-old-pings jobs exist; inspect Cron manually.';
  end if;
end;
$schedule_jobs$;

commit;
