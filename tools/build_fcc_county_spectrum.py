#!/usr/bin/env python3
"""
BandWatch FCC ULS County Spectrum Holdings Builder
===================================================
Downloads official weekly FCC Universal Licensing System (ULS) bulk license
databases (Market-Based Services, Cellular Part 22, and BRS/EBS) plus official
FCC geographic market-area-to-county crosswalks, parses exact active frequency
blocks per county FIPS code (merging overlapping intervals so spectrum is never
double-counted), and emits compact per-state JSON files for BandWatch.

Data source: Federal Communications Commission (Public Domain, 17 U.S.C. §105)
"""

from __future__ import annotations

import csv
import datetime as dt
import io
import json
import os
import re
import shutil
import sys
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path
from typing import Any

USER_AGENT = "BandWatch-FCC-Builder/2.3 (+https://github.com/bandwatch-app/BandWatch)"

FCC_DAILY_WEEKLY_URL = "https://www.fcc.gov/uls/transactions/daily-weekly"
FCC_DOCS_PAGE_URL = "https://www.fcc.gov/wireless/data/public-access-files-database-downloads"
FCC_AREAS_URL = "https://www.fcc.gov/oet/maps/areas"
FCC_CROSSREF_URL = "https://www.fcc.gov/auctions/cross-references"

FALLBACK_ULS_ZIPS = {
    "market": "https://data.fcc.gov/download/pub/uls/complete/l_market.zip",
    "cell": "https://data.fcc.gov/download/pub/uls/complete/l_cell.zip",
    "brs": "https://data.fcc.gov/download/pub/uls/complete/l_mdsitfs.zip",
}

# Target FCC cellular/mobile broadband radio service codes
TARGET_RADIO_SERVICES = {
    "WT",  # 600 MHz (B71 / n71)
    "WY",  # 700 MHz Lower A/B/E (B12 / n29)
    "WZ",  # 700 MHz Lower C/D (B12 / B17)
    "WU",  # 700 MHz Upper C (B13)
    "WP",  # 700 MHz Upper D / Public Safety
    "CL",  # 850 MHz Cellular (B5 / n5)
    "CW",  # 1900 MHz Broadband PCS (B2 / B25 / n25)
    "CY",  # 1900 MHz Broadband PCS G-Block (B25 / n25)
    "AW",  # AWS-1 (B66 / n66)
    "AT",  # AWS-3 (B66 / n66)
    "AH",  # AWS H-Block (B25 / n70)
    "AD",  # AWS-4 (n70 / B66)
    "WS",  # 2300 MHz WCS (B30)
    "BR",  # 2.5 GHz BRS (B41 / n41)
    "ED",  # 2.5 GHz EBS (B41 / n41)
    "PL",  # 3.5 GHz CBRS Priority Access Licenses (B48 / n48)
    "PM",  # 3.7 GHz C-Band (n77)
    "PK",  # 3.45 GHz Service (n77 DoD) - Auction 110
    "TZ",  # 3.45 GHz legacy code alias
    "UU",  # Upper Microwave Flexible Use Service (mmWave n258/n260/n261)
}

# Verified 0-based FCC ULS column indices against live PUBACC .dat files
FALLBACK_COLUMNS = {
    "HD": {
        "unique_system_identifier": 1,
        "call_sign": 4,
        "license_status": 5,
        "radio_service_code": 6,
    },
    "EN": {
        "unique_system_identifier": 1,
        "entity_type": 5,
        "entity_name": 7,
        "frn": 22,
    },
    "MK": {
        "unique_system_identifier": 1,
        "market_code": 5,
        "channel_block": 6,
        "submarket_code": 7,
        "market_name": 8,
    },
    "MP": {
        "unique_system_identifier": 1,
        "market_partition_code": 5,
        "defined_partition_area": 6,
        "partition_seq_num": 9,
    },
    "MF": {
        "unique_system_identifier": 1,
        "partition_seq_num": 5,
        "lower_frequency": 6,
        "upper_frequency": 7,
    },
    "LO": {
        "unique_system_identifier": 1,
        "location_county": 13,
        "location_state": 14,
    },
    "FR": {
        "unique_system_identifier": 1,
        "freq_assigned": 10,
        "freq_upper_band": 11,
    },
}

