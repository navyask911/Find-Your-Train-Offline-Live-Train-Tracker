# Privacy Policy — Find Your Train

**Last updated:** 22 December 2026

> **Proprietary notice:** © 2026 VibeSyncro Technologies Pvt Ltd. All rights reserved. Find Your Train is a privately maintained app. Find Your Train is not affiliated with, endorsed by, or an official app of Indian Railways, IRCTC, CRIS, or NTES.

> **Indian Railways & NTES disclaimer:** All timetables, routes, station details, PNR handoffs, and estimated train locations are provided "as is" for informational convenience only. Users rely on railway data at their own sole risk. Always verify departures, platforms, delays, cancellations, and PNR status on official Indian Railways/NTES channels.

## 1. Scope

This policy describes the current Android release of Find Your Train. The app is designed to keep personal journey information and offline train-location calculations on the device. Features described as disabled below are not active data-upload features in this release.

## 2. Data Storage Summary

| Data | Local On-Device (`user_data.db`) | Supabase (Optional) | External Browser |
|---|---|---|---|
| Saved PNRs | Stored in `saved_pnrs`. The reminder scheduler also uses a local WorkManager unique-work key. | Not sent — crowdsourced uploads disabled in this release. | The app copies the PNR to the clipboard and opens the official enquiry page. The user pastes and submits it manually. |
| Saved / active live trains | Train number and local journey-selection state are stored in `saved_live_trains`. | Not sent — crowdsourced uploads disabled in this release. | Not opened or sent by this feature. |
| Recent searches | Stored in `recent_searches`; users can clear the recent-search list in the app. | Not sent. | Not opened or sent by this feature. |
| Crowdsourced live pings / manual reports | No active upload queue. Manual Arrived/Departed controls update local tracking progress only. | Not sent — upload paths are disabled in this release. | Not used. |
| Platform reports | Pending consensus is held locally in the screen state; promoted platform data is written to the local timetable database. | Not sent — platform-report submission has no active callsite in this release. | Not used. |
| Offline timetable & tower databases | Stored in separate app-private `timetable.db` and `towers.db` files; these are not tables inside `user_data.db`. | Not sent. | Not used. |
| PNR status lookup | The saved PNR remains in `saved_pnrs`; the app does not query PNR status itself. | Not sent — no PNR data is sent to Supabase. | Official Indian Railways PNR page; the user pastes the copied number and submits it. |
| NTES links | Shortcut labels are part of the app UI; no personal journey data is required. | Not sent. | NTES opens in the user's external browser. |

The optional Supabase client still contains method definitions for cell pings, remote position reads, manual reports, and platform reports. The current Android service and screen code does not invoke those methods. Supplying build-time Supabase URL/key values does not, by itself, send data.

## 3. Data We Do NOT Collect / Do NOT Send

This section describes remote collection and transmission. The app still stores the saved PNRs, saved/active trains, and recent searches locally as described in the storage summary above.

- Saved PNRs in `saved_pnrs` and saved/active trains in `saved_live_trains` remain on the device. They are not uploaded to Supabase.
- The app does not transmit a PNR string to Supabase or append a PNR to the official enquiry URL.
- The app can copy a saved PNR to the Android clipboard when the user taps Copy or requests the external enquiry handoff. For the handoff, the app opens the fixed official enquiry URL; the user then pastes and submits the PNR on the official railway website, which handles the submitted enquiry under its own terms.
- The current release does not upload train identity, GPS coordinates, cell identifiers, crowdsourced pings, manual station reports, or platform reports to Supabase.
- The current Android project does not include an analytics or Crashlytics SDK. PNR values are not sent to analytics or crash-reporting services by this app.
- Personal journey databases are not included in the public timetable/tower database update process.

## 4. On-Device Location and Tracking

When tracking is used and the relevant Android permissions are granted, the app can obtain an on-device GPS/network location and read cellular information made available by Android. It matches cell identifiers against the local `towers.db` dataset and may use the offline timetable to estimate train progress when a fresh device location or cell match is unavailable.

These calculations are performed on the device. The current release does not send those location fixes, cell identifiers, or train identities to Supabase.

## 5. PNR and NTES Hyperlinking Policy

PNR and NTES handoffs use Android's external browser intent (`Intent.ACTION_VIEW`). The PNR handoff copies the validated 10-digit number to the clipboard and opens the fixed official PNR enquiry URL; it does not insert the PNR into the URL.

The app does not embed official railway pages in an in-app WebView or iframe, scrape their HTML, automate captcha entry, or automate form submission. Users complete the official enquiry themselves in the external browser. The Updates/NTES screen contains no banner, interstitial, rewarded, or promotional advertising.

## 6. Permissions

The Android manifest declares the following permissions:

| Permission | Purpose in the app |
|---|---|
| `INTERNET` | Retrieves the public offline-database manifest and compressed database updates over HTTPS. The PNR/NTES websites are opened separately by the external browser. |
| `ACCESS_COARSE_LOCATION` | Allows approximate/network-provider location and is used with Android's cellular-information access for on-device tracking. |
| `ACCESS_FINE_LOCATION` | Allows precise GPS location when the user grants it; the fix is used for on-device train-position estimation. |
| `ACCESS_BACKGROUND_LOCATION` | Supports location tracking while an enabled tracking session continues when the app is not in the foreground. |
| `FOREGROUND_SERVICE` | Allows the tracking service to run as an Android foreground service. |
| `FOREGROUND_SERVICE_LOCATION` | Identifies the foreground service as a location-type service on Android versions that require this declaration. |
| `READ_PHONE_STATE` | Supports access to cellular information used for Cell-ID matching. The app does not use it to read call state or phone numbers. |
| `POST_NOTIFICATIONS` | Allows tracking/destination alerts and locally scheduled PNR departure reminders to be shown. |

Permissions are subject to Android version behaviour and user choice. Location-based functions may be unavailable when permissions are denied or device location services are disabled.

## 7. Data Retention and Deletion

- Saved PNR entries can be deleted individually from the Saved PNRs screen.
- Recent searches can be cleared from the search screen.
- Saved live trains can be marked complete or removed.
- PNR journeys older than 48 hours are shown in the local Past Trips view. This is a local archive view, not a remote upload.
- PNR departure reminders are scheduled locally with WorkManager. The PNR is not uploaded as part of the reminder.
- Uninstalling the app removes its app-private databases and locally stored app data, subject to the device's operating-system behaviour. Android app backup is disabled in the manifest.

## 8. Security and Storage

Personal journey information is stored in the application's private storage using a standard Room/SQLite database named `user_data.db`. **This release does not implement SQLCipher or another app-level database encryption layer for that database.** The app also keeps the timetable and tower databases separate from personal records and disables Android Auto Backup through `android:allowBackup="false"`.

Database-update downloads use HTTPS and are checked against SHA-256 values from the release manifest before database replacement. No mobile application can guarantee absolute security on a rooted, compromised, or otherwise insecure device.

## 9. Children's Privacy

Find Your Train is a general travel utility and is not specifically directed to children. Parents or guardians should supervise a child's use of device location permissions, clipboard features, and external railway websites.

## 10. Changes to This Policy

This policy may be revised when the app, its data flows, or applicable requirements change. The “Last updated” date at the top will be changed when a revised policy is published.

## 11. Contact

Grievance & Compliance Officer — VibeSyncro Technologies Pvt Ltd
