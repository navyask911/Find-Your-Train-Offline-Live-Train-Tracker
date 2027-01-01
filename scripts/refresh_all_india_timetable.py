#!/usr/bin/env python3
"""Download pinned CC0/MIT rail data, merge it, apply verified patches and atomically refresh timetable.db."""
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
from apply_cpt_sbc_verified_patch import apply_patch as apply_cpt_sbc_patch
from apply_pass_batch_120_patch import (
    apply_patch as apply_pass_batch_120_patch,
    audit_full_route_coverage,
    audit_numbers as audit_core_schedules,
)
from apply_pass_batch_80_patch import (
    apply_patch as apply_pass_batch_80_patch,
    audit_second_range as audit_second_250_batch,
)
from apply_pass_batch_53201_55668_patch import (
    apply_patch as apply_pass_batch_53201_55668_patch,
    audit_train_numbers as audit_range_750,
)
from apply_pass_batch_manual_99_patch import apply_patch as apply_pass_batch_manual_99_patch
from apply_etrain_memu_batch_64251_64566_patch import apply_patch as apply_etrain_memu_batch_64251_64566_patch
from ingest_all_india_timetable import ingest_database, run_corridor_benchmark, validate_complete_corridor_benchmark

DEFAULT_DATABASE = Path("android/app/src/main/assets/timetable.db")
DEFAULT_OUTPUT = Path("data/open-data")
DEFAULT_PASSENGER_AUDIT = Path("datasets/passenger_memu_special_250.json")
DEFAULT_SECOND_PASSENGER_AUDIT = Path("datasets/passenger_memu_special_second_250.json")
DEFAULT_RANGE_750_AUDIT = Path("datasets/passenger_memu_special_53201_55668_750.json")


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


