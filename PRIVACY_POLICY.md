# 🔒 Privacy Policy — Find Your Train

**Last updated:** 22 December 2026

> **Proprietary notice:** © 2026 VibeSyncro Technologies Pvt Ltd. All rights reserved. Find Your Train is a privately maintained app. Find Your Train is not affiliated with, endorsed by, or an official app of Indian Railways, IRCTC, CRIS, or NTES.

> **Indian Railways & NTES disclaimer:** All timetables, routes, station details, PNR handoffs, and estimated train locations are provided "as is" for informational convenience only. Users rely on railway data at their own sole risk. Always verify departures, platforms, delays, cancellations, and PNR status on official Indian Railways/NTES channels.

## 1. Scope

This policy describes the current Android release of Find Your Train. Personal journey records remain on the device. GPS and Cell-ID route matching is performed locally; only the limited live-status fields described below are transmitted when the rider explicitly opts in. Manual station and platform reports are separate, user-initiated submissions.

## 2. Data Storage Summary

| Data | Local On-Device (`user_data.db`) | Supabase (Optional) | External Browser |
|---|---|---|---|
| Saved PNRs | Stored in `saved_pnrs`. The local reminder scheduler also records WorkManager scheduling metadata. | **Not sent.** No current Android call site sends a PNR to Supabase; the helper methods do not accept PNR data. | The app copies the PNR digits to the Android clipboard and opens the fixed official enquiry page. The user pastes and submits the PNR. |
| Saved / active live trains | Train number and local journey-selection state are stored in `saved_live_trains`. | **Not sent.** Saved live-train records and their local history are never uploaded or remotely read. | Not opened or sent by this feature. |
| Recent searches | Stored in `recent_searches`; the list can be cleared in the app. | **Not sent.** Recent searches are never supplied to the Supabase helper. | Not opened or sent by this feature. |
| Crowdsourced live pings | No remote upload unless the rider explicitly enables **Share live status** for the current tracking session. | With consent, sends the selected train number and current CID/LAC/MNC; a recent GPS coordinate pair may also be included. Uploads are throttled. | Not used. |
| Manual station reports | The Arrived/Departed tap updates local tracking progress. | The explicit tap sends train number, station code and event type. It does not send a PNR or a GPS coordinate. | Not used. |
| Platform reports | The accepted platform consensus is stored in the local timetable database. | Platform taps submit train/station/platform plus a per-install, daily rotating SHA-256 pseudonym. Reads use `get_recent_platform_reports`, which returns only grouped counts and latest timestamps; it never returns `reporter_hash`. | Not used. |
| Offline timetable & tower databases | Stored in separate app-private `timetable.db` and `towers.db` files, not in `user_data.db`. | Not sent. | Not used. |
| PNR status lookup | The saved PNR remains in `saved_pnrs`; the app does not request or retrieve PNR status itself. | **No PNR data is sent.** | The user opens the official Indian Railways PNR page, pastes the copied number and submits it manually. |
| NTES links | Shortcut labels and destinations are part of the app UI; no personal journey data is required to open them. | Not sent. | NTES opens in the user's external browser. |

### Live-sharing consent

Live status sharing is **off by default** and is not enabled by the legacy `share_live_status_default` preference. The rider must explicitly accept the in-app disclosure for each tracking session. Turning the control off stops subsequent live-ping uploads. Platform confirmations and Arrived/Departed reports are separate, explicit actions in their respective controls. A random local salt used to derive daily platform-report hashes is stored in app-private SharedPreferences, outside `user_data.db`; no Android ID, IMEI, phone number, account, or raw device identifier is sent.

## 3. Remote Reports and Data We Do Not Send

This section describes remote collection and transmission. The app still stores saved PNRs, saved/active trains, recent searches and the local settings described above.

- Saved PNRs in `saved_pnrs`, saved/active trains in `saved_live_trains`, and recent searches in `recent_searches` remain in app-private on-device storage. They are never uploaded to Supabase.
- The app does not transmit a PNR string to Supabase or append a PNR to the official enquiry URL.
- The app can copy a saved PNR to the Android clipboard when the user taps **Copy** or requests the external enquiry handoff. For the handoff, the app opens the fixed official enquiry URL; the user then pastes and submits the PNR on the official railway website, which handles that submitted enquiry under its own terms.
- Only after the rider explicitly enables **Share live status** for the current tracking session, the app may send the selected train number and current cell identifiers (CID, LAC and MNC). A recent GPS latitude/longitude pair is included only when available and fresh. Uploads are throttled and stop when the control is switched off.
- Tapping **Arrived** or **Departed** sends the selected train number, station code and event type as a manual report. This does not send coordinates.
- Tapping a platform option submits the train number, station code and selected platform with a daily rotating SHA-256 pseudonym derived from a random per-install local salt. The salt is not transmitted. The aggregate read RPC returns platform counts and timestamps only; clients never query or receive `reporter_hash`.
- The current Android project does not include an analytics or Crashlytics SDK. PNR values are not sent to analytics or crash-reporting services by this app.
- Personal journey databases are not included in the public timetable/tower database update process.

