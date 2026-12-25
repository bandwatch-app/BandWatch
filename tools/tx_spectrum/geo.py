"""Small geometry helpers: TopoJSON county decode, point-in-polygon, county sample points."""
import json


def topo_counties(path, state='48'):
    t = json.load(open(path))
    sx, sy = t['transform']['scale']; tx_, ty = t['transform']['translate']
    arcs = []
    for arc in t['arcs']:
        x = y = 0; pts = []
        for dx, dy in arc:
            x += dx; y += dy
            pts.append((x * sx + tx_, y * sy + ty))
        arcs.append(pts)

    def ring(idx):
        out = []
        for i in idx:
            a = arcs[i] if i >= 0 else arcs[~i][::-1]
            out.extend(a if not out else a[1:])
        return out

    res = {}
    for g in t['objects']['counties']['geometries']:
        if not str(g.get('id', '')).startswith(state):
            continue
        polys = g['arcs'] if g['type'] == 'MultiPolygon' else [g['arcs']]
        res[g['id']] = {'name': g['properties']['name'], 'polys': [[ring(r) for r in p] for p in polys]}
    return res


def in_rings(x, y, rings):
    """Even-odd test across all rings (handles holes)."""
    inside = False
    for r in rings:
        n = len(r); j = n - 1
        for i in range(n):
            xi, yi = r[i]; xj, yj = r[j]
            if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / ((yj - yi) or 1e-12) + xi:
                inside = not inside
            j = i
    return inside


def bbox(rings):
    xs = [p[0] for r in rings for p in r]; ys = [p[1] for r in rings for p in r]
    return min(xs), min(ys), max(xs), max(ys)


def sample_points(polys, n=10):
    """~n x n grid over the bbox, kept if inside the county."""
    rings = [r for p in polys for r in p]
    x0, y0, x1, y1 = bbox(rings)
    pts = []
    for i in range(n):
        for j in range(n):
            x = x0 + (i + .5) * (x1 - x0) / n; y = y0 + (j + .5) * (y1 - y0) / n
            if in_rings(x, y, rings):
                pts.append((x, y))
    return pts or [((x0 + x1) / 2, (y0 + y1) / 2)]
