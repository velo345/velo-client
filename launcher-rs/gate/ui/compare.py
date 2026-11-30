#!/usr/bin/env python3
"""Compares the Java and Rust geometry dumps of a corpus. usage: compare.py <java dir> <rust dir> [-v]
A node differs when its box (or its label text box) is more than 1 px off, or the shown text differs."""
import json, sys, os

TOL = 1.0
java, rust = sys.argv[1], sys.argv[2]
verbose = '-v' in sys.argv
total = bad = scenes_bad = scenes = 0
for name in sorted(os.listdir(java)):
    if not name.endswith('.json'):
        continue
    scenes += 1
    a = {n['p']: n for n in json.load(open(os.path.join(java, name)))}
    try:
        b = {n['p']: n for n in json.load(open(os.path.join(rust, name)))}
    except FileNotFoundError:
        print(name, 'MISSING in rust')
        scenes_bad += 1
        continue
    diffs = []
    for p, n in a.items():
        total += 1
        m = b.get(p)
        if m is None:
            diffs.append(f'  {p} {n["t"]} {n["c"]}: missing')
            continue
        why = []
        # invisible nodes keep whatever place they last had
        if n['v']:
            for k in ('x', 'y', 'w', 'h', 'tx', 'ty', 'tw', 'th'):
                if k in n and k in m and abs(n[k] - m[k]) > TOL:
                    why.append(f'{k} {n[k]} -> {m[k]}')
            if n.get('shown') is not None and m.get('shown') is not None and n['shown'] != m['shown']:
                why.append(f'shown {n["shown"]!r} -> {m["shown"]!r}')
        if n['v'] != m['v']:
            why.append(f'visible {n["v"]} -> {m["v"]}')
        if why:
            label = (n.get('text') or '')[:24]
            diffs.append(f'  {p} {n["t"]} {".".join(n["c"])} {label!r}: ' + ', '.join(why))
    # JavaFX controls are leaves in its dump; their skins' nodes are not compared
    extra = [p for p in b if p not in a and not p.startswith('o')]
    if extra:
        diffs.append(f'  extra nodes in rust: {extra[:8]}')
    bad += len(diffs)
    if diffs:
        scenes_bad += 1
        print(f'{name}: {len(diffs)} differ')
        for d in diffs[: 200 if verbose else 12]:
            print(d)
print(f'scenes {scenes}, nodes {total}, differing nodes {bad}, scenes with differences {scenes_bad}')
sys.exit(1 if bad else 0)
