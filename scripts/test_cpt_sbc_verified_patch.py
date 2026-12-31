#!/usr/bin/env python3
"""Regression tests for the verified CPT-SBC patch importer and 25-number audit."""
from __future__ import annotations

import json
import shutil
import sqlite3
import tempfile
import unittest
from pathlib import Path

from apply_cpt_sbc_verified_patch import apply_patch, load_and_validate_patch
from ingest_all_india_timetable import run_corridor_benchmark, validate_complete_corridor_benchmark

ROOT = Path(__file__).resolve().parents[1]
PATCH = ROOT / "scripts" / "data" / "cpt_sbc_verified_patch.json"
DATABASE = ROOT / "android" / "app" / "src" / "main" / "assets" / "timetable.db"
BENCHMARK = ROOT / "datasets" / "cpt_sbc_benchmark.json"


class VerifiedCptSbcPatchTests(unittest.TestCase):
    def test_fixture_contract_and_day_masks(self):
        patch = load_and_validate_patch(PATCH)
        self.assertEqual(len(patch["trains"]), 24)
        self.assertEqual(sum(len(t["stops"]) for t in patch["trains"]), 580)
        self.assertEqual(patch["aliases"], {"16123": "20623", "16275": "20676"})
        self.assertEqual(patch["missing_train_numbers"], [])
        trains = {str(t["train_no"]): t for t in patch["trains"]}
        self.assertEqual(trains["17290"]["days_of_run_mask"], 34)
        self.assertEqual(trains["66540"]["days_of_run_mask"], 112)
        self.assertEqual(trains["20676"]["days_of_run_mask"], 127)
        self.assertEqual(trains["16022"]["days_of_run_mask"], 127)
        self.assertEqual(trains["66554"]["days_of_run_mask"], 127)
        self.assertEqual(len(trains["16022"]["stops"]), 23)
        self.assertEqual(len(trains["66554"]["stops"]), 24)
        dmm = next(s for s in trains["17290"]["stops"] if s["station_code"] == "DMM")
        self.assertEqual((dmm["stop_sequence"], dmm["day"], dmm["arrival_time"], dmm["departure_time"]), (10, 1, "23:58", "00:03"))

    def test_apply_replaces_routes_preserves_supplemental_fields_and_audits(self):
        self.assertTrue(DATABASE.is_file(), f"bundled database missing: {DATABASE}")
        with tempfile.TemporaryDirectory(prefix="cpt-sbc-patch-test-") as temp:
            staged = Path(temp) / "timetable.db"
            shutil.copy2(DATABASE, staged)
            connection = sqlite3.connect(staged)
            try:
                before_16022 = connection.execute(
                    "SELECT train_no,name,run_days,type FROM trains WHERE train_no=16022"
                ).fetchall()
                before_16022_stops = connection.execute(
                    "SELECT station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint "
                    "FROM schedules WHERE train_no=16022 ORDER BY stop_seq"
                ).fetchall()
                before_66554 = connection.execute(
                    "SELECT train_no,name,run_days,type FROM trains WHERE train_no=66554"
                ).fetchall()
                before_66554_stops = connection.execute(
                    "SELECT station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint "
                    "FROM schedules WHERE train_no=66554 ORDER BY stop_seq"
                ).fetchall()
            finally:
                connection.close()

            report = apply_patch(staged, PATCH)
            self.assertEqual(report["verified_records"], 24)
            self.assertEqual(report["verified_stop_rows"], 580)
            self.assertEqual(report["supplemental_stop_rows_preserved"], 548)
            self.assertEqual(report["sqlite_quick_check"], "ok")

            connection = sqlite3.connect(staged)
            try:
                after_16022 = connection.execute(
                    "SELECT train_no,name,run_days,type FROM trains WHERE train_no=16022"
                ).fetchall()
                after_16022_stops = connection.execute(
                    "SELECT station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint "
                    "FROM schedules WHERE train_no=16022 ORDER BY stop_seq"
                ).fetchall()
                self.assertEqual(len(before_16022), 1)
                self.assertEqual(after_16022, before_16022)
                self.assertEqual(after_16022_stops, before_16022_stops)
                self.assertGreater(len(after_16022_stops), 0)
                self.assertEqual(report["existing_16022_rows"], 1)

                after_66554 = connection.execute(
                    "SELECT train_no,name,run_days,type FROM trains WHERE train_no=66554"
                ).fetchall()
                after_66554_stops = connection.execute(
                    "SELECT station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint "
                    "FROM schedules WHERE train_no=66554 ORDER BY stop_seq"
                ).fetchall()
                self.assertEqual(len(before_66554), 1)
                self.assertEqual(after_66554, before_66554)
                self.assertEqual(after_66554_stops, before_66554_stops)
                self.assertEqual(after_66554[0][2], 127)
                self.assertEqual(
                    connection.execute(
                        "SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no=16022"
                    ).fetchone()[0], 23
                )
                self.assertEqual(
                    connection.execute(
                        "SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no=66554"
                    ).fetchone()[0], 24
                )
                zones = dict(connection.execute(
                    "SELECT train_no,zone FROM train_supplemental_metadata WHERE train_no IN (16022,66554)"
                ))
                self.assertEqual(zones, {16022: "SR", 66554: "SWR"})
                # Exact CPT departures and SBC arrivals from the appended source records.
                self.assertEqual(
                    connection.execute(
                        "SELECT departure_min FROM schedule_supplemental_details "
                        "WHERE train_no=16022 AND station_code='CPT' AND stop_sequence=6"
                    ).fetchone()[0], 22 * 60 + 15
                )
                self.assertEqual(
                    connection.execute(
                        "SELECT arrival_min FROM schedule_supplemental_details "
                        "WHERE train_no=16022 AND station_code='SBC' AND stop_sequence=9"
                    ).fetchone()[0], 23 * 60 + 45
                )
                self.assertEqual(
                    connection.execute(
                        "SELECT departure_min FROM schedule_supplemental_details "
                        "WHERE train_no=66554 AND station_code='CPT' AND stop_sequence=15"
                    ).fetchone()[0], 7 * 60 + 36
                )
                self.assertEqual(
                    connection.execute(
                        "SELECT arrival_min FROM schedule_supplemental_details "
                        "WHERE train_no=66554 AND station_code='SBC' AND stop_sequence=24"
                    ).fetchone()[0], 9 * 60 + 15
                )

                aliases = dict(connection.execute(
                    "SELECT alias_train_no,canonical_train_no FROM train_aliases "
                    "WHERE alias_train_no IN (16123,16275)"
                ))
                self.assertEqual(aliases, {16123: 20623, 16275: 20676})
                self.assertEqual(
                    connection.execute("SELECT run_days FROM trains WHERE train_no=17290").fetchone()[0], 34
                )
                self.assertEqual(
                    connection.execute("SELECT run_days FROM trains WHERE train_no=66540").fetchone()[0], 112
                )
                # Arrival is on Day 1; the departure clock rolls to Day 2, then ATP follows.
                dmm = connection.execute(
                    "SELECT arrival_min,departure_min,day,halt_min FROM schedule_supplemental_details "
                    "WHERE train_no=17290 AND station_code='DMM' AND stop_sequence=10"
                ).fetchone()
                atp = connection.execute(
                    "SELECT arrival_min,day FROM schedule_supplemental_details "
                    "WHERE train_no=17290 AND station_code='ATP' AND stop_sequence=11"
                ).fetchone()
                self.assertEqual(dmm, (23 * 60 + 58, 24 * 60 + 3, 1, 5))
                self.assertEqual(atp, (24 * 60 + 33, 2))
                # These station details remain intact even when the base directory lacks coordinates.
                self.assertEqual(
                    connection.execute(
                        "SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id='CPT_SBC_25_VERIFIED_2026-12-31' AND station_code IN ('KLBG','SMVB')"
                    ).fetchone()[0], 3
                )
                metadata = connection.execute(
                    "SELECT fare_type,zone,gauge,classes_json,pantry,arp_days,coach_position_json "
                    "FROM train_supplemental_metadata WHERE train_no=20676"
                ).fetchone()
                self.assertEqual(metadata[1:3], ("SWR", "Broad Gauge"))
                self.assertIn("GN", json.loads(metadata[3]))
                self.assertEqual(metadata[4:6], (0, 60))
                self.assertTrue(json.loads(metadata[6]))
                benchmark = run_corridor_benchmark(connection, BENCHMARK)
                validate_complete_corridor_benchmark(benchmark)
                self.assertEqual(benchmark["train_numbers_checked"], 25)
                self.assertEqual(len(benchmark["pass_train_numbers"]), 25)
                self.assertEqual(benchmark["missing_train_numbers"], [])
                self.assertEqual(benchmark["timing_mismatch_train_numbers"], [])
            finally:
                connection.close()


if __name__ == "__main__":
    unittest.main()
