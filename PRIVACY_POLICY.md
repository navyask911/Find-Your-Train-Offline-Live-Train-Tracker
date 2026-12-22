# Privacy Policy — Find Your Train

**Effective date:** 21 December 2026

Find Your Train is a privately maintained Indian Railways companion app. The app is designed for offline operation and separates personal journey information from optional community contributions.

> **Privately maintained app; not affiliated with Indian Railways or IRCTC**

## 1. Personal PNR and search data

Saved PNRs, labels, journey details, pinned state, recent searches, and active live-train selections are stored in the app's local Room database, `user_data.db`, on the Android device.

- The `saved_pnrs` and `saved_live_trains` tables remain 100% local to the app's on-device database. A train search is added to the active list when its Live Tracker screen opens; the rider can mark it complete or remove it.
- The active-train list and its timestamps are not part of any Supabase/community request. The community client handles only separately opted-in live pings and user-submitted manual/platform reports.
- The app's Supabase/community client has no PNR input, PNR serialization, or PNR upload operation. The client receives only the build-time project URL and publishable API key; those configuration values do not grant it access to the local PNR database.
- PNR values are not written to application logs by the PNR storage and community-sync code paths.
- Public timetable and cell-tower database updates replace only `timetable.db` and `towers.db`; they never replace or upload `user_data.db`.
- Android application backup is disabled for this app so the operating system does not include the app database in Android Auto Backup.

When a user taps the saved-PNR enquiry action, the app copies the local 10-digit PNR to the Android clipboard and launches the official Indian Railways PNR enquiry URL with an ACTION_VIEW intent in the external browser. The PNR is not appended to the URL. The user pastes it into the external form, completes any captcha, and submits manually. The app does not embed the page in a WebView or iframe, inspect or scrape its HTML, or automate form submission. The external service is governed by its own privacy terms.

## 2. Offline cell-tower lookup

Live tracking reads cellular identifiers made available by Android and looks them up in the local `towers.db` database. The matching operation runs on the device and does not require GPS coordinates, a network geolocation lookup, or a remote cell-tower API.

The app may use the matched route segment and recent cell handovers to estimate train progress. Cell identifiers are not written to the personal PNR database.

## 3. Optional community contributions

Community sharing is separate from offline tracking and is **strictly opt-in**. The live status sharing option is off by default. A user must enable the “I am on this train” sharing control before cell pings are sent.

When enabled, an opt-in cell ping contains:
- train number;
- cell ID (CID);
- location/tracking area code (LAC/TAC); and
- mobile network code (MNC), when available.

The app does not include PNRs or GPS coordinates in these pings. The community client uses a Supabase publishable key in the `apikey` header; it does not send that key as a bearer JWT. Manual Arrived/Departed reports and platform confirmations are user-triggered community actions and may be sent to the configured Supabase project. Platform submissions may include an anonymous, daily-scoped reporter hash for duplicate/consensus handling.

Community records are intended to be aggregated and time-limited by the backend schema. Users can leave live sharing off and continue using offline search and local cell matching.

## 4. Network access

Network access may be used for:
- downloading public timetable and cell-tower database updates;
- launching the official PNR enquiry URL in the external browser after a user-initiated PNR check (the app does not proxy or embed the page);
- sending explicitly opted-in live pings or user-triggered station/platform reports; and
- ordinary web preview hosting.

Database update requests concern the public timetable and tower databases only. The updater does not upload local personal databases.

## 5. Data sale, advertising, and analytics

We do not sell personal data. The Android project currently contains an ad-slot placeholder; the Google Mobile Ads SDK is not included in the current app build. The repository does not configure a third-party analytics SDK.

## 6. Retention and user controls

Users can remove saved PNR entries and clear recent searches from within the app. The app locally archives older journey entries according to its documented 48-hour journey window. Community data retention is controlled by the configured backend policies and database cleanup jobs.

Uninstalling the app removes its app-private local database unless the user separately exported or copied data using Android developer tools.

## 7. Children's privacy

The app is a general travel utility and is not directed to children. Do not use community reporting features unless you understand and consent to the data described in this policy.

## 8. Security

Personal database files are stored in the application's private sandbox. The app disables Android backup, uses HTTPS for network endpoints, and keeps personal PNR information separate from the community-sync payloads. No mobile application can guarantee absolute security on a compromised or rooted device.

## 9. Changes to this policy

This policy may be updated when the app's features, data flows, or legal obligations change. The effective date above will be revised when a material update is published.

## 10. Grievance and compliance contact

**Grievance & Compliance Officer**  
**VibeSyncro Technologies Pvt Ltd**

Please use the developer contact channel displayed on the app's official store listing or the repository owner's public contact channel to submit a privacy request or grievance. No personal officer name is published in this policy.

---

**Reminder:** Privately maintained app; not affiliated with Indian Railways or IRCTC.
