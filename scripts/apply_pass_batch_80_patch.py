#!/usr/bin/env python3
"""Validate and apply the 34 verified records in the partial pass_batch_80 patch."""
from __future__ import annotations

import argparse
import json
import sqlite3
import sys
from pathlib import Path
from typing import Any

from apply_pass_batch_120_patch import ensure_metadata_columns, stop_minutes, table_counts

DEFAULT_PATCH = Path(__file__).resolve().parent / "data" / "pass_batch_80_patch.json"
PATCH_ID = "PASS_BATCH_80_2026-12-31"
EXPECTED_TRAIN_COUNT = 34
EXPECTED_ROUTE_STOP_COUNT = 322
EXPECTED_INTERMEDIATE_STOP_COUNT = 254

# The 80-number request set is preserved exactly as 34 verified records plus
# 46 explicit unresolved numbers. No route is synthesized for an unresolved ID.
EXPECTED_REQUEST_NUMBERS = {
    "51917", "51918", "52001", "52111", "52112", "52145", "52146", "52147",
    "52148", "52149", "52150", "52151", "52152", "52153", "52154", "52155",
    "52156", "52157", "52158", "52159", "52160", "52161", "52162", "52163",
    "52164", "52165", "52166", "52256", "52445", "52446", "52447", "52448",
    "52475", "52476", "52539", "52543", "52546", "52559", "52574", "52588",
    "52590", "52591", "52592", "52593", "52594", "52595", "52596", "52597",
    "52598", "52599", "53005", "53009", "53011", "53013", "53015", "53023",
    "53024", "53025", "53027", "53028", "53031", "53034", "53037", "53038",
    "53051", "53052", "53053", "53054", "53055", "53056", "53075", "53076",
    "53081", "53082", "53092", "53171", "53176", "53182", "53183", "53184",
}
EXPECTED_MISSING_NUMBERS = {
    "52145", "52146", "52147", "52148", "52149", "52150", "52151", "52152",
    "52153", "52154", "52155", "52156", "52157", "52158", "52159", "52160",
    "52161", "52162", "52163", "52164", "52165", "52166", "52256", "52445",
    "52446", "52447", "52448", "52539", "52588", "52592", "53009", "53013",
    "53015", "53027", "53028", "53051", "53053", "53054", "53081", "53082",
    "53092", "53171", "53176", "53182", "53183", "53184",
}
CLOCK_RE = __import__("re").compile(r"^(?:[01]\d|2[0-3]):[0-5]\d$")
TRAIN_NO_RE = __import__("re").compile(r"^\d{5}$")


def _clock(value: Any, label: str) -> None:
    if value is not None and (not isinstance(value, str) or not CLOCK_RE.fullmatch(value)):
        raise ValueError(f"{label} must be null or HH:mm, got {value!r}")


