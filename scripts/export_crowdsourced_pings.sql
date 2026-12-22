-- Export opt-in, anonymized train pings from the Supabase SQL Editor.
-- Use the SQL Editor's Download CSV action and save the result as:
--   data/train_pings.csv
--
-- Run this at least daily if cleanup_old_pings() is scheduled: that helper
-- removes train_pings older than 48 hours. The database builder deduplicates
-- repeated exports by (cell, train segment, timestamp minute).
--
-- The app submits only train_no, cid, lac, optional mnc, and reported_at.
-- Rows with a NULL mnc are omitted because the Android towers.db key requires
-- the complete (cid, lac, mnc) tuple.

select
    train_no,
    cid,
    lac,
    mnc,
    reported_at
from public.train_pings
where mnc is not null
order by reported_at asc;
