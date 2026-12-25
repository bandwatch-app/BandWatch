#!/usr/bin/env python3
"""Stop the weekly job from publishing FCC county data that looks incomplete.

Usage: check_fcc_output.py COUNTIES_DIR [--previous META_JSON]
"""
import argparse
import json
import sys
from pathlib import Path

MIN_STATES = 50
MIN_COUNTIES = 3100
# Share of all counties in which each national carrier must hold something.
MIN_CARRIER_COVERAGE = {"verizon": 0.8, "att": 0.8, "tmobile": 0.8}
# How far each total may fall below the data that is already published.
MAX_DROP = {"counties": 0.02, "states": 0.02, "licensesMapped": 0.20}


def check(out_dir, previous=None):
    problems = []
    meta = json.loads((out_dir / "meta.json").read_text(encoding="utf-8"))
    counties = {}
    states = 0
    for path in sorted(out_dir.glob("[0-9][0-9].json")):
        states += 1
        counties.update(json.loads(path.read_text(encoding="utf-8"))["counties"])

    if states < MIN_STATES:
        problems.append(f"only {states} state files (need {MIN_STATES})")
    if len(counties) < MIN_COUNTIES:
        problems.append(f"only {len(counties)} counties (need {MIN_COUNTIES})")
    if (states, len(counties)) != (meta["states"], meta["counties"]):
        problems.append("meta.json does not match the state files")

    for carrier, minimum in MIN_CARRIER_COVERAGE.items():
        held = sum(1 for c in counties.values() if c["c"].get(carrier, {}).get("bands"))
        share = held / len(counties) if counties else 0
        print(f"{carrier}: {held} counties ({share:.0%})")
        if share < minimum:
            problems.append(f"{carrier} is in only {share:.0%} of counties (need {minimum:.0%})")

    if previous:
        for key, limit in MAX_DROP.items():
            if meta[key] < previous[key] * (1 - limit):
                problems.append(f"{key} fell from {previous[key]} to {meta[key]}")
    return problems


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("counties_dir", type=Path)
    parser.add_argument("--previous", type=Path)
    args = parser.parse_args()
    previous = json.loads(args.previous.read_text(encoding="utf-8")) if args.previous else None
    problems = check(args.counties_dir, previous)
    for problem in problems:
        print(f"ERROR: {problem}", file=sys.stderr)
    print("FCC data check failed." if problems else "FCC data check passed.")
    return 1 if problems else 0


if __name__ == "__main__":
    raise SystemExit(main())
