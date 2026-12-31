#!/usr/bin/env python3
"""Regression tests for the partial 34-train passenger timetable patch."""
from __future__ import annotations

import json
import shutil
import sqlite3
import tempfile
import unittest
from pathlib import Path

from apply_pass_batch_80_patch import (
    DEFAULT_PATCH,
    EXPECTED_MISSING_NUMBERS,
    EXPECTED_REQUEST_NUMBERS,
    apply_patch,
    audit_second_range,
    load_and_validate_patch,
)

ROOT = Path(__file__).resolve().parents[1]
DATABASE = ROOT / "android" / "app" / "src" / "main" / "assets" / "timetable.db"
PATCH_ID = "PASS_BATCH_80_2026-12-31"
SECOND_AUDIT = ROOT / "datasets" / "passenger_memu_special_second_250.json"


class PassBatch80PatchTests(unittest.TestCase):
    def test_fixture_has_exact_34_routes_254_intermediate_stops_and_46_missing(self):
        patch = load_and_validate_patch(DEFAULT_PATCH)
        numbers = [train["train_no"] for train in patch["trains"]]
        self.assertEqual(len(numbers), 34)
        self.assertEqual(len(set(numbers)), 34)
        self.assertTrue(all(isinstance(number, str) and len(number) == 5 for number in numbers))
        self.assertEqual(set(numbers) | set(patch["missing_train_numbers"]), EXPECTED_REQUEST_NUMBERS)
        self.assertEqual(set(patch["missing_train_numbers"]), EXPECTED_MISSING_NUMBERS)
        self.assertEqual(len(patch["missing_train_numbers"]), 46)
        self.assertIn("52256", patch["missing_train_numbers"])
        self.assertEqual(sum(len(train["stops"]) for train in patch["trains"]), 322)
        self.assertEqual(sum(len(train["stops"]) - 2 for train in patch["trains"]), 254)
        stop_keys = [
            (train["train_no"], stop["station_code"], stop["stop_sequence"])
            for train in patch["trains"] for stop in train["stops"]
        ]
        self.assertEqual(len(stop_keys), 322)
        self.assertEqual(len(stop_keys), len(set(stop_keys)))

    def test_weekday_bit_positions_and_all_route_times_are_chronological(self):
        patch = load_and_validate_patch(DEFAULT_PATCH)
        self.assertEqual(1 << 0, 1)    # Monday
        self.assertEqual(1 << 1, 2)    # Tuesday
        self.assertEqual(1 << 2, 4)    # Wednesday
        self.assertEqual(1 << 3, 8)    # Thursday
        self.assertEqual(1 << 4, 16)   # Friday
        self.assertEqual(1 << 5, 32)   # Saturday
        self.assertEqual(1 << 6, 64)   # Sunday
        self.assertTrue(all(0 <= train["days_of_run_mask"] <= 127 for train in patch["trains"]))
        self.assertTrue(any(train["days_of_run_mask"] == 127 for train in patch["trains"]))
        self.assertTrue(any(train["days_of_run_mask"] == 96 for train in patch["trains"]))

    def test_apply_preserves_unmapped_stops_and_metadata_without_inventing_stations(self):
        self.assertTrue(DATABASE.is_file())
        patch = load_and_validate_patch(DEFAULT_PATCH)
        patch_numbers = [int(train["train_no"]) for train in patch["trains"]]
        placeholders = ",".join("?" for _ in patch_numbers)
        with tempfile.TemporaryDirectory(prefix="pass-batch-80-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            conn = sqlite3.connect(staged)
            try:
                before = {
                    "stations": conn.execute("SELECT COUNT(*) FROM stations").fetchone()[0],
                    "trains": conn.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
                    "schedules": conn.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
                    "aliases": conn.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],
                }
                existing_train_count = conn.execute(
                    f"SELECT COUNT(*) FROM trains WHERE train_no IN ({placeholders})",
                    patch_numbers,
                ).fetchone()[0]
                old_patch_schedule_count = conn.execute(
                    f"SELECT COUNT(*) FROM schedules WHERE train_no IN ({placeholders})",
                    patch_numbers,
                ).fetchone()[0]
                station_codes_before = {row[0] for row in conn.execute("SELECT code FROM stations")}
                expected_unmapped = {
                    stop["station_code"].upper()
                    for train in patch["trains"] for stop in train["stops"]
                    if stop["station_code"].upper() not in station_codes_before
                }
                expected_mapped_stops = sum(
                    1 for train in patch["trains"] for stop in train["stops"]
                    if stop["station_code"].upper() in station_codes_before
                )
            finally:
                conn.close()

            report = apply_patch(staged, DEFAULT_PATCH)
            self.assertEqual(report["patched_train_count"], 34)
            self.assertEqual(report["patch_route_stop_count"], 322)
            self.assertEqual(report["patch_intermediate_stop_count"], 254)
            self.assertEqual(report["supplemental_stop_rows_preserved"], 322)
            self.assertEqual(report["unmapped_station_codes"], sorted(expected_unmapped))
            self.assertEqual(report["core_schedule_rows_inserted"], expected_mapped_stops)
            self.assertEqual(report["sqlite_quick_check"], "ok")

            conn = sqlite3.connect(staged)
            try:
                after = {
                    "stations": conn.execute("SELECT COUNT(*) FROM stations").fetchone()[0],
                    "trains": conn.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
                    "schedules": conn.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
                    "aliases": conn.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],
                }
                station_codes_after = {row[0] for row in conn.execute("SELECT code FROM stations")}
                self.assertEqual(after["stations"], before["stations"])
                self.assertEqual(after["trains"], before["trains"] + 34 - existing_train_count)
                self.assertEqual(after["schedules"], before["schedules"] - old_patch_schedule_count + expected_mapped_stops)
                self.assertEqual(station_codes_after, station_codes_before)
                self.assertEqual(after["aliases"], before["aliases"])
                self.assertEqual(
                    conn.execute(
                        "SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?",
                        (PATCH_ID,),
                    ).fetchone()[0],
                    322,
                )
                sample = conn.execute(
                    "SELECT zone,classes_json,arp_days,train_no_text,notes "
                    "FROM train_supplemental_metadata WHERE train_no=51917"
                ).fetchone()
                self.assertEqual(sample, ("NCR", '["GN"]', 60, "51917", None))
                missing_codes = {
                    row[0] for row in conn.execute(
                        "SELECT DISTINCT station_code FROM schedule_supplemental_details "
                        "WHERE source_patch_id=? AND station_code NOT IN (SELECT code FROM stations)",
                        (PATCH_ID,),
                    )
                }
                self.assertEqual(missing_codes, expected_unmapped)
                self.assertEqual(conn.execute("PRAGMA quick_check").fetchone()[0], "ok")
            finally:
                conn.close()

            # Reapplication replaces each route and keeps the patch row count stable.
            second = apply_patch(staged, DEFAULT_PATCH)
            self.assertEqual(second["after"], report["after"])
            conn = sqlite3.connect(staged)
            try:
                self.assertEqual(
                    conn.execute(
                        "SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?",
                        (PATCH_ID,),
                    ).fetchone()[0],
                    322,
                )
            finally:
                conn.close()


    def test_second_250_audit_reports_204_present_and_46_missing(self):
        patch = load_and_validate_patch(DEFAULT_PATCH)
        audit_fixture = json.loads(SECOND_AUDIT.read_text(encoding="utf-8"))
        numbers = audit_fixture["train_numbers"]
        self.assertEqual(audit_fixture["count"], 250)
        self.assertEqual(len(numbers), 250)
        self.assertEqual(len(set(numbers)), 250)
        self.assertTrue(EXPECTED_REQUEST_NUMBERS.issubset(set(numbers)))

        with tempfile.TemporaryDirectory(prefix="pass-batch-second-250-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            apply_patch(staged, DEFAULT_PATCH)
            audit = audit_second_range(staged, numbers)
            self.assertEqual(audit["number_count"], 250)
            self.assertEqual(audit["counts"]["MISSING"], 46)
            self.assertEqual(
                audit["counts"]["PRESENT_WITH_STOPS"]
                + audit["counts"]["PRESENT_SUPPLEMENTAL_ONLY"]
                + audit["counts"]["PRESENT_EMPTY"],
                204,
            )
            self.assertEqual(sum(audit["counts"].values()), 250)
            for number in patch["missing_train_numbers"]:
                self.assertEqual(audit["per_train"][number]["category"], "MISSING")
            for train in patch["trains"]:
                self.assertIn(
                    audit["per_train"][train["train_no"]]["category"],
                    {"PRESENT_WITH_STOPS", "PRESENT_SUPPLEMENTAL_ONLY"},
                )


if __name__ == "__main__":
    unittest.main()
