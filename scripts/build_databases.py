#!/usr/bin/env python3
"""
Find Your Train — Real-Source-Only Offline SQLite Database Pipeline.

Generates databases from DataMeet stations.json, trains.json and schedules.json;
HOT/OSM India railway linework via HDX; and real MCC 404/405 geolocated cell
exports from KaggleHub, OpenCelliD or compatible local data/ CSV files.
Eligible opt-in train_pings may supplement tower observations.

No demo, mock, seed or synthetic timetable or cell-tower fallback is supported.
Missing required sources or no usable real towers cause the build to fail.
"""

from __future__ import annotations

import argparse
from contextlib import contextmanager
import csv
import gzip
from array import array
import hashlib
import io
import json
import math
import re
import shutil
import sqlite3
import struct
import sys
import tempfile
import time
import zipfile
from collections import defaultdict
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Dict, Iterable, Iterator, List, Optional, Sequence, Tuple

import numpy as np
from scipy.spatial import cKDTree

EARTH_RADIUS_KM = 6371.0088
GRID_CELL_DEG = 0.05  # ~5.5 km spatial grid bucket for fast tower-to-track matching
GRID_SAMPLE_STEP_DEG = GRID_CELL_DEG * 0.25
GRID_SAMPLE_MARGIN_KM = 1.5
INDIA_MCCS = {404, 405}
INDIA_TIMEZONE = timezone(timedelta(hours=5, minutes=30))
DAY_BIT_ORDER = ["mon", "tue", "wed", "thu", "fri", "sat", "sun"]

TrackEdge = Tuple[float, float, float, float]  # (alat, alon, blat, blon)
ScheduleSegment = Tuple[int, float, float, float, float, float]  # (seg_id, alat, alon, blat, blon, seg_len_km)
HdxFeature = Tuple[str, object, dict]  # (geom_type, coords_or_edges, properties)


@contextmanager
def timed_phase(label: str):
    """Emit wall-clock timings for expensive data-pipeline phases."""
    started = time.perf_counter()
    print(f"[timing] START {label}", flush=True)
    try:
        yield
    finally:
        print(f"[timing] DONE  {label}: {time.perf_counter() - started:.2f}s", flush=True)


def open_text_auto(path: Path):
    if path.suffix.lower() == ".gz":
        return gzip.open(path, mode="rt", encoding="utf-8", errors="replace", newline="")
    return path.open(mode="r", encoding="utf-8", errors="replace", newline="")


def normalize_name(text: str) -> str:
    cleaned = re.sub(r"\b(jn|junction|railway|station|central|cantt|cantonment|terminus|terminal|road)\b", "", text.lower())
    cleaned = re.sub(r"[^a-z0-9]+", " ", cleaned).strip()
    return cleaned


def haversine_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    p1 = math.radians(lat1)
    p2 = math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lon2 - lon1)
    a = math.sin(dp * 0.5) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl * 0.5) ** 2
    return 2.0 * EARTH_RADIUS_KM * math.atan2(math.sqrt(a), math.sqrt(max(0.0, 1.0 - a)))


def project_point_to_segment(
    plat: float,
    plon: float,
    alat: float,
    alon: float,
    blat: float,
    blon: float,
    seg_len_km: float,
) -> Tuple[float, float]:
    """
    Approximate local equirectangular projection of point P onto segment A->B.
    Returns (distance_km, offset_from_a_km).
    """
    ref_lat = math.radians((alat + blat + plat) / 3.0)
    cos_lat = math.cos(ref_lat)
    km_per_deg_lat = 111.195
    km_per_deg_lon = 111.195 * cos_lat

    ax, ay = alon * km_per_deg_lon, alat * km_per_deg_lat
    bx, by = blon * km_per_deg_lon, blat * km_per_deg_lat
    px, py = plon * km_per_deg_lon, plat * km_per_deg_lat

    dx, dy = bx - ax, by - ay
    denom = dx * dx + dy * dy
    if denom <= 1e-12:
        dist = math.hypot(px - ax, py - ay)
        return dist, 0.0

    t = ((px - ax) * dx + (py - ay) * dy) / denom
    t_clamped = max(0.0, min(1.0, t))
    cx = ax + t_clamped * dx
    cy = ay + t_clamped * dy
    dist = math.hypot(px - cx, py - cy)
    offset_km = round(t_clamped * seg_len_km, 2)
    return dist, offset_km


def distance_point_to_edge_km(plat: float, plon: float, edge: TrackEdge) -> float:
    alat, alon, blat, blon = edge
    dist, _ = project_point_to_segment(plat, plon, alat, alon, blat, blon, 1.0)
    return dist


def parse_time_to_min(raw: object, default_day_offset: int = 0) -> Optional[int]:
    if raw is None:
        return None
    if isinstance(raw, (int, float)):
        return int(round(raw))
    text = str(raw).strip()
    if not text or text in {"--", "None", "Source", "Destination", "NULL", "null"}:
        return None
    if text.isdigit():
        return int(text)
    parts = text.split(":")
    if len(parts) >= 2 and parts[0].isdigit() and parts[1].isdigit():
        return default_day_offset * 1440 + int(parts[0]) * 60 + int(parts[1])
    return None


def parse_run_days(raw: object) -> int:
    """Mon=1..Sun=64. Unknown/missing source metadata is 0, never assumed daily."""
    if raw is None:
        return 0
    if isinstance(raw, dict):
        mask = 0
        for index, day in enumerate(DAY_BIT_ORDER):
            value = raw.get(day, raw.get(day.title(), raw.get(day.upper())))
            if value is True or str(value).strip().lower() in {"1", "true", "yes", "y"}:
                mask |= 1 << index
        return mask
    if isinstance(raw, (list, tuple, set)):
        if len(raw) == 7 and all(isinstance(value, bool) for value in raw):
            return sum((1 << index) for index, enabled in enumerate(raw) if enabled)
        raw = ",".join(str(value) for value in raw)
    if isinstance(raw, int):
        return raw if 0 <= raw <= 127 else 0
    text = str(raw).strip().lower()
    if not text:
        return 0
    if len(text) == 7 and set(text).issubset({"0", "1"}):
        return sum((1 << idx) for idx, char in enumerate(text) if char == "1")
    if text in {"daily", "all", "every day", "1111111"}:
        return 127
    if text.isdigit():
        val = int(text)
        return val if 0 <= val <= 127 else 0
    if len(text) == 7 and set(text.upper()).issubset(set("MTWTFSS")):
        # Positional MTWTFSS spelling, including the repeated Tue/Thu and Sat/Sun initials.
        return 127
    day_aliases = {
        "monday": "mon", "mon": "mon", "tuesday": "tue", "tue": "tue",
        "wednesday": "wed", "wed": "wed", "thursday": "thu", "thu": "thu",
        "friday": "fri", "fri": "fri", "saturday": "sat", "sat": "sat",
        "sunday": "sun", "sun": "sun",
    }
    tokens = re.findall(r"[a-z]+", text)
    normalized = {day_aliases[token] for token in tokens if token in day_aliases}
    return sum((1 << idx) for idx, day in enumerate(DAY_BIT_ORDER) if day in normalized)


# ---------------------------------------------------------------------------
# HDX hotosm_ind_railways parsers (GeoJSON, ZIP, GeoPackage .gpkg, .shp)
# ---------------------------------------------------------------------------

def _centroid_of_ring(ring: Sequence[Sequence[float]]) -> Optional[Tuple[float, float]]:
    if not ring:
        return None
    valid = [pt for pt in ring if isinstance(pt, (list, tuple)) and len(pt) >= 2]
    if not valid:
        return None
    avg_lon = sum(float(pt[0]) for pt in valid) / len(valid)
    avg_lat = sum(float(pt[1]) for pt in valid) / len(valid)
    return avg_lat, avg_lon


def _iter_geojson_payload(payload: dict) -> Iterator[HdxFeature]:
    features = payload.get("features")
    if isinstance(features, list):
        for feat in features:
            if not isinstance(feat, dict):
                continue
            geom = feat.get("geometry") or {}
            props = feat.get("properties") or {}
            gtype = geom.get("type")
            coords = geom.get("coordinates")
            if gtype and coords is not None:
                yield (gtype, coords, props)
    elif "elements" in payload and isinstance(payload["elements"], list):
        # Also supports Overpass JSON seamlessly
        for el in payload["elements"]:
            tags = el.get("tags") or {}
            if "lat" in el and "lon" in el:
                yield ("Point", [float(el["lon"]), float(el["lat"])], tags)
            elif "center" in el and isinstance(el["center"], dict):
                yield ("Point", [float(el["center"]["lon"]), float(el["center"]["lat"])], tags)


def _parse_wkb_geometry(wkb: bytes, offset: int = 0) -> Tuple[Optional[str], object, int]:
    """Minimal pure-stdlib WKB parser for GeoPackage (Point, LineString, MultiLineString, Polygon)."""
    if offset + 5 > len(wkb):
        return None, None, len(wkb)
    endian = "<" if wkb[offset] == 1 else ">"
    gtype_raw = struct.unpack_from(f"{endian}I", wkb, offset + 1)[0]
    offset += 5

    # Strip ISO Z/M/ZM or EWKB SRID flags
    has_z = False
    has_m = False
    if gtype_raw & 0x20000000:  # EWKB SRID flag
        offset += 4
        gtype_raw &= ~0x20000000
    if gtype_raw & 0x80000000:
        has_z = True
        gtype_raw &= ~0x80000000
    if gtype_raw & 0x40000000:
        has_m = True
        gtype_raw &= ~0x40000000

    base_type = gtype_raw % 1000
    if gtype_raw >= 1000:
        iso_dim = gtype_raw // 1000
        has_z = iso_dim in (1, 3)
        has_m = iso_dim in (2, 3)

    coord_stride = 2 + (1 if has_z else 0) + (1 if has_m else 0)
    pt_fmt = f"{endian}{coord_stride}d"
    pt_bytes = coord_stride * 8

    if base_type == 1:  # Point
        if offset + pt_bytes > len(wkb):
            return None, None, len(wkb)
        vals = struct.unpack_from(pt_fmt, wkb, offset)
        return "Point", [vals[0], vals[1]], offset + pt_bytes

    if base_type == 2:  # LineString
        num_pts = struct.unpack_from(f"{endian}I", wkb, offset)[0]
        offset += 4
        pts = []
        for _ in range(num_pts):
            if offset + pt_bytes > len(wkb):
                break
            vals = struct.unpack_from(pt_fmt, wkb, offset)
            pts.append([vals[0], vals[1]])
            offset += pt_bytes
        return "LineString", pts, offset

    if base_type == 3:  # Polygon
        num_rings = struct.unpack_from(f"{endian}I", wkb, offset)[0]
        offset += 4
        rings = []
        for _ in range(num_rings):
            num_pts = struct.unpack_from(f"{endian}I", wkb, offset)[0]
            offset += 4
            ring = []
            for _ in range(num_pts):
                if offset + pt_bytes > len(wkb):
                    break
                vals = struct.unpack_from(pt_fmt, wkb, offset)
                ring.append([vals[0], vals[1]])
                offset += pt_bytes
            rings.append(ring)
        return "Polygon", rings, offset

    if base_type == 5:  # MultiLineString
        num_lines = struct.unpack_from(f"{endian}I", wkb, offset)[0]
        offset += 4
        lines = []
        for _ in range(num_lines):
            sub_t, sub_c, offset = _parse_wkb_geometry(wkb, offset)
            if sub_t == "LineString" and sub_c:
                lines.append(sub_c)
        return "MultiLineString", lines, offset

    if base_type == 6:  # MultiPolygon
        num_polys = struct.unpack_from(f"{endian}I", wkb, offset)[0]
        offset += 4
        polys = []
        for _ in range(num_polys):
            sub_t, sub_c, offset = _parse_wkb_geometry(wkb, offset)
            if sub_t == "Polygon" and sub_c:
                polys.append(sub_c)
        return "MultiPolygon", polys, offset

    return None, None, len(wkb)


def _decode_gpkg_geom(blob: Optional[bytes]) -> Tuple[Optional[str], object]:
    """Strips GeoPackage GP binary header and parses WKB geometry."""
    if not blob or len(blob) < 8 or blob[:2] != b"GP":
        return None, None
    flags = blob[3]
    envelope_indicator = (flags >> 1) & 0x07
    envelope_bytes = {0: 0, 1: 32, 2: 48, 3: 48, 4: 64}.get(envelope_indicator, 0)
    wkb_start = 8 + envelope_bytes
    if wkb_start >= len(blob):
        return None, None
    gtype, coords, _ = _parse_wkb_geometry(blob, wkb_start)
    return gtype, coords


def _iter_gpkg_features(gpkg_path: Path) -> Iterator[HdxFeature]:
    conn = sqlite3.connect(str(gpkg_path))
    conn.row_factory = sqlite3.Row
    try:
        tables = conn.execute(
            "SELECT table_name, column_name FROM gpkg_geometry_columns"
        ).fetchall()
    except sqlite3.Error as exc:
        print(f"[hdx] WARNING: Could not read gpkg_geometry_columns in {gpkg_path}: {exc}")
        conn.close()
        return

    for table_row in tables:
        table_name = table_row["table_name"]
        geom_col = table_row["column_name"]
        try:
            cursor = conn.execute(f'SELECT * FROM "{table_name}"')
            for row in cursor:
                blob = row[geom_col]
                gtype, coords = _decode_gpkg_geom(blob)
                if not gtype or coords is None:
                    continue
                props = {k: row[k] for k in row.keys() if k != geom_col}
                yield (gtype, coords, props)
        except sqlite3.Error as exc:
            print(f"[hdx] WARNING: Failed reading layer {table_name} in {gpkg_path}: {exc}")
    conn.close()


def _parse_dbf_records(dbf_path: Path) -> List[dict]:
    """Minimal stdlib DBF attribute reader companion for ESRI Shapefiles."""
    if not dbf_path.exists():
        return []
    data = dbf_path.read_bytes()
    if len(data) < 32:
        return []
    num_records, header_len, record_len = struct.unpack_from("<IHH", data, 4)
    fields: List[Tuple[str, int]] = []
    pos = 32
    while pos < header_len - 1 and data[pos] != 0x0D:
        raw_name = data[pos : pos + 11].split(b"\x00", 1)[0].decode("ascii", errors="ignore").strip()
        flen = data[pos + 16]
        fields.append((raw_name, flen))
        pos += 32

    records: List[dict] = []
    rec_pos = header_len
    for _ in range(num_records):
        if rec_pos + record_len > len(data):
            break
        rec_bytes = data[rec_pos : rec_pos + record_len]
        rec_pos += record_len
        if rec_bytes[0:1] == b"*":  # deleted record
            continue
        cur = 1
        row: dict = {}
        for name, flen in fields:
            val = rec_bytes[cur : cur + flen].decode("utf-8", errors="replace").strip()
            cur += flen
            if val:
                row[name] = val
        records.append(row)
    return records


