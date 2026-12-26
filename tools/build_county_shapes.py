#!/usr/bin/env python3
"""
Builds the county outlines behind the County Spectrum map, one file per state or territory.

Input is counties-10m.json from the us-atlas npm package (US Census Bureau outlines, 2017 edition):
    curl -sL https://registry.npmjs.org/us-atlas/-/us-atlas-3.0.1.tgz | tar xz package/counties-10m.json
    python3 tools/build_county_shapes.py package/counties-10m.json app/src/main/assets/county_shapes

Each line is a county FIPS code, a tab, and its rings separated by "|". A ring lists longitude and latitude
in 1/10,000 degree: the first point as is, then the change from the point before. Holes are rings too, so
fill and test points with the even-odd rule. Falls Church, Virginia (2 square miles) is left out because
the source shrinks it to a line.
"""

from __future__ import annotations

import gzip
import json
import sys
from collections import defaultdict
from pathlib import Path

SCALE = 10_000


def decode_arcs(topology: dict) -> list[list[tuple[int, int]]]:
    sx, sy = topology["transform"]["scale"]
    tx, ty = topology["transform"]["translate"]
    arcs = []
    for arc in topology["arcs"]:
        x = y = 0
        points = []
        for dx, dy in arc:
            x += dx
            y += dy
            points.append((round((x * sx + tx) * SCALE), round((y * sy + ty) * SCALE)))
        arcs.append(points)
    return arcs


def join_ring(indexes: list[int], arcs: list[list[tuple[int, int]]]) -> list[tuple[int, int]]:
    ring: list[tuple[int, int]] = []
    for i in indexes:
        points = arcs[i] if i >= 0 else arcs[~i][::-1]
        ring.extend(points[1:] if ring else points)
    return ring[:-1]  # The last point repeats the first.


def encode(ring: list[tuple[int, int]]) -> str:
    px = py = 0
    out = []
    for x, y in ring:
        out += [str(x - px), str(y - py)]
        px, py = x, y
    return " ".join(out)


def main() -> int:
    topology = json.loads(Path(sys.argv[1]).read_text())
    out_dir = Path(sys.argv[2])
    out_dir.mkdir(parents=True, exist_ok=True)
    arcs = decode_arcs(topology)

    states: dict[str, list[str]] = defaultdict(list)
    for county in sorted(topology["objects"]["counties"]["geometries"], key=lambda g: g["id"]):
        fips = county["id"]
        polygons = [county["arcs"]] if county["type"] == "Polygon" else county["arcs"]
        rings = [join_ring(ring, arcs) for polygon in polygons for ring in polygon]
        if fips.startswith("02"):
            # The Aleutians cross the 180th meridian. Keep Alaska in one piece.
            rings = [[(x - 360 * SCALE if x > 0 else x, y) for x, y in ring] for ring in rings]
        rings = [ring for ring in rings if len(ring) >= 3]
        if not rings:
            print(f"Too small for the map: {fips} {county['properties']['name']}")
            continue
        states[fips[:2]].append(fips + "\t" + "|".join(encode(ring) for ring in rings))

    for state, lines in states.items():
        (out_dir / f"{state}.tsv.gz").write_bytes(gzip.compress("\n".join(lines).encode(), 9, mtime=0))
    print(f"Wrote {len(states)} files covering {sum(map(len, states.values()))} counties.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
