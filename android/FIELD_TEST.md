# Find Your Train — Phase 6 Real-World Field Test Guide

Use this checklist on a physical Android device to validate offline cell-tower tracking, handover smoothing, dead-reckoning fallback, and Destination Alarms before Play Store release.

## Recommended Test Corridors

1. **Local / MEMU Test (Urban Handover Density)**
   - **Train:** `06519` Bengaluru Cantt (`BNC`) → Bangarapet (`BWT`) MEMU
   - **Segments:** `BNC → KJM → WFD → BWT` (65.8 km)
   - **What to verify:** Frequent urban LTE tower transitions (Jio / Airtel / Vi), coach/platform hints, and fast `Arrived` / `Departed` taps.

2. **Express / Long-Distance Test (Rural Dead Zones)**
   - **Train:** `12609` Chennai – Mysuru SF Express or `16022` Kaveri Express
   - **Segments:** `SBC → KEN → RMGM → CPT → MYA → MYS` (138.8 km)
   - **What to verify:** Airplane mode / mobile data OFF tracking, dead-reckoning fallback after ≥3 min with no tower update, and 15 km / 20 min Destination Alarm firing reliably.

## Step-by-Step Verification Checklist

- [ ] **First Launch Offline:** Clear app storage, turn ON airplane mode (or disable mobile data), launch app. Confirm `assets/timetable.db` (54 stations, 24 trains) and `assets/towers.db` (574 towers) copy automatically without crashing.
- [ ] **Search & FTS5:** Search `bengalru` → `mysur`, `12609`, and `06519`. Verify instant results with zero network requests.
- [ ] **Permissions Disclosure:** Confirm prominent in-app explanation appears before requesting `ACCESS_FINE_LOCATION` and `ACCESS_BACKGROUND_LOCATION`.
- [ ] **Foreground Service Alive:** Start Live Tracking, lock the screen for 15 minutes, verify ongoing notification stays active under battery optimization (`Don't optimize` test & default `Optimized` test).
- [ ] **5-Cell Rolling Buffer:** Observe `X/5 cells buffered` fill up and direction transition from `indeterminate` → `forward` with `High` confidence after 4+ progressive handovers.
- [ ] **Dead-Reckoning Fallback:** Enter a low-coverage cut (or tunnel/screen off) for ≥4 minutes. Verify mode switches to `Dead-Reckoning` and distance continues incrementing smoothly at average segment speed.
- [ ] **Destination Alarm (No Data):** Set alarm to `15 km` before `MYS` (or `KJM` on MEMU). Confirm high-priority alarm notification plays sound and **displays zero ads**.
- [ ] **PNR Vault & WebView Autofill:** Add a 10-digit PNR, confirm `user_data.db` stores locally only, open `PnrWebViewActivity`, tap chip to verify only the 10-digit input populates (captcha stays manual), and verify Copy fallback.
- [ ] **3-Report Platform Consensus:** Report a different platform once (`1/3`), twice (`2/3`), and a third time (`3/3`). Verify badge stays grey (`~`) until 3 matching reports promote it to green (`✓`).
- [ ] **Delta Swap Integrity:** Trigger a test update pointing to a local HTTP `manifest.json` (`v202613`). Confirm `timetable.db` and `towers.db` swap cleanly while `saved_pnrs` remain intact.

## Post-Test Tuning Notes

- Record observed CID/LAC handovers missing from `towers.db` and increase `--max-dist-km` from `2.5` to `3.0` in `scripts/build_databases.py` if rural express lines drop too many pings.
- Tune `DEAD_RECKONING_GAP_MIN` (currently `3.0` min in `TelephonyTrackerService.kt`) based on measured tunnel/rural spacing.
- Capture a 30–60s screen recording showing background location tracking + persistent notification for Google Play Console review.
