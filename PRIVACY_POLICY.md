# 🔒 Privacy Policy — Find Your Train

**Last updated:** 22 December 2026

> **Proprietary notice:** © 2026 VibeSyncro Technologies Pvt Ltd. All rights reserved. Find Your Train is a privately maintained app. Find Your Train is not affiliated with, endorsed by, or an official app of Indian Railways, IRCTC, CRIS, or NTES.

> **Indian Railways & NTES disclaimer:** All timetables, routes, station details, PNR handoffs, and estimated train locations are provided "as is" for informational convenience only. Users rely on railway data at their own sole risk. Always verify departures, platforms, delays, cancellations, and PNR status on official Indian Railways/NTES channels.

## 1. Scope

This policy describes the current Android release of Find Your Train. The app is designed to keep personal journey information and train-location calculations on the device. This policy distinguishes the app's local processing from actions the user chooses to complete on an external website.

## 2. Data Storage Summary

| Data | Local On-Device (`user_data.db`) | Supabase (Optional) | External Browser |
|---|---|---|---|
| Saved PNRs | Stored in `saved_pnrs`. The local reminder scheduler also records WorkManager scheduling metadata. | **Not sent.** No current Android call site sends a PNR to Supabase; the helper methods do not accept PNR data. | The app copies the PNR digits to the Android clipboard and opens the fixed official enquiry page. The user pastes and submits the PNR. |
| Saved / active live trains | Train number and local journey-selection state are stored in `saved_live_trains`. | **Not sent in this release.** No active Android upload or remote-read call site is connected. | Not opened or sent by this feature. |
| Recent searches | Stored in `recent_searches`; the list can be cleared in the app. | **Not sent.** Recent searches are not supplied to the Supabase helper. | Not opened or sent by this feature. |
| Crowdsourced live pings / manual reports | No active remote-upload queue. Manual Arrived/Departed controls update local tracking progress. | **Not sent in this release.** The helper methods exist, but current Android screens and services do not invoke them. | Not used. |
| Platform reports | Pending report counts are held in screen state; accepted platform updates are written to the local timetable database. | **Not sent in this release.** No active platform-report submission call site is connected. | Not used. |
| Offline timetable & tower databases | Stored in separate app-private `timetable.db` and `towers.db` files, not in `user_data.db`. | Not sent. | Not used. |
| PNR status lookup | The saved PNR remains in `saved_pnrs`; the app does not request or retrieve PNR status itself. | **No PNR data is sent.** | The user opens the official Indian Railways PNR page, pastes the copied number and submits it manually. |
| NTES links | Shortcut labels and destinations are part of the app UI; no personal journey data is required to open them. | Not sent. | NTES opens in the user's external browser. |

### Note about the remaining Settings preference

The current Settings screen still displays a legacy **“Opt-in live status by default”** switch and a description referring to anonymized CID, LAC and train-number sharing. The switch currently saves only a local Boolean preference in Android SharedPreferences. No current screen or service reads that preference to invoke the Supabase methods, so the switch does **not** cause a live-status upload in this release. The Supabase helper definitions remain in the source but have no active Android call sites.

## 3. Data We Do NOT Collect / Do NOT Send

This section describes remote collection and transmission. The app still stores saved PNRs, saved/active trains, recent searches and the local settings described above.

- Saved PNRs in `saved_pnrs` and saved/active trains in `saved_live_trains` remain in app-private on-device storage. They are not uploaded to Supabase.
- The app does not transmit a PNR string to Supabase or append a PNR to the official enquiry URL.
- The app can copy a saved PNR to the Android clipboard when the user taps **Copy** or requests the external enquiry handoff. For the handoff, the app opens the fixed official enquiry URL; the user then pastes and submits the PNR on the official railway website, which handles that submitted enquiry under its own terms.
- The current Android release does not upload train identity, GPS coordinates, cell identifiers, crowdsourced pings, manual station reports or platform reports to Supabase.
- The current Android project does not include an analytics or Crashlytics SDK. PNR values are not sent to analytics or crash-reporting services by this app.
- Personal journey databases are not included in the public timetable/tower database update process.
- The legacy Settings preference described above is local-only in this release and does not activate a network transfer.

## 4. On-Device Location and Tracking

When tracking is used and the relevant Android permissions are granted, the app can read cellular information made available by Android and use device GPS location. It matches cell identifiers against the local `towers.db` dataset and uses the offline timetable to estimate train progress when a fresh location fix or cell match is unavailable.

These calculations are performed on the device. The current Android release does not send those location fixes, cell identifiers or train identities to Supabase.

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
