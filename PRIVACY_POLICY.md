# Privacy Policy — Find Your Train

**Last updated:** 29 December 2026

**Published policy URL:** https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/blob/main/PRIVACY_POLICY.md

© 2026 VibeSyncro Technologies Pvt Ltd. All rights reserved. Find Your Train is privately maintained and is not affiliated with, endorsed by, or an official app of Indian Railways, IRCTC, CRIS, or NTES.

All timetables, routes, station details, PNR handoffs and estimated train locations are provided for informational convenience only. Always verify departures, platforms, delays, cancellations and PNR status through official Indian Railways channels.

## 1. Scope

This policy describes the Android app. Saved PNRs, saved trains and recent searches stay on the device. GPS and Cell-ID matching are performed locally. The app transmits limited live-status data only after a separate session opt-in, and sends manual station/platform reports only after the user taps the corresponding action.

## 2. Data storage and transmission

| Data | On-device use | Remote processing |
|---|---|---|
| Saved PNRs | Stored in app-private `user_data.db`; local reminder scheduling uses WorkManager. | Not sent to Find Your Train's Supabase project. A PNR can be copied to the clipboard when you choose Copy or an external enquiry handoff. You paste and submit it yourself in your browser. |
| Saved/active trains and recent searches | Stored in `user_data.db`. | Not uploaded or remotely read by the app. |
| Live train pings | Cell/GPS readings are first processed locally and held in a separate upload outbox. | Only after you enable **Share live status**, the app can send the selected train number, Cell IDs (CID/LAC/MNC), observation timestamps and, when available and enabled, a fresh GPS latitude/longitude pair. |
| Arrived/Departed reports | Created only when you tap Arrived or Departed. | Sends the selected train number, station code and event label. It does not include GPS coordinates or a PNR. |
| Platform reports | Created only when you select a platform. A random local salt is used to derive a daily rotating SHA-256 pseudonym. | Sends train number, station code, platform number and that daily pseudonym. The salt and hardware identifiers are not sent. Reads return aggregate platform counts and timestamps, not reporter hashes. |
| Offline timetable/tower data | Stored in separate app-private databases. | Public database update downloads are fetched over HTTPS. Personal journey records are not part of those update bundles. |

The app does not send PNRs, Android ID, IMEI, phone numbers, call state, contacts, SMS content, saved train selections or recent search history to its Supabase project. The Android app does not include an analytics or crash-reporting SDK.

The live-ping Edge Function uses the caller IP address and a daily rotating per-install token for short-lived in-memory rate limiting. The function code does not persist either value for that rate-limit operation. Hosting providers may separately process connection metadata to operate and secure their services under their own privacy terms.

## 3. Consent and controls

Live sharing is off by default. You must accept the in-app **Share live status** disclosure for each tracking session before live pings can be queued. Turning the control off clears pending local pings and cancels pending upload work. It does not retract reports already accepted by the server.

The separate **Inside Train?** setting controls whether GPS sampling is allowed. When off, tracking uses Cell-ID and the offline timetable without adding GPS coordinates to live pings. Platform and Arrived/Departed reports are separate actions that you initiate.

## 4. Location and active tracking

When you start a train-tracking session, Find Your Train runs a location-type foreground service and displays an ongoing notification with a **Stop** action. The active session can continue in the background while you switch apps or lock your screen; it continues until you tap Stop in the app or in that notification, or Android stops the service. The app does not request the `ACCESS_BACKGROUND_LOCATION` permission. Location permission is requested before tracking, and GPS sampling occurs only when **Inside Train?** is enabled.

Cell-ID and GPS matching against the bundled offline tower and timetable data is performed on-device. Neither the active train selection nor local PNR records are uploaded. Live ping transmission is governed separately by **Share live status** consent.

## 5. PNR and NTES handoff

PNR and NTES pages open in your device's external browser using Android's `Intent.ACTION_VIEW`. For a PNR handoff, the app copies the digits to the clipboard and opens the fixed official enquiry page; you paste and submit the PNR yourself. The app does not embed railway pages in a WebView or iframe, scrape their content, automate captcha entry or submit railway forms.

