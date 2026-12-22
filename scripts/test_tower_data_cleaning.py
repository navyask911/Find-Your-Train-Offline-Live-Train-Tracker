#!/usr/bin/env python3
"""Unit tests for the Kaggle/OpenCelliD tower-cleaning helpers."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import build_databases as pipeline


class TowerCleaningTests(unittest.TestCase):
    def test_operator_aliases_and_retired_flags(self):
        self.assertEqual(pipeline.normalize_tower_operator("AirTel"), ("Airtel", False))
        self.assertEqual(
            pipeline.normalize_tower_operator("Airtel (Old TATA DOCOMO)"),
            ("Airtel", False),
        )
        self.assertEqual(
            pipeline.normalize_tower_operator("Reliance (Used for Jio in some area)"),
            ("Jio", False),
        )
        self.assertEqual(
            pipeline.normalize_tower_operator("Vi (Vodafone Idea)"),
            ("Vi", False),
        )
        self.assertEqual(
            pipeline.normalize_tower_operator("AIRCEL (Not in Use)"),
            ("AIRCEL", True),
        )

    def test_circle_aliases(self):
        self.assertEqual(pipeline.normalize_tower_circle("Karnataka (Bangalore)"), "Karnataka")
        self.assertEqual(pipeline.normalize_tower_circle("Bihar/Jharkhand"), "Bihar & Jharkhand")
        self.assertEqual(
            pipeline.normalize_tower_circle("Madhya Pradesh & Chattishgarh"),
            "Madhya Pradesh & Chhattisgarh",
        )

    def test_radio_generation_mapping(self):
        self.assertEqual(pipeline.normalize_tower_radio("GSM"), "2G")
        self.assertEqual(pipeline.normalize_tower_radio("UMTS"), "3G")
        self.assertEqual(pipeline.normalize_tower_radio("LTE"), "4G")
        self.assertEqual(pipeline.normalize_tower_radio("NR"), "5G")
        self.assertEqual(pipeline.normalize_tower_radio("CDMA"), "CDMA")

    def test_quantile_interpolates_and_filters_extreme_values(self):
        from array import array
        values = array("d", [0, 1, 2, 3, 4, 1000])
        self.assertAlmostEqual(pipeline._quantile(values, 0.01), 0.05)
        self.assertAlmostEqual(pipeline._quantile(values, 0.99), 950.2)

    def test_loads_exact_mcc_mnc_mapping_schema(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "MCC-MNC India.csv"
            path.write_text(
                "mcc,mnc,operator,circle\n"
                "404,2,AirTel,Punjab\n"
                "405,1,Reliance (Used for Jio in some area),Andhra Pradesh and Telangana\n",
                encoding="utf-8",
            )
            mapping = pipeline.load_mcc_mnc_mapping(path)
        self.assertEqual(mapping[(404, 2)]["operator"], "Airtel")
        self.assertEqual(mapping[(404, 2)]["circle"], "Punjab")
        self.assertEqual(mapping[(405, 1)]["operator"], "Jio")

    def test_parses_exact_kaggle_tower_columns_and_quality_fields(self):
        header = [
            "radio", "mcc", "net", "area", "cell", "unit", "long", "lat",
            "range", "samples", "changeable", "created", "updated", "averageSignal",
        ]
        columns = pipeline._tower_csv_columns(header)
        record = pipeline._parse_tower_record(
            ["LTE", "404", "2", "123", "4567", "0", "77.59", "12.97",
             "1200", "8", "0", "1600000000", "1700000000", "-95"],
            columns,
        )
        self.assertIsNotNone(record)
        self.assertEqual(record["mcc"], 404)
        self.assertEqual(record["mnc"], 2)
        self.assertEqual(record["lac"], 123)
        self.assertEqual(record["cid"], 4567)
        self.assertEqual(record["range_m"], 1200.0)
        self.assertEqual(record["samples"], 8)
        self.assertEqual(record["changeable"], 0)
        self.assertEqual(record["radio"], "LTE")

    def test_kaggle_header_aliases_include_long_coordinate(self):
        columns = pipeline._tower_csv_columns(
            ["radio", "mcc", "net", "area", "cell", "unit", "long", "lat", "range", "samples"]
        )
        self.assertEqual(columns["lon"], 6)
        self.assertEqual(columns["lat"], 7)
        self.assertEqual(columns["range_m"], 8)
        self.assertEqual(columns["samples"], 9)


if __name__ == "__main__":
    unittest.main()
