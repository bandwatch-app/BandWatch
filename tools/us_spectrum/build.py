#!/usr/bin/env python3
"""Build spectrum holdings and leases for every US county from public FCC license data.

    python3 tools/us_spectrum/build.py WORK_DIR OUT_DIR     # writes OUT_DIR/48.json and so on

WORK_DIR holds what tools/build_fcc_county_spectrum.py downloads:
  uls_market.zip     600/700/PCS/AWS/WCS/3.45/C-band/CBRS/mmWave licenses
  uls_cell.zip       850 MHz cellular licenses
  uls_brs.zip        2.5 GHz licenses
  areapi_*.json      outlines of the FCC market areas

Holdings are by licensee. Spectrum leases (ULS call signs starting with "L") are kept separately, so the
app can add them to the company that uses them. Only what the four national carriers hold or lease is written.
"""
import collections
import datetime
import json
import os
import re
import sys
import zipfile

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import brs  # noqa: E402
import geo  # noqa: E402

# ---------------------------------------------------------------- bands
# (key, label, services, downlink ranges, uplink ranges, tdd)
BANDS = [
    ('600', '600 MHz (n71)', {'WT'}, [(617, 652)], [(663, 698)], False),
    ('700', '700 MHz (B12/13/14/29)', {'WY', 'WZ', 'WU'}, [(716, 746), (746, 757), (758, 768)], [(698, 716), (776, 787), (788, 798)], False),
    ('850', '850 MHz cellular (n5)', {'CL'}, [(869, 894)], [(824, 849)], False),
    ('pcs', 'PCS 1900 (n2/n25)', {'CW', 'CY'}, [(1930, 1995)], [(1850, 1915)], False),
    ('aws', 'AWS 1700/2100 (n66)', {'AW', 'AT'}, [(2110, 2180)], [(1695, 1780)], False),
    ('aws4', 'AWS-4 / H block', {'AD', 'AH'}, [(1995, 2000), (2180, 2200)], [(1915, 1920), (2000, 2020)], False),
    ('wcs', 'WCS 2.3 GHz (n30)', {'WS'}, [(2345, 2360)], [(2305, 2320)], False),  # C (2315-2320) and D (2345-2350) are unpaired
    ('25', '2.5 GHz BRS/EBS (n41)', set(), [], [], True),   # filled from brs.py
    ('cbrs', 'CBRS PAL 3.55 GHz (n48)', {'PL'}, [], [], True),
    ('345', '3.45 GHz (n77)', {'PK'}, [], [], True),
    ('cband', 'C-band 3.7 GHz (n77)', {'PM'}, [], [], True),
    ('mmw', 'mmWave 24-47 GHz', {'UU', 'TN', 'LD'}, [], [], True),
]

CARRIERS = [  # parent, licensee-name patterns
    ('AT&T', r'AT&T|FiberTower|Cingular|BellSouth|Alascom|Pacific Bell Wireless|Cricket License|FirstNet|Leap Licenseco'),
    ('Verizon', r'Cellco|AirTouch Cellular|Verizon|Alltel|GTE Wireless|Rural Cellular|NYNEX Mobile|Bell Atlantic Mobile|XO Communications|SpectrumCo|Straight Path|XO Holdings|Nextlink|GTE Mobilnet|Los Angeles SMSA|Southwestern Bell Wireless'),
    ('T-Mobile', r'T-Mobile|VoiceStream|Cook Inlet|SunCom Wireless|iWireless|ALDA Wireless|APC PCS|PhillieCo|Nextel|Sprint|Clearwire|Omnipoint|Powertel|MetroPCS|Shentel|Horizon PCS|Mint Mobile|Fixed Wireless Holdings|Ka\'ena|NSAC|WBSY|TDI Acquisition|PCTV|American Telecasting|Wireless Broadband Services|People\'s Choice'),
    ('EchoStar', r'\bDISH\b|EchoStar|Gamma Acquisition|ParkerB|Manifest Wireless|American H Block|Weminuche|Northstar Wireless|SNR Wireless|American AWS-3|Wetterhorn'),
    ('US Cellular', r'United States Cellular|USCC|US Cellular|King Street Wireless'),
    ('Comcast', r'\bComcast\b'),
    ('Charter', r'Charter Communications|Spectrum Wireless Holdings|CCO Holdings'),
]
CARRIER_RE = [(c, re.compile(p, re.I)) for c, p in CARRIERS]


def carrier_of(name):
    for c, rx in CARRIER_RE:
        if rx.search(name or ''):
            return c
    return 'Other'


