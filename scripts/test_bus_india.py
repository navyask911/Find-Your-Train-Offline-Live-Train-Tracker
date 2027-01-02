#!/usr/bin/env python3
"""Synthetic-only regression tests for the Bus India database builder."""
from __future__ import annotations

import csv
import json
import sqlite3
import tempfile
import unittest
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_bus_db as bus


class BusIndiaBuilderTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="bus-india-tests-")
        self.root = Path(self.temp.name)
        self.seed = self.root / "seed"
        self.db = self.root / "bus_india.db"
        self.manifest = self.root / "bus_manifest.json"
        self.seed.mkdir()

    def tearDown(self):
        self.temp.cleanup()

    def write_csv(self, path: Path, rows):
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("w", newline="", encoding="utf-8") as handle:
            writer = csv.DictWriter(handle, fieldnames=list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)

    def good_source(self, source_code="fixture"):
        src = self.seed / source_code
        src.mkdir()
        (src / "source.json").write_text(json.dumps({
            "source_code": source_code,
            "source_name": "Synthetic test fixture only",
            "source_url": "https://example.invalid/test-fixture",
            "source_format": "CSV",
            "license_name": "CC0-1.0 (test fixture only)",
            "attribution_text": "Synthetic test records; not production data.",
            "redistribution_allowed": True
        }), encoding="utf-8")
        self.write_csv(src / "operators.csv", [{"operator_code":"FIXTURE","operator_name":"Fixture Transit","operator_type":"SRTC","state":"Karnataka"}])
        self.write_csv(src / "stops.csv", [
            {"stop_id":"A","stop_name":"Alpha Bus Stand","city":"Test City","state":"Karnataka","lat":"","lng":"","is_major_hub":"1"},
            {"stop_id":"B","stop_name":"Beta Bus Stand","city":"Other City","state":"Karnataka","lat":"","lng":"","is_major_hub":"0"},
            {"stop_id":"C","stop_name":"Gamma Bus Stand","city":"Other City","state":"Karnataka","lat":"","lng":"","is_major_hub":"0"}
        ])
        self.write_csv(src / "routes.csv", [{"route_id":"R1","operator_code":"FIXTURE","route_name":"Alpha to Gamma","origin_stop_id":"A","destination_stop_id":"C","bus_type":"EXPRESS","days_of_run":"MON,WED,FRI"}])
        self.write_csv(src / "trips.csv", [{"trip_id":"T1","route_id":"R1","days_of_run":"MON,WED,FRI"}])
        self.write_csv(src / "schedules.csv", [
            {"trip_id":"T1","stop_id":"A","stop_sequence":"1","arrival_time":"22:30:00","departure_time":"22:35:00"},
            {"trip_id":"T1","stop_id":"B","stop_sequence":"2","arrival_time":"24:15:00","departure_time":"24:20:00"},
            {"trip_id":"T1","stop_id":"C","stop_sequence":"3","arrival_time":"26:05:00","departure_time":""}
        ])
        return src

    def test_schema_constraints_foreign_keys_and_empty_scaffold(self):
        result = bus.build(self.seed, self.db, self.manifest)
        self.assertEqual(result["coverage"], {"operators":0,"stops":0,"routes":0,"trips":0,"stop_time_records":0})
        conn = sqlite3.connect(self.db)
        try:
            self.assertEqual(conn.execute("PRAGMA quick_check").fetchone()[0], "ok")
            self.assertEqual(conn.execute("PRAGMA foreign_key_check").fetchall(), [])
            tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            self.assertTrue({"bus_meta","bus_sources","bus_operators","bus_stops","bus_routes","bus_trips","bus_schedules","bus_stops_fts"}.issubset(tables))
            with self.assertRaises(sqlite3.IntegrityError):
                conn.execute("INSERT INTO bus_stops(stop_key,stop_name,city,state,lat,lng) VALUES('bad','Bad','X','Y',91,12)")
        finally:
            conn.close()

    def test_import_dedup_fts_and_overnight_day_offset(self):
        self.good_source()
        result = bus.build(self.seed, self.db, self.manifest)
        conn = sqlite3.connect(self.db)
        try:
            self.assertEqual(result["coverage"], {"operators":1,"stops":3,"routes":1,"trips":1,"stop_time_records":3})
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_stops WHERE stop_key='karnataka|test-city|alpha-bus-stand'").fetchone()[0], 1)
            self.assertEqual(conn.execute("SELECT day_offset FROM bus_schedules WHERE stop_sequence=2").fetchone()[0], 1)
            self.assertEqual(conn.execute("SELECT arrival_time,day_offset FROM bus_schedules WHERE stop_sequence=3").fetchone(), ("02:05",1))
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_stops_fts WHERE bus_stops_fts MATCH 'Alpha'").fetchone()[0], 1)
            conn.execute("UPDATE bus_stops SET stop_name='Alpha Central' WHERE stop_key='karnataka|test-city|alpha-bus-stand'")
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_stops_fts WHERE bus_stops_fts MATCH 'Central'").fetchone()[0], 1)
            self.assertEqual(conn.execute("SELECT lat,lng FROM bus_stops WHERE stop_key='karnataka|test-city|alpha-bus-stand'").fetchone(), (None,None))
            conn.execute("DELETE FROM bus_stops WHERE stop_key='karnataka|other-city|gamma-bus-stand'")
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_stops_fts WHERE bus_stops_fts MATCH 'Gamma'").fetchone()[0], 0)
        finally:
            conn.close()

    def test_deduplicates_same_stop_from_independent_sources(self):
        self.good_source("first")
        second = self.seed / "second"
        second.mkdir()
        (second / "source.json").write_text(json.dumps({
            "source_code":"second","source_name":"Second fixture","source_url":"https://example.invalid/2",
            "source_format":"CSV","license_name":"CC0-1.0","attribution_text":"Synthetic only","redistribution_allowed":True
        }), encoding="utf-8")
        self.write_csv(second / "stops.csv", [{"stop_id":"A2","stop_name":"  Alpha   Bus Stand ","city":"Test City","state":"Karnataka","lat":"","lng":""}])
        bus.build(self.seed, self.db, self.manifest)
        conn = sqlite3.connect(self.db)
        try:
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_stops WHERE stop_name='Alpha Bus Stand'").fetchone()[0], 1)
        finally:
            conn.close()

    def test_noncontiguous_sequence_rolls_back_source_and_preserves_previous_data(self):
        self.good_source()
        bus.build(self.seed, self.db, self.manifest)
        src = self.seed / "fixture"
        rows = [
            {"trip_id":"T1","stop_id":"A","stop_sequence":"1","arrival_time":"","departure_time":"22:35"},
            {"trip_id":"T1","stop_id":"B","stop_sequence":"3","arrival_time":"24:15","departure_time":""},
            {"trip_id":"T1","stop_id":"C","stop_sequence":"4","arrival_time":"26:05","departure_time":""}
        ]
        self.write_csv(src / "schedules.csv", rows)
        bus.build(self.seed, self.db, self.manifest)
        conn = sqlite3.connect(self.db)
        try:
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_routes").fetchone()[0], 1)
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_schedules").fetchone()[0], 3)
            status, error = conn.execute("SELECT source_status,last_error FROM bus_sources WHERE source_code='fixture'").fetchone()
            self.assertEqual(status, "STALE")
            self.assertIn("non-contiguous", error)
        finally:
            conn.close()

    def test_missing_source_times_remain_null_without_interpolation(self):
        src = self.good_source()
        rows = [
            {"trip_id":"T1","stop_id":"A","stop_sequence":"1","arrival_time":"","departure_time":""},
            {"trip_id":"T1","stop_id":"B","stop_sequence":"2","arrival_time":"","departure_time":""},
            {"trip_id":"T1","stop_id":"C","stop_sequence":"3","arrival_time":"","departure_time":""}
        ]
        self.write_csv(src / "schedules.csv", rows)
        bus.build(self.seed, self.db, self.manifest)
        conn = sqlite3.connect(self.db)
        try:
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_schedules").fetchone()[0], 3)
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM bus_schedules WHERE arrival_time IS NULL AND departure_time IS NULL").fetchone()[0], 3)
        finally:
            conn.close()

    def test_missing_redistribution_permission_refuses_source_without_import(self):
        src = self.good_source()
        config = json.loads((src / "source.json").read_text(encoding="utf-8"))
        config["redistribution_allowed"] = False
        (src / "source.json").write_text(json.dumps(config), encoding="utf-8")
        result = bus.build(self.seed, self.db, self.manifest)
        self.assertEqual(result["coverage"]["operators"], 0)
        conn = sqlite3.connect(self.db)
        try:
            status = conn.execute("SELECT source_status FROM bus_sources WHERE source_code='fixture'").fetchone()[0]
            self.assertEqual(status, "ERROR")
        finally:
            conn.close()


if __name__ == "__main__":
    unittest.main(verbosity=2)
