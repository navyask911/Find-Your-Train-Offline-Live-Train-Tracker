#!/usr/bin/env python3
"""Apply the verified 22-train CPT-SBC JSON patch to an existing timetable.db."""
from __future__ import annotations

import argparse
import json
import re
import sqlite3
from pathlib import Path
from typing import Any

DEFAULT_PATCH = Path(__file__).resolve().parent / "data" / "cpt_sbc_verified_patch.json"
PATCH_ID = "CPT_SBC_25_VERIFIED_2026-12-31"
EXPECTED_MISSING: set[str] = set()
CLOCK = re.compile(r"^(?:[01]\d|2[0-3]):[0-5]\d$")


def clock_minutes(value: str | None) -> int | None:
    if value is None:
        return None
    if not isinstance(value, str) or not CLOCK.fullmatch(value):
        raise ValueError(f"Invalid HH:mm time: {value!r}")
    hour, minute = (int(x) for x in value.split(":"))
    return hour * 60 + minute


def counts(conn: sqlite3.Connection) -> dict[str, int]:
    return {
        "stations": conn.execute("SELECT COUNT(*) FROM stations").fetchone()[0],
        "trains": conn.execute("SELECT COUNT(*) FROM trains").fetchone()[0],
        "schedule_rows": conn.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],
        "aliases": conn.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],
    }


