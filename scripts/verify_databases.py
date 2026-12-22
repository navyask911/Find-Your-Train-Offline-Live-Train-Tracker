#!/usr/bin/env python3
"""Verify generated compressed SQLite databases against their manifest."""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import sqlite3
import sys
import tempfile
from pathlib import Path


def digest(path: Path) -> str:
    sha = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            sha.update(chunk)
    return sha.hexdigest()


def check_database(gzip_path: Path, required_tables: set[str], require_fts: bool = False) -> tuple[int, str]:
    with tempfile.NamedTemporaryFile(suffix=".db") as temp:
        with gzip.open(gzip_path, "rb") as source, open(temp.name, "wb") as target:
            while True:
                chunk = source.read(1024 * 1024)
                if not chunk:
                    break
                target.write(chunk)
        connection = sqlite3.connect(temp.name)
        try:
            result = connection.execute("PRAGMA integrity_check").fetchone()[0]
            if result != "ok":
                raise RuntimeError(f"{gzip_path.name}: SQLite integrity_check returned {result!r}")
            tables = {
                row[0] for row in connection.execute(
                    "SELECT name FROM sqlite_master WHERE type IN ('table','view')"
                )
            }
            missing = required_tables - tables
            if missing:
                raise RuntimeError(f"{gzip_path.name}: missing tables {sorted(missing)}")
            if require_fts:
                connection.execute("SELECT rowid FROM stations_fts LIMIT 1").fetchall()
            count_table = "stations" if require_fts else "cell_towers"
            count = connection.execute(f"SELECT count(*) FROM {count_table}").fetchone()[0]
            return int(count), str(result)
        finally:
            connection.close()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-dir", type=Path, default=Path("dist/db"))
    args = parser.parse_args()
    directory = args.db_dir
    manifest_path = directory / "manifest.json"
    timetable_gz = directory / "timetable.db.gz"
    towers_gz = directory / "towers.db.gz"
    for required in (directory / "timetable.db", directory / "towers.db", manifest_path, timetable_gz, towers_gz):
        if not required.is_file() or required.stat().st_size == 0:
            raise FileNotFoundError(f"Required generated output missing or empty: {required}")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    checks = [
        ("timetable", timetable_gz, {"stations", "trains", "schedules", "coach_layouts", "platform_data", "stations_fts"}, True),
        ("towers", towers_gz, {"cell_towers"}, False),
    ]
    for label, path, tables, is_timetable in checks:
        compressed_sha = digest(path)
        manifest_sha = manifest.get(f"{label}_sha256")
        manifest_size = manifest.get(f"{label}_size_bytes")
        if manifest_sha != compressed_sha:
            raise RuntimeError(f"{label}: SHA-256 differs from manifest.")
        if int(manifest_size or -1) != path.stat().st_size:
            raise RuntimeError(f"{label}: compressed size differs from manifest.")
        row_count, integrity = check_database(path, tables, require_fts=is_timetable)
        print(f"[verify] {path.name}: {row_count:,} rows, integrity={integrity}, sha256={compressed_sha}")
        if label == "towers" and row_count <= 0:
            raise RuntimeError(
                "towers.db contains zero cell_towers rows. Provide successful OpenCelliD data, "
                "a compatible public/MLS CSV, or enough timestamped crowdsourced pings."
            )

    for key in ("timetable_version", "timetable_url", "towers_version", "towers_url"):
        if key not in manifest:
            raise RuntimeError(f"manifest.json is missing {key!r}")
    print(f"[verify] manifest OK (version {manifest['timetable_version']})")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"[verify] ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
