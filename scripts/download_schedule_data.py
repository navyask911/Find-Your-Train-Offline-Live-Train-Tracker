#!/usr/bin/env python3
"""Fetch the openly licensed DataMeet Indian Railways schedule/station snapshot."""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

SOURCES = {
    "stations.json": "https://raw.githubusercontent.com/datameet/railways/master/stations.json",
    "trains.json": "https://raw.githubusercontent.com/datameet/railways/master/trains.json",
    "schedules.json": "https://raw.githubusercontent.com/datameet/railways/master/schedules.json",
}

ALL_INDIA_SOURCES = {
    "stations.json": "https://raw.githubusercontent.com/prasenjit-27/Indian-Railway-Data/main/stations.json",
    "trains.json": "https://raw.githubusercontent.com/prasenjit-27/Indian-Railway-Data/main/trains.json",
}


def fetch(url: str, target: Path) -> dict:
    target.parent.mkdir(parents=True, exist_ok=True)
    request = urllib.request.Request(url, headers={"User-Agent": "FindYourTrain-OfflineDataBuilder/1.0"})
    temp = target.with_suffix(target.suffix + ".part")
    digest = hashlib.sha256()
    try:
        last_error = None
        for attempt in range(1, 4):
            try:
                digest = hashlib.sha256()
                with urllib.request.urlopen(request, timeout=300) as response, temp.open("wb") as output:
                    while True:
                        chunk = response.read(1024 * 1024)
                        if not chunk:
                            break
                        output.write(chunk)
                        digest.update(chunk)
                last_error = None
                break
            except (urllib.error.URLError, TimeoutError, OSError) as exc:
                last_error = exc
                if temp.exists():
                    temp.unlink()
                if attempt < 3:
                    print(f"[schedules] Retry {attempt}/3 for {target.name} after {type(exc).__name__}.", file=sys.stderr)
                    time.sleep(attempt * 5)
        if last_error is not None:
            raise last_error
        if not temp.exists() or temp.stat().st_size < 2:
            raise IOError(f"Empty schedule source: {url}")
        with temp.open("r", encoding="utf-8-sig") as handle:
            first = handle.read(1)
        if first not in ("[", "{"):
            raise IOError(f"Source is not JSON: {url}")
        temp.replace(target)
    finally:
        if temp.exists():
            temp.unlink()
    return {"url": url, "path": target.name, "size_bytes": target.stat().st_size, "sha256": digest.hexdigest()}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("data"))
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    files = [fetch(url, args.output_dir / name) for name, url in SOURCES.items()]
    manifest = {
        "dataset": "DataMeet Indian Railways full community snapshot (stations, trains, schedules)",
        "source": "https://github.com/datameet/railways",
        "license": "CC0 (as declared by the source repository)",
        "note": "Community-maintained snapshot; verify timetable currency before operational use.",
        "files": files,
    }
    (args.output_dir / "schedule_source_manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )

    all_india_dir = args.output_dir / "indian-railway-data"
    all_india_files = [
        fetch(url, all_india_dir / name)
        for name, url in ALL_INDIA_SOURCES.items()
    ]
    all_india_manifest = {
        "dataset": "Indian Railway Data open nationwide train master and complete ordered routes",
        "source": "https://github.com/prasenjit-27/Indian-Railway-Data",
        "license": "MIT (as declared by the source repository)",
        "license_url": "https://github.com/prasenjit-27/Indian-Railway-Data/blob/main/LICENSE",
        "schema_url": "https://github.com/prasenjit-27/Indian-Railway-Data#data-schemas--structure",
        "note": (
            "Community-contributed snapshot, not a live railway authority feed. "
            "The importer validates route integrity and preserves a longer existing route."
        ),
        "files": all_india_files,
    }
    (all_india_dir / "source_manifest.json").write_text(
        json.dumps(all_india_manifest, indent=2) + "\n", encoding="utf-8"
    )
    for item in files:
        print(f"[schedules] Downloaded {item['path']}: {item['size_bytes']:,} bytes (sha256={item['sha256']})")
    for item in all_india_files:
        print(
            f"[all-india] Downloaded {item['path']}: "
            f"{item['size_bytes']:,} bytes (sha256={item['sha256']})"
        )
    if {item["path"] for item in files} != set(SOURCES):
        raise RuntimeError("DataMeet download incomplete: stations.json, trains.json, and schedules.json are all required.")
    if {item["path"] for item in all_india_files} != set(ALL_INDIA_SOURCES):
        raise RuntimeError("All-India open dataset download incomplete: stations.json and trains.json are required.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"[schedules] ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