def database_metrics(path: Path) -> dict[str, int]:
    connection = sqlite3.connect(path)
    try:
        return {
            "stations": int(connection.execute("SELECT COUNT(*) FROM stations").fetchone()[0]),
            "trains": int(connection.execute("SELECT COUNT(*) FROM trains").fetchone()[0]),
            "core_schedule_rows": int(connection.execute("SELECT COUNT(*) FROM schedules").fetchone()[0]),
            "aliases": int(connection.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0]),
            "supplemental_stop_details": int(connection.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0]),
        }
    finally:
        connection.close()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", type=Path, default=DEFAULT_DATABASE)
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--aliases", type=Path, default=Path("datasets/train_aliases.json"))
    parser.add_argument("--benchmark", type=Path, default=Path("datasets/cpt_sbc_benchmark.json"))
    parser.add_argument("--passenger-audit", type=Path, default=DEFAULT_PASSENGER_AUDIT)
    parser.add_argument("--second-passenger-audit", type=Path, default=DEFAULT_SECOND_PASSENGER_AUDIT)
    parser.add_argument("--range-750-audit", type=Path, default=DEFAULT_RANGE_750_AUDIT)
    args = parser.parse_args()

    if not args.database.is_file():
        raise FileNotFoundError(f"Existing bundled timetable not found: {args.database}")
    if (
        not args.aliases.is_file()
        or not args.benchmark.is_file()
        or not args.passenger_audit.is_file()
        or not args.second_passenger_audit.is_file()
        or not args.range_750_audit.is_file()
    ):
        raise FileNotFoundError(
            "Alias provenance, CPT-SBC benchmark and all passenger audit fixtures are required."
        )

    passenger_fixture = json.loads(args.passenger_audit.read_text(encoding="utf-8"))
    passenger_numbers = passenger_fixture.get("train_numbers")
    if not isinstance(passenger_numbers, list) or len(passenger_numbers) != 250:
        raise ValueError("First passenger/MEMU/special audit must contain exactly 250 train number strings")
    second_fixture = json.loads(args.second_passenger_audit.read_text(encoding="utf-8"))
    second_numbers = second_fixture.get("train_numbers")
    if (
        second_fixture.get("count") != 250
        or not isinstance(second_numbers, list)
        or len(second_numbers) != 250
        or len(set(second_numbers)) != 250
        or any(not isinstance(number, str) or len(number) != 5 or not number.isdigit() for number in second_numbers)
        or any(not 51881 <= int(number) <= 53184 for number in second_numbers)
    ):
        raise ValueError("Second passenger audit must contain 250 unique five-digit numbers in 51881-53184")

    range_fixture = json.loads(args.range_750_audit.read_text(encoding="utf-8"))
    range_numbers = range_fixture.get("train_numbers")
    if (
        range_fixture.get("count") != 750
        or range_fixture.get("input_entry_count") != 751
        or range_fixture.get("duplicate_train_numbers") != {"54005": 2}
        or not isinstance(range_numbers, list)
        or len(range_numbers) != 750
        or len(set(range_numbers)) != 750
        or any(not isinstance(number, str) or len(number) != 5 or not number.isdigit() for number in range_numbers)
    ):
        raise ValueError("The 53201-55668 audit fixture must contain 750 unique five-digit values from 751 supplied entries")

    source_manifest = download_all_sources(args.output_dir)
    datameet = args.output_dir
    mit = args.output_dir / "indian-railway-data"
    before_asset_bytes = args.database.stat().st_size
    before_database_metrics = database_metrics(args.database)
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
        cpt_patch_report = apply_cpt_sbc_patch(staged_db)
        report["after"] = cpt_patch_report["after"]
        report["verified_patch"] = cpt_patch_report

        pass_batch_report = apply_pass_batch_120_patch(staged_db)
        report["after"] = pass_batch_report["after"]
        report["pass_batch_120_patch"] = pass_batch_report

        pass_batch_80_report = apply_pass_batch_80_patch(staged_db)
        report["after"] = pass_batch_80_report["after"]
        report["pass_batch_80_patch"] = pass_batch_80_report
        report["sqlite_quick_check"] = pass_batch_80_report["sqlite_quick_check"]

        range_patch_report = apply_pass_batch_53201_55668_patch(staged_db)
        report["pass_batch_53201_55668_patch"] = range_patch_report
        report["after"] = table_counts(staged_db)
        report["sqlite_quick_check"] = range_patch_report["sqlite_quick_check"]

        manual_99_patch_report = apply_pass_batch_manual_99_patch(staged_db)
        report["pass_batch_manual_99_patch"] = manual_99_patch_report
        report["after"] = manual_99_patch_report["after"]
        report["sqlite_quick_check"] = manual_99_patch_report["sqlite_quick_check"]

        etrain_memu_patch_report = apply_etrain_memu_batch_64251_64566_patch(staged_db)
        report["etrain_memu_batch_64251_64566_patch"] = etrain_memu_patch_report
        report["after"] = table_counts(staged_db)
        report["sqlite_quick_check"] = etrain_memu_patch_report["sqlite_quick_check"]

        range_750_audit = audit_range_750(staged_db, range_numbers)
        expected_range_counts = {
            "PRESENT_WITH_STOPS": 750,
            "PRESENT_SUPPLEMENTAL_ONLY": 0,
            "PRESENT_VIA_ALIAS": 0,
            "PRESENT_EMPTY": 0,
            "MISSING": 0,
        }
        if range_750_audit["counts"] != expected_range_counts:
            raise RuntimeError(
                "The final 750-number audit did not match the expected verified/unresolved partition: "
                f"{range_750_audit['counts']}"
            )
        if set(range_750_audit["categories"]["MISSING"]) != set(range_patch_report["unresolved_train_numbers"]):
            raise RuntimeError("Patch missing_train_numbers does not exactly match unresolved numbers in the 750-number audit")
        report["range_750_audit"] = range_750_audit

        second_250_audit = audit_second_250_batch(staged_db, second_numbers)
        report["second_250_audit"] = second_250_audit

        core_audit = audit_core_schedules(staged_db, passenger_numbers)
        full_route_audit = audit_full_route_coverage(staged_db, passenger_numbers)
        report["passenger_audit"] = {
            "strict_core_schedules": core_audit,
            "complete_route_details": full_route_audit,
        }
        if full_route_audit["counts"].get("MISSING") != 0 or full_route_audit["counts"].get("PRESENT_EMPTY") != 0:
            raise RuntimeError(
                "250-train complete-route audit must have no missing/empty route records; "
                f"observed {full_route_audit['counts']}"
            )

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
        after_database_metrics = database_metrics(staged_db)
        staged_counts = table_counts(staged_db)
        if staged_counts != report["after"]:
            raise RuntimeError(
                f"Staged timetable counts do not match importer report: {staged_counts} vs {report['after']}"
            )
        with staged_db.open("rb") as handle:
            os.fsync(handle.fileno())
        os.replace(staged_db, args.database)

    strict_audit = report["passenger_audit"]["strict_core_schedules"]
    complete_audit = report["passenger_audit"]["complete_route_details"]
    report_output = {
        "database": str(args.database),
        "source_manifest": str(args.output_dir / "pinned_open_data_manifest.json"),
        "sources": {
            key: {"repository": value["repository"], "commit": value["commit"], "license": value["license"]}
            for key, value in source_manifest.items() if isinstance(value, dict) and "repository" in value
        },
        "before": before_database_metrics,
        "after": after_database_metrics,
        "delta": {
            key: after_database_metrics[key] - before_database_metrics[key]
            for key in after_database_metrics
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
        "verified_patch": report.get("verified_patch"),
        "pass_batch_120_patch": report.get("pass_batch_120_patch"),
        "pass_batch_80_patch": report.get("pass_batch_80_patch"),
        "pass_batch_53201_55668_patch": report.get("pass_batch_53201_55668_patch"),
        "pass_batch_manual_99_patch": report.get("pass_batch_manual_99_patch"),
        "etrain_memu_batch_64251_64566_patch": report.get("etrain_memu_batch_64251_64566_patch"),
        "passenger_audit": {
            "number_count": len(passenger_numbers),
            "strict_core_schedule_counts": strict_audit["counts"],
            "strict_core_schedule_present_empty": strict_audit["categories"]["PRESENT_EMPTY"],
            "complete_route_detail_counts": complete_audit["counts"],
            "complete_route_detail_numbers": complete_audit["categories"],
        },
        "range_750_audit": {
            "number_count": range_750_audit["number_count"],
            "counts": range_750_audit["counts"],
            "missing_train_numbers": range_750_audit["categories"]["MISSING"],
            "present_empty_train_numbers": range_750_audit["categories"]["PRESENT_EMPTY"],
        },
        "second_250_audit": {
            "range": second_250_audit["range"],
            "number_count": second_250_audit["number_count"],
            "counts": second_250_audit["counts"],
            "categories": second_250_audit["categories"],
        },
        "unmapped_station_codes_preserved_supplemental_only": sorted(
            set(report.get("pass_batch_120_patch", {}).get("unmapped_station_codes", []))
            | set(report.get("pass_batch_80_patch", {}).get("unmapped_station_codes", []))
            | set(report.get("pass_batch_53201_55668_patch", {}).get("unmapped_station_codes", []))
            | set(report.get("pass_batch_manual_99_patch", {}).get("unmapped_station_codes", []))
            | set(report.get("etrain_memu_batch_64251_64566_patch", {}).get("unmapped_station_codes", []))
        ),
        "import_counts": report["counts"],
        "train_type_counts": report["train_type_counts"],
        "category_counts": report["category_counts"],
        "unknown_run_days": report["unknown_run_days"],
        "sqlite_quick_check": report["sqlite_quick_check"],
        "apk_aab_size_impact": (
            "Not measured: APK/AAB and release builds are intentionally not run. "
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
