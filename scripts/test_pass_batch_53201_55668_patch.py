#!/usr/bin/env python3
"""Regression tests for the verified 53201-55668 passenger batch and 750-ID audit."""
from __future__ import annotations
import json
import shutil
import sqlite3
import tempfile
import unittest
from pathlib import Path
from apply_pass_batch_53201_55668_patch import DEFAULT_PATCH, PATCH_ID, apply_patch, audit_train_numbers, load_and_validate_patch
ROOT = Path(__file__).resolve().parents[1]
DATABASE = ROOT / "android/app/src/main/assets/timetable.db"
AUDIT_FIXTURE = ROOT / "datasets/passenger_memu_special_53201_55668_750.json"

class PassBatch53201To55668Tests(unittest.TestCase):
    def test_patch_schema_sources_day_masks_and_stop_uniqueness(self):
        patch = load_and_validate_patch(DEFAULT_PATCH)
        self.assertEqual((patch["train_count"], patch["stop_count"]), (41, 695))
        self.assertEqual(len(patch["missing_train_numbers"]), 182)
        self.assertEqual(len(set(patch["missing_train_numbers"])), 182)
        batch1 = patch["batch_1_verification"]
        expected_batch1 = ["53221","53222","53223","53224","53225","53226","53237","53238","53239","53240"]
        self.assertEqual(batch1["checked_train_numbers"], expected_batch1)
        self.assertEqual(batch1["added_train_numbers"], [])
        self.assertEqual(batch1["skipped_train_numbers"], expected_batch1)
        self.assertEqual([item["train_no"] for item in batch1["skipped_reasons"]], expected_batch1)
        self.assertTrue(all(item["reason"] and item["source_urls"] for item in batch1["skipped_reasons"]))
        keys = [(t["train_no"], s["station_code"], s["stop_sequence"]) for t in patch["trains"] for s in t["stops"]]
        self.assertEqual((len(keys), len(set(keys))), (695, 695))
        masks = {t["train_no"]: t["days_of_run_mask"] for t in patch["trains"]}
        self.assertEqual(masks["53201"], 63)
        self.assertEqual(masks["53202"], 63)
        for number in ("53365", "53366", "53370"):
            self.assertEqual(masks[number], 63)
        self.assertEqual(masks["54337"], 59)
        self.assertTrue(all(masks[n] == 127 for n in set(masks) - {"53201", "53202", "53365", "53366", "53370", "54337"}))
        for number in ("55069", "55070", "55071", "55072", "55088", "55091", "55092", "55095", "55097", "55667"):
            self.assertEqual(masks[number], 127)
        self.assertEqual(next(t for t in patch["trains"] if t["train_no"] == "55095")["stops"][-1]["day"], 2)
        self.assertEqual({u.split("/")[2] for u in next(t for t in patch["trains"] if t["train_no"] == "55667")["source_urls"]}, {"erail.in", "www.confirmtkt.com"})
        overnight = next(t for t in patch["trains"] if t["train_no"] == "55047")
        self.assertEqual((overnight["stops"][0]["day"], overnight["stops"][1]["day"], overnight["stops"][-1]["day"]), (1, 2, 2))
        self.assertTrue(all(len(t["source_urls"]) == 2 for t in patch["trains"]))

    def test_apply_preserves_unmapped_codes_and_is_idempotent(self):
        self.assertTrue(DATABASE.is_file(), f"Missing bundled DB: {DATABASE}")
        patch = load_and_validate_patch(DEFAULT_PATCH)
        train_ids = [int(t["train_no"]) for t in patch["trains"]]
        placeholders = ",".join("?" for _ in train_ids)
        with tempfile.TemporaryDirectory(prefix="pass-batch-53201-55668-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            conn = sqlite3.connect(staged)
            before = {table: conn.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] for table in ("stations", "trains", "schedules", "train_aliases", "schedule_supplemental_details")}
            station_codes = {row[0].upper() for row in conn.execute("SELECT code FROM stations")}
            existing_trains = conn.execute(f"SELECT COUNT(*) FROM trains WHERE train_no IN ({placeholders})", train_ids).fetchone()[0]
            old_core_rows = conn.execute(f"SELECT COUNT(*) FROM schedules WHERE train_no IN ({placeholders})", train_ids).fetchone()[0]
            old_detail_rows = conn.execute(f"SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no IN ({placeholders})", train_ids).fetchone()[0]
            mapped_stop_count = sum(1 for t in patch["trains"] for stop in t["stops"] if stop["station_code"] in station_codes)
            conn.close()
            first = apply_patch(staged, DEFAULT_PATCH)
            self.assertEqual(first["sqlite_quick_check"], "ok")
            self.assertEqual((first["patched_train_count"], first["route_stop_count"], first["supplemental_stop_rows_preserved"]), (41, 695, 695))
            conn = sqlite3.connect(staged)
            after = {table: conn.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] for table in ("stations", "trains", "schedules", "train_aliases", "schedule_supplemental_details")}
            self.assertEqual(after["stations"], before["stations"])
            self.assertEqual(after["trains"], before["trains"] + 41 - existing_trains)
            self.assertEqual(after["schedules"], before["schedules"] - old_core_rows + mapped_stop_count)
            self.assertEqual(after["train_aliases"], before["train_aliases"])
            self.assertEqual(after["schedule_supplemental_details"], before["schedule_supplemental_details"] - old_detail_rows + 695)
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?", (PATCH_ID,)).fetchone()[0], 695)
            unmapped = {row[0] for row in conn.execute("SELECT DISTINCT station_code FROM schedule_supplemental_details WHERE source_patch_id=?", (PATCH_ID,)) if row[0] not in station_codes}
            self.assertEqual(unmapped, set(first["unmapped_station_codes"]))
            self.assertTrue(unmapped.issubset({row[0] for row in conn.execute("SELECT DISTINCT station_code FROM schedule_supplemental_details WHERE source_patch_id=?", (PATCH_ID,))}))
            self.assertEqual(conn.execute("PRAGMA quick_check").fetchone()[0], "ok")
            conn.close()
            second = apply_patch(staged, DEFAULT_PATCH)
            self.assertEqual(second["after"], first["after"])
            conn = sqlite3.connect(staged)
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?", (PATCH_ID,)).fetchone()[0], 695)
            conn.close()

    def test_final_750_number_audit(self):
        fixture = json.loads(AUDIT_FIXTURE.read_text(encoding="utf-8"))
        numbers = fixture["train_numbers"]
        self.assertEqual((fixture["input_entry_count"], fixture["count"], len(numbers), len(set(numbers))), (751, 750, 750, 750))
        self.assertEqual(fixture["duplicate_train_numbers"], {"54005": 2})
        with tempfile.TemporaryDirectory(prefix="pass-batch-53201-audit-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            apply_patch(staged, DEFAULT_PATCH)
            audit = audit_train_numbers(staged, numbers)
            self.assertEqual(audit["counts"], {
                "PRESENT_WITH_STOPS": 568, "PRESENT_SUPPLEMENTAL_ONLY": 0,
                "PRESENT_VIA_ALIAS": 0, "PRESENT_EMPTY": 0, "MISSING": 182,
            })
            self.assertEqual(set(audit["categories"]["MISSING"]), set(load_and_validate_patch(DEFAULT_PATCH)["missing_train_numbers"]))

if __name__ == "__main__":
    unittest.main(verbosity=2)