def load_and_validate_patch(path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(patch, dict):
        raise ValueError("Patch root must be a JSON object")
    if patch.get("schema_version") != "1.0" or patch.get("patch_name") != "pass_batch_80_patch":
        raise ValueError("Unexpected partial passenger patch identity or schema version")

    trains = patch.get("trains")
    if not isinstance(trains, list) or len(trains) != EXPECTED_TRAIN_COUNT:
        raise ValueError(f"Expected exactly {EXPECTED_TRAIN_COUNT} verified train records")
    if patch.get("train_count") != EXPECTED_TRAIN_COUNT:
        raise ValueError("Declared train_count must be 34")

    missing = patch.get("missing_train_numbers")
    if not isinstance(missing, list) or any(
        not isinstance(number, str) or not TRAIN_NO_RE.fullmatch(number) for number in missing
    ):
        raise ValueError("missing_train_numbers must contain five-digit strings")
    if len(missing) != 46 or len(set(missing)) != 46 or set(missing) != EXPECTED_MISSING_NUMBERS:
        raise ValueError("The 46 unresolved train numbers must be preserved exactly")
    if "52256" not in missing:
        raise ValueError("52256 must remain unresolved; its day-crossing stop is not representable")

    seen_train_numbers: set[str] = set()
    seen_stop_keys: set[tuple[str, str, int]] = set()
    route_stop_count = 0
    intermediate_stop_count = 0

    for train in trains:
        if not isinstance(train, dict):
            raise ValueError("Every train record must be an object")
        number = train.get("train_no")
        if not isinstance(number, str) or not TRAIN_NO_RE.fullmatch(number):
            raise ValueError(f"train_no must be a five-digit string preserving zeroes: {number!r}")
        if number in seen_train_numbers:
            raise ValueError(f"Duplicate train number: {number}")
        seen_train_numbers.add(number)
        if number in EXPECTED_MISSING_NUMBERS:
            raise ValueError(f"Train {number} appears in both trains and missing_train_numbers")

        for field in (
            "train_name", "train_type", "fare_type", "zone", "origin_code",
            "destination_code", "departure_time", "arrival_time",
            "duration_minutes", "distance_km", "days_of_run_mask", "stops",
        ):
            if field not in train:
                raise ValueError(f"Train {number} is missing required field {field}")
        if not isinstance(train["train_name"], str) or not train["train_name"].strip():
            raise ValueError(f"Train {number} has an empty train name")
        mask = train["days_of_run_mask"]
        if not isinstance(mask, int) or isinstance(mask, bool) or not 0 <= mask <= 127:
            raise ValueError(f"Train {number} has invalid Monday-bit run-day mask {mask!r}")
        for key in ("departure_time", "arrival_time"):
            _clock(train[key], f"Train {number} {key}")
        if not isinstance(train["stops"], list) or len(train["stops"]) < 2:
            raise ValueError(f"Train {number} must have at least origin and destination stops")

        previous_departure: int | None = None
        previous_sequence = 0
        previous_distance = -1.0
        for index, stop in enumerate(train["stops"]):
            route_stop_count += 1
            if index not in (0, len(train["stops"]) - 1):
                intermediate_stop_count += 1
            if not isinstance(stop, dict):
                raise ValueError(f"Train {number} stop must be an object")
            sequence = stop.get("stop_sequence")
            code = stop.get("station_code")
            if not isinstance(sequence, int) or isinstance(sequence, bool) or sequence != previous_sequence + 1:
                raise ValueError(f"Train {number} stop sequence must be contiguous from 1; got {sequence!r}")
            if not isinstance(code, str) or not code.strip():
                raise ValueError(f"Train {number} stop {sequence} has no station_code")
            code = code.strip().upper()
            key = (number, code, sequence)
            if key in seen_stop_keys:
                raise ValueError(f"Duplicate stop key (train_no, station_code, stop_sequence): {key}")
            seen_stop_keys.add(key)
            previous_sequence = sequence

            day = stop.get("day")
            if not isinstance(day, int) or isinstance(day, bool) or day < 1:
                raise ValueError(f"Train {number}/{code} has invalid journey day {day!r}")
            _clock(stop.get("arrival_time"), f"Train {number}/{code} arrival_time")
            _clock(stop.get("departure_time"), f"Train {number}/{code} departure_time")
            distance = stop.get("distance_km")
            if not isinstance(distance, (int, float)) or isinstance(distance, bool) or distance < previous_distance:
                raise ValueError(f"Train {number}/{code} has invalid or decreasing distance_km")
            previous_distance = float(distance)

            arrival, departure = stop_minutes(number, stop)
            if previous_departure is not None and arrival < previous_departure:
                raise ValueError(
                    f"Train {number}/{code} is not chronological: arrival {arrival} "
                    f"precedes previous departure {previous_departure}"
                )
            previous_departure = departure

        if train["stops"][0].get("arrival_time") is not None:
            raise ValueError(f"Train {number} origin arrival must remain null")
        if train["stops"][-1].get("departure_time") is not None:
            raise ValueError(f"Train {number} destination departure must remain null")

    if len(seen_train_numbers) != EXPECTED_TRAIN_COUNT:
        raise ValueError("The patch must contain exactly 34 unique train_no strings")
    if seen_train_numbers | set(missing) != EXPECTED_REQUEST_NUMBERS:
        raise ValueError("The verified and unresolved numbers do not match the original 80-number request")
    if seen_train_numbers & set(missing):
        raise ValueError("A train number is both verified and unresolved")
    if route_stop_count != EXPECTED_ROUTE_STOP_COUNT:
        raise ValueError(
            f"Expected {EXPECTED_ROUTE_STOP_COUNT} total route stops, found {route_stop_count}"
        )
    if intermediate_stop_count != EXPECTED_INTERMEDIATE_STOP_COUNT:
        raise ValueError(
            f"Expected {EXPECTED_INTERMEDIATE_STOP_COUNT} intermediate stops, found {intermediate_stop_count}"
        )
    if patch.get("stop_count") != EXPECTED_INTERMEDIATE_STOP_COUNT:
        raise ValueError("Declared stop_count represents the 254 intermediate stops")

    return patch


def apply_patch(database: Path, patch_path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = load_and_validate_patch(patch_path)
    conn = sqlite3.connect(str(database))
    try:
        tables = {
            row[0] for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")
        }
        required = {
            "stations", "trains", "schedules", "train_aliases",
            "train_supplemental_metadata", "schedule_supplemental_details",
        }
        if required - tables:
            raise RuntimeError(f"timetable.db lacks required tables: {sorted(required - tables)}")

        before = table_counts(conn)
        station_ids = {
            str(code).strip().upper(): int(station_id)
            for station_id, code in conn.execute("SELECT id,code FROM stations")
        }
        ensure_metadata_columns(conn)
        inserted_core_rows = 0
        supplemental_rows = 0
        unmapped_stop_count = 0
        unmapped_station_codes: set[str] = set()
        unmapped_station_names: dict[str, str] = {}

        with conn:
            for train in sorted(patch["trains"], key=lambda item: item["train_no"]):
                train_no_text = train["train_no"]
                number = int(train_no_text)
                alias_ref = conn.execute(
                    "SELECT alias_train_no,canonical_train_no FROM train_aliases "
                    "WHERE alias_train_no=? OR canonical_train_no=? LIMIT 1",
                    (number, number),
                ).fetchone()
                if alias_ref is not None:
                    raise ValueError(f"Train {train_no_text} participates in train alias mapping {alias_ref}")

                conn.execute(
                    """INSERT INTO trains(train_no,name,run_days,type,previous_train_no)
                       VALUES(?,?,?,?,NULL)
                       ON CONFLICT(train_no) DO UPDATE SET
                         name=excluded.name,run_days=excluded.run_days,
                         type=excluded.type,previous_train_no=NULL""",
                    (number, train["train_name"], int(train["days_of_run_mask"]), train["train_type"]),
                )
                conn.execute(
                    """INSERT INTO train_supplemental_metadata(
                         train_no,fare_type,zone,gauge,classes_json,pantry,arp_days,coach_position_json,
                         source_patch_id,train_no_text,notes
                       ) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                       ON CONFLICT(train_no) DO UPDATE SET
                         fare_type=COALESCE(excluded.fare_type,train_supplemental_metadata.fare_type),
                         zone=COALESCE(excluded.zone,train_supplemental_metadata.zone),
                         gauge=COALESCE(excluded.gauge,train_supplemental_metadata.gauge),
                         classes_json=COALESCE(excluded.classes_json,train_supplemental_metadata.classes_json),
                         pantry=COALESCE(excluded.pantry,train_supplemental_metadata.pantry),
                         arp_days=COALESCE(excluded.arp_days,train_supplemental_metadata.arp_days),
                         coach_position_json=COALESCE(excluded.coach_position_json,train_supplemental_metadata.coach_position_json),
                         source_patch_id=excluded.source_patch_id,
                         train_no_text=excluded.train_no_text,
                         notes=COALESCE(excluded.notes,train_supplemental_metadata.notes)""",
                    (
                        number,
                        train.get("fare_type"),
                        train.get("zone"),
                        train.get("gauge"),
                        None if train.get("classes") is None else json.dumps(train["classes"], ensure_ascii=False),
                        None if train.get("pantry") is None else int(bool(train["pantry"])),
                        train.get("arp_days"),
                        None if train.get("coach_position") is None else json.dumps(train["coach_position"], ensure_ascii=False),
                        PATCH_ID,
                        train_no_text,
                        train.get("notes"),
                    ),
                )

                # Idempotent replacement: remove only this train's old route rows.
                conn.execute("DELETE FROM schedules WHERE train_no=?", (number,))
                conn.execute("DELETE FROM schedule_supplemental_details WHERE train_no=?", (number,))

                for stop in train["stops"]:
                    code = stop["station_code"].strip().upper()
                    sequence = int(stop["stop_sequence"])
                    arrival, departure = stop_minutes(train_no_text, stop)
                    station_name = stop.get("station_name")
                    platform = stop.get("platform")
                    conn.execute(
                        """INSERT INTO schedule_supplemental_details(
                             train_no,station_code,stop_sequence,station_name,arrival_time,departure_time,
                             arrival_min,departure_min,halt_min,distance_km,day,platform,source_patch_id
                           ) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                        (
                            number, code, sequence, station_name, stop.get("arrival_time"),
                            stop.get("departure_time"), arrival, departure, stop.get("halt_min"),
                            float(stop["distance_km"]), int(stop["day"]),
                            None if platform is None else str(platform), PATCH_ID,
                        ),
                    )
                    supplemental_rows += 1

                    station_id = station_ids.get(code)
                    if station_id is None:
                        unmapped_stop_count += 1
                        unmapped_station_codes.add(code)
                        if station_name:
                            unmapped_station_names[code] = str(station_name)
                        continue

                    conn.execute(
                        """INSERT INTO schedules(
                             train_no,station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint
                           ) VALUES(?,?,?,?,?,?,?)""",
                        (
                            number, station_id, sequence, arrival, departure,
                            float(stop["distance_km"]),
                            None if platform is None else str(platform),
                        ),
                    )
                    inserted_core_rows += 1

        quick_check = str(conn.execute("PRAGMA quick_check").fetchone()[0])
        if quick_check != "ok":
            raise sqlite3.DatabaseError(f"PRAGMA quick_check failed: {quick_check}")
        return {
            "before": before,
            "after": table_counts(conn),
            "patch_name": patch["patch_name"],
            "patched_train_count": len(patch["trains"]),
            "patch_route_stop_count": route_stop_count(patch),
            "patch_intermediate_stop_count": EXPECTED_INTERMEDIATE_STOP_COUNT,
            "core_schedule_rows_inserted": inserted_core_rows,
            "supplemental_stop_rows_preserved": supplemental_rows,
            "unmapped_station_stop_count": unmapped_stop_count,
            "unmapped_station_codes": sorted(unmapped_station_codes),
            "unmapped_station_names": unmapped_station_names,
            "train_numbers_text_preserved": True,
            "unresolved_train_numbers": patch["missing_train_numbers"],
            "sqlite_quick_check": quick_check,
        }
    finally:
        conn.close()


def route_stop_count(patch: dict[str, Any]) -> int:
    return sum(len(train["stops"]) for train in patch["trains"])


def audit_second_range(database: Path, numbers: list[str]) -> dict[str, Any]:
    """Audit the fixed 250-number second batch, including the 80 partial-patch targets."""
    if not isinstance(numbers, list) or len(numbers) != 250:
        raise ValueError("Second-batch audit fixture must contain exactly 250 train numbers")
    if any(not isinstance(raw, str) or not TRAIN_NO_RE.fullmatch(raw) for raw in numbers):
        raise ValueError("Second-batch audit numbers must be five-digit strings")
    if len(set(numbers)) != 250:
        raise ValueError("Second-batch audit fixture contains duplicate train numbers")
    if any(not 51881 <= int(raw) <= 53184 for raw in numbers):
        raise ValueError("Second-batch audit numbers must be within 51881-53184")
    if not EXPECTED_REQUEST_NUMBERS.issubset(set(numbers)):
        raise ValueError("Second-batch audit fixture must include all 80 pass_batch_80 request numbers")

    conn = sqlite3.connect(str(database))
    try:
        train_rows = {
            int(row[0]) for row in conn.execute("SELECT train_no FROM trains")
        }
        core_counts = {
            int(no): int(count) for no, count in
            conn.execute("SELECT train_no,COUNT(*) FROM schedules GROUP BY train_no")
        }
        detail_counts = {
            int(no): int(count) for no, count in
            conn.execute("SELECT train_no,COUNT(*) FROM schedule_supplemental_details GROUP BY train_no")
        }
        categories: dict[str, list[str]] = {
            "PRESENT_WITH_STOPS": [],
            "PRESENT_SUPPLEMENTAL_ONLY": [],
            "PRESENT_EMPTY": [],
            "MISSING": [],
        }
        per_train: dict[str, dict[str, int | str]] = {}
        for raw in sorted(numbers):
            numeric = int(raw)
            core = core_counts.get(numeric, 0)
            details = detail_counts.get(numeric, 0)
            if numeric not in train_rows:
                category = "MISSING"
            elif core >= 2:
                category = "PRESENT_WITH_STOPS"
            elif details >= 2:
                category = "PRESENT_SUPPLEMENTAL_ONLY"
            else:
                category = "PRESENT_EMPTY"
            categories[category].append(raw)
            per_train[raw] = {
                "category": category,
                "core_schedule_rows": core,
                "supplemental_detail_rows": details,
            }

        counts = {key: len(value) for key, value in categories.items()}
        present_count = sum(
            counts[key] for key in
            ("PRESENT_WITH_STOPS", "PRESENT_SUPPLEMENTAL_ONLY", "PRESENT_EMPTY")
        )
        if sum(counts.values()) != 250 or counts["MISSING"] != 46 or present_count != 204:
            raise RuntimeError(f"Second 250-train audit expected 204 present / 46 missing; observed {counts}")
        return {
            "range": "51881-53184",
            "number_count": len(numbers),
            "counts": counts,
            "categories": categories,
            "per_train": per_train,
        }
    finally:
        conn.close()

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path, required=True)
    parser.add_argument("--patch", type=Path, default=DEFAULT_PATCH)
    parser.add_argument("--report", type=Path, default=None)
    args = parser.parse_args()
    result = apply_patch(args.database, args.patch)
    output = json.dumps(result, ensure_ascii=False, indent=2)
    print(output)
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(output + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"[pass-batch-80] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
