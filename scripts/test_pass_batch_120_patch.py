#!/usr/bin/env python3
"""Regression tests for the 120-manual-train patch and passenger/MEMU/special audit."""
from __future__ import annotations

import json
import shutil
import sqlite3
import tempfile
import unittest
from pathlib import Path

from apply_pass_batch_120_patch import apply_patch, audit_full_route_coverage, audit_numbers, load_and_validate_patch

ROOT = Path(__file__).resolve().parents[1]
PATCH = ROOT / "scripts" / "data" / "pass_batch_120_patch.json"
DATABASE = ROOT / "android" / "app" / "src" / "main" / "assets" / "timetable.db"
AUDIT = ROOT / "datasets" / "passenger_memu_special_250.json"


class PassBatch120PatchTests(unittest.TestCase):
    def test_fixture_has_120_unique_five_digit_strings_and_1905_unique_stop_keys(self):
        patch = load_and_validate_patch(PATCH)
        numbers = [train["train_no"] for train in patch["trains"]]
        self.assertEqual(len(numbers), 120)
        self.assertEqual(len(set(numbers)), 120)
        self.assertTrue(all(isinstance(number, str) and len(number) == 5 for number in numbers))
        self.assertIn("00201", numbers)
        self.assertIn("00202", numbers)
        self.assertIn("00301", numbers)
        self.assertIn("06198", numbers)
        stop_keys = [
            (train["train_no"], stop["station_code"], stop["stop_sequence"])
            for train in patch["trains"] for stop in train["stops"]
        ]
        self.assertEqual(len(stop_keys), 1905)
        self.assertEqual(len(set(stop_keys)), 1905)
        self.assertEqual(patch["missing_train_numbers"], [])

    def test_day_masks_and_midnight_day_rollovers_are_valid(self):
        patch = load_and_validate_patch(PATCH)
        by_number = {train["train_no"]: train for train in patch["trains"]}
        for train in patch["trains"]:
            mask = train["days_of_run_mask"]
            self.assertGreaterEqual(mask, 0)
            self.assertLessEqual(mask, 127)
        # Monday is bit zero; Daily is all seven bits set.
        self.assertEqual(1 << 0, 1)  # MON
        self.assertEqual(1 << 1, 2)  # TUE
        self.assertEqual(1 << 2, 4)  # WED
        self.assertEqual(1 << 3, 8)  # THU
        self.assertEqual(1 << 4, 16) # FRI
        self.assertEqual(1 << 5, 32) # SAT
        self.assertEqual(1 << 6, 64) # SUN
        self.assertTrue(any(t["days_of_run_mask"] == 127 for t in patch["trains"]))
        self.assertEqual(by_number["00202"]["stops"][-1]["day"], 2)
        self.assertEqual(by_number["00301"]["stops"][-1]["day"], 2)
        self.assertEqual(by_number["06269"]["stops"][-1]["day"], 2)
        self.assertEqual(by_number["06605"]["stops"][-1]["arrival_time"], "00:20")

    def test_apply_preserves_every_stop_and_metadata_without_inventing_stations(self):
        self.assertTrue(DATABASE.is_file())
        with tempfile.TemporaryDirectory(prefix="pass-batch-120-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            connection = sqlite3.connect(staged)
            try:
                before = {
                    "stations": connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0],
                    "trains": connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
                    "schedules": connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
                    "aliases": connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],
                }
                patch_numbers = [int(train["train_no"]) for train in load_and_validate_patch(PATCH)["trains"]]
                placeholders = ",".join("?" for _ in patch_numbers)
                before_patch_trains = connection.execute(
                    f"SELECT COUNT(*) FROM trains WHERE train_no IN ({placeholders})", patch_numbers
                ).fetchone()[0]
                before_patch_schedules = connection.execute(
                    f"SELECT COUNT(*) FROM schedules WHERE train_no IN ({placeholders})", patch_numbers
                ).fetchone()[0]
                before_station_codes = {row[0] for row in connection.execute("SELECT code FROM stations")}
                expected_mapped_stops = sum(
                    1 for train in load_and_validate_patch(PATCH)["trains"]
                    for stop in train["stops"] if stop["station_code"].upper() in before_station_codes
                )
                expected_unmapped_stations = {
                    stop["station_code"].upper()
                    for train in load_and_validate_patch(PATCH)["trains"]
                    for stop in train["stops"] if stop["station_code"].upper() not in before_station_codes
                }
            finally:
                connection.close()

            report = apply_patch(staged, PATCH)
            self.assertEqual(report["patched_train_count"], 120)
            self.assertEqual(report["patch_stop_count"], 1905)
            self.assertEqual(report["supplemental_stop_rows_preserved"], 1905)
            self.assertEqual(report["unmapped_station_stop_count"], 1905 - expected_mapped_stops)
            self.assertEqual(set(report["unmapped_station_codes"]), expected_unmapped_stations)
            self.assertEqual(report["sqlite_quick_check"], "ok")

            connection = sqlite3.connect(staged)
            try:
                after = {
                    "stations": connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0],
                    "trains": connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
                    "schedules": connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
                    "aliases": connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],
                }
                after_station_codes = {row[0] for row in connection.execute("SELECT code FROM stations")}
                self.assertEqual(after["stations"], before["stations"])
                self.assertEqual(after["trains"], before["trains"] + (120 - before_patch_trains))
                self.assertEqual(after["schedules"], before["schedules"] + (expected_mapped_stops - before_patch_schedules))
                self.assertEqual(after["aliases"], before["aliases"])
                self.assertEqual(after_station_codes, before_station_codes)
                self.assertEqual(
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id='PASS_BATCH_120_2026-12-31'").fetchone()[0],
                    1905,
                )
                self.assertEqual(
                    connection.execute("SELECT train_no_text FROM train_supplemental_metadata WHERE train_no=201").fetchone()[0],
                    "00201",
                )
                self.assertEqual(
                    connection.execute("SELECT notes FROM train_supplemental_metadata WHERE train_no=201").fetchone()[0],
                    "Train has Limited Run from 15-01-2027 to 07-03-2027 (*Till Further Announcement.)",
                )
                self.assertEqual(
                    connection.execute("SELECT zone,classes_json,arp_days FROM train_supplemental_metadata WHERE train_no=201").fetchone(),
                    ("NCR", '["GN"]', 60),
                )
                self.assertEqual(connection.execute("SELECT run_days FROM trains WHERE train_no=201").fetchone()[0], 96)
                self.assertEqual(
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no=201").fetchone()[0],
                    8,
                )
                expected_06605_mapped = sum(
                    1 for train in load_and_validate_patch(PATCH)["trains"]
                    if train["train_no"] == "06605" for item in train["stops"]
                    if item["station_code"].upper() in before_station_codes
                )
                self.assertEqual(
                    connection.execute("SELECT COUNT(*) FROM schedules WHERE train_no=6605").fetchone()[0],
                    expected_06605_mapped,
                )
                self.assertEqual(
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no=6605").fetchone()[0],
                    5,
                )
                # Unknown station codes remain supplemental and no station directory row is invented.
                self.assertEqual(after_station_codes, before_station_codes)
                self.assertEqual(
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id='PASS_BATCH_120_2026-12-31' AND station_code IN ('PRYJ','DDU','SMVB','GATL','KMN')").fetchone()[0],
                    sum(1 for train in load_and_validate_patch(PATCH)["trains"] for stop in train["stops"]
                        if stop["station_code"].upper() in {"PRYJ", "DDU", "SMVB", "GATL", "KMN"}),
                )
                self.assertEqual(connection.execute("PRAGMA quick_check").fetchone()[0], "ok")
            finally:
                connection.close()

            # Reapplying must replace these 120 routes, not duplicate rows.
            report2 = apply_patch(staged, PATCH)
            self.assertEqual(report2["after"], report["after"])
            connection = sqlite3.connect(staged)
            try:
                self.assertEqual(
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id='PASS_BATCH_120_2026-12-31'").fetchone()[0],
                    1905,
                )
            finally:
                connection.close()

    def test_250_complete_route_coverage_includes_preserved_supplemental_details(self):
        numbers = json.loads(AUDIT.read_text(encoding="utf-8"))["train_numbers"]
        with tempfile.TemporaryDirectory(prefix="pass-batch-full-route-audit-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            apply_patch(staged, PATCH)
            audit = audit_full_route_coverage(staged, numbers)
            self.assertEqual(sum(audit["counts"].values()), 250)
            self.assertEqual(audit["counts"], {
                "PRESENT_WITH_STOPS": 250,
                "PRESENT_VIA_ALIAS": 0,
                "PRESENT_EMPTY": 0,
                "MISSING": 0,
            })
            self.assertEqual(audit["per_train"]["06605"]["supplemental_detail_rows"], 5)
            self.assertEqual(audit["per_train"]["06605"]["core_schedule_rows"], 0)

    def test_250_strict_schedule_audit_reports_unmapped_station_limitation(self):
        numbers = json.loads(AUDIT.read_text(encoding="utf-8"))["train_numbers"]
        self.assertEqual(len(numbers), 250)
        with tempfile.TemporaryDirectory(prefix="pass-batch-audit-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            apply_patch(staged, PATCH)
            audit = audit_numbers(staged, numbers)
            self.assertEqual(sum(audit["counts"].values()), 250)
            self.assertEqual(audit["counts"]["MISSING"], 0)
            self.assertEqual(audit["counts"]["PRESENT_VIA_ALIAS"], 0)
            self.assertEqual(audit["counts"]["PRESENT_WITH_STOPS"] + audit["counts"]["PRESENT_EMPTY"], 250)
            for number in audit["categories"]["PRESENT_EMPTY"]:
                self.assertLessEqual(audit["per_train"][number]["core_schedule_rows"], 1)


if __name__ == "__main__":
    unittest.main()