# Known FCC cellular band channel block -> exact MHz intervals (used when MF.dat omits explicit frequencies)
# Format: (radio_service, channel_block) -> list of (low_mhz, high_mhz)
CHANNEL_BLOCK_FALLBACK_MHZ: dict[tuple[str, str], list[tuple[float, float]]] = {
    # 850 MHz Cellular (CL): A & B blocks are each 12.5 + 12.5 MHz (25 MHz total)
    ("CL", "A"): [(824.0, 835.0), (845.0, 846.5), (869.0, 880.0), (890.0, 891.5)],
    ("CL", "B"): [(835.0, 845.0), (846.5, 849.0), (880.0, 890.0), (891.5, 894.0)],
    # 700 MHz Upper C (WU): 11+11 MHz (usable 10+10 MHz)
    ("WU", "C"): [(746.0, 757.0), (776.0, 787.0)],
    # 700 MHz Lower (WY / WZ)
    ("WY", "A"): [(698.0, 704.0), (728.0, 734.0)],
    ("WY", "B"): [(704.0, 710.0), (734.0, 740.0)],
    ("WY", "E"): [(722.0, 728.0)],  # Band 29 SDL (6 MHz -> 5 MHz usable)
    ("WZ", "C"): [(710.0, 716.0), (740.0, 746.0)],
    # 600 MHz (WT): 5+5 MHz per block A-G
    ("WT", "A"): [(617.0, 622.0), (663.0, 668.0)],
    ("WT", "B"): [(622.0, 627.0), (668.0, 673.0)],
    ("WT", "C"): [(627.0, 632.0), (673.0, 678.0)],
    ("WT", "D"): [(632.0, 637.0), (678.0, 683.0)],
    ("WT", "E"): [(637.0, 642.0), (683.0, 688.0)],
    ("WT", "F"): [(642.0, 647.0), (688.0, 693.0)],
    ("WT", "G"): [(647.0, 652.0), (693.0, 698.0)],
    # Broadband PCS (CW / CY)
    ("CW", "A"): [(1850.0, 1865.0), (1930.0, 1945.0)],
    ("CW", "D"): [(1865.0, 1870.0), (1945.0, 1950.0)],
    ("CW", "B"): [(1870.0, 1885.0), (1950.0, 1965.0)],
    ("CW", "E"): [(1885.0, 1890.0), (1965.0, 1970.0)],
    ("CW", "F"): [(1890.0, 1895.0), (1970.0, 1975.0)],
    ("CW", "C"): [(1895.0, 1910.0), (1975.0, 1990.0)],
    ("CY", "G"): [(1910.0, 1915.0), (1990.0, 1995.0)],
    # AWS-1 (AW)
    ("AW", "A"): [(1710.0, 1720.0), (2110.0, 2120.0)],
    ("AW", "B"): [(1720.0, 1730.0), (2120.0, 2130.0)],
    ("AW", "C"): [(1730.0, 1735.0), (2130.0, 2135.0)],
    ("AW", "D"): [(1735.0, 1740.0), (2135.0, 2140.0)],
    ("AW", "E"): [(1740.0, 1745.0), (2140.0, 2145.0)],
    ("AW", "F"): [(1745.0, 1755.0), (2145.0, 2155.0)],
    # AWS-3 (AT)
    ("AT", "A1"): [(1695.0, 1700.0)],
    ("AT", "B1"): [(1700.0, 1710.0)],
    ("AT", "G"): [(1755.0, 1760.0), (2155.0, 2160.0)],
    ("AT", "H"): [(1760.0, 1765.0), (2160.0, 2165.0)],
    ("AT", "I"): [(1765.0, 1770.0), (2165.0, 2170.0)],
    ("AT", "J"): [(1770.0, 1780.0), (2170.0, 2180.0)],
    # AWS H-Block (AH) & AWS-4 (AD)
    ("AH", "H"): [(1915.0, 1920.0), (1995.0, 2000.0)],
    ("AD", "A"): [(2000.0, 2010.0), (2180.0, 2190.0)],
    ("AD", "B"): [(2010.0, 2020.0), (2190.0, 2200.0)],
    # WCS (WS)
    ("WS", "A"): [(2305.0, 2310.0), (2350.0, 2355.0)],
    ("WS", "B"): [(2310.0, 2315.0), (2355.0, 2360.0)],
    # 3.7 GHz C-Band (PM): 20 MHz TDD per block A1-A5, B1-B5, C1-C4
    ("PM", "A1"): [(3700.0, 3720.0)], ("PM", "A2"): [(3720.0, 3740.0)],
    ("PM", "A3"): [(3740.0, 3760.0)], ("PM", "A4"): [(3760.0, 3780.0)],
    ("PM", "A5"): [(3780.0, 3800.0)],
    ("PM", "B1"): [(3800.0, 3820.0)], ("PM", "B2"): [(3820.0, 3840.0)],
    ("PM", "B3"): [(3840.0, 3860.0)], ("PM", "B4"): [(3860.0, 3880.0)],
    ("PM", "B5"): [(3880.0, 3900.0)],
    ("PM", "C1"): [(3900.0, 3920.0)], ("PM", "C2"): [(3920.0, 3940.0)],
    ("PM", "C3"): [(3940.0, 3960.0)], ("PM", "C4"): [(3960.0, 3980.0)],
    # 3.45 GHz DoD (TZ): 10 MHz TDD per block A-J (3450-3550 MHz)
    ("TZ", "A"): [(3450.0, 3460.0)], ("TZ", "B"): [(3460.0, 3470.0)],
    ("TZ", "C"): [(3470.0, 3480.0)], ("TZ", "D"): [(3480.0, 3490.0)],
    ("TZ", "E"): [(3490.0, 3500.0)], ("TZ", "F"): [(3500.0, 3510.0)],
    ("TZ", "G"): [(3510.0, 3520.0)], ("TZ", "H"): [(3520.0, 3530.0)],
    ("TZ", "I"): [(3530.0, 3540.0)], ("TZ", "J"): [(3540.0, 3550.0)],
}


def http_get_bytes(url: str, timeout: int = 120) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return resp.read()


def http_download(url: str, dest: Path, timeout: int = 240) -> None:
    if dest.exists() and dest.stat().st_size > 0:
        print(f"  [cache] {dest.name} ({dest.stat().st_size / 1e6:.1f} MB)")
        return
    print(f"  [fetch] {url}")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp, open(dest, "wb") as f:
        shutil.copyfileobj(resp, f)
    print(f"  [saved] {dest.name} ({dest.stat().st_size / 1e6:.1f} MB)")


def discover_fcc_uls_urls() -> dict[str, str]:
    urls = dict(FALLBACK_ULS_ZIPS)
    try:
        html = http_get_bytes(FCC_DAILY_WEEKLY_URL, timeout=45).decode("utf-8", errors="ignore")
        links = re.findall(r'https?://[^\s"\'<>]+/pub/uls/complete/l_[A-Za-z0-9_]+\.zip', html)
        for link in links:
            low = link.lower()
            if "l_market" in low:
                urls["market"] = link
            elif "l_cell" in low:
                urls["cell"] = link
            elif "l_mdsitfs" in low or "l_brs" in low:
                urls["brs"] = link
    except Exception as exc:
        print(f"  [warn] Could not scrape daily-weekly page ({exc}); using canonical URLs.")
    return urls


def fetch_uls_column_map() -> dict[str, dict[str, int]]:
    """
    Scrapes the official FCC Public Access Database Definitions SQL from fcc.gov
    to extract exact 0-based column indices for HD, EN, MK, MP, MF, MC, LO, FR.
    """
    col_map = {k: dict(v) for k, v in FALLBACK_COLUMNS.items()}
    try:
        html = http_get_bytes(FCC_DOCS_PAGE_URL, timeout=45).decode("utf-8", errors="ignore")
        sql_links = re.findall(r'https?://[^\s"\'<>]+(?:sql|definition)[^\s"\'<>]*\.txt', html, re.I)
        if not sql_links:
            sql_links = re.findall(r'href="([^"]+\.txt)"', html, re.I)
            sql_links = [
                ("https://www.fcc.gov" + l if l.startswith("/") else l)
                for l in sql_links
                if "sql" in l.lower() or "pubacc" in l.lower()
            ]
        for sql_url in sql_links[:3]:
            text = http_get_bytes(sql_url, timeout=45).decode("utf-8", errors="ignore")
            if "PUBACC_HD" not in text.upper():
                continue
            print(f"  [schema] Loaded official FCC ULS SQL definitions from {sql_url}")
            for table_match in re.finditer(
                r"create\s+table\s+(?:dbo\.)?PUBACC_([A-Z0-9]+)\s*\((.*?)\)",
                text,
                re.I | re.S,
            ):
                tname = table_match.group(1).upper()
                if tname not in col_map:
                    continue
                body = table_match.group(2)
                parsed_cols: dict[str, int] = {}
                idx = 0
                for raw_line in body.splitlines():
                    line = raw_line.strip().rstrip(",")
                    if not line or line.startswith("--") or line.upper().startswith(("PRIMARY", "CONSTRAINT", "FOREIGN")):
                        continue
                    m = re.match(r'^\[?([A-Za-z0-9_]+)\]?\s+', line)
                    if m:
                        parsed_cols[m.group(1).lower()] = idx
                        idx += 1
                if parsed_cols:
                    col_map[tname] = parsed_cols
            break
    except Exception as exc:
        print(f"  [warn] Using fallback ULS column definitions ({exc})")
    return col_map


