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

    def test_spatial_grid_follows_line_path_instead_of_filling_bounding_box(self):
        edge = (12.0, 77.0, 14.0, 79.0)
        grid = pipeline.build_edge_grid([edge], max_dist_km=2.5)

        # A sampled diagonal occupies tens of path cells, not thousands of
        # cells from the full rectangular bounding box.
        self.assertLess(len(grid), 100)
        empty_corner = (
            int(12.1 // pipeline.GRID_CELL_DEG),
            int(78.9 // pipeline.GRID_CELL_DEG),
        )
        self.assertNotIn(empty_corner, grid)

    def test_spatial_grid_returns_nearby_edges_and_skips_distant_cells(self):
        from array import array

        edges = [
            (12.0, 77.0, 12.1, 77.1),
            (25.0, 90.0, 25.1, 90.1),
        ]
        grid = pipeline.build_edge_grid(edges, max_dist_km=2.5)
        seen = array("I", [0]) * len(edges)

        nearby = list(
            pipeline.grid_candidate_indices(
                grid, 12.05, 77.05, 2.5, seen, marker=1
            )
        )
        self.assertIn(0, nearby)
        self.assertNotIn(1, nearby)

        distant = list(
            pipeline.grid_candidate_indices(
                grid, 18.0, 84.0, 2.5, seen, marker=2
            )
        )
        self.assertEqual([], distant)

    def test_sampled_kdtree_vector_query_snaps_nearby_towers_and_rejects_far_ones(self):
        edge_rows = [
            (12.0, 77.0, 12.01, 77.01),
            (25.0, 90.0, 25.01, 90.01),
        ]
        tree, sample_edge, sample_fraction, source_indices, sampled_edges = (
            pipeline.build_sampled_spatial_kdtree(
                edge_rows,
                sample_spacing_km=0.1,
                india_bounds_only=True,
                label="unit-test HDX edges",
            )
        )
        towers = pipeline.project_latlon_km_numpy(
            pipeline.np.asarray([12.005, 18.0]),
            pipeline.np.asarray([77.005, 84.0]),
        )
        distances, nearest = tree.query(
            towers,
            k=1,
            distance_upper_bound=2.5,
            workers=1,
        )
        self.assertLess(distances[0], 2.5)
        self.assertTrue(pipeline.np.isinf(distances[1]))
        self.assertEqual(0, int(source_indices[sample_edge[nearest[0]]]))
        self.assertGreaterEqual(float(sample_fraction[nearest[0]]), 0.0)
        self.assertLessEqual(float(sample_fraction[nearest[0]]), 1.0)
        self.assertEqual(2, len(edge_rows))
        self.assertEqual(2, len(sampled_edges))

    def test_schedule_segment_index_skips_pure_python_grid_creation(self):
        stations = [
            {"id": 1, "code": "AAA", "name": "Alpha", "lat": 12.0, "lon": 77.0},
            {"id": 2, "code": "BBB", "name": "Beta", "lat": 12.1, "lon": 77.1},
        ]
        schedules = [
            {"train_no": 12345, "station_id": 1, "stop_seq": 1, "distance_km": 0.0},
            {"train_no": 12345, "station_id": 2, "stop_seq": 2, "distance_km": 15.0},
        ]
        segments, grid = pipeline.build_rail_segment_index(stations, schedules, 7.5)
        self.assertEqual(1, len(segments))
        self.assertEqual({}, grid)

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
