# eTrain.info MEMU/EMU Batch 64251–64566 Import Report

## Source and parsing

- Source export: `scripts/data/etrain_memu_batch_64251_64566_source.txt`
- Deterministic parser: `scripts/generate_etrain_memu_batch_64251_64566_patch.py`
- Structured patch: `scripts/data/etrain_memu_batch_64251_64566_patch.json`
- Importer: `scripts/apply_etrain_memu_batch_64251_64566_patch.py`

The pasted eTrain.info export contained **99 unique train schedules and 1,621 stoppages**. The parser reported **zero parsing errors**. Train numbers are retained as five-character strings in the patch and supplemental metadata. `UNRESERVED` is represented by `classes: ["GN"]` while preserving the source label separately.

Running-day masks use Monday as bit 0:

| Source Running Days | Trains | Mask |
|---|---:|---:|
| Daily | 95 | 127 |
| MON TUE WED THU FRI | 3 | 31 |
| SUN MON TUE WED THU FRI | 1 | 95 |

Coach-composition data was present and stored for **41 trains**. Five schedules include explicit Day 2 timings: `64254`, `64257`, `64483`, `64564`, and `64565`. For example, train `64257` reaches CNB at 23:55 on Day 1 and departs at 00:05 on Day 2.

## Import results

| Measure | Result |
|---|---:|
| Unique trains inserted | 99 |
| Existing trains updated | 0 |
| Supplemental stoppages preserved | 1,621 |
| Core schedule rows added | 1,620 |
| Coach compositions stored | 41 |
| Unmapped station codes | 1 |
| Duplicate train/stoppage keys | 0 |
| Parsing errors | 0 |

The only unmapped station code is **PNKD (PANKI DHAM)**, appearing once. Its full stop record remains in `schedule_supplemental_details`; no station-directory row or coordinates were invented. The station directory and `train_aliases` were unchanged.

Validation completed with `PRAGMA quick_check = ok`, contiguous stop sequences, zero duplicate stoppage keys, and a successful second import with unchanged table counts.

## Database counts

| Measure | Before | After | Change |
|---|---:|---:|---:|
| Stations | 9,078 | 9,078 | 0 |
| Trains | 5,635 | 5,734 | +99 |
| Core schedule rows | 402,875 | 404,495 | +1,620 |
| Train aliases | 16 | 16 | 0 |
| Supplemental stop details | 8,119 | 9,740 | +1,621 |
| `timetable.db` bytes | 23,339,008 | 23,625,728 | +286,720 |

Final `timetable.db` Git blob SHA: `0181b5964b25d5ad53a2587b590994ec6dc9e215`.

The refresh also passed the existing 25-service CPT→SBC benchmark (25 PASS, zero missing, zero timing mismatches) and the 250-service complete-route audit (250 present with stoppages).

## CI

- Offline Rail Corridor Asset #44: https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53154782903
- PR Verification #192: https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker/actions/runs/53154788739

This report describes the feature-branch refresh. PR #35 remains open and unmerged.