def normalize_fips(val: Any) -> str | None:
    if val is None:
        return None
    s = str(val).strip()
    if s.endswith(".0"):
        s = s[:-2]
    digits = re.sub(r"\D", "", s)
    if not digits:
        return None
    if len(digits) == 4:
        digits = "0" + digits
    if len(digits) == 5:
        return digits
    return None


def load_market_to_county_crosswalks(
    work_dir: Path,
) -> tuple[dict[str, set[str]], dict[str, dict[str, str]], dict[str, tuple[float, float]]]:
    """
    Builds market_code -> set(5-digit county FIPS) across PEA, CMA, BEA/EA, BTA,
    MTA, MEA, REAG/REA, EAG, and direct County codes using official FCC boundary
    layers + Census county FIPS master.
    """
    market_to_fips: dict[str, set[str]] = defaultdict(set)
    county_meta: dict[str, dict[str, str]] = {}

    def register(prefix: str, raw_code: Any, fips: str | None) -> None:
        if not fips or raw_code is None:
            return
        s = str(raw_code).strip().upper()
        if not s or s in ("NONE", "N/A", "NAN", "0"):
            return
        if s.endswith(".0"):
            s = s[:-2]
        # Strip leading prefix if already present
        m = re.match(r"^[A-Z]+0*(\d+)$", s)
        num = m.group(1) if m else re.sub(r"\D", "", s)
        if not num:
            return
        n = int(num)
        if n <= 0:
            return
        # Register canonical FCC ULS code formats (e.g. PEA006, CMA010, BEA131, BTA196, MTA014, REA005, EAG005)
        market_to_fips[f"{prefix}{n:03d}"].add(fips)
        if prefix == "BEA":
            market_to_fips[f"EA{n:03d}"].add(fips)
        elif prefix == "REA":
            market_to_fips[f"REAG{n:03d}"].add(fips)
            market_to_fips[f"REA{n:03d}"].add(fips)
        elif prefix == "EAG":
            market_to_fips[f"EAG{n:03d}"].add(fips)
        elif prefix == "CMA":
            market_to_fips[f"CMA{n:03d}"].add(fips)

    # 1. Fetch Census FIPS master (state + county names)
    fips_csv = work_dir / "county_fips.csv"
    try:
        http_download(
            "https://raw.githubusercontent.com/kjhealy/fips-codes/master/state_and_county_fips_master.csv",
            fips_csv,
            timeout=45,
        )
        with open(fips_csv, "r", encoding="utf-8", errors="ignore") as f:
            reader = csv.DictReader(f)
            for row in reader:
                fips = normalize_fips(row.get("fips"))
                state = (row.get("state") or "").strip()
                name = (row.get("name") or "").strip()
                if fips and state and state != "NA":
                    county_meta[fips] = {"name": name, "state": state}
                    market_to_fips[f"CNTY{fips}"].add(fips)
                    market_to_fips[f"C{fips}"].add(fips)
                    market_to_fips[f"D{fips}"].add(fips)
                    market_to_fips[fips].add(fips)
    except Exception as exc:
        print(f"  [warn] Could not load county FIPS master CSV: {exc}")

    # 2. Load official FCC market area boundaries (built from FCC OET FCCCNTY2K.txt + FCC PEA shapefile)
    #    and resolve every county FIPS to its PEA, CMA, BEA/EA, BTA, MTA, MEA, REA/REAG, and EAG.
    def point_in_ring(px: float, py: float, ring: list[list[float]]) -> bool:
        inside = False
        n = len(ring)
        if n < 3:
            return False
        x1, y1 = ring[-1][0], ring[-1][1]
        for pt in ring:
            x2, y2 = pt[0], pt[1]
            if (y1 > py) != (y2 > py):
                x_int = x1 + (py - y1) * (x2 - x1) / (y2 - y1)
                if px < x_int:
                    inside = not inside
            x1, y1 = x2, y2
        return inside

    def point_in_geom(px: float, py: float, geom: dict[str, Any]) -> bool:
        gtype = geom.get("type")
        coords = geom.get("coordinates") or []
        if gtype == "Polygon":
            polys = [coords]
        elif gtype == "MultiPolygon":
            polys = coords
        else:
            return False
        for poly in polys:
            if not poly:
                continue
            if point_in_ring(px, py, poly[0]):
                in_hole = any(point_in_ring(px, py, hole) for hole in poly[1:])
                if not in_hole:
                    return True
        return False

    def ring_area(ring: list[list[float]]) -> float:
        a = 0.0
        for i in range(len(ring) - 1):
            a += ring[i][0] * ring[i + 1][1] - ring[i + 1][0] * ring[i][1]
        return abs(a) * 0.5

    def representative_point(geom: dict[str, Any]) -> tuple[float, float] | None:
        gtype = geom.get("type")
        coords = geom.get("coordinates") or []
        polys = [coords] if gtype == "Polygon" else (coords if gtype == "MultiPolygon" else [])
        best_ring = None
        best_area = -1.0
        for poly in polys:
            if poly and poly[0]:
                ar = ring_area(poly[0])
                if ar > best_area:
                    best_area = ar
                    best_ring = poly[0]
        if not best_ring:
            return None
        # Compute centroid of largest exterior ring
        xs = [p[0] for p in best_ring]
        ys = [p[1] for p in best_ring]
        cx = sum(xs) / len(xs)
        cy = sum(ys) / len(ys)
        if point_in_geom(cx, cy, geom):
            return (cx, cy)
        # Concave polygon fallback: scanline midpoint at mid-latitude
        mid_y = (min(ys) + max(ys)) * 0.5
        inters: list[float] = []
        x1, y1 = best_ring[-1][0], best_ring[-1][1]
        for pt in best_ring:
            x2, y2 = pt[0], pt[1]
            if (y1 > mid_y) != (y2 > mid_y):
                inters.append(x1 + (mid_y - y1) * (x2 - x1) / (y2 - y1))
            x1, y1 = x2, y2
        inters.sort()
        for i in range(0, len(inters) - 1, 2):
            mx = (inters[i] + inters[i + 1]) * 0.5
            if point_in_geom(mx, mid_y, geom):
                return (mx, mid_y)
        return (cx, cy)

    areapi_base = "https://raw.githubusercontent.com/brianfunk/areapi/dev/data"
    county_geo_path = work_dir / "areapi_county.json"
    county_points: dict[str, tuple[float, float]] = {}
    try:
        http_download(f"{areapi_base}/county.json", county_geo_path, timeout=60)
        with open(county_geo_path, "r", encoding="utf-8") as f:
            cdata = json.load(f)
        for feat in cdata.get("features", []):
            props = feat.get("properties") or {}
            fips = normalize_fips(props.get("id") or feat.get("id"))
            if not fips:
                continue
            if fips not in county_meta:
                raw_name = str(props.get("name") or f"County {fips}")
                parts = [p.strip() for p in raw_name.split(",")]
                county_meta[fips] = {
                    "name": parts[0],
                    "state": parts[1] if len(parts) > 1 else "",
                }
            market_to_fips[f"CNTY{fips}"].add(fips)
            market_to_fips[f"C{fips}"].add(fips)
            market_to_fips[f"D{fips}"].add(fips)
            market_to_fips[fips].add(fips)
            pt = representative_point(feat.get("geometry") or {})
            if pt:
                county_points[fips] = pt
        print(f"  [geo] Computed interior points for {len(county_points)} US counties/territories")
    except Exception as exc:
        print(f"  [warn] Could not load county boundaries: {exc}")

    layer_map = [
        ("pea", "PEA"),
        ("cma", "CMA"),
        ("ea", "BEA"),
        ("bta", "BTA"),
        ("mta", "MTA"),
        ("mea", "MEA"),
        ("reag", "REA"),
        ("eag", "EAG"),
    ]
    for layer_file, prefix in layer_map:
        lpath = work_dir / f"areapi_{layer_file}.json"
        try:
            http_download(f"{areapi_base}/{layer_file}.json", lpath, timeout=60)
            with open(lpath, "r", encoding="utf-8") as f:
                ldata = json.load(f)
            feats = []
            for feat in ldata.get("features", []):
                props = feat.get("properties") or {}
                mid = props.get("id") or feat.get("id")
                bbox = feat.get("bbox")
                geom = feat.get("geometry")
                if mid is not None and bbox and geom:
                    feats.append((mid, bbox, geom))
            matched = 0
            for fips, (px, py) in county_points.items():
                for mid, bbox, geom in feats:
                    if bbox[0] <= px <= bbox[2] and bbox[1] <= py <= bbox[3]:
                        if point_in_geom(px, py, geom):
                            register(prefix, mid, fips)
                            matched += 1
                            break
            print(f"  [xwalk] {prefix}: mapped {matched}/{len(county_points)} counties")
        except Exception as exc:
            print(f"  [warn] Failed layer {layer_file}: {exc}")

    # Map nationwide market codes to all known US counties
    all_fips = set(county_meta.keys())
    for nw in ("NWA255", "US", "USA", "NAT001", "NWA001"):
        market_to_fips[nw].update(all_fips)

    counts = defaultdict(int)
    for k in market_to_fips:
        m = re.match(r"^([A-Z]+)", k)
        if m:
            counts[m.group(1)] += 1
    print(f"  [xwalk] Loaded market crosswalks: {dict(counts)} (counties: {len(county_meta)})")
    return market_to_fips, county_meta, county_points


