"""2.5 GHz (BRS/EBS, n41) holdings per county from l_mdsitfs.zip.

How the band is licensed:
  * Old site-based licenses (market codes starting with "P"): a 35-mile circle around a reference point. Where two
    circles on the same channels overlap, the FCC splits the overlap down the middle, so each point
    belongs to the nearest co-channel license within 35 miles.
  * BTA licenses (BRS) and county licenses (2020 EBS window / Auction 108) cover the white space
    that no circle covers on those channels.
  * Tribal-land licenses (TL) are skipped: their outlines aren't county-based.
  * Most EBS licenses are held by schools and leased to an operator (LL.dat links a license to its leases).
Each county is sampled on a grid, so results are approximate shares of the county.
"""
import collections

import numpy as np

LO_BAND, HI_BAND = 2496.0, 2690.0
R35 = 56.327  # km


def load(uls, market):
    act = {p[1]: p[4] for p in uls.rows('HD') if p[5] == 'A' and p[6] in ('BR', 'ED')}
    name = {p[1]: p[7] for p in uls.rows('EN') if p[1] in act and p[5] == 'L'}
    mk = collections.defaultdict(list)
    for p in uls.rows('MK'):
        if p[1] in act:
            mk[p[1]].append(p[5])
    freq = collections.defaultdict(list)
    for p in uls.rows('MF'):
        if p[1] in act:
            try:
                a, b = max(LO_BAND, float(p[6])), min(HI_BAND, float(p[7]))
            except ValueError:
                continue
            if b > a:
                freq[p[1]].append((a, b))
    loc = {}
    for p in uls.rows('LO'):
        if p[1] in act and p[1] not in loc and len(p) > 26 and p[19]:
            try:
                lat = int(p[19]) + int(p[20]) / 60 + float(p[21]) / 3600
                lon = int(p[23]) + int(p[24]) / 60 + float(p[25]) / 3600
            except ValueError:
                continue
            loc[p[1]] = (lon if p[26] == 'E' else -lon, -lat if p[22] == 'S' else lat)
    by_call = {cs: i for i, cs in act.items()}
    leases = collections.defaultdict(list)          # license -> [lease]
    for p in uls.rows('LL'):
        if len(p) > 6 and p[4] in by_call and p[5] in by_call:
            leases[by_call[p[4]]].append(by_call[p[5]])
    lic = {}
    for i, cs in act.items():
        if cs.startswith('L') or not freq.get(i):
            continue
        codes = mk.get(i, [])
        center = loc.get(i) if any(c.startswith('P') and not c.startswith('PEA') for c in codes) else None
        area = set() if center else set().union(*(market.get(c, set()) for c in codes))
        if center or area:
            lic[i] = {'name': name.get(i, ''), 'center': center, 'area': area, 'freq': freq[i],
                      'leases': [{'name': name.get(l, ''), 'freq': freq.get(l) or freq[i]} for l in leases.get(i, [])]}
    print('2.5 GHz: %d licenses, %d of them circles, %d with leases' % (
        len(lic), sum(1 for l in lic.values() if l['center']), sum(1 for l in lic.values() if l['leases'])))
    return lic


def holdings(uls, counties, market, n=8):
    """Return {fips: {'by_lic': {license: MHz}, 'op': {license: {lessee: MHz}}, 'partial': {license}}}, licenses."""
    lic = load(uls, market)
    cuts = sorted({x for L in lic.values() for r in L['freq'] for x in r} | {LO_BAND, HI_BAND})
    segs = [(a, b) for a, b in zip(cuts, cuts[1:]) if b - a > 1e-6]

    def covers(freq):
        return np.array([any(lo <= a + 1e-9 and b <= hi + 1e-9 for lo, hi in freq) for a, b in segs])

    cover = {i: covers(L['freq']) for i, L in lic.items()}
    lease_cover = {i: [(l['name'], covers(l['freq'])) for l in L['leases']] for i, L in lic.items()}
    circles = [i for i, L in lic.items() if L['center']]
    centers = np.radians(np.array([lic[i]['center'] for i in circles]))
    overlay = collections.defaultdict(list)   # fips -> [license]
    for i, L in lic.items():
        for f in L['area']:
            overlay[f].append(i)
    out = {}
    for f, c in counties.items():
        points = c['area'].sample(n)
        q = np.radians(points)[:, None, :]
        dx = (centers[None, :, 0] - q[:, :, 0]) * np.cos((centers[None, :, 1] + q[:, :, 1]) / 2)
        km = 6371.0 * np.hypot(dx, centers[None, :, 1] - q[:, :, 1])
        near = np.flatnonzero((km <= R35).any(axis=0))
        km = np.where(km[:, near] <= R35, km[:, near], np.inf)
        near_cover = np.array([cover[circles[k]] for k in near]) if len(near) else None
        mhz = collections.Counter()
        op = collections.defaultdict(collections.Counter)
        partial = set()
        for s, (a, b) in enumerate(segs):
            tally = collections.Counter()
            free = len(points)
            if near_cover is not None and near_cover[:, s].any():
                d = np.where(near_cover[:, s], km, np.inf)
                hit = np.isfinite(d.min(axis=1))
                for k, count in zip(*np.unique(d.argmin(axis=1)[hit], return_counts=True)):
                    tally[circles[near[k]]] += int(count)
                free -= int(hit.sum())
            if free:
                winner = next((i for i in overlay.get(f, []) if cover[i][s]), None)
                if winner:
                    tally[winner] += free
            for i, count in tally.items():
                share = count / len(points)
                mhz[i] += (b - a) * share
                if share < 0.95:
                    partial.add(i)
                lessee = next((name for name, lc in lease_cover[i] if lc[s]), None)
                if lessee is not None:
                    op[i][lessee] += (b - a) * share
        out[f] = {'by_lic': mhz, 'op': op, 'partial': partial}
    return out, lic