NATIONAL = ('AT&T', 'Verizon', 'T-Mobile', 'EchoStar')


class Uls:
    """One weekly license file from the FCC. Fields are separated by "|" and counted from 0, the record type."""

    def __init__(self, path):
        self.zip = zipfile.ZipFile(path)
        self.names = {n.upper(): n for n in self.zip.namelist()}
        self.date = datetime.date(*self.zip.getinfo(self.names['HD.DAT']).date_time[:3]).isoformat()

    def rows(self, table):
        name = self.names.get(table + '.DAT')
        if name:
            with self.zip.open(name) as f:
                for line in f:
                    yield line.decode('latin-1').rstrip('\r\n').split('|')


def overlap(lo, hi, ranges):
    return sum(max(0.0, min(hi, b) - max(lo, a)) for a, b in ranges)


# ---------------------------------------------------------------- licenses
FIPS_RE = re.compile(r'\d{5}')


def load_licenses(uls, services):
    hd = {p[1]: {'call': p[4], 'svc': p[6]} for p in uls.rows('HD') if p[5] == 'A' and p[6] in services}
    mk = collections.defaultdict(list)
    for p in uls.rows('MK'):
        if p[1] in hd:
            mk[p[1]].append((p[5].strip().upper(), p[6].strip()))
    name, contact = {}, {}
    for p in uls.rows('EN'):
        if p[1] in mk:
            if p[5] == 'L':
                name[p[1]] = p[7]
            elif p[5] == 'CL' and carrier_of(p[7]) in NATIONAL:
                contact.setdefault(p[1], carrier_of(p[7]))
    freq = collections.defaultdict(list)          # id -> [(lo, hi, partition area id)]
    for p in uls.rows('MF'):
        if p[1] in mk:
            try:
                freq[p[1]].append((float(p[6]), float(p[7]), p[5].strip()))
            except (ValueError, IndexError):
                pass
    part = collections.defaultdict(list)
    for p in uls.rows('MP'):
        if p[1] in mk:
            part[p[1]].append({'mkt': p[5].strip().upper(), 'defn': p[6].strip(), 'ie': p[8].strip().upper(),
                               'area': (p[1], p[9].strip()) if p[9].strip() else '',
                               'du': p[12].strip().upper() if len(p) > 12 else ''})
    out = []
    by_contact = collections.Counter()
    for i, markets in mk.items():
        who = carrier_of(name.get(i, ''))
        if who == 'Other' and i in contact and not hd[i]['call'].startswith('L'):
            # Carriers run many local partnerships, such as "Chicago SMSA Limited Partnership", whose own name
            # doesn't say so. Their contact on the license does.
            who = contact[i]
            by_contact[who, name.get(i, '').upper()] += 1
        out.append(dict(hd[i], id=i, name=name.get(i, ''), carrier=who, markets=markets,
                        freq=freq.get(i, []), part=part.get(i, [])))
    for (who, licensee), n in sorted(by_contact.items()):
        print('  [contact] %s: %s (%d)' % (who, licensee, n))
    return out


def load_outlines(uls, area_ids):
    """FCC partition outlines (MC.dat): area id -> Area."""
    polys = collections.defaultdict(lambda: collections.defaultdict(list))
    for p in uls.rows('MC'):
        if len(p) < 15 or (p[1], p[5].strip()) not in area_ids:
            continue
        try:
            lat = int(p[7]) + int(p[8]) / 60 + float(p[9]) / 3600
            lon = int(p[11]) + int(p[12]) / 60 + float(p[13]) / 3600
            seq = int(p[6])
        except ValueError:
            continue
        polys[(p[1], p[5].strip())][p[15] if len(p) > 15 else '1'].append(
            (seq, lon if p[14] == 'E' else -lon, -lat if p[10] == 'S' else lat))
    out = {}
    for aid, rings in polys.items():
        rings = [[(x, y) for _, x, y in sorted(r)] for r in rings.values() if len(r) >= 3]
        if rings:
            out[aid] = geo.Area(rings)
    return out


CELL_BLOCK = {  # 850 cellular, standard A/B blocks
    'A': [(824, 835), (845, 846.5), (869, 880), (890, 891.5)],
    'B': [(835, 845), (846.5, 849), (880, 890), (891.5, 894)],
}


