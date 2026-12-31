#!/usr/bin/env python3
"""Download pinned, permissively licensed Indian Railways schedule snapshots.

Every file is fetched from an immutable Git commit and verified against its expected
GitHub Git-blob SHA-1 and byte size before it is promoted into the data directory.
The actual SHA-256 is also recorded in the machine-readable source manifest.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

DATAMEET_REPO = "datameet/railways"
DATAMEET_COMMIT = "e0c538a1e41ae5eace454d2818902e1065608e16"
DATAMEET_LICENSE = "CC0"
DATAMEET_LICENSE_REFERENCE = (
    "https://github.com/datameet/railways/blob/"
    + DATAMEET_COMMIT + "/README.md"
)
DATAMEET_FILES = {
    "stations.json": {"blob_sha": "1745fc7b227bd45ae548dfa5668c95758ac37a4a", "size": 1864683},
    "trains.json": {"blob_sha": "bdf4ab2a28bf237c0901f576aaba6a2d1066a726", "size": 14768598},
    "schedules.json": {"blob_sha": "860ed13c8ebbf08a1874b26fcfeb3757087fc794", "size": 82174280},
    "README.md": {"blob_sha": "9031db6a21774b1ec4240074277c7a9cecfbb4c9", "size": 2209},
}

MIT_REPO = "prasenjit-27/Indian-Railway-Data"
MIT_COMMIT = "1dc0ddbc6a06b09ef69d4825ff3127c1f29640fa"
MIT_LICENSE = "MIT"
MIT_LICENSE_REFERENCE = (
    "https://github.com/prasenjit-27/Indian-Railway-Data/blob/"
    + MIT_COMMIT + "/LICENSE"
)
MIT_FILES = {
    "stations.json": {"blob_sha": "b6e2610e6734cc35f5d28a27f3d3798d76161d85", "size": 1910928},
    "trains.json": {"blob_sha": "626c697618b3d47f6ea4d0cbc1b3877c5bcf38ad", "size": 96667263},
    "LICENSE": {"blob_sha": "9a8fccb46967b0f8e9da73e57f52589ce34100b3", "size": 1089},
}


def git_blob_sha1(path: Path) -> str:
    size = path.stat().st_size
    digest = hashlib.sha1()
    digest.update(f"blob {size}\0".encode("ascii"))
    with path.open("rb") as handle:
        while True:
            chunk = handle.read(1024 * 1024)
            if not chunk:
                break
            digest.update(chunk)
    return digest.hexdigest()


def fetch_pinned(repo: str, commit: str, name: str, target: Path, spec: dict) -> dict:
    target.parent.mkdir(parents=True, exist_ok=True)
    url = f"https://raw.githubusercontent.com/{repo}/{commit}/{name}"
    request = urllib.request.Request(
        url, headers={"User-Agent": "FindYourTrain-Pinned-OpenData-Builder/1.0"}
    )
    temporary = target.with_suffix(target.suffix + ".part")
    last_error = None
    try:
        for attempt in range(1, 4):
            digest = hashlib.sha256()
            try:
                with urllib.request.urlopen(request, timeout=300) as response, temporary.open("wb") as output:
                    while True:
                        chunk = response.read(1024 * 1024)
                        if not chunk:
                            break
                        output.write(chunk)
                        digest.update(chunk)
                last_error = None
                break
            except (urllib.error.URLError, TimeoutError, OSError) as error:
                last_error = error
                if temporary.exists():
                    temporary.unlink()
                if attempt < 3:
                    print(
                        f"[open-data] Retry {attempt}/3 for {repo}/{name}: {type(error).__name__}",
                        file=sys.stderr,
                    )
                    time.sleep(attempt * 5)
        if last_error is not None:
            raise last_error
        actual_size = temporary.stat().st_size
        if actual_size != int(spec["size"]):
            raise IOError(
                f"{repo}/{name}: byte size mismatch, expected {spec['size']}, got {actual_size}"
            )
        blob_sha = git_blob_sha1(temporary)
        if blob_sha != spec["blob_sha"]:
            raise ValueError(
                f"{repo}/{name}: Git blob SHA-1 mismatch, expected {spec['blob_sha']}, got {blob_sha}"
            )
        sha256 = digest.hexdigest()
        if target.name.endswith(".json"):
            with temporary.open("r", encoding="utf-8-sig") as handle:
                first = handle.read(1)
            if first not in ("[", "{"):
                raise ValueError(f"{repo}/{name}: downloaded content is not JSON")
        temporary.replace(target)
        return {
            "repository": repo,
            "commit": commit,
            "path": name,
            "url": url,
            "license": DATAMEET_LICENSE if repo == DATAMEET_REPO else MIT_LICENSE,
            "size_bytes": actual_size,
            "git_blob_sha1": blob_sha,
            "sha256": sha256,
        }
    finally:
        if temporary.exists():
            temporary.unlink()


def download_all_sources(output_dir: Path) -> dict:
    datameet_dir = output_dir
    mit_dir = output_dir / "indian-railway-data"
    datameet_files = [
        fetch_pinned(DATAMEET_REPO, DATAMEET_COMMIT, name, datameet_dir / name, spec)
        for name, spec in DATAMEET_FILES.items()
    ]
    mit_files = [
        fetch_pinned(MIT_REPO, MIT_COMMIT, name, mit_dir / name, spec)
        for name, spec in MIT_FILES.items()
    ]
    readme = (datameet_dir / "README.md").read_text(encoding="utf-8")
    license_text = (mit_dir / "LICENSE").read_text(encoding="utf-8")
    if "CC0" not in readme:
        raise ValueError("Pinned DataMeet README no longer declares CC0.")
    if "MIT License" not in license_text:
        raise ValueError("Pinned Indian-Railway-Data LICENSE does not contain MIT License text.")

    manifest = {
        "policy": "Only pinned CC0 and MIT datasets; no crawling or HTML scraping.",
        "datameet": {
            "repository": DATAMEET_REPO,
            "commit": DATAMEET_COMMIT,
            "license": DATAMEET_LICENSE,
            "license_reference": DATAMEET_LICENSE_REFERENCE,
            "files": datameet_files,
        },
        "indian_railway_data": {
            "repository": MIT_REPO,
            "commit": MIT_COMMIT,
            "license": MIT_LICENSE,
            "license_reference": MIT_LICENSE_REFERENCE,
            "files": mit_files,
        },
    }
    (output_dir / "pinned_open_data_manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    datameet_manifest = {
        "dataset": "DataMeet Indian Railways stations, train master and stop schedules",
        "source": "https://github.com/datameet/railways",
        "commit": DATAMEET_COMMIT,
        "license": DATAMEET_LICENSE,
        "license_url": DATAMEET_LICENSE_REFERENCE,
        "files": datameet_files,
    }
    (output_dir / "schedule_source_manifest.json").write_text(
        json.dumps(datameet_manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    mit_manifest = {
        "dataset": "Indian Railway Data nationwide train master and complete ordered routes",
        "source": "https://github.com/prasenjit-27/Indian-Railway-Data",
        "commit": MIT_COMMIT,
        "license": MIT_LICENSE,
        "license_url": MIT_LICENSE_REFERENCE,
        "files": mit_files,
    }
    (mit_dir / "source_manifest.json").write_text(
        json.dumps(mit_manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("data"))
    args = parser.parse_args()
    manifest = download_all_sources(args.output_dir)
    for dataset in ("datameet", "indian_railway_data"):
        group = manifest[dataset]
        print(
            f"[open-data] {group['repository']}@{group['commit']} "
            f"({group['license']}): {len(group['files'])} pinned files"
        )
        for item in group["files"]:
            print(
                f"  {item['path']}: {item['size_bytes']:,} bytes; "
                f"git-blob={item['git_blob_sha1']}; sha256={item['sha256']}"
            )
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"[open-data] ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
