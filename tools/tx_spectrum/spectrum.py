"""Build per-county Texas spectrum holdings from FCC ULS public data.

    SPECTRUM_RAW=/path/to/raw python3 code/spectrum.py      # writes ../data/spectrum_tx.json

Inputs (all public FCC files, kept on this computer):
  fcc/raw/market/   l_market.zip unpacked (600/700/PCS/AWS/WCS/3.45/C-band/CBRS/mmWave)
  fcc/raw/cell/     l_cell.zip unpacked   (850 MHz cellular)
  fcc/raw/areas/    FCCCNTY2K.txt + FCC_PEA_website.xlsx (county <-> market tables)

Holdings are by licensee. Spectrum leases (ULS call signs starting with "L") are
kept separately so the page can say "leased to ...".
"""
import collections, csv, json, os, re, sys, zipfile, datetime
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import geo  # noqa: E402
import brs  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.environ.get('SPECTRUM_RAW') or os.path.join(HERE, 'raw')
OUT = os.path.join(os.path.dirname(HERE), 'data', 'spectrum_tx.json')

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
    ('25', '2.5 GHz BRS/EBS (n41)', set(), [], [], True),   # filled from fcc/brs.py
    ('cbrs', 'CBRS PAL 3.55 GHz (n48)', {'PL'}, [], [], True),
    ('345', '3.45 GHz (n77)', {'PK'}, [], [], True),
    ('cband', 'C-band 3.7 GHz (n77)', {'PM'}, [], [], True),
    ('mmw', 'mmWave 24-47 GHz', {'UU', 'TN', 'LD'}, [], [], True),
]
LOWBAND = {'600', '700', '850'}
BAND_ORDER = [b[0] for b in BANDS]
MIDBAND = {'pcs', 'aws', 'aws4', 'wcs', '25', 'cbrs', '345', 'cband'}

CARRIERS = [  # parent, licensee-name patterns
    ('AT&T', r'AT&T|FiberTower|New Cingular|Cingular|BellSouth|Cricket License|FirstNet|Leap Licenseco'),
    ('Verizon', r'Cellco|AirTouch Cellular|Verizon|Alltel|Straight Path|XO Holdings|Nextlink|GTE Mobilnet|Los Angeles SMSA|Southwestern Bell Wireless'),
    ('T-Mobile', r'T-Mobile|Nextel|Sprint|Clearwire|Omnipoint|Powertel|MetroPCS|Shentel|Horizon PCS|Mint Mobile|Fixed Wireless Holdings|Ka\'ena|NSAC|WBSY|TDI Acquisition|PCTV|American Telecasting|Wireless Broadband Services|People\'s Choice'),
    ('EchoStar', r'DISH|EchoStar|Gamma Acquisition|ParkerB|Manifest Wireless|American H Block|Weminuche|Northstar|SNR Wireless|American AWS-3|Wetterhorn'),
    ('US Cellular', r'United States Cellular|USCC|US Cellular|King Street Wireless'),
    ('Comcast', r'Comcast'),
    ('Charter', r'Charter|Spectrum Wireless Holdings|CCO Holdings'),
]
CARRIER_RE = [(c, re.compile(p, re.I)) for c, p in CARRIERS]


def carrier_of(name):
    for c, rx in CARRIER_RE:
        if rx.search(name or ''):
            return c
    return 'Other'


def rows(path):
    with open(path, encoding='latin-1') as f:
        for line in f:
            yield line.rstrip('\r\n').split('|')


def overlap(lo, hi, ranges):
    return sum(max(0.0, min(hi, b) - max(lo, a)) for a, b in ranges)