def load_and_validate_patch(path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = json.loads(path.read_text(encoding="utf-8"))
    if patch.get("patch_id") != PATCH_ID or patch.get("benchmark") != "CPT_SBC_25":
        raise ValueError("Unexpected verified CPT-SBC patch identity")
    trains = patch.get("trains")
    if not isinstance(trains, list) or len(trains) != 24:
        raise ValueError("Verified patch must contain exactly 24 train records")
    missing = {str(n) for n in patch.get("missing_train_numbers", [])}
    if missing != EXPECTED_MISSING:
        raise ValueError(f"No train numbers may be marked MISSING_IN_OPEN_DATA, found {sorted(missing)}")
    status = {str(k): str(v) for k, v in patch.get("missing_train_status", {}).items()}
    if status:
        raise ValueError(f"Unexpected missing status: {status}")
    aliases = {str(k): str(v) for k, v in patch.get("aliases", {}).items()}
    if aliases != {"16123": "20623", "16275": "20676"}:
        raise ValueError(f"Unexpected train aliases: {aliases}")

    seen_trains: set[str] = set()
    seen_keys: set[tuple[str, str, int]] = set()
    stops_total = 0
    by_number: dict[str, dict[str, Any]] = {}
    for train in trains:
        number = str(train.get("train_no", ""))
        if not number.isdigit() or number in seen_trains:
            raise ValueError(f"Invalid or duplicate train number: {number!r}")
        seen_trains.add(number)
        by_number[number] = train
        for key in ("train_name", "train_type", "origin_code", "destination_code", "days_of_run_mask", "stops"):
            if key not in train:
                raise ValueError(f"Train {number} is missing {key}")
        mask = train["days_of_run_mask"]
        if not isinstance(mask, int) or not 0 <= mask <= 127:
            raise ValueError(f"Train {number} has invalid MTWTFSS mask {mask!r}")
        if not isinstance(train["stops"], list) or not train["stops"]:
            raise ValueError(f"Train {number} contains no stops")
        last_seq, last_distance, last_end = 0, -1.0, None
        for stop in train["stops"]:
            stops_total += 1
            sequence = stop.get("stop_sequence")
            code = str(stop.get("station_code", "")).upper()
            if not isinstance(sequence, int) or sequence <= last_seq or not code:
                raise ValueError(f"Train {number} has invalid stop sequence/station code")
            last_seq = sequence
            key = (number, code, sequence)
            if key in seen_keys:
                raise ValueError(f"Duplicate strict route key {key}")
            seen_keys.add(key)
            day = stop.get("day")
            if not isinstance(day, int) or day < 1:
                raise ValueError(f"Train {number}/{code} has invalid day {day!r}")
            distance = stop.get("distance_km")
            if not isinstance(distance, (int, float)) or distance < last_distance:
                raise ValueError(f"Train {number}/{code} has missing or non-monotonic distance")
            last_distance = float(distance)
            arr_clock, dep_clock = clock_minutes(stop.get("arrival_time")), clock_minutes(stop.get("departure_time"))
            if arr_clock is None and dep_clock is None:
                raise ValueError(f"Train {number}/{code} has no arrival/departure")
            arrival = None if arr_clock is None else (day - 1) * 1440 + arr_clock
            departure = None if dep_clock is None else (day - 1) * 1440 + dep_clock
            if arrival is not None and departure is not None and dep_clock < arr_clock:
                departure += 1440
            arrival = departure if arrival is None else arrival
            departure = arrival if departure is None else departure
            if stop.get("halt_min") is not None and departure - arrival != int(stop["halt_min"]):
                raise ValueError(f"Train {number}/{code} halt_min conflicts with the provided times")
            if last_end is not None and arrival < last_end:
                raise ValueError(f"Train {number}/{code} route moves backwards in time")
            last_end = departure
    if stops_total != 580:
        raise ValueError(f"Verified patch must contain 580 stop rows, found {stops_total}")
    for alias, canonical in aliases.items():
        if canonical not in by_number:
            raise ValueError(f"Alias target {canonical} has no canonical record")
    dmm = next(s for s in by_number["17290"]["stops"] if s["station_code"] == "DMM")
    cpt = next(s for s in by_number["16215"]["stops"] if s["station_code"] == "CPT")
    sbc = next(s for s in by_number["16215"]["stops"] if s["station_code"] == "SBC")
    if dmm["stop_sequence"] != 10 or dmm["day"] != 1 or dmm["arrival_time"] != "23:58" or dmm["departure_time"] != "00:03":
        raise ValueError("17290 DMM must be Day 1 23:58–00:03")
    if (cpt["arrival_time"], cpt["departure_time"], sbc["arrival_time"]) != ("08:00", "08:01", "09:35"):
        raise ValueError("16215 verified CPT/SBC times have changed")
    if by_number["17290"]["days_of_run_mask"] != 34 or by_number["66540"]["days_of_run_mask"] != 112:
        raise ValueError("17290 or 66540 MTWTFSS mask differs from verified input")
    if by_number["16022"]["days_of_run_mask"] != 127 or by_number["66554"]["days_of_run_mask"] != 127:
        raise ValueError("16022 and 66554 must run daily (mask 127)")
    if by_number["16022"].get("zone") != "SR" or by_number["66554"].get("zone") != "SWR":
        raise ValueError("16022/66554 railway zone metadata differs from the supplied final patch")
    route16022 = by_number["16022"]["stops"]
    route66554 = by_number["66554"]["stops"]
    cpt16022 = next(s for s in route16022 if s["station_code"] == "CPT")
    sbc16022 = next(s for s in route16022 if s["station_code"] == "SBC")
    cpt66554 = next(s for s in route66554 if s["station_code"] == "CPT")
    sbc66554 = next(s for s in route66554 if s["station_code"] == "SBC")
    if (cpt16022["departure_time"], sbc16022["arrival_time"]) != ("22:15", "23:45"):
        raise ValueError("16022 verified CPT/SBC times have changed")
    if (cpt66554["departure_time"], sbc66554["arrival_time"]) != ("07:36", "09:15"):
        raise ValueError("66554 verified CPT/SBC times have changed")
    return patch


def apply_patch(database: Path, patch_path: Path = DEFAULT_PATCH) -> dict[str, Any]:
    patch = load_and_validate_patch(patch_path)
    conn = sqlite3.connect(str(database))
    try:
        tables = {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
        required = {"stations", "trains", "schedules", "train_aliases"}
        if required - tables:
            raise RuntimeError(f"timetable.db lacks tables: {sorted(required - tables)}")
        train_columns = {r[1] for r in conn.execute("PRAGMA table_info(trains)")}
        if "previous_train_no" not in train_columns:
            raise RuntimeError("timetable.db lacks trains.previous_train_no")
        before = counts(conn)
        station_ids = {str(code).upper(): int(station_id) for station_id, code in conn.execute("SELECT id,code FROM stations")}
        conn.executescript("""
          CREATE TABLE IF NOT EXISTS train_supplemental_metadata(
            train_no INTEGER PRIMARY KEY NOT NULL, fare_type TEXT, zone TEXT, gauge TEXT,
            classes_json TEXT, pantry INTEGER, arp_days INTEGER, coach_position_json TEXT,
            source_patch_id TEXT NOT NULL
          );
          CREATE TABLE IF NOT EXISTS schedule_supplemental_details(
            train_no INTEGER NOT NULL, station_code TEXT NOT NULL, stop_sequence INTEGER NOT NULL,
            station_name TEXT, arrival_time TEXT, departure_time TEXT, arrival_min INTEGER NOT NULL,
            departure_min INTEGER NOT NULL, halt_min INTEGER, distance_km REAL, day INTEGER, platform TEXT,
            source_patch_id TEXT NOT NULL, arrival_day INTEGER, departure_day INTEGER,
            PRIMARY KEY(train_no,station_code,stop_sequence)
          );
          CREATE INDEX IF NOT EXISTS idx_schedule_supplemental_train_sequence
            ON schedule_supplemental_details(train_no,stop_sequence);
        """)
        supplemental_columns = {row[1] for row in conn.execute("PRAGMA table_info(schedule_supplemental_details)")}
        if "arrival_day" not in supplemental_columns:
            conn.execute("ALTER TABLE schedule_supplemental_details ADD COLUMN arrival_day INTEGER")
        if "departure_day" not in supplemental_columns:
            conn.execute("ALTER TABLE schedule_supplemental_details ADD COLUMN departure_day INTEGER")
        aliases = {str(k): str(v) for k, v in patch["aliases"].items()}
        sources = {
          "16123": "https://m.dailyhunt.in/news/india/english/deccan%2Bherald-epaper-deccan/numbers%2Bof%2Bnine%2Bpairs%2Bof%2Btrains%2Boperating%2Bin%2Bkarnataka%2Bto%2Bchange%2Bfrom%2Bjan%2B2027-newsid-n732686102",
          "16275": "https://swr.indianrailways.gov.in/documents/press-release/preview/1398",
        }
        canonical_records = [t for t in patch["trains"] if str(t["train_no"]) not in aliases]
        inserted, skipped_station = 0, 0
        with conn:
            for alias, canonical in aliases.items():
                conn.execute(
                  "DELETE FROM train_aliases WHERE alias_train_no IN (?,?) OR canonical_train_no IN (?,?)",
                  (int(alias), int(canonical), int(alias), int(canonical))
                )
                conn.execute(
                  "INSERT INTO train_aliases(alias_train_no,canonical_train_no,effective_from,effective_to,source_url) VALUES(?,?,?,?,?)",
                  (int(alias), int(canonical), "2027-01-01", None, sources[alias])
                )
                conn.execute("DELETE FROM schedules WHERE train_no=?", (int(alias),))
                conn.execute("DELETE FROM trains WHERE train_no=?", (int(alias),))
                conn.execute("DELETE FROM train_supplemental_metadata WHERE train_no=?", (int(alias),))
                conn.execute("DELETE FROM schedule_supplemental_details WHERE train_no=?", (int(alias),))
            for train in canonical_records:
                number = int(train["train_no"])
                previous = next((int(a) for a,c in aliases.items() if int(c) == number), None)
                conn.execute(
                  """INSERT INTO trains(train_no,name,run_days,type,previous_train_no) VALUES(?,?,?,?,?)
                     ON CONFLICT(train_no) DO UPDATE SET name=excluded.name,run_days=excluded.run_days,
                     type=excluded.type,previous_train_no=excluded.previous_train_no""",
                  (number, train["train_name"], int(train["days_of_run_mask"]), train["train_type"], previous)
                )
                conn.execute(
                  """INSERT INTO train_supplemental_metadata(
                       train_no,fare_type,zone,gauge,classes_json,pantry,arp_days,coach_position_json,source_patch_id
                     ) VALUES(?,?,?,?,?,?,?,?,?)
                     ON CONFLICT(train_no) DO UPDATE SET fare_type=excluded.fare_type,zone=excluded.zone,
                     gauge=excluded.gauge,classes_json=excluded.classes_json,pantry=excluded.pantry,
                     arp_days=excluded.arp_days,coach_position_json=excluded.coach_position_json,
                     source_patch_id=excluded.source_patch_id""",
                  (number, train.get("fare_type"), train.get("zone"), train.get("gauge"),
                   None if train.get("classes") is None else json.dumps(train["classes"],ensure_ascii=False),
                   None if train.get("pantry") is None else int(bool(train["pantry"])),
                   train.get("arp_days"),
                   None if train.get("coach_position") is None else json.dumps(train["coach_position"],ensure_ascii=False),
                   patch["patch_id"])
                )
                conn.execute("DELETE FROM schedules WHERE train_no=?", (number,))
                conn.execute("DELETE FROM schedule_supplemental_details WHERE train_no=?", (number,))
                seen: set[tuple[int,str,int]] = set()
                for stop in train["stops"]:
                    code, seq, day = str(stop["station_code"]).upper(), int(stop["stop_sequence"]), int(stop["day"])
                    key = (number, code, seq)
                    if key in seen:
                        continue
                    seen.add(key)
                    ac, dc = clock_minutes(stop.get("arrival_time")), clock_minutes(stop.get("departure_time"))
                    arrival = None if ac is None else (day - 1) * 1440 + ac
                    departure = None if dc is None else (day - 1) * 1440 + dc
                    if arrival is not None and departure is not None and dc < ac:
                        departure += 1440
                    arrival = departure if arrival is None else arrival
                    departure = arrival if departure is None else departure
                    arrival_day = day if stop.get("arrival_time") is not None else None
                    departure_day = day if stop.get("departure_time") is not None else None
                    conn.execute(
                      """INSERT INTO schedule_supplemental_details(
                           train_no,station_code,stop_sequence,station_name,arrival_time,departure_time,
                           arrival_min,departure_min,halt_min,distance_km,day,platform,source_patch_id,
                           arrival_day,departure_day
                         ) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                      (number,code,seq,stop.get("station_name"),stop.get("arrival_time"),stop.get("departure_time"),
                       int(arrival),int(departure),stop.get("halt_min"),stop.get("distance_km"),day,stop.get("platform"),
                       patch["patch_id"],arrival_day,departure_day)
                    )
                    station_id = station_ids.get(code)
                    if station_id is None:
                        skipped_station += 1
                        continue
                    conn.execute(
                      "INSERT INTO schedules(train_no,station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint) VALUES(?,?,?,?,?,?,?)",
                      (number,station_id,seq,int(arrival),int(departure),float(stop["distance_km"]),stop.get("platform"))
                    )
                    inserted += 1
        quick = conn.execute("PRAGMA quick_check").fetchone()[0]
        if quick != "ok":
            raise sqlite3.DatabaseError(f"PRAGMA quick_check: {quick}")
        return {
          "before": before, "after": counts(conn), "verified_records": len(patch["trains"]),
          "verified_stop_rows": sum(len(train["stops"]) for train in patch["trains"]), "canonical_routes_applied": len(canonical_records),
          "core_rows_inserted": inserted, "supplemental_stop_rows_preserved": sum(len(t["stops"]) for t in canonical_records),
          "stops_without_station_directory_entry": skipped_station,
          "aliases": aliases, "patch_missing": sorted(EXPECTED_MISSING),
          "existing_16022_rows": conn.execute("SELECT COUNT(*) FROM trains WHERE train_no=16022").fetchone()[0],
          "sqlite_quick_check": quick
        }
    finally:
        conn.close()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path, required=True)
    parser.add_argument("--patch", type=Path, default=DEFAULT_PATCH)
    args = parser.parse_args()
    print(json.dumps(apply_patch(args.database, args.patch), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
