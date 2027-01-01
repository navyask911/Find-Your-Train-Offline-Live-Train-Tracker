# Passenger/MEMU/Special 120-Train Import Report

- Base: \`main\` at \`d376e6ef4a3e6e93be7423e693ce0e5e40d78983\`.
- Feature branch: \`feat/pass-batch-120-manual-patch\`.
- Patch: \`scripts/data/pass_batch_120_patch.json\`.
- Patch identifier: \`pass_batch_120_patch\`, generated 2026-12-31.

## Patch validation

| Check | Result |
|---|---:|
| Unique five-digit train numbers | 120 / 120 |
| Stop records | 1,905 / 1,905 |
| Duplicate (train_no, station_code, stop_sequence) keys | 0 |
| Missing train numbers in patch | 0 |
| Invalid run-day masks | 0 |
| Chronology/rollover validation errors | 0 |

Train-number strings are retained in \`train_supplemental_metadata.train_no_text\`. The existing \`trains.train_no\` column is INTEGER, so its numeric value is used for joins while the supplied five-character identifier remains available unchanged in supplemental metadata.

## Database counts

| Metric | Before | After | Delta |
|---|---:|---:|---:|
| Stations | 8,990 | 8,990 | 0 |
| Trains | 5,161 | 5,281 | +120 |
| Core schedule rows | 395,547 | 397,269 | +1,722 |
| Aliases | 16 | 16 | 0 |
| timetable.db bytes | 22,581,248 | 22,581,248 | 0 |

The rebuilt database passes \`PRAGMA quick_check = ok\`.

- Database Git blob SHA: \`6a683457b9a6167ec8626d22e3ef8e9583d4ac73\`.
- Database SHA-256: \`313db3bf98bee2d73e7f45f303e50a1592d8315ef7d201cfe0c3141909fa0cc1\`.
- Database size: 22,581,248 bytes.

## Supplemental station handling

All 1,905 stop records are preserved in \`schedule_supplemental_details\`. A total of 1,722 stops could also be represented in core \`schedules\` because their station codes have directory rows. The remaining 183 stop records across 76 station codes are retained in supplemental details only. No station-directory rows or coordinates were fabricated.

Unmapped station codes:

\`AKLA, AMBG, ASKR, BEHI, BGNR, BHAU, BHID, BIRA, BKTU, BMG, BRA, CHRK, CNDN, CNPA, CNV, DDU, DELI, DKMN, DSVS, DTAP, DTK, GATL, GBG, GGGS, GMGM, GRJ, GUMA, HB, HBI, HISE, HPHI, HPM, HTT, JAKA, JAPN, JLWC, KALM, KARJ, KIAD, KIGL, KKBA, KMN, KNDG, KRXA, KTOR, MAYP, MDKM, MMI, MSL, MVRD, MVY, NGDM, NMGA, NNWH, PPTR, PRBG, PRTR, PRYJ, PYK, RIBP, RPSC, SBGA, SIGA, SMVB, SNHT, SOLR, TASA, TBDM, TKPH, TLGI, TLPH, UDT, VC, VYS, YADD, YY\`

## CPT-SBC and 250-number audits

- CPT-SBC benchmark: **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**.
- Complete-route-detail audit: **250 PRESENT_WITH_STOPS, 0 PRESENT_VIA_ALIAS, 0 PRESENT_EMPTY, 0 MISSING**.
- Strict core-\`schedules\` audit: **237 PRESENT_WITH_STOPS, 0 PRESENT_VIA_ALIAS, 13 PRESENT_EMPTY, 0 MISSING**.

The 13 strict core-empty train numbers are:

\`06605, 06606, 37386, 51101, 51102, 51103, 51104, 51105, 51106, 51107, 51108, 51119, 51120\`

Each of these 13 trains has a complete route in supplemental stop details. The station directory does not contain enough matching stop codes for two or more core schedule rows, so they are not represented as strict \`PRESENT_WITH_STOPS\`. This limitation is retained explicitly rather than creating false station coordinates.

## Workflow

- [Offline Rail Corridor Asset refresh run #16](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/52993304298) — successful idempotent refresh, importer regressions, 25-service CPT-SBC benchmark and 250-number route-detail audit.
- [PR #34](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/pull/34).

No Supabase, VibeSync or \`PRIVACY_POLICY.md\` files were changed. No APK/AAB or Play Store release build and no version tag were created.
