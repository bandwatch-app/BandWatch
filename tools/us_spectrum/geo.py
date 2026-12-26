"""County shapes, point-in-polygon tests, and which counties each FCC market area covers."""
import collections
import gzip
import json
import os

import numpy as np

REPO = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
ASSETS = os.path.join(REPO, 'app', 'src', 'main', 'assets')

# Counties that were renamed or merged. The app still lists the old code, so it gets the new county's data.
RENAMED = {'02270': '02158', '46113': '46102', '51515': '51019'}
# (layer file, prefix in license records, number added to the layer's id)
MARKET_LAYERS = [('pea', 'PEA', 0), ('cma', 'CMA', 0), ('ea', 'BEA', 0), ('bta', 'BTA', 0), ('mta', 'MTA', 0),
                 ('mea', 'MEA', 0), ('reag', 'REA', 0),
                 # The license records number the six 700 MHz regions 701-706; the layer numbers them 1-6.
                 ('eag', 'EAG', 700)]


class Area:
    """A shape made of rings [(lon, lat), ...]. Holes are rings too."""

    def __init__(self, rings):
        self.start = np.concatenate([np.asarray(r, float) for r in rings])
        self.end = np.concatenate([np.roll(np.asarray(r, float), -1, axis=0) for r in rings])
        self.x0, self.y0 = self.start.min(axis=0)
        self.x1, self.y1 = self.start.max(axis=0)

    def overlaps(self, other):
        return self.x0 <= other.x1 and other.x0 <= self.x1 and self.y0 <= other.y1 and other.y0 <= self.y1

    def contains(self, points):
        """Even-odd test. points: array of (lon, lat). Returns a bool array."""
        x, y = points[:, 0:1], points[:, 1:2]
        (xa, ya), (xb, yb) = self.start.T, self.end.T
        crosses = (ya > y) != (yb > y)
        with np.errstate(divide='ignore', invalid='ignore'):
            at = (xb - xa) * (y - ya) / (yb - ya) + xa
        return (np.sum(crosses & (x < at), axis=1) % 2).astype(bool)

    def sample(self, n=10):
        """About n x n grid points, kept if they are inside. Tiny or thin shapes get a finer grid."""
        for size in (n, 4 * n, 16 * n):
            steps = (np.arange(size) + .5) / size
            gx, gy = np.meshgrid(self.x0 + steps * (self.x1 - self.x0), self.y0 + steps * (self.y1 - self.y0))
            grid = np.column_stack([gx.ravel(), gy.ravel()])
            inside = grid[self.contains(grid)]
            if len(inside) >= 5:
                return inside
        return np.array([[(self.x0 + self.x1) / 2, (self.y0 + self.y1) / 2]])


def _geojson(path):
    for feature in json.load(open(path))['features']:
        g = feature['geometry']
        polygons = g['coordinates'] if g['type'] == 'MultiPolygon' else [g['coordinates']]
        yield str(feature['properties']['id']), [ring for p in polygons for ring in p if len(ring) >= 3]


def load_counties(work):
    """{fips: {'name', 'state', 'area'}} for every county the app lists, apart from RENAMED."""
    shapes = {}
    for fips, rings in _geojson(os.path.join(work, 'areapi_county.json')):
        shapes[fips.zfill(5)] = rings
    folder = os.path.join(ASSETS, 'county_shapes')
    for name in sorted(os.listdir(folder)):   # the outlines on the app's map come first
        for line in gzip.open(os.path.join(folder, name), 'rt').read().splitlines():
            fips, rings = line.split('\t')
            shapes[fips] = [np.cumsum(np.array(r.split(), int).reshape(-1, 2), axis=0) / 10_000 for r in rings.split('|')]
    # The far Aleutians are past the 180th meridian, where the FCC layers use positive longitudes. Skip those islands.
    shapes['02016'] = [r for r in shapes['02016'] if np.asarray(r)[:, 0].min() > -180]
    counties = {}
    with gzip.open(os.path.join(ASSETS, 'us_county_index.tsv.gz'), 'rt') as f:
        for line in f:
            fips, name, state = line.rstrip('\n').split('\t')
            if fips not in RENAMED:
                counties[fips] = {'name': name, 'state': state, 'area': Area(shapes[fips])}
    return counties


def load_markets(work, counties):
    """{'PEA010': {fips, ...}}. FCC markets are made of whole counties, so a few points decide each one."""
    markets = collections.defaultdict(set)
    points = {f: c['area'].sample(6) for f, c in counties.items()}
    for layer, prefix, offset in MARKET_LAYERS:
        areas = [(int(i), Area(rings)) for i, rings in _geojson(os.path.join(work, 'areapi_%s.json' % layer)) if rings]
        missing = []
        for fips, c in counties.items():
            hits = [(int(a.contains(points[fips]).sum()), i) for i, a in areas if a.overlaps(c['area'])]
            best = max(hits, default=(0, 0))
            if best[0]:
                markets['%s%03d' % (prefix, best[1] + offset)].add(fips)
            else:
                missing.append(fips)
        print('%s: %d of %d counties placed%s' % (prefix, len(counties) - len(missing), len(counties),
                                                  ', missing ' + ' '.join(missing[:12]) if missing else ''))
    for fips in counties:
        for prefix in ('D', 'C', 'CNTY'):
            markets[prefix + fips].add(fips)
    for old, new in RENAMED.items():
        for prefix in ('D', 'C', 'CNTY'):
            markets[prefix + old].add(new)
    # The FCC still licenses by Connecticut's old counties. Each newer planning region gets the licenses of
    # the old county that most of it lies in.
    old_counties = [f for f in counties if f.startswith('090')]
    for region in [f for f in counties if f.startswith('091')]:
        old = max(old_counties, key=lambda f: int(counties[f]['area'].contains(points[region]).sum()))
        for prefix in ('D', 'C', 'CNTY'):
            markets[prefix + old].add(region)
    return markets