# ---------------------------------------------------------------- areas
def load_areas():
    cnty = {}
    with open(os.path.join(RAW, 'areas', 'FCCCNTY2K.txt'), encoding='latin-1') as f:
        for r in csv.DictReader(f):
            cnty[r['FIPS']] = r
    z = zipfile.ZipFile(os.path.join(RAW, 'areas', 'FCC_PEA_website.xlsx'))
    ss = [re.sub('<[^>]+>', '', s) for s in re.findall(r'<si>(.*?)</si>', z.read('xl/sharedStrings.xml').decode(), re.S)]
    x = z.read('xl/worksheets/sheet3.xml').decode()
    pea = {}
    for r in re.findall(r'<row[^>]*>(.*?)</row>', x, re.S)[1:]:
        cells = re.findall(r'<c r="([A-Z]+)\d+"([^>]*?)(?:/>|>(?:<f>.*?</f>)?<v>(.*?)</v></c>)', r)
        d = {c: (ss[int(v)] if 't="s"' in a else v) for c, a, v in cells}
        if d.get('A') and d.get('B'):
            pea[str(d['B']).zfill(5)] = int(float(d['A']))
    market = collections.defaultdict(set)   # 'CMA010' -> {fips}
    tx = {}
    for fips, r in cnty.items():
        if not fips.startswith('48'):
            continue
        tx[fips] = {'name': r['COUNTY'].strip(), 'pop2000': int(float(r['2KPOPULATION']))}
        for col, pre in [('CMA', 'CMA'), ('EA', 'BEA'), ('BTA', 'BTA'), ('MTA', 'MTA'), ('REA', 'REA'), ('EAG_700', 'EAG'), ('MEA', 'MEA')]:
            n = int(float(r[col] or 0))
            if n:
                # ULS numbers the six 700 MHz regions EAG701-EAG706; the county table numbers them 1-6
                market['%s%03d' % (pre, n + 700 if pre == 'EAG' else n)].add(fips)
        if fips in pea:
            market['PEA%03d' % pea[fips]].add(fips)
        market['D' + fips].add(fips)
    return tx, market


# ---------------------------------------------------------------- licenses
FIPS_RE = re.compile(r'\d{5}')


def load_licenses(folder, tx_markets, services):
    d = os.path.join(RAW, folder)
    hd = {}
    for p in rows(os.path.join(d, 'HD.dat')):
        if p[5] == 'A' and p[6] in services:
            hd[p[1]] = {'call': p[4], 'svc': p[6]}
    mk = collections.defaultdict(list)
    for p in rows(os.path.join(d, 'MK.dat')):
        if p[1] in hd:
            mk[p[1]].append((p[5], p[6]))
    keep = {i for i, ms in mk.items() if any(m in tx_markets for m, _ in ms)}
    name = {}
    for p in rows(os.path.join(d, 'EN.dat')):
        if p[1] in keep and p[5] == 'L':
            name[p[1]] = p[7]
    freq = collections.defaultdict(list)          # id -> [(lo, hi, seq)]
    if folder == 'market':
        for p in rows(os.path.join(d, 'MF.dat')):
            if p[1] in keep:
                try:
                    freq[p[1]].append((float(p[6]), float(p[7]), p[5].strip()))   # (lo, hi, partition area id)
                except (ValueError, IndexError):
                    pass
    part = collections.defaultdict(list)
    if os.path.exists(os.path.join(d, 'MP.dat')):
        for p in rows(os.path.join(d, 'MP.dat')):
            if p[1] in keep:
                part[p[1]].append({'mkt': p[5], 'defn': p[6], 'ie': p[8], 'area': (p[1], p[9]) if p[9] else '', 'du': p[12] if len(p) > 12 else '',
                                   'seq': (p[13] if len(p) > 13 else '').strip()})
    return [dict(hd[i], id=i, name=name.get(i, ''), markets=mk[i], freq=freq.get(i, []), part=part.get(i, []))
            for i in keep]


def load_polygons(area_ids):
    """FCC partition outlines (MC.dat): area id -> list of rings [(lon, lat)]."""
    polys = collections.defaultdict(lambda: collections.defaultdict(list))
    with open(os.path.join(RAW, 'market', 'MC.dat'), encoding='latin-1') as f:
        for line in f:
            p = line.rstrip('\r\n').split('|')
            if len(p) < 15 or (p[1], p[5]) not in area_ids:
                continue
            try:
                lat = int(p[7]) + int(p[8]) / 60 + float(p[9]) / 3600
                lon = int(p[11]) + int(p[12]) / 60 + float(p[13]) / 3600
            except ValueError:
                continue
            if p[10] == 'S':
                lat = -lat
            if p[14] != 'E':
                lon = -lon
            polys[(p[1], p[5])][p[15] if len(p) > 15 else '1'].append((int(p[6]), lon, lat))
    out = {}
    for aid, rings in polys.items():
        out[aid] = [[(x, y) for _, x, y in sorted(r)] for r in rings.values() if len(r) >= 3]
    return out