class Placer:
    """Turns a license's market + partition records into {county: share of county covered}."""

    def __init__(self, counties, market, outlines):
        self.counties, self.market, self.outlines = counties, market, outlines
        self.samples = {f: c['area'].sample() for f, c in counties.items()}
        self.fips = list(counties)
        self.boxes = np.array([[a.x0, a.y0, a.x1, a.y1] for a in (counties[f]['area'] for f in self.fips)])
        self.cache = {}

    def county(self, fips):
        """A county named by its code, with any renamed or newer counties that stand for it."""
        return {f: 1.0 for f in self.market.get('CNTY' + fips, ())}

    def outline_cover(self, aid):
        if aid not in self.cache:
            area = self.outlines.get(aid)
            res = None
            if area:
                b = self.boxes
                near = (b[:, 0] <= area.x1) & (b[:, 2] >= area.x0) & (b[:, 1] <= area.y1) & (b[:, 3] >= area.y0)
                res = {}
                for k in np.flatnonzero(near):
                    share = float(area.contains(self.samples[self.fips[k]]).mean())
                    if share:
                        res[self.fips[k]] = share
            self.cache[aid] = res
        return self.cache[aid]

    def place(self, rows_, base):
        """rows_: partition rows of one piece. Returns ({fips: share}, uncertain)."""
        inc = collections.Counter(); exc = collections.Counter(); uncertain = False; any_inc = False
        for r in rows_:
            a = r['area']
            m = FIPS_RE.match(r.get('defn') or '')
            a_id = a[1] if a else ''
            if r['du'] == 'D' and m:                       # "48137: EDWARDS, TX" -> that county
                cov = self.county(m.group(0))
            elif r['du'] == 'D' and r['mkt'] in self.market and a not in self.outlines:
                cov = {f: 1.0 for f in self.market[r['mkt']]}   # whole defined market
            elif r['du'] == 'D' and r['mkt'] and not r['mkt'] in self.market and a not in self.outlines:
                cov = {}                                    # a market the FCC layers don't have
            elif r['du'] == 'U' and FIPS_RE.fullmatch(a_id) and self.county(a_id) and a not in self.outlines:
                cov = self.county(a_id)
            else:
                cov = self.outline_cover(a) if a else None
                if cov is None:
                    if r['du'] == 'D' and r['mkt'] in self.market:
                        cov = {f: 1.0 for f in self.market[r['mkt']]}
                        uncertain = True
                    elif FIPS_RE.fullmatch(a_id) and self.county(a_id):
                        cov = self.county(a_id)
                    else:
                        cov = {}
                        uncertain = True
            tgt = exc if r['ie'] == 'E' else inc
            if r['ie'] != 'E':
                any_inc = True
            for f, v in cov.items():
                tgt[f] = min(1.0, tgt[f] + v)
        if not any_inc:
            inc = collections.Counter({f: 1.0 for f in base})
        share = {}
        for f, v in inc.items():
            v = max(0.0, v - exc.get(f, 0.0))
            if v > 0:
                share[f] = v
        return share, uncertain


def pieces(L, placer, base):
    """Split a license into (freq ranges, {county: share}, uncertain) pieces.

    MP rows: 'I' rows list the areas a license covers, 'E' rows cut areas out.
    MF rows carry the partition area id, so disaggregated pieces get their own frequencies.
    """
    allf = [(a, b) for a, b, *_ in L['freq']]
    if not L['part']:
        return [(allf, {f: 1.0 for f in base}, False)]
    by_area = collections.defaultdict(list)
    for r in L['part']:
        by_area[r['area']].append(r)
    fq = collections.defaultdict(list)
    for a, b, *k in L['freq']:
        fq[(L['id'], k[0]) if k and k[0] else ''].append((a, b))
    exc = [r for r in L['part'] if r['ie'] == 'E']
    inc_areas = [k for k, rs in by_area.items() if any(r['ie'] != 'E' for r in rs)]
    if not inc_areas:
        share, unc = placer.place(exc, base)
        return [(allf, share, unc)]
    out = []
    for k in inc_areas:
        fr = fq.get(k) or allf
        rows_ = [r for r in by_area[k] if r['ie'] != 'E'] + [r for r in exc
                 if any(min(b1, b2) - max(a1, a2) > 0 for a1, b1 in fq.get(r['area'], allf) for a2, b2 in fr)]
        share, unc = placer.place(rows_, base)
        out.append((fr, share, unc))
    return out


def merge(ranges):
    out = []
    for a, b in sorted(ranges):
        if out and a <= out[-1][1] + 1e-9:
            out[-1][1] = max(out[-1][1], b)
        else:
            out.append([a, b])
    return out


