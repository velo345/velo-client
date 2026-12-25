#!/usr/bin/env python3
"""Writes GAPS.md: the narrative below plus the machine lists (every Java literal / key / method with no Rust counterpart,
sorted into dead Java code, dev flags, log text, JVM-only and the rest). Run strings.py, keys.py, methods.py, classify.py first."""
import json, os, collections, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import deadcode
A = os.path.expanduser('~/.cache/velo-rs-gate/audit/')
HERE = os.path.dirname(os.path.abspath(__file__))
cls = json.load(open(A + 'classified.json'))
keys = json.load(open(A + 'keys.json'))
meth = json.load(open(A + 'methods.json'))
left = json.load(open(A + 'methods_left.json')) if os.path.exists(A + 'methods_left.json') else []
dead, dc = deadcode.analyse()
strings = json.load(open(A + 'strings.json'))

def count(d): return sum(len(v) for v in d.values())

out = []
w = out.append
w(open(os.path.join(HERE, 'GAPS-head.md')).read())

w('\n## Appendix A: every Java string with no Rust twin (%d of 5563 user-facing literals)\n' % count(strings))
w('Sorted by what the literal is. "dead Java code" is code nothing calls (`deadcode.py`); the rest is checked by hand in the sections above.\n')
for c in ['user-visible candidate', 'dead Java code', 'dev/tour -D flag', 'log or exception text', 'JVM/platform/dev class', 'date pattern / regex / property key']:
    rows = cls.get(c, [])
    w(f'\n### {c} ({len(rows)})\n')
    if c == 'user-visible candidate':
        w('| Java | text | verdict |\n|---|---|---|')
        for rel, line, txt, src in rows:
            t = txt.replace('|', '\\|').replace('\n', '\\n')[:110]
            v = src.split('  ==> ')[-1].replace('|', '\\|')
            w(f'| {rel}:{line} | `{t}` | {v} |')
        continue
    w('| Java | text | line of code |\n|---|---|---|')
    for rel, line, txt, src in rows:
        t = txt.replace('|', '\\|').replace('\n', '\\n')[:110]
        s = src.replace('|', '\\|')[:90]
        w(f'| {rel}:{line} | `{t}` | `{s}` |')

w('\n## Appendix B: identifier-like literals (keys, style classes, -D names, paths) with no Rust twin (%d)\n' % count(keys))
w('Mostly style classes that the Rust side builds with `format!` (`tw-answer-{kind}`), dead UI (sidebar, Testing page, Arcade CSS ids) and JVM property names.\n')
for rel, items in sorted(keys.items()):
    w(f'- **{rel}**: ' + ', '.join(f'`{t}`@{l}' for l, t in items))

w('\n## Appendix C: Java methods with no Rust twin (name-based)\n')
w(f'{sum(len(v) for v in meth.values())} methods have no snake_case twin in a Rust file that names their class; '
  f'{sum(1 for r in meth for l, n, m, k in meth[r] if r in dc or deadcode.in_dead(dead, r, l))} of them are dead Java code. '
  'The others are mostly the same behaviour built differently (a Java `Host` interface becomes an `fn` struct, a `show*` method becomes `navigate("page")`, helpers fold into closures). '
  'Reachable ones whose Java name also appears in a Rust comment (147) are not listed again; the rest:\n')
by = collections.defaultdict(list)
for rel, l, n, m in left: by[rel].append(f'`{n}`@{l}')
for rel, v in sorted(by.items(), key=lambda kv: (-len(kv[1]), kv[0])): w(f'- **{rel}** ({len(v)}): ' + ', '.join(v))

w('\n## Appendix D: dead Java code found by `deadcode.py` (%d methods, %d lines)\n' % (sum(len(v) for v in dead.values()), sum(e - s + 1 for v in dead.values() for s, e, _ in v)))
w('Dead classes: ' + ', '.join(f'`{c}`' for c in sorted(dc)) + '\n')
for rel, v in sorted(dead.items(), key=lambda kv: -sum(e - s for s, e, _ in kv[1])):
    w(f'- **{rel}**: ' + ', '.join(f'`{n}`@{s}-{e}' for s, e, n in v))
open(os.path.join(HERE, 'GAPS.md'), 'w').write('\n'.join(out) + '\n')
print('GAPS.md written', os.path.getsize(os.path.join(HERE, 'GAPS.md')), 'bytes')
