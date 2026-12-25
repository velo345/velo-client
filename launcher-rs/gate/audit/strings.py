#!/usr/bin/env python3
"""String audit: every user-facing Java string literal (launcher/src/main/java) that has no Rust counterpart.
Usage: strings.py [out.json]   -> per-class list of missing literals (formats split on %s/%d, text blocks included)."""
import re, sys, json, os, collections
ROOT = os.path.expanduser('~/Dokumente/VSCode/velo-vk')
JAVA = ROOT + '/launcher/src/main/java/net/veloclient/launcher'
RS = ROOT + '/launcher-rs'

def unesc_java(s):
    def r(m):
        t = m.group(1)
        if t[0] == 'u' and len(t) == 5:
            return chr(int(t[1:], 16))
        return {'n': '\n', 't': '\t', 'r': '\r', '"': '"', "'": "'", '\\': '\\', 'b': '\b', 'f': '\f', 's': ' '}.get(t, t)
    return re.sub(r'\\(u[0-9a-fA-F]{4}|.)', r, s)

def unesc_rust(s):
    def r(m):
        t = m.group(1)
        if t.startswith('u{') and t.endswith('}'):
            return chr(int(t[2:-1], 16))
        if t[0] == 'x' and len(t) == 3:
            return chr(int(t[1:], 16))
        return {'n': '\n', 't': '\t', 'r': '\r', '"': '"', "'": "'", '\\': '\\', '0': '\0'}.get(t, t)
    s = re.sub(r'\\\n\s*', '', s)  # line continuation
    s = s.replace('{{', '{').replace('}}', '}')
    return re.sub(r'\\(u\{[0-9a-fA-F]+\}|x[0-9a-fA-F]{2}|.)', r, s)

def strip_java_comments(src):
    out = []; i = 0; n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            while i < n and src[i] != '\n': i += 1
        elif src.startswith('/*', i):
            j = src.find('*/', i + 2); j = n if j < 0 else j + 2
            out.append('\n' * src.count('\n', i, j)); i = j
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            while src[j-1] == '\\': j = src.find('"""', j + 1)
            out.append(src[i:j+3]); i = j + 3
        elif c == '"':
            j = i + 1
            while src[j] != '"':
                j += 2 if src[j] == '\\' else 1
            out.append(src[i:j+1]); i = j + 1
        elif c == "'":
            j = i + 1
            while src[j] != "'":
                j += 2 if src[j] == '\\' else 1
            out.append(src[i:j+1]); i = j + 1
        else:
            out.append(c); i += 1
    return ''.join(out)

def java_literals(path):
    src = strip_java_comments(open(path, encoding='utf-8').read())
    res = []
    for m in re.finditer(r'"""\n(.*?)"""|"((?:[^"\\\n]|\\.)*)"', src, re.S):
        line = src.count('\n', 0, m.start()) + 1
        if m.group(1) is not None:
            txt = unesc_java(m.group(1)); txt = '\n'.join(l.strip() if False else l for l in txt.split('\n'))
        else:
            txt = unesc_java(m.group(2))
        res.append((line, txt))
    return res

def rust_corpus():
    parts = []
    for dp, dn, fn in os.walk(RS):
        if '/target' in dp or '/gate/' in dp + '/': 
            if '/gate/' not in dp + '/' or True:
                if '/target' in dp: continue
        for f in fn:
            if f.endswith('.rs'):
                p = os.path.join(dp, f)
                if '/target/' in p or '/examples/' in p or '/gate/' in p: continue
                t = open(p, encoding='utf-8', errors='replace').read()
                parts.append(t)
    raw = '\n'.join(parts)
    # decoded corpus: contents of every string literal + raw strings, plus the whole text unescaped
    lits = []
    for m in re.finditer(r'r(#*)"(.*?)"\1', raw, re.S):
        lits.append(m.group(2))
    for m in re.finditer(r'"((?:[^"\\]|\\.)*)"', raw, re.S):
        lits.append(unesc_rust(m.group(1)))
    corpus = '\n\x00'.join(lits)
    return corpus, raw

def norm(s):
    return re.sub(r'\s+', ' ', s)

FMT = re.compile(r'%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]|\{\d*\}|\\n')

def fragments(txt):
    out = []
    for f in FMT.split(txt):
        f = f.strip()
        if len(f) >= 3 and re.search(r'[A-Za-z]{2}', f):
            out.append(f)
    return out

def user_facing(txt):
    t = txt.strip()
    if len(t) < 3: return False
    if not re.search(r'[A-Za-z]{3}', t): return False
    if re.fullmatch(r'[a-z0-9_.\-/:#\[\]*,]+', t): return False       # css class / key / path-ish
    if re.fullmatch(r'-fx-[^"]*|-velo-[^"]*', t): return False
    if t.startswith(('-fx-', '-velo-', 'M ', 'm ', 'http', '/v', '.', '#')) and ' ' not in t[:12] and not re.search(r'[A-Z][a-z]+ [a-z]+', t): return False
    if re.fullmatch(r'[A-Z0-9_]+', t): return False                    # CONSTANT
    if re.fullmatch(r'[a-z][a-zA-Z0-9]*', t): return False             # camelCase key
    if re.fullmatch(r'[a-z0-9\-_]+(\.[a-z0-9]+)+', t): return False    # file names
    return True

def main():
    corpus, raw = rust_corpus()
    ncorp = norm(corpus)
    nraw = norm(raw)
    missing = collections.OrderedDict()
    total = 0; found = 0
    for dp, dn, fn in os.walk(JAVA):
        for f in sorted(fn):
            if not f.endswith('.java'): continue
            p = os.path.join(dp, f)
            rel = os.path.relpath(p, JAVA)
            seen = set()
            for line, txt in java_literals(p):
                if not user_facing(txt) or txt in seen: continue
                seen.add(txt)
                total += 1
                frs = fragments(txt)
                ok = True
                for fr in frs:
                    nf = norm(fr)
                    if nf not in ncorp and nf not in nraw:
                        ok = False; break
                if ok: found += 1
                else: missing.setdefault(rel, []).append((line, txt))
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.expanduser('~/.cache/velo-rs-gate/audit/strings.json')
    json.dump(missing, open(out, 'w'), ensure_ascii=False, indent=1)
    print(f'{total} user-facing literals, {found} found, {total-found} missing in {len(missing)} classes')
    for k, v in sorted(missing.items(), key=lambda kv: -len(kv[1]))[:70]:
        print(f'{len(v):4d} {k}')
if __name__ == "__main__":
    main()
