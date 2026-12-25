#!/usr/bin/env python3
"""Reachability filter for the audits: finds Java methods (and whole classes) nobody calls, so the gap lists can
leave dead code out (the Java launcher keeps a lot of it: old home hero, switch-version chips, menu tab...).
Name-based and conservative: a method is alive when its name appears in any live code (any class).
analyse() -> {rel: [(start_line, end_line, name)]} (dead spans, 1-based inclusive). Run directly for a summary."""
import re, os, sys, collections, json
ROOT = os.path.expanduser('~/Dokumente/VSCode/velo-vk')
JAVA = ROOT + '/launcher/src/main/java/net/veloclient/launcher'
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from methods import strip

MEMBER = re.compile(r'^(\t| {4})(\t| {4})?(?:@\w+(?:\([^)]*\))?\s+)*((?:(?:public|private|protected|static|final|synchronized|abstract|default|native)\s+)*)(?:<[^>]+>\s+)?([\w.<>\[\], ?&]+?)\s+([A-Za-z_]\w*)\s*\(')
# never dead: called by the JVM / frameworks / interfaces
IMPLICIT = {'main', 'start', 'stop', 'init', 'run', 'call', 'handle', 'compare', 'toString', 'equals', 'hashCode', 'close', 'accept',
            'apply', 'get', 'test', 'layoutChildren', 'computePrefWidth', 'computePrefHeight', 'computeMinWidth', 'computeMinHeight',
            'computeMaxWidth', 'computeMaxHeight', 'iterator', 'next', 'hasNext', 'uncaughtException', 'getAsInt', 'read', 'write',
            'compareTo', 'createDefaultSkin', 'updateItem', 'changed', 'onChanged', 'invalidated', 'unpack', 'values', 'valueOf',
            'getOrDefault', 'put', 'size', 'isEmpty', 'length', 'name', 'id', 'value'}

def spans(src):
    """-> list of (start_line, end_line, name, kind) for member methods/constructors with a body."""
    lines = src.split('\n'); res = []
    n = len(lines)
    i = 0
    # char offsets per line for brace matching
    depth_at = []
    d = 0
    for l in lines:
        depth_at.append(d)
        d += l.count('{') - l.count('}')
    for i, l in enumerate(lines):
        m = MEMBER.match(l)
        if not m: continue
        head = m.group(4).strip()
        if head.split(' ')[0] in ('return', 'new', 'else', 'throw', 'case', 'if', 'for', 'while', 'switch', 'catch', 'try'): continue
        indent = len(m.group(1)) + (len(m.group(2) or ''))
        if depth_at[i] > 2: continue            # not a member (inside method bodies)
        # find opening brace
        j = i; tail = l
        while '{' not in tail and ';' not in tail and j < i + 8 and j + 1 < n:
            j += 1; tail += '\n' + lines[j]
        if '{' not in tail or (';' in tail and tail.index(';') < tail.index('{')): continue
        # match braces from line j
        dep = 0; k = j; started = False; end = None
        text = lines[j][lines[j].index('{') if '{' in lines[j] else 0:]
        while k < n:
            seg = text if k == j else lines[k]
            for ch in seg:
                if ch == '{': dep += 1; started = True
                elif ch == '}':
                    dep -= 1
                    if started and dep == 0: end = k; break
            if end is not None: break
            k += 1
        if end is None: continue
        res.append((i + 1, end + 1, m.group(5)))
    return res

def analyse():
    files = {}
    for dp, dn, fn in os.walk(JAVA):
        for f in fn:
            if f.endswith('.java'):
                p = os.path.join(dp, f)
                files[os.path.relpath(p, JAVA)] = strip(open(p, encoding='utf-8').read())
    sp = {rel: spans(src) for rel, src in files.items()}
    lines = {rel: src.split('\n') for rel, src in files.items()}
    dead = collections.defaultdict(set)   # rel -> {(s,e,name)}
    # dead classes: simple name never mentioned outside its own file
    classes = {os.path.basename(r)[:-5]: r for r in files}
    alltext = {rel: src for rel, src in files.items()}
    deadclass = set()
    for c, r in classes.items():
        if c in ('LauncherApp', 'package-info'): continue
        pat = re.compile(r'\b' + re.escape(c) + r'\b')
        if not any(pat.search(t) for rel, t in alltext.items() if rel != r):
            deadclass.add(r)
    # strings in resources (e.g. css, fxml, services) could name classes - ignore, there are none for launcher classes
    for r in deadclass:
        for s, e, name in sp[r]: dead[r].add((s, e, name))
    changed = True; rounds = 0
    while changed and rounds < 12:
        changed = False; rounds += 1
        # identifiers in live code
        live_ids = collections.Counter()
        file_ids = collections.defaultdict(collections.Counter)
        for rel, ls in lines.items():
            if rel in deadclass: continue
            ds = sorted(dead[rel])
            for idx, l in enumerate(ls, 1):
                if any(s <= idx <= e for s, e, _ in ds): continue
                for t in re.findall(r'[A-Za-z_]\w*', l): live_ids[t] += 1; file_ids[rel][t] += 1
        for rel, ms in sp.items():
            if rel in deadclass: continue
            for s, e, name in ms:
                if (s, e, name) in dead[rel] or name in IMPLICIT: continue
                head = lines[rel][s - 1]
                if 'void' not in head and not re.search(r'\b(private|static)\b', head) and 'public' in head and False: continue
                # constructors (name == class) are alive when class is
                if name == os.path.basename(rel)[:-5]: continue
                # own declaration counts once for the declaring line
                count = file_ids[rel][name] if re.search(r'\bprivate\b', head) else live_ids[name]
                if count <= 1 or (count == 2 and re.search(r'@Override', lines[rel][s - 2] if s >= 2 else '')):
                    if re.search(r'@Override', lines[rel][s - 2] if s >= 2 else ''): continue
                    dead[rel].add((s, e, name)); changed = True
        # a method's own recursion shouldn't keep it alive: handled approx. by counts above
    return {r: sorted(v) for r, v in dead.items() if v}, deadclass

def in_dead(dead, rel, line):
    return any(s <= line <= e for s, e, _ in dead.get(rel, []))

if __name__ == '__main__':
    d, dc = analyse()
    tot = sum(e - s + 1 for v in d.values() for s, e, _ in v)
    print(f'{len(dc)} dead classes: {sorted(dc)}')
    print(f'{sum(len(v) for v in d.values())} dead methods, ~{tot} lines')
    for r, v in sorted(d.items(), key=lambda kv: -sum(e - s for s, e, _ in kv[1]))[:30]:
        print(r, len(v), sum(e - s + 1 for s, e, _ in v), [n for _, _, n in v][:8])
