# Find Your Train — Phase 7 Play Store Release & Compliance Checklist

## 1. Mandatory Disclaimer (Store Listing + About Screen)
Display clearly in both the Google Play Console short/full description and in-app **Updates & About**:
> *"Privately maintained app; not affiliated with Indian Railways or IRCTC."*

## 2. Open Data Attributions
- **OpenCelliD** (CC BY-SA 4.0) — initial `MCC 404 / 405` cell-tower corridor dataset.
- **OpenStreetMap / Humanitarian OpenStreetMap Team (HOT) via HDX** (ODbL) — railway polylines, stations, and `railway=platform` tags.

## 3. Google Play Data Safety Declarations

| Data Type | Collected? | Shared? | Notes |
| :--- | :--- | :--- | :--- |
| **Saved PNRs (`user_data.db`)** | **No** | **No** | Stored 100% locally on-device; never transmitted or logged. |
| **Recent Searches (`user_data.db`)** | **No** | **No** | Stored 100% locally on-device. |
| **Approximate/Precise Location** | **No** (on-device only) | **No** | Required by Android to read `CellInfo` / Cell IDs offline. No GPS traces uploaded. |
| **Anonymized Cell Ping (`CID`, `LAC`, `train_no`)** | Optional (opt-in) | Public anonymized status | Only sent when user explicitly enables *"I'm on this train"*. Auto-deleted after 48h. |
| **Crash Logs / Analytics** | No | No | Zero third-party analytics SDKs in MVP. |
| **AdMob Device ID** | Yes (Free tier only) | Google AdMob | Removed when user activates the Pro Ad-Free pass (`₹99–₹299/yr`). |

## 4. Background Location Permission Review (`ACCESS_BACKGROUND_LOCATION`)
- [ ] Show prominent **in-app disclosure** explaining why location is needed (to read offline Cell IDs for uninterrupted train tracking and Destination Alarms).
- [ ] Record a 30–60s **unlisted demo video** showing:
  1. Prominent disclosure dialog.
  2. Tapping **Start Live** on `12609` or `06519`.
  3. Ongoing foreground service notification (`FOREGROUND_SERVICE_LOCATION`).
  4. High-priority Destination Alarm firing while screen is locked.
- [ ] Confirm `AndroidManifest.xml` keeps `android:usesCleartextTraffic="false"`.

## 5. Monetization & UX Policy
- [ ] Add `com.google.android.gms:play-services-ads` and replace `AdMobConfig.PROD_BANNER_AD_UNIT_ID` with your real unit ID before production upload.
- [ ] Keep banners strictly on **Search** and **Schedule** views (`AdMobConfig.shouldShowBanner`). **Never** show ads during active Destination Alarms or inside `PnrWebViewActivity`.
- [ ] Wire Google Play Billing (`fyt_pro_annual_pass`, ₹99–₹299/yr) to `ProPassManager.setProActive(true)`.

## 6. Release Build Verification
- [ ] Populate `DatabaseUpdater.DEFAULT_MANIFEST_URL` (GitHub Pages `manifest.json`).
- [ ] Populate `SupabaseSyncClient.DEFAULT_SUPABASE_URL` and `DEFAULT_SUPABASE_ANON_KEY` (after running `supabase/schema.sql`).
- [ ] Confirm `android/app/src/main/assets/timetable.db` and `towers.db` are bundled and up to date.
- [ ] Run `./gradlew test assembleRelease` in Android Studio and verify ProGuard keep rules.