## 4. On-Device Location and Tracking

When tracking is used and the relevant Android permissions are granted, the app can read cellular information made available by Android and use device GPS location. It matches cell identifiers against the local `towers.db` dataset and uses the offline timetable to estimate train progress when a fresh location fix or cell match is unavailable.

GPS and Cell-ID matching against local datasets are performed on the device. They are not uploaded unless the rider separately enables **Share live status** for that tracking session. When enabled, the app sends train number and current CID/LAC/MNC; a fresh GPS coordinate pair may be attached. Switching the control off stops subsequent uploads. A community position read is used only as an optional fallback and does not write local journey records to Supabase.

## 5. PNR and NTES Hyperlinking Policy

PNR and NTES handoffs use Android's external browser intent, `Intent.ACTION_VIEW`. The PNR handoff copies the supplied PNR digits to the clipboard and opens the fixed official PNR enquiry URL; it does not insert the PNR into that URL.

The app does not embed official railway pages in an in-app WebView or iframe, scrape their HTML, automate captcha entry, or automate form submission. Users complete the official enquiry themselves in the external browser. The Updates/NTES screen contains no banner, interstitial, rewarded or promotional advertising.

## 6. Permissions

The Android manifest declares the following permissions:

| Permission | Purpose in the app |
|---|---|
| `INTERNET` | Retrieves the public offline-database manifest and compressed database updates over HTTPS. PNR and NTES pages are opened separately by the external browser. |
| `ACCESS_COARSE_LOCATION` | Supports approximate location permission and Android cellular-information access used for on-device tracking. |
| `ACCESS_FINE_LOCATION` | Allows precise GPS location when granted; the fix is used for on-device train-position estimation. |
| `ACCESS_BACKGROUND_LOCATION` | Supports location tracking while an enabled tracking session continues when the app is not in the foreground. |
| `FOREGROUND_SERVICE` | Allows the tracking service to run as an Android foreground service. |
| `FOREGROUND_SERVICE_LOCATION` | Declares the foreground service as a location-type service on Android versions that require it. |
| `READ_PHONE_STATE` | Supports access to cellular information used for Cell-ID matching. The app does not use it to read call state or phone numbers. |
| `POST_NOTIFICATIONS` | Allows tracking/destination alerts and locally scheduled PNR departure reminders to be shown. |

Permissions are subject to Android version behaviour and user choice. Location-based functions may be unavailable when permissions are denied or device location services are disabled.

## 7. Data Retention and Deletion

- Saved PNR entries can be deleted individually using the **Delete** action or cleared through the PNR history control in Settings.
- Recent searches can be cleared from the Search screen.
- Saved live trains can be marked complete or removed.
- PNR journeys older than 48 hours appear in the local **Past Trips** view. This is a local archive view based on journey date, not a remote upload.
- PNR departure reminders are scheduled locally with WorkManager. The PNR is not uploaded as part of the reminder.
- Uninstalling the app removes its app-private databases and locally stored app data, subject to the device operating system's behaviour. Android Auto Backup is disabled in the manifest.

## 8. Security and Storage

Personal journey information is stored in the application's private storage using a standard Room/SQLite database named `user_data.db`. **This release does not implement SQLCipher or another app-level database encryption layer for that database.** The app keeps timetable and tower databases separate from personal records and disables Android Auto Backup through `android:allowBackup="false"`.

Database-update downloads use HTTPS and are checked against SHA-256 values from the release manifest before database replacement. No mobile application can guarantee absolute security on a rooted, compromised or otherwise insecure device.

## 9. Children's Privacy

Find Your Train is a general travel utility and is not specifically directed to children. Parents or guardians should supervise a child's use of device location permissions, clipboard features and external railway websites.

## 10. Changes to This Policy

This policy may be revised when the app, its data flows or applicable requirements change. The **Last updated** date at the top will be changed when a revised policy is published.

## 11. Contact

Grievance & Compliance Officer — VibeSyncro Technologies Pvt Ltd
