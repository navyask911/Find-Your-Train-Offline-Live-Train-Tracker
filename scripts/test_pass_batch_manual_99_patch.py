#!/usr/bin/env python3
"""Regression tests for the 99-train manually supplied passenger/MEMU schedule patch."""
from __future__ import annotations

import shutil
import sqlite3
import tempfile
import unittest
from pathlib import Path

from apply_pass_batch_manual_99_patch import apply_patch, load_and_validate_patch

ROOT = Path(__file__).resolve().parents[1]
PATCH = ROOT / "scripts" / "data" / "pass_batch_manual_99_patch.json"
DATABASE = ROOT / "android" / "app" / "src" / "main" / "assets" / "timetable.db"
PATCH_ID = "PASS_BATCH_MANUAL_99_2027-01-01"


class Manual99PatchTests(unittest.TestCase):
    def test_patch_is_complete_and_preserves_source_fields(self) -> None:
        patch = load_and_validate_patch(PATCH)
        self.assertEqual(patch["train_count"], 99)
        self.assertEqual(len(patch["trains"]), 99)
        self.assertEqual(patch["stop_count"], 1531)
        self.assertEqual(sum(len(train["stops"]) for train in patch["trains"]), 1531)
        self.assertEqual(len({train["train_no"] for train in patch["trains"]}), 99)
        self.assertEqual(
            len({
                (train["train_no"], stop["station_code"], stop["stop_sequence"])
                for train in patch["trains"] for stop in train["stops"]
            }),
            1531,
        )
        by_number = {train["train_no"]: train for train in patch["trains"]}
        self.assertEqual(by_number["63581"]["train_name"], "BWN RPH MEMU")
        self.assertEqual(by_number["63581"]["origin_code"], "BWN")
        self.assertEqual(by_number["63581"]["destination_code"], "RPH")
        self.assertEqual(len(by_number["63581"]["stops"]), 19)
        self.assertEqual(by_number["63581"]["departure_time"], "08:55")
        self.assertEqual(by_number["63581"]["arrival_time"], "11:25")
        self.assertEqual(by_number["64235"]["days_of_run_mask"], 63)
        self.assertEqual(by_number["64236"]["days_of_run_mask"], 95)
        self.assertTrue(all(train["arp_days"] == 60 for train in patch["trains"]))
        self.assertTrue(all(train["classes"] == ["UNRESERVED"] for train in patch["trains"]))

    def test_import_and_reapplication_are_idempotent_on_a_temp_copy(self) -> None:
        self.assertTrue(DATABASE.is_file(), f"Bundled database missing: {DATABASE}")
        with tempfile.TemporaryDirectory(prefix="fytt-manual-99-") as temp_dir:
            staged_db = Path(temp_dir) / "timetable.db"
            shutil.copy2(DATABASE, staged_db)
            with sqlite3.connect(staged_db) as connection:
                before_stations = connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0]
                before_aliases = connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0]

            first = apply_patch(staged_db, PATCH)
            self.assertEqual(first["patched_train_count"], 99)
            self.assertEqual(first["patch_stop_count"], 1531)
            self.assertEqual(first["supplemental_stop_rows_preserved"], 1531)
            self.assertEqual(first["sqlite_quick_check"], "ok")

            with sqlite3.connect(staged_db) as connection:
                self.assertEqual(connection.execute(
                    "SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?",
                    (PATCH_ID,),
                ).fetchone()[0], 1531)
                self.assertEqual(connection.execute(
                    "SELECT COUNT(*) FROM train_supplemental_metadata WHERE source_patch_id=?",
                    (PATCH_ID,),
                ).fetchone()[0], 99)
                self.assertEqual(connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0], before_stations)
                self.assertEqual(connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0], before_aliases)

                for train in load_and_validate_patch(PATCH)["trains"]:
                    number = int(train["train_no"])
                    self.assertEqual(connection.execute(
                        "SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no=? AND source_patch_id=?",
                        (number, PATCH_ID),
                    ).fetchone()[0], len(train["stops"]))
                    self.assertEqual(connection.execute(
                        "SELECT train_no_text FROM train_supplemental_metadata WHERE train_no=?",
                        (number,),
                    ).fetchone()[0], train["train_no"])

                first_counts = (
                    connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
                    connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0],
                )

            second = apply_patch(staged_db, PATCH)
            self.assertEqual(second["sqlite_quick_check"], "ok")
            with sqlite3.connect(staged_db) as connection:
                second_counts = (
                    connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
                    connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
                    connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0],
                )
                self.assertEqual(second_counts, first_counts)
                self.assertEqual(connection.execute(
                    "SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?",
                    (PATCH_ID,),
                ).fetchone()[0], 1531)
                self.assertEqual(connection.execute("PRAGMA quick_check").fetchone()[0], "ok")


if __name__ == "__main__":
    unittest.main()
