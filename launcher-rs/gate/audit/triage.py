#!/usr/bin/env python3
"""Combines strings/methods/keys results with the dead-code spans: prints only what is reachable in Java.
Usage: triage.py [strings|methods|keys] [--min N] [file filter]"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import deadcode
A = os.path.expanduser('~/.cache/velo-rs-gate/audit/')
dead, dc = deadcode.analyse()
kind = sys.argv[1] if len(sys.argv) > 1 else 'strings'
filt = sys.argv[2] if len(sys.argv) > 2 else ''
d = json.load(open(A + kind + '.json'))
n = 0; dn = 0
for rel, items in d.items():
    if filt and filt not in rel: continue
    keep = []
    for it in items:
        line = it[0]
        if rel in dc or deadcode.in_dead(dead, rel, line): dn += 1; continue
        keep.append(it)
    if keep:
        print('##', rel, len(keep))
        for it in keep: print('  ', it[0], repr(it[1])[:150] if kind != 'methods' else it[1] + ' ' + it[2])
        n += len(keep)
print(f'-- {n} reachable, {dn} in dead code')
