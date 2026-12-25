"""Sanity checks for data/spectrum_tx.json. Run after every rebuild: python3 code/check.py"""
import json, os
P = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'data', 'spectrum_tx.json')
d = json.load(open(P)); bad = []
FULL = {'600': 70, '700': 70, '850': 50, 'pcs': 130, 'aws': 155, 'aws4': 50, 'wcs': 30, '25': 194, 'cbrs': 70, '345': 100, 'cband': 280}
ALWAYS = {'850', 'aws4', '345', 'cband'}      # fully licensed in every Texas county in this snapshot
if len(d['counties']) != 254: bad.append('expected 254 counties, got %d' % len(d['counties']))
for c in d['counties']:
    if c['fips'] not in d['outline']: bad.append(c['name'] + ': no outline')
    for k, full in FULL.items():
        got = sum(h['eff'] for h in c['bands'].get(k, {'holders': []})['holders'])
        if got > full + 1 or (k in ALWAYS and got < full - 1): bad.append('%s %s: %.1f of %d MHz' % (c['name'], k, got, full))
h = {c['name']: c for c in d['counties']}['Harris']
who = lambda band: {x['who']: x for x in h['bands'][band]['holders']}
for band, w, dl, ul in [('600', 'AT&T', 5, 5), ('600', 'T-Mobile', 20, 20), ('700', 'AT&T', 18, 12), ('700', 'Verizon', 11, 11), ('850', 'Verizon', 12.5, 12.5), ('cband', 'Verizon', 160, 0), ('345', 'AT&T', 70, 0)]:
    x = who(band).get(w)
    if not x or (x['dl'], x['ul']) != (dl, ul): bad.append('Harris %s %s expected %sx%s, got %s' % (band, w, dl, ul, x and (x['dl'], x['ul'])))
print('\n'.join(bad) or 'All checks passed: 254 counties, FCC data as of ' + d['meta']['uls_date'])
raise SystemExit(bool(bad))
