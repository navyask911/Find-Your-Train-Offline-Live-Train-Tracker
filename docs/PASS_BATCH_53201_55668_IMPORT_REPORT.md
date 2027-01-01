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

## Phase 2: source-verified schedules imported

The initial read-only pass found 221 missing and 2 present-empty train masters. The first import filled 9 complete routes (including the two empty masters); the previous continuation added 22 more. This continuation adds **10 additional complete schedules**, bringing the cumulative verified patch to **41 trains and 695 timetable stop records**.

### Ten routes added in this continuation

| Train | Route | Stops | Run days | Sources |
|---|---|---:|---|---|
| 55069 | JEA–NTV | 18 | Daily | [eTrain.info](https://etrain.info/train/Jea-Ntv-Passenger-55069/schedule) · [eRail](https://erail.in/train-enquiry/55069) |
| 55070 | NTV–GKP | 19 | Daily | [eTrain.info](https://etrain.info/train/Ntv-Gkp-Passenger-55070/schedule) · [eRail](https://erail.in/train-enquiry/55070) |
| 55071 | JEA–NTV | 18 | Daily | [eTrain.info](https://etrain.info/train/Jea-Ntv-Passenger-55071/schedule) · [eRail](https://erail.in/train-enquiry/55071) |
| 55072 | NTV–JEA | 18 | Daily | [eTrain.info](https://etrain.info/train/Ntv-Jea-Passenger-55072/schedule) · [eRail](https://erail.in/train-enquiry/55072) |
| 55088 | DAL–MLN | 27 | Daily | [eTrain.info](https://etrain.info/train/Dal-Mln-Passenger-55088/schedule) · [eRail](https://erail.in/train-enquiry/55088) |
| 55091 | GD–SPC | 26 | Daily | [eTrain.info](https://etrain.info/train/Gd-Spc-Passenger-55091/schedule) · [eRail](https://erail.in/train-enquiry/55091) |
| 55092 | SPC–GD | 26 | Daily | [eTrain.info](https://etrain.info/train/Spc-Gd-Passenger-55092/schedule) · [eRail](https://erail.in/train-enquiry/55092) |
| 55095 | NKE–GKC | 20 | Daily | [eTrain.info](https://etrain.info/train/Nke-Gkc-Passenger-55095/schedule) · [eRail](https://erail.in/train-enquiry/55095) |
| 55097 | NKE–GKC | 20 | Daily | [eTrain.info](https://etrain.info/train/Nke-Gkc-Passenger-55097/schedule) · [eRail](https://erail.in/train-enquiry/55097) |
| 55667 | SCL–BHRB | 14 | Daily | [eRail](https://erail.in/train-enquiry/55667) · [ConfirmTkt](https://www.confirmtkt.com/train-schedule/55667-SCL---BHRB-PASSENGER) |

All ten additions are daily. Train 55095 crosses midnight; its Gorakhpur Cantt destination is recorded on journey day 2. Train 55667 is corroborated by eRail and ConfirmTkt, which match all 14 station rows and its 21:10 terminal arrival; the conflicting eTrain.info terminal time was not used. Candidates 55081 and 55082 were excluded because eTrain.info and eRail disagree on their published origin departure times. Conflicting or inactive schedules are not added by inference.

### Complete cumulative imported route manifest

| Train | Service | Route | Stops | Run days | Timetable sources |
|---|---|---|---:|---|---|
| 53201 | PNBE BXR PASS | PNBE–BXR | 9 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Pnbe-Bxr-Pass-53201/schedule) · [eRail](https://erail.in/train-enquiry/53201) |
| 53202 | BXR PNBE FAST PASSENGER | BXR–PNBE | 9 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Bxr-Pnbe-Pass-53202/schedule) · [eRail](https://erail.in/train-enquiry/53202) |
| 53211 | PNBE SSM PASSENGER | PNBE–SSM | 21 | Daily | [eTrain.info](https://etrain.info/train/Pnbe-Ssm-Passenger-53211/schedule) · [eRail](https://erail.in/train-enquiry/53211) |
| 53212 | SSM PNBE PASSENGER | SSM–PNBE | 21 | Daily | [eTrain.info](https://etrain.info/train/Ssm-Pnbe-Passenger-53212/schedule) · [eRail](https://erail.in/train-enquiry/53212) |
| 53233 | NES FUT PASS | NES–FUT | 10 | Daily | [eTrain.info](https://etrain.info/train/Nes-Fut-Pass-53233/schedule) · [eRail](https://erail.in/train-enquiry/53233) |
| 53234 | FUT NES PASS | FUT–NES | 10 | Daily | [eTrain.info](https://etrain.info/train/Fut-Nes-Pass-53234/schedule) · [eRail](https://erail.in/train-enquiry/53234) |
| 55047 | NKE GKC PASSENGER | NKE–GKC | 16 | Daily | [eTrain.info](https://etrain.info/train/Nke-Gkc-Passenger-55047/schedule) · [eRail](https://erail.in/train-enquiry/55047) |
| 55348 | FBD CPA PASSENGER | FBD–CPA | 26 | Daily | [eTrain.info](https://etrain.info/train/Fbd-Cpa-Passenger-55348/schedule) · [eRail](https://erail.in/train-enquiry/55348) |
| 55349 | PBE SPN PASSENGER | PBE–SPN | 16 | Daily | [eTrain.info](https://etrain.info/train/Pbe-Spn-Passenger-55349/schedule) · [eRail](https://erail.in/train-enquiry/55349) |
| 53365 | MMD KQR PASSENGER | MMD–KQR | 16 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Mmd-Kqr-Passenger-53365/schedule) · [eRail](https://erail.in/train-enquiry/53365) |
| 53366 | KQR MMD PASSENGER | KQR–MMD | 16 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Kqr-Mmd-Passenger-53366/schedule) · [eRail](https://erail.in/train-enquiry/53366) |
| 53370 | KQR MDP PASSENGER | KQR–MDP | 21 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Kqr-Mdp-Passenger-53370/schedule) · [eRail](https://erail.in/train-enquiry/53370) |
| 53372 | BRKA KQR PASSENGER | BRKA–KQR | 16 | Daily | [eTrain.info](https://etrain.info/train/Brka-Kqr-Passenger-53372/schedule) · [eRail](https://erail.in/train-enquiry/53372) |
| 53433 | AZ BHW PASSENGER | AZ–BHW | 20 | Daily | [eTrain.info](https://etrain.info/train/Az-Bhw-Passenger-53433/schedule) · [eRail](https://erail.in/train-enquiry/53433) |
| 53434 | BHW AZ PASSENGER | BHW–AZ | 20 | Daily | [eTrain.info](https://etrain.info/train/Bhw-Az-Passenger-53434/schedule) · [eRail](https://erail.in/train-enquiry/53434) |
| 54020 | ROK RE PASSENGER | ROK–RE | 8 | Daily | [eTrain.info](https://etrain.info/train/Rok-Re-Passenger-54020/schedule) · [eRail](https://erail.in/train-enquiry/54020) |
| 54025 | ROK PNP PASSENGER | ROK–PNP | 6 | Daily | [eTrain.info](https://etrain.info/train/Rok-Pnp-Passenger-54025/schedule) · [eRail](https://erail.in/train-enquiry/54025) |
| 54026 | PNP ROK PASSENGER | PNP–ROK | 6 | Daily | [eTrain.info](https://etrain.info/train/Pnp-Rok-Passenger-54026/schedule) · [eRail](https://erail.in/train-enquiry/54026) |
| 54213 | PYGS JNU PASSENGER | PYGS–JNU | 19 | Daily | [eTrain.info](https://etrain.info/train/Pygs-Jnu-Passenger-54213/schedule) · [eRail](https://erail.in/train-enquiry/54213) |
| 54337 | LKO SPN PASSENGER | LKO–SPN | 22 | Mon/Tue/Thu/Fri/Sat | [eTrain.info](https://etrain.info/train/Lko-Spn-Passenger-54337/schedule) · [eRail](https://erail.in/train-enquiry/54337) |
| 54759 | HMH SOG PASSENGER | HMH–SOG | 26 | Daily | [eTrain.info](https://etrain.info/train/Hwh-Sog-Passenger-54759/schedule) · [eRail](https://erail.in/train-enquiry/54759) |
| 54760 | SOG HMH PASSENGER | SOG–HMH | 25 | Daily | [eTrain.info](https://etrain.info/train/Sog-Hmh-Passenger-54760/schedule) · [eRail](https://erail.in/train-enquiry/54760) |
| 54765 | DUI BTI PASSENGER | DUI–BTI | 13 | Daily | [eTrain.info](https://etrain.info/train/Dui-Bti-Passenger-54765/schedule) · [eRail](https://erail.in/train-enquiry/54765) |
| 54766 | BTI DUI PASSENGER | BTI–DUI | 13 | Daily | [eTrain.info](https://etrain.info/train/Bti-Dui-Passenger-54766/schedule) · [eRail](https://erail.in/train-enquiry/54766) |
| 55048 | GKC NKE PASSENGER | GKC–NKE | 20 | Daily | [eTrain.info](https://etrain.info/train/Gkc-Nke-Passenger-55048/schedule) · [eRail](https://erail.in/train-enquiry/55048) |
| 55343 | FBD KSJ PASSENGER | FBD–KSJ | 17 | Daily | [eTrain.info](https://etrain.info/train/Fbd-Ksj-Passenger-55343/schedule) · [eRail](https://erail.in/train-enquiry/55343) |
| 55354 | SPN PBE PASSENGER | SPN–PBE | 16 | Daily | [eTrain.info](https://etrain.info/train/Spn-Pbe-Passenger-55354/schedule) · [eRail](https://erail.in/train-enquiry/55354) |
| 55421 | MLDT BLGT PASSENGER | MLDT–BLGT | 13 | Daily | [eTrain.info](https://etrain.info/train/Mldt-Blgt-Passenger-55421/schedule) · [eRail](https://erail.in/train-enquiry/55421) |
| 55466 | BXT APDJ PASSENGER | BXT–APDJ | 14 | Daily | [eTrain.info](https://etrain.info/train/Bxt-Apdj-Passenger-55466/schedule) · [eRail](https://erail.in/train-enquiry/55466) |
| 55665 | SCL VNGP PASSENGER | SCL–VNGP | 10 | Daily | [eTrain.info](https://etrain.info/train/Scl-Vngp-Passenger-55665/schedule) · [eRail](https://erail.in/train-enquiry/55665) |
| 55668 | BHRB SCL PASSENGER | BHRB–SCL | 14 | Daily | [eTrain.info](https://etrain.info/train/Bhrb-Scl-Passenger-55668/schedule) · [eRail](https://erail.in/train-enquiry/55668) |
| 55069 | JEA NTV PASSENGER | JEA–NTV | 18 | Daily | [eTrain.info](https://etrain.info/train/Jea-Ntv-Passenger-55069/schedule) · [eRail](https://erail.in/train-enquiry/55069) |
| 55070 | NTV GKP PASSENGER | NTV–GKP | 19 | Daily | [eTrain.info](https://etrain.info/train/Ntv-Gkp-Passenger-55070/schedule) · [eRail](https://erail.in/train-enquiry/55070) |
| 55071 | JEA NTV PASSENGER | JEA–NTV | 18 | Daily | [eTrain.info](https://etrain.info/train/Jea-Ntv-Passenger-55071/schedule) · [eRail](https://erail.in/train-enquiry/55071) |
| 55072 | NTV JEA PASSENGER | NTV–JEA | 18 | Daily | [eTrain.info](https://etrain.info/train/Ntv-Jea-Passenger-55072/schedule) · [eRail](https://erail.in/train-enquiry/55072) |
| 55088 | DAL MLN PASSENGER | DAL–MLN | 27 | Daily | [eTrain.info](https://etrain.info/train/Dal-Mln-Passenger-55088/schedule) · [eRail](https://erail.in/train-enquiry/55088) |
| 55091 | GD SPC PASSENGER | GD–SPC | 26 | Daily | [eTrain.info](https://etrain.info/train/Gd-Spc-Passenger-55091/schedule) · [eRail](https://erail.in/train-enquiry/55091) |
| 55092 | SPC GD PASSENGER | SPC–GD | 26 | Daily | [eTrain.info](https://etrain.info/train/Spc-Gd-Passenger-55092/schedule) · [eRail](https://erail.in/train-enquiry/55092) |
| 55095 | NKE GKC PASSENGER | NKE–GKC | 20 | Daily | [eTrain.info](https://etrain.info/train/Nke-Gkc-Passenger-55095/schedule) · [eRail](https://erail.in/train-enquiry/55095) |
| 55097 | NKE GKC PASSENGER | NKE–GKC | 20 | Daily | [eTrain.info](https://etrain.info/train/Nke-Gkc-Passenger-55097/schedule) · [eRail](https://erail.in/train-enquiry/55097) |
| 55667 | SCL BHRB PASSENGER | SCL–BHRB | 14 | Daily | [eRail](https://erail.in/train-enquiry/55667) · [ConfirmTkt](https://www.confirmtkt.com/train-schedule/55667-SCL---BHRB-PASSENGER) |

### Updated 750-number audit

| Category | Count |
|---|---:|
| `PRESENT_WITH_STOPS` | 568 |
| `PRESENT_SUPPLEMENTAL_ONLY` | 0 |
| `PRESENT_VIA_ALIAS` | 0 |
| `PRESENT_EMPTY` | 0 |
| `MISSING` | 182 |
| **Distinct target numbers** | **750** |

Of the 214 IDs left after the previous patch, **10 are resolved in this continuation** and **182 remain** in `missing_train_numbers`. Since the initial audit, 39 originally missing schedules have been populated and the two formerly empty train masters have received routes. The full unresolved list follows.

### Remaining unresolved — Batch A (532xx–536xx)

`53221,53222,53223,53224,53225,53226,53237,53238,53239,53240,53241,53242,53261,53262,53357,53369,53371,53373,53374,53375,53376,53408,53435,53436,53479,53480,53486,53488,53489,53495,53496,53497,53498,53515,53516,53523,53524,53525,53526,53555,53556`

### Remaining unresolved — Batch B (540xx–548xx)

`54010,54019,54191,54194,54201,54202,54214,54338,54423,54424,54610,54652,54761,54762,54763,54764,54767,54768,54789,54790,54825,54826,54835,54836,54879,54880`

### Remaining unresolved — Batch C (550xx–556xx)

`55051,55052,55055,55056,55059,55060,55061,55062,55063,55064,55065,55066,55067,55068,55073,55074,55075,55076,55079,55080,55081,55082,55083,55084,55085,55086,55087,55089,55090,55093,55094,55096,55098,55105,55106,55141,55163,55164,55165,55166,55169,55170,55171,55172,55173,55174,55175,55176,55177,55178,55179,55180,55181,55182,55183,55184,55223,55224,55336,55340,55344,55345,55346,55350,55351,55352,55353,55355,55356,55357,55358,55359,55360,55361,55362,55363,55364,55365,55366,55369,55371,55372,55374,55375,55377,55378,55422,55465,55523,55524,55533,55550,55563,55564,55571,55572,55579,55580,55581,55582,55583,55584,55585,55586,55587,55588,55601,55602,55605,55606,55619,55620,55661,55662,55666`



## Database refresh and CI validation

The Offline Data workflow regenerates the patch, applies it idempotently to the nationwide timetable, runs importer and 750-number audit tests, and executes SQLite `PRAGMA quick_check`. It commits the refreshed DB and fixture to this feature branch only. Existing station-directory rows, aliases and platform hints are preserved; no station coordinates are inferred for unmapped codes. PR Verification runs KSP Room schema export, Kotlin/Compose compile-only, Android JVM tests, PostgreSQL and Deno regressions; it does not package an APK/AAB or publish a release.

PR #34 remains open and unmerged. Supabase, VibeSync and `PRIVACY_POLICY.md` remain untouched.


## Measured final database delta

The completed Offline Data refresh on [workflow run 53016684591](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53016684591) rebuilt and validated the nationwide database with the 41-train patch. These are the measured table counts immediately before and after applying that patch:

| Metric | Before | After | Change |
|---|---:|---:|---:|
| Stations | 8,990 | 8,990 | 0 |
| Trains | 5,344 | 5,354 | +10 |
| Core schedule rows | 397,971 | 398,175 | +204 |
| Aliases | 16 | 16 | 0 |
| Supplemental stop details | 3,264 | 3,470 | +206 |
| `timetable.db` bytes | 22,581,248 | 22,581,248 | 0 |

All 206 new stop records are preserved in supplemental timetable details; 204 are additionally mapped into the existing station directory and inserted into core schedules. The station directory and alias table are unchanged. SQLite `PRAGMA quick_check` returned `ok`. The CPT–SBC regression checked all 25 benchmark trains: **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**.

The final 750-number audit from the same refresh is 568 `PRESENT_WITH_STOPS` and 182 `MISSING`, with zero supplemental-only, alias-only or empty entries. Of the 214 IDs remaining before this continuation, these ten were resolved: `55069,55070,55071,55072,55088,55091,55092,55095,55097,55667`.


## Manual Batch 1 import — 1 January 2027

The ten manually supplied routes in `scripts/data/pass_batch_10_manual_batch1.json` were accepted as authoritative user-provided schedules and included in the generator output. All ten train numbers were added: `53221,53222,53223,53224,53225,53226,53237,53238,53239,53240`. The imported batch contains **196 stops**, all preserved in `schedule_supplemental_details`; supplied platform values are retained. The 750-number audit now reports **578 PRESENT_WITH_STOPS, 172 MISSING**, and zero supplemental-only, alias-only or empty entries.

Two station codes from the supplied batch are not in the existing station directory: **MBAH** and **WKND**. Each occurs twice (four stop rows in total), all four were retained in supplemental details, and no station-directory rows or coordinates were invented. The other 86 unmapped stop rows in the 51-route patch predate this manual batch.

Measured counts immediately before and after the 10-route application:

| Metric | Before | After | Change |
|---|---:|---:|---:|
| Stations | 8,990 | 8,990 | 0 |
| Trains | 5,354 | 5,364 | +10 |
| Core schedule rows | 398,175 | 398,367 | +192 |
| Supplemental stop details | 3,470 | 3,666 | +196 |
| `timetable.db` bytes | 22,581,248 | 22,581,248 | 0 |

The importer preserved 192 station-directory-backed schedule rows and all 196 supplemental stop records. SQLite `PRAGMA quick_check` returned `ok`. The CPT–SBC benchmark remained **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**. The offline refresh also completed its post-import 750-number audit at 578/172.


## Manual Batch 2 import — 1 January 2027

The ten manually supplied routes in `scripts/data/pass_batch_10_manual_batch2.json` are accepted as authoritative user-provided schedules: `53241,53242,53261,53262,53357,53369,53371,53373,53374,53375`. The batch contributes **187 stop records**; supplied platform hints, zero-minute origin/terminus halts, and Monday-bit run-day masks are retained. Train 53369 uses mask 63 (Monday–Saturday); the other nine use mask 127 (daily). The cumulative patch now contains **61 trains and 1,078 stops**, with **162 unresolved** numbers in the 750-number audit. All 187 stop rows are retained in supplemental schedule details; station-directory-backed rows are also mapped into core schedules. Any station codes absent from the existing station directory remain in supplemental details only; no station directory records or coordinates are fabricated. ### Measured Batch 2 database delta

The successful Offline Data refresh on [workflow run 53038560079](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53038560079) applied the cumulative 61-train patch to the bundled nationwide timetable. The ten Batch 2 schedules contributed 187 stop rows: **132 mapped into core schedules and 55 retained only in supplemental details**.

| Metric | Before | After | Change |
|---|---:|---:|---:|
| Stations | 8,990 | 8,990 | 0 |
| Trains | 5,364 | 5,374 | +10 |
| Core schedule rows | 398,367 | 398,499 | +132 |
| Aliases | 16 | 16 | 0 |
| Supplemental stop details | 3,666 | 3,853 | +187 |
| `timetable.db` bytes | 22,581,248 | 22,581,248 | 0 |

The 55 unmapped Batch 2 stop rows span these **29 station codes**: `BES, BRHI, CHRI, DNWR, DUTR, HZBN, JASH, JAUA, JKDK, KAGA, KAUA, KKAS, KQRT, KSNA, KUJU, KWAR, MHSA, MNDU, NGRH, NVA, NWDH, NWSI, PADH, PDMA, REMA, RHBH, SDWR, SLIA, UWAN`. Every supplied row remains in `schedule_supplemental_details`; unmapped stops were not dropped and no station-directory rows or coordinates were invented. The 61-route patch reports 933 mapped core rows and 1,078 preserved supplemental rows overall, with 145 unmapped rows.

The updated 750-number audit reports **588 covered / 162 missing**: 587 `PRESENT_WITH_STOPS`, 1 `PRESENT_SUPPLEMENTAL_ONLY`, 0 alias-only, and 0 empty. The latter is a covered train whose route is retained in supplemental timetable details despite having fewer than two station-directory-backed core rows. SQLite `PRAGMA quick_check` returned `ok`. The CPT–SBC regression benchmark remained **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**.


## eTrain passenger timetable import — 1 January 2027

The user-pasted eTrain.info schedules are stored in `scripts/data/etrain_manual_schedules_53241_54789.json`. The source covers **50 distinct train headings**; ten were already in Batch 2 and are upserted/deduplicated, leaving **40 new unique trains and 702 stoppages** across NWR (7), NR (12), ER (18), and ECR (3). Coach compositions repeated for Batch 2 trains 53261, 53262, and 53357 are also retained.

The combined patch now targets **101 unique trains / 1,780 stop records / 122 unresolved** in the 750-number audit. Missing station codes are inserted once with neutral 0,0 coordinates, while all pre-existing station names, coordinates, and map-matching metadata remain untouched. The importer stores separate arrival/departure day markers, uses the existing Room `coach_layouts` table for coach composition, and applies all train, station, schedule, and supplemental updates in one SQLite transaction. Measured database totals and new station count will be appended after the Offline Data refresh.


## eTrain.info passenger schedule import — 1 January 2027

The user-pasted raw timetable text contained **50 distinct train numbers**. Ten were already represented by Batch 2 and were upserted/deduplicated; **40 new unique trains with 702 stoppages** were added across NWR (7), NR (12), ER (18), and ECR (3). Coach compositions were also applied to Batch 2 trains 53261, 53262, and 53357 where the repeated source included them.

The cumulative import patch now contains **101 unique trains and 1,780 stoppages**, with **122** still unresolved in the 750-number audit. The Offline Data refresh [run 53042104199](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53042104199) reported 40 train inserts, 61 train upserts, 56 newly inserted station codes, 1,780 core schedule rows, 1,780 supplemental stop rows, 29 coach-layout upserts, zero unmapped stoppages, and zero parse failures. New station rows use neutral 0,0 coordinate placeholders; existing station names, coordinates, and map metadata were not overwritten. Source and destination station codes, available classes, running-day labels, and ARP are persisted in train supplemental metadata; the running-day bitmask remains in the Room trains table. Arrival/departure day markers are stored separately in the supplemental schedule details.

| Database metric | Before | After | Net change |
|---|---:|---:|---:|
| Stations | 8,990 | 9,046 | +56 |
| Trains | 5,374 | 5,414 | +40 |
| Core schedule rows | 398,499 | 399,346 | +847 |
| Train aliases | 16 | 16 | 0 |
| Supplemental stop details | 3,853 | 4,555 | +702 |
| Coach layouts | 0 | 29 | +29 |
| `timetable.db` bytes | 22,581,248 | 22,695,936 | +114,688 |

The core-schedule row net change is +847 because the refresh replaces earlier schedule rows for the 61 already-imported routes while retaining all 1,780 current patch stops. The 750-number audit is **628 PRESENT_WITH_STOPS / 122 MISSING**, with no supplemental-only, alias-only, or empty records. SQLite `PRAGMA quick_check` returned `ok`. The 25-service CPT–SBC benchmark passed **25/25**, with zero missing routes and zero timing mismatches.

A small set of source station-name variants was observed for shared station codes: `ARX, AZ, CKSR, DNWR, DOT, FBD, JASH, KIE, KJTW, MIW, MPRA, NWSI, PNYA, PTPR, PUF, PYGS, RTRA, SAPT, SGPA, SJV, SNZ, VKNR, VZPH, WRGN, ZNP`. These were reported by the importer; existing station records were left unchanged.

## Batch 4: eTrain schedules 54790–55171 (2027-01-01)

- Parsed **49 unique passenger trains** from the user-supplied eTrain.info text: 42 NER, 6 NWR and 1 ECR.
- Preserved **1,004 ordered stoppages**, including station codes/names, distance, platform, scheduled arrival/departure, and nullable Day 1/Day 2 arrival/departure markers.
- All 49 routes are Daily (Monday bit 0, mask 127), unreserved GN, ARP 60 days. Day 2 rollover is retained for trains **55061, 55062, 55085, 55098, 55163 and 55164**.
- **24 coach compositions** were stored; trains without a supplied composition remain null.
- **49 trains inserted**, **18 new station codes inserted** with zero-coordinate placeholders, **1,004 core schedule rows** and **1,004 supplemental stop-detail rows** added. Existing station-directory records were not overwritten. No duplicate train/stoppage keys, sequence gaps, or chronology failures were reported; parse failures: **0**.
- SQLite PRAGMA quick_check: **ok**.

### Timetable database before and after Batch 4

| Metric | Before | After | Delta |
|---|---:|---:|---:|
| Stations | 9,046 | 9,064 | +18 |
| Trains | 5,414 | 5,463 | +49 |
| Core schedule rows | 399,350 | 400,354 | +1,004 |
| Train aliases | 16 | 16 | 0 |
| Supplemental stop details | 4,555 | 5,559 | +1,004 |
| Coach layouts | 29 | 53 | +24 |
| timetable.db bytes | 22,695,936 | 22,872,064 | +176,128 |

### Coverage and verification

- 750-number audit: **677 PRESENT_WITH_STOPS, 73 MISSING, 0 PRESENT_EMPTY, 0 supplemental-only, 0 alias-only**. The generated missing_train_numbers list exactly matches the audit.
- CPT–SBC benchmark: **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**.
- Offline timetable refresh: [run 53098676846 — success](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53098676846).
- PR Verification: [run 53098682540 — success](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53098682540). Python ingestion/audit tests, Room KSP schema export, Kotlin/Compose compile-only, Android JVM tests, PostgreSQL and Deno checks passed. No APK/AAB or release task was run.
- Raw normalized source: scripts/data/etrain_manual_schedules_54790_55171.json.

### Remaining missing train numbers

54826, 55172, 55173, 55174, 55175, 55176, 55177, 55178, 55179, 55180, 55181, 55182, 55183, 55184, 55223, 55224, 55336, 55340, 55344, 55345, 55346, 55350, 55351, 55352, 55353, 55355, 55356, 55357, 55358, 55359, 55360, 55361, 55362, 55363, 55364, 55365, 55366, 55369, 55371, 55372, 55374, 55375, 55377, 55378, 55422, 55465, 55523, 55524, 55533, 55550, 55563, 55564, 55571, 55572, 55579, 55580, 55581, 55582, 55583, 55584, 55585, 55586, 55587, 55588, 55601, 55602, 55605, 55606, 55619, 55620, 55661, 55662, 55666

## Batch 5: eTrain schedules 54826–55666 (2027-01-01)

- Parsed **74 input headings into 72 unique passenger trains**. Repeated headings for **54826** and **55363** were de-duplicated before import.
- Zone counts: **NER 39, ECR 19, NFR 12, NWR 1**, plus train **55369** whose source zone was `-` and is stored as SQL/JSON null.
- Preserved **1,016 ordered stoppages** with station names/codes, distance, nullable platform, times, and arrival/departure day markers. The Day 2 rollover for **55336** and **55346** is retained.
- All 72 services use GN/UNRESERVED and ARP 60. Partial run-day masks were retained: **55181–55184 = 63; 55601 = 112; 55602 = 97; 55605 = 10; 55606 = 20; 55661–55662 = 95**. All other supplied routes are Daily (127).
- **48 supplied coach compositions** were stored; 24 trains without a supplied composition retain null.
- **72 new trains inserted**, **14 new station codes** inserted with 0,0 coordinate placeholders, **1,016 core schedule rows** and **1,016 supplemental stop-detail rows** added. Existing station-directory/map metadata was preserved. Parse failures: **0**; unmapped station stops: **0**; duplicate train/stoppage keys: **0**.
- SQLite `PRAGMA quick_check`: **ok**.

### Timetable database before and after Batch 5

| Metric | Before | After | Delta |
|---|---:|---:|---:|
| Stations | 9,064 | 9,078 | +14 |
| Trains | 5,463 | 5,535 | +72 |
| Core schedule rows | 400,354 | 401,370 | +1,016 |
| Train aliases | 16 | 16 | 0 |
| Supplemental stop details | 5,559 | 6,575 | +1,016 |
| Coach layouts | 53 | 101 | +48 |
| `timetable.db` bytes | 22,872,064 | 23,072,768 | +200,704 |

### Coverage and verification

- At the Batch 5 snapshot, before the follow-up schedule was supplied, the 750-number audit was **749 PRESENT_WITH_STOPS, 1 MISSING, 0 PRESENT_EMPTY, 0 supplemental-only, 0 alias-only**.
- The only unresolved entry at that snapshot was **55362**. Its supplied schedule is imported in the follow-up section below; the final 750-number audit is now 750/750 present with stops.
- CPT–SBC benchmark: **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**.
- Offline timetable refresh: [run 53108359174 — success](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53108359174).
- PR Verification: [run 53108363415 — success](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53108363415). Python syntax/ingestion/audit, Room KSP schema export, Kotlin/Compose compile-only, Android JVM tests, PostgreSQL and Deno checks passed. No APK/AAB or release task was run.
- Source fixture: `scripts/data/etrain_manual_schedules_54826_55666.json`.


## Follow-up: train 55362 completes the 750-number range (2027-01-01)

The user supplied the missing **MLN PBE PASS (55362)** schedule. It runs daily in NER as an unreserved Passenger service (GN class, ARP 60), from **MAILANI (MLN) at 17:55** to **PILIBHIT JN (PBE) at 20:50**. The route has **13 ordered stops**, covers **67 km**, and has a scheduled duration of **175 minutes**. The supplied coach composition is `ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD`.

| Stop | Code | Station | Arrival | Departure | Distance | Halt | Platform |
|---:|---|---|---|---|---:|---:|---|
| 1 | MLN | MAILANI | — | 17:55 | 0 km | — | — |
| 2 | ALNP | AKELA HANSPUR H | 18:02 | 18:03 | 5 km | 1 min | — |
| 3 | SW | SEHRAMAU | 18:10 | 18:12 | 9 km | 2 min | — |
| 4 | KRYA | KURRAIYA | 18:18 | 18:20 | 16 km | 2 min | — |
| 5 | DYK | DUDHIA KHURD | 18:33 | 18:35 | 23 km | 2 min | — |
| 6 | UDKN | UDAYPUR KHURD H | 18:50 | 18:51 | 27 km | 1 min | — |
| 7 | PP | PURANPUR | 18:56 | 19:00 | 32 km | 4 min | — |
| 8 | PRSP | PRASADPUR H | 19:07 | 19:08 | 39 km | 1 min | — |
| 9 | SG | SHAHGARH | 19:13 | 19:15 | 43 km | 2 min | — |
| 10 | SNDY | SANDAI H | 19:21 | 19:22 | 48 km | 1 min | — |
| 11 | MALA | MALA | 19:53 | 19:55 | 55 km | 2 min | — |
| 12 | DYU | DIYURI H | 20:06 | 20:07 | 60 km | 1 min | — |
| 13 | PBE | PILIBHIT JN | 20:50 | — | 67 km | — | 4 |

The updated Batch 5 fixture now contains **75 input headings / 73 unique trains / 1,029 stops**. The cumulative import patch contains **223 unique trains and 3,813 stop records**, with `missing_train_numbers: []`. All 13 stops have matching station-directory entries already present, so this addition created no station rows or coordinate placeholders. It inserted one train, 13 core schedule rows, 13 supplemental stop-detail rows and one coach layout.

### Database after importing 55362

| Metric | Before | After | Delta |
|---|---:|---:|---:|
| Stations | 9,078 | 9,078 | 0 |
| Trains | 5,535 | 5,536 | +1 |
| Core schedule rows | 401,370 | 401,383 | +13 |
| Train aliases | 16 | 16 | 0 |
| Supplemental stop details | 6,575 | 6,588 | +13 |
| Coach layouts | 101 | 102 | +1 |
| `timetable.db` bytes | 23,072,768 | 23,085,056 | +12,288 |

The final **750-number audit is 750 PRESENT_WITH_STOPS, 0 PRESENT_SUPPLEMENTAL_ONLY, 0 PRESENT_VIA_ALIAS, 0 PRESENT_EMPTY, and 0 MISSING**. SQLite `PRAGMA quick_check` returned `ok`; the importer reported zero unmapped stops and zero new stations. The CPT–SBC benchmark remains **25 PASS, 0 MISSING, 0 TIMING_MISMATCH**.

- Offline timetable refresh: [run 53109692952 — success](https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53109692952).
- Refreshed database artifact includes the final `timetable.db` and `timetable_refresh_report.json`; measured final database size is **23,085,056 bytes**.
- The report supersedes the pre-follow-up Batch 5 missing-number snapshot above.
- Raw normalized source: `scripts/data/etrain_manual_schedules_54826_55666.json`.

Final `missing_train_numbers`:

`[]`
