#!/usr/bin/env python3
"""Download line and point GeoJSON ZIP resources for HOTOSM India Railways from HDX."""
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


def resource_filename(resource: dict, category: str) -> str:
    value = str(resource.get("name") or resource.get("title") or "")
    if not value:
        value = Path(urlparse(str(resource.get("url") or "")).path).name
    value = re.sub(r"[^A-Za-z0-9._-]+", "_", value).strip("._")
    if not value:
        value = "hotosm_ind_railways_" + category
    return value


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download(resource: dict, target: Path) -> Path:
    url = str(resource.get("url") or "")
    if not url.startswith("https://"):
        raise ValueError("HDX resource has no HTTPS URL.")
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
                names = archive.namelist()
                if not any(name.lower().endswith((".geojson", ".json", ".gpkg", ".shp")) for name in names):
                    raise IOError("ZIP contains no supported geospatial layer.")
        else:
            if target.suffix.lower() == ".zip":
                target = target.with_suffix(".geojson")
            with temporary.open("r", encoding="utf-8-sig") as handle:
                first = handle.read(1)
            if first not in ("{", "["):
                raise IOError("Downloaded resource is not JSON/GeoJSON or a supported ZIP.")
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

    selected: dict[str, dict] = {}
    for item in resources:
        label = " ".join(str(item.get(key) or "") for key in ("name", "title", "description", "format", "url")).lower()
        url = str(item.get("url") or "").lower()
        if "geojson" not in label and not url.endswith((".geojson", ".geojson.zip", ".json.zip")):
            continue
        if "line" in label and "lines" not in selected:
            selected["lines"] = item
        elif any(term in label for term in ("point", "station")) and "points" not in selected:
            selected["points"] = item

    missing = {"lines", "points"} - selected.keys()
    if missing:
        candidates = [str(x.get("name") or x.get("title") or x.get("url")) for x in resources]
        raise RuntimeError("Could not locate HDX GeoJSON resource(s): " + ", ".join(sorted(missing)) + ". Available: " + repr(candidates))

    resource_records = []
    for category in ("lines", "points"):
        item = selected[category]
        target = args.output_dir / resource_filename(item, category)
        target = download(item, target)
        resource_records.append({
            "category": category,
            "resource_name": item.get("name") or item.get("title"),
            "source_url": item.get("url"),
            "path": target.name,
            "size_bytes": target.stat().st_size,
            "sha256": sha256(target),
        })
        print("[hdx] " + category + ": " + str(target) + " (" + format(target.stat().st_size, ",") + " bytes)")

    manifest = {
        "dataset": "HOTOSM India Railways via Humanitarian Data Exchange",
        "dataset_url": "https://data.humdata.org/dataset/hotosm_ind_railways",
        "license": "OpenStreetMap / HOT data via HDX, ODbL",
        "downloaded_at_utc": datetime.now(timezone.utc).isoformat(),
        "resources": resource_records,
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
