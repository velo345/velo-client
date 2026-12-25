#!/usr/bin/env python3
"""Method audit: Java methods whose snake_case name appears in no Rust file that mentions the Java class.
Usage: methods.py [out.json]  (Rust files are linked to a Java class by naming it in a comment or doc line.)"""
import re, os, sys, json, collections
ROOT = os.path.expanduser('~/Dokumente/VSCode/velo-vk')
JAVA = ROOT + '/launcher/src/main/java/net/veloclient/launcher'
RS = ROOT + '/launcher-rs'
sys.path.insert(0, os.path.dirname(__file__))

def strip(src):
    # blank comments and string contents, keep line structure
    out = []; i = 0; n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            while i < n and src[i] != '\n': i += 1
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2); j = n if j < 0 else j + 2
            out.append('\n' * src.count('\n', i, j)); i = j
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3); out.append('""' + '\n' * src.count('\n', i, j)); i = j + 3
        elif c == '"':
            j = i + 1
            while src[j] != '"': j += 2 if src[j] == '\\' else 1
            out.append('""'); i = j + 1
        elif c == "'":
            j = i + 1
            while src[j] != "'": j += 2 if src[j] == '\\' else 1
            out.append("''"); i = j + 1
        else:
            out.append(c); i += 1
    return ''.join(out)

def snake(n):
    s = re.sub(r'(?<=[a-z0-9])([A-Z])', r'_\1', n)
    s = re.sub(r'([A-Z]+)([A-Z][a-z])', r'\1_\2', s)
    return s.lower()

METH = re.compile(r'^(?P<ind>\t{1,2}| {4,8})(?:@\w+\s+)*(?:(?:public|private|protected|static|final|synchronized|abstract|default)\s+)*(?:<[^>]+>\s+)?[\w.<>\[\], ?]+?\s+(?P<name>[a-z_]\w*)\s*\([^;{]*\)?[^;{]*\{\s*$', re.M)

def java_methods():
    res = collections.OrderedDict()
    for dp, dn, fn in os.walk(JAVA):
        for f in sorted(fn):
            if not f.endswith('.java'): continue
            p = os.path.join(dp, f); rel = os.path.relpath(p, JAVA)
            src = strip(open(p, encoding='utf-8').read())
            lines = src.split('\n')
            ms = []
            for i, l in enumerate(lines):
                m = re.match(r'^(\t| {4})(\t| {4})?(?:@\w+(?:\([^)]*\))?\s+)*((?:(?:public|private|protected|static|final|synchronized|abstract|default|native)\s+)*)(?:<[^>]+>\s+)?([\w.<>\[\], ?&]+?)\s+([a-z_]\w*)\s*\(', l)
                if not m: continue
                name = m.group(5)
                if m.group(4).strip() in ('return', 'new', 'else', 'throw') or m.group(4).split(' ')[0] in ('return', 'new', 'else', 'throw', 'case'):
                    continue
                # must open a body: find '{' before ';' following
                tail = l
                j = i
                while '{' not in tail and ';' not in tail and j < i + 6:
                    j += 1; tail += lines[j]
                if '{' not in tail or (';' in tail and tail.index(';') < tail.index('{')): continue
                # nesting depth guard: only members (indent 1 for top-level class, 2 for nested)
                ms.append((i + 1, name, m.group(3).strip()))
            res[rel] = ms
    return res

def rust_files():
    files = {}
    for dp, dn, fn in os.walk(RS):
        if '/target' in dp: continue
        for f in fn:
            if f.endswith('.rs'):
                p = os.path.join(dp, f)
                files[p] = open(p, encoding='utf-8', errors='replace').read()
    return files

def main():
    methods = java_methods()
    classes = {os.path.basename(r)[:-5]: r for r in methods}
    files = rust_files()
    words = {p: set(re.findall(r'[A-Za-z_][A-Za-z0-9_]*', t)) for p, t in files.items()}
    allw = set().union(*words.values())
    mentions = collections.defaultdict(list)
    cls_re = re.compile(r'\b(' + '|'.join(sorted(classes, key=len, reverse=True)) + r')\b')
    for p, t in files.items():
        for m in set(cls_re.findall(t)):
            mentions[m].append(p)
    out = collections.OrderedDict(); tot = 0; miss = 0
    cnt = collections.Counter(n for r in methods.values() for _, n, _ in r)
    for rel, ms in methods.items():
        cls = os.path.basename(rel)[:-5]
        fl = mentions.get(cls, [])
        ws = set().union(*[words[p] for p in fl]) if fl else set()
        lost = []
        for line, name, mod in ms:
            if re.match(r'(get|set|is|has)[A-Z]', name) and len(name) < 9: pass
            if name in ('main', 'toString', 'equals', 'hashCode', 'run', 'handle', 'compareTo'): continue
            tot += 1
            sn = snake(name)
            cands = {sn, sn.lstrip('_')}
            for pre in ('get_', 'is_', 'set_'):
                if sn.startswith(pre): cands.add(sn[len(pre):])
            ok = bool(cands & ws)
            if not ok and cnt[name] <= 2 and (cands & allw): ok = True   # unique name present elsewhere
            if not ok:
                miss += 1; lost.append((line, name, mod, len(fl)))
        if lost: out[rel] = lost
    path = sys.argv[1] if len(sys.argv) > 1 else os.path.expanduser('~/.cache/velo-rs-gate/audit/methods.json')
    json.dump(out, open(path, 'w'), indent=1)
    print(f'{tot} methods, {miss} without a Rust counterpart in {len(out)} classes')
    for k, v in sorted(out.items(), key=lambda kv: -len(kv[1]))[:80]:
        print(f'{len(v):4d} {k}  (rust files naming it: {v[0][3]})')
if __name__ == "__main__":
    main()