def classify_carrier(entity_name: str, frn: str) -> str | None:
    name = (entity_name or "").upper()
    if not name:
        return None

    # Verizon / Cellco / Straight Path / Alltel
    if any(k in name for k in (
        "CELLCO PARTNERSHIP",
        "VERIZON WIRELESS",
        "VERIZON",
        "STRAIGHT PATH SPECTRUM",
        "ALLTEL",
        "GTE MOBILNET",
        "LOS ANGELES SMSA",
        "GTE WIRELESS",
        "AIRTOUCH CELLULAR",
        "RURAL CELLULAR",
        "NYNEX MOBILE",
        "BELL ATLANTIC MOBILE",
        "NEXTLINK WIRELESS",
        "XO COMMUNICATIONS",
        "XO HOLDINGS",
        "SPECTRUMCO",
    )) and "VERIZON BUSINESS" not in name:
        return "verizon"

    # AT&T / New Cingular / BellSouth / FirstNet
    if any(k in name for k in (
        "AT&T MOBILITY",
        "AT&T",
        "NEW CINGULAR WIRELESS",
        "CINGULAR WIRELESS",
        "BELLSOUTH MOBILE",
        "SBC TELECOM",
        "FIRST RESPONDER NETWORK AUTHORITY",
        "FIRSTNET",
        "FIBERTOWER",
        "CRICKET LICENSE",
        "LEAP LICENSECO",
        "ALASCOM",
        "PACIFIC BELL WIRELESS",
        "SOUTHWESTERN BELL MOBILE",
    )):
        return "att"

    # T-Mobile / Sprint / Clearwire / MetroPCS
    if any(k in name for k in (
        "T-MOBILE",
        "TMOBILE",
        "SPRINT",
        "CLEARWIRE",
        "FIXED WIRELESS HOLDINGS",
        "NSAC, LLC",
        "NSAC LLC",
        "NEXTEL",
        "METROPCS",
        "AMERICAN TELECASTING",
        "ALDA WIRELESS",
        "PCTV GOLD",
        "APC PCS",
        "PHILLIECO",
        "SUNCOM WIRELESS",
        "IWIRELESS",
        "POWERTEL",
        "VOICESTREAM",
        "OMNIPOINT",
        "COOK INLET",
        "SHENTEL",
        "HORIZON PCS",
        "MINT MOBILE",
        "KA'ENA",
        "WBSY",
        "TDI ACQUISITION",
        "PEOPLE'S CHOICE",
        "WIRELESS BROADBAND SERVICES",
    )):
        return "tmobile"

    # Dish / EchoStar / ParkerB / AWS-3 DEs
    if any(k in name for k in (
        "DISH WIRELESS",
        "DISH NETWORK",
        "ECHOSTAR",
        "PARKERB.COM",
        "AMERICAN AWS-3",
        "SNR WIRELESS",
        "NORTHSTAR WIRELESS",
        "WETTERHORN WIRELESS",
        "GAMMA ACQUISITION",
        "MANIFEST WIRELESS",
        "DBSD",
        "TERRESTAR",
        "AMERICAN H BLOCK",
        "WEMINUCHE",
    )):
        return "dish"

    return None


