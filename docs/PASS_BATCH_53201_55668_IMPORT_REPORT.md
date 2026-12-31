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

## Phase 2: additional source-verified schedules imported

The previous patch held 9 verified routes. This continuation adds **22 additional complete schedules** with route sequence, scheduled stop times and operating days matching on eTrain.info and eRail. Only scheduled halts are included; entries labelled “passed without stop” are not converted to stops.

| Batch | Added routes | Number |
|---|---|---:|
| A — 532xx–536xx | 53365, 53366, 53370, 53372, 53433, 53434 | 6 |
| B — 540xx–548xx | 54020, 54025, 54026, 54213, 54337, 54759, 54760, 54765, 54766 | 9 |
| C — 550xx–556xx | 55048, 55343, 55354, 55421, 55466, 55665, 55668 | 7 |
| **Total additional** | **22** | **351 stop records** |

### Route/source manifest

| Train | Service | Stops | Run days | Sources |
|---|---|---:|---|---|
| 53365 | MMD KQR PASSENGER | 16 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Mmd-Kqr-Passenger-53365/schedule) · [eRail](https://erail.in/train-enquiry/53365) |
| 53366 | KQR MMD PASSENGER | 16 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Kqr-Mmd-Passenger-53366/schedule) · [eRail](https://erail.in/train-enquiry/53366) |
| 53370 | KQR MDP PASSENGER | 21 | Monday–Saturday | [eTrain.info](https://etrain.info/train/Kqr-Mdp-Passenger-53370/schedule) · [eRail](https://erail.in/train-enquiry/53370) |
| 53372 | BRKA KQR PASSENGER | 16 | Daily | [eTrain.info](https://etrain.info/train/Brka-Kqr-Passenger-53372/schedule) · [eRail](https://erail.in/train-enquiry/53372) |
| 53433 | AZ BHW PASSENGER | 20 | Daily | [eTrain.info](https://etrain.info/train/Az-Bhw-Passenger-53433/schedule) · [eRail](https://erail.in/train-enquiry/53433) |
| 53434 | BHW AZ PASSENGER | 20 | Daily | [eTrain.info](https://etrain.info/train/Bhw-Az-Passenger-53434/schedule) · [eRail](https://erail.in/train-enquiry/53434) |
| 54020 | ROK RE PASSENGER | 8 | Daily | [eTrain.info](https://etrain.info/train/Rok-Re-Passenger-54020/schedule) · [eRail](https://erail.in/train-enquiry/54020) |
| 54025 | ROK PNP PASSENGER | 6 | Daily | [eTrain.info](https://etrain.info/train/Rok-Pnp-Passenger-54025/schedule) · [eRail](https://erail.in/train-enquiry/54025) |
| 54026 | PNP ROK PASSENGER | 6 | Daily | [eTrain.info](https://etrain.info/train/Pnp-Rok-Passenger-54026/schedule) · [eRail](https://erail.in/train-enquiry/54026) |
| 54213 | PYGS JNU PASSENGER | 19 | Daily | [eTrain.info](https://etrain.info/train/Pygs-Jnu-Passenger-54213/schedule) · [eRail](https://erail.in/train-enquiry/54213) |
| 54337 | LKO SPN PASSENGER | 22 | Mon/Tue/Thu/Fri/Sat | [eTrain.info](https://etrain.info/train/Lko-Spn-Passenger-54337/schedule) · [eRail](https://erail.in/train-enquiry/54337) |
| 54759 | HMH SOG PASSENGER | 26 | Daily | [eTrain.info](https://etrain.info/train/Hwh-Sog-Passenger-54759/schedule) · [eRail](https://erail.in/train-enquiry/54759) |
| 54760 | SOG HMH PASSENGER | 25 | Daily | [eTrain.info](https://etrain.info/train/Sog-Hmh-Passenger-54760/schedule) · [eRail](https://erail.in/train-enquiry/54760) |
| 54765 | DUI BTI PASSENGER | 13 | Daily | [eTrain.info](https://etrain.info/train/Dui-Bti-Passenger-54765/schedule) · [eRail](https://erail.in/train-enquiry/54765) |
| 54766 | BTI DUI PASSENGER | 13 | Daily | [eTrain.info](https://etrain.info/train/Bti-Dui-Passenger-54766/schedule) · [eRail](https://erail.in/train-enquiry/54766) |
| 55048 | GKC NKE PASSENGER | 20 | Daily | [eTrain.info](https://etrain.info/train/Gkc-Nke-Passenger-55048/schedule) · [eRail](https://erail.in/train-enquiry/55048) |
| 55343 | FBD KSJ PASSENGER | 17 | Daily | [eTrain.info](https://etrain.info/train/Fbd-Ksj-Passenger-55343/schedule) · [eRail](https://erail.in/train-enquiry/55343) |
| 55354 | SPN PBE PASSENGER | 16 | Daily | [eTrain.info](https://etrain.info/train/Spn-Pbe-Passenger-55354/schedule) · [eRail](https://erail.in/train-enquiry/55354) |
| 55421 | MLDT BLGT PASSENGER | 13 | Daily | [eTrain.info](https://etrain.info/train/Mldt-Blgt-Passenger-55421/schedule) · [eRail](https://erail.in/train-enquiry/55421) |
| 55466 | BXT APDJ PASSENGER | 14 | Daily | [eTrain.info](https://etrain.info/train/Bxt-Apdj-Passenger-55466/schedule) · [eRail](https://erail.in/train-enquiry/55466) |
| 55665 | SCL VNGP PASSENGER | 10 | Daily | [eTrain.info](https://etrain.info/train/Scl-Vngp-Passenger-55665/schedule) · [eRail](https://erail.in/train-enquiry/55665) |
| 55668 | BHRB SCL PASSENGER | 14 | Daily | [eTrain.info](https://etrain.info/train/Bhrb-Scl-Passenger-55668/schedule) · [eRail](https://erail.in/train-enquiry/55668) |

Inactive pages and timetable conflicts were excluded (including the 53221/53222 inactive flags and the observed 55357/55358 time disagreement). The remaining 192 IDs have not passed the two-source route check and remain unresolved rather than guessed.

## Updated 750-number audit

| Category | Count |
|---|---:|
| `PRESENT_WITH_STOPS` | 558 |
| `PRESENT_SUPPLEMENTAL_ONLY` | 0 |
| `PRESENT_VIA_ALIAS` | 0 |
| `PRESENT_EMPTY` | 0 |
| `MISSING` | 192 |
| **Distinct target numbers** | **750** |

### Remaining unresolved IDs

### Remaining unresolved — Batch A

`53221,53222,53223,53224,53225,53226,53237,53238,53239,53240,53241,53242,53261,53262,53357,53369,53371,53373,53374,53375,53376,53408,53435,53436,53479,53480,53486,53488,53489,53495,53496,53497,53498,53515,53516,53523,53524,53525,53526,53555,53556`

### Remaining unresolved — Batch B

`54010,54019,54191,54194,54201,54202,54214,54338,54423,54424,54610,54652,54761,54762,54763,54764,54767,54768,54789,54790,54825,54826,54835,54836,54879,54880`

### Remaining unresolved — Batch C

`55051,55052,55055,55056,55059,55060,55061,55062,55063,55064,55065,55066,55067,55068,55069,55070,55071,55072,55073,55074,55075,55076,55079,55080,55081,55082,55083,55084,55085,55086,55087,55088,55089,55090,55091,55092,55093,55094,55095,55096,55097,55098,55105,55106,55141,55163,55164,55165,55166,55169,55170,55171,55172,55173,55174,55175,55176,55177,55178,55179,55180,55181,55182,55183,55184,55223,55224,55336,55340,55344,55345,55346,55350,55351,55352,55353,55355,55356,55357,55358,55359,55360,55361,55362,55363,55364,55365,55366,55369,55371,55372,55374,55375,55377,55378,55422,55465,55523,55524,55533,55550,55563,55564,55571,55572,55579,55580,55581,55582,55583,55584,55585,55586,55587,55588,55601,55602,55605,55606,55619,55620,55661,55662,55666,55667`



## Database and CI validation

The Offline Data workflow regenerates this patch, applies it idempotently to the nationwide timetable, runs importer and 750-ID tests, executes SQLite `PRAGMA quick_check`, and commits the refreshed DB/report to this feature branch only. No station directory entries, coordinates, aliases or platform values are fabricated. PR Verification runs JVM tests, compile-only Kotlin/Compose, PostgreSQL regression and Deno tests; it does not package an APK/AAB or create a release.

PR #34 remains unmerged. Supabase, VibeSync and `PRIVACY_POLICY.md` are untouched.
