#!/usr/bin/env python3
"""Merge an open all-India train-master/complete-route JSON dump into timetable.db.

The importer is intentionally offline: it reads local JSON and SQLite only. It preserves
longer existing routes, prefers a candidate only when it has at least as many stops and
a better coverage score, records aliases with provenance/effective dates, and validates
the resulting database. No railway website is crawled or contacted.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sqlite3
import sys
from collections import Counter
from pathlib import Path
from typing import Any, Iterable

DAY_ORDER = ("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
STATION_CODE = re.compile(r"^[A-Z0-9]{2,8}$")
TIME_PATTERN = re.compile(r"^(\d{1,2}):(\d{2})(?::\d{2})?$")


def train_number(raw: Any) -> int:
    digits = "".join(ch for ch in str(raw or "") if ch.isdigit())
    if not digits:
        raise ValueError("train number is missing or non-numeric")
    number = int(digits)
    if not 1 <= number <= 99999:
        raise ValueError(f"train number out of range: {raw!r}")
    return number


def run_day_mask(raw: Any) -> int:
    """Return Mon=1 .. Sun=64; 0 means the source does not specify run days."""
    if raw is None:
        return 0
    if isinstance(raw, dict):
        mask = 0
        for index, day in enumerate(DAY_ORDER):
            value = raw.get(day, raw.get(day.title(), raw.get(day.lower())))
            if value is True or str(value).strip().lower() in {"1", "true", "yes", "y"}:
                mask |= 1 << index
        return mask
    if isinstance(raw, (list, tuple)):
        if len(raw) == 7 and all(isinstance(value, bool) for value in raw):
            # Dataset weekday dictionaries are preferred; list order is explicitly Mon..Sun.
            return sum((1 << i) for i, enabled in enumerate(raw) if enabled)
        text = ",".join(str(value) for value in raw)
    elif isinstance(raw, int):
        return raw if 0 <= raw <= 127 else 0
    else:
        text = str(raw).strip().upper()

    # A seven-character 0/1 string is positional MTWTFSS, not a decimal integer.
    if len(text) == 7 and set(text) <= {"0", "1"}:
        return sum((1 << i) for i, char in enumerate(text) if char == "1")
    if text.isdigit():
        value = int(text)
        return value if 0 <= value <= 127 else 0
    if text == "MTWTFSS":
        return 127
    if text in {"DAILY", "ALL", "EVERY DAY"}:
        return 127

    tokens = set(re.split(r"[^A-Z]+", text))
    aliases = {
        "M": "MON", "MONDAY": "MON", "T": "TUE", "TU": "TUE", "TUESDAY": "TUE",
        "W": "WED", "WEDNESDAY": "WED", "TH": "THU", "THU": "THU", "THURSDAY": "THU",
        "F": "FRI", "FRIDAY": "FRI", "SA": "SAT", "SATURDAY": "SAT",
        "SU": "SUN", "SUNDAY": "SUN",
    }
    normalized = {aliases.get(token, token) for token in tokens}
    return sum((1 << i) for i, day in enumerate(DAY_ORDER) if day in normalized)


def service_type(raw: Any) -> str:
    value = str(raw or "").strip().upper()
    if not value:
        return "EXP"
    compact = re.sub(r"[^A-Z]", "", value)
    if "MEMU" in compact:
        return "MEMU"
    if "DEMU" in compact:
        return "DEMU"
    if "PASS" in compact or compact in {"PS", "PGR"}:
        return "PASS"
    if "LOCAL" in compact or "SUBURBAN" in compact:
        return "LOCAL"
    if compact in {"SF", "SUPERFAST", "SUPERFASTEXPRESS"}:
        return "SF"
    if "RAJ" in compact:
        return "RAJ"
    if "SHATABDI" in compact:
        return "SHATABDI"
    if "VANDEBHARAT" in compact or compact == "VB":
        return "VB"
    if "DURONTO" in compact:
        return "DURONTO"
    if "GARIBRATH" in compact:
        return "GARIB_RATH"
    if "EXP" in compact:
        return "EXP"
    return value[:24]


def parse_clock(raw: Any) -> int | None:
    if raw is None:
        return None
    text = str(raw).strip()
    if not text or text.upper() in {"--", "NA", "N/A", "SOURCE", "DESTINATION", "NULL"}:
        return None
    match = TIME_PATTERN.match(text)
    if not match:
        return None
    hour, minute = int(match.group(1)), int(match.group(2))
    if minute > 59 or hour > 24 or (hour == 24 and minute != 0):
        return None
    return hour * 60 + minute


def haversine_km(a: tuple[float, float], b: tuple[float, float]) -> float:
    lat1, lon1 = map(math.radians, a)
    lat2, lon2 = map(math.radians, b)
    dlat, dlon = lat2 - lat1, lon2 - lon1
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 6371.0088 * 2 * math.atan2(math.sqrt(h), math.sqrt(max(0.0, 1.0 - h)))


def load_json(path: Path) -> Any:
    with path.open("r", encoding="utf-8-sig") as handle:
        return json.load(handle)


def rows_from_station_payload(payload: Any) -> Iterable[dict]:
    if isinstance(payload, dict):
        if isinstance(payload.get("features"), list):
            for feature in payload["features"]:
                if isinstance(feature, dict):
                    props = feature.get("properties") or {}
                    geometry = feature.get("geometry") or {}
                    coords = geometry.get("coordinates")
                    row = dict(props)
                    if isinstance(coords, (list, tuple)) and len(coords) >= 2:
                        row.setdefault("longitude", coords[0])
                        row.setdefault("latitude", coords[1])
                    yield row
            return
        payload = payload.get("stations", payload.get("data", []))
    if isinstance(payload, list):
        for row in payload:
            if isinstance(row, dict):
                yield row


def station_record(row: dict) -> dict | None:
    code = str(row.get("code") or row.get("stationCode") or row.get("station_code") or "").strip().upper()
    if not STATION_CODE.fullmatch(code):
        return None
    coordinates = row.get("coordinates") or {}
    if isinstance(coordinates, dict):
        lat = coordinates.get("latitude", row.get("lat", row.get("latitude", 0)))
        lon = coordinates.get("longitude", row.get("lon", row.get("longitude", 0)))
    else:
        lat = row.get("lat", row.get("latitude", 0))
        lon = row.get("lon", row.get("longitude", 0))
    try:
        lat, lon = float(lat or 0), float(lon or 0)
    except (TypeError, ValueError):
        lat, lon = 0.0, 0.0
    if not (-90 <= lat <= 90 and -180 <= lon <= 180):
        lat, lon = 0.0, 0.0
    return {
        "code": code,
        "name": str(row.get("name") or row.get("stationName") or row.get("station_name") or code).strip(),
        "lat": lat,
        "lon": lon,
    }


def load_station_map(path: Path | None) -> dict[str, dict]:
    if path is None or not path.is_file():
        return {}
    stations: dict[str, dict] = {}
    for row in rows_from_station_payload(load_json(path)):
        normalized = station_record(row)
        if normalized:
            stations[normalized["code"]] = normalized
    return stations



def merge_station_maps(*maps: dict[str, dict]) -> dict[str, dict]:
    merged: dict[str, dict] = {}
    for station_map in maps:
        for code, station in station_map.items():
            current = merged.get(code)
            # Prefer a mapped coordinate over a missing coordinate. Earlier maps win ties.
            if current is None or (
                current.get("lat") == 0.0 and current.get("lon") == 0.0
                and (station.get("lat") != 0.0 or station.get("lon") != 0.0)
            ):
                merged[code] = station
    return merged


FREIGHT_MARKERS = re.compile(
    r"\b(FREIGHT|GOODS|PARCEL|LIGHT ENGINE|DEPARTMENTAL|WORKS TRAIN|BALLAST|INSPECTION CAR)\b",
    re.IGNORECASE,
)


def is_passenger_service(raw: dict) -> bool:
    """Conservatively exclude explicitly identified non-passenger rolling stock/services."""
    values = (
        raw.get("type"), raw.get("train_type"), raw.get("category"),
        raw.get("service_type"), raw.get("serviceCategory"), raw.get("trainName"),
        raw.get("name"), raw.get("train_name"),
    )
    return not any(FREIGHT_MARKERS.search(str(value or "")) for value in values)


def datameet_train_rows(
    trains_path: Path,
    schedules_path: Path,
    station_directory: dict[str, dict],
) -> list[dict]:
    """Convert DataMeet GeoJSON train features + stop table to complete route records.

    DataMeet schedule rows do not publish a numeric per-stop distance. We derive cumulative
    route distance from the pinned CC0 station coordinates, scaled to the train's published
    total distance when available. These derived distances are explicitly identified in the
    source report; no railway-site request or scraping is involved.
    """
    train_payload = load_json(trains_path)
    features = train_payload.get("features", []) if isinstance(train_payload, dict) else []
    masters: dict[int, dict] = {}
    for feature in features:
        props = feature.get("properties") or {}
        number_raw = props.get("number") or props.get("train_number")
        if not number_raw or not is_passenger_service(props):
            continue
        try:
            number = train_number(number_raw)
        except ValueError:
            continue
        masters[number] = props

    schedule_payload = load_json(schedules_path)
    if not isinstance(schedule_payload, list):
        raise ValueError("DataMeet schedules.json must contain an array of stop rows")
    grouped: dict[int, list[dict]] = {}
    for row in schedule_payload:
        if not isinstance(row, dict):
            continue
        try:
            number = train_number(row.get("train_number") or row.get("train_no"))
        except ValueError:
            continue
        if number in masters:
            grouped.setdefault(number, []).append(row)

    converted: list[dict] = []
    missing_coordinate_routes = 0
    for number, master in masters.items():
        raw_stops = sorted(
            grouped.get(number, []),
            key=lambda row: (int(row.get("id") or 0), str(row.get("station_code") or "")),
        )
        if len(raw_stops) < 2:
            continue
        stops = []
        cumulative = 0.0
        coords_ok = True
        previous = None
        for index, row in enumerate(raw_stops, start=1):
            code = str(row.get("station_code") or "").strip().upper()
            if not STATION_CODE.fullmatch(code):
                coords_ok = False
                break
            station = station_directory.get(code)
            if station is None or (station.get("lat") == 0.0 and station.get("lon") == 0.0):
                coords_ok = False
                break
            if previous is not None:
                cumulative += haversine_km(
                    (previous["lat"], previous["lon"]), (station["lat"], station["lon"])
                )
            arrival = row.get("arrival")
            departure = row.get("departure")
            stops.append({
                "sequence": index,
                "stationCode": code,
                "stationName": row.get("station_name") or station["name"],
                "arrivalTime": None if str(arrival).strip().lower() in {"none", "null", ""} else arrival,
                "departureTime": None if str(departure).strip().lower() in {"none", "null", ""} else departure,
                "journeyDay": row.get("day"),
                "_geodesic_distance": cumulative,
            })
            previous = station
        if not coords_ok or len(stops) < 2 or cumulative <= 0.0:
            missing_coordinate_routes += 1
            continue
        total = master.get("distance")
        scale = float(total) / cumulative if total is not None and float(total) > 0 else 1.0
        for stop in stops:
            stop["distance"] = round(stop.pop("_geodesic_distance") * scale, 2)
        converted.append({
            "trainNumber": str(number).zfill(5),
            "trainName": master.get("name") or f"Train {number}",
            "type": master.get("type") or "EXP",
            "runningDays": master.get("runningDays", master.get("run_days")),
            "overallDistanceKm": float(total) if total is not None else None,
            "completeOrderedRoute": stops,
            "_source": "datameet/railways",
            "_distance_method": "station-coordinate geodesic scaled to published route total",
        })
    print(
        f"[datameet] converted {len(converted):,} passenger routes; "
        f"skipped {missing_coordinate_routes:,} routes with insufficient stop coordinates.",
        flush=True,
    )
    return converted


def load_aliases(path: Path | None) -> list[dict]:
    if path is None or not path.is_file():
        return []
    document = load_json(path)
    aliases = document.get("aliases", []) if isinstance(document, dict) else document
    if not isinstance(aliases, list):
        raise ValueError("alias file must contain an aliases array")
    checked = []
    seen = {}
    for raw in aliases:
        if not isinstance(raw, dict):
            raise ValueError("each alias record must be an object")
        old = train_number(raw.get("previous_train_no", raw.get("alias_train_no")))
        new = train_number(raw.get("canonical_train_no"))
        if old == new:
            raise ValueError(f"alias maps a train number to itself: {old}")
        if old in seen and seen[old] != new:
            raise ValueError(f"conflicting canonical numbers for alias {old}")
        source_url = str(raw.get("source_url") or "").strip()
        if not source_url.startswith("https://"):
            raise ValueError(f"alias {old}->{new} has no source URL")
        seen[old] = new
        checked.append({
            "previous_train_no": old,
            "canonical_train_no": new,
            "effective_from": raw.get("effective_from"),
            "effective_to": raw.get("effective_to"),
            "source_url": source_url,
            "canonical_name": raw.get("canonical_name"),
        })
    for old in seen:
        current, visited = old, set()
        while current in seen:
            if current in visited:
                raise ValueError(f"train alias cycle detected at {current}")
            visited.add(current)
            current = seen[current]
    return checked


def resolve_alias(number: int, aliases: dict[int, int]) -> int:
    visited = set()
    while number in aliases:
        if number in visited:
            raise ValueError(f"alias cycle detected at train {number}")
        visited.add(number)
        number = aliases[number]
    return number


def route_from_train(raw: dict, station_directory: dict[str, dict]) -> dict | None:
    number_raw = raw.get("trainNumber", raw.get("train_no", raw.get("train_number")))
    number = train_number(number_raw)
    name = str(raw.get("trainName") or raw.get("name") or raw.get("train_name") or f"Train {number}").strip()
    kind = service_type(raw.get("type") or raw.get("train_type"))
    days = run_day_mask(raw.get("runningDays", raw.get("run_days", raw.get("days_of_run"))))
    source_stops = raw.get("completeOrderedRoute") or raw.get("route") or raw.get("stops")
    if not isinstance(source_stops, list) or len(source_stops) < 2:
        return None

    normalized = []
    seen = set()
    previous_clock = -1
    previous_distance = 0.0
    previous_station = None
    for index, stop in enumerate(source_stops, start=1):
        if not isinstance(stop, dict):
            raise ValueError(f"{number}: route stop {index} is not an object")
        code = str(stop.get("stationCode") or stop.get("station_code") or stop.get("code") or "").strip().upper()
        if not STATION_CODE.fullmatch(code):
            raise ValueError(f"{number}: invalid station code at route stop {index}")
        seq_raw = stop.get("sequence", stop.get("stop_seq", index))
        sequence = int(seq_raw)
        if sequence < 1 or (normalized and sequence <= normalized[-1]["sequence"]):
            raise ValueError(f"{number}: stop sequence is not strictly increasing")
        key = (number, code, sequence)
        if key in seen:
            continue
        seen.add(key)

        station = station_directory.get(code) or {
            "code": code,
            "name": str(stop.get("stationName") or stop.get("station_name") or code).strip(),
            "lat": 0.0,
            "lon": 0.0,
        }
        arrival_clock = parse_clock(stop.get("arrivalTime", stop.get("arrival")))
        departure_clock = parse_clock(stop.get("departureTime", stop.get("departure")))
        if arrival_clock is None and departure_clock is None:
            raise ValueError(f"{number}: stop {code} has no arrival or departure time")
        if arrival_clock is None:
            arrival_clock = departure_clock
        if departure_clock is None:
            departure_clock = arrival_clock

        journey_day = stop.get("journeyDay", stop.get("day"))
        if journey_day is not None:
            day_number = int(journey_day)
            if not 1 <= day_number <= 30:
                raise ValueError(f"{number}: invalid journeyDay at {code}")
            base = (day_number - 1) * 1440
        else:
            base = max(0, previous_clock // 1440 * 1440) if previous_clock >= 0 else 0
        arrival = base + int(arrival_clock)
        departure = base + int(departure_clock)
        if departure < arrival:
            departure += 1440
        while arrival < previous_clock and journey_day is None:
            arrival += 1440
            departure += 1440
        if arrival < previous_clock and journey_day is not None:
            raise ValueError(f"{number}: time moves backwards at {code} despite journeyDay")
        previous_clock = max(arrival, departure)

        distance_raw = stop.get("distance", stop.get("distanceKm", stop.get("distance_km")))
        if distance_raw is not None:
            distance = float(distance_raw)
        elif previous_station is not None:
            a = (previous_station["lat"], previous_station["lon"])
            b = (station["lat"], station["lon"])
            if a == (0.0, 0.0) or b == (0.0, 0.0):
                raise ValueError(f"{number}: missing distance and station coordinates at {code}")
            distance = previous_distance + haversine_km(a, b)
        else:
            distance = 0.0
        if not math.isfinite(distance) or distance < previous_distance:
            raise ValueError(f"{number}: invalid/non-monotonic distance at {code}")
        previous_distance = distance
        previous_station = station
        normalized.append({
            "sequence": sequence,
            "station": station,
            "arrival_min": arrival,
            "departure_min": departure,
            "distance_km": distance,
        })

    if len(normalized) < 2:
        return None
    overall = raw.get("overallDistanceKm", raw.get("distance_km"))
    if overall is not None and float(overall) + 0.01 < normalized[-1]["distance_km"]:
        raise ValueError(f"{number}: route stop distance exceeds overallDistanceKm")
    return {
        "train_no": number,
        "name": name,
        "type": kind,
        "run_days": days,
        "stops": normalized,
    }


def ensure_v2_schema(conn: sqlite3.Connection) -> None:
    train_columns = {row[1] for row in conn.execute("PRAGMA table_info(trains)")}
    if "previous_train_no" not in train_columns:
        conn.execute("ALTER TABLE trains ADD COLUMN previous_train_no INTEGER")
    conn.execute(
        """
        CREATE TABLE IF NOT EXISTS train_aliases (
            alias_train_no INTEGER NOT NULL PRIMARY KEY,
            canonical_train_no INTEGER NOT NULL,
            effective_from TEXT,
            effective_to TEXT,
            source_url TEXT NOT NULL
        )
        """
    )
    conn.execute(
        "CREATE INDEX IF NOT EXISTS idx_train_aliases_canonical ON train_aliases(canonical_train_no)"
    )
    conn.execute("PRAGMA user_version = 2")


def existing_route(conn: sqlite3.Connection, number: int) -> list[dict]:
    rows = conn.execute(
        """
        SELECT sch.stop_seq, st.code, sch.arrival_min, sch.departure_min, sch.distance_km
        FROM schedules sch JOIN stations st ON st.id = sch.station_id
        WHERE sch.train_no = ? ORDER BY sch.stop_seq
        """,
        (number,),
    ).fetchall()
    return [
        {"sequence": int(r[0]), "code": str(r[1]).upper(), "arrival_min": int(r[2]),
         "departure_min": int(r[3]), "distance_km": float(r[4])}
        for r in rows
    ]


def route_score(route: list[dict]) -> int:
    if not route:
        return 0
    timed = sum(1 for row in route if row.get("arrival_min") is not None and row.get("departure_min") is not None)
    distanced = sum(1 for row in route if row.get("distance_km") is not None and float(row["distance_km"]) >= 0)
    return len(route) * 1000 + timed * 10 + distanced


def ensure_station_id(conn: sqlite3.Connection, station: dict, cache: dict[str, int]) -> int:
    code = station["code"]
    if code in cache:
        current_id = cache[code]
        conn.execute(
            """
            UPDATE stations SET
                name = CASE WHEN name IS NULL OR TRIM(name) = '' OR name = code THEN ? ELSE name END,
                lat = CASE WHEN lat = 0 AND ? != 0 THEN ? ELSE lat END,
                lon = CASE WHEN lon = 0 AND ? != 0 THEN ? ELSE lon END
            WHERE id = ?
            """,
            (station["name"], station["lat"], station["lat"], station["lon"], station["lon"], current_id),
        )
        return current_id
    next_id = int(conn.execute("SELECT COALESCE(MAX(id), 0) + 1 FROM stations").fetchone()[0])
    conn.execute(
        "INSERT INTO stations(id, code, name, lat, lon) VALUES(?, ?, ?, ?, ?)",
        (next_id, code, station["name"], station["lat"], station["lon"]),
    )
    cache[code] = next_id
    return next_id


def import_trains(
    conn: sqlite3.Connection,
    train_rows: list[dict],
    station_directory: dict[str, dict],
    alias_rows: list[dict],
) -> Counter:
    counts = Counter()
    aliases = {row["previous_train_no"]: row["canonical_train_no"] for row in alias_rows}
    candidates: dict[int, dict] = {}
    errors = Counter()

    # Normalize every candidate; exclude explicit freight/non-passenger services.
    # If multiple pinned snapshots include the same train, keep the route with the best stop coverage.
    for raw in train_rows:
        if not isinstance(raw, dict):
            counts["invalid_train_rows"] += 1
            continue
        if not is_passenger_service(raw):
            counts["freight_excluded"] += 1
            continue
        try:
            candidate = route_from_train(raw, station_directory)
            if candidate is None:
                counts["incomplete_routes"] += 1
                continue
            canonical = resolve_alias(candidate["train_no"], aliases)
            candidate["source_train_no"] = candidate["train_no"]
            candidate["train_no"] = canonical
            previous = candidates.get(canonical)
            if previous is None or route_score(candidate["stops"]) > route_score(previous["stops"]):
                candidates[canonical] = candidate
        except (ValueError, TypeError, KeyError) as error:
            errors[str(error).split(":")[0]] += 1
            counts["invalid_train_rows"] += 1
    counts["invalid_reason_groups"] = len(errors)

    station_cache = {
        str(code).upper(): int(station_id)
        for station_id, code in conn.execute("SELECT id, code FROM stations")
    }
    for code, station in station_directory.items():
        ensure_station_id(conn, station, station_cache)

    for number, candidate in sorted(candidates.items()):
        old_train = conn.execute(
            "SELECT name, run_days, type, previous_train_no FROM trains WHERE train_no = ?",
            (number,),
        ).fetchone()
        primary_previous = next(
            (row["previous_train_no"] for row in alias_rows if row["canonical_train_no"] == number),
            None,
        )
        if old_train is None:
            conn.execute(
                """
                INSERT INTO trains(train_no, name, run_days, type, previous_train_no)
                VALUES(?, ?, ?, ?, ?)
                """,
                (number, candidate["name"], candidate["run_days"], candidate["type"], primary_previous),
            )
            counts["trains_added"] += 1
        else:
            new_name = candidate["name"] if candidate["name"] else old_train[0]
            new_days = candidate["run_days"] if candidate["run_days"] else int(old_train[1] or 0)
            new_type = candidate["type"] or old_train[2]
            new_previous = primary_previous or old_train[3]
            if (new_name, new_days, new_type, new_previous) != (
                old_train[0], int(old_train[1] or 0), old_train[2], old_train[3]
            ):
                conn.execute(
                    """
                    UPDATE trains SET name=?, run_days=?, type=?, previous_train_no=?
                    WHERE train_no=?
                    """,
                    (new_name, new_days, new_type, new_previous, number),
                )
                counts["trains_updated"] += 1

        proposed = candidate["stops"]
        current = existing_route(conn, number)
        # Never replace a route with fewer stops. A same-length route must have
        # better timing/distance coverage to be accepted.
        old_by_key = {(row["code"], row["sequence"]): row for row in current}
        proposed_by_key = {
            (stop["station"]["code"], stop["sequence"]): stop for stop in proposed
        }
        same_route = len(current) == len(proposed) and all(
            key in old_by_key
            and old_by_key[key]["arrival_min"] == stop["arrival_min"]
            and old_by_key[key]["departure_min"] == stop["departure_min"]
            and abs(old_by_key[key]["distance_km"] - stop["distance_km"]) < 0.01
            for key, stop in proposed_by_key.items()
        )
        replace_route = not current or (
            len(proposed) >= len(current)
            and (
                route_score(proposed) > route_score(current)
                or (len(proposed) == len(current) and not same_route)
            )
        )
        if not replace_route:
            counts["routes_unchanged" if same_route else "routes_preserved"] += 1
            continue

        if current:
            conn.execute("DELETE FROM schedules WHERE train_no = ?", (number,))
        for stop in proposed:
            station = stop["station"]
            station_id = ensure_station_id(conn, station, station_cache)
            conn.execute(
                """
                INSERT INTO schedules(
                    train_no, station_id, stop_seq, arrival_min, departure_min, distance_km, platform_hint
                ) VALUES(?, ?, ?, ?, ?, ?, NULL)
                """,
                (
                    number, station_id, stop["sequence"], stop["arrival_min"],
                    stop["departure_min"], stop["distance_km"],
                ),
            )
            key = (station["code"], stop["sequence"])
            old = old_by_key.get(key)
            if old is None:
                counts["stops_added"] += 1
            elif (
                old["arrival_min"] != stop["arrival_min"]
                or old["departure_min"] != stop["departure_min"]
                or abs(old["distance_km"] - stop["distance_km"]) >= 0.01
            ):
                counts["stops_updated"] += 1
        if current:
            counts["stops_removed"] += len(set(old_by_key) - set(proposed_by_key))
            counts["routes_updated"] += 1
        else:
            counts["routes_added"] += 1

    return counts


def apply_aliases(conn: sqlite3.Connection, aliases: list[dict]) -> Counter:
    counts = Counter()
    for row in aliases:
        previous = row["previous_train_no"]
        canonical = row["canonical_train_no"]

        # Remove a stale reverse-direction alias from an earlier catalogue. Without this,
        # a renumbering correction such as 16123 -> 20623 would leave both directions
        # present and resolve_alias() would correctly reject the resulting cycle.
        conn.execute(
            "DELETE FROM train_aliases WHERE alias_train_no = ? AND canonical_train_no = ?",
            (canonical, previous),
        )

        old_row = conn.execute(
            "SELECT name, run_days, type FROM trains WHERE train_no = ?", (previous,)
        ).fetchone()
        current = conn.execute(
            "SELECT name, run_days, type, previous_train_no FROM trains WHERE train_no = ?", (canonical,)
        ).fetchone()

        # If only the old train is in the source, clone its master and full route to
        # the canonical number. The old row remains for historical lookups but is hidden
        # from duplicate search results by the alias-aware DAO.
        if current is None and old_row is not None:
            conn.execute(
                """
                INSERT INTO trains(train_no, name, run_days, type, previous_train_no)
                VALUES(?, ?, ?, ?, ?)
                """,
                (
                    canonical, row.get("canonical_name") or old_row[0],
                    int(old_row[1] or 0), old_row[2], previous,
                ),
            )
            conn.execute(
                """
                INSERT OR IGNORE INTO schedules(
                    train_no, station_id, stop_seq, arrival_min, departure_min, distance_km, platform_hint
                )
                SELECT ?, station_id, stop_seq, arrival_min, departure_min, distance_km, platform_hint
                FROM schedules WHERE train_no = ?
                """,
                (canonical, previous),
            )
            counts["canonical_clones"] += 1
        elif current is not None:
            if current[3] != previous:
                conn.execute(
                    "UPDATE trains SET previous_train_no = ? WHERE train_no = ?",
                    (previous, canonical),
                )

        before = conn.execute(
            "SELECT canonical_train_no, effective_from, effective_to, source_url "
            "FROM train_aliases WHERE alias_train_no = ?",
            (previous,),
        ).fetchone()
        after = (
            canonical, row.get("effective_from"), row.get("effective_to"), row["source_url"]
        )
        if before is None:
            counts["aliases_added"] += 1
        elif tuple(before) != after:
            counts["aliases_updated"] += 1
        conn.execute(
            """
            INSERT OR REPLACE INTO train_aliases(
                alias_train_no, canonical_train_no, effective_from, effective_to, source_url
            ) VALUES(?, ?, ?, ?, ?)
            """,
            (previous, canonical, row.get("effective_from"), row.get("effective_to"), row["source_url"]),
        )
    return counts


def run_corridor_benchmark(conn: sqlite3.Connection, benchmark_path: Path | None) -> dict:
    if benchmark_path is None or not benchmark_path.is_file():
        return {"available": False, "reason": "benchmark file not supplied"}
    data = load_json(benchmark_path)
    aliases = dict(conn.execute("SELECT alias_train_no, canonical_train_no FROM train_aliases"))
    results = []
    pass_numbers, missing_numbers, mismatch_numbers = [], [], []
    for service in data.get("services", []):
        service_result = {"train_numbers": service["train_numbers"], "name": service.get("name"), "routes": []}
        for requested_number in service["train_numbers"]:
            number = resolve_alias(int(requested_number), aliases)
            supplemental_exists = conn.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='schedule_supplemental_details'"
            ).fetchone() is not None
            rows = []
            if supplemental_exists:
                rows = conn.execute(
                    """
                    SELECT station_code, stop_sequence, arrival_min, departure_min, distance_km
                    FROM schedule_supplemental_details
                    WHERE train_no = ? ORDER BY stop_sequence
                    """,
                    (number,),
                ).fetchall()
            if not rows:
                rows = conn.execute(
                    """
                    SELECT st.code, sch.stop_seq, sch.arrival_min, sch.departure_min, sch.distance_km
                    FROM schedules sch JOIN stations st ON st.id = sch.station_id
                    WHERE sch.train_no = ? ORDER BY sch.stop_seq
                    """,
                    (number,),
                ).fetchall()
            codes = [str(row[0]).upper() for row in rows]
            origin_code = str(service.get("from_code") or data.get("corridor_from", "CPT")).upper()
            destination_codes = (
                [str(service["to_code"]).upper()]
                if service.get("to_code")
                else [str(code).upper() for code in service.get("terminal_codes", data.get("terminal_codes", ["SBC", "SMVB"]))]
            )
            origin_index = next((i for i, code in enumerate(codes) if code == origin_code), None)
            end_index = next(
                (i for i, code in enumerate(codes)
                 if code in destination_codes and origin_index is not None and i > origin_index),
                None,
            )
            if origin_index is None or end_index is None:
                missing_numbers.append(int(requested_number))
                service_result["routes"].append({
                    "requested_train_no": requested_number,
                    "resolved_train_no": number,
                    "status": "MISSING_IN_OPEN_DATA",
                    "present": False,
                    "origin_code": origin_code,
                    "destination_codes": destination_codes,
                })
                continue
            origin, end = rows[origin_index], rows[end_index]
            actual_origin_dep = int(origin[3]) % 1440
            actual_arr = int(end[2]) % 1440
            expected_dep = parse_clock(service.get("departure", service.get("cpt_departure")))
            expected_arr = parse_clock(service.get("arrival", service.get("terminal_arrival")))
            dep_match = expected_dep is None or expected_dep == actual_origin_dep
            arr_match = expected_arr is None or expected_arr == actual_arr
            status = "PASS" if dep_match and arr_match else "TIMING_MISMATCH"
            if status == "PASS":
                pass_numbers.append(int(requested_number))
            else:
                mismatch_numbers.append(int(requested_number))
            service_result["routes"].append({
                "requested_train_no": requested_number,
                "resolved_train_no": number,
                "status": status,
                "present": True,
                "from_code": origin_code,
                "to_code": codes[end_index],
                "intermediate_stops": end_index - origin_index - 1,
                "distance_km": round(float(end[4]) - float(origin[4]), 2),
                "actual_origin_departure": f"{actual_origin_dep // 60:02d}:{actual_origin_dep % 60:02d}",
                "expected_origin_departure": service.get("departure", service.get("cpt_departure")),
                "actual_terminal_arrival": f"{actual_arr // 60:02d}:{actual_arr % 60:02d}",
                "expected_terminal_arrival": service.get("arrival", service.get("terminal_arrival")),
                "departure_matches": dep_match,
                "arrival_matches": arr_match,
            })
        results.append(service_result)
    expected_numbers = int(data.get("expected_train_numbers", data.get("expected_total_services", 0)))
    checked_numbers = sum(len(service.get("train_numbers", [])) for service in data.get("services", []))
    return {
        "available": True,
        "input_complete": bool(data.get("complete", False)),
        "expected_total_services": data.get("expected_total_services"),
        "expected_train_numbers": expected_numbers,
        "visible_services_checked": len(results),
        "train_numbers_checked": checked_numbers,
        "pass_train_numbers": sorted(pass_numbers),
        "missing_train_numbers": sorted(missing_numbers),
        "timing_mismatch_train_numbers": sorted(mismatch_numbers),
        "services": results,
    }


def validate_complete_corridor_benchmark(benchmark: dict) -> None:
    if not benchmark.get("available") or not benchmark.get("input_complete"):
        raise RuntimeError("CPT→SBC benchmark is missing or not marked complete.")
    expected = int(benchmark.get("expected_train_numbers") or 0)
    checked = int(benchmark.get("train_numbers_checked") or 0)
    if expected != 25 or checked != expected:
        raise RuntimeError(
            f"CPT→SBC benchmark requires exactly 25 train numbers; checked {checked} (expected {expected})."
        )


def ingest_database(
    database_path: Path,
    train_json: Path,
    station_json: Path | None,
    aliases_json: Path | None,
    benchmark_json: Path | None = None,
    datameet_trains_json: Path | None = None,
    datameet_schedules_json: Path | None = None,
    datameet_stations_json: Path | None = None,
) -> dict:
    if not database_path.is_file():
        raise FileNotFoundError(f"SQLite timetable does not exist: {database_path}")
    if not train_json.is_file():
        raise FileNotFoundError(f"all-India train dataset does not exist: {train_json}")

    station_directory = merge_station_maps(
        load_station_map(station_json),
        load_station_map(datameet_stations_json),
    )
    aliases = load_aliases(aliases_json)
    train_payload = load_json(train_json)
    if isinstance(train_payload, dict):
        train_rows = train_payload.get("trains", train_payload.get("data", train_payload.get("features", [])))
    else:
        train_rows = train_payload
    if not isinstance(train_rows, list):
        raise ValueError("train source must be a JSON array (or object containing trains/data/features)")

    datameet_rows = []
    if datameet_trains_json is not None or datameet_schedules_json is not None:
        if datameet_trains_json is None or datameet_schedules_json is None:
            raise ValueError("DataMeet merge requires trains.json and schedules.json together")
        datameet_rows = datameet_train_rows(
            datameet_trains_json, datameet_schedules_json, station_directory
        )
    all_train_rows = list(train_rows) + datameet_rows

    connection = sqlite3.connect(str(database_path))
    connection.row_factory = sqlite3.Row
    try:
        before_counts = {
            "stations": int(connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0]),
            "trains": int(connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0]),
            "schedule_rows": int(connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0]),
            "aliases": int(connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0])
            if connection.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='train_aliases'"
            ).fetchone() else 0,
        }
        ensure_v2_schema(connection)
        with connection:
            counts = import_trains(connection, all_train_rows, station_directory, aliases)
            counts["datameet_candidate_routes"] = len(datameet_rows)
            counts["mit_candidate_rows"] = len(train_rows)
            alias_counts = apply_aliases(connection, aliases)
            counts.update(alias_counts)
        quick_check = connection.execute("PRAGMA quick_check").fetchone()[0]
        if quick_check != "ok":
            raise sqlite3.DatabaseError(f"SQLite quick_check failed: {quick_check}")
        train_count = connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0]
        stop_count = connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0]
        station_count = connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0]
        categories = {
            "6xxxx": connection.execute("SELECT COUNT(*) FROM trains WHERE train_no BETWEEN 60000 AND 69999").fetchone()[0],
            "5xxxx": connection.execute("SELECT COUNT(*) FROM trains WHERE train_no BETWEEN 50000 AND 59999").fetchone()[0],
            "0xxxx_numeric": connection.execute("SELECT COUNT(*) FROM trains WHERE train_no BETWEEN 1 AND 9999").fetchone()[0],
            "20xxx": connection.execute("SELECT COUNT(*) FROM trains WHERE train_no BETWEEN 20000 AND 20999").fetchone()[0],
        }
        alias_count = int(connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0])
        unknown_run_days = int(
            connection.execute("SELECT COUNT(*) FROM trains WHERE run_days = 0").fetchone()[0]
        )
        type_counts = {
            str(kind or "UNKNOWN"): int(count)
            for kind, count in connection.execute(
                "SELECT type, COUNT(*) FROM trains GROUP BY type ORDER BY type"
            )
        }
        benchmark = run_corridor_benchmark(connection, benchmark_json)
        print(
            "[all-india] source rows={:,} (MIT) + {:,} (DataMeet routes); final stations={:,}, "
            "trains={:,}, stops={:,}, aliases={:,}; unknown run-days={:,}.".format(
                len(train_rows), len(datameet_rows), station_count, train_count,
                stop_count, alias_count, unknown_run_days
            ),
            flush=True,
        )
        if counts.get("invalid_train_rows", 0):
            print(
                f"[all-india] skipped {counts['invalid_train_rows']:,} invalid train row(s); "
                "see validation exceptions when running the importer directly.",
                file=sys.stderr,
            )
        return {
            "before": before_counts,
            "after": {
                "stations": station_count,
                "trains": train_count,
                "schedule_rows": stop_count,
                "aliases": alias_count,
            },
            "stations": station_count,
            "trains": train_count,
            "stops": stop_count,
            "aliases": alias_count,
            "unknown_run_days": unknown_run_days,
            "train_type_counts": type_counts,
            "category_counts": categories,
            "counts": dict(counts),
            "corridor_benchmark": benchmark,
            "sqlite_quick_check": quick_check,
        }
    finally:
        connection.close()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path, required=True, help="Existing timetable.db to update")
    parser.add_argument("--trains", type=Path, required=True, help="Local MIT Indian-Railway-Data trains.json")
    parser.add_argument("--stations", type=Path, default=None, help="Optional companion MIT stations.json")
    parser.add_argument("--datameet-trains", type=Path, default=None)
    parser.add_argument("--datameet-schedules", type=Path, default=None)
    parser.add_argument("--datameet-stations", type=Path, default=None)
    parser.add_argument("--aliases", type=Path, default=Path("datasets/train_aliases.json"))
    parser.add_argument("--benchmark", type=Path, default=Path("datasets/cpt_sbc_benchmark.json"))
    args = parser.parse_args()
    report = ingest_database(
        args.database, args.trains, args.stations, args.aliases, args.benchmark,
        args.datameet_trains, args.datameet_schedules, args.datameet_stations
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"[all-india-ingest] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
