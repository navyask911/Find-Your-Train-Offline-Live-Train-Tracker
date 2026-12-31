# Passenger timetable audit: 53201–55668

Generated and imported on 2026-12-31 on branch `feat/pass-batch-120-manual-patch` (PR #34). The source patch is `scripts/data/pass_batch_53201_55668_patch.json`; its reproducible generator is `scripts/generate_pass_batch_53201_55668_patch.py`.

## Input normalization

The supplied comma-separated sequence contained 751 entries, not 750: `54005` appeared twice. The audit deduplicates that one repeated value, preserving all 750 distinct train numbers. The generated fixture documents the raw count and duplicate explicitly.

## Phase 1: read-only database audit

| Category | Count |
|---|---:|
| `PRESENT_WITH_STOPS` | 527 |
| `PRESENT_SUPPLEMENTAL_ONLY` | 0 |
| `PRESENT_VIA_ALIAS` | 0 |
| `PRESENT_EMPTY` | 2 |
| `MISSING` | 221 |
| **Total distinct numbers** | **750** |

### Initial MISSING — 532xx–536xx (53)

`53201,53202,53211,53212,53221,53222,53223,53224,53225,53226,53233,53234,53237,53238,53239,53240,53241,53242,53261,53262,53357,53365,53366,53369,53370,53371,53372,53373,53374,53375,53376,53408,53433,53434,53435,53436,53479,53480,53486,53488,53489,53495,53496,53497,53498,53515,53516,53523,53524,53525,53526,53555,53556`

### Initial MISSING — 540xx–548xx (35)

`54010,54019,54020,54025,54026,54191,54194,54201,54202,54213,54214,54337,54338,54423,54424,54610,54652,54759,54760,54761,54762,54763,54764,54765,54766,54767,54768,54789,54790,54825,54826,54835,54836,54879,54880`

### Initial MISSING — 550xx–556xx (133)

`55047,55048,55051,55052,55055,55056,55059,55060,55061,55062,55063,55064,55065,55066,55067,55068,55069,55070,55071,55072,55073,55074,55075,55076,55079,55080,55081,55082,55083,55084,55085,55086,55087,55088,55089,55090,55091,55092,55093,55094,55095,55096,55097,55098,55105,55106,55141,55163,55164,55165,55166,55169,55170,55171,55172,55173,55174,55175,55176,55177,55178,55179,55180,55181,55182,55183,55184,55223,55224,55336,55340,55343,55344,55345,55346,55350,55351,55352,55353,55354,55355,55356,55357,55358,55359,55360,55361,55362,55363,55364,55365,55366,55369,55371,55372,55374,55375,55377,55378,55421,55422,55465,55466,55523,55524,55533,55550,55563,55564,55571,55572,55579,55580,55581,55582,55583,55584,55585,55586,55587,55588,55601,55602,55605,55606,55619,55620,55661,55662,55665,55666,55667,55668`

### Initial PRESENT_EMPTY (2)

`55348,55349`

## Phase 2: independently checked schedules imported

Nine full routes (138 timetable stop records) were corroborated against both eTrain.info and eRail. The imported services and exact stop totals are:

| Train | Service | Stops | Run days |
|---|---|---:|---|
| 53201 | PNBE–BXR Passenger | 9 | Monday–Saturday |
| 53202 | BXR–PNBE Passenger | 9 | Monday–Saturday |
| 53211 | PNBE–SSM Passenger | 21 | Daily |
| 53212 | SSM–PNBE Passenger | 21 | Daily |
| 53233 | NES–FUT Passenger | 10 | Daily |
| 53234 | FUT–NES Passenger | 10 | Daily |
| 55047 | NKE–GKC Passenger | 16 | Daily; crosses midnight |
| 55348 | FBD–CPA Passenger | 26 | Daily |
| 55349 | PBE–SPN Passenger | 16 | Daily |

Source pairs:
- 53201: [eTrain.info](https://etrain.info/train/Pnbe-Bxr-Pass-53201/schedule) · [eRail](https://erail.in/train-enquiry/53201)
- 53202: [eTrain.info](https://etrain.info/train/Bxr-Pnbe-Pass-53202/schedule) · [eRail](https://erail.in/train-enquiry/53202)
- 53211: [eTrain.info](https://etrain.info/train/Pnbe-Ssm-Passenger-53211/schedule) · [eRail](https://erail.in/train-enquiry/53211)
- 53212: [eTrain.info](https://etrain.info/train/Ssm-Pnbe-Passenger-53212/schedule) · [eRail](https://erail.in/train-enquiry/53212)
- 53233: [eTrain.info](https://etrain.info/train/Nes-Fut-Pass-53233/schedule) · [eRail](https://erail.in/train-enquiry/53233)
- 53234: [eTrain.info](https://etrain.info/train/Fut-Nes-Pass-53234/schedule) · [eRail](https://erail.in/train-enquiry/53234)
- 55047: [eTrain.info](https://etrain.info/train/Nke-Gkc-Passenger-55047/schedule) · [eRail](https://erail.in/train-enquiry/55047)
- 55348: [eTrain.info](https://etrain.info/train/Fbd-Cpa-Passenger-55348/schedule) · [eRail](https://erail.in/train-enquiry/55348)
- 55349: [eTrain.info](https://etrain.info/train/Pbe-Spn-Passenger-55349/schedule) · [eRail](https://erail.in/train-enquiry/55349)

The remaining 214 numbers are retained in the patch's `missing_train_numbers`; no unverified schedules, timings, coordinates, or station-directory rows are invented.

### Final unresolved MISSING — 532xx–536xx (47)

`53221,53222,53223,53224,53225,53226,53237,53238,53239,53240,53241,53242,53261,53262,53357,53365,53366,53369,53370,53371,53372,53373,53374,53375,53376,53408,53433,53434,53435,53436,53479,53480,53486,53488,53489,53495,53496,53497,53498,53515,53516,53523,53524,53525,53526,53555,53556`

### Final unresolved MISSING — 540xx–548xx (35)

`54010,54019,54020,54025,54026,54191,54194,54201,54202,54213,54214,54337,54338,54423,54424,54610,54652,54759,54760,54761,54762,54763,54764,54765,54766,54767,54768,54789,54790,54825,54826,54835,54836,54879,54880`

### Final unresolved MISSING — 550xx–556xx (132)

`55048,55051,55052,55055,55056,55059,55060,55061,55062,55063,55064,55065,55066,55067,55068,55069,55070,55071,55072,55073,55074,55075,55076,55079,55080,55081,55082,55083,55084,55085,55086,55087,55088,55089,55090,55091,55092,55093,55094,55095,55096,55097,55098,55105,55106,55141,55163,55164,55165,55166,55169,55170,55171,55172,55173,55174,55175,55176,55177,55178,55179,55180,55181,55182,55183,55184,55223,55224,55336,55340,55343,55344,55345,55346,55350,55351,55352,55353,55354,55355,55356,55357,55358,55359,55360,55361,55362,55363,55364,55365,55366,55369,55371,55372,55374,55375,55377,55378,55421,55422,55465,55466,55523,55524,55533,55550,55563,55564,55571,55572,55579,55580,55581,55582,55583,55584,55585,55586,55587,55588,55601,55602,55605,55606,55619,55620,55661,55662,55665,55666,55667,55668`

After import, all 750 targets classify as 536 `PRESENT_WITH_STOPS`, 214 `MISSING`, and zero `PRESENT_SUPPLEMENTAL_ONLY`, `PRESENT_VIA_ALIAS`, or `PRESENT_EMPTY`.

## Database delta and validation

| Metric | Before | After | Change |
|---|---:|---:|---:|
| Stations | 8,990 | 8,990 | 0 |
| Trains | 5,315 | 5,322 | +7 |
| Core schedule rows | 397,566 | 397,692 | +126 |
| Aliases | 16 | 16 | 0 |
| Supplemental stop details | 2,775 | 2,913 | +138 |
| `timetable.db` bytes | 22,581,248 | 22,581,248 | 0 |

- All 138 route stops were retained in `schedule_supplemental_details`; 126 also map to existing station-directory IDs and were inserted into core `schedules`.
- Twelve stops across six codes remain supplemental-only: `HBSH, HRSG, KAC, KDJB, KTRI, NGIM`. No station coordinates or directory rows were fabricated.
- SQLite `PRAGMA quick_check`: `ok`.
- CPT–SBC benchmark: 25 PASS, 0 MISSING, 0 TIMING_MISMATCH.
- Previous importer regression suites and the new 750-number patch/audit tests passed in PR Verification.
- Offline refresh workflow: [run 19](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53007024892).

APK/AAB, Play Store release packaging, and version tags were not run or changed.
