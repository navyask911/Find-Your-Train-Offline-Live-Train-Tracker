#!/usr/bin/env python3
"""Verify full DataMeet timetable and compressed SQLite databases against manifest."""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import re
import sqlite3
import sys
import tempfile
from pathlib import Path

FULL_INDIA_MINIMUMS = {
    "stations": 1000,
    "trains": 1000,
    "schedules": 10000,
}
FORBIDDEN_ROW_MARKER = re.compile(
    r"(?<![A-Za-z0-9])(?:demo|mock|seed|synthetic|sample|dummy|fake|placeholder)(?![A-Za-z0-9])",
    re.IGNORECASE,
)


def digest(path: Path) -> str:
    sha = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            sha.update(chunk)
    return sha.hexdigest()


def decompress_database(gzip_path: Path, target: Path) -> None:
    with gzip.open(gzip_path, "rb") as source, target.open("wb") as output:
        while True:
            chunk = source.read(1024 * 1024)
            if not chunk:
                break
            output.write(chunk)


def inspect_database(
    db_path: Path,
    required_tables: set[str],
    count_tables: tuple[str, ...],
) -> tuple[dict[str, int], str]:
    connection = sqlite3.connect(str(db_path))
    try:
        integrity = str(connection.execute("PRAGMA integrity_check").fetchone()[0])
        if integrity != "ok":
            raise RuntimeError(f"{db_path.name}: SQLite integrity_check returned {integrity!r}")
        existing = {
            row[0] for row in connection.execute(
                "SELECT name FROM sqlite_master WHERE type IN ('table','view')"
            )
        }
        missing = required_tables - existing
        if missing:
            raise RuntimeError(f"{db_path.name}: missing tables {sorted(missing)}")
        counts = {
            table: int(connection.execute(f"SELECT count(*) FROM {table}").fetchone()[0])
            for table in count_tables
        }
        return counts, integrity
    finally:
        connection.close()



def validate_timetable_schema_v2(db_path: Path) -> None:
    connection = sqlite3.connect(str(db_path))
    try:
        version = int(connection.execute("PRAGMA user_version").fetchone()[0])
        if version != 2:
            raise RuntimeError(f"timetable.db must be schema v2; found user_version={version}.")
        train_columns = {
            row[1] for row in connection.execute("PRAGMA table_info(trains)")
        }
        if "previous_train_no" not in train_columns:
            raise RuntimeError("trains.previous_train_no is missing.")
        alias_columns = {
            row[1] for row in connection.execute("PRAGMA table_info(train_aliases)")
        }
        required = {
            "alias_train_no", "canonical_train_no", "effective_from", "effective_to", "source_url"
        }
        if required - alias_columns:
            raise RuntimeError("train_aliases is missing columns: " + ", ".join(sorted(required - alias_columns)))
        duplicate_alias = connection.execute(
            "SELECT alias_train_no FROM train_aliases GROUP BY alias_train_no HAVING COUNT(*) > 1 LIMIT 1"
        ).fetchone()
        if duplicate_alias:
            raise RuntimeError(f"duplicate historical train alias: {duplicate_alias[0]}")
        invalid_alias = connection.execute(
            "SELECT alias_train_no FROM train_aliases WHERE alias_train_no = canonical_train_no LIMIT 1"
        ).fetchone()
        if invalid_alias:
            raise RuntimeError(f"self-referential train alias: {invalid_alias[0]}")
    finally:
        connection.close()


def validate_manifest_provenance(manifest: dict) -> None:
    provenance = manifest.get("data_provenance")
    if not isinstance(provenance, dict):
        raise RuntimeError("manifest.json is missing required data_provenance.")
    for flag in ("demo_data", "seed_data", "synthetic_data"):
        if provenance.get(flag) is not False:
            raise RuntimeError(f"manifest data_provenance.{flag} must be explicitly false.")
    for label in ("stations", "trains", "schedules", "train_number_aliases", "railway_geometry", "cell_towers"):
        source = provenance.get(label)
        if not isinstance(source, str) or not source.strip():
            raise RuntimeError(f"manifest data_provenance.{label} must identify a real source.")
        if FORBIDDEN_ROW_MARKER.search(source):
            raise RuntimeError(f"manifest source {label} contains a forbidden demo/seed marker.")
    tower_source = manifest.get("cell_towers_source")
    if not isinstance(tower_source, str) or not tower_source.strip():
        raise RuntimeError("manifest cell_towers_source is missing.")
    if FORBIDDEN_ROW_MARKER.search(tower_source):
        raise RuntimeError("manifest cell_towers_source identifies demo/seed content.")
    if tower_source != provenance["cell_towers"]:
        raise RuntimeError("manifest tower source does not match provenance metadata.")
    supported = ("kaggle", "opencellid", "public", "local", "mls", "crowdsourced")
    if not any(item in tower_source.casefold() for item in supported):
        raise RuntimeError("manifest tower source is not a recognized real data source.")