CELL_BLOCK = {  # 850 cellular, standard A/B blocks
    'A': [(824, 835), (845, 846.5), (869, 880), (890, 891.5)],
    'B': [(835, 845), (846.5, 849), (880, 890), (891.5, 894)],
}


class Placer:
    """Turns a license's market + partition records into {county: share of county covered}."""

    def __init__(self, tx, market, shapes, polygons):
        self.tx, self.market, self.polygons = tx, market, polygons
        self.samples = {f: geo.sample_points(shapes[f]['polys']) for f in tx if f in shapes}
        self.cache = {}

    def poly_cover(self, aid):
        if aid in self.cache:
            return self.cache[aid]
        rings = self.polygons.get(aid)
        res = {}
        if rings:
            x0, y0, x1, y1 = geo.bbox(rings)
            for f, pts in self.samples.items():
                hit = [geo.in_rings(x, y, rings) for x, y in pts if x0 <= x <= x1 and y0 <= y <= y1]
                n = sum(hit)
                if n:
                    res[f] = n / len(pts)
        self.cache[aid] = res if rings else None
        return self.cache[aid]

    def place(self, rows_, base):
        """rows_: partition rows of one piece. Returns ({fips: share}, uncertain)."""
        inc = collections.Counter(); exc = collections.Counter(); uncertain = False; any_inc = False
        for r in rows_:
            a = r['area']
            m = FIPS_RE.match(r.get('defn') or '')
            a_id = a[1] if a else ''
            if r['du'] == 'D' and m:                       # "48137: EDWARDS, TX" -> that county
                cov = {m.group(0): 1.0} if m.group(0) in self.tx else {}
            elif r['du'] == 'D' and r['mkt'] in self.market and a not in self.polygons:
                cov = {f: 1.0 for f in self.market[r['mkt']]}   # whole defined market
            elif r['du'] == 'D' and r['mkt'] and not r['mkt'] in self.market and a not in self.polygons:
                cov = {}                                    # a market outside Texas
            elif r['du'] == 'U' and FIPS_RE.fullmatch(a_id) and a_id in self.tx and a not in self.polygons:
                cov = {a_id: 1.0}
            else:
                cov = self.poly_cover(a) if a else None
                if cov is None:
                    if r['du'] == 'D' and r['mkt'] in self.market:
                        cov = {f: 1.0 for f in self.market[r['mkt']]}
                        uncertain = True
                    elif FIPS_RE.fullmatch(a_id) and a_id in self.tx:
                        cov = {a_id: 1.0}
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


