#!/usr/bin/env python3
"""Download and stage the India MCC 404/405 tower CSVs from Kaggle via kagglehub."""
from __future__ import annotations

import argparse
import csv
import gzip
import re
import shutil
import sys
from pathlib import Path

DATASET_HANDLE = "sachinxshrivastav/mobile-network-coverage-india"
MCC_FILENAME = re.compile(r"^(?:mcc[-_ ]?)?(404|405)$", re.IGNORECASE)

ALIASES = {
    "mcc": {"mcc", "mobile_country_code"},
    "mnc": {"net", "mnc", "mobile_network_code"},
    "lac": {"area", "lac", "tac", "location_area_code"},
    "cid": {"cell", "cid", "cellid", "cell_id"},
    "lon": {"lon", "long", "longitude", "lng"},
    "lat": {"lat", "latitude"},
}


def _csv_path_parts(path: Path) -> tuple[str, str] | None:
    name = path.name
    suffix = ".csv.gz" if name.lower().endswith(".csv.gz") else ".csv" if name.lower().endswith(".csv") else ""
    if not suffix:
        return None
    return name[: -len(suffix)], suffix


def _read_header(path: Path) -> list[str]:
    opener = gzip.open if path.name.lower().endswith(".gz") else open
    with opener(path, "rt", encoding="utf-8-sig", newline="") as handle:
        return [value.strip().lstrip("\ufeff").lower() for value in next(csv.reader(handle), [])]


def _validate_file(path: Path, expected_mcc: str) -> None:
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Kaggle MCC {expected_mcc} file is missing or empty: {path}")
    fields = set(_read_header(path))
    missing = [
        label for label, aliases in ALIASES.items()
        if not fields.intersection(aliases)
    ]
    if missing:
        raise ValueError(
            f"{path.name} is missing columns required by the offline tower schema: {', '.join(missing)}. "
            "Expected MCC/MNC/LAC/CID/longitude/latitude."
        )


def _find_mcc_files(dataset_root: Path) -> dict[str, Path]:
    matches: dict[str, list[Path]] = {"404": [], "405": []}
    for path in dataset_root.rglob("*"):
        if not path.is_file():
            continue
        parts = _csv_path_parts(path)
        if not parts:
            continue
        stem, _ = parts
        match = MCC_FILENAME.fullmatch(stem.strip())
        if match:
            matches[match.group(1)].append(path)

    found: dict[str, Path] = {}
    for mcc, paths in matches.items():
        if not paths:
            raise FileNotFoundError(
                f"Kaggle dataset {DATASET_HANDLE} did not contain the expected {mcc}.csv file."
            )
        if len(paths) > 1:
            raise RuntimeError(
                f"Kaggle dataset contains multiple candidate files for MCC {mcc}: "
                + ", ".join(str(path.relative_to(dataset_root)) for path in paths)
            )
        found[mcc] = paths[0]
    return found


def _find_auxiliary_file(dataset_root: Path, expected_stem: str) -> Path | None:
    expected = re.sub(r"[^a-z0-9]+", "", expected_stem.lower())
    matches = []
    for path in dataset_root.rglob("*"):
        if not path.is_file() or path.suffix.lower() != ".csv" and expected != "statesindia":
            continue
        stem = path.stem
        normalized = re.sub(r"[^a-z0-9]+", "", stem.lower())
        if normalized == expected:
            matches.append(path)
    if len(matches) > 1:
        raise RuntimeError(
            f"Dataset contains multiple {expected_stem} files: "
            + ", ".join(str(path.relative_to(dataset_root)) for path in matches)
        )
    return matches[0] if matches else None


def _stage_auxiliary_files(dataset_root: Path, output_dir: Path) -> None:
    mapping_source = _find_auxiliary_file(dataset_root, "MCC-MNC India")
    if mapping_source is None:
        print("[kaggle] WARNING: MCC-MNC India.csv is absent; circle-aware percentile filtering will be skipped.")
    else:
        header = set(_read_header(mapping_source))
        required = {"mcc", "mnc", "operator", "circle"}
        if not required.issubset(header):
            raise ValueError(
                f"{mapping_source.name} has an unsupported schema; expected mcc,mnc,operator,circle."
            )
        target = output_dir / "MCC-MNC India.csv"
        shutil.copy2(mapping_source, target)
        print(f"[kaggle] Staged MCC/MNC operator/circle lookup: {target}")

    geojson_source = _find_auxiliary_file(dataset_root, "states_india")
    # A state GeoJSON is retained for optional auditing; the offline DB builder
    # uses bounded coordinates and the HDX railway geometry for its snap test.
    if geojson_source is not None:
        target = output_dir / "states_india.geojson"
        shutil.copy2(geojson_source, target)
        print(f"[kaggle] Staged optional India states geometry: {target}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("data"))
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)

    try:
        import kagglehub
    except ImportError as exc:
        raise RuntimeError("kagglehub is not installed; install it with pip before running this script.") from exc

    print(f"[kaggle] Downloading latest dataset version: {DATASET_HANDLE}")
    dataset_path = Path(kagglehub.dataset_download(DATASET_HANDLE))
    print(f"[kaggle] Dataset downloaded to: {dataset_path}")
    if not dataset_path.is_dir():
        raise FileNotFoundError(f"kagglehub returned a non-directory dataset path: {dataset_path}")

    source_files = _find_mcc_files(dataset_path)
    copied = []
    for mcc, source in source_files.items():
        _validate_file(source, mcc)
        _, suffix = _csv_path_parts(source)
        target = args.output_dir / f"kaggle_{mcc}{suffix}"
        shutil.copy2(source, target)
        _validate_file(target, mcc)
        copied.append(target)
        print(f"[kaggle] MCC {mcc}: staged {target} ({target.stat().st_size:,} bytes)")

    if len(copied) != 2:
        raise RuntimeError("Kaggle tower data staging was incomplete; both MCC 404 and MCC 405 are required.")
    _stage_auxiliary_files(dataset_path, args.output_dir)
    print("[kaggle] Both India MCC tower files are ready for the database builder.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"[kaggle] WARNING: could not stage the India tower dataset ({type(exc).__name__}: {exc})", file=sys.stderr)
        raise SystemExit(1)
