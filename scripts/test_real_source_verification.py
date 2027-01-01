#!/usr/bin/env python3
"""Tests for real-source-only offline database verification."""
from __future__ import annotations
import sqlite3
import tempfile
import unittest
from pathlib import Path
import verify_databases as verifier

class RealSourceVerificationTests(unittest.TestCase):
    def valid_manifest(self):
        return {
            "cell_towers_source": "KaggleHub sachinxshrivastav/mobile-network-coverage-india",
            "data_provenance": {
                "stations": "DataMeet stations.json (CC0)",
                "trains": "DataMeet trains.json (CC0)",
                "schedules": "DataMeet schedules.json (CC0)",
                "train_number_aliases": (
                    "Reviewed SWR/SR and reputable press notices in datasets/train_aliases.json"
                ),
                "railway_geometry": "HOT/OSM India railway linework via HDX",
                "cell_towers": "KaggleHub sachinxshrivastav/mobile-network-coverage-india",
                "demo_data": False, "seed_data": False, "synthetic_data": False,
            },
        }

    def test_accepts_explicit_real_source_manifest(self):
        verifier.validate_manifest_provenance(self.valid_manifest())

    def test_rejects_seed_flag_in_manifest(self):
        manifest = self.valid_manifest()
        manifest["data_provenance"]["seed_data"] = True
        with self.assertRaisesRegex(RuntimeError, "seed_data"):
            verifier.validate_manifest_provenance(manifest)

    def test_rejects_demo_tower_source(self):
        manifest = self.valid_manifest()
        manifest["cell_towers_source"] = "bundled demo fingerprints"
        manifest["data_provenance"]["cell_towers"] = "bundled demo fingerprints"
        with self.assertRaisesRegex(RuntimeError, "forbidden"):
            verifier.validate_manifest_provenance(manifest)

    def test_rejects_tagged_database_rows(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "timetable.db"
            connection = sqlite3.connect(path)
            connection.execute("CREATE TABLE stations (id INTEGER PRIMARY KEY, code TEXT, name TEXT)")
            connection.execute("INSERT INTO stations (id, code, name) VALUES (1, 'D001', 'Sample Demo Station')")
            connection.commit()
            connection.close()
            with self.assertRaisesRegex(RuntimeError, "forbidden"):
                verifier.reject_tagged_rows(path)

if __name__ == "__main__":
    unittest.main()
