#!/usr/bin/env python3
"""Prints the visible texts and clickable classes of a step's node dump: look.py <rust-<flow>/step.json> [filter]."""
import json, sys
d = json.load(open(sys.argv[1]))
vis = {n['p']: n['v'] for n in d}
def shown(p):
    parts = p.split('/')
    return all(vis.get('/'.join(parts[:i + 1]), True) for i in range(len(parts)))
for n in d:
    if not shown(n['p']):
        continue
    if n.get('text') or any(c in ('button', 'ghost-button', 'primary-button', 'toggle-button', 'tile', 'icon-button', 'icon-button-flat', 'store-tab') for c in n['c']) or n['t'] in ('TextField', 'TextArea', 'PasswordField'):
        if len(sys.argv) > 2 and sys.argv[2] not in json.dumps(n):
            continue
        print(n['p'], n['t'], ','.join(n['c']), '|', n.get('text', ''))
