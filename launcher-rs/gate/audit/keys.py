#!/usr/bin/env python3
"""Key audit: identifier-like Java literals (JSON keys, event names, -D properties, style classes, paths) with no
Rust literal of the same text. Usage: keys.py [out.json]"""
import re, os, sys, json, collections
sys.argv_saved = sys.argv
import importlib.util
spec = importlib.util.spec_from_file_location('strings_mod', os.path.join(os.path.dirname(__file__), 'strings.py'))
src = open(os.path.join(os.path.dirname(__file__), 'strings.py')).read().replace('\nmain()\n', '\n')
ns = {}
exec(compile(src, 'strings.py', 'exec'), ns)
java_literals, rust_corpus, JAVA, norm = ns['java_literals'], ns['rust_corpus'], ns['JAVA'], ns['norm']
corpus, raw = rust_corpus()
lits = set(corpus.split('\n\x00'))
missing = collections.OrderedDict(); tot = 0
KEY = re.compile(r'^[A-Za-z][A-Za-z0-9_.\-/:]{2,40}$')
for dp, dn, fn in os.walk(JAVA):
    for f in sorted(fn):
        if not f.endswith('.java'): continue
        p = os.path.join(dp, f); rel = os.path.relpath(p, JAVA)
        seen = set()
        for line, t in java_literals(p):
            if not KEY.match(t) or t in seen: continue
            if re.fullmatch(r'[a-z]{1,3}', t): continue
            seen.add(t); tot += 1
            if t in lits: continue
            # substring of any literal or raw source (format strings, concatenations)
            if t in raw: continue
            missing.setdefault(rel, []).append((line, t))
out = sys.argv[1] if len(sys.argv) > 1 else os.path.expanduser('~/.cache/velo-rs-gate/audit/keys.json')
json.dump(missing, open(out, 'w'), indent=1)
print(tot, 'key literals;', sum(len(v) for v in missing.values()), 'missing in', len(missing), 'classes')
for k, v in sorted(missing.items(), key=lambda kv: -len(kv[1]))[:50]: print(f'{len(v):4d} {k}')