## 6. Permissions

The Android app declares these permissions:

| Permission | Purpose |
|---|---|
| `INTERNET` | HTTPS database updates and optional remote reports/live pings. |
| `ACCESS_COARSE_LOCATION` | Approximate location and Android cellular-information access for on-device tracking. |
| `ACCESS_FINE_LOCATION` | GPS fixes for on-device train-position estimation when **Inside Train?** is enabled. |
| `READ_PHONE_STATE` | CellInfo/Cell-ID updates. The app does not use it to read call state or phone numbers. |
| `FOREGROUND_SERVICE` | Runs the user-started tracking foreground service. |
| `FOREGROUND_SERVICE_LOCATION` | Declares the tracking service as a location-type foreground service. |
| `POST_NOTIFICATIONS` | Ongoing tracking notification, destination alerts and local PNR reminders on Android 13 and later. |
| `INTERNET` | HTTPS communication as described above. |

Android may display runtime permission prompts. Location and notification features may be unavailable if you deny the corresponding permission or disable notifications in system settings.

## 7. Retention and deletion requests

The Supabase project applies the following configured raw-data retention periods:

- **Live train pings:** raw `train_pings` rows are normally removed after 48 hours by the scheduled cleanup, once covered by the committed roll-up. A separate fail-safe removes any remaining raw ping rows older than 14 days if normal cleanup has not removed them. The derived `verified_towers` table contains aggregated Cell-ID/tower observations rather than individual train-ping records; the current schema does not configure a fixed automatic expiry for those aggregate rows.
- **Arrived/Departed reports:** raw `manual_reports` rows are removed after 48 hours.
- **Platform reports:** raw `platform_reports` rows, including their daily rotating pseudonymous reporter value, are removed after 30 days.
- **Batch receipts:** technical idempotency receipts for accepted live-ping batches are removed after 30 days.

These periods describe the configured database cleanup jobs. They are not a promise that derived aggregate tower rows or infrastructure connection logs are deleted on the same schedule.

To request deletion of remote report data that may relate to your submission, email the Grievance & Compliance Officer using the address below. Use the subject **Find Your Train — Data Deletion Request** and include the report type, train number, station/platform where applicable, and approximate submission date/time so we can try to locate it. Do not include your PNR, password, phone number or other unnecessary personal information.

Reports are submitted without user accounts or direct personal identifiers. We will review requests and delete identifiable raw records that can still be located and are within our control. We may be unable to isolate a particular contribution after it has been aggregated, de-identified or automatically expired. Turning off live sharing deletes the not-yet-uploaded local ping queue, but cannot delete remote records already accepted; use the contact process above for those requests.

Local saved PNRs can be deleted individually or cleared from Settings. Recent searches can be cleared from the Search screen. Saved live trains can be completed or removed. Uninstalling the app removes its app-private databases and local app data, subject to Android's normal device behavior. Android Auto Backup is disabled.

## 8. Security

Remote API and database-update connections use HTTPS. Downloaded update files are checked against SHA-256 values before database replacement. Personal journey information is stored in the app-private sandbox in standard Room/SQLite storage; this release does not add SQLCipher or another app-level database encryption layer. Android Auto Backup is disabled. No mobile app can guarantee absolute security on a rooted, compromised or otherwise insecure device.

## 9. Children's privacy

Find Your Train is a general travel utility and is not specifically directed to children. Parents or guardians should supervise a child's use of location permissions, clipboard features and external railway websites.

## 10. Changes

This policy may be revised when app behavior, data processing or applicable requirements change. The date at the top will be updated when the policy is revised.

## 11. Contact and grievances

**Grievance & Compliance Officer**  
**VibeSyncro Technologies Pvt Ltd**  
**Email:** [INSERT A MONITORED PRIVACY / GRIEVANCE EMAIL ADDRESS BEFORE PUBLICATION]

The email address above is a publication placeholder and must be replaced with a monitored contact address before the policy is submitted to Google Play.
