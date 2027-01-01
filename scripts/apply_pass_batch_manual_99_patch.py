#!/usr/bin/env python3
"""Apply the manually verified 99-train manually supplied passenger/MEMU patch to timetable.db."""
from __future__ import annotations

import argparse
import json
import re
import sqlite3
from pathlib import Path
from typing import Any

DEFAULT_PATCH = Path(__file__).resolve().parent / "data" / "pass_batch_manual_99_patch.json"
PATCH_ID = "PASS_BATCH_MANUAL_99_2027-01-01"
EXPECTED_TRAINS = 99
EXPECTED_STOPS = 1531
CLOCK = re.compile(r"^(?:[01]\d|2[0-3]):[0-5]\d$")
TRAIN_NO = re.compile(r"^\d{5}$")


def clock_minutes(value: str | None) -> int | None:
    if value is None:
        return None
    if not isinstance(value, str) or not CLOCK.fullmatch(value):
        raise ValueError(f"Invalid HH:mm time: {value!r}")
    hour, minute = (int(part) for part in value.split(":"))
    return hour * 60 + minute


def table_counts(conn: sqlite3.Connection) -> dict[str, int]:
    return {
        "stations": int(conn.execute("SELECT COUNT(*) FROM stations").fetchone()[0]),
        "trains": int(conn.execute("SELECT COUNT(*) FROM trains").fetchone()[0]),
        "schedule_rows": int(conn.execute("SELECT COUNT(*) FROM schedules").fetchone()[0]),
        "aliases": int(conn.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0]),
    }


def stop_minutes(train_no: str, stop: dict[str, Any]) -> tuple[int, int]:
    day = stop.get("day")
    if not isinstance(day, int) or isinstance(day, bool) or day < 1:
        raise ValueError(f"Train {train_no} has an invalid stop day: {day!r}")
    arr_clock = clock_minutes(stop.get("arrival_time"))
    dep_clock = clock_minutes(stop.get("departure_time"))
    if arr_clock is None and dep_clock is None:
        raise ValueError(f"Train {train_no} stop {stop.get('stop_sequence')} has no time")
    arrival = None if arr_clock is None else (day - 1) * 1440 + arr_clock
    departure = None if dep_clock is None else (day - 1) * 1440 + dep_clock
    # A stop may arrive before midnight and depart after midnight on the following day.
    if arrival is not None and departure is not None and departure < arrival:
        departure += 1440
    arrival = departure if arrival is None else arrival
    departure = arrival if departure is None else departure
    halt = stop.get("halt_min")
    if halt is not None:
        if not isinstance(halt, int) or isinstance(halt, bool) or halt < 0:
            raise ValueError(f"Train {train_no} has invalid halt_min {halt!r}")
        if departure - arrival != halt:
            raise ValueError(
                f"Train {train_no} stop {stop.get('stop_sequence')} halt_min {halt} "
                f"does not match {departure - arrival} minutes"
            )
    return int(arrival), int(departure)