def map_interval_to_band(low_mhz: float, high_mhz: float, service_code: str) -> tuple[str, str, str] | None:
    """
    Maps a frequency interval [low_mhz, high_mhz] and FCC radio service code to
    (band_key, band_label, duplex_type).
    """
    mid = (low_mhz + high_mhz) / 2.0
    sc = service_code.upper()

    if 617.0 <= mid <= 698.0 or sc == "WT":
        return ("B71_n71", "B71 / n71 (600 MHz)", "FDD")
    if 722.0 <= low_mhz and high_mhz <= 728.5:
        return ("n29", "B29 / n29 (700 SDL)", "SDL")
    if (698.0 <= mid <= 746.0) and sc in ("WY", "WZ", ""):
        return ("B12", "B12 / B17 (700 Lower)", "FDD")
    if 746.0 <= mid <= 757.5 or 776.0 <= mid <= 787.5 or sc == "WU":
        return ("B13", "B13 (700 Upper C)", "FDD")
    if 758.0 <= mid <= 768.5 or 788.0 <= mid <= 798.5:
        return ("B14", "B14 (700 FirstNet)", "FDD")
    if 824.0 <= mid <= 894.0 or sc == "CL":
        return ("B5_n5", "B5 / n5 (850 Cellular)", "FDD")
    if 1850.0 <= mid <= 1995.0 or sc in ("CW", "CY"):
        return ("B2_n25", "B2 / B25 / n25 (1900 PCS)", "FDD")
    if 1995.0 <= mid <= 2020.5 or 2180.0 <= mid <= 2200.5 or sc in ("AD", "AH"):
        return ("n70", "n70 (AWS-4 / H-Block)", "FDD")
    if 1695.0 <= mid <= 1780.5 or 2110.0 <= mid <= 2180.5 or sc in ("AW", "AT"):
        return ("B66_n66", "B66 / n66 (AWS-1/3)", "FDD")
    if 2305.0 <= mid <= 2360.5 or sc == "WS":
        return ("B30", "B30 (2300 WCS)", "FDD")
    if 2496.0 <= mid <= 2690.5 or sc in ("BR", "ED"):
        return ("B41_n41", "B41 / n41 (2.5 GHz)", "TDD")
    if 3450.0 <= mid <= 3550.0 or sc == "TZ":
        return ("n77_DoD", "n77 (3.45 GHz DoD)", "TDD")
    if 3550.0 <= mid <= 3700.0 or sc == "PL":
        return ("B48_n48", "B48 / n48 (3.5 GHz CBRS PAL)", "TDD")
    if 3700.0 <= mid <= 3980.0 or sc == "PM":
        return ("n77_CBand", "n77 (3.7 GHz C-Band)", "TDD")
    if 24250.0 <= mid <= 25250.0:
        return ("n258", "n258 (24 GHz mmWave)", "TDD")
    if 27500.0 <= mid <= 28350.0:
        return ("n261", "n261 (28 GHz mmWave)", "TDD")
    if 37000.0 <= mid <= 40000.0:
        return ("n260", "n260 (39 GHz mmWave)", "TDD")
    if sc == "UU":
        return ("mmWave", "mmWave (UMFUS)", "TDD")
    return None


def merge_intervals(intervals: list[tuple[float, float]]) -> list[tuple[float, float]]:
    if not intervals:
        return []
    sorted_iv = sorted((round(a, 4), round(b, 4)) for a, b in intervals if b > a)
    if not sorted_iv:
        return []
    merged: list[list[float]] = [[sorted_iv[0][0], sorted_iv[0][1]]]
    for lo, hi in sorted_iv[1:]:
        if lo <= merged[-1][1] + 0.05:
            merged[-1][1] = max(merged[-1][1], hi)
        else:
            merged.append([lo, hi])
    return [(a, b) for a, b in merged]


def compute_band_mhz(band_key: str, duplex: str, intervals: list[tuple[float, float]]) -> tuple[float, str]:
    merged = merge_intervals(intervals)
    total_raw = round(sum(hi - lo for lo, hi in merged), 1)
    if total_raw <= 0:
        return 0.0, ""
    if duplex == "FDD":
        # Check if both UL and DL halves are present -> format nicely as "X+X MHz"
        half = round(total_raw / 2.0, 1)
        if len(merged) >= 2 and total_raw >= 4.0:
            # Verify paired structure (gap between UL & DL >= 15 MHz)
            spans = [hi - lo for lo, hi in merged]
            if any(merged[i + 1][0] - merged[i][1] >= 15.0 for i in range(len(merged) - 1)):
                half_str = f"{int(half)}" if half.is_integer() else f"{half:.1f}"
                return total_raw, f"{half_str}+{half_str} MHz"
        total_str = f"{int(total_raw)}" if total_raw.is_integer() else f"{total_raw:.1f}"
        return total_raw, f"{total_str} MHz"
    total_str = f"{int(total_raw)}" if total_raw.is_integer() else f"{total_raw:.1f}"
    return total_raw, f"{total_str} MHz"


def load_partition_outlines(
    rows: Any, partitions: dict[str, list[dict[str, str]]]
) -> dict[tuple[str, str], list[list[tuple[float, float]]]]:
    """Reads MC.dat outlines for the given partitions: (license, area) -> rings of (lon, lat)."""
    wanted = {(usi, p["area"]) for usi, parts in partitions.items() for p in parts if p["area"]}
    points: dict[tuple[str, str], dict[str, list[tuple[int, float, float]]]] = defaultdict(lambda: defaultdict(list))
    for row in rows:
        if len(row) < 15 or (row[1].strip(), row[5].strip()) not in wanted:
            continue
        try:
            lat = int(row[7]) + int(row[8]) / 60 + float(row[9]) / 3600
            lon = int(row[11]) + int(row[12]) / 60 + float(row[13]) / 3600
            seq = int(row[6])
        except ValueError:
            continue
        lat = -lat if row[10] == "S" else lat
        lon = lon if row[14] == "E" else -lon
        points[(row[1].strip(), row[5].strip())][row[15] if len(row) > 15 else "1"].append((seq, lon, lat))
    return {
        key: [[(x, y) for _, x, y in sorted(ring)] for ring in rings.values() if len(ring) >= 3]
        for key, rings in points.items()
    }