def _iter_shp_features(shp_path: Path) -> Iterator[HdxFeature]:
    """Minimal pure-stdlib ESRI Shapefile reader (Point=1, PolyLine=3, Polygon=5)."""
    dbf_records = _parse_dbf_records(shp_path.with_suffix(".dbf"))
    raw = shp_path.read_bytes()
    if len(raw) < 100:
        return

    pos = 100
    rec_idx = 0
    while pos + 8 <= len(raw):
        _rec_no, content_len_words = struct.unpack_from(">II", raw, pos)
        pos += 8
        content_len = content_len_words * 2
        if pos + content_len > len(raw):
            break
        rec = raw[pos : pos + content_len]
        pos += content_len
        props = dbf_records[rec_idx] if rec_idx < len(dbf_records) else {}
        rec_idx += 1

        if len(rec) < 4:
            continue
        shape_type = struct.unpack_from("<i", rec, 0)[0]
        if shape_type == 1 and len(rec) >= 20:  # Point
            lon, lat = struct.unpack_from("<dd", rec, 4)
            yield ("Point", [lon, lat], props)
        elif shape_type in (3, 5) and len(rec) >= 44:  # PolyLine / Polygon
            num_parts, num_pts = struct.unpack_from("<ii", rec, 36)
            parts_off = 44
            pts_off = parts_off + num_parts * 4
            if pts_off + num_pts * 16 > len(rec):
                continue
            part_starts = list(struct.unpack_from(f"<{num_parts}i", rec, parts_off))
            part_starts.append(num_pts)
            pts = [
                list(struct.unpack_from("<dd", rec, pts_off + i * 16))
                for i in range(num_pts)
            ]
            lines = [pts[part_starts[i] : part_starts[i + 1]] for i in range(num_parts)]
            if shape_type == 3:
                yield ("MultiLineString", lines, props)
            else:
                yield ("Polygon", lines, props)


def _expand_hdx_inputs(paths: Sequence[Path]) -> List[Path]:
    expanded: List[Path] = []
    supported = {".geojson", ".json", ".gz", ".zip", ".gpkg", ".shp"}
    for p in paths:
        if not p.exists():
            print(f"[hdx] WARNING: Path does not exist: {p}")
            continue
        if p.is_dir():
            for child in sorted(p.rglob("*")):
                if child.is_file() and child.suffix.lower() in supported:
                    expanded.append(child)
        else:
            expanded.append(p)
    return expanded


def load_hdx_railways(
    hdx_paths: Sequence[Path],
    stations: List[dict],
    schedules: Sequence[dict],
    rail_polylines: Optional[List[List[Tuple[float, float]]]] = None,
) -> Tuple[List[TrackEdge], List[dict], int]:
    """
    Ingests HDX `hotosm_ind_railways` datasets (GeoJSON, ZIP, GeoPackage, Shapefile).
    Returns:
      - track_edges: real polyline segments [(alat, alon, blat, blon), ...] for tower filtering
      - osm_platform_records: platform_data rows seeded from railway=platform / local_ref tags
      - backfilled_stations: count of stations whose missing lat/lon were filled via HDX points
    """
    files = _expand_hdx_inputs(hdx_paths)
    if not files:
        return [], [], 0

    track_edges: List[TrackEdge] = []
    platform_by_station: Dict[str, str] = {}

    station_by_code: Dict[str, dict] = {str(s["code"]).upper(): s for s in stations}
    station_by_norm_name: Dict[str, dict] = {
        normalize_name(str(s["name"])): s for s in stations if normalize_name(str(s["name"]))
    }
    station_grid: Dict[Tuple[int, int], List[dict]] = defaultdict(list)

    def _reindex_station_grid():
        station_grid.clear()
        for s in stations:
            lat, lon = float(s["lat"]), float(s["lon"])
            if lat == 0.0 and lon == 0.0:
                continue
            station_grid[(int(math.floor(lat / 0.05)), int(math.floor(lon / 0.05)))].append(s)

    _reindex_station_grid()
    backfilled = 0

    def _handle_feature(gtype: str, coords: object, props: dict) -> None:
        nonlocal backfilled
        def append_rail_line(line: object) -> None:
            if not isinstance(line, list):
                return
            points = [
                (float(point[1]), float(point[0]))
                for point in line
                if isinstance(point, (list, tuple)) and len(point) >= 2
                and math.isfinite(float(point[0])) and math.isfinite(float(point[1]))
            ]
            if len(points) < 2:
                return
            if rail_polylines is not None:
                rail_polylines.append(points)
            for index in range(len(points) - 1):
                alat, alon = points[index]
                blat, blon = points[index + 1]
                track_edges.append((alat, alon, blat, blon))

        if gtype == "LineString":
            append_rail_line(coords)
        elif gtype == "MultiLineString" and isinstance(coords, list):
            for line in coords:
                append_rail_line(line)

        # Extract centroid point for Point / Polygon / MultiPolygon tags
        pt: Optional[Tuple[float, float]] = None
        if gtype == "Point" and isinstance(coords, list) and len(coords) >= 2:
            pt = (float(coords[1]), float(coords[0]))
        elif gtype == "Polygon" and isinstance(coords, list) and coords:
            pt = _centroid_of_ring(coords[0])
        elif gtype == "MultiPolygon" and isinstance(coords, list) and coords and isinstance(coords[0], list) and coords[0]:
            pt = _centroid_of_ring(coords[0][0])

        if pt is None:
            return
        lat, lon = pt
        rw_type = str(props.get("railway") or props.get("type") or "").strip().lower()
        name = str(props.get("name") or props.get("name:en") or props.get("int_name") or "").strip()
        ref = str(props.get("ref") or props.get("local_ref") or props.get("railway:ref") or props.get("station_code") or "").strip()

        # 1. Cross-match stations/halts to backfill missing lat/lon coordinates
        if rw_type in {"station", "halt", "junction", "stop"} or props.get("public_transport") == "station":
            matched: Optional[dict] = None
            if ref and ref.upper() in station_by_code:
                matched = station_by_code[ref.upper()]
            elif name:
                norm = normalize_name(name)
                if norm in station_by_norm_name:
                    matched = station_by_norm_name[norm]
            if matched and float(matched["lat"]) == 0.0 and float(matched["lon"]) == 0.0:
                matched["lat"] = lat
                matched["lon"] = lon
                backfilled += 1
                station_grid[(int(math.floor(lat / 0.05)), int(math.floor(lon / 0.05)))].append(matched)

        # 2. Extract platform numbers (OSM railway=platform / platform_edge)
        if rw_type in {"platform", "platform_edge"} or (props.get("public_transport") == "platform" and ref):
            pf = ref.split(";")[0].strip().upper()
            if not pf or len(pf) > 6:
                return
            gx, gy = int(math.floor(lat / 0.05)), int(math.floor(lon / 0.05))
            nearest_code = None
            nearest_dist = 0.8
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    for st in station_grid.get((gx + dx, gy + dy), ()):
                        d = haversine_km(lat, lon, float(st["lat"]), float(st["lon"]))
                        if d < nearest_dist:
                            nearest_dist = d
                            nearest_code = str(st["code"]).upper()
            if nearest_code and nearest_code not in platform_by_station:
                platform_by_station[nearest_code] = pf

    for fpath in files:
        lower = fpath.name.lower()
        print(f"[hdx] Loading {fpath} ...")
        try:
            if lower.endswith(".zip"):
                with zipfile.ZipFile(fpath, "r") as zf:
                    names = zf.namelist()
                    # Prefer GeoJSON inside HDX ZIP, then GeoPackage, then Shapefile
                    geojson_names = [n for n in names if n.lower().endswith((".geojson", ".json"))]
                    gpkg_names = [n for n in names if n.lower().endswith(".gpkg")]
                    shp_names = [n for n in names if n.lower().endswith(".shp")]

                    if geojson_names:
                        for n in geojson_names:
                            with zf.open(n) as member:
                                payload = json.load(io.TextIOWrapper(member, encoding="utf-8", errors="replace"))
                                for feat in _iter_geojson_payload(payload):
                                    _handle_feature(*feat)
                    elif gpkg_names:
                        with tempfile.TemporaryDirectory() as tmp:
                            for n in gpkg_names:
                                extracted = Path(zf.extract(n, path=tmp))
                                for feat in _iter_gpkg_features(extracted):
                                    _handle_feature(*feat)
                    elif shp_names:
                        with tempfile.TemporaryDirectory() as tmp:
                            zf.extractall(path=tmp)
                            for n in shp_names:
                                for feat in _iter_shp_features(Path(tmp) / n):
                                    _handle_feature(*feat)
                    else:
                        print(f"[hdx] WARNING: No GeoJSON/GPKG/SHP layer found inside {fpath}")
            elif lower.endswith((".geojson", ".json", ".gz")):
                with open_text_auto(fpath) as f:
                    payload = json.load(f)
                    for feat in _iter_geojson_payload(payload):
                        _handle_feature(*feat)
            elif lower.endswith(".gpkg"):
                for feat in _iter_gpkg_features(fpath):
                    _handle_feature(*feat)
            elif lower.endswith(".shp"):
                for feat in _iter_shp_features(fpath):
                    _handle_feature(*feat)
        except Exception as exc:
            print(
                f"[hdx] WARNING: Failed to parse {fpath}: {exc}. "
                "Tip: download the GeoJSON ZIP export from https://data.humdata.org/dataset/hotosm_ind_railways"
            )

    station_by_id = {int(s["id"]): s for s in stations}
    now_ms = int(time.time() * 1000)
    osm_platform_records: List[dict] = []
    seen: set[Tuple[int, str]] = set()
    for sc in schedules:
        st = station_by_id.get(int(sc["station_id"]))
        if not st:
            continue
        code = str(st["code"]).upper()
        pf = platform_by_station.get(code)
        if not pf:
            continue
        key = (int(sc["train_no"]), code)
        if key in seen:
            continue
        seen.add(key)
        osm_platform_records.append(
            {
                "train_no": key[0],
                "station_code": code,
                "platform_no": pf,
                "source": "OSM",
                "confidence_count": 1,
                "last_verified_at": now_ms,
            }
        )

    print(
        f"[hdx] Parsed {len(track_edges):,} track polyline edges, "
        f"backfilled {backfilled:,} station coords, "
        f"seeded {len(osm_platform_records):,} OSM platform hints."
    )
    return track_edges, osm_platform_records, backfilled


# ---------------------------------------------------------------------------
# Bundled HOT/OSM rail corridor asset (v1, tile-indexed binary)
# ---------------------------------------------------------------------------

RAIL_ASSET_MAGIC = b"FYTRAIL1"
RAIL_ASSET_VERSION = 2
RAIL_TILE_DEGREES = 0.1
RAIL_COORDINATE_SCALE = 10_000_000
RAIL_LONGITUDE_TILE_STRIDE = 3600
RAIL_SIMPLIFY_TOLERANCE_M = 35.0
RAIL_MIN_LATITUDE, RAIL_MAX_LATITUDE = 6.0, 37.0
RAIL_MIN_LONGITUDE, RAIL_MAX_LONGITUDE = 68.0, 98.0


def _point_segment_distance_m(point, start, end):
    """Local equirectangular point-to-segment distance in metres."""
    plat, plon = point
    alat, alon = start
    blat, blon = end
    ref_lat = math.radians((plat + alat + blat) / 3.0)
    meters_per_degree_x = 111_195.0 * math.cos(ref_lat)
    meters_per_degree_y = 111_195.0
    ax, ay = (alon - plon) * meters_per_degree_x, (alat - plat) * meters_per_degree_y
    bx, by = (blon - plon) * meters_per_degree_x, (blat - plat) * meters_per_degree_y
    dx, dy = bx - ax, by - ay
    denominator = dx * dx + dy * dy
    if denominator <= 1e-12:
        return math.hypot(ax, ay)
    fraction = max(0.0, min(1.0, -(ax * dx + ay * dy) / denominator))
    return math.hypot(ax + fraction * dx, ay + fraction * dy)


def simplify_rail_polyline(points, tolerance_m=RAIL_SIMPLIFY_TOLERANCE_M):
    """Douglas–Peucker simplification with distances expressed in metres."""
    if tolerance_m <= 0.0 or len(points) <= 2:
        return list(points)
    keep = {0, len(points) - 1}
    pending = [(0, len(points) - 1)]
    while pending:
        start_index, end_index = pending.pop()
        if end_index - start_index <= 1:
            continue
        start, end = points[start_index], points[end_index]
        farthest_index, farthest_distance = -1, -1.0
        for index in range(start_index + 1, end_index):
            distance = _point_segment_distance_m(points[index], start, end)
            if distance > farthest_distance:
                farthest_distance, farthest_index = distance, index
        if farthest_index >= 0 and farthest_distance > tolerance_m:
            keep.add(farthest_index)
            pending.append((start_index, farthest_index))
            pending.append((farthest_index, end_index))
    return [points[index] for index in sorted(keep)]


def _rail_tile_id(latitude_tile, longitude_tile):
    return latitude_tile * RAIL_LONGITUDE_TILE_STRIDE + longitude_tile


def _rail_segment_tiles(start, end):
    """Grid-traverse a segment and return every 0.1° tile it intersects."""
    lat0, lon0 = start
    lat1, lon1 = end
    x, y = math.floor(lon0 * 10.0), math.floor(lat0 * 10.0)
    end_x, end_y = math.floor(lon1 * 10.0), math.floor(lat1 * 10.0)
    dx, dy = lon1 - lon0, lat1 - lat0
    step_x = 1 if dx > 0 else (-1 if dx < 0 else 0)
    step_y = 1 if dy > 0 else (-1 if dy < 0 else 0)
    if step_x:
        boundary_x = (x + 1) / 10.0 if step_x > 0 else x / 10.0
        t_max_x, t_delta_x = (boundary_x - lon0) / dx, 0.1 / abs(dx)
    else:
        t_max_x = t_delta_x = math.inf
    if step_y:
        boundary_y = (y + 1) / 10.0 if step_y > 0 else y / 10.0
        t_max_y, t_delta_y = (boundary_y - lat0) / dy, 0.1 / abs(dy)
    else:
        t_max_y = t_delta_y = math.inf

    tiles = {_rail_tile_id(y, x)}
    steps = 0
    while (x, y) != (end_x, end_y):
        steps += 1
        if steps > 2_000:
            raise ValueError("Rail segment crosses an unreasonable number of tiles.")
        if t_max_x < t_max_y - 1e-12:
            x += step_x
            t_max_x += t_delta_x
        elif t_max_y < t_max_x - 1e-12:
            y += step_y
            t_max_y += t_delta_y
        else:
            x += step_x
            y += step_y
            t_max_x += t_delta_x
            t_max_y += t_delta_y
        tiles.add(_rail_tile_id(y, x))
    return sorted(tiles)


def _india_rail_polyline_runs(points):
    """Split source ways at invalid/out-of-India vertices; never bridge gaps."""
    current = []
    for latitude, longitude in points:
        valid = (
            math.isfinite(latitude) and math.isfinite(longitude)
            and RAIL_MIN_LATITUDE <= latitude <= RAIL_MAX_LATITUDE
            and RAIL_MIN_LONGITUDE <= longitude <= RAIL_MAX_LONGITUDE
        )
        if valid:
            current.append((latitude, longitude))
        else:
            if len(current) >= 2:
                yield current
            current = []
    if len(current) >= 2:
        yield current


