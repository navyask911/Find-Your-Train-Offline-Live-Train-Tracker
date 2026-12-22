-- Find Your Train — Supabase Free Schema (Zero-Cost Crowdsourcing Layer)
-- Privacy guarantee: ZERO PNR columns and ZERO user accounts.
-- Optional lat/lon are stored only with explicitly opted-in train_pings records;
-- no location is sent while Share live status is disabled.

create extension if not exists pgcrypto;

-- 1. Opt-in live pings ("I'm on this train" toggle only)
create table if not exists public.train_pings (
  id uuid primary key default gen_random_uuid(),
  train_no integer not null check (train_no > 0 and train_no < 100000),
  cid integer not null,
  lac integer not null,
  mnc integer,
  lat double precision,
  lon double precision,
  reported_at timestamptz not null default now(),
  constraint train_pings_lat_check check (lat is null or lat between -90 and 90),
  constraint train_pings_lon_check check (lon is null or lon between -180 and 180),
  constraint train_pings_coordinates_pair check ((lat is null) = (lon is null))
);

-- Idempotent migration for projects where train_pings already existed.
alter table public.train_pings add column if not exists lat double precision;
alter table public.train_pings add column if not exists lon double precision;
do $migration$
begin
  if not exists (
    select 1 from pg_constraint
    where conname = 'train_pings_lat_check'
      and conrelid = 'public.train_pings'::regclass
  ) then
    alter table public.train_pings add constraint train_pings_lat_check
      check (lat is null or lat between -90 and 90);
  end if;
  if not exists (
    select 1 from pg_constraint
    where conname = 'train_pings_lon_check'
      and conrelid = 'public.train_pings'::regclass
  ) then
    alter table public.train_pings add constraint train_pings_lon_check
      check (lon is null or lon between -180 and 180);
  end if;
  if not exists (
    select 1 from pg_constraint
    where conname = 'train_pings_coordinates_pair'
      and conrelid = 'public.train_pings'::regclass
  ) then
    alter table public.train_pings add constraint train_pings_coordinates_pair
      check ((lat is null) = (lon is null));
  end if;
end $migration$;

create index if not exists idx_train_pings_lookup
  on public.train_pings (train_no, reported_at desc);

-- 2. Manual station event reports ("Arrived" / "Departed")
create table if not exists public.manual_reports (
  id uuid primary key default gen_random_uuid(),
  train_no integer not null check (train_no > 0 and train_no < 100000),
  station_code text not null check (char_length(station_code) between 2 and 6),
  event_type text not null check (event_type in ('ARRIVED', 'DEPARTED')),
  reported_at timestamptz not null default now()
);

create index if not exists idx_manual_reports_lookup
  on public.manual_reports (train_no, reported_at desc);

-- 3. Raw platform reports (anti-spam queue; 3 matching reports promote to consensus)
create table if not exists public.platform_reports (
  id uuid primary key default gen_random_uuid(),
  train_no integer not null check (train_no > 0 and train_no < 100000),
  station_code text not null check (char_length(station_code) between 2 and 6),
  platform_no text not null check (char_length(platform_no) between 1 and 6),
  reporter_hash text not null, -- daily-salted client hash (no PII/device ID stored)
  reported_at timestamptz not null default now()
);

create index if not exists idx_platform_reports_lookup
  on public.platform_reports (train_no, station_code, platform_no, reported_at desc);

-- 4. Aggregated platform consensus table (green badge when verified <= 7 days ago)
create table if not exists public.platform_consensus (
  train_no integer not null,
  station_code text not null,
  platform_no text not null,
  source text not null check (source in ('OSM', 'USER_CONFIRMED', 'ESTIMATED')),
  confidence_count integer not null default 1,
  last_verified_at timestamptz not null default now(),
  primary key (train_no, station_code)
);

-- Enable Row-Level Security (RLS) on all tables
alter table public.train_pings enable row level security;
alter table public.manual_reports enable row level security;
alter table public.platform_reports enable row level security;
alter table public.platform_consensus enable row level security;

-- Public read policies (app fetches latest anonymized crowdsourced signals)
create policy "Public read recent train pings"
  on public.train_pings for select
  using (reported_at > now() - interval '6 hours');

