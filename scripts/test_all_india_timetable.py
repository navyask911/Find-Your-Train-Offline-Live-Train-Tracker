#!/usr/bin/env python3
"""Offline tests for nationwide timetable normalization, aliasing and route deduplication."""
from __future__ import annotations

import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

from ingest_all_india_timetable import (
    datameet_train_rows,
    ingest_database,
    is_passenger_service,
    route_from_train,
    run_day_mask,
)


def make_v1_database(path: Path) -> None:
    connection = sqlite3.connect(path)
    connection.executescript(
        """
        CREATE TABLE stations (
            id INTEGER PRIMARY KEY NOT NULL,
            code TEXT NOT NULL,
            name TEXT NOT NULL,
            lat REAL NOT NULL,
            lon REAL NOT NULL
        );
        CREATE TABLE trains (
            train_no INTEGER PRIMARY KEY NOT NULL,
            name TEXT NOT NULL,
            run_days INTEGER NOT NULL,
            type TEXT
        );
        CREATE TABLE schedules (
            train_no INTEGER NOT NULL,
            station_id INTEGER NOT NULL,
            stop_seq INTEGER NOT NULL,
            arrival_min INTEGER NOT NULL,
            departure_min INTEGER NOT NULL,
            distance_km REAL NOT NULL,
            platform_hint TEXT,
            PRIMARY KEY(train_no, stop_seq)
        );
        CREATE TABLE coach_layouts (
            train_no INTEGER PRIMARY KEY NOT NULL,
            composition TEXT NOT NULL
        );
        CREATE TABLE platform_data (
            train_no INTEGER NOT NULL,
            station_code TEXT NOT NULL,
            platform_no TEXT NOT NULL,
            source TEXT NOT NULL,
            confidence_count INTEGER NOT NULL,
            last_verified_at INTEGER,
            PRIMARY KEY(train_no, station_code)
        );
        INSERT INTO stations VALUES(1, 'CPT', 'Channapatna', 12.65, 77.20);
        INSERT INTO stations VALUES(2, 'RMGM', 'Ramanagaram', 12.72, 77.28);
        INSERT INTO stations VALUES(3, 'SBC', 'KSR Bengaluru City', 12.98, 77.57);
        INSERT INTO trains VALUES(20676, 'Old Vishwamanava', 127, 'SF');
        INSERT INTO schedules VALUES(20676, 1, 1, 500, 501, 0, NULL);
        INSERT INTO schedules VALUES(20676, 2, 2, 520, 521, 11, NULL);
        INSERT INTO schedules VALUES(20676, 3, 3, 550, 550, 55, NULL);
        PRAGMA user_version=1;
        """
    )
    connection.commit()
    connection.close()


