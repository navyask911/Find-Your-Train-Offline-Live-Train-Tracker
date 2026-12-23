#!/usr/bin/env python3
"""Optionally download OpenCelliD country exports for MCC 404 and 405.

Set OPENCELLID_API_TOKEN in the environment. The token is never printed or
stored in the generated database manifest.
"""
from __future__ import annotations

import argparse
import gzip
import os
import sys
import urllib.parse
import urllib.request
from pathlib import Path

BASE_URL = "https://opencellid.org/ocid/downloads"
COUNTRY_MCCS = ("404", "405")


def fetch_country_export(token: str, mcc: str, output_dir: Path) -> Path:
    params = urllib.parse.urlencode({
        "token": token,
        "type": "mcc",
        "file": f"{mcc}.csv.gz",
    })
    url = f"{BASE_URL}?{params}"
    request = urllib.request.Request(
        url,
        headers={"User-Agent": "FindYourTrain-OfflineDataBuilder/1.0"},
    )
    target = output_dir / f"{mcc}.csv.gz"
    temporary = output_dir / f"{mcc}.csv.gz.part"
    try:
        with urllib.request.urlopen(request, timeout=180) as response, temporary.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)
        if not temporary.exists() or temporary.stat().st_size == 0:
            raise IOError("empty country export")
        with gzip.open(temporary, "rt", encoding="utf-8-sig", newline="") as handle:
            header = handle.readline().strip().lower().split(",")
        required = {"mcc", "net", "area", "cell", "lon", "lat"}
        if not required.issubset(set(header)):
            raise IOError("download is not an OpenCelliD country CSV export")
        temporary.replace(target)
        print(f"[opencellid] MCC {mcc}: saved {target} ({target.stat().st_size:,} bytes)")
        return target
    finally:
        if temporary.exists():
            temporary.unlink()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("data"))
    parser.add_argument("--mcc", nargs="+", default=list(COUNTRY_MCCS), choices=COUNTRY_MCCS)
    args = parser.parse_args()
    token = os.environ.get("OPENCELLID_API_TOKEN", "").strip()
    if not token:
        raise RuntimeError("Set OPENCELLID_API_TOKEN to an OpenCelliD account API token.")
    args.output_dir.mkdir(parents=True, exist_ok=True)
    successes = 0
    failures = []
    for mcc in args.mcc:
        try:
            fetch_country_export(token, mcc, args.output_dir)
            successes += 1
        except Exception as exc:
            # A country export can be independently rate-limited. Continue with
            # the other MCC so one failure does not discard the usable country CSV.
            failures.append((mcc, type(exc).__name__))
            print(
                f"[opencellid] WARNING: MCC {mcc} download failed ({type(exc).__name__}); continuing with other sources.",
                file=sys.stderr,
            )
    if failures and successes:
        print(f"[opencellid] Downloaded {successes} country export(s); {len(failures)} failed.")
        return 0
    if failures:
        print("[opencellid] No country exports were downloaded; pipeline fallback sources may still be used.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        # Deliberately suppress URL/HTTP details because the request URL carries the API token.
        print(f"[opencellid] ERROR: export download failed ({type(exc).__name__}). Check token access and country file availability.", file=sys.stderr)
        raise SystemExit(1)