def rail_asset_source_metadata(manifest_path=None):
    """Return truthful source provenance, enriched from the existing HDX downloader manifest."""
    metadata = {
        "source": "OpenStreetMap contributors / Humanitarian OpenStreetMap Team (HOT) via HDX",
        "dataset_id": "hotosm_ind_railways",
        "dataset_url": "https://data.humdata.org/dataset/hotosm_ind_railways",
        "source_url": "https://data.humdata.org/dataset/hotosm_ind_railways",
        "resource_id": None,
        "resource_name": None,
        "resource_format": None,
        "license": "ODbL",
        "attribution": "© OpenStreetMap contributors; India railway geometry exported by the Humanitarian OpenStreetMap Team (HOT) and distributed through HDX (hotosm_ind_railways). Open Database License (ODbL) 1.0.",
    }
    if manifest_path is None:
        return metadata
    if not manifest_path.is_file():
        raise FileNotFoundError(f"HDX source manifest does not exist: {manifest_path}")
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    resources = manifest.get("resources") or []
    line_resource = next(
        (item for item in resources if str(item.get("category", "")).lower() == "lines"),
        None,
    )
    if line_resource is None:
        raise ValueError("HDX source manifest has no selected railway line resource.")
    metadata.update({
        "resource_id": line_resource.get("resource_id") or line_resource.get("id"),
        "resource_name": line_resource.get("resource_name"),
        "resource_format": line_resource.get("resource_format") or line_resource.get("format"),
        "source_url": line_resource.get("source_url") or metadata["dataset_url"],
    })
    return metadata


def write_rail_corridor_asset(
    polylines,
    output_path,
    simplify_tolerance_m=RAIL_SIMPLIFY_TOLERANCE_M,
    source_metadata=None,
):
    """
    Emit a seekable little-endian asset from the same HOT/OSM polylines used
    for tower filtering. V2 embeds provenance JSON after the 16-byte header.
    Header=16 B, metadata length=4 B, directory entry=16 B, segment row=24 B.
    """
    if simplify_tolerance_m <= 0.0 or not math.isfinite(simplify_tolerance_m):
        raise ValueError("Rail simplification tolerance must be a finite positive metre value.")

    by_tile = defaultdict(list)
    segment_id = 0
    for source_line in polylines:
        for run in _india_rail_polyline_runs(source_line):
            simplified = simplify_rail_polyline(run, simplify_tolerance_m)
            for index in range(len(simplified) - 1):
                start, end = simplified[index], simplified[index + 1]
                segment_id += 1
                row = (
                    segment_id,
                    round(start[0] * RAIL_COORDINATE_SCALE),
                    round(start[1] * RAIL_COORDINATE_SCALE),
                    round(end[0] * RAIL_COORDINATE_SCALE),
                    round(end[1] * RAIL_COORDINATE_SCALE),
                )
                for tile_id in _rail_segment_tiles(start, end):
                    by_tile[tile_id].append(row)

    if segment_id == 0 or not by_tile:
        raise ValueError("No valid HOT/OSM railway polyline segments were available for rail_corridor.bin.")

    source = rail_asset_source_metadata()
    if source_metadata:
        source.update(source_metadata)
    generated_at = datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")
    embedded_metadata = {
        "schema_version": RAIL_ASSET_VERSION,
        "generated_at": generated_at,
        "source": source["source"],
        "dataset_id": source["dataset_id"],
        "dataset_url": source["dataset_url"],
        "source_url": source["source_url"],
        "resource_id": source.get("resource_id"),
        "resource_name": source.get("resource_name"),
        "resource_format": source.get("resource_format"),
        "license": "ODbL",
        "attribution": source["attribution"],
    }
    metadata_bytes = json.dumps(
        embedded_metadata, ensure_ascii=False, sort_keys=True, separators=(",", ":")
    ).encode("utf-8")

    ordered_tiles = sorted(by_tile)
    directory_rows, tile_payloads = [], []
    next_offset = 20 + len(metadata_bytes) + len(ordered_tiles) * 16
    for tile_id in ordered_tiles:
        rows = sorted(by_tile[tile_id], key=lambda item: item[0])
        payload = b"".join(struct.pack("<qiiii", *row) for row in rows)
        directory_rows.append(struct.pack("<iQI", tile_id, next_offset, len(rows)))
        tile_payloads.append(payload)
        next_offset += len(payload)

    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("wb") as output:
        output.write(struct.pack("<8sII", RAIL_ASSET_MAGIC, RAIL_ASSET_VERSION, len(ordered_tiles)))
        output.write(struct.pack("<I", len(metadata_bytes)))
        output.write(metadata_bytes)
        output.writelines(directory_rows)
        output.writelines(tile_payloads)

    digest = hashlib.sha256()
    with output_path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    tile_rows = sum(len(rows) for rows in by_tile.values())
    metadata = {
        "asset": output_path.name,
        "format": "FYTRAIL1 v2 metadata-prefixed little-endian tiled binary",
        "format_version": RAIL_ASSET_VERSION,
        "schema_version": RAIL_ASSET_VERSION,
        "generated_at": generated_at,
        "source": embedded_metadata["source"],
        "source_url": embedded_metadata["source_url"],
        "resource_id": embedded_metadata["resource_id"],
        "resource_name": embedded_metadata["resource_name"],
        "resource_format": embedded_metadata["resource_format"],
        "license": "ODbL",
        "attribution": embedded_metadata["attribution"],
        "embedded_metadata": embedded_metadata,
        "tile_degrees": RAIL_TILE_DEGREES,
        "simplification": "Douglas-Peucker",
        "simplify_tolerance_m": simplify_tolerance_m,
        "source_polylines": len(polylines),
        "unique_segments": segment_id,
        "tile_count": len(ordered_tiles),
        "tile_segment_rows": tile_rows,
        "size_bytes": output_path.stat().st_size,
        "sha256": digest.hexdigest(),
    }
    print(
        f"[rail-asset] Wrote {output_path}: {segment_id:,} simplified segments, "
        f"{len(ordered_tiles):,} tiles, {output_path.stat().st_size:,} bytes "
        f"(Douglas-Peucker {simplify_tolerance_m:g} m).",
        flush=True,
    )
    return metadata


# ---------------------------------------------------------------------------
# SQLite Schema & Builders
# ---------------------------------------------------------------------------

def create_timetable_schema(conn: sqlite3.Connection) -> None:
    """Schema matches Android Room TimetableEntities.kt column-for-column."""
    cur = conn.cursor()
    cur.executescript(
        """
        PRAGMA journal_mode = MEMORY;
        PRAGMA synchronous = OFF;
        PRAGMA temp_store = MEMORY;
        PRAGMA page_size = 4096;

        DROP TABLE IF EXISTS stations_fts;
        DROP TABLE IF EXISTS train_aliases;
        DROP TABLE IF EXISTS stations;
        DROP TABLE IF EXISTS trains;
        DROP TABLE IF EXISTS schedules;
        DROP TABLE IF EXISTS coach_layouts;
        DROP TABLE IF EXISTS platform_data;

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
            type TEXT,
            previous_train_no INTEGER
        );

        CREATE TABLE train_aliases (
            alias_train_no INTEGER NOT NULL PRIMARY KEY,
            canonical_train_no INTEGER NOT NULL,
            effective_from TEXT,
            effective_to TEXT,
            source_url TEXT NOT NULL
        );

        CREATE INDEX idx_train_aliases_canonical
            ON train_aliases(canonical_train_no);

        CREATE TABLE schedules (
            train_no INTEGER NOT NULL,
            station_id INTEGER NOT NULL,
            stop_seq INTEGER NOT NULL,
            arrival_min INTEGER NOT NULL,
            departure_min INTEGER NOT NULL,
            distance_km REAL NOT NULL,
            platform_hint TEXT,
            PRIMARY KEY (train_no, stop_seq)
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
            PRIMARY KEY (train_no, station_code)
        );

        CREATE VIRTUAL TABLE stations_fts
            USING fts5(code, name, content='stations', content_rowid='id');

        CREATE TRIGGER stations_ai AFTER INSERT ON stations BEGIN
            INSERT INTO stations_fts(rowid, code, name) VALUES (new.id, new.code, new.name);
        END;

        PRAGMA user_version = 2;
        """
    )
    conn.commit()


def create_towers_schema(conn: sqlite3.Connection) -> None:
    """Schema matches Android Room CellTowerEntities.kt column-for-column."""
    cur = conn.cursor()
    cur.executescript(
        """
        PRAGMA journal_mode = MEMORY;
        PRAGMA synchronous = OFF;
        PRAGMA temp_store = MEMORY;
        PRAGMA page_size = 4096;

        DROP TABLE IF EXISTS cell_towers;

        CREATE TABLE cell_towers (
            cid INTEGER NOT NULL,
            lac INTEGER NOT NULL,
            mnc INTEGER NOT NULL,
            route_segment_id INTEGER NOT NULL,
            offset_km REAL NOT NULL,
            PRIMARY KEY (cid, lac, mnc)
        );

        CREATE INDEX idx_segment ON cell_towers(route_segment_id);

        PRAGMA user_version = 1;
        """
    )
    conn.commit()


def finalize_and_compress(db_path: Path, gz_path: Path) -> Dict[str, object]:
    """VACUUM SQLite DB and compress with gzip -9; return size & sha256 metadata."""
    conn = sqlite3.connect(str(db_path))
    conn.execute("VACUUM;")
    conn.close()

    with db_path.open("rb") as src, gzip.open(gz_path, "wb", compresslevel=6) as dst:
        shutil.copyfileobj(src, dst, length=65536)

    sha = hashlib.sha256()
    with gz_path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            sha.update(chunk)

    return {
        "raw_bytes": db_path.stat().st_size,
        "gz_bytes": gz_path.stat().st_size,
        "sha256": sha.hexdigest(),
    }


def _executemany_batched(
    conn: sqlite3.Connection,
    sql: str,
    rows: Iterable[tuple],
    batch_size: int = 50_000,
) -> int:
    """Write a large iterable with bounded memory and one transaction per batch."""
    cursor = conn.cursor()
    count = 0
    batch: List[tuple] = []
    for row in rows:
        batch.append(row)
        if len(batch) >= batch_size:
            with conn:
                cursor.executemany(sql, batch)
            count += len(batch)
            batch.clear()
    if batch:
        with conn:
            cursor.executemany(sql, batch)
        count += len(batch)
    return count