def point_in_rings(px: float, py: float, rings: list[list[tuple[float, float]]]) -> bool:
    inside = False
    for ring in rings:
        x1, y1 = ring[-1]
        for x2, y2 in ring:
            if (y1 > py) != (y2 > py) and px < x1 + (py - y1) * (x2 - x1) / (y2 - y1):
                inside = not inside
            x1, y1 = x2, y2
    return inside


def license_pieces(
    usi: str,
    intervals: list[tuple[float, float]],
    base_fips: set[str],
    parts: list[dict[str, Any]],
    area_freqs: dict[tuple[str, str], list[tuple[float, float]]],
    outlines: dict[tuple[str, str], list[list[tuple[float, float]]]],
    market_to_fips: dict[str, set[str]],
    county_meta: dict[str, dict[str, str]],
    county_points: dict[str, tuple[float, float]],
) -> list[tuple[float, float, set[str]]]:
    """
    Splits a license into (low MHz, high MHz, counties). Partitioned licenses cover only some counties of
    their market, and each partition can have its own frequencies. A county counts as covered by an
    outline when the county's interior point is inside it.
    """
    if not parts:
        return [(lo, hi, base_fips) for lo, hi in intervals]

    def counties(part: dict[str, Any]) -> set[str]:
        key = (usi, part["area"])
        named = re.match(r"\d{5}", part["defined"])
        if part["defined_area"] and named:
            return {named.group(0)} & county_meta.keys()
        if key in outlines:
            return {f for f, (x, y) in county_points.items() if point_in_rings(x, y, outlines[key])}
        if part["defined_area"]:
            return market_to_fips.get(part["market"], set())
        return {part["area"]} & county_meta.keys()

    excluded = [(area_freqs.get((usi, p["area"]), intervals), counties(p)) for p in parts if p["excluded"]]
    included: dict[str, set[str]] = defaultdict(set)
    for p in parts:
        if not p["excluded"]:
            included[p["area"]] |= counties(p)

    out = []
    for area, fips in (included or {"": base_fips}).items():
        for lo, hi in area_freqs.get((usi, area), intervals):
            cut: set[str] = set()
            for ex_intervals, ex_fips in excluded:
                if any(min(hi, b) > max(lo, a) for a, b in ex_intervals):
                    cut |= ex_fips
            if fips - cut:
                out.append((lo, hi, fips - cut))
    return out


