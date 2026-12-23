#!/usr/bin/env python3
"""Download the available HOTOSM India Railways GeoJSON export(s) from HDX.

The current HDX package may expose one mixed railway GeoJSON layer rather than
separate line and station-point files. If no station-point export exists, the
DataMeet station GeoJSON is used by the real timetable build for station points.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import urllib.request
import zipfile
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlparse

API = "https://data.humdata.org/api/3/action/package_show?id=hotosm_ind_railways"
UA = "FindYourTrain-OfflineDataBuilder/1.0"


def read_json(url: str) -> dict:
    request = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(request, timeout=45) as response:
        return json.load(response)


def safe_name(resource: dict, category: str) -> str:
    raw = str(resource.get("name") or resource.get("title") or "")
    if not raw:
        raw = Path(urlparse(str(resource.get("url") or "")).path).name
    raw = re.sub(r"[^A-Za-z0-9._-]+", "_", raw).strip("._")
    if not raw:
        raw = "hotosm_ind_railways_" + category
    return raw


def digest(path: Path) -> str:
    value = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


def download(resource: dict, target: Path) -> Path:
    url = str(resource.get("url") or "")
    if not url.startswith("https://"):
        raise ValueError("HDX resource has no HTTPS download URL.")
    request = urllib.request.Request(url, headers={"User-Agent": UA})
    temporary = target.with_name(target.name + ".part")
    try:
        with urllib.request.urlopen(request, timeout=120) as response, temporary.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)
        if not temporary.exists() or temporary.stat().st_size == 0:
            raise IOError("HDX returned an empty file.")

        if zipfile.is_zipfile(temporary):
            if target.suffix.lower() != ".zip":
                target = Path(str(target) + ".zip")
            with zipfile.ZipFile(temporary) as archive:
                if not any(name.lower().endswith((".geojson", ".json", ".gpkg", ".shp")) for name in archive.namelist()):
                    raise IOError("HDX ZIP contains no supported geospatial layer.")
        else:
            if not target.name.lower().endswith((".geojson", ".json")):
                target = Path(str(target) + ".geojson")
            with temporary.open("r", encoding="utf-8-sig") as handle:
                first = handle.read(1)
            if first not in ("{", "["):
                raise IOError("HDX download is neither GeoJSON nor a ZIP archive.")
        temporary.replace(target)
        return target
    finally:
        if temporary.exists():
            temporary.unlink()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("data/hdx"))
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)

    package = read_json(API)
    if not package.get("success") or not isinstance(package.get("result"), dict):
        raise RuntimeError("HDX package metadata request failed.")
    resources = package["result"].get("resources") or []

    geojson_resources = []
    for item in resources:
        label = " ".join(
            str(item.get(key) or "")
            for key in ("name", "title", "description", "format", "url")
        ).lower()
        url = str(item.get("url") or "").lower()
        if "geojson" in label or url.endswith((".geojson", ".geojson.zip", ".json.zip")):
            geojson_resources.append((item, label))

    if not geojson_resources:
        names = [str(item.get("name") or item.get("title") or item.get("url")) for item in resources]
        raise RuntimeError("HDX package exposes no GeoJSON resource. Available resources: " + repr(names))

    line_item = next(
        (item for item, label in geojson_resources if "line" in label or "railway" in label),
        geojson_resources[0][0],
    )
    point_item = next(
        (item for item, label in geojson_resources if any(term in label for term in ("point", "station"))),
        None,
    )

    selected = [("lines", line_item)]
    if point_item is not None and point_item.get("id") != line_item.get("id"):
        selected.append(("points", point_item))
    else:
        print(
            "[hdx] NOTE: This HDX package has no separate GeoJSON point/station export. "
            "The railway GeoJSON will be ingested for linework; the real timetable build "
            "uses station point coordinates from the DataMeet stations GeoJSON."
        )

    records = []
    for category, item in selected:
        target = args.output_dir / safe_name(item, category)
        actual = download(item, target)
        record = {
            "category": category,
            "resource_id": item.get("id"),
            "resource_name": item.get("name") or item.get("title"),
            "resource_format": item.get("format"),
            "source_url": item.get("url"),
            "path": actual.name,
            "size_bytes": actual.stat().st_size,
            "sha256": digest(actual),
        }
        records.append(record)
        print("[hdx] " + category + ": " + str(actual) + " (" + format(actual.stat().st_size, ",") + " bytes)")

    manifest = {
        "dataset": "HOTOSM India Railways via Humanitarian Data Exchange",
        "dataset_id": "hotosm_ind_railways",
        "dataset_url": "https://data.humdata.org/dataset/hotosm_ind_railways",
        "license": "OpenStreetMap / HOT data via HDX, ODbL",
        "downloaded_at_utc": datetime.now(timezone.utc).isoformat(),
        "note": "A separate point/station GeoJSON is recorded only when HDX exposes one; otherwise station coordinates come from the DataMeet stations GeoJSON.",
        "resources": records,
    }
    manifest_path = args.output_dir.parent / "hdx_download_manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print("[hdx] Wrote " + str(manifest_path))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print("[hdx] ERROR: " + str(error), file=sys.stderr)
        raise SystemExit(1)