def write_timetable_db(
    out_path: Path,
    stations: Sequence[dict],
    trains: Sequence[dict],
    schedules: Sequence[dict],
    coach_layouts: Sequence[dict],
    platform_data: Sequence[dict],
) -> None:
    if out_path.exists():
        out_path.unlink()
    conn = sqlite3.connect(str(out_path))
    try:
        conn.execute("PRAGMA journal_mode=MEMORY;")
        conn.execute("PRAGMA synchronous=OFF;")
        conn.execute("PRAGMA temp_store=MEMORY;")
        conn.execute("PRAGMA cache_size=-131072;")
        create_timetable_schema(conn)

        with timed_phase("SQLite timetable: insert stations"):
            _executemany_batched(
                conn,
                "INSERT OR REPLACE INTO stations (id, code, name, lat, lon) VALUES (?, ?, ?, ?, ?)",
                (
                    (int(s["id"]), str(s["code"]).upper(), str(s["name"]), float(s["lat"]), float(s["lon"]))
                    for s in stations
                ),
            )
        with timed_phase("SQLite timetable: insert trains"):
            _executemany_batched(
                conn,
                "INSERT OR REPLACE INTO trains (train_no, name, run_days, type) VALUES (?, ?, ?, ?)",
                ((int(t["train_no"]), str(t["name"]), int(t["run_days"]), t.get("type")) for t in trains),
            )
        with timed_phase("SQLite timetable: insert schedule stops"):
            _executemany_batched(
                conn,
                """
                INSERT OR REPLACE INTO schedules
                    (train_no, station_id, stop_seq, arrival_min, departure_min, distance_km, platform_hint)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    (
                        int(sc["train_no"]),
                        int(sc["station_id"]),
                        int(sc["stop_seq"]),
                        int(sc["arrival_min"]),
                        int(sc["departure_min"]),
                        float(sc["distance_km"]),
                        str(sc["platform_hint"]) if sc.get("platform_hint") is not None else None,
                    )
                    for sc in schedules
                ),
            )
        with timed_phase("SQLite timetable: insert coach layouts"):
            _executemany_batched(
                conn,
                "INSERT OR REPLACE INTO coach_layouts (train_no, composition) VALUES (?, ?)",
                ((int(c["train_no"]), str(c["composition"])) for c in coach_layouts),
            )
        with timed_phase("SQLite timetable: insert platform hints"):
            _executemany_batched(
                conn,
                """
                INSERT OR REPLACE INTO platform_data
                    (train_no, station_code, platform_no, source, confidence_count, last_verified_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (
                    (
                        int(p["train_no"]),
                        str(p["station_code"]).upper(),
                        str(p["platform_no"]),
                        str(p.get("source", "OSM")),
                        int(p.get("confidence_count", 1)),
                        int(p["last_verified_at"]) if p.get("last_verified_at") is not None else None,
                    )
                    for p in platform_data
                ),
            )
        with timed_phase("SQLite timetable: rebuild FTS5 and final commit"):
            conn.execute("INSERT INTO stations_fts(stations_fts) VALUES('rebuild');")
            conn.commit()
    finally:
        conn.close()


def write_towers_db(out_path: Path, towers: Sequence[Tuple[int, int, int, int, float]]) -> None:
    if out_path.exists():
        out_path.unlink()
    conn = sqlite3.connect(str(out_path))
    try:
        conn.execute("PRAGMA journal_mode=MEMORY;")
        conn.execute("PRAGMA synchronous=OFF;")
        conn.execute("PRAGMA temp_store=MEMORY;")
        conn.execute("PRAGMA cache_size=-131072;")
        create_towers_schema(conn)
        with timed_phase("SQLite towers: insert snapped cell towers"):
            _executemany_batched(
                conn,
                """
                INSERT OR REPLACE INTO cell_towers
                    (cid, lac, mnc, route_segment_id, offset_km)
                VALUES (?, ?, ?, ?, ?)
                """,
                towers,
            )
        conn.commit()
    finally:
        conn.close()


def load_real_schedules(
    schedules_path: Path,
    stations_csv_path: Optional[Path] = None,
    trains_json_path: Optional[Path] = None,
) -> Tuple[List[dict], List[dict], List[dict], List[dict]]:
    stations_by_code: Dict[str, dict] = {}
    trains_by_no: Dict[int, dict] = {}
    schedules: List[dict] = []
    coach_layouts: List[dict] = []

    if stations_csv_path and stations_csv_path.exists():
        with open_text_auto(stations_csv_path) as f:
            suffix = stations_csv_path.name.lower()
            if suffix.endswith((".json", ".geojson", ".json.gz")):
                payload = json.load(f)
                rows = payload.get("features", payload) if isinstance(payload, dict) else payload
                for item in rows:
                    props = item.get("properties", item) if isinstance(item, dict) else {}
                    geom = item.get("geometry", {}) if isinstance(item, dict) else {}
                    coords = geom.get("coordinates") if isinstance(geom, dict) else None
                    code = str(props.get("code") or props.get("station_code") or "").strip().upper()
                    if not code:
                        continue
                    lat = float(coords[1] if coords and len(coords) >= 2 else props.get("lat") or props.get("latitude") or 0)
                    lon = float(coords[0] if coords and len(coords) >= 2 else props.get("lon") or props.get("longitude") or 0)
                    # Keep the complete station directory even if a coordinate is
                    # missing/invalid; route matching separately skips 0,0 locations.
                    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
                        lat, lon = 0.0, 0.0
                    stations_by_code[code] = {
                        "id": len(stations_by_code) + 1,
                        "code": code,
                        "name": str(props.get("name") or props.get("station_name") or code).strip(),
                        "lat": lat,
                        "lon": lon,
                    }
            else:
                reader = csv.DictReader(f)
                for row in reader:
                    code = str(row.get("code") or row.get("station_code") or row.get("CODE") or "").strip().upper()
                    if not code:
                        continue
                    try:
                        lat = float(row.get("lat") or row.get("latitude") or row.get("LAT") or 0)
                        lon = float(row.get("lon") or row.get("longitude") or row.get("LNG") or row.get("LON") or 0)
                    except ValueError:
                        continue
                    # Retain stations with missing coordinates in the directory.
                    if not (-90.0 <= lat <= 90.0 and -180.0 <= lon <= 180.0):
                        lat, lon = 0.0, 0.0
                    stations_by_code[code] = {
                        "id": len(stations_by_code) + 1,
                        "code": code,
                        "name": str(row.get("name") or row.get("station_name") or row.get("NAME") or code).strip(),
                        "lat": lat,
                        "lon": lon,
                    }

    raw_rows: List[dict] = []
    with open_text_auto(schedules_path) as f:
        lower = schedules_path.name.lower()
        if lower.endswith((".json", ".json.gz")):
            payload = json.load(f)
            if isinstance(payload, dict) and "stations" in payload and "schedules" in payload:
                return (
                    payload["stations"],
                    payload.get("trains", []),
                    payload["schedules"],
                    payload.get("coach_layouts", []),
                )
            if isinstance(payload, list):
                raw_rows = payload
        else:
            raw_rows = list(csv.DictReader(f))

    seq_counter: Dict[int, int] = defaultdict(int)
    last_time_by_train: Dict[int, int] = {}
    day_offset_by_train: Dict[int, int] = defaultdict(int)

    for row in raw_rows:
        tno_raw = (
            row.get("train_no")
            or row.get("train_number")
            or row.get("Train No")
            or row.get("trainNo")
            or ""
        )
        tno_digits = "".join(ch for ch in str(tno_raw) if ch.isdigit())
        if not tno_digits:
            continue
        train_no = int(tno_digits)

        code = str(
            row.get("station_code")
            or row.get("Station Code")
            or row.get("code")
            or ""
        ).strip().upper()
        if not code:
            continue

        if code not in stations_by_code:
            try:
                lat = float(row.get("lat") or row.get("latitude") or 0)
                lon = float(row.get("lon") or row.get("longitude") or 0)
            except ValueError:
                lat, lon = 0.0, 0.0
            stations_by_code[code] = {
                "id": len(stations_by_code) + 1,
                "code": code,
                "name": str(row.get("station_name") or row.get("Station Name") or code).strip(),
                "lat": lat,
                "lon": lon,
            }

        if train_no not in trains_by_no:
            trains_by_no[train_no] = {
                "train_no": train_no,
                "name": str(row.get("train_name") or row.get("Train Name") or f"Train {train_no}").strip(),
                "run_days": parse_run_days(row.get("run_days") or row.get("running_days") or row.get("days_of_week")),
                "type": str(row.get("train_type") or row.get("type") or "EXP").strip(),
            }

        seq_counter[train_no] += 1
        seq_raw = row.get("stop_seq") or row.get("seq") or row.get("SEQ")
        stop_seq = int(seq_raw) if str(seq_raw).isdigit() else seq_counter[train_no]

        day_raw = row.get("day") or row.get("DAY")
        if day_raw is not None and str(day_raw).isdigit():
            day_offset = max(0, int(day_raw) - 1)
        else:
            day_offset = day_offset_by_train[train_no]

        arr_min = parse_time_to_min(
            row.get("arrival_min") or row.get("arrival") or row.get("Arrival time"),
            default_day_offset=day_offset,
        )
        dep_min = parse_time_to_min(
            row.get("departure_min") or row.get("departure") or row.get("Departure Time"),
            default_day_offset=day_offset,
        )
        if arr_min is None and dep_min is None:
            continue
        if arr_min is None:
            arr_min = dep_min
        if dep_min is None:
            dep_min = arr_min

        prev_t = last_time_by_train.get(train_no)
        if prev_t is not None and day_raw is None:
            while arr_min < prev_t:
                arr_min += 1440
                dep_min += 1440
                day_offset_by_train[train_no] += 1
        last_time_by_train[train_no] = max(arr_min, dep_min)

        try:
            dist_km = float(row.get("distance_km") or row.get("distance") or row.get("Distance") or 0)
        except ValueError:
            dist_km = 0.0

        platform_hint = row.get("platform_hint") or row.get("platform")
        schedules.append(
            {
                "train_no": train_no,
                "station_id": stations_by_code[code]["id"],
                "stop_seq": stop_seq,
                "arrival_min": int(arr_min),
                "departure_min": int(dep_min),
                "distance_km": dist_km,
                "_distance_supplied": bool(row.get("distance_km") or row.get("distance") or row.get("Distance")),
                "platform_hint": str(platform_hint).strip() if platform_hint else None,
            }
        )

    # Overlay the DataMeet train-master GeoJSON so names and service types
    # do not depend only on duplicated stop rows. Keep schedule-derived trains
    # as the baseline so every train that has timetable stops is retained.
    if trains_json_path and trains_json_path.exists():
        with open_text_auto(trains_json_path) as handle:
            train_payload = json.load(handle)
        train_rows = train_payload.get("features", []) if isinstance(train_payload, dict) else train_payload
        master_count = 0
        run_day_metadata_count = 0
        for item in train_rows if isinstance(train_rows, list) else []:
            props = item.get("properties", item) if isinstance(item, dict) else {}
            number_raw = (
                props.get("number") or props.get("train_no") or props.get("train_number")
                or props.get("trainNo") or props.get("Train No")
            )
            digits = "".join(ch for ch in str(number_raw or "") if ch.isdigit())
            if not digits:
                continue
            train_no = int(digits)
            name = str(props.get("name") or props.get("train_name") or f"Train {train_no}").strip()
            train_type = str(props.get("type") or props.get("train_type") or "EXP").strip()
            run_days_raw = (
                props.get("run_days") or props.get("running_days") or props.get("days_of_week")
                or props.get("days") or props.get("runningDays")
            )
            if run_days_raw is not None:
                run_day_metadata_count += 1
            if train_no not in trains_by_no:
                trains_by_no[train_no] = {
                    "train_no": train_no,
                    "name": name,
                    "run_days": parse_run_days(run_days_raw),
                    "type": train_type,
                }
            else:
                record = trains_by_no[train_no]
                if name and not name.startswith("Train "):
                    record["name"] = name
                if train_type:
                    record["type"] = train_type
                if run_days_raw is not None:
                    record["run_days"] = parse_run_days(run_days_raw)
            master_count += 1
        print(
            f"[trains] Loaded {master_count:,} train-master records; "
            f"{len(trains_by_no):,} unique train numbers including schedule records; "
            f"{run_day_metadata_count:,} master records contain a recognized run-days field."
        )

    # DataMeet schedules do not consistently carry a cumulative distance_km.
    # Derive missing values from successive station coordinates (great-circle
    # segment distances), while preserving source-provided distances verbatim.
    stations_by_id = {int(station["id"]): station for station in stations_by_code.values()}
    stops_by_train: Dict[int, List[dict]] = defaultdict(list)
    for stop in schedules:
        stops_by_train[int(stop["train_no"])].append(stop)
    for train_stops in stops_by_train.values():
        train_stops.sort(key=lambda stop: int(stop["stop_seq"]))
        cumulative_km = 0.0
        previous_station = None
        for stop in train_stops:
            current_station = stations_by_id.get(int(stop["station_id"]))
            if previous_station and current_station:
                a = (float(previous_station["lat"]), float(previous_station["lon"]))
                b = (float(current_station["lat"]), float(current_station["lon"]))
                if a != (0.0, 0.0) and b != (0.0, 0.0):
                    cumulative_km += haversine_km(a[0], a[1], b[0], b[1])
            if not stop.pop("_distance_supplied", False):
                stop["distance_km"] = round(cumulative_km, 2)
            if current_station:
                previous_station = current_station

    return list(stations_by_code.values()), list(trains_by_no.values()), schedules, coach_layouts


def build_edge_grid(edges: Sequence[TrackEdge], max_dist_km: float) -> Dict[Tuple[int, int], List[int]]:
    """Index sampled line paths, not the full rectangular bounding boxes."""
    del max_dist_km  # Search radius is applied by grid_candidate_indices().
    grid: Dict[Tuple[int, int], List[int]] = defaultdict(list)
    for idx, (alat, alon, blat, blon) in enumerate(edges):
        steps = max(
            1,
            int(math.ceil(max(abs(blat - alat), abs(blon - alon)) / GRID_SAMPLE_STEP_DEG)),
        )
        previous_cell = None
        for step in range(steps + 1):
            fraction = step / steps
            lat = alat + (blat - alat) * fraction
            lon = alon + (blon - alon) * fraction
            cell = (
                int(math.floor(lat / GRID_CELL_DEG)),
                int(math.floor(lon / GRID_CELL_DEG)),
            )
            if cell != previous_cell:
                grid[cell].append(idx)
                previous_cell = cell
    return grid


def grid_candidate_indices(
    grid: Dict[Tuple[int, int], List[int]],
    latitude: float,
    longitude: float,
    search_radius_km: float,
    seen: array,
    marker: int,
) -> Iterator[int]:
    """Yield unique nearby segment indices using a marker array instead of per-row sets."""
    gx = int(math.floor(latitude / GRID_CELL_DEG))
    gy = int(math.floor(longitude / GRID_CELL_DEG))
    search_with_sample = max(0.0, search_radius_km) + GRID_SAMPLE_MARGIN_KM
    lat_cell_km = 111.195 * GRID_CELL_DEG
    lon_cell_km = 111.195 * max(0.2, math.cos(math.radians(latitude))) * GRID_CELL_DEG
    lat_pad = max(1, int(math.ceil(search_with_sample / lat_cell_km)))
    lon_pad = max(1, int(math.ceil(search_with_sample / lon_cell_km)))
    for dx in range(-lat_pad, lat_pad + 1):
        for dy in range(-lon_pad, lon_pad + 1):
            for index in grid.get((gx + dx, gy + dy), ()):
                if seen[index] == marker:
                    continue
                seen[index] = marker
                yield index


def build_rail_segment_index(
    stations: Sequence[dict],
    schedules: Sequence[dict],
    max_dist_km: float,
) -> Tuple[List[ScheduleSegment], Dict[Tuple[int, int], List[int]]]:
    """Build route-segment rows; spatial indexing is handled by cKDTree below."""
    del max_dist_km
    station_by_id = {int(s["id"]): s for s in stations}
    stops_by_train: Dict[int, List[dict]] = defaultdict(list)
    for sc in schedules:
        stops_by_train[int(sc["train_no"])].append(sc)

    segments: List[ScheduleSegment] = []
    for train_no, stops in stops_by_train.items():
        stops.sort(key=lambda r: int(r["stop_seq"]))
        for i in range(len(stops) - 1):
            a_st = station_by_id.get(int(stops[i]["station_id"]))
            b_st = station_by_id.get(int(stops[i + 1]["station_id"]))
            if not a_st or not b_st:
                continue
            alat, alon = float(a_st["lat"]), float(a_st["lon"])
            blat, blon = float(b_st["lat"]), float(b_st["lon"])
            if (alat == 0.0 and alon == 0.0) or (blat == 0.0 and blon == 0.0):
                continue

            seg_id = train_no * 100 + int(stops[i]["stop_seq"])
            seg_len_km = max(
                0.5,
                float(stops[i + 1]["distance_km"]) - float(stops[i]["distance_km"]),
                haversine_km(alat, alon, blat, blon),
            )
            segments.append((seg_id, alat, alon, blat, blon, seg_len_km))
    return segments, {}


def build_sampled_spatial_kdtree(
    edge_rows: Sequence[TrackEdge] | np.ndarray,
    sample_spacing_km: float,
    *,
    india_bounds_only: bool = False,
    label: str = "railway",
):
    """
    Sample each segment at a bounded kilometre interval and create one cKDTree.

    Coordinates use a local equirectangular projection with longitude scaled
    by cos(latitude), which is accurate for nearby India railway/tower points.
    The returned sample arrays map each KDTree point back to its source edge
    and fractional distance along that edge.
    """
    if sample_spacing_km <= 0:
        raise ValueError("sample_spacing_km must be positive")
    if len(edge_rows) == 0:
        raise ValueError(f"No {label} edges are available for spatial indexing.")

    edges = np.asarray(edge_rows, dtype=np.float64).reshape((-1, 4))
    valid = np.isfinite(edges).all(axis=1)
    if india_bounds_only:
        min_lat = np.minimum(edges[:, 0], edges[:, 2])
        max_lat = np.maximum(edges[:, 0], edges[:, 2])
        min_lon = np.minimum(edges[:, 1], edges[:, 3])
        max_lon = np.maximum(edges[:, 1], edges[:, 3])
        valid &= (max_lat >= 6.0) & (min_lat <= 37.0)
        valid &= (max_lon >= 68.0) & (min_lon <= 98.0)
    source_indices = np.flatnonzero(valid).astype(np.int32, copy=False)
    edges = np.ascontiguousarray(edges[valid])
    if len(edges) == 0:
        raise ValueError(f"No {label} edges intersect the India bounding box.")

    mid_lat = np.deg2rad((edges[:, 0] + edges[:, 2]) * 0.5)
    delta_y = (edges[:, 2] - edges[:, 0]) * 111.195
    delta_x = (edges[:, 3] - edges[:, 1]) * 111.195 * np.cos(mid_lat)
    lengths = np.hypot(delta_x, delta_y)
    steps = np.maximum(1, np.ceil(lengths / sample_spacing_km).astype(np.int32))
    counts = steps.astype(np.int64) + 1
    total_samples = int(counts.sum())

    sample_edge_indices = np.repeat(
        np.arange(len(edges), dtype=np.int32), counts
    )
    starts = np.repeat(np.cumsum(counts, dtype=np.int64) - counts, counts)
    sample_offsets = np.arange(total_samples, dtype=np.int64) - starts
    sample_fractions = (
        sample_offsets / steps[sample_edge_indices]
    ).astype(np.float32)
    del starts, sample_offsets, counts

    sample_lat = edges[sample_edge_indices, 0] + (
        edges[sample_edge_indices, 2] - edges[sample_edge_indices, 0]
    ) * sample_fractions
    sample_lon = edges[sample_edge_indices, 1] + (
        edges[sample_edge_indices, 3] - edges[sample_edge_indices, 1]
    ) * sample_fractions
    projected = np.empty((total_samples, 2), dtype=np.float64)
    projected[:, 0] = sample_lon * 111.195 * np.cos(np.deg2rad(sample_lat))
    projected[:, 1] = sample_lat * 111.195

    print(
        f"[kdtree] {label}: indexing {len(edges):,} source edges as "
        f"{total_samples:,} sampled points (spacing ≤ {sample_spacing_km:g} km).",
        flush=True,
    )
    tree = cKDTree(
        projected,
        leafsize=32,
        compact_nodes=False,
        balanced_tree=False,
        copy_data=False,
    )
    del projected, sample_lat, sample_lon
    return tree, sample_edge_indices, sample_fractions, source_indices, edges


def project_latlon_km_numpy(latitudes: np.ndarray, longitudes: np.ndarray) -> np.ndarray:
    """Project same-area nearby lat/lon points into local kilometre coordinates."""
    latitudes = np.asarray(latitudes, dtype=np.float64)
    longitudes = np.asarray(longitudes, dtype=np.float64)
    projected = np.empty((len(latitudes), 2), dtype=np.float64)
    projected[:, 0] = longitudes * 111.195 * np.cos(np.deg2rad(latitudes))
    projected[:, 1] = latitudes * 111.195
    return projected


def _tower_csv_columns(header: Sequence[str]) -> Dict[str, Optional[int]]:
    """Resolve the Kaggle/OpenCelliD/MLS tower CSV header aliases."""
    normalized = [str(value).strip().lstrip("\ufeff").lower() for value in header]
    positions = {name: index for index, name in enumerate(normalized)}

    aliases = {
        "mcc": ("mcc", "mobile_country_code"),
        "mnc": ("net", "mnc", "mobile_network_code"),
        "lac": ("area", "lac", "tac", "nid", "location_area_code"),
        "cid": ("cell", "cid", "cellid", "cell_id"),
        "lon": ("lon", "long", "longitude", "lng"),
        "lat": ("lat", "latitude"),
        "radio": ("radio", "radio_type", "technology"),
        "range_m": ("range", "range_m", "range_meters"),
        "samples": ("samples", "sample"),
        "changeable": ("changeable",),
        "updated": ("updated", "updated_at"),
        "average_signal": ("avgsignal", "averagesignal", "average_signal"),
    }

    columns: Dict[str, Optional[int]] = {}
    for field, candidates in aliases.items():
        columns[field] = next((positions[name] for name in candidates if name in positions), None)

    required = ("mcc", "mnc", "lac", "cid", "lon", "lat")
    if any(columns[field] is None for field in required):
        return {}
    return columns


def _parse_tower_int(raw: object) -> Optional[int]:
    if raw is None or str(raw).strip() == "":
        return None
    try:
        value = float(str(raw).strip())
    except (TypeError, ValueError):
        return None
    if not math.isfinite(value) or not value.is_integer():
        return None
    return int(value)


def _parse_tower_float(raw: object) -> Optional[float]:
    if raw is None or str(raw).strip() == "":
        return None
    try:
        value = float(str(raw).strip())
    except (TypeError, ValueError):
        return None
    return value if math.isfinite(value) else None


def _parse_tower_record(row: Sequence[str], columns: Dict[str, Optional[int]]) -> Optional[dict]:
    """Parse required cell identifiers/coordinates plus optional quality metadata."""
    def value(field: str) -> Optional[str]:
        index = columns.get(field)
        if index is None or index >= len(row):
            return None
        return str(row[index]).strip()

    mcc = _parse_tower_int(value("mcc"))
    mnc = _parse_tower_int(value("mnc"))
    lac = _parse_tower_int(value("lac"))
    cid = _parse_tower_int(value("cid"))
    lat = _parse_tower_float(value("lat"))
    lon = _parse_tower_float(value("lon"))
    if None in (mcc, mnc, lac, cid, lat, lon):
        return None
    if mcc not in INDIA_MCCS or not (0 <= mnc <= 999 and 0 <= lac <= 2_147_483_647 and 0 <= cid <= 9_223_372_036_854_775_807):
        return None

    range_m = _parse_tower_float(value("range_m"))
    samples = _parse_tower_int(value("samples"))
    changeable = _parse_tower_int(value("changeable"))
    updated = _parse_tower_float(value("updated"))
    average_signal = _parse_tower_float(value("average_signal"))
    radio = value("radio") or "unknown"

    return {
        "mcc": mcc,
        "mnc": mnc,
        "lac": lac,
        "cid": cid,
        "lat": lat,
        "lon": lon,
        "range_m": max(0.0, range_m) if range_m is not None else None,
        "samples": max(0, samples) if samples is not None else 0,
        "changeable": changeable,
        "updated": updated if updated is not None else 0.0,
        "average_signal": average_signal,
        "radio": radio,
    }


def _iter_tower_csv_records(csv_paths: Iterable[Path]):
    """Stream tower records using the dataset's header or OpenCelliD's headerless order."""
    for csv_path in csv_paths:
        if not csv_path.is_file():
            continue
        try:
            with open_text_auto(csv_path) as handle:
                sample = handle.readline()
                if not sample:
                    continue
                handle.seek(0)
                reader = csv.reader(handle)
                has_header = any(
                    token in sample.lower()
                    for token in ("mcc", "radio", "latitude", "longitude", "long", "mobile_country_code")
                )
                if has_header:
                    header = next(reader, [])
                    columns = _tower_csv_columns(header)
                    if not columns:
                        print(
                            f"[towers] WARNING: {csv_path.name} lacks MCC/MNC/LAC/CID/lon/lat columns; skipping."
                        )
                        continue
                else:
                    # Standard OpenCelliD order:
                    # radio,mcc,net,area,cell,unit,lon,lat,range,samples,changeable,created,updated,avgsignal
                    columns = {
                        "radio": 0, "mcc": 1, "mnc": 2, "lac": 3, "cid": 4,
                        "lon": 6, "lat": 7, "range_m": 8, "samples": 9,
                        "changeable": 10, "updated": 12, "average_signal": 13,
                    }
                for row in reader:
                    record = _parse_tower_record(row, columns)
                    if record is not None:
                        yield csv_path, record
        except (OSError, EOFError, gzip.BadGzipFile, csv.Error) as exc:
            print(
                f"[towers] WARNING: failed to read {csv_path.name} ({type(exc).__name__}); skipping this source."
            )


def normalize_tower_operator(raw: object) -> Tuple[str, bool]:
    """Normalize the Kaggle lookup's operator aliases and flag explicitly retired brands."""
    text = re.sub(r"\s+", " ", str(raw or "").strip()).lower()
    compact = re.sub(r"[^a-z0-9]+", "", text)
    if "airtel" in compact or "tatadocomo" in compact:
        return "Airtel", False
    if "reliance" in compact or "jio" in compact:
        return "Jio", False
    if "vodafone" in compact or "idea" in compact or compact == "vi":
        return "Vi", False
    if "bsnl" in compact:
        return "BSNL", False
    if "aircel" in compact:
        return "AIRCEL", True
    if "uninor" in compact:
        return "Uninor", True
    if "dolphin" in compact:
        return "DOLPHIN", True
    if "videocon" in compact:
        return "Videocon Datacom", True
    if "loopmobile" in compact:
        return "Loop Mobile", True
    if not text:
        return "Unknown", False
    return text.title(), False


def normalize_tower_circle(raw: object) -> str:
    """Normalize spelling/label variants without merging distinct metro circles."""
    text = re.sub(r"\s+", " ", str(raw or "").strip())
    folded = text.casefold()
    aliases = {
        "bihar/jharkhand": "Bihar & Jharkhand",
        "delhi": "Delhi & NCR",
        "vodafone punjab": "Punjab",
        "tamil nadu including chennai": "Tamil Nadu",
        "tamil nadu (incl. chennai)": "Tamil Nadu",
        "karnataka (bangalore)": "Karnataka",
        "andhra pradesh": "Andhra Pradesh and Telangana",
        "maharashtra": "Maharashtra & Goa",
        "madhya pradesh & chattishgarh": "Madhya Pradesh & Chhattisgarh",
        "uttar pradesh (e)": "Uttar Pradesh (East)",
    }
    return aliases.get(folded, text)


def normalize_tower_radio(raw: object) -> str:
    """Map raw OpenCelliD radio technologies to broad 2G/3G/4G/5G generations."""
    value = re.sub(r"[^A-Z0-9]+", "", str(raw or "").upper())
    mapping = {
        "GSM": "2G",
        "GPRS": "2G",
        "EDGE": "2G",
        "CDMA": "CDMA",
        "CDMA2000": "3G",
        "UMTS": "3G",
        "WCDMA": "3G",
        "HSPA": "3G",
        "HSPAPLUS": "3G",
        "LTE": "4G",
        "LTEA": "4G",
        "EUTRAN": "4G",
        "NR": "5G",
        "NRNSA": "5G",
        "NRSA": "5G",
    }
    return mapping.get(value, str(raw or "unknown").strip().upper() or "UNKNOWN")


def _quantile(values: array, probability: float) -> float:
    """Exact interpolated quantile over a compact numeric buffer."""
    ordered = sorted(values)
    if not ordered:
        raise ValueError("Cannot calculate a quantile from an empty sample.")
    position = (len(ordered) - 1) * probability
    lower = int(math.floor(position))
    upper = int(math.ceil(position))
    if lower == upper:
        return float(ordered[lower])
    fraction = position - lower
    return float(ordered[lower] * (1.0 - fraction) + ordered[upper] * fraction)


def load_mcc_mnc_mapping(mapping_path: Optional[Path]) -> Dict[Tuple[int, int], dict]:
    """Load the Kaggle MCC-MNC India.csv lookup used to attach operator and telecom circle."""
    if mapping_path is None or not mapping_path.is_file():
        return {}
    mapping: Dict[Tuple[int, int], dict] = {}
    with open_text_auto(mapping_path) as handle:
        reader = csv.DictReader(handle)
        fields = {
            str(name).strip().lstrip("\ufeff").lower(): name
            for name in (reader.fieldnames or [])
        }
        required = {"mcc", "mnc", "operator", "circle"}
        if not required.issubset(fields):
            raise ValueError(
                f"{mapping_path.name} must contain columns mcc,mnc,operator,circle; "
                f"found {sorted(fields)}."
            )
        for row in reader:
            mcc = _parse_tower_int(row.get(fields["mcc"]))
            mnc = _parse_tower_int(row.get(fields["mnc"]))
            if mcc not in INDIA_MCCS or mnc is None or not (0 <= mnc <= 999):
                continue
            operator, inactive = normalize_tower_operator(row.get(fields["operator"]))
            circle = normalize_tower_circle(row.get(fields["circle"]))
            if not circle or circle.casefold() == "unknown":
                circle = ""
            mapping[(mcc, mnc)] = {
                "operator": operator,
                "circle": circle,
                "inactive": inactive,
            }
    print(
        f"[towers] Loaded {len(mapping):,} MCC/MNC mappings "
        f"covering {len({item['circle'] for item in mapping.values() if item['circle']}):,} circles."
    )
    return mapping


def _circle_coordinate_bounds(
    csv_paths: Sequence[Path],
    mcc_mnc_mapping: Dict[Tuple[int, int], dict],
    min_group_rows: int = 100,
) -> Dict[str, Tuple[float, float, float, float]]:
    """Calculate the notebook's 1st/99th percentile lat/lon envelope per mapped telecom circle."""
    by_circle: Dict[str, Tuple[array, array]] = {}
    if not mcc_mnc_mapping:
        return {}
    for _, record in _iter_tower_csv_records(csv_paths):
        if not (6.0 <= record["lat"] <= 37.0 and 68.0 <= record["lon"] <= 98.0):
            continue
        lookup = mcc_mnc_mapping.get((record["mcc"], record["mnc"]))
        if not lookup or lookup["inactive"] or not lookup["circle"]:
            continue
        circle = lookup["circle"]
        if circle not in by_circle:
            by_circle[circle] = (array("d"), array("d"))
        by_circle[circle][0].append(record["lat"])
        by_circle[circle][1].append(record["lon"])

    bounds: Dict[str, Tuple[float, float, float, float]] = {}
    for circle, (latitudes, longitudes) in by_circle.items():
        if len(latitudes) < min_group_rows:
            continue
        bounds[circle] = (
            _quantile(latitudes, 0.01),
            _quantile(latitudes, 0.99),
            _quantile(longitudes, 0.01),
            _quantile(longitudes, 0.99),
        )
    return bounds


def filter_geolocated_towers(
    csv_paths: Iterable[Path],
    stations: Sequence[dict],
    schedules: Sequence[dict],
    hdx_track_edges: Sequence[TrackEdge] = (),
    max_dist_km: float = 2.5,
    source_label: str = "public tower dataset",
    mcc_mnc_mapping: Optional[Dict[Tuple[int, int], dict]] = None,
    quality_stats: Optional[dict] = None,
    hdx_spatial_index: Optional[tuple] = None,
    schedule_spatial_index: Optional[tuple] = None,
    schedule_segments_array: Optional[np.ndarray] = None,
) -> List[Tuple[int, int, int, int, float]]:
    """
    Clean, deduplicate, then snap towers using two vectorized cKDTree queries.
    No Python loop performs per-tower geometry or distance calculations.
    """
    input_paths = list(csv_paths)
    mapping = mcc_mnc_mapping or {}
    source_stats = None
    if quality_stats is not None:
        source_stats = quality_stats.setdefault("sources", {}).setdefault(
            source_label,
            {
                "rows_parsed": 0,
                "invalid_india_coordinates": 0,
                "inactive_operator_rows_excluded": 0,
                "circle_outlier_rows_excluded": 0,
                "within_hdx_corridor": 0,
                "snapped_observations": 0,
                "duplicate_observations": 0,
                "cross_mcc_key_collisions": 0,
                "retained_unique_cell_keys": 0,
                "unique_coordinate_candidates": 0,
                "radio_generations": {},
                "operators": {},
                "circles": {},
                "circle_quantile_bounds": {},
            },
        )

    with timed_phase(f"{source_label}: load CSVs, clean India rows and deduplicate"):
        bounds = _circle_coordinate_bounds(input_paths, mapping)
        if source_stats is not None:
            source_stats["circle_quantile_bounds"] = {
                circle: {
                    "latitude_p01": round(values[0], 6),
                    "latitude_p99": round(values[1], 6),
                    "longitude_p01": round(values[2], 6),
                    "longitude_p99": round(values[3], 6),
                }
                for circle, values in bounds.items()
            }

        # Keep multiple distinct locations per CID/LAC/MNC so a high-quality
        # tower observation outside the rail corridor cannot hide an alternate
        # usable location. Exact coordinate duplicates are collapsed first.
        best_by_location: Dict[
            Tuple[int, int, int, float, float],
            Tuple[Tuple[float, ...], dict],
        ] = {}
        rows_parsed = 0
        for _, record in _iter_tower_csv_records(input_paths):
            rows_parsed += 1
            if source_stats is not None:
                source_stats["rows_parsed"] += 1

            lat, lon = record["lat"], record["lon"]
            # Reject non-India points before carrier/circle lookup or geometry.
            if not (6.0 <= lat <= 37.0 and 68.0 <= lon <= 98.0):
                if source_stats is not None:
                    source_stats["invalid_india_coordinates"] += 1
                continue

            lookup = mapping.get((record["mcc"], record["mnc"]))
            if lookup and lookup["inactive"]:
                if source_stats is not None:
                    source_stats["inactive_operator_rows_excluded"] += 1
                continue

            circle = lookup["circle"] if lookup else ""
            operator = lookup["operator"] if lookup else "Unmapped"
            if circle and circle in bounds:
                lat_min, lat_max, lon_min, lon_max = bounds[circle]
                if not (lat_min <= lat <= lat_max and lon_min <= lon <= lon_max):
                    if source_stats is not None:
                        source_stats["circle_outlier_rows_excluded"] += 1
                    continue

            if source_stats is not None:
                for stat_name, stat_value in (
                    ("radio_generations", normalize_tower_radio(record["radio"])),
                    ("operators", operator),
                    ("circles", circle or "Unmapped"),
                ):
                    counter = source_stats[stat_name]
                    counter[stat_value] = counter.get(stat_value, 0) + 1

            range_m = record["range_m"]
            range_penalty = range_m if range_m is not None and range_m > 0 else 1_000_000_000.0
            pre_geometry_quality = (
                1.0 if record["changeable"] == 0 else 0.0,
                float(record["samples"]),
                -range_penalty,
                float(record["updated"]),
            )
            location_key = (
                record["cid"], record["lac"], record["mnc"],
                round(lat, 6), round(lon, 6),
            )
            previous = best_by_location.get(location_key)
            if previous is not None:
                if source_stats is not None:
                    source_stats["duplicate_observations"] += 1
                    if previous[1]["mcc"] != record["mcc"]:
                        source_stats["cross_mcc_key_collisions"] += 1
                if pre_geometry_quality > previous[0]:
                    best_by_location[location_key] = (pre_geometry_quality, record)
            else:
                best_by_location[location_key] = (pre_geometry_quality, record)

        unique_records = [item[1] for item in best_by_location.values()]
        del best_by_location
        if source_stats is not None:
            source_stats["unique_coordinate_candidates"] = len(unique_records)
        print(
            f"[towers] {source_label}: {rows_parsed:,} parsed rows -> "
            f"{len(unique_records):,} unique India cell locations.",
            flush=True,
        )

    if not unique_records:
        if source_stats is not None:
            source_stats["retained_unique_cell_keys"] = 0
        return []

    use_hdx_corridor = hdx_spatial_index is not None or bool(hdx_track_edges)
    if hdx_spatial_index is None and use_hdx_corridor:
        with timed_phase(f"{source_label}: build HDX cKDTree"):
            hdx_spatial_index = build_sampled_spatial_kdtree(
                hdx_track_edges,
                sample_spacing_km=0.1,
                india_bounds_only=True,
                label="HDX railway edges",
            )
    if schedule_segments_array is None:
        with timed_phase(f"{source_label}: build timetable cKDTree"):
            route_rows, _ = build_rail_segment_index(stations, schedules, max_dist_km * 3.0)
            schedule_segments_array = np.asarray(route_rows, dtype=np.float64)
    if schedule_spatial_index is None:
        with timed_phase(f"{source_label}: build timetable segment samples"):
            schedule_spatial_index = build_sampled_spatial_kdtree(
                schedule_segments_array[:, 1:5],
                sample_spacing_km=0.5,
                india_bounds_only=True,
                label="DataMeet timetable segments",
            )

    latitude = np.fromiter((r["lat"] for r in unique_records), dtype=np.float64, count=len(unique_records))
    longitude = np.fromiter((r["lon"] for r in unique_records), dtype=np.float64, count=len(unique_records))
    cid = np.fromiter((r["cid"] for r in unique_records), dtype=np.int64, count=len(unique_records))
    lac = np.fromiter((r["lac"] for r in unique_records), dtype=np.int64, count=len(unique_records))
    mnc = np.fromiter((r["mnc"] for r in unique_records), dtype=np.int64, count=len(unique_records))
    mcc = np.fromiter((r["mcc"] for r in unique_records), dtype=np.int64, count=len(unique_records))
    direct = np.fromiter((1 if r["changeable"] == 0 else 0 for r in unique_records), dtype=np.int8, count=len(unique_records))
    samples = np.fromiter((r["samples"] for r in unique_records), dtype=np.float64, count=len(unique_records))
    range_penalty = np.fromiter(
        (
            r["range_m"] if r["range_m"] is not None and r["range_m"] > 0
            else 1_000_000_000.0
            for r in unique_records
        ),
        dtype=np.float64,
        count=len(unique_records),
    )
    updated = np.fromiter((r["updated"] for r in unique_records), dtype=np.float64, count=len(unique_records))

    tower_coords = project_latlon_km_numpy(latitude, longitude)
    if use_hdx_corridor:
        hdx_tree = hdx_spatial_index[0]
        with timed_phase(f"{source_label}: vectorized HDX cKDTree query ({len(unique_records):,} towers)"):
            # All MCC 404/405 candidates are queried together. The HDX tree uses
            # 100 m samples, so the requested 2.5 km bound closely follows linework.
            hdx_distances, _ = hdx_tree.query(
                tower_coords,
                k=1,
                distance_upper_bound=max_dist_km,
                workers=-1,
            )
            corridor_mask = np.isfinite(hdx_distances)
            corridor_indices = np.flatnonzero(corridor_mask)
    else:
        corridor_indices = np.arange(len(unique_records), dtype=np.int64)
    if source_stats is not None:
        source_stats["within_hdx_corridor"] = int(len(corridor_indices))
    print(
        f"[towers] {source_label}: {len(corridor_indices):,}/{len(unique_records):,} "
        f"unique locations passed the {'HDX rail corridor' if use_hdx_corridor else 'India-only pre-filter'}.",
        flush=True,
    )

    if len(corridor_indices) == 0:
        if source_stats is not None:
            source_stats["retained_unique_cell_keys"] = 0
        return []

    route_tree, route_sample_edges, route_sample_fractions, route_source_indices, _ = schedule_spatial_index
    route_input = tower_coords[corridor_indices]
    snap_radius_km = max_dist_km * 3.0
    with timed_phase(f"{source_label}: vectorized timetable cKDTree query ({len(corridor_indices):,} candidates)"):
        route_distances, route_sample_indices = route_tree.query(
            route_input,
            k=1,
            distance_upper_bound=snap_radius_km,
            workers=-1,
        )
        valid_route = np.isfinite(route_distances) & (route_sample_indices < len(route_sample_edges))
        snapped_record_indices = corridor_indices[valid_route]
        selected_samples = route_sample_indices[valid_route].astype(np.int64, copy=False)

        # Resolve the nearest sample back to its original timetable segment,
        # then project the tower exactly onto that segment using vector math.
        segment_indices = route_source_indices[route_sample_edges[selected_samples]]
        selected_segments = schedule_segments_array[segment_indices]
        tower_lat = latitude[snapped_record_indices]
        tower_lon = longitude[snapped_record_indices]
        alat = selected_segments[:, 1]
        alon = selected_segments[:, 2]
        blat = selected_segments[:, 3]
        blon = selected_segments[:, 4]
        ref_lat = np.deg2rad((alat + blat + tower_lat) / 3.0)
        km_per_deg_lon = 111.195 * np.cos(ref_lat)
        ax, ay = alon * km_per_deg_lon, alat * 111.195
        bx, by = blon * km_per_deg_lon, blat * 111.195
        px, py = tower_lon * km_per_deg_lon, tower_lat * 111.195
        dx, dy = bx - ax, by - ay
        denominator = dx * dx + dy * dy
        safe_denominator = np.where(denominator > 1e-12, denominator, 1.0)
        fraction = np.clip(((px - ax) * dx + (py - ay) * dy) / safe_denominator, 0.0, 1.0)
        fraction = np.where(denominator > 1e-12, fraction, 0.0)
        closest_x = ax + fraction * dx
        closest_y = ay + fraction * dy
        exact_distances = np.hypot(px - closest_x, py - closest_y)
        exact_offsets = fraction * selected_segments[:, 5]
        within_schedule = exact_distances <= snap_radius_km

        snapped_record_indices = snapped_record_indices[within_schedule]
        exact_distances = exact_distances[within_schedule]
        exact_offsets = exact_offsets[within_schedule]
        selected_segments = selected_segments[within_schedule]
        if source_stats is not None:
            source_stats["snapped_observations"] = int(len(snapped_record_indices))

    if len(snapped_record_indices) == 0:
        if source_stats is not None:
            source_stats["retained_unique_cell_keys"] = 0
        return []

    # Select one route mapping per CID/LAC/MNC in vectorized sort order, keeping
    # the same provider/sample/range/recency/distance quality precedence as the
    # former scalar implementation.
    sort_order = np.lexsort((
        exact_distances,
        -updated[snapped_record_indices],
        range_penalty[snapped_record_indices],
        -samples[snapped_record_indices],
        -direct[snapped_record_indices],
        mnc[snapped_record_indices],
        lac[snapped_record_indices],
        cid[snapped_record_indices],
    ))
    sorted_local = sort_order
    sorted_cid = cid[snapped_record_indices][sorted_local]
    sorted_lac = lac[snapped_record_indices][sorted_local]
    sorted_mnc = mnc[snapped_record_indices][sorted_local]
    first_in_group = np.ones(len(sorted_local), dtype=bool)
    first_in_group[1:] = (
        (sorted_cid[1:] != sorted_cid[:-1]) |
        (sorted_lac[1:] != sorted_lac[:-1]) |
        (sorted_mnc[1:] != sorted_mnc[:-1])
    )
    group_starts = np.flatnonzero(first_in_group)
    chosen_local = sorted_local[group_starts]
    chosen_records = snapped_record_indices[chosen_local]
    chosen_segments = selected_segments[chosen_local]
    chosen_offsets = exact_offsets[chosen_local]

    if source_stats is not None:
        source_stats["duplicate_observations"] += int(len(snapped_record_indices) - len(chosen_records))
        sorted_mcc = mcc[snapped_record_indices][sorted_local]
        mcc_min = np.minimum.reduceat(sorted_mcc, group_starts)
        mcc_max = np.maximum.reduceat(sorted_mcc, group_starts)
        source_stats["cross_mcc_key_collisions"] += int(np.count_nonzero(mcc_min != mcc_max))
        source_stats["retained_unique_cell_keys"] = int(len(chosen_records))

    print(
        f"[towers] {source_label}: retained {len(chosen_records):,} unique snapped cell keys "
        "after vectorized HDX and timetable cKDTree matching.",
        flush=True,
    )
    return [
        (
            int(cid[index]),
            int(lac[index]),
            int(mnc[index]),
            int(segment[0]),
            round(float(offset), 2),
        )
        for index, segment, offset in zip(chosen_records, chosen_segments, chosen_offsets)
    ]


def filter_opencellid_towers(
    csv_paths: Iterable[Path],
    stations: Sequence[dict],
    schedules: Sequence[dict],
    hdx_track_edges: Sequence[TrackEdge] = (),
    max_dist_km: float = 2.5,
) -> List[Tuple[int, int, int, int, float]]:
    """Backward-compatible OpenCelliD-specific wrapper around the shared CSV importer."""
    return filter_geolocated_towers(
        csv_paths,
        stations,
        schedules,
        hdx_track_edges=hdx_track_edges,
        max_dist_km=max_dist_km,
        source_label="OpenCelliD",
    )


def merge_tower_records(
    *tower_collections: Sequence[Tuple[int, int, int, int, float]],
) -> List[Tuple[int, int, int, int, float]]:
    """Merge sources by the Room primary key, preserving earlier (higher-priority) sources."""
    merged: Dict[Tuple[int, int, int], Tuple[int, int, int, int, float]] = {}
    for collection in tower_collections:
        for row in collection:
            key = (int(row[0]), int(row[1]), int(row[2]))
            merged.setdefault(key, row)
    return list(merged.values())


def _expand_csv_paths(paths: Sequence[Path]) -> List[Path]:
    expanded: List[Path] = []
    for path in paths:
        if path.is_dir():
            expanded.extend(
                child for child in path.rglob("*")
                if child.is_file() and child.name.lower().endswith((".csv", ".csv.gz"))
            )
        elif path.is_file():
            expanded.append(path)
    return sorted(set(expanded))


def _has_mls_or_public_tower_header(path: Path) -> bool:
    """Recognize common MLS/OpenCelliD-compatible cell CSV exports by their header."""
    try:
        with open_text_auto(path) as handle:
            header = next(csv.reader(handle), [])
        fields = {value.strip().lstrip("\ufeff").lower() for value in header}
        has_mcc = bool(fields & {"mcc", "mobile_country_code"})
        has_mnc = bool(fields & {"net", "mnc", "mobile_network_code"})
        has_lac = bool(fields & {"area", "lac", "tac", "location_area_code"})
        has_cid = bool(fields & {"cell", "cid", "cellid", "cell_id"})
        has_lat = bool(fields & {"lat", "latitude"})
        has_lon = bool(fields & {"lon", "long", "longitude", "lng"})
        return all((has_mcc, has_mnc, has_lac, has_cid, has_lat, has_lon))
    except (OSError, EOFError, gzip.BadGzipFile, csv.Error):
        return False


def discover_public_tower_inputs(
    explicit_paths: Sequence[Path],
    data_dir: Path = Path("data"),
    excluded_paths: Sequence[Path] = (),
) -> List[Path]:
    """
    Find optional public cell datasets (including archived MLS CSV exports).
    Without --public-towers, inspect CSV/CSV.GZ files under data/ and accept
    only files whose headers contain cell identifiers and coordinates.
    """
    candidates = _expand_csv_paths(explicit_paths)
    if not explicit_paths and data_dir.exists():
        candidates = _expand_csv_paths([data_dir])
    excluded = {path.resolve() for path in excluded_paths}
    return sorted(
        path for path in candidates
        if path.resolve() not in excluded and _has_mls_or_public_tower_header(path)
    )


def _ping_field(row: dict, *names: str) -> object:
    normalized = {str(key).strip().lower(): value for key, value in row.items()}
    for name in names:
        value = normalized.get(name)
        if value is not None and str(value).strip() != "":
            return value
    return None


def _ping_local_minute(raw_timestamp: object) -> Optional[int]:
    if raw_timestamp is None:
        return None
    try:
        if isinstance(raw_timestamp, (int, float)):
            seconds = float(raw_timestamp)
            if seconds > 10_000_000_000:
                seconds /= 1000.0
            moment = datetime.fromtimestamp(seconds, tz=timezone.utc).astimezone(INDIA_TIMEZONE)
        else:
            value = str(raw_timestamp).strip()
            if not value:
                return None
            if re.fullmatch(r"\d{10,13}", value):
                seconds = float(value)
                if len(value) == 13:
                    seconds /= 1000.0
                moment = datetime.fromtimestamp(seconds, tz=timezone.utc).astimezone(INDIA_TIMEZONE)
            else:
                moment = datetime.fromisoformat(value.replace("Z", "+00:00"))
                if moment.tzinfo is None:
                    moment = moment.replace(tzinfo=INDIA_TIMEZONE)
                else:
                    moment = moment.astimezone(INDIA_TIMEZONE)
        return moment.hour * 60 + moment.minute
    except (ValueError, TypeError, OverflowError, OSError):
        return None


def _iter_crowdsourced_ping_rows(path: Path) -> Iterator[dict]:
    lower = path.name.lower()
    if lower.endswith((".json", ".json.gz")):
        with open_text_auto(path) as handle:
            payload = json.load(handle)
        if isinstance(payload, list):
            for row in payload:
                if isinstance(row, dict):
                    yield row
        elif isinstance(payload, dict):
            rows = next(
                (payload[key] for key in ("data", "records", "rows", "train_pings") if isinstance(payload.get(key), list)),
                None,
            )
            if rows is not None:
                for row in rows:
                    if isinstance(row, dict):
                        yield row
            elif any(key in payload for key in ("train_no", "cid", "cell")):
                yield payload
        return

    with open_text_auto(path) as handle:
        for row in csv.DictReader(handle):
            yield row


def _ping_timestamp_minute_bucket(raw_timestamp: object) -> Optional[int]:
    try:
        if isinstance(raw_timestamp, (int, float)) or re.fullmatch(r"\d{10,13}", str(raw_timestamp).strip()):
            seconds = float(raw_timestamp)
            if seconds > 10_000_000_000:
                seconds /= 1000.0
            return int(seconds // 60)
        value = str(raw_timestamp).strip()
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
        if parsed.tzinfo is None:
            parsed = parsed.replace(tzinfo=INDIA_TIMEZONE)
        return int(parsed.timestamp() // 60)
    except (ValueError, TypeError, OverflowError, OSError):
        return None


def _build_train_time_segments(
    stations: Sequence[dict],
    schedules: Sequence[dict],
) -> Dict[int, List[Tuple[int, int, int, float]]]:
    """
    Build per-train segments as (segment_id, start_minute, duration_minutes, length_km).
    """
    station_by_id = {int(station["id"]): station for station in stations}
    stops_by_train: Dict[int, List[dict]] = defaultdict(list)
    for stop in schedules:
        stops_by_train[int(stop["train_no"])].append(stop)

    result: Dict[int, List[Tuple[int, int, int, float]]] = {}
    for train_no, stops in stops_by_train.items():
        stops.sort(key=lambda item: int(item["stop_seq"]))
        segments_for_train = []
        for index in range(len(stops) - 1):
            start = stops[index]
            end = stops[index + 1]
            station_a = station_by_id.get(int(start["station_id"]))
            station_b = station_by_id.get(int(end["station_id"]))
            if not station_a or not station_b:
                continue
            try:
                start_min = int(start.get("departure_min", start.get("arrival_min", 0)))
                end_min = int(end.get("arrival_min", end.get("departure_min", start_min)))
                duration = (end_min - start_min) % 1440
                if duration <= 0 or duration > 720:
                    continue
                distance_delta = float(end.get("distance_km", 0.0)) - float(start.get("distance_km", 0.0))
                geometric_length = haversine_km(
                    float(station_a["lat"]), float(station_a["lon"]),
                    float(station_b["lat"]), float(station_b["lon"]),
                )
                segment_length = max(0.5, distance_delta, geometric_length)
                station_coords_valid = not (
                    (float(station_a["lat"]) == 0.0 and float(station_a["lon"]) == 0.0)
                    or (float(station_b["lat"]) == 0.0 and float(station_b["lon"]) == 0.0)
                )
            except (KeyError, TypeError, ValueError):
                continue
            if not station_coords_valid:
                continue
            segment_id = train_no * 100 + int(start["stop_seq"])
            segments_for_train.append((segment_id, start_min % 1440, duration, segment_length))
        if segments_for_train:
            result[train_no] = segments_for_train
    return result


def _match_ping_to_train_segment(
    local_minute: int,
    segments: Sequence[Tuple[int, int, int, float]],
    tolerance_minutes: int,
) -> Optional[Tuple[int, float]]:
    candidates: List[Tuple[int, int, int, float]] = []
    for segment_id, start_minute, duration, segment_length in segments:
        elapsed = (local_minute - start_minute) % 1440
        if elapsed <= duration:
            gap = 0
            fraction = min(1.0, max(0.0, elapsed / duration))
            boundary_distance = min(elapsed, duration - elapsed)
        else:
            minutes_after = elapsed - duration
            minutes_before = 1440 - elapsed
            gap = min(minutes_after, minutes_before)
            if gap > tolerance_minutes:
                continue
            fraction = 1.0 if minutes_after <= minutes_before else 0.0
            boundary_distance = 0
        candidates.append((gap, -boundary_distance, segment_id, round(fraction * segment_length, 2)))
    if not candidates:
        return None
    candidates.sort(key=lambda item: (item[0], item[1]))
    best = candidates[0]
    if len(candidates) > 1 and candidates[1][0:2] == best[0:2]:
        return None
    return int(best[2]), float(best[3])


def filter_crowdsourced_pings(
    ping_paths: Sequence[Path],
    stations: Sequence[dict],
    schedules: Sequence[dict],
    min_observations: int = 3,
    tolerance_minutes: int = 90,
) -> List[Tuple[int, int, int, int, float]]:
    """
    Import opt-in Supabase train_pings CSV/JSON exports.

    train_pings currently stores train_no,cid,lac,mnc,reported_at but no GPS.
    Route placement is inferred from the train number and local timetable time;
    this is not a GPS-verified 2.5 km corridor measurement. A cell is admitted
    only after min_observations distinct minute buckets map to the same segment.
    The schema has no reporter identifier, so repeat observations are not proof
    of independent contributors.
    """
    segments_by_train = _build_train_time_segments(stations, schedules)
    observations: Dict[
        Tuple[int, int, int], Dict[Tuple[int, int], Dict[int, float]]
    ] = defaultdict(lambda: defaultdict(dict))
    rows_seen = 0
    rows_usable = 0
    rows_unmatched = 0

    for ping_path in ping_paths:
        if not ping_path.is_file():
            print(f"[crowd] WARNING: ping export not found: {ping_path}")
            continue
        print(f"[crowd] Reading opt-in pings from {ping_path} ...")
        try:
            for row in _iter_crowdsourced_ping_rows(ping_path):
                rows_seen += 1
                try:
                    train_no = int(_ping_field(row, "train_no", "train_number", "trainno"))
                    cid = int(_ping_field(row, "cid", "cell", "cell_id", "cellid"))
                    lac = int(_ping_field(row, "lac", "area", "tac"))
                    mnc = int(_ping_field(row, "mnc", "net"))
                except (TypeError, ValueError):
                    continue
                if train_no <= 0 or min(cid, lac, mnc) < 0:
                    continue

                raw_timestamp = _ping_field(row, "reported_at", "created_at", "timestamp", "observed_at")
                local_minute = _ping_local_minute(raw_timestamp)
                minute_bucket = _ping_timestamp_minute_bucket(raw_timestamp)
                if local_minute is None or minute_bucket is None:
                    continue

                match = _match_ping_to_train_segment(
                    local_minute,
                    segments_by_train.get(train_no, ()),
                    tolerance_minutes,
                )
                if match is None:
                    rows_unmatched += 1
                    continue

                segment_id, offset_km = match
                cell_key = (cid, lac, mnc)
                observations[cell_key][(train_no, segment_id)].setdefault(minute_bucket, offset_km)
                rows_usable += 1
        except (OSError, EOFError, gzip.BadGzipFile, csv.Error, json.JSONDecodeError) as exc:
            print(f"[crowd] WARNING: failed to parse {ping_path.name} ({type(exc).__name__}); skipping this export.")

    result = []
    for cell_key, route_observations in observations.items():
        qualified = [
            (len(offsets), train_no, segment_id, offsets)
            for (train_no, segment_id), offsets in route_observations.items()
            if len(offsets) >= max(1, min_observations)
        ]
        if not qualified:
            continue
        qualified.sort(key=lambda item: item[0], reverse=True)
        if len(qualified) > 1 and qualified[0][0] == qualified[1][0]:
            continue
        count, _, segment_id, offsets = qualified[0]
        values = sorted(offsets.values())
        middle = len(values) // 2
        median_offset = values[middle] if len(values) % 2 else (values[middle - 1] + values[middle]) / 2.0
        cid, lac, mnc = cell_key
        result.append((cid, lac, mnc, segment_id, round(median_offset, 2)))

    print(
        f"[crowd] Read {rows_seen:,} records; mapped {rows_usable:,}, unmatched {rows_unmatched:,}; "
        f"admitted {len(result):,} cells with at least {max(1, min_observations)} distinct minute observations."
    )
    return result


def write_manifest(
    out_dir: Path,
    version: int,
    repo_url: str,
    timetable_meta: Dict[str, object],
    towers_meta: Dict[str, object],
    manifest_base_url: str,
    cell_towers_source: str = "unknown",
    tower_quality_stats: Optional[dict] = None,
    rail_geometry_meta: Optional[dict] = None,
) -> Path:
    base = manifest_base_url.rstrip("/")
    manifest = {
        "timetable_version": version,
        "timetable_url": f"{base}/timetable.db.gz",
        "timetable_size_bytes": timetable_meta["gz_bytes"],
        "timetable_sha256": timetable_meta["sha256"],
        "towers_version": version,
        "towers_url": f"{base}/towers.db.gz",
        "towers_size_bytes": towers_meta["gz_bytes"],
        "towers_sha256": towers_meta["sha256"],
        "generated_at_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "cell_towers_source": cell_towers_source,
        "cell_towers_note": "Only real geolocated MCC 404/405, compatible local/public CSV, or eligible opt-in crowd observations are accepted.",
        "data_provenance": {
            "stations": "DataMeet stations.json (CC0 community dataset)",
            "trains": "DataMeet trains.json (CC0) plus Indian-Railway-Data (MIT); see data/indian-railway-data/source_manifest.json",
            "schedules": "DataMeet schedules.json (CC0) plus completeOrderedRoute from Indian-Railway-Data (MIT)",
            "train_number_aliases": "Reviewed SWR/SR and reputable press notices in datasets/train_aliases.json",
            "railway_geometry": "HOT/OSM India railway linework via HDX (ODbL)",
            "cell_towers": cell_towers_source,
            "demo_data": False,
            "seed_data": False,
            "synthetic_data": False,
        },
        "tower_data_quality": tower_quality_stats or {},
        "rail_corridor": rail_geometry_meta or {},
    }
    all_india_manifest_path = Path("data/indian-railway-data/source_manifest.json")
    if all_india_manifest_path.is_file():
        manifest["all_india_open_data"] = json.loads(
            all_india_manifest_path.read_text(encoding="utf-8")
        )
    # Include the generated source row counts in the same manifest as the
    # compressed database checksums, so each release identifies its data scale.
    tt_conn = sqlite3.connect(str(out_dir / "timetable.db"))
    try:
        manifest["row_counts"] = {
            "stations": int(tt_conn.execute("SELECT count(*) FROM stations").fetchone()[0]),
            "stations_fts": int(tt_conn.execute("SELECT count(*) FROM stations_fts").fetchone()[0]),
            "trains": int(tt_conn.execute("SELECT count(*) FROM trains").fetchone()[0]),
            "train_aliases": int(tt_conn.execute("SELECT count(*) FROM train_aliases").fetchone()[0]),
            "schedules": int(tt_conn.execute("SELECT count(*) FROM schedules").fetchone()[0]),
        }
    finally:
        tt_conn.close()
    tower_conn = sqlite3.connect(str(out_dir / "towers.db"))
    try:
        manifest["row_counts"]["cell_towers"] = int(
            tower_conn.execute("SELECT count(*) FROM cell_towers").fetchone()[0]
        )
    finally:
        tower_conn.close()

    manifest_path = out_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return manifest_path



def discover_opencellid_inputs(
    explicit_paths: Sequence[Path],
    data_dir: Path = Path("data"),
) -> List[Path]:
    """Use explicit OpenCelliD CSVs or discover MCC 404/405 country exports in data/."""
    candidates = _expand_csv_paths(explicit_paths)
    if not explicit_paths and data_dir.exists():
        candidates = [
            path for path in data_dir.rglob("*")
            if path.is_file() and path.name.lower().endswith((".csv", ".csv.gz", ".gz"))
        ]

    found: List[Path] = []
    for path in candidates:
        lower = path.name.lower()
        has_india_mcc = re.search(r"(^|[^0-9])(404|405)([^0-9]|$)", lower) is not None
        if explicit_paths or has_india_mcc:
            found.append(path)
    return sorted(set(found))


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Build offline timetable.db(.gz), towers.db(.gz), and manifest.json for Find Your Train."
    )
    parser.add_argument(
        "--mode", choices=["real"], default="real",
        help="Only the full real-source build is supported; seed mode is disabled.",
    )
    parser.add_argument(
        "--opencellid",
        type=Path,
        nargs="+",
        default=[],
        help="One or more OpenCelliD India CSV or .csv.gz dumps (MCC 404 & 405)",
    )
    parser.add_argument(
        "--public-towers",
        type=Path,
        nargs="+",
        default=[],
        help="Optional public cell CSVs/folders (including archived Mozilla Location Service exports); otherwise auto-discover compatible files under data/.",
    )
    parser.add_argument(
        "--mcc-mnc-map",
        type=Path,
        default=Path("data/MCC-MNC India.csv"),
        help="Optional MCC/MNC/operator/circle lookup; defaults to the Kaggle dataset copy under data/.",
    )
    parser.add_argument(
        "--crowdsourced-pings",
        type=Path,
        nargs="+",
        action="extend",
        default=[],
        help="Optional Supabase train_pings CSV/JSON export(s); repeat observations are mapped to schedule segments.",
    )
    parser.add_argument(
        "--crowdsourced-min-observations",
        type=int,
        default=3,
        help="Distinct timestamp-minute sightings required per cell and train segment (default: 3).",
    )
    parser.add_argument(
        "--crowdsourced-time-window-minutes",
        type=int,
        default=90,
        help="Maximum distance from a scheduled train segment time window for ping association (default: 90).",
    )
    parser.add_argument("--schedules", type=Path, help="Indian Railways schedules JSON/CSV(.gz)")
    parser.add_argument("--stations", type=Path, help="Optional separate stations CSV/GeoJSON")
    parser.add_argument(
        "--trains",
        type=Path,
        help="Optional DataMeet trains.json GeoJSON master (train number, name, type, and any available run-day fields).",
    )
    parser.add_argument(
        "--all-india-trains",
        type=Path,
        default=Path("data/indian-railway-data/trains.json"),
        help="Open MIT all-India train master with completeOrderedRoute stops; required unless --skip-all-india-ingestion is used.",
    )
    parser.add_argument(
        "--all-india-stations",
        type=Path,
        default=Path("data/indian-railway-data/stations.json"),
        help="Companion open station directory for coordinates and station names.",
    )
    parser.add_argument(
        "--train-aliases",
        type=Path,
        default=Path("datasets/train_aliases.json"),
        help="Reviewed historical-to-canonical train number alias map.",
    )
    parser.add_argument(
        "--skip-all-india-ingestion",
        action="store_true",
        help="Explicitly skip the secondary open-data route merge (not recommended for country builds).",
    )
    parser.add_argument(
        "--hdx-railways",
        "--osm-extract-path",
        dest="hdx_railways",
        type=Path,
        nargs="+",
        default=[],
        help=(
            "Existing HOT/OSM HDX railway extract file(s) or folder (GeoJSON, .zip, .gpkg, or .shp); "
            "the --osm-extract-path alias is intended for the standalone rail asset build."
        ),
    )
    parser.add_argument(
        "--osm-platforms",
        type=Path,
        help="Optional extra OSM Overpass JSON/GeoJSON railway=platform dump",
    )
    parser.add_argument("--max-dist-km", type=float, default=2.5, help="Rail corridor buffer in km (default: 2.5)")
    parser.add_argument(
        "--require-hdx-tracks",
        action="store_true",
        help="Fail if no HDX railway polyline edges are loaded (recommended for full-country CI builds).",
    )
    parser.add_argument(
        "--rail-simplify-tolerance-m",
        type=float,
        default=RAIL_SIMPLIFY_TOLERANCE_M,
        help="Douglas-Peucker simplification tolerance in metres for the bundled HOT/OSM rail asset (default: 35).",
    )
    parser.add_argument("--out-dir", "--output-dir", dest="out_dir", type=Path, default=Path("scripts/out"), help="Output directory")
    parser.add_argument(
        "--copy-assets-dir",
        type=Path,
        help="Optional Android assets directory to copy timetable.db, towers.db and rail_corridor.bin into.",
    )
    parser.add_argument(
        "--osm-source-manifest",
        type=Path,
        help="Optional hdx_download_manifest.json written by scripts/download_hdx_railways.py for embedded source provenance.",
    )
    parser.add_argument(
        "--rail-corridor-only",
        action="store_true",
        help="Build only rail_corridor.bin from the supplied HOT/OSM extract; do not require or rebuild timetable/tower databases.",
    )
    parser.add_argument("--version", type=int, default=202613, help="Integer version (e.g. YYYYMM)")
    parser.add_argument(
        "--repo-url",
        default="https://github.com/navyask911/Find-Your-Train-Offline-Live-Train-Tracker",
        help="GitHub repository URL for project metadata",
    )
    parser.add_argument(
        "--manifest-base-url",
        default="https://navyask911.github.io/Find-Your-Train-Offline-Live-Train-Tracker",
        help="Public base URL where manifest.json and both .db.gz files will be hosted",
    )
    args = parser.parse_args()
    pipeline_started = time.perf_counter()

    if args.rail_corridor_only:
        if not args.hdx_railways:
            parser.error("--rail-corridor-only requires --osm-extract-path or --hdx-railways.")
        rail_polylines: List[List[Tuple[float, float]]] = []
        with timed_phase("Parse the existing HOT/OSM railway extract for rail-only asset generation"):
            hdx_track_edges, _, _ = load_hdx_railways(
                list(args.hdx_railways), [], [], rail_polylines=rail_polylines
            )
        if not hdx_track_edges or not rail_polylines:
            raise RuntimeError("The supplied HOT/OSM extract contains no usable India railway linework.")
        out_dir: Path = args.out_dir
        out_dir.mkdir(parents=True, exist_ok=True)
        asset_path = out_dir / "rail_corridor.bin"
        source_metadata = rail_asset_source_metadata(args.osm_source_manifest)
        asset_metadata = write_rail_corridor_asset(
            rail_polylines,
            asset_path,
            simplify_tolerance_m=args.rail_simplify_tolerance_m,
            source_metadata=source_metadata,
        )
        manifest_path = out_dir / "rail_corridor_manifest.json"
        manifest_path.write_text(json.dumps(asset_metadata, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        if args.copy_assets_dir:
            args.copy_assets_dir.mkdir(parents=True, exist_ok=True)
            shutil.copy2(asset_path, args.copy_assets_dir / "rail_corridor.bin")
            print(f"[assets] Copied rail_corridor.bin to {args.copy_assets_dir}")
        print("[rail-asset] Metadata: " + json.dumps(asset_metadata["embedded_metadata"], ensure_ascii=False))
        print(f"[rail-asset] Size: {asset_path.stat().st_size:,} bytes")
        print(f"[rail-asset] SHA256: {asset_metadata['sha256']}")
        return 0

    required_inputs = {
        "DataMeet schedules.json": args.schedules,
        "DataMeet stations.json": args.stations,
        "DataMeet trains.json": args.trains,
    }
    for label, input_path in required_inputs.items():
        if input_path is None or not input_path.is_file():
            raise FileNotFoundError(f"{label} is required; no seed fallback exists.")

    out_dir: Path = args.out_dir
    out_dir.mkdir(parents=True, exist_ok=True)

    opencellid_inputs = discover_opencellid_inputs(args.opencellid)
    public_tower_inputs = discover_public_tower_inputs(
        args.public_towers,
        excluded_paths=opencellid_inputs,
    )
    if any(path.name.lower().startswith("kaggle_") for path in opencellid_inputs):
        tower_csv_source_label = "KaggleHub sachinxshrivastav/mobile-network-coverage-india"
    elif opencellid_inputs:
        tower_csv_source_label = "OpenCelliD/local MCC 404/405 CSV exports"
    else:
        tower_csv_source_label = "local India cell CSV exports"
    with timed_phase("Load MCC/MNC carrier mapping"):
        mcc_mnc_mapping = load_mcc_mnc_mapping(args.mcc_mnc_map)
    tower_quality_stats = {
        "mapping_file": str(args.mcc_mnc_map) if args.mcc_mnc_map.is_file() else None,
        "mcc_mnc_mapping_rows": len(mcc_mnc_mapping),
        "circle_quantiles": "1st/99th percentile of latitude and longitude per mapped circle (groups with 100+ rows)",
        "india_coordinate_bounds": {"latitude": [6.0, 37.0], "longitude": [68.0, 98.0]},
        "radio_generation_mapping": {
            "GSM/GPRS/EDGE": "2G",
            "UMTS/WCDMA/HSPA": "3G",
            "LTE/E-UTRAN": "4G",
            "NR": "5G",
            "CDMA": "CDMA",
        },
        "sqlite_cell_key": "CID/LAC/MNC; MCC is used during source join and collision reporting",
        "tower_csv_inputs": [str(path) for path in [*opencellid_inputs, *public_tower_inputs]],
        "sources": {},
    }
    if not mcc_mnc_mapping:
        print(
            f"[towers] WARNING: MCC/MNC circle lookup not found at {args.mcc_mnc_map}; "
            "India bounding-box validation and HDX snapping remain enabled, but circle quantile trimming is skipped."
        )
    cell_towers_source = "unknown"

    hdx_inputs: List[Path] = list(args.hdx_railways)
    if args.osm_platforms and args.osm_platforms.exists():
        hdx_inputs.append(args.osm_platforms)

    if not args.schedules or not args.schedules.exists():
        print("ERROR: --schedules is required in --mode real", file=sys.stderr)
        return 1

    with timed_phase("Load and normalize DataMeet timetable sources"):
        stations, trains, schedules, coach_layouts = load_real_schedules(args.schedules, args.stations, args.trains)
    hdx_rail_polylines: List[List[Tuple[float, float]]] = []
    with timed_phase("Parse HDX railway GeoJSON and extract edge set"):
        hdx_track_edges, platform_data, _ = load_hdx_railways(
            hdx_inputs, stations, schedules, rail_polylines=hdx_rail_polylines
        )
    print(f"[hdx] Loaded {len(hdx_track_edges):,} railway polyline edges for the full-data build.")
    if not hdx_track_edges:
        raise RuntimeError("Real HDX railway linework is required for every build; no track edges were loaded.")
    with timed_phase("Build HDX railway cKDTree"):
        hdx_spatial_index = build_sampled_spatial_kdtree(
            hdx_track_edges,
            sample_spacing_km=0.1,
            india_bounds_only=True,
            label="HDX railway edges",
        )
    with timed_phase("Build DataMeet timetable segment cKDTree"):
        schedule_rows, _ = build_rail_segment_index(
            stations, schedules, args.max_dist_km * 3.0
        )
        schedule_segments_array = np.asarray(schedule_rows, dtype=np.float64)
        schedule_spatial_index = build_sampled_spatial_kdtree(
            schedule_segments_array[:, 1:5],
            sample_spacing_km=0.5,
            india_bounds_only=True,
            label="DataMeet timetable segments",
        )
    print(
        f"[index] HDX tree: {len(hdx_spatial_index[1]):,} sampled points; "
        f"timetable tree: {len(schedule_spatial_index[1]):,} sampled points.",
        flush=True,
    )
    geolocated_sources: List[List[Tuple[int, int, int, int, float]]] = []
    if opencellid_inputs:
        geolocated_sources.append(
            filter_geolocated_towers(
                opencellid_inputs,
                stations,
                schedules,
                hdx_track_edges=hdx_track_edges,
                max_dist_km=args.max_dist_km,
                source_label=tower_csv_source_label,
                mcc_mnc_mapping=mcc_mnc_mapping,
                quality_stats=tower_quality_stats,
                hdx_spatial_index=hdx_spatial_index,
                schedule_spatial_index=schedule_spatial_index,
                schedule_segments_array=schedule_segments_array,
            )
        )
    if public_tower_inputs:
        geolocated_sources.append(
            filter_geolocated_towers(
                public_tower_inputs,
                stations,
                schedules,
                hdx_track_edges=hdx_track_edges,
                max_dist_km=args.max_dist_km,
                source_label="public/MLS fallback",
                mcc_mnc_mapping=mcc_mnc_mapping,
                quality_stats=tower_quality_stats,
                hdx_spatial_index=hdx_spatial_index,
                schedule_spatial_index=schedule_spatial_index,
                schedule_segments_array=schedule_segments_array,
            )
        )
    towers = merge_tower_records(*geolocated_sources) if geolocated_sources else []
    if towers:
        tower_sources = []
        if any(path.name.lower().startswith("kaggle_") for path in opencellid_inputs):
            tower_sources.append(
                "Kaggle community snapshot sachinxshrivastav/mobile-network-coverage-india"
            )
        if any(not path.name.lower().startswith("kaggle_") for path in opencellid_inputs):
            tower_sources.append("OpenCelliD MCC exports")
        if public_tower_inputs:
            tower_sources.append("public/MLS CSV exports")
        cell_towers_source = " + ".join(tower_sources) or "geolocated tower CSV exports"

    if args.crowdsourced_pings:
        crowdsourced_towers = filter_crowdsourced_pings(
            args.crowdsourced_pings,
            stations,
            schedules,
            min_observations=args.crowdsourced_min_observations,
            tolerance_minutes=args.crowdsourced_time_window_minutes,
        )
        if crowdsourced_towers:
            towers = merge_tower_records(towers, crowdsourced_towers)
            if cell_towers_source == "unknown":
                cell_towers_source = "opt-in crowdsourced train_pings"
            else:
                cell_towers_source += " + opt-in crowdsourced train_pings"

    if not towers:
        raise RuntimeError(
            "No real India cell towers were generated. Supply KaggleHub/OpenCelliD MCC 404/405 exports, "
            "compatible real cell CSV files under data/, or eligible opt-in crowdsourced train_pings. "
            "The build intentionally fails instead of inserting demo/seed fingerprints."
        )
    if not cell_towers_source or cell_towers_source == "unknown":
        raise RuntimeError("Cell tower rows have no recorded real source provenance; refusing to publish.")

    timetable_db = out_dir / "timetable.db"
    towers_db = out_dir / "towers.db"
    rail_corridor_asset = out_dir / "rail_corridor.bin"
    with timed_phase("Simplify and tile bundled HOT/OSM railway linework"):
        rail_geometry_meta = write_rail_corridor_asset(
            hdx_rail_polylines,
            rail_corridor_asset,
            simplify_tolerance_m=args.rail_simplify_tolerance_m,
            source_metadata=rail_asset_source_metadata(args.osm_source_manifest),
        )

    print(
        f"[build] Writing timetable.db: {len(stations):,} stations, "
        f"{len(trains):,} trains, {len(schedules):,} stops, {len(platform_data):,} platform hints"
    )
    with timed_phase("Write timetable.db with batched SQLite transactions"):
        write_timetable_db(timetable_db, stations, trains, schedules, coach_layouts, platform_data)

    if not args.skip_all_india_ingestion:
        if not args.all_india_trains.is_file():
            raise FileNotFoundError(
                "All-India complete-route dataset is required for this build. "
                "Run scripts/download_schedule_data.py or pass --skip-all-india-ingestion explicitly."
            )
        from ingest_all_india_timetable import ingest_database
        with timed_phase("Merge all-India complete-route open dataset and train aliases"):
            ingestion_report = ingest_database(
                timetable_db,
                args.all_india_trains,
                args.all_india_stations if args.all_india_stations.is_file() else None,
                args.train_aliases if args.train_aliases.is_file() else None,
                Path("datasets/cpt_sbc_benchmark.json"),
                Path("data/trains.json") if Path("data/trains.json").is_file() else None,
                Path("data/schedules.json") if Path("data/schedules.json").is_file() else None,
                Path("data/stations.json") if Path("data/stations.json").is_file() else None,
            )
        print(
            "[all-india] merged "
            f"{ingestion_report['counts'].get('trains_added', 0):,} trains added, "
            f"{ingestion_report['counts'].get('trains_updated', 0):,} trains updated, "
            f"{ingestion_report['counts'].get('stops_added', 0):,} stops added, "
            f"{ingestion_report['counts'].get('stops_updated', 0):,} stops updated, "
            f"{ingestion_report['counts'].get('aliases_added', 0):,} aliases added; "
            f"total={ingestion_report['trains']:,} trains/{ingestion_report['stops']:,} stops."
        )
        print(
            "[all-india] CPT->SBC visible-service benchmark: "
            + json.dumps(ingestion_report["corridor_benchmark"], ensure_ascii=False, separators=(",", ":")),
            flush=True,
        )
        if ingestion_report["sqlite_quick_check"] != "ok":
            raise RuntimeError("All-India ingestion failed SQLite quick_check.")
    else:
        print("[all-india] SKIPPED by explicit --skip-all-india-ingestion.", flush=True)

    print(f"[build] Writing towers.db: {len(towers):,} cell towers")
    with timed_phase("Write towers.db with batched SQLite transactions"):
        write_towers_db(towers_db, towers)

    with timed_phase("VACUUM and gzip timetable/tower databases"):
        tt_meta = finalize_and_compress(timetable_db, out_dir / "timetable.db.gz")
        tw_meta = finalize_and_compress(towers_db, out_dir / "towers.db.gz")
    manifest_path = write_manifest(
        out_dir,
        args.version,
        args.repo_url,
        tt_meta,
        tw_meta,
        args.manifest_base_url,
        cell_towers_source,
        tower_quality_stats,
        rail_geometry_meta,
    )

    if args.copy_assets_dir:
        args.copy_assets_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(timetable_db, args.copy_assets_dir / "timetable.db")
        shutil.copy2(towers_db, args.copy_assets_dir / "towers.db")
        shutil.copy2(rail_corridor_asset, args.copy_assets_dir / "rail_corridor.bin")
        print(f"[assets] Copied uncompressed DBs and rail corridor geometry to {args.copy_assets_dir}")

    print(f"[done] timetable.db: {tt_meta['raw_bytes']:,} B raw -> {tt_meta['gz_bytes']:,} B .gz")
    print(f"[done] towers.db:    {tw_meta['raw_bytes']:,} B raw -> {tw_meta['gz_bytes']:,} B .gz")
    print(f"[done] manifest:     {manifest_path}")
    print(f"[timing] TOTAL database pipeline: {time.perf_counter() - pipeline_started:.2f}s", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