def parse_uls_zip(
    zip_path: Path,
    col_map: dict[str, dict[str, int]],
    market_to_fips: dict[str, set[str]],
    county_meta: dict[str, dict[str, str]],
    county_points: dict[str, tuple[float, float]],
    holdings: dict[str, dict[str, dict[str, dict[str, Any]]]],
    stats: dict[str, int],
) -> None:
    """
    Streams HD, EN, MK, MC, MF, LO, FR from a weekly FCC ULS license zip and
    aggregates active licensed frequency intervals into `holdings[fips][carrier][band_key]`.
    """
    print(f"  [parse] Processing {zip_path.name}...")
    with zipfile.ZipFile(zip_path, "r") as zf:
        names = {n.upper(): n for n in zf.namelist()}

        def read_dat(table: str):
            fname = names.get(f"{table}.DAT")
            if not fname:
                return
            with zf.open(fname) as raw:
                text = io.TextIOWrapper(raw, encoding="latin-1", errors="ignore")
                for line in text:
                    parts = line.rstrip("\r\n").split("|")
                    if len(parts) > 2:
                        yield parts

        def idx(table: str, col: str, default: int) -> int:
            return col_map.get(table, {}).get(col, default)

        # 1. HD.dat: active licenses in target cellular radio services
        active_hd: dict[str, tuple[str, str]] = {}  # usi -> (callsign, radio_service_code)
        hd_usi = idx("HD", "unique_system_identifier", 1)
        hd_call = idx("HD", "call_sign", 4)
        hd_stat = idx("HD", "license_status", 5)
        hd_rsc = idx("HD", "radio_service_code", 6)

        for row in read_dat("HD"):
            if len(row) <= max(hd_usi, hd_call, hd_stat, hd_rsc):
                continue
            if row[hd_stat].strip().upper() != "A":
                continue
            rsc = row[hd_rsc].strip().upper()
            if rsc not in TARGET_RADIO_SERVICES:
                continue
            usi = row[hd_usi].strip()
            call = row[hd_call].strip()
            if usi:
                active_hd[usi] = (call, rsc)

        print(f"    active cellular HD records: {len(active_hd)}")
        if not active_hd:
            return

        # 2. EN.dat: match licensees to Verizon / AT&T / T-Mobile / Dish
        usi_carrier: dict[str, tuple[str, str]] = {}  # usi -> (carrier_key, entity_name)
        en_usi = idx("EN", "unique_system_identifier", 1)
        en_type = idx("EN", "entity_type", 5)
        en_name = idx("EN", "entity_name", 7)
        en_frn = idx("EN", "frn", 22)
        contact_carrier: dict[str, str] = {}  # usi -> carrier_key from the licensee's contact
        unmatched: dict[str, str] = {}  # usi -> licensee name that names no carrier

        for row in read_dat("EN"):
            if len(row) <= en_name:
                continue
            usi = row[en_usi].strip()
            if usi not in active_hd:
                continue
            etype = row[en_type].strip().upper() if en_type < len(row) else "L"
            name = row[en_name].strip()
            if etype == "CL":  # Licensee's contact
                contact = classify_carrier(name, "")
                if contact:
                    contact_carrier.setdefault(usi, contact)
                continue
            if etype and etype != "L":  # Transfer parties, lessees and their contacts don't hold the license
                continue
            frn = row[en_frn].strip() if en_frn < len(row) else ""
            carrier = classify_carrier(name, frn)
            if carrier:
                usi_carrier.setdefault(usi, (carrier, name))
            else:
                unmatched[usi] = name

        # Carriers run many local partnerships, such as "Chicago SMSA Limited Partnership", whose own name
        # doesn't say so. Their contact on the license does.
        by_contact: dict[tuple[str, str], int] = defaultdict(int)
        for usi, name in unmatched.items():
            if usi in contact_carrier and usi not in usi_carrier:
                usi_carrier[usi] = (contact_carrier[usi], name)
                by_contact[(contact_carrier[usi], name)] += 1
        for (carrier, name), count in sorted(by_contact.items()):
            print(f"    [contact] {carrier}: {name} ({count})")

        print(f"    matched carrier EN records: {len(usi_carrier)}")
        if not usi_carrier:
            return

        # 3. MK.dat: market code & channel block per license
        usi_market: dict[str, tuple[str, str]] = {}  # usi -> (market_code, channel_block)
        mk_usi = idx("MK", "unique_system_identifier", 1)
        mk_code = idx("MK", "market_code", 5)
        mk_block = idx("MK", "channel_block", 6)

        for row in read_dat("MK"):
            if len(row) <= mk_block:
                continue
            usi = row[mk_usi].strip()
            if usi not in usi_carrier:
                continue
            mcode = row[mk_code].strip().upper()
            cblock = row[mk_block].strip().upper()
            if mcode:
                usi_market[usi] = (mcode, cblock)

        # 4. LO.dat: site-based county names/states (used in Cellular / BRS / EBS when no MK market code)
        usi_lo_fips: dict[str, set[str]] = defaultdict(set)
        lo_usi = idx("LO", "unique_system_identifier", 1)
        lo_cnty_name = idx("LO", "location_county", 13)
        lo_state = idx("LO", "location_state", 14)
        # Build quick (county_upper, state) -> fips index for LO.dat fallback
        name_state_to_fips: dict[tuple[str, str], str] = {}
        for fips, meta in county_meta.items():
            cname = meta["name"].upper().replace(" COUNTY", "").replace(" PARISH", "").strip()
            name_state_to_fips[(cname, meta["state"].upper())] = fips

        for row in read_dat("LO"):
            if len(row) <= lo_state:
                continue
            usi = row[lo_usi].strip()
            if usi not in usi_carrier:
                continue
            cname = row[lo_cnty_name].strip().upper().replace(" COUNTY", "").replace(" PARISH", "")
            st = row[lo_state].strip().upper()
            fips = name_state_to_fips.get((cname, st))
            if fips:
                usi_lo_fips[usi].add(fips)

        # 5. MF.dat: exact market frequency intervals [lower_frequency, upper_frequency] in MHz
        usi_freqs: dict[str, list[tuple[float, float]]] = defaultdict(list)
        area_freqs: dict[tuple[str, str], list[tuple[float, float]]] = defaultdict(list)  # (usi, partition area)
        mf_usi = idx("MF", "unique_system_identifier", 1)
        mf_lo = idx("MF", "lower_frequency", 6)
        mf_hi = idx("MF", "upper_frequency", 7)

        for row in read_dat("MF"):
            if len(row) <= mf_hi:
                continue
            usi = row[mf_usi].strip()
            if usi not in usi_carrier:
                continue
            try:
                lo = float(row[mf_lo].strip())
                hi = float(row[mf_hi].strip())
                if hi > lo > 0:
                    usi_freqs[usi].append((lo, hi))
                    if row[5].strip():
                        area_freqs[(usi, row[5].strip())].append((lo, hi))
            except ValueError:
                continue

        # 6. FR.dat: site-based frequencies (for Cellular/BRS/EBS when MF.dat has no rows)
        fr_usi = idx("FR", "unique_system_identifier", 1)
        fr_lo = idx("FR", "freq_assigned", 10)
        fr_hi = idx("FR", "freq_upper_band", 11)
        for row in read_dat("FR"):
            if len(row) <= fr_hi:
                continue
            usi = row[fr_usi].strip()
            if usi not in usi_carrier or usi in usi_freqs:
                continue
            try:
                lo = float(row[fr_lo].strip())
                hi = float(row[fr_hi].strip())
                if hi > lo > 0:
                    usi_freqs[usi].append((lo, hi))
            except ValueError:
                continue

        # 6b. MP.dat / MC.dat: licenses that cover only part of a market, and the outlines of those parts
        partitions: dict[str, list[dict[str, str]]] = defaultdict(list)
        for row in read_dat("MP"):
            if len(row) > 9 and row[1].strip() in usi_carrier:
                partitions[row[1].strip()].append({
                    "market": row[5].strip().upper(),
                    "defined": row[6].strip(),
                    "excluded": row[8].strip().upper() == "E",
                    "area": row[9].strip(),
                    "defined_area": len(row) > 12 and row[12].strip().upper() == "D",
                })
        outlines = load_partition_outlines(read_dat("MC"), partitions) if partitions else {}

        # 7. Join everything per license and accumulate into county holdings
        pal_counter: dict[tuple[str, str], set[str]] = defaultdict(set)  # (fips, carrier) -> callsigns for CBRS PAL

        for usi, (carrier, _entity_name) in usi_carrier.items():
            callsign, rsc = active_hd[usi]
            mcode, cblock = usi_market.get(usi, ("", ""))

            # Resolve counties covered by this license
            fips_set: set[str] = set()
            if mcode:
                fips_set.update(market_to_fips.get(mcode, set()))
                if not fips_set:
                    # Direct county market code like "CNTY48201", "C48201", "D48201", or "48201"
                    direct = normalize_fips(mcode)
                    if direct and direct in county_meta:
                        fips_set.add(direct)
            if not fips_set and usi in usi_lo_fips:
                fips_set.update(usi_lo_fips[usi])

            if not fips_set:
                continue

            # Special handling for CBRS PAL (PL): each active county PAL license = 10 MHz TDD (up to 40 MHz per carrier)
            if rsc == "PL":
                for fips in fips_set:
                    pal_counter[(fips, carrier)].add(callsign)
                stats["licenses_mapped"] += 1
                continue

            intervals = list(usi_freqs.get(usi, []))
            if rsc == "CL" and (rsc, cblock[:1]) in CHANNEL_BLOCK_FALLBACK_MHZ:
                # Cellular site records list only some of the block, so use the whole 12.5+12.5 MHz block.
                intervals = CHANNEL_BLOCK_FALLBACK_MHZ[(rsc, cblock[:1])]
            elif not intervals and (rsc, cblock) in CHANNEL_BLOCK_FALLBACK_MHZ:
                intervals = CHANNEL_BLOCK_FALLBACK_MHZ[(rsc, cblock)]

            if not intervals:
                continue

            stats["licenses_mapped"] += 1
            for lo, hi, piece_fips in license_pieces(
                usi, intervals, fips_set, partitions.get(usi, []), area_freqs, outlines,
                market_to_fips, county_meta, county_points,
            ):
                mapped = map_interval_to_band(lo, hi, rsc)
                if not mapped:
                    continue
                bkey, blabel, bdup = mapped
                for fips in piece_fips:
                    entry = holdings[fips][carrier].setdefault(
                        bkey,
                        {
                            "band": blabel,
                            "duplex": bdup,
                            "intervals": [],
                            "markets": set(),
                            "callsigns": set(),
                        },
                    )
                    entry["intervals"].append((lo, hi))
                    if mcode:
                        entry["markets"].add(mcode)
                    if callsign and len(entry["callsigns"]) < 5:
                        entry["callsigns"].add(callsign)

        # Apply CBRS PAL counts (each distinct PAL callsign in a county = 10 MHz TDD, capped at 40 MHz)
        for (fips, carrier), calls in pal_counter.items():
            pal_mhz = min(len(calls) * 10.0, 40.0)
            entry = holdings[fips][carrier].setdefault(
                "B48_n48",
                {
                    "band": "B48 / n48 (3.5 GHz CBRS PAL)",
                    "duplex": "TDD",
                    "intervals": [],
                    "markets": set(),
                    "callsigns": set(),
                },
            )
            # Represent PALs as synthetic non-overlapping 10 MHz blocks in 3550-3620 MHz
            entry["intervals"].append((3550.0, 3550.0 + pal_mhz))
            entry["markets"].add(f"CNTY{fips}")
            for c in sorted(calls)[:4]:
                entry["callsigns"].add(c)