create policy "Public read recent manual reports"
  on public.manual_reports for select
  using (reported_at > now() - interval '12 hours');

create policy "Public read platform consensus"
  on public.platform_consensus for select
  using (true);

-- Insert-only policies for anonymous opt-in contributions (no UPDATE/DELETE by clients)
create policy "Anon insert train ping"
  on public.train_pings for insert
  with check (true);

create policy "Anon insert manual report"
  on public.manual_reports for insert
  with check (true);

create policy "Anon insert platform report"
  on public.platform_reports for insert
  with check (true);

-- 5. RPC: Submit 1-tap platform confirmation with 3-report anti-spam consensus
create or replace function public.submit_platform_report(
  p_train_no integer,
  p_station_code text,
  p_platform_no text,
  p_reporter_hash text
)
returns jsonb
language plpgsql
security definer
as $$
declare
  v_code text := upper(trim(p_station_code));
  v_pf text := upper(trim(p_platform_no));
  v_existing public.platform_consensus%rowtype;
  v_match_count integer;
begin
  -- Insert raw report
  insert into public.platform_reports (train_no, station_code, platform_no, reporter_hash)
  values (p_train_no, v_code, v_pf, left(coalesce(p_reporter_hash, 'anon'), 64));

  select * into v_existing
  from public.platform_consensus
  where train_no = p_train_no and station_code = v_code;

  -- Confirming the currently displayed platform increments confidence immediately
  if found and v_existing.platform_no = v_pf then
    update public.platform_consensus
    set source = 'USER_CONFIRMED',
        confidence_count = v_existing.confidence_count + 1,
        last_verified_at = now()
    where train_no = p_train_no and station_code = v_code;
    return jsonb_build_object('promoted', true, 'platform_no', v_pf, 'count', v_existing.confidence_count + 1);
  end if;

  -- Changing to a different platform requires 3 distinct recent reports in 24h
  select count(distinct reporter_hash) into v_match_count
  from public.platform_reports
  where train_no = p_train_no
    and station_code = v_code
    and platform_no = v_pf
    and reported_at > now() - interval '24 hours';

  if v_match_count >= 3 then
    insert into public.platform_consensus (train_no, station_code, platform_no, source, confidence_count, last_verified_at)
    values (p_train_no, v_code, v_pf, 'USER_CONFIRMED', v_match_count, now())
    on conflict (train_no, station_code) do update
      set platform_no = excluded.platform_no,
          source = 'USER_CONFIRMED',
          confidence_count = excluded.confidence_count,
          last_verified_at = now();
    return jsonb_build_object('promoted', true, 'platform_no', v_pf, 'count', v_match_count);
  end if;

  return jsonb_build_object('promoted', false, 'platform_no', v_pf, 'count', v_match_count);
end;
$$;

grant execute on function public.submit_platform_report(integer, text, text, text) to anon, authenticated;


-- 6. Aggregate-only platform report read API.
-- Never return reporter_hash or expose the raw platform_reports table to clients.
create or replace function public.get_recent_platform_reports(
  p_train_no integer,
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
as $platform_report_aggregate$
  select
    pr.platform_no,
    pg_catalog.count(distinct pr.reporter_hash)::integer as report_count,
    pg_catalog.max(pr.reported_at) as last_reported_at
  from public.platform_reports as pr
  where pr.train_no = p_train_no
    and pr.station_code = pg_catalog.upper(pg_catalog.btrim(p_station_code))
    and pr.reported_at > pg_catalog.now() - interval '24 hours'
  group by pr.platform_no
  order by pr.platform_no;
$platform_report_aggregate$;

revoke all on function public.get_recent_platform_reports(integer, text) from public;
grant execute on function public.get_recent_platform_reports(integer, text) to anon, authenticated;

-- 7. Periodic cleanup helper (run via pg_cron or manual dashboard schedule to stay within free tier)
create or replace function public.cleanup_old_pings()
returns void
language sql
security definer
as $$
  delete from public.train_pings where reported_at < now() - interval '48 hours';
  delete from public.manual_reports where reported_at < now() - interval '48 hours';
  delete from public.platform_reports where reported_at < now() - interval '30 days';
$$;
