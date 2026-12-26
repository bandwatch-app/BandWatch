#!/usr/bin/env python3
"""Stop the weekly job from publishing spectrum data that looks wrong.

    check.py NEW_DIR [--previous PUBLISHED_DIR]
"""
import argparse
import json
import sys
from pathlib import Path

NATIONAL = ('AT&T', 'Verizon', 'T-Mobile', 'EchoStar')
# Most download MHz one carrier can have in each band.
MAX_DOWNLOAD = {'600': 35, '700': 47, '850': 25, 'pcs': 65, 'aws': 70, 'aws4': 25, 'wcs': 15, '25': 194,
                'cbrs': 70, '345': 100, 'cband': 280}
# Harris County, Texas, checked by hand: band, carrier, download MHz with leases.
KNOWN = [('600', 'AT&T', 5), ('600', 'T-Mobile', 25), ('700', 'AT&T', 18), ('700', 'Verizon', 11),
         ('850', 'Verizon', 12.5), ('cband', 'Verizon', 160), ('345', 'AT&T', 70), ('aws', 'AT&T', 25)]
MAX_DROP = 0.05


def download(band, who):
    return sum(h['dl'] for h in band['holders'] if h['who'] == who) + \
        sum(l['dl'] for l in band['leases'] if l['to'] == who)


def load(folder):
    return {c['fips']: c for p in sorted(folder.glob('[0-9][0-9].json')) for c in json.loads(p.read_text())['counties']}


def summary(counties):
    out = {'counties': len(counties), 'leases': sum(len(b['leases']) for c in counties.values() for b in c['bands'].values())}
    for who in NATIONAL:
        totals = sorted(sum(download(b, who) for k, b in c['bands'].items() if k != 'mmw') for c in counties.values())
        out[who + ' counties'] = sum(t > 0 for t in totals)
        out[who + ' typical MHz'] = round(totals[len(totals) // 2], 1)
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('new', type=Path)
    parser.add_argument('--previous', type=Path)
    args = parser.parse_args()
    counties = load(args.new)
    problems = []
    if len(counties) != 3247:
        problems.append('expected 3247 counties, got %d' % len(counties))
    for c in counties.values():
        for key, band in c['bands'].items():
            for who in NATIONAL:
                got = download(band, who)
                if got > MAX_DOWNLOAD.get(key, 1e9) + 1:
                    problems.append('%s, %s: %s has %.1f MHz in %s' % (c['name'], c['state'], who, got, key))
    for key, who, expected in KNOWN:
        got = download(counties['48201']['bands'][key], who)
        if abs(got - expected) > 0.05:
            problems.append('Harris County: %s in %s should be %s MHz, got %s' % (who, key, expected, got))
    new = summary(counties)
    print(json.dumps(new, indent=1))
    for who in NATIONAL[:3]:
        if new[who + ' counties'] < 0.95 * len(counties):
            problems.append('%s is in only %d counties' % (who, new[who + ' counties']))
    if args.previous:
        old = summary(load(args.previous))
        problems += ['%s fell from %s to %s' % (k, old[k], v) for k, v in new.items() if v < old[k] * (1 - MAX_DROP)]
    print('\n'.join('ERROR: ' + p for p in problems[:40]) or 'Spectrum data check passed.')
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