BAND_SORT_ORDER = [
    "B71_n71",
    "B12",
    "n29",
    "B13",
    "B14",
    "B5_n5",
    "B2_n25",
    "B66_n66",
    "n70",
    "B30",
    "B41_n41",
    "n77_DoD",
    "B48_n48",
    "n77_CBand",
    "n258",
    "n261",
    "n260",
    "mmWave",
]


def main() -> int:
    out_dir = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("counties")
    work_dir = Path("tools/.fcc_work")
    work_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)

    print("1. Discovering FCC ULS weekly download URLs & table schema...")
    uls_urls = discover_fcc_uls_urls()
    col_map = fetch_uls_column_map()

    print("2. Loading FCC Market Area -> County FIPS crosswalks...")
    market_to_fips, county_meta, county_points = load_market_to_county_crosswalks(work_dir)

    print("3. Downloading weekly FCC ULS wireless license zips...")
    zips: list[Path] = []
    for key in ("market", "cell", "brs"):
        url = uls_urls[key]
        dest = work_dir / f"uls_{key}.zip"
        try:
            http_download(url, dest)
            zips.append(dest)
        except Exception as exc:
            print(f"  [warn] Failed to download {key} ({url}): {exc}")

    if not zips:
        print("ERROR: No FCC ULS zip files downloaded.")
        return 1

    print("4. Parsing active carrier licenses and computing county spectrum holdings...")
    holdings: dict[str, dict[str, dict[str, dict[str, Any]]]] = defaultdict(
        lambda: defaultdict(dict)
    )
    stats = {"licenses_mapped": 0}
    for zp in zips:
        parse_uls_zip(zp, col_map, market_to_fips, county_meta, county_points, holdings, stats)

    # FirstNet Band 14 (758-768 / 788-798 MHz, 10+10 MHz nationwide) is licensed to FirstNet Authority & operated by AT&T
    for fips in county_meta.keys():
        if "B14" not in holdings[fips]["att"]:
            holdings[fips]["att"]["B14"] = {
                "band": "B14 (700 FirstNet)",
                "duplex": "FDD",
                "intervals": [(758.0, 768.0), (788.0, 798.0)],
                "markets": {"NWA255"},
                "callsigns": {"WQQE234"},
            }

    print(f"5. Writing per-state county JSON files to {out_dir}...")
    by_state: dict[str, dict[str, Any]] = defaultdict(dict)
    order_rank = {k: i for i, k in enumerate(BAND_SORT_ORDER)}

    for fips, carriers in sorted(holdings.items()):
        state_fips = fips[:2]
        meta = county_meta.get(fips, {})
        carriers_out: dict[str, Any] = {}

        for carrier_key in ("verizon", "att", "tmobile", "dish"):
            band_map = carriers.get(carrier_key)
            if not band_map:
                continue
            rows = []
            sub6_mhz = 0.0
            mmwave_mhz = 0.0
            for bkey, info in sorted(band_map.items(), key=lambda kv: order_rank.get(kv[0], 99)):
                total_mhz, mhz_label = compute_band_mhz(bkey, info["duplex"], info["intervals"])
                if total_mhz <= 0:
                    continue
                if bkey in ("n258", "n260", "n261", "mmWave"):
                    mmwave_mhz += total_mhz
                else:
                    sub6_mhz += total_mhz
                rows.append({
                    "k": bkey,
                    "b": info["band"],
                    "d": info["duplex"],
                    "m": total_mhz,
                    "l": mhz_label,
                    "mk": sorted(info["markets"])[:3],
                    "cs": sorted(info["callsigns"])[:3],
                })
            if rows:
                carriers_out[carrier_key] = {
                    "sub6": round(sub6_mhz, 1),
                    "mmw": round(mmwave_mhz, 1),
                    "bands": rows,
                }

        if carriers_out:
            by_state[state_fips][fips] = {
                "n": meta.get("name", f"County {fips}"),
                "s": meta.get("state", ""),
                "c": carriers_out,
            }

    now_iso = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d")
    total_counties = 0
    for state_fips, counties_dict in sorted(by_state.items()):
        total_counties += len(counties_dict)
        payload = {
            "v": 1,
            "updated": now_iso,
            "source": "FCC ULS Weekly Bulk Licenses",
            "stateFips": state_fips,
            "counties": counties_dict,
        }
        out_path = out_dir / f"{state_fips}.json"
        with open(out_path, "w", encoding="utf-8") as f:
            json.dump(payload, f, separators=(",", ":"))

    meta_payload = {
        "v": 1,
        "updated": now_iso,
        "source": "FCC ULS Weekly Bulk Licenses (l_market, l_cell, l_mdsitfs)",
        "counties": total_counties,
        "states": len(by_state),
        "licensesMapped": stats["licenses_mapped"],
    }
    with open(out_dir / "meta.json", "w", encoding="utf-8") as f:
        json.dump(meta_payload, f, indent=2)

    print(f"DONE! Generated {len(by_state)} state files covering {total_counties} counties ({stats['licenses_mapped']} license mappings).")
    if "48" in by_state and "48201" in by_state["48"]:
        print("Sample check — Harris County, TX (48201):")
        print(json.dumps(by_state["48"]["48201"], indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
