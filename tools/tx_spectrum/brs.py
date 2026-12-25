"""2.5 GHz (BRS/EBS, n41) holdings per Texas county from fcc/raw/brs (l_mdsitfs.zip).

How the band is licensed:
  * Old site-based licenses ("P35 GSA"): a 35-mile circle around a reference point. Where two
    circles on the same channels overlap, the FCC splits the overlap down the middle, so each point
    belongs to the nearest co-channel license within 35 miles.
  * BTA licenses (BRS) and county licenses (2020 EBS window / Auction 108) cover the white space
    that no circle covers on those channels.
  * Tribal-land licenses (TL) are skipped: their outlines aren't county-based.
  * Most EBS licenses are held by schools and leased to an operator (ll.dat links a license to its leases).
Each county is sampled on a grid, so results are approximate shares of the county.
"""
import collections, math, os

RAW = os.path.join(os.environ.get('SPECTRUM_RAW') or os.path.join(os.path.dirname(os.path.abspath(__file__)), 'raw'), 'brs')
LO_BAND, HI_BAND = 2496.0, 2690.0
R35 = 56.327  # km


def _rows(name):
    with open(os.path.join(RAW, name), encoding='latin-1') as f:
        for line in f:
            yield line.rstrip('\r\n').split('|')


def _km(a, b):
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    y = math.radians(b[0] - a[0])
    return 6371.0 * math.hypot(x, y)


def load(market):
    act = {}
    for p in _rows('HD.dat'):
        if p[5] == 'A' and p[6] in ('BR', 'ED'):
            act[p[1]] = p[4]
    name = {}
    for p in _rows('EN.dat'):
        if p[1] in act and p[5] == 'L':
            name[p[1]] = p[7]
    mk = collections.defaultdict(list)
    for p in _rows('MK.dat'):
        if p[1] in act:
            mk[p[1]].append(p[5])
    freq = collections.defaultdict(list)
    for p in _rows('MF.dat'):
        if p[1] in act:
            try:
                a, b = max(LO_BAND, float(p[6])), min(HI_BAND, float(p[7]))
            except ValueError:
                continue
            if b > a:
                freq[p[1]].append((a, b))
    loc = {}
    for p in _rows('LO.dat'):
        if p[1] in act and p[1] not in loc and len(p) > 26 and p[19]:
            try:
                lat = int(p[19]) + int(p[20]) / 60 + float(p[21]) / 3600
                lon = int(p[23]) + int(p[24]) / 60 + float(p[25]) / 3600
            except ValueError:
                continue
            loc[p[1]] = (-lat if p[22] == 'S' else lat, -lon if p[26] != 'E' else lon)
    by_call = {cs: i for i, cs in act.items()}
    leases = collections.defaultdict(list)          # licensor usi -> [lease usi]
    for p in _rows('ll.dat'):
        if len(p) > 6 and p[4] in by_call and p[5] in by_call:
            leases[by_call[p[4]]].append(by_call[p[5]])
    lic = {}
    for i, cs in act.items():
        if cs.startswith('L') or not freq.get(i):
            continue
        codes = mk.get(i, [])
        kind = None; area = set(); center = None
        if any(c.startswith('P') for c in codes) and i in loc:
            kind, center = 'gsa', loc[i]
            if not (24 < center[0] < 38.5 and -108.5 < center[1] < -92):
                continue
        else:
            for c in codes:
                area |= market.get(c, set())
            if area:
                kind = 'overlay'
        if kind:
            lic[i] = {'call': cs, 'name': name.get(i, ''), 'kind': kind, 'center': center, 'area': area,
                      'freq': freq[i],
                      'leases': [{'name': name.get(l, ''), 'freq': freq.get(l) or freq[i]} for l in leases.get(i, [])]}
    return lic


def holdings(tx, market, shapes, carrier_of, sample_points, n=8):
    """Return {fips: {'by_lic': {usi: mhz}, 'op': {usi: [(lessee, mhz)]}, 'partial': set(usi)}}, lic."""
    lic = load(market)
    pts = {f: sample_points(shapes[f]['polys'], n) for f in tx if f in shapes}
    gsa = [i for i, L in lic.items() if L['kind'] == 'gsa']
    cuts = sorted({x for L in lic.values() for r in L['freq'] for x in r} | {LO_BAND, HI_BAND})
    segs = [(a, b) for a, b in zip(cuts, cuts[1:]) if b - a > 1e-6]
    cover = {i: [any(r[0] <= a + 1e-9 and b <= r[1] + 1e-9 for r in L['freq']) for a, b in segs] for i, L in lic.items()}
    overlay = collections.defaultdict(list)   # fips -> [usi]
    for i, L in lic.items():
        if L['kind'] == 'overlay':
            for f in L['area']:
                overlay[f].append(i)
    out = {}
    for f, P in pts.items():
        # (lat, lon) points; candidate circles within 35 miles of each point
        cands = []
        for x, y in P:
            q = (y, x)
            near = sorted((d, i) for i in gsa for d in [_km(q, lic[i]['center'])] if d <= R35)
            cands.append(near)
        mhz = collections.Counter(); op = collections.defaultdict(collections.Counter); frac_seen = collections.defaultdict(list)
        for s, (a, b) in enumerate(segs):
            tally = collections.Counter()
            for near in cands:
                win = next((i for d, i in near if cover[i][s]), None)
                if win is None:
                    win = next((i for i in overlay.get(f, []) if cover[i][s]), None)
                if win:
                    tally[win] += 1
            for i, k in tally.items():
                share = k / len(cands)
                mhz[i] += (b - a) * share
                frac_seen[i].append(share)
                for l in lic[i]['leases']:
                    if any(r[0] <= a + 1e-9 and b <= r[1] + 1e-9 for r in l['freq']):
                        op[i][l['name']] += (b - a) * share
                        break
        out[f] = {'by_lic': mhz, 'op': op,
                  'partial': {i for i, v in frac_seen.items() if min(v) < 0.95}}
    return out, lic