def main():
    tx, market = load_areas()
    shapes = geo.topo_counties(os.path.join(RAW, 'areas', 'counties-10m.json'))
    svc_band = {}
    for key, label, svcs, dl, ul, tdd in BANDS:
        for s in svcs:
            svc_band[s] = key
    lic = load_licenses('market', market, set(svc_band) - {'CL'})
    need = {r['area'] for L in lic for r in L['part'] if r['area']}
    polygons = load_polygons(need)
    print('partition outlines loaded:', len(polygons), 'of', len(need))
    cell = load_licenses('cell', market, {'CL'})
    for c in cell:
        rng = []
        for m, blk in c['markets']:
            rng += [(a, b, '') for a, b in CELL_BLOCK.get(blk.strip()[:1], [])]
        c['freq'] = rng
    lic += cell
    for L in lic:   # CBRS PALs have no fixed channel; give each PAL its own 10 MHz slot so they add up
        if L['svc'] == 'PL':
            n = [int(m.group(1)) for _, blk in L['markets'] for m in [re.match(r'P(\d+)', blk or '')] if m]
            L['freq'] = [(3550 + 10 * (k - 1), 3560 + 10 * (k - 1), '') for k in n] or L['freq']
    placer = Placer(tx, market, shapes, polygons)

    bandinfo = {k: (dl, ul, tdd) for k, _, _, dl, ul, tdd in BANDS}
    hold = {f: collections.defaultdict(list) for f in tx}
    leases = {f: collections.defaultdict(list) for f in tx}
    stats = collections.Counter()
    for L in lic:
        band = svc_band[L['svc']]
        if not L['freq']:
            stats['no_freq'] += 1
            continue
        base = set()
        for m, _ in L['markets']:
            base |= market.get(m, set())
        is_lease = L['call'].startswith('L')
        blocks = ','.join(sorted({b for _, b in L['markets'] if b}))
        for fr, share, unc in pieces(L, placer, base):
            if sum(mhz(band, fr, bandinfo)) <= 0:
                continue
            stats['uncertain' if unc else 'placed'] += 1
            for f, v in share.items():
                if f not in tx or v < 0.5:
                    continue
                rec = {'name': L['name'], 'carrier': carrier_of(L['name']), 'block': blocks, 'freq': fr,
                       'partial': unc or v < 0.9}
                (leases if is_lease else hold)[f][band].append(rec)
        stats['lease' if is_lease else 'license'] += 1
    print('licenses touching Texas:', dict(stats))

    brs_res, brs_lic = brs.holdings(tx, market, shapes, carrier_of, geo.sample_points)
    EDU = 'Education & other licensees'

    def brs_who(name):
        c = carrier_of(name)
        return c if c != 'Other' else EDU

    counties = []
    for f, info in sorted(tx.items()):
        bands = {}
        for key, label, *_ in BANDS:
            H = hold[f].get(key, [])
            if not H and not leases[f].get(key):
                continue
            by = collections.defaultdict(lambda: {'freq': [], 'names': set(), 'blocks': set(), 'partial': False})
            for r in H:
                who = r['carrier'] if r['carrier'] != 'Other' else r['name']
                b = by[who]; b['freq'] += r['freq']; b['names'].add(r['name'])
                if r['block']:
                    b['blocks'].update(r['block'].split(','))
                b['partial'] |= r['partial']
            holders = []
            for who, v in by.items():
                d_, u_ = mhz(key, v['freq'], bandinfo)
                holders.append({'who': who, 'dl': round(d_, 1), 'ul': round(u_, 1),
                                'blocks': ', '.join(sorted(v['blocks'], key=lambda s: (len(s), s))),
                                'partial': v['partial'], 'names': sorted(v['names']),
                                'freq': [[round(a, 3), round(b, 3)] for a, b in merge(v['freq'])]})
            # the same frequencies held by two licensees in one county = the block is split
            # geographically inside the county (e.g. 850 MHz CGSAs). Flag it and share the MHz in totals.
            for h in holders:
                h['shared_with'] = sorted({o['who'] for o in holders if o is not h and any(
                    min(b1, b2) - max(a1, a2) > 0 for a1, b1 in h['freq'] for a2, b2 in o['freq'])})
            pts = sorted({x for h in holders for r in h['freq'] for x in r})
            share = collections.Counter()
            for a_, b_ in zip(pts, pts[1:]):
                own = [h for h in holders if any(r[0] <= a_ and b_ <= r[1] for r in h['freq'])]
                if own:
                    d_, u_ = mhz(key, [(a_, b_)], bandinfo)
                    for h in own:
                        share[h['who']] += (d_ + u_) / len(own)
            for h in holders:
                h['eff'] = round(share[h['who']], 2)
            holders.sort(key=lambda x: -(x['dl'] + x['ul']))
            m = collections.OrderedDict()
            for r in leases[f].get(key, []):
                to = r['carrier'] if r['carrier'] != 'Other' else r['name']
                owners = sorted({h['who'] for h in holders
                                 if any(min(b1, b2) - max(a1, a2) > 0 for a1, b1 in h['freq'] for a2, b2 in r['freq'])
                                 and h['who'] != to})
                k = (to, tuple(owners))
                d_, u_ = mhz(key, r['freq'], bandinfo)
                if k in m:
                    m[k]['_f'] += r['freq']; m[k]['partial'] |= r['partial']
                else:
                    m[k] = {'to': to, 'from': owners, '_f': list(r['freq']), 'partial': r['partial']}
            ls = []
            for v in m.values():
                d_, u_ = mhz(key, v.pop('_f'), bandinfo)
                v['dl'], v['ul'] = round(d_, 1), round(u_, 1)
                if v['from']:
                    ls.append(v)
            bands[key] = {'holders': holders, 'leases': ls}
        # ---- 2.5 GHz (approximate shares of the county) ----
        r25 = brs_res.get(f)
        if r25 and r25['by_lic']:
            hb = collections.defaultdict(lambda: {'m': 0.0, 'names': set(), 'partial': False})
            lb = collections.Counter()
            for i, m in r25['by_lic'].items():
                L = brs_lic[i]; who = brs_who(L['name'])
                hb[who]['m'] += m; hb[who]['names'].add(L['name']); hb[who]['partial'] |= i in r25['partial']
                for lname, v in r25['op'][i].items():
                    to = brs_who(lname)
                    if to != who:
                        lb[(who, to)] += v
            holders = [{'who': w, 'dl': round(v['m']), 'ul': 0.0, 'blocks': '', 'partial': v['partial'],
                        'names': sorted(v['names'])[:6] + (['and %d more' % (len(v['names']) - 6)] if len(v['names']) > 6 else []),
                        'shared_with': [], 'eff': round(v['m'], 2)} for w, v in hb.items() if v['m'] >= 0.5]
            holders.sort(key=lambda x: -x['eff'])
            bands['25'] = {'holders': holders, 'approx': True,
                           'leases': [{'to': t, 'from': [w], 'dl': round(v), 'ul': 0.0, 'partial': False}
                                      for (w, t), v in lb.most_common() if v >= 0.5]}
        tot = collections.Counter(); low = collections.Counter(); mid = collections.Counter()
        top = collections.Counter(); lop = collections.Counter(); mop = collections.Counter()
        for key, b in bands.items():
            if key == 'mmw':
                continue
            opb = collections.Counter()
            for h in b['holders']:
                t = h['eff']
                opb[h['who']] += t
                tot[h['who']] += t
                (low if key in LOWBAND else mid)[h['who']] += t
            # "company using it": move leased MHz from the licensee to the lessee
            for l in b['leases']:
                # only operator leases move spectrum; satellite (AST) and in-building/site leases don't
                if len(l['from']) == 1 and l['to'] in ('AT&T', 'Verizon', 'T-Mobile', 'EchoStar'):
                    amt = min(l['dl'] + l['ul'], opb[l['from'][0]])
                    opb[l['from'][0]] -= amt; opb[l['to']] += amt
            for k, v in opb.items():
                top[k] += v
                (lop if key in LOWBAND else mop)[k] += v
        clean = lambda c: {k: round(v, 1) for k, v in c.most_common() if v >= 0.05}
        order = list(BAND_ORDER)
        bands = {k: bands[k] for k in order if k in bands}
        counties.append({'fips': f, 'name': info['name'], 'pop2000': info['pop2000'], 'bands': bands,
                         'total': clean(tot), 'low': clean(low), 'mid': clean(mid),
                         'total_op': clean(top), 'low_op': clean(lop), 'mid_op': clean(mop)})
    # simplified outlines for the page map (Texas only, ~4 decimals)
    outline = {}
    for f, s in shapes.items():
        outline[f] = [[[[round(x, 4), round(y, 4)] for x, y in r] for r in p] for p in s['polys']]
    meta = {'source': 'FCC ULS public license data (l_market, l_cell, l_mdsitfs); FCC county/market tables; Census county outlines (us-atlas)',
            'uls_date': datetime.datetime.fromtimestamp(os.path.getmtime(os.path.join(RAW, 'market', 'HD.dat'))).strftime('%Y-%m-%d'),
            'bands': [{'key': k, 'label': l, 'tdd': t, 'low': k in LOWBAND, 'mid': k in MIDBAND} for k, l, _, _, _, t in BANDS]}
    json.dump({'meta': meta, 'counties': counties, 'outline': outline}, open(OUT, 'w'), separators=(',', ':'))
    print('wrote', OUT, os.path.getsize(OUT) // 1024, 'KB,', len(counties), 'counties')


if __name__ == '__main__':
    main()
