#!/usr/bin/env python3
"""Toast audit: every Java `Toasts.show` call against the Rust `toasts::show` call with the same text: icon, colour (the icon
and colour decide the sound too). Usage: toasts.py"""
import re, os, sys, collections
ROOT = os.path.expanduser('~/Dokumente/VSCode/velo-vk')
J = ROOT + '/launcher/src/main/java/net/veloclient/launcher'
R = ROOT + '/launcher-rs'

def split_args(args):
    parts, depth, cur, ins = [], 0, '', False
    i = 0
    while i < len(args):
        c = args[i]
        if c == '"' and (i == 0 or args[i - 1] != '\\'): ins = not ins
        if not ins:
            if c in '([{': depth += 1
            if c in ')]}': depth -= 1
            if c == ',' and depth == 0:
                parts.append(cur.strip()); cur = ''; i += 1; continue
        cur += c; i += 1
    parts.append(cur.strip())
    return parts

def frags(msg, fmt):
    lits = re.findall(r'"((?:[^"\\]|\\.)*)"', msg)
    out = []
    for l in lits:
        for f in (re.split(r'\{[^}]*\}', l) if fmt else [l]):
            f = f.strip()
            if len(f) >= 5: out.append(f)
    return out

java = []
for dp, _, fn in os.walk(J):
    for f in fn:
        if f.endswith('.java'):
            src = open(os.path.join(dp, f), encoding='utf-8').read()
            for m in re.finditer(r'Toasts\.show\(((?:[^;()]|\([^()]*(?:\([^()]*\)[^()]*)*\))*)\)', src):
                parts = split_args(m.group(1))
                line = src.count('\n', 0, m.start()) + 1
                if len(parts) == 2: icon, color, msg = 'check', '#3DDC97', parts[1]
                elif len(parts) == 4: icon, color, msg = parts[1].strip('"'), parts[2].strip('"'), parts[3]
                else: continue
                java.append((f, line, icon, color, msg, frags(msg, False)))
rust = []
for dp, _, fn in os.walk(R):
    if '/target' in dp or '/gate/' in dp: continue
    for f in fn:
        if f.endswith('.rs'):
            src = open(os.path.join(dp, f), encoding='utf-8').read()
            for m in re.finditer(r'toasts::show\(((?:[^;]|\n)*?)\);', src):
                parts = split_args(m.group(1))
                if len(parts) < 5: continue
                line = src.count('\n', 0, m.start()) + 1
                rust.append((f, line, parts[2].strip('"'), parts[3].strip('"'), parts[4], frags(parts[4], True)))
bad = 0; none = 0
for jf, jl, ji, jc, jm, jfr in java:
    cands = [r for r in rust if any(a == b or a in b or b in a for a in jfr for b in r[5])] if jfr else []
    if not cands:
        none += 1; print(f'NO-RUST  {jf}:{jl} ({ji},{jc}) {jm[:70]}'); continue
    if not any((r[2], r[3].lower()) == (ji, jc.lower()) for r in cands):
        bad += 1
        print(f'DIFF     {jf}:{jl} java ({ji},{jc})  rust ' + ', '.join(f'{r[0]}:{r[1]} ({r[2]},{r[3]})' for r in cands[:2]) + f'   {jm[:60]}')
print(f'{len(java)} java toasts, {bad} with another icon/colour in Rust, {none} not found in Rust')