def mhz(band_key, ranges, bandinfo):
    dl, ul, tdd = bandinfo[band_key]
    rs = merge(ranges)
    if tdd:
        return sum(b - a for a, b in rs), 0.0
    d = sum(overlap(a, b, dl) for a, b in rs); u = sum(overlap(a, b, ul) for a, b in rs)
    return d, u


def subtract(ranges, taken):
    """The parts of ranges that aren't in taken."""
    out = [tuple(r) for r in merge(ranges)]
    for lo, hi in taken:
        out = [piece for a, b in out for piece in ((a, min(b, lo)), (max(a, hi), b)) if piece[1] - piece[0] > 1e-6]
    return out


def overlaps(first, second):
    return any(min(b1, b2) - max(a1, a2) > 1e-6 for a1, b1 in first for a2, b2 in second)


def band_holdings(key, held, leased, bandinfo):
    """One band in one county: who holds it, and what the national carriers lease on top of that."""
    by = collections.defaultdict(lambda: {'freq': [], 'names': set(), 'blocks': set(), 'partial': False})
    for r in held:
        h = by[r['who']]
        h['freq'] += r['freq']
        h['names'].add(r['name'])
        h['blocks'].update(b for b in r['block'].split(',') if b)
        h['partial'] |= r['partial']
    holders = []
    for who, v in by.items():
        freq = merge(v['freq'])
        dl, ul = mhz(key, freq, bandinfo)
        # The same frequencies held by two licensees in one county: the block is split inside the county.
        shared = sorted(o for o, w in by.items() if o != who and overlaps(freq, w['freq']))
        holders.append({'who': who, 'dl': round(dl, 1), 'ul': round(ul, 1),
                        'blocks': ', '.join(sorted(v['blocks'], key=lambda s: (len(s), s))), 'partial': v['partial'],
                        'names': sorted(v['names'])[:6], 'freq': [[round(a, 3), round(b, 3)] for a, b in freq],
                        'shared_with': shared[:4]})
    holders.sort(key=lambda h: -(h['dl'] + h['ul']))

    # A carrier can hold a block in one part of a county and lease it in another, or lease it from several
    # licensees. Count each frequency once.
    usable = {who: list(v['freq']) for who, v in by.items()}
    leases = {}
    for r in sorted(leased, key=lambda r: r['partial']):
        to = r['who']
        owners = tuple(sorted(o for o, v in by.items() if o != to and overlaps(r['freq'], v['freq'])))
        extra = subtract(r['freq'], usable.get(to, []))
        if not owners or not extra:
            continue
        usable.setdefault(to, []).extend(extra)
        lease = leases.setdefault((to, owners), {'freq': [], 'partial': False})
        lease['freq'] += extra
        lease['partial'] |= r['partial']
    out = []
    for (to, owners), v in leases.items():
        dl, ul = mhz(key, v['freq'], bandinfo)
        if dl + ul > 0.05:
            out.append({'to': to, 'from': list(owners), 'dl': round(dl, 1), 'ul': round(ul, 1),
                        'partial': v['partial'], 'freq': [[round(a, 3), round(b, 3)] for a, b in merge(v['freq'])]})
    return {'holders': holders, 'leases': out}


SCHOOLS = 'schools and others'


def brs_holdings(result, licenses):
    """2.5 GHz in one county, as approximate shares of the county."""
    def who(name):
        c = carrier_of(name)
        return c if c != 'Other' else SCHOOLS

    held = collections.defaultdict(lambda: {'mhz': 0.0, 'names': set(), 'partial': False})
    leased = collections.Counter()
    for i, m in result['by_lic'].items():
        owner = who(licenses[i]['name'])
        held[owner]['mhz'] += m
        held[owner]['names'].add(licenses[i]['name'])
        held[owner]['partial'] |= i in result['partial']
        for lessee, v in result['op'][i].items():
            if who(lessee) not in (owner, SCHOOLS):
                leased[owner, who(lessee)] += v
    holders = [{'who': w, 'dl': round(v['mhz']), 'ul': 0.0, 'blocks': '', 'partial': v['partial'],
                'names': sorted(v['names'])[:6], 'shared_with': []} for w, v in held.items() if v['mhz'] >= 0.5]
    holders.sort(key=lambda h: -h['dl'])
    return {'holders': holders, 'approx': True,
            'leases': [{'to': to, 'from': [owner], 'dl': round(v), 'ul': 0.0, 'partial': False}
                       for (owner, to), v in leased.most_common() if v >= 0.5]}


