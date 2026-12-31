#!/usr/bin/env python3
"""Download pinned CC0/MIT rail data, merge it and atomically refresh timetable.db."""
from __future__ import annotations

import argparse
import json
import os
import shutil
import sqlite3
import sys
import tempfile
from pathlib import Path

from download_schedule_data import download_all_sources
from apply_cpt_sbc_verified_patch import apply_patch
from ingest_all_india_timetable import ingest_database, run_corridor_benchmark, validate_complete_corridor_benchmark

DEFAULT_DATABASE = Path("android/app/src/main/assets/timetable.db")
DEFAULT_OUTPUT = Path("data/open-data")


def table_counts(path: Path) -> dict:
    connection = sqlite3.connect(path)
    try:
        return {
            "stations": int(connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0]),
            "trains": int(connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0]),
            "schedule_rows": int(connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0]),
            "aliases": int(connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0])
            if connection.execute(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='train_aliases'"
            ).fetchone() else 0,
        }
    finally:
        connection.close()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path, default=DEFAULT_DATABASE)
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--aliases", type=Path, default=Path("datasets/train_aliases.json"))
    parser.add_argument("--benchmark", type=Path, default=Path("datasets/cpt_sbc_benchmark.json"))
    args = parser.parse_args()

    if not args.database.is_file():
        raise FileNotFoundError(f"Existing bundled timetable not found: {args.database}")
    if not args.aliases.is_file() or not args.benchmark.is_file():
        raise FileNotFoundError("Alias provenance and the complete CPT→SBC benchmark fixture are required.")

    source_manifest = download_all_sources(args.output_dir)
    datameet = args.output_dir
    mit = args.output_dir / "indian-railway-data"
    before_asset_bytes = args.database.stat().st_size
    with tempfile.TemporaryDirectory(
        prefix="fytt-all-india-refresh-", dir=args.database.parent
    ) as work:
        staged_db = Path(work) / "timetable.db"
        shutil.copy2(args.database, staged_db)
        report = ingest_database(
            database_path=staged_db,
            train_json=mit / "trains.json",
            station_json=mit / "stations.json",
            aliases_json=args.aliases,
            benchmark_json=args.benchmark,
            datameet_trains_json=datameet / "trains.json",
            datameet_schedules_json=datameet / "schedules.json",
            datameet_stations_json=datameet / "stations.json",
        )
        patch_path = Path("scripts/data/cpt_sbc_verified_patch.json")
        patch_report = apply_patch(staged_db, patch_path)
        report["after"] = patch_report["after"]
        report["verified_patch"] = patch_report
        benchmark_connection = sqlite3.connect(str(staged_db))
        try:
            report["corridor_benchmark"] = run_corridor_benchmark(benchmark_connection, args.benchmark)
        finally:
            benchmark_connection.close()
        validate_complete_corridor_benchmark(report["corridor_benchmark"])
        benchmark_result = report["corridor_benchmark"]
        if (
            benchmark_result.get("missing_train_numbers")
            or benchmark_result.get("timing_mismatch_train_numbers")
            or len(benchmark_result.get("pass_train_numbers", [])) != 25
        ):
            raise RuntimeError(
                "CPT→SBC benchmark must be 25 PASS, 0 MISSING_IN_OPEN_DATA, 0 TIMING_MISMATCH; "
                f"observed PASS={len(benchmark_result.get('pass_train_numbers', []))}, "
                f"MISSING={benchmark_result.get('missing_train_numbers')}, "
                f"TIMING_MISMATCH={benchmark_result.get('timing_mismatch_train_numbers')}"
            )
        if report.get("sqlite_quick_check") != "ok":
            raise RuntimeError("Staged timetable.db did not pass SQLite PRAGMA quick_check.")
        # Verify the staging file is readable before the same-filesystem atomic replace.
        staged_counts = table_counts(staged_db)
        if staged_counts != report["after"]:
            raise RuntimeError(
                f"Staged timetable counts do not match importer report: {staged_counts} vs {report['after']}"
            )
        with staged_db.open("rb") as handle:
            os.fsync(handle.fileno())
        os.replace(staged_db, args.database)

    report_output = {
        "database": str(args.database),
        "source_manifest": str(args.output_dir / "pinned_open_data_manifest.json"),
        "sources": {
            key: {"repository": value["repository"], "commit": value["commit"], "license": value["license"]}
            for key, value in source_manifest.items() if isinstance(value, dict) and "repository" in value
        },
        "before": report["before"],
        "after": report["after"],
        "delta": {
            key: report["after"][key] - report["before"][key] for key in report["after"]
        },
        "timetable_db_bytes_before": before_asset_bytes,
        "timetable_db_bytes_after": args.database.stat().st_size,
        "timetable_db_bytes_delta": args.database.stat().st_size - before_asset_bytes,
        "benchmark": {
            "expected_train_numbers": report["corridor_benchmark"]["expected_train_numbers"],
            "checked_train_numbers": report["corridor_benchmark"]["train_numbers_checked"],
            "pass": report["corridor_benchmark"]["pass_train_numbers"],
            "missing_in_open_data": report["corridor_benchmark"]["missing_train_numbers"],
            "timing_mismatch": report["corridor_benchmark"]["timing_mismatch_train_numbers"],
        },
        "import_counts": report["counts"],
        "verified_patch": report.get("verified_patch"),
        "train_type_counts": report["train_type_counts"],
        "category_counts": report["category_counts"],
        "unknown_run_days": report["unknown_run_days"],
        "sqlite_quick_check": report["sqlite_quick_check"],
        "apk_aab_size_impact": (
            "Not measured: release/APK/AAB builds are intentionally not run. "
            "The bundled timetable.db byte delta is reported above."
        ),
    }
    output_path = args.output_dir / "timetable_refresh_report.json"
    output_path.write_text(json.dumps(report_output, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report_output, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"[all-india-refresh] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