def reject_tagged_rows(db_path: Path) -> None:
    """Reject explicit demo/mock/seed/synthetic markers in application data text columns."""
    connection = sqlite3.connect(str(db_path))
    try:
        for table in ("stations", "trains", "schedules", "coach_layouts", "platform_data", "cell_towers"):
            exists = connection.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (table,)
            ).fetchone()
            if not exists:
                continue
            columns = connection.execute(f'PRAGMA table_info("{table}")').fetchall()
            text_columns = [str(row[1]) for row in columns if "TEXT" in str(row[2]).upper()]
            for column in text_columns:
                cursor = connection.execute(f'SELECT rowid, "{column}" FROM "{table}"')
                while True:
                    rows = cursor.fetchmany(2000)
                    if not rows:
                        break
                    for row_id, value in rows:
                        if value is not None and FORBIDDEN_ROW_MARKER.search(str(value)):
                            raise RuntimeError(
                                f"{db_path.name}: forbidden data marker in {table}.{column} rowid={row_id}."
                            )
    finally:
        connection.close()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-dir", type=Path, default=Path("dist/db"))
    parser.add_argument("--min-stations", type=int, default=FULL_INDIA_MINIMUMS["stations"])
    parser.add_argument("--min-trains", type=int, default=FULL_INDIA_MINIMUMS["trains"])
    parser.add_argument("--min-schedules", type=int, default=FULL_INDIA_MINIMUMS["schedules"])
    parser.add_argument("--min-cell-towers", type=int, default=1)
    args = parser.parse_args()

    directory = args.db_dir
    manifest_path = directory / "manifest.json"
    timetable_db = directory / "timetable.db"
    timetable_gz = directory / "timetable.db.gz"
    towers_db = directory / "towers.db"
    towers_gz = directory / "towers.db.gz"
    for required in (timetable_db, timetable_gz, towers_db, towers_gz, manifest_path):
        if not required.is_file() or required.stat().st_size == 0:
            raise FileNotFoundError(f"Required generated output missing or empty: {required}")

    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    validate_manifest_provenance(manifest)
    for label, compressed in (("timetable", timetable_gz), ("towers", towers_gz)):
        compressed_sha = digest(compressed)
        if manifest.get(f"{label}_sha256") != compressed_sha:
            raise RuntimeError(f"{label}: SHA-256 differs from manifest.")
        if int(manifest.get(f"{label}_size_bytes") or -1) != compressed.stat().st_size:
            raise RuntimeError(f"{label}: compressed size differs from manifest.")

    with tempfile.TemporaryDirectory(prefix="find-your-train-db-verify-") as temp_dir:
        temp = Path(temp_dir)
        timetable_check = temp / "timetable.db"
        towers_check = temp / "towers.db"
        decompress_database(timetable_gz, timetable_check)
        decompress_database(towers_gz, towers_check)

        timetable_counts, timetable_integrity = inspect_database(
            timetable_check,
            {"stations", "stations_fts", "trains", "train_aliases", "schedules", "coach_layouts", "platform_data"},
            ("stations", "stations_fts", "trains", "train_aliases", "schedules"),
        )
        validate_timetable_schema_v2(timetable_check)
        tower_counts, tower_integrity = inspect_database(
            towers_check,
            {"cell_towers"},
            ("cell_towers",),
        )
        reject_tagged_rows(timetable_check)
        reject_tagged_rows(towers_check)

    # Print explicit counts before applying scale checks, preserving the
    # actual values in the Actions log even when a threshold is missed.
    print(
        "[verify] timetable.db.gz exact row counts: "
        + ", ".join(f"{table}={count:,}" for table, count in timetable_counts.items())
    )
    print(
        "[verify] towers.db.gz exact row counts: "
        + ", ".join(f"{table}={count:,}" for table, count in tower_counts.items())
    )
    if timetable_counts["stations_fts"] != timetable_counts["stations"]:
        raise RuntimeError("stations_fts row count must equal stations row count.")
    for table, minimum in (
        ("stations", args.min_stations),
        ("trains", args.min_trains),
        ("schedules", args.min_schedules),
    ):
        actual = timetable_counts[table]
        if actual < minimum:
            raise RuntimeError(
                f"DataMeet timetable is not full-network scale: {table}={actual:,}, required >= {minimum:,}."
            )
    if tower_counts["cell_towers"] < args.min_cell_towers:
        raise RuntimeError(
            f"towers.db has {tower_counts['cell_towers']:,} cell_towers rows; required >= {args.min_cell_towers:,}."
        )

    expected_counts = manifest.get("row_counts", {})
    for table, actual in {**timetable_counts, **tower_counts}.items():
        if table in expected_counts and int(expected_counts[table]) != actual:
            raise RuntimeError(
                f"manifest row_counts.{table}={expected_counts[table]} does not match actual {actual}."
            )

    for key in ("timetable_version", "timetable_url", "towers_version", "towers_url"):
        if key not in manifest:
            raise RuntimeError(f"manifest.json is missing {key!r}")
    print(f"[verify] SQLite integrity: timetable={timetable_integrity}, towers={tower_integrity}")
    print(f"[verify] manifest OK (version {manifest['timetable_version']})")
    print("[verify] FULL INDIA SCALE CHECK PASSED.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"[verify] ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
