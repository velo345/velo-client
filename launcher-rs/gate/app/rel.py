#!/usr/bin/env python3
"""Page nodes compared relative to the page's own origin (when the window frame or the banner differ):
rel.py <java.json> <rust.json> [prefix]"""
import importlib.util, json, sys, os
here = os.path.dirname(os.path.abspath(__file__))
src = open(os.path.join(here, 'compare.py')).read()
ns = {}
start = src.index('def load(')
end = src.index('for name in sorted')
exec('import json\n' + src[start:end], ns)
a, b = ns['load'](sys.argv[1]), ns['load'](sys.argv[2])
prefix = sys.argv[3] if len(sys.argv) > 3 else '0/1/1/1'
dx = b[prefix]['x'] - a[prefix]['x']
dy = b[prefix]['y'] - a[prefix]['y']
nodes = [p for p in a if p.startswith(prefix + '/')]
bad = []
for p in nodes:
    n, m = a[p], b.get(p)
    if m is None:
        bad.append((p, n['t'], 'missing'))
        continue
    if ns['hidden'](a, p):
        continue
    why = []
    if n['v']:
        for k, d in (('x', dx), ('y', dy), ('w', 0), ('h', 0)):
            if k in n and k in m and abs(n[k] + d - m[k]) > 1:
                why.append(f'{k} {n[k] + d:.1f}->{m[k]}')
        if n.get('shown') is not None and m.get('shown') is not None and n['shown'] != m['shown']:
            why.append(f'shown {n["shown"]!r}->{m["shown"]!r}')
    if n['v'] != m['v']:
        why.append(f'visible {n["v"]}->{m["v"]}')
    if why:
        bad.append((p, n['t'] + ' ' + '.'.join(n['c'])[:40] + ' ' + repr((n.get('text') or '')[:20]), ', '.join(why[:4])))
print(f'page origin offset {dx:.1f},{dy:.1f}: {len(nodes) - len(bad)}/{len(nodes)} within 1 px relative; extra in rust {len([p for p in b if p.startswith(prefix + "/") and p not in a])}')
for p, t, w in bad[:int(os.environ.get('N', '25'))]:
    print(' ', p, t, w)
