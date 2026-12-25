#!/usr/bin/env python3
"""Compares the boxes of a second window (Tester window): wincmp.py <java dir> <rust dir> <step>... (files <step>-window.json)."""
import json, sys
j, r = sys.argv[1], sys.argv[2]
for step in sys.argv[3:]:
    nodes = json.load(open(f'{j}/{step}-window.json'))
    # the Java dump walks every stage as "0": the second tree is the Tester window's
    roots = [i for i, n in enumerate(nodes) if n['p'] == '0']
    a = {n['p']: n for n in nodes[roots[1]:]} if len(roots) > 1 else {}
    b = {n['p']: n for n in json.load(open(f'{r}/{step}-window.json'))}
    ok = 0
    bad = []
    for p, n in a.items():
        m = b.get(p)
        if m and all(abs(n.get(k, 0) - m.get(k, 0)) <= 1 for k in ('x', 'y', 'w', 'h')) and n.get('v') == m.get('v'):
            ok += 1
        else:
            bad.append((p, n, m))
    print(f'{step}: {ok}/{len(a)} nodes within 1 px; {len(set(b) - set(a))} extra in rust')
    if '-v' in sys.argv[0:1] or len(sys.argv) == 4:
        for p, n, m in bad[:14]:
            print('  ', p, n['t'], n.get('c'), 'java', [round(n[k]) for k in 'xywh'], 'rust', None if not m else [round(m[k]) for k in 'xywh'])
