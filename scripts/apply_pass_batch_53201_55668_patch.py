#!/usr/bin/env python3
"""Validate and apply schedules that were independently checked for the 53201-55668 audit batch."""
from __future__ import annotations
import argparse
import json
import re
import sqlite3
from pathlib import Path
from typing import Any
from urllib.parse import urlparse
from apply_pass_batch_120_patch import ensure_metadata_columns, stop_minutes

DEFAULT_PATCH = Path(__file__).resolve().parent / "data" / "pass_batch_53201_55668_patch.json"
PATCH_ID = "PASS_BATCH_53201_55668_2026-12-31"
EXPECTED_TRAIN_COUNT = 222
EXPECTED_STOP_COUNT = 3800
CLOCK = re.compile(r"^(?:[01]\d|2[0-3]):[0-5]\d$")
TRAIN_NO = re.compile(r"^\d{5}$")
ALLOWED_SOURCE_HOSTS = {"etrain.info", "erail.in", "confirmtkt.com", "www.confirmtkt.com"}

def _clock_minutes(value: str) -> int:
    hour, minute = (int(part) for part in value.split(":"))
    return hour * 60 + minute

def load_and_validate_patch(path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(patch, dict) or patch.get("schema_version") != "1.0":
        raise ValueError("Patch root must be an object with schema_version '1.0'")
    if patch.get("patch_name") != "pass_batch_53201_55668_patch":
        raise ValueError("Unexpected patch_name")
    trains = patch.get("trains")
    if not isinstance(trains, list) or len(trains) != EXPECTED_TRAIN_COUNT:
        raise ValueError(f"Expected exactly {EXPECTED_TRAIN_COUNT} verified trains")
    if patch.get("train_count") != EXPECTED_TRAIN_COUNT:
        raise ValueError("Declared train_count does not match verified train records")
    missing = patch.get("missing_train_numbers")
    if not isinstance(missing, list) or any(not isinstance(n, str) or not TRAIN_NO.fullmatch(n) for n in missing):
        raise ValueError("missing_train_numbers must be five-digit train-number strings")
    if len(missing) != len(set(missing)):
        raise ValueError("missing_train_numbers contains duplicates")
    train_numbers: set[str] = set()
    stop_keys: set[tuple[str, str, int]] = set()
    total_stops = 0
    for train in trains:
        if not isinstance(train, dict):
            raise ValueError("Every train record must be an object")
        number = train.get("train_no")
        if not isinstance(number, str) or not TRAIN_NO.fullmatch(number):
            raise ValueError(f"Invalid five-digit train number: {number!r}")
        if number in train_numbers:
            raise ValueError(f"Duplicate train record: {number}")
        if number in missing:
            raise ValueError(f"Train {number} appears in both trains and missing_train_numbers")
        train_numbers.add(number)
        for field in ("train_name", "train_type", "fare_type", "zone", "origin_code", "destination_code", "departure_time", "arrival_time", "distance_km", "duration_minutes", "days_of_run_mask", "stops"):
            if field not in train:
                raise ValueError(f"Train {number} lacks required field {field}")
        if not isinstance(train["train_name"], str) or not train["train_name"].strip():
            raise ValueError(f"Train {number} has no train_name")
        mask = train["days_of_run_mask"]
        if not isinstance(mask, int) or isinstance(mask, bool) or not 0 <= mask <= 127:
            raise ValueError(f"Train {number} has invalid Monday-bit day mask")
        if not isinstance(train["departure_time"], str) or not CLOCK.fullmatch(train["departure_time"]):
            raise ValueError(f"Train {number} has malformed departure_time")
        if not isinstance(train["arrival_time"], str) or not CLOCK.fullmatch(train["arrival_time"]):
            raise ValueError(f"Train {number} has malformed arrival_time")
        distance_total = train["distance_km"]
        if not isinstance(distance_total, (int, float)) or isinstance(distance_total, bool) or distance_total <= 0:
            raise ValueError(f"Train {number} has invalid distance_km")
        urls = train.get("source_urls")
        if train.get("source_type") == "manual_user_supplied":
            if train.get("source_file") not in {
                "scripts/data/pass_batch_10_manual_batch1.json",
                "scripts/data/pass_batch_10_manual_batch2.json",
                "scripts/data/etrain_manual_schedules_53241_54789.json",
                "scripts/data/etrain_manual_schedules_54790_55171.json",
                "scripts/data/etrain_manual_schedules_54826_55666.json",
            } or urls != []:
                raise ValueError(f"Train {number} has invalid manual batch provenance")
            if not isinstance(train.get("notes"), str) or not train["notes"].strip():
                raise ValueError(f"Train {number} manual provenance notes are missing")
        else:
            if not isinstance(urls, list) or len(urls) < 2:
                raise ValueError(f"Train {number} must cite at least two public timetable sources")
            hosts = set()
            for url in urls:
                parsed = urlparse(url) if isinstance(url, str) else None
                if parsed is None or parsed.scheme != "https" or parsed.hostname not in ALLOWED_SOURCE_HOSTS:
                    raise ValueError(f"Train {number} has an unapproved or malformed source URL: {url!r}")
                hosts.add(parsed.hostname)
            if len(hosts) < 2:
                raise ValueError(f"Train {number} needs two independent source domains")
        stops = train["stops"]
        if not isinstance(stops, list) or len(stops) < 2:
            raise ValueError(f"Train {number} requires at least origin and destination stops")
        previous_sequence = 0
        previous_distance = -1.0
        previous_departure: int | None = None
        for stop in stops:
            total_stops += 1
            if not isinstance(stop, dict):
                raise ValueError(f"Train {number} contains a non-object stop")
            sequence = stop.get("stop_sequence")
            code = stop.get("station_code")
            if not isinstance(sequence, int) or isinstance(sequence, bool) or sequence != previous_sequence + 1:
                raise ValueError(f"Train {number} stop_sequence must be contiguous from 1")
            if not isinstance(code, str) or not code or code != code.strip().upper():
                raise ValueError(f"Train {number} has an invalid/non-normalized station_code")
            key = (number, code, sequence)
            if key in stop_keys:
                raise ValueError(f"Duplicate stop key: {key}")
            stop_keys.add(key)
            previous_sequence = sequence
            day = stop.get("day")
            if not isinstance(day, int) or isinstance(day, bool) or day < 1:
                raise ValueError(f"Train {number}/{code} has invalid day")
            arr, dep = stop.get("arrival_time"), stop.get("departure_time")
            for label, value in (("arrival_time", arr), ("departure_time", dep)):
                if value is not None and (not isinstance(value, str) or not CLOCK.fullmatch(value)):
                    raise ValueError(f"Train {number}/{code} has malformed {label}")
            if arr is None and dep is None:
                raise ValueError(f"Train {number}/{code} has neither arrival nor departure")
            dist = stop.get("distance_km")
            if not isinstance(dist, (int, float)) or isinstance(dist, bool) or dist < previous_distance:
                raise ValueError(f"Train {number}/{code} distance is missing or decreasing")
            previous_distance = float(dist)
            arrival, departure = stop_minutes(number, stop)
            if previous_departure is not None and arrival < previous_departure:
                raise ValueError(f"Train {number}/{code} is not strictly chronological")
            previous_departure = departure
            expected_halt = None if arr is None or dep is None else (_clock_minutes(dep) - _clock_minutes(arr)) % 1440
            actual_halt = stop.get("halt_min")
            if arr is None or dep is None:
                if actual_halt not in (None, 0):
                    raise ValueError(f"Train {number}/{code} terminal halt_min must be null or zero")
            elif actual_halt != expected_halt:
                raise ValueError(f"Train {number}/{code} halt_min disagrees with timetable times")
            platform = stop.get("platform")
            if platform is not None and (
                isinstance(platform, bool) or not isinstance(platform, (str, int)) or not str(platform).strip()
            ):
                raise ValueError(f"Train {number}/{code} has an invalid platform value")
        if stops[0].get("arrival_time") is not None:
            raise ValueError(f"Train {number} origin arrival must remain null")
        if stops[-1].get("departure_time") is not None:
            raise ValueError(f"Train {number} destination departure must remain null")
        first, last = stops[0], stops[-1]
        if train["origin_code"] != first["station_code"] or train["destination_code"] != last["station_code"]:
            raise ValueError(f"Train {number} origin/destination code mismatch")
        if first["departure_time"] != train["departure_time"] or last["arrival_time"] != train["arrival_time"]:
            raise ValueError(f"Train {number} top-level time does not match origin/destination")
        elapsed = stop_minutes(number, last)[0] - stop_minutes(number, first)[1]
        if elapsed != train["duration_minutes"]:
            raise ValueError(f"Train {number} declared duration does not match day-aware schedule")
        if abs(float(last["distance_km"]) - float(distance_total)) > 0.001:
            raise ValueError(f"Train {number} distance_km does not match the destination stop")
    if train_numbers & set(missing):
        raise ValueError("Verified and unresolved sets overlap")
    if patch.get("stop_count") != total_stops or total_stops != EXPECTED_STOP_COUNT:
        raise ValueError(f"Expected {EXPECTED_STOP_COUNT} stop records, found {total_stops}")
    if patch.get("distinct_input_count") != 750 or patch.get("input_entry_count") != 751:
        raise ValueError("The input audit must document 751 entries / 750 distinct values")
    if patch.get("duplicate_input_train_numbers") != {"54005": 2}:
        raise ValueError("The duplicate source input number 54005 must be disclosed")
    if len(missing) != 1 or missing != ["55362"]:
        raise ValueError("Only train 55362 has no schedule block in the supplied eTrain text")
    return patch



def ensure_train_route_metadata_columns(conn: sqlite3.Connection) -> None:
    existing = {row[1] for row in conn.execute("PRAGMA table_info(train_supplemental_metadata)")}
    for column in ("source_station_code","destination_station_code","available_classes","running_days"):
        if column not in existing:
            conn.execute(f"ALTER TABLE train_supplemental_metadata ADD COLUMN {column} TEXT")

def ensure_schedule_day_columns(conn: sqlite3.Connection) -> None:
    columns = {row[1] for row in conn.execute("PRAGMA table_info(schedule_supplemental_details)")}
    if "arrival_day" not in columns:
        conn.execute("ALTER TABLE schedule_supplemental_details ADD COLUMN arrival_day INTEGER")
    if "departure_day" not in columns:
        conn.execute("ALTER TABLE schedule_supplemental_details ADD COLUMN departure_day INTEGER")

def table_counts(conn: sqlite3.Connection) -> dict[str, int]:
    return {
        "stations": int(conn.execute("SELECT COUNT(*) FROM stations").fetchone()[0]),
        "trains": int(conn.execute("SELECT COUNT(*) FROM trains").fetchone()[0]),
        "core_schedule_rows": int(conn.execute("SELECT COUNT(*) FROM schedules").fetchone()[0]),
        "aliases": int(conn.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0]),
        "supplemental_stop_details": int(conn.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0]),
        "coach_layouts": int(conn.execute("SELECT COUNT(*) FROM coach_layouts").fetchone()[0]),
    }

