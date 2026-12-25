#!/usr/bin/env python3
"""Normalises what is random (ids, times) in the two data-layer reports and diffs them: `compare.py java.out rust.out`."""
import difflib, re, sys

RULES = [
    (re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'), '<uuid>'),
    (re.compile(r'(?<![0-9a-f])[0-9a-f]{32}(?![0-9a-f])'), '<hex32>'),
    (re.compile(r'-[0-9a-f]{8}\.velocape'), '-<id8>.velocape'),
    (re.compile(r'(?<![0-9])1[78][0-9]{11}(?![0-9])'), '<ms>'),
    (re.compile(r'20[0-9]{2}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z'), '<instant>'),
    (re.compile(r'\.import-[0-9a-z]+'), '.import-<tmp>'),
]


def load(path):
    scenarios, name = {}, None
    for line in open(path, encoding='utf-8', errors='replace').read().split('\n'):
        if line.startswith('##='):
            name = line[3:]
            scenarios[name] = []
        elif name is not None and line:
            for rx, sub in RULES:
                line = rx.sub(sub, line)
            scenarios[name].append(line)
    for lines in scenarios.values():
        # files and folders come in whatever order the names normalise to
        keyed = [i for i, l in enumerate(lines) if l.startswith(('F=', 'D='))]
        ordered = sorted(lines[i] for i in keyed)
        for i, l in zip(keyed, ordered):
            lines[i] = l
    return scenarios


java, rust = load(sys.argv[1]), load(sys.argv[2])
bad = 0
total = 0
for name in sorted(set(java) | set(rust)):
    a, b = java.get(name, ['<missing>']), rust.get(name, ['<missing>'])
    total += max(len(a), len(b))
    diff = [l for l in difflib.unified_diff(a, b, 'java', 'rust', lineterm='', n=0) if not l.startswith(('---', '+++', '@@'))]
    if diff:
        bad += len(diff) // 2 or 1
        print(f'--- {name}: {len(diff)} differing lines')
        for l in diff[:int(sys.argv[3]) if len(sys.argv) > 3 else 12]:
            print('  ' + l[:400])
    else:
        print(f'same {name} ({len(a)} lines)')
sys.exit(1 if bad else 0)
