#!/usr/bin/env python3
"""Fetch the openly licensed DataMeet Indian Railways schedule/station snapshot."""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import urllib.request
from pathlib import Path

SOURCES = {
    "schedules.json": "https://raw.githubusercontent.com/datameet/railways/master/schedules.json",
    "stations.json": "https://raw.githubusercontent.com/datameet/railways/master/stations.json",
}


def fetch(url: str, target: Path) -> dict:
    request = urllib.request.Request(url, headers={"User-Agent": "FindYourTrain-OfflineDataBuilder/1.0"})
    temp = target.with_suffix(target.suffix + ".part")
    digest = hashlib.sha256()
    try:
        with urllib.request.urlopen(request, timeout=120) as response, temp.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)
                digest.update(chunk)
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
        "dataset": "DataMeet Indian Railways community dataset",
        "source": "https://github.com/datameet/railways",
        "license": "CC0 (as declared by the source repository)",
        "note": "Community-maintained snapshot; verify timetable currency before operational use.",
        "files": files,
    }
    (args.output_dir / "schedule_source_manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    for item in files:
        print(f"[schedules] {item['path']}: {item['size_bytes']:,} bytes")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"[schedules] ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