def load_and_validate_patch(path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = json.loads(path.read_text(encoding="utf-8"))
    if patch.get("schema_version") != "1.0" or patch.get("patch_name") != "pass_batch_manual_99_patch":
        raise ValueError("Unexpected passenger/MEMU patch identity or schema version")
    if patch.get("missing_train_numbers") != []:
        raise ValueError("The manual patch must have missing_train_numbers: []")
    trains = patch.get("trains")
    if not isinstance(trains, list) or len(trains) != EXPECTED_TRAINS:
        raise ValueError(f"Expected exactly {EXPECTED_TRAINS} train records")
    if patch.get("train_count") != EXPECTED_TRAINS:
        raise ValueError("Declared train_count does not match the patch")

    seen_train_numbers: set[str] = set()
    seen_stop_keys: set[tuple[str, str, int]] = set()
    total_stops = 0
    for train in trains:
        number = train.get("train_no")
        if not isinstance(number, str) or not TRAIN_NO.fullmatch(number):
            raise ValueError(f"Train number must be a five-digit string preserving zeroes: {number!r}")
        if number in seen_train_numbers:
            raise ValueError(f"Duplicate train number: {number}")
        seen_train_numbers.add(number)
        for field in ("train_name", "train_type", "zone", "days_of_run_mask", "stops"):
            if field not in train:
                raise ValueError(f"Train {number} is missing required field {field}")
        mask = train["days_of_run_mask"]
        if not isinstance(mask, int) or isinstance(mask, bool) or not 0 <= mask <= 127:
            raise ValueError(f"Train {number} has invalid Monday-bit run mask {mask!r}")
        if not isinstance(train["stops"], list) or len(train["stops"]) < 2:
            raise ValueError(f"Train {number} must have at least two stop records")

        last_sequence = 0
        last_distance = -1.0
        previous_departure: int | None = None
        for stop in train["stops"]:
            total_stops += 1
            sequence = stop.get("stop_sequence")
            code = stop.get("station_code")
            if not isinstance(sequence, int) or isinstance(sequence, bool) or sequence <= last_sequence:
                raise ValueError(f"Train {number} has non-increasing stop_sequence {sequence!r}")
            if not isinstance(code, str) or not code.strip():
                raise ValueError(f"Train {number} stop {sequence} has no station_code")
            code = code.strip().upper()
            last_sequence = sequence
            key = (number, code, sequence)
            if key in seen_stop_keys:
                raise ValueError(f"Duplicate stop key (train_no, station_code, stop_sequence): {key}")
            seen_stop_keys.add(key)

            distance = stop.get("distance_km")
            if not isinstance(distance, (int, float)) or isinstance(distance, bool) or distance < last_distance:
                raise ValueError(f"Train {number}/{code} has missing or non-monotonic distance_km")
            last_distance = float(distance)
            arrival, departure = stop_minutes(number, stop)
            if previous_departure is not None and arrival < previous_departure:
                raise ValueError(
                    f"Train {number}/{code} route moves backwards in time: "
                    f"previous departure {previous_departure}, next arrival {arrival}"
                )
            previous_departure = departure

        # Do not invent an origin arrival or terminus departure.
        if train["stops"][0].get("arrival_time") is not None:
            raise ValueError(f"Train {number} origin stop should not invent an arrival time")
        if train["stops"][-1].get("departure_time") is not None:
            raise ValueError(f"Train {number} terminus stop should not invent a departure time")

    if len(seen_train_numbers) != EXPECTED_TRAINS:
        raise ValueError("The patch does not contain 99 unique train numbers")
    if total_stops != EXPECTED_STOPS or patch.get("stop_count") != EXPECTED_STOPS:
        raise ValueError(
            f"Expected exactly {EXPECTED_STOPS} stop records, observed {total_stops} "
            f"(declared {patch.get('stop_count')!r})"
        )
    return patch


def ensure_metadata_columns(conn: sqlite3.Connection) -> None:
    existing = {row[1] for row in conn.execute("PRAGMA table_info(train_supplemental_metadata)")}
    if "train_no_text" not in existing:
        conn.execute("ALTER TABLE train_supplemental_metadata ADD COLUMN train_no_text TEXT")
    if "notes" not in existing:
        conn.execute("ALTER TABLE train_supplemental_metadata ADD COLUMN notes TEXT")


def apply_patch(database: Path, patch_path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = load_and_validate_patch(patch_path)
    conn = sqlite3.connect(str(database))
    try:
        tables = {row[0] for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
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
        patch_id = PATCH_ID
        inserted_core_rows = 0
        supplemental_rows = 0
        unmapped_stop_count = 0
        unmapped_station_codes: set[str] = set()
        unmapped_stations: dict[str, str] = {}

        records = sorted(patch["trains"], key=lambda item: item["train_no"])
        with conn:
            for train in records:
                train_no_text = train["train_no"]
                number = int(train_no_text)
                # These are new services, not renumbering aliases. Refuse to overwrite an alias.
                alias_ref = conn.execute(
                    "SELECT alias_train_no,canonical_train_no FROM train_aliases "
                    "WHERE alias_train_no=? OR canonical_train_no=? LIMIT 1",
                    (number, number),
                ).fetchone()
                if alias_ref is not None:
                    raise ValueError(f"Train {train_no_text} is already involved in alias mapping {alias_ref}")

                conn.execute(
                    """INSERT INTO trains(train_no,name,run_days,type,previous_train_no) VALUES(?,?,?,?,NULL)
                       ON CONFLICT(train_no) DO UPDATE SET name=excluded.name,run_days=excluded.run_days,
                       type=excluded.type,previous_train_no=NULL""",
                    (number, train["train_name"], int(train["days_of_run_mask"]), train["train_type"]),
                )
                conn.execute(
                    """INSERT INTO train_supplemental_metadata(
                         train_no,fare_type,zone,gauge,classes_json,pantry,arp_days,coach_position_json,
                         source_patch_id,train_no_text,notes
                       ) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                       ON CONFLICT(train_no) DO UPDATE SET
                         fare_type=excluded.fare_type,zone=excluded.zone,gauge=excluded.gauge,
                         classes_json=excluded.classes_json,pantry=excluded.pantry,arp_days=excluded.arp_days,
                         coach_position_json=excluded.coach_position_json,source_patch_id=excluded.source_patch_id,
                         train_no_text=excluded.train_no_text,notes=excluded.notes""",
                    (
                        number,
                        train.get("fare_type"),
                        train.get("zone"),
                        train.get("gauge"),
                        None if train.get("classes") is None else json.dumps(train["classes"], ensure_ascii=False),
                        None if train.get("pantry") is None else int(bool(train["pantry"])),
                        train.get("arp_days"),
                        None if train.get("coach_position") is None else json.dumps(train["coach_position"], ensure_ascii=False),
                        patch_id,
                        train_no_text,
                        train.get("notes"),
                    ),
                )

                # Reapplication is idempotent: replace only this patch's routes for this train.
                conn.execute("DELETE FROM schedules WHERE train_no=?", (number,))
                conn.execute("DELETE FROM schedule_supplemental_details WHERE train_no=?", (number,))

                for stop in train["stops"]:
                    code = str(stop["station_code"]).strip().upper()
                    sequence = int(stop["stop_sequence"])
                    day = int(stop["day"])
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
                            float(stop["distance_km"]), day,
                            None if platform is None else str(platform), patch_id,
                        ),
                    )
                    supplemental_rows += 1
                    station_id = station_ids.get(code)
                    if station_id is None:
                        unmapped_stop_count += 1
                        unmapped_station_codes.add(code)
                        if station_name:
                            unmapped_stations[code] = str(station_name)
                        continue
                    conn.execute(
                        """INSERT INTO schedules(
                             train_no,station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint
                           ) VALUES(?,?,?,?,?,?,?)""",
                        (
                            number, station_id, sequence, arrival, departure,
                            float(stop["distance_km"]), None if platform is None else str(platform),
                        ),
                    )
                    inserted_core_rows += 1

        quick_check = str(conn.execute("PRAGMA quick_check").fetchone()[0])
        if quick_check != "ok":
            raise sqlite3.DatabaseError(f"PRAGMA quick_check failed: {quick_check}")
        return {
            "before": before,
            "after": table_counts(conn),
            "patch_name": patch.get("patch_name"),
            "patched_train_count": len(records),
            "patch_stop_count": sum(len(train["stops"]) for train in records),
            "core_schedule_rows_inserted": inserted_core_rows,
            "supplemental_stop_rows_preserved": supplemental_rows,
            "unmapped_station_stop_count": unmapped_stop_count,
            "unmapped_station_codes": sorted(unmapped_station_codes),
            "unmapped_station_names": unmapped_stations,
            "train_numbers_text_preserved": True,
            "sqlite_quick_check": quick_check,
        }
    finally:
        conn.close()


def audit_numbers(database: Path, numbers: list[str]) -> dict[str, Any]:
    """Strict audit against train master, aliases and core schedules; leading zeroes are normalized only for INTEGER lookup."""
    conn = sqlite3.connect(str(database))
    try:
        train_rows = {int(row[0]): row[1] for row in conn.execute("SELECT train_no,name FROM trains")}
        schedule_counts = dict(conn.execute("SELECT train_no,COUNT(*) FROM schedules GROUP BY train_no"))
        aliases = {int(alias): int(canonical) for alias, canonical in conn.execute(
            "SELECT alias_train_no,canonical_train_no FROM train_aliases"
        )}
        categories: dict[str, list[str]] = {
            "PRESENT_WITH_STOPS": [], "PRESENT_VIA_ALIAS": [], "PRESENT_EMPTY": [], "MISSING": []
        }
        per_train: dict[str, dict[str, Any]] = {}
        for raw in numbers:
            if not isinstance(raw, str) or not TRAIN_NO.fullmatch(raw):
                raise ValueError(f"Audit number must be a five-digit string: {raw!r}")
            numeric = int(raw)
            if numeric in aliases and aliases[numeric] in train_rows:
                canonical = aliases[numeric]
                count = int(schedule_counts.get(canonical, 0))
                category = "PRESENT_VIA_ALIAS" if count >= 2 else "PRESENT_EMPTY"
                resolved = str(canonical)
            elif numeric in train_rows:
                count = int(schedule_counts.get(numeric, 0))
                category = "PRESENT_WITH_STOPS" if count >= 2 else "PRESENT_EMPTY"
                resolved = str(numeric)
            else:
                count = 0
                category = "MISSING"
                resolved = None
            categories[category].append(raw)
            per_train[raw] = {"category": category, "resolved_train_no": resolved, "core_schedule_rows": count}
        if sum(len(values) for values in categories.values()) != len(numbers):
            raise AssertionError("Audit categories do not account for every input number")
        return {"counts": {key: len(values) for key, values in categories.items()}, "categories": categories, "per_train": per_train}
    finally:
        conn.close()


def audit_full_route_coverage(database: Path, numbers: list[str]) -> dict[str, Any]:
    """Audit train-master plus complete route rows, preferring supplemental details when present.

    Supplemental details intentionally retain stops whose station codes have no directory row.
    The strict core-schedules audit remains available through audit_numbers().
    """
    conn = sqlite3.connect(str(database))
    try:
        train_rows = {int(row[0]) for row in conn.execute("SELECT train_no FROM trains")}
        core_counts = dict(conn.execute("SELECT train_no,COUNT(*) FROM schedules GROUP BY train_no"))
        detail_counts = dict(conn.execute(
            "SELECT train_no,COUNT(*) FROM schedule_supplemental_details GROUP BY train_no"
        ))
        aliases = {int(alias): int(canonical) for alias, canonical in conn.execute(
            "SELECT alias_train_no,canonical_train_no FROM train_aliases"
        )}
        categories = {"PRESENT_WITH_STOPS": [], "PRESENT_VIA_ALIAS": [], "PRESENT_EMPTY": [], "MISSING": []}
        per_train: dict[str, dict[str, Any]] = {}
        for raw in numbers:
            if not isinstance(raw, str) or not TRAIN_NO.fullmatch(raw):
                raise ValueError(f"Audit number must be a five-digit string: {raw!r}")
            numeric = int(raw)
            resolved = aliases.get(numeric, numeric)
            via_alias = numeric in aliases
            if resolved not in train_rows:
                category, route_rows = "MISSING", 0
            else:
                # Details include the source station code/name/times even if no station ID exists.
                route_rows = max(int(core_counts.get(resolved, 0)), int(detail_counts.get(resolved, 0)))
                category = ("PRESENT_VIA_ALIAS" if via_alias else "PRESENT_WITH_STOPS") if route_rows >= 2 else "PRESENT_EMPTY"
            categories[category].append(raw)
            per_train[raw] = {
                "category": category,
                "resolved_train_no": None if resolved not in train_rows else str(resolved),
                "complete_route_rows": route_rows,
                "core_schedule_rows": int(core_counts.get(resolved, 0)),
                "supplemental_detail_rows": int(detail_counts.get(resolved, 0)),
            }
        if sum(len(rows) for rows in categories.values()) != len(numbers):
            raise AssertionError("Full-route categories do not account for every requested number")
        return {"counts": {key: len(rows) for key, rows in categories.items()}, "categories": categories, "per_train": per_train}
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
    raise SystemExit(main())