def national_only(band):
    """Leaves out holders and leases the app doesn't show."""
    band = dict(band, holders=[h for h in band['holders'] if h['who'] in NATIONAL],
                leases=[l for l in band['leases'] if l['to'] in NATIONAL or set(l['from']) & set(NATIONAL)])
    return band if band['holders'] or band['leases'] else None


def main():
    work, out_dir = sys.argv[1:3]
    counties = geo.load_counties(work)
    market = geo.load_markets(work, counties)
    market_uls = Uls(os.path.join(work, 'uls_market.zip'))

    svc_band = {s: key for key, _, svcs, *_ in BANDS for s in svcs}
    lic = load_licenses(market_uls, set(svc_band) - {'CL'})
    need = {r['area'] for L in lic for r in L['part'] if r['area']}
    outlines = load_outlines(market_uls, need)
    print('partition outlines: %d of %d' % (len(outlines), len(need)))
    cell = load_licenses(Uls(os.path.join(work, 'uls_cell.zip')), {'CL'})
    for c in cell:
        c['freq'] = [(a, b, '') for _, blk in c['markets'] for a, b in CELL_BLOCK.get(blk[:1], [])]
    lic += cell
    for L in lic:   # CBRS PALs have no fixed channel; give each PAL its own 10 MHz slot so they add up
        if L['svc'] == 'PL':
            n = [int(m.group(1)) for _, blk in L['markets'] for m in [re.match(r'P(\d+)', blk)] if m]
            L['freq'] = [(3550 + 10 * (k - 1), 3560 + 10 * (k - 1), '') for k in n] or L['freq']

    placer = Placer(counties, market, outlines)
    bandinfo = {k: (dl, ul, tdd) for k, _, _, dl, ul, tdd in BANDS}
    hold = collections.defaultdict(lambda: collections.defaultdict(list))
    lease = collections.defaultdict(lambda: collections.defaultdict(list))
    stats = collections.Counter()
    unknown = collections.Counter()
    for L in lic:
        band = svc_band[L['svc']]
        if not L['freq']:
            stats['no frequencies'] += 1
            continue
        for m, _ in L['markets']:
            if m not in market:
                unknown[m] += 1
        base = set().union(*(market.get(m, set()) for m, _ in L['markets']))
        is_lease = L['call'].startswith('L')
        blocks = ','.join(sorted({b for _, b in L['markets'] if b}))
        who = L['carrier'] if L['carrier'] != 'Other' else L['name']
        for freq, share, uncertain in pieces(L, placer, base):
            if sum(mhz(band, freq, bandinfo)) <= 0:
                continue
            stats['uncertain' if uncertain else 'placed'] += 1
            for f, v in share.items():
                if v >= 0.5:
                    (lease if is_lease else hold)[f][band].append(
                        {'name': L['name'], 'who': who, 'block': blocks, 'freq': freq, 'partial': uncertain or v < 0.9})
        stats['leases' if is_lease else 'licenses'] += 1
    print('licenses:', dict(stats))
    print('markets not placed:', dict(unknown.most_common(20)))

    brs_result, brs_licenses = brs.holdings(Uls(os.path.join(work, 'uls_brs.zip')), counties, market)
    states = collections.defaultdict(list)
    for f, info in counties.items():
        bands = {}
        for key, *_ in BANDS:
            band = brs_holdings(brs_result[f], brs_licenses) if key == '25' else \
                band_holdings(key, hold[f][key], lease[f][key], bandinfo)
            band = national_only(band)
            if band:
                bands[key] = band
        states[f[:2]].append({'fips': f, 'name': info['name'], 'state': info['state'], 'bands': bands})
    index = {c['fips']: c for cs in states.values() for c in cs}
    for old, new in geo.RENAMED.items():
        states[old[:2]].append(dict(index[new], fips=old))

    os.makedirs(out_dir, exist_ok=True)
    meta = {'source': 'FCC ULS weekly license files', 'uls_date': market_uls.date,
            'bands': [{'key': k, 'label': l, 'tdd': t} for k, l, _, _, _, t in BANDS]}
    for state, cs in sorted(states.items()):
        with open(os.path.join(out_dir, state + '.json'), 'w') as f:
            json.dump({'meta': meta, 'counties': sorted(cs, key=lambda c: c['fips'])}, f, separators=(',', ':'))
    print('wrote %d states, %d counties, data from %s' % (len(states), sum(map(len, states.values())), market_uls.date))


if __name__ == '__main__':
    main()
