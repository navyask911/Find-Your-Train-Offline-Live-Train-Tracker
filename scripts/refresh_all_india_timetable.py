#!/usr/bin/env python3
"""Refresh the bundled all-India timetable from the MIT community snapshot.

The current timetable is copied to a staging database. The importer updates that copy;
it replaces the bundled database only after SQLite integrity and all 25 corridor checks
pass. No app user data or network service is involved.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import sys
import tempfile
import urllib.request
from pathlib import Path

from ingest_all_india_timetable import ingest_database, validate_complete_corridor_benchmark

SOURCE_ROOT = "https://raw.githubusercontent.com/prasenjit-27/Indian-Railway-Data/main"
TRAINS_URL = f"{SOURCE_ROOT}/trains.json"
STATIONS_URL = f"{SOURCE_ROOT}/stations.json"
DEFAULT_DATABASE = Path("android/app/src/main/assets/timetable.db")
DEFAULT_OUTPUT = Path("data/indian-railway-data")


def download(url: str, destination: Path, expected_sha256: str | None = None) -> dict:
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(destination.suffix + ".part")
    digest = hashlib.sha256()
    size = 0
    request = urllib.request.Request(
        url,
        headers={"User-Agent": "FindYourTrain-AllIndiaTimetableRefresh/1.0"},
    )
    try:
        with urllib.request.urlopen(request, timeout=300) as response, temporary.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)
                digest.update(chunk)
                size += len(chunk)
        if size < 2:
            raise IOError(f"Downloaded source is empty: {url}")
        actual = digest.hexdigest()
        if expected_sha256 and actual.lower() != expected_sha256.lower():
            raise ValueError(
                f"SHA-256 mismatch for {destination.name}: expected {expected_sha256}, got {actual}"
            )
        verified = hashlib.sha256(temporary.read_bytes()).hexdigest()
        if verified != actual:
            raise IOError(f"Staged SHA-256 verification failed for {destination.name}.")
        temporary.replace(destination)
        return {"url": url, "path": destination.name, "size_bytes": size, "sha256": actual,
                "expected_sha256_supplied": bool(expected_sha256)}
    finally:
        if temporary.exists():
            temporary.unlink()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path, default=DEFAULT_DATABASE)
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--aliases", type=Path, default=Path("datasets/train_aliases.json"))
    parser.add_argument("--benchmark", type=Path, default=Path("datasets/cpt_sbc_benchmark.json"))
    parser.add_argument(
        "--expected-trains-sha256",
        default=os.environ.get("FYTT_TRAINS_SHA256", "").strip(),
        help="Optional independently pinned SHA-256 for trains.json (or FYTT_TRAINS_SHA256).",
    )
    args = parser.parse_args()
    if not args.database.is_file():
        raise FileNotFoundError(f"Existing bundled timetable not found: {args.database}")
    expected = args.expected_trains_sha256 or None
    if expected and (len(expected) != 64 or any(ch not in "0123456789abcdefABCDEF" for ch in expected)):
        raise ValueError("--expected-trains-sha256 must contain exactly 64 hexadecimal characters.")

    args.output_dir.mkdir(parents=True, exist_ok=True)
    train_meta = download(TRAINS_URL, args.output_dir / "trains.json", expected)
    station_meta = download(STATIONS_URL, args.output_dir / "stations.json")
    manifest = {
        "source": "https://github.com/prasenjit-27/Indian-Railway-Data",
        "license": "MIT (as declared by source repository)",
        "trains": train_meta,
        "stations": station_meta,
        "checksum_note": (
            "SHA-256 is computed during download and independently re-read from the staged file. "
            "Provide --expected-trains-sha256 to pin a reviewed snapshot digest."
        ),
    }
    (args.output_dir / "refresh_source_manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )

    # Place staging beside the asset so os.replace remains an atomic same-filesystem operation.
    with tempfile.TemporaryDirectory(prefix="fytt-all-india-refresh-", dir=args.database.parent) as work:
        staged_db = Path(work) / "timetable.db"
        shutil.copy2(args.database, staged_db)
        report = ingest_database(
            staged_db,
            args.output_dir / "trains.json",
            args.output_dir / "stations.json",
            args.aliases,
            args.benchmark,
        )
        validate_complete_corridor_benchmark(report["corridor_benchmark"])
        if report.get("sqlite_quick_check") != "ok":
            raise RuntimeError("Staged timetable.db did not pass SQLite PRAGMA quick_check.")
        with staged_db.open("rb") as handle:
            os.fsync(handle.fileno())
        os.replace(staged_db, args.database)

    print(json.dumps({
        "database": str(args.database),
        "source_manifest": str(args.output_dir / "refresh_source_manifest.json"),
        "stations": report["stations"],
        "trains": report["trains"],
        "stops": report["stops"],
        "aliases": report["aliases"],
        "benchmark_services": report["corridor_benchmark"]["visible_services_checked"],
        "sqlite_quick_check": report["sqlite_quick_check"],
        "trains_sha256": train_meta["sha256"],
    }, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"[all-india-refresh] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