class AllIndiaTimetableTests(unittest.TestCase):
    def test_cpt_sbc_benchmark_contains_all_25_user_supplied_services(self):
        fixture = Path(__file__).resolve().parents[1] / "datasets" / "cpt_sbc_benchmark.json"
        data = json.loads(fixture.read_text(encoding="utf-8"))
        train_numbers = [number for service in data["services"] for number in service["train_numbers"]]
        self.assertTrue(data["complete"])
        self.assertEqual(data["expected_total_services"], 25)
        self.assertEqual(len(train_numbers), 25)
        self.assertEqual(len(set(train_numbers)), 25)
        self.assertLessEqual(len(data["services"]), 25)
        self.assertEqual(data["expected_train_numbers"], 25)
        required = {
            66540: ("MEMU", "CPT", "SBC", "18:08", "19:50"),
            16219: ("Express", "CPT", "SBC", "18:29", "20:10"),
            17290: ("Express", "CPT", "SBC", "18:36", "20:05"),
            16236: ("Express", "CPT", "SBC", "19:32", "21:05"),
            16592: ("Express", "CPT", "SBC", "20:05", "21:40"),
            16227: ("Express", "CPT", "SBC", "21:01", "23:05"),
            66598: ("MEMU", "CPT", "SBC", "21:53", "00:05"),
            # 16022 must remain exactly as it was in the base timetable; no patch row supplied.
            16022: ("Express", "CPT", "SBC", "22:15", "23:45"),
            66554: ("MEMU", "CPT", "SBC", "07:36", "09:15"),
            56231: ("Passenger", "CPT", "SBC", "23:23", "00:35"),
        }
        by_number = {
            number: service for service in data["services"] for number in service["train_numbers"]
        }
        for number, (kind, origin, destination, departure, arrival) in required.items():
            service = by_number[number]
            self.assertEqual(service["type"], kind)
            self.assertEqual(service["from_code"], origin)
            self.assertEqual(service["to_code"], destination)
            self.assertEqual(service["departure"], departure)
            self.assertEqual(service["arrival"], arrival)

    def test_datameet_geojson_and_schedule_rows_become_complete_passenger_routes(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            trains = root / "trains.json"
            schedules = root / "schedules.json"
            stations = root / "stations.json"
            stations.write_text(json.dumps({
                "type": "FeatureCollection",
                "features": [
                    {"type": "Feature", "geometry": {"type": "Point", "coordinates": [77.20, 12.65]},
                     "properties": {"code": "AP", "name": "Ashokapuram"}},
                    {"type": "Feature", "geometry": {"type": "Point", "coordinates": [77.57, 12.98]},
                     "properties": {"code": "SBC", "name": "KSR Bengaluru"}},
                ],
            }), encoding="utf-8")
            trains.write_text(json.dumps({
                "type": "FeatureCollection",
                "features": [{
                    "type": "Feature",
                    "properties": {
                        "number": "66540", "name": "Ashokapuram MEMU", "type": "MEMU",
                        "from_station_code": "AP", "to_station_code": "SBC", "distance": 55,
                    },
                }],
            }), encoding="utf-8")
            schedules.write_text(json.dumps([
                {"id": 1, "train_number": "66540", "station_code": "AP",
                 "station_name": "Ashokapuram", "arrival": "None", "departure": "18:08:00", "day": 1},
                {"id": 2, "train_number": "66540", "station_code": "SBC",
                 "station_name": "KSR Bengaluru", "arrival": "19:50:00", "departure": "None", "day": 1},
            ]), encoding="utf-8")
            stations_map = {
                "AP": {"code": "AP", "name": "Ashokapuram", "lat": 12.65, "lon": 77.20},
                "SBC": {"code": "SBC", "name": "KSR Bengaluru", "lat": 12.98, "lon": 77.57},
            }
            routes = datameet_train_rows(trains, schedules, stations_map)
            self.assertEqual(len(routes), 1)
            self.assertEqual(routes[0]["trainNumber"], "66540")
            self.assertEqual([stop["stationCode"] for stop in routes[0]["completeOrderedRoute"]], ["AP", "SBC"])
            self.assertEqual(routes[0]["completeOrderedRoute"][0]["departureTime"], "18:08:00")
            self.assertEqual(routes[0]["completeOrderedRoute"][1]["arrivalTime"], "19:50:00")
            self.assertEqual(routes[0]["completeOrderedRoute"][-1]["distance"], 55)

    def test_explicit_freight_services_are_excluded(self):
        self.assertFalse(is_passenger_service({"number": "12345", "name": "Goods Freight"}))
        self.assertFalse(is_passenger_service({"number": "12346", "type": "Parcel"}))
        self.assertTrue(is_passenger_service({"number": "66540", "name": "Ashokapuram MEMU", "type": "MEMU"}))

    def test_day_mask_uses_monday_as_low_bit_and_unknown_is_zero(self):
        self.assertEqual(run_day_mask(None), 0)
        self.assertEqual(run_day_mask({"MON": True, "WED": True, "SUN": True}), 0b1000101)
        self.assertEqual(run_day_mask("0100000"), 0b0000010)
        self.assertEqual(run_day_mask("daily"), 127)

    def test_route_normalizes_times_journey_day_and_distance(self):
        directory = {
            "CPT": {"code": "CPT", "name": "Channapatna", "lat": 12.65, "lon": 77.20},
            "SBC": {"code": "SBC", "name": "Bengaluru", "lat": 12.98, "lon": 77.57},
        }
        train = route_from_train(
            {
                "trainNumber": "66536",
                "trainName": "Channapatna MEMU",
                "type": "MEMU",
                "runningDays": {"MON": True, "TUE": True, "WED": True},
                "completeOrderedRoute": [
                    {"sequence": 1, "stationCode": "CPT", "arrivalTime": None,
                     "departureTime": "23:55:00", "journeyDay": 1, "distance": 0},
                    {"sequence": 2, "stationCode": "SBC", "arrivalTime": "00:25:00",
                     "departureTime": None, "journeyDay": 2, "distance": 55},
                ],
            },
            directory,
        )
        self.assertEqual(train["type"], "MEMU")
        self.assertEqual(train["run_days"], 7)
        self.assertEqual(train["stops"][1]["arrival_min"], 1465)
        self.assertEqual(train["stops"][1]["departure_min"], 1465)
        self.assertEqual(train["stops"][-1]["distance_km"], 55)

    def test_import_applies_alias_and_keeps_single_canonical_route(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            db = root / "timetable.db"
            trains = root / "trains.json"
            stations = root / "stations.json"
            aliases = root / "aliases.json"
            make_v1_database(db)
            stations.write_text(json.dumps([
                {"code": "CPT", "name": "Channapatna",
                 "coordinates": {"latitude": 12.65, "longitude": 77.20}},
                {"code": "RMGM", "name": "Ramanagaram",
                 "coordinates": {"latitude": 12.72, "longitude": 77.28}},
                {"code": "SBC", "name": "Bengaluru",
                 "coordinates": {"latitude": 12.98, "longitude": 77.57}},
            ]), encoding="utf-8")
            trains.write_text(json.dumps([
                {
                    "trainNumber": "20676",
                    "trainName": "Vishwamanava SF",
                    "type": "SF",
                    "runningDays": {"MON": True, "TUE": True, "WED": True,
                                    "THU": True, "FRI": True, "SAT": True, "SUN": True},
                    "completeOrderedRoute": [
                        {"sequence": 1, "stationCode": "CPT", "stationName": "CPT",
                         "arrivalTime": "08:19:00", "departureTime": "08:20:00",
                         "journeyDay": 1, "distance": 0},
                        {"sequence": 2, "stationCode": "RMGM", "stationName": "Ramanagaram",
                         "arrivalTime": "08:30:00", "departureTime": "08:31:00",
                         "journeyDay": 1, "distance": 11},
                        {"sequence": 3, "stationCode": "SBC", "stationName": "Bengaluru",
                         "arrivalTime": "09:50:00", "departureTime": None,
                         "journeyDay": 1, "distance": 55},
                    ],
                }
            ]), encoding="utf-8")
            aliases.write_text(json.dumps({
                "aliases": [{
                    "previous_train_no": 20676,
                    "canonical_train_no": 16275,
                    "effective_from": "2027-01-01",
                    "source_url": "https://example.org/railway-notice",
                    "canonical_name": "Vishwamanava Express",
                }]
            }), encoding="utf-8")

            report = ingest_database(db, trains, stations, aliases)
            connection = sqlite3.connect(db)
            try:
                self.assertEqual(connection.execute(
                    "SELECT previous_train_no FROM trains WHERE train_no=16275"
                ).fetchone()[0], 20676)
                self.assertEqual(connection.execute(
                    "SELECT canonical_train_no FROM train_aliases WHERE alias_train_no=20676"
                ).fetchone()[0], 16275)
                self.assertEqual(connection.execute(
                    "SELECT COUNT(*) FROM schedules WHERE train_no=16275"
                ).fetchone()[0], 3)
                self.assertEqual(connection.execute("PRAGMA user_version").fetchone()[0], 2)
                self.assertEqual(connection.execute("PRAGMA quick_check").fetchone()[0], "ok")
            finally:
                connection.close()
            self.assertEqual(report["counts"]["aliases_added"], 1)
            self.assertEqual(report["counts"]["trains_added"], 1)

    def test_alias_clones_legacy_route_if_only_previous_number_exists(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            db = root / "timetable.db"
            trains = root / "trains.json"
            aliases = root / "aliases.json"
            make_v1_database(db)
            trains.write_text("[]", encoding="utf-8")
            aliases.write_text(json.dumps({
                "aliases": [{
                    "previous_train_no": 20676,
                    "canonical_train_no": 16275,
                    "source_url": "https://example.org/railway-notice",
                }]
            }), encoding="utf-8")
            report = ingest_database(db, trains, None, aliases)
            connection = sqlite3.connect(db)
            try:
                self.assertEqual(connection.execute(
                    "SELECT COUNT(*) FROM schedules WHERE train_no=16275"
                ).fetchone()[0], 3)
                self.assertEqual(connection.execute(
                    "SELECT previous_train_no FROM trains WHERE train_no=16275"
                ).fetchone()[0], 20676)
            finally:
                connection.close()
            self.assertEqual(report["counts"]["canonical_clones"], 1)

    def test_rejects_duplicate_or_non_monotonic_route_sequences(self):
        directory = {"CPT": {"code": "CPT", "name": "CPT", "lat": 12.0, "lon": 77.0}}
        with self.assertRaises(ValueError):
            route_from_train({
                "trainNumber": "1",
                "completeOrderedRoute": [
                    {"sequence": 2, "stationCode": "CPT", "departureTime": "08:00", "distance": 0},
                    {"sequence": 1, "stationCode": "CPT", "departureTime": "08:10", "distance": 1},
                ],
            }, directory)


if __name__ == "__main__":
    unittest.main()