def apply_patch(database: Path, patch_path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = load_and_validate_patch(patch_path)
    conn = sqlite3.connect(str(database))
    try:
        required = {"stations", "trains", "schedules", "train_aliases", "train_supplemental_metadata",
                    "schedule_supplemental_details", "coach_layouts"}
        present = {row[0] for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        if required - present:
            raise RuntimeError(f"timetable.db is missing required tables: {sorted(required-present)}")
        conn.execute("BEGIN IMMEDIATE")
        try:
            before = table_counts(conn)
            station_ids = {str(code).strip().upper(): int(sid) for sid,code in conn.execute("SELECT id,code FROM stations")}
            existing_train_numbers = {int(row[0]) for row in conn.execute("SELECT train_no FROM trains")}
            ensure_metadata_columns(conn)
            ensure_train_route_metadata_columns(conn)
            ensure_schedule_day_columns(conn)

            # Gather unique station code/name pairs from every route. Existing rows are read-only.
            station_names: dict[str,str] = {}
            station_name_conflicts: set[str] = set()
            for train in patch["trains"]:
                for stop in train["stops"]:
                    code = str(stop["station_code"]).strip().upper()
                    name = str(stop.get("station_name") or "").strip()
                    if not code or not name:
                        raise ValueError(f"Train {train['train_no']} has a stop without station code/name")
                    if code not in station_names:
                        station_names[code] = name
                    elif station_names[code] != name:
                        station_name_conflicts.add(code)

            next_station_id = int(conn.execute("SELECT COALESCE(MAX(id),0)+1 FROM stations").fetchone()[0])
            new_station_count = 0
            for code,name in sorted(station_names.items()):
                if code in station_ids:
                    continue
                while True:
                    result = conn.execute(
                        "INSERT OR IGNORE INTO stations(id,code,name,lat,lon) VALUES(?,?,?,?,?)",
                        (next_station_id,code,name,0.0,0.0)
                    )
                    if result.rowcount == 1:
                        station_ids[code] = next_station_id
                        next_station_id += 1
                        new_station_count += 1
                        break
                    existing = conn.execute("SELECT id FROM stations WHERE UPPER(code)=?",(code,)).fetchone()
                    if existing is not None:
                        station_ids[code] = int(existing[0])
                        break
                    # Avoid replacing an existing station if its numeric ID collides.
                    next_station_id += 1

            trains_inserted = 0
            trains_updated = 0
            core_rows = 0
            supplemental_rows = 0
            coach_layouts_upserted = 0
            for train in sorted(patch["trains"],key=lambda item:item["train_no"]):
                raw_no = train["train_no"]
                number = int(raw_no)
                alias = conn.execute(
                    "SELECT alias_train_no,canonical_train_no FROM train_aliases "
                    "WHERE alias_train_no=? OR canonical_train_no=? LIMIT 1",(number,number)
                ).fetchone()
                if alias:
                    raise ValueError(f"Train {raw_no} conflicts with existing train alias {alias}")
                if number in existing_train_numbers:
                    trains_updated += 1
                else:
                    trains_inserted += 1
                    existing_train_numbers.add(number)
                conn.execute(
                    """INSERT INTO trains(train_no,name,run_days,type,previous_train_no) VALUES(?,?,?,?,NULL)
                       ON CONFLICT(train_no) DO UPDATE SET name=excluded.name,run_days=excluded.run_days,
                       type=excluded.type,previous_train_no=NULL""",
                    (number,train["train_name"],int(train["days_of_run_mask"]),train["train_type"])
                )
                notes = (
                    "Manually supplied parsed schedule (" + train["source_file"] + "): " + train["notes"]
                    if train.get("source_type") == "manual_user_supplied"
                    else "Verified timetable sources: " + " ; ".join(train.get("source_urls", []))
                )
                source_code = str(train.get("source_station_code") or train.get("origin_code") or "").strip().upper()
                destination_code = str(train.get("destination_station_code") or train.get("destination_code") or "").strip().upper()
                if not source_code or not destination_code:
                    raise ValueError(f"Train {raw_no} lacks a source or destination station code")
                run_mask = int(train["days_of_run_mask"])
                running_days = train.get("running_days") or (
                    "Daily" if run_mask == 127 else
                    " ".join(day for bit,day in enumerate(("MON","TUE","WED","THU","FRI","SAT","SUN")) if run_mask & (1 << bit))
                )
                available_classes = train.get("available_classes") or "UNRESERVED"
                conn.execute(
                    """INSERT INTO train_supplemental_metadata(
                         train_no,fare_type,zone,gauge,classes_json,pantry,arp_days,coach_position_json,
                         source_patch_id,train_no_text,notes,source_station_code,destination_station_code,
                         available_classes,running_days
                       ) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                       ON CONFLICT(train_no) DO UPDATE SET
                         fare_type=excluded.fare_type,zone=excluded.zone,classes_json=excluded.classes_json,
                         arp_days=excluded.arp_days,source_patch_id=excluded.source_patch_id,
                         train_no_text=excluded.train_no_text,notes=excluded.notes,
                         source_station_code=excluded.source_station_code,
                         destination_station_code=excluded.destination_station_code,
                         available_classes=excluded.available_classes,running_days=excluded.running_days""",
                    (number,train.get("fare_type"),train.get("zone"),None,
                     json.dumps(train.get("classes",["UNRESERVED"]),ensure_ascii=False),None,
                     train.get("arp_days",60),None,PATCH_ID,raw_no,notes,source_code,destination_code,
                     available_classes,running_days)
                )
                composition = train.get("coach_composition")
                if isinstance(composition,str) and composition.strip():
                    conn.execute(
                        """INSERT INTO coach_layouts(train_no,composition) VALUES(?,?)
                           ON CONFLICT(train_no) DO UPDATE SET composition=excluded.composition""",
                        (number,composition.strip())
                    )
                    coach_layouts_upserted += 1

                # Delete only the prior route for this train, then reinsert the exact normalized stoppages.
                conn.execute("DELETE FROM schedules WHERE train_no=?",(number,))
                conn.execute("DELETE FROM schedule_supplemental_details WHERE train_no=?",(number,))
                for stop in train["stops"]:
                    code = str(stop["station_code"]).strip().upper()
                    station_id = station_ids.get(code)
                    if station_id is None:
                        raise RuntimeError(f"New station {code} for train {raw_no} did not insert or map")
                    day = int(stop["day"])
                    arrival_day = stop.get("arrival_day",day if stop.get("arrival_time") is not None else None)
                    departure_day = stop.get("departure_day",day if stop.get("departure_time") is not None else None)
                    arr,dep = stop_minutes(raw_no,stop)
                    platform = None if stop.get("platform") is None else str(stop["platform"])
                    conn.execute(
                        """INSERT INTO schedule_supplemental_details(
                             train_no,station_code,stop_sequence,station_name,arrival_time,departure_time,
                             arrival_min,departure_min,halt_min,distance_km,day,platform,source_patch_id,
                             arrival_day,departure_day
                           ) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                        (number,code,stop["stop_sequence"],str(stop["station_name"]).strip(),
                         stop.get("arrival_time"),stop.get("departure_time"),arr,dep,stop.get("halt_min"),
                         float(stop["distance_km"]),day,platform,PATCH_ID,arrival_day,departure_day)
                    )
                    conn.execute(
                        """INSERT INTO schedules(
                             train_no,station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint
                           ) VALUES(?,?,?,?,?,?,?)""",
                        (number,station_id,stop["stop_sequence"],arr,dep,float(stop["distance_km"]),platform)
                    )
                    supplemental_rows += 1
                    core_rows += 1

            if conn.execute("SELECT 1 FROM sqlite_master WHERE name='stations_fts'").fetchone():
                conn.execute("INSERT INTO stations_fts(stations_fts) VALUES('rebuild')")
            quick = str(conn.execute("PRAGMA quick_check").fetchone()[0])
            if quick != "ok":
                raise sqlite3.DatabaseError(f"PRAGMA quick_check failed: {quick}")
            after = table_counts(conn)
            conn.commit()
            return {
                "before":before,"after":after,"patched_train_count":len(patch["trains"]),
                "unique_trains_processed":len(patch["trains"]),"trains_inserted":trains_inserted,
                "trains_updated":trains_updated,"new_stations_added":new_station_count,
                "station_name_conflict_codes":sorted(station_name_conflicts),
                "stoppages_inserted":supplemental_rows,"route_stop_count":supplemental_rows,
                "core_schedule_rows_inserted":core_rows,"supplemental_stop_rows_preserved":supplemental_rows,
                "coach_layouts_upserted":coach_layouts_upserted,"unmapped_station_stop_rows":0,
                "unmapped_station_codes":[],"parse_failed_rows":patch.get("parse_failed_rows",[]),
                "parse_failed_row_count":len(patch.get("parse_failed_rows",[])),
                "unresolved_train_numbers":patch["missing_train_numbers"],"sqlite_quick_check":quick
            }
        except Exception:
            conn.rollback()
            raise
    finally:
        conn.close()

def audit_train_numbers(database: Path, numbers: list[str]) -> dict[str, Any]:
    if len(numbers) != 750 or len(set(numbers)) != 750 or any(not isinstance(n, str) or not TRAIN_NO.fullmatch(n) for n in numbers):
        raise ValueError("Audit fixture must contain exactly 750 unique five-digit strings")
    conn = sqlite3.connect(str(database))
    try:
        train_rows = {int(row[0]) for row in conn.execute("SELECT train_no FROM trains")}
        core = {int(n): int(c) for n,c in conn.execute("SELECT train_no,COUNT(*) FROM schedules GROUP BY train_no")}
        supplemental = {int(n): int(c) for n,c in conn.execute("SELECT train_no,COUNT(*) FROM schedule_supplemental_details GROUP BY train_no")}
        aliases = {int(a): int(c) for a,c in conn.execute("SELECT alias_train_no,canonical_train_no FROM train_aliases")}
        categories = {k: [] for k in ("PRESENT_WITH_STOPS","PRESENT_SUPPLEMENTAL_ONLY","PRESENT_VIA_ALIAS","PRESENT_EMPTY","MISSING")}
        details = {}
        for raw in sorted(numbers):
            number = int(raw)
            cc, sc = core.get(number,0), supplemental.get(number,0)
            if number in train_rows and cc >= 2:
                category = "PRESENT_WITH_STOPS"
            elif number in train_rows and cc < 2 and sc >= 2:
                category = "PRESENT_SUPPLEMENTAL_ONLY"
            elif number in aliases and core.get(aliases[number],0) >= 2:
                category = "PRESENT_VIA_ALIAS"
            elif number in train_rows:
                category = "PRESENT_EMPTY"
            elif number in aliases:
                category = "PRESENT_EMPTY"
            else:
                category = "MISSING"
            categories[category].append(raw)
            details[raw] = {"category":category,"core_schedule_rows":cc,"supplemental_stop_details":sc}
        return {"number_count":len(numbers),"counts":{k:len(v) for k,v in categories.items()},"categories":categories,"per_train":details}
    finally:
        conn.close()

def main() -> int:
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database",type=Path,required=True)
    parser.add_argument("--patch",type=Path,default=DEFAULT_PATCH)
    args=parser.parse_args()
    print(json.dumps(apply_patch(args.database,args.patch),ensure_ascii=False,indent=2))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
