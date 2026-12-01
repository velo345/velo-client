#!/usr/bin/env python3
"""Compares the two launchers' node boxes per region. usage: compare.py <java dir> <rust dir> [-v] [step]
A node differs when its box or its label's text box is more than 1 px off, its visibility or its shown text differs."""
import collections, json, os, sys

TOL = 1.0
java, rust = sys.argv[1], sys.argv[2]
verbose = '-v' in sys.argv
only = [a for a in sys.argv[3:] if a != '-v' and not a.startswith('--region=')]
want_region = next((a[9:] for a in sys.argv[3:] if a.startswith('--region=')), None)
# the window's parts, longest prefix first
REGIONS = [('0/1/1/1', 'page'), ('0/1/1/0', 'top bar + banner'), ('0/1/0', 'side nav'), ('0/0', 'backdrop'), ('o', 'popup'), ('', 'frame')]


def region(path):
    return next(name for prefix, name in REGIONS if path.startswith(prefix))


def load(path):
    """The dump as {path: node}. JavaFX's glass puts two helper nodes among a panel's children (the frost picture and
    the edge); the engine draws both itself, so they are left out and the siblings renumbered."""
    nodes = json.load(open(path))
    # a dialog is a window of its own in Java (its box starts at 0,0); in Rust it is a layer of the main window with a
    # scrim behind it: the scrim goes and every popup root is moved to 0,0 (what a popup window's scene would show)
    # a javafx.stage.Popup's scene root is a bare Pane ("root popup") around the card: the engine's popup root is the card
    kids = collections.Counter(n['p'].rsplit('/', 1)[0] for n in nodes if n['p'].startswith('o') and '/' in n['p'])
    wrappers = [n['p'] for n in nodes if n['p'].startswith('o') and '/' not in n['p'] and n['t'] == 'Pane' and n['c'] == ['root', 'popup']
                and kids[n['p']] == 1]
    if wrappers:
        nodes = [n for n in nodes if n['p'] not in wrappers]
        for n in nodes:
            head, _, rest = n['p'].partition('/')
            if head in wrappers:
                # oK/0/x -> oK/x; the card itself (oK/0) becomes oK
                n['p'] = head + ('/' + rest.partition('/')[2] if '/' in rest else '')
    scrims = [n['p'] for n in nodes if n['p'].startswith('o') and '/' not in n['p'] and 'modal-scrim' in n['c']]
    origins = {n['p']: (n['x'], n['y']) for n in nodes if n['p'].startswith('o') and '/' not in n['p']}
    if scrims or origins:
        nodes = [n for n in nodes if n['p'].split('/')[0] not in scrims]
        for n in nodes:
            if n['p'].startswith('o'):
                ox, oy = origins[n['p'].split('/')[0]]
                n['x'], n['y'] = n['x'] - ox, n['y'] - oy
                for k in ('tx', 'ty'):
                    if k in n:
                        n[k] -= ox if k == 'tx' else oy
        # renumber the remaining popup roots from 0
        names = sorted({n['p'].split('/')[0] for n in nodes if n['p'].startswith('o')}, key=lambda s: int(s[1:]))
        mapping = {old: f'o{i}' for i, old in enumerate(names)}
        for n in nodes:
            if n['p'].startswith('o'):
                head, _, rest = n['p'].partition('/')
                n['p'] = mapping[head] + ('/' + rest if rest else '')
    renamed, counts, out = {}, {}, {}
    dropped = []
    for n in nodes:
        p = n['p']
        if any(p.startswith(d + '/') for d in dropped):
            continue
        if {'glass-frost', 'glass-edge'} & set(n['c']):
            dropped.append(p)
            continue
        if '/' not in p:
            new = p
        else:
            parent = renamed[p.rsplit('/', 1)[0]]
            new = f'{parent}/{counts.get(parent, 0)}'
            counts[parent] = counts.get(parent, 0) + 1
        renamed[p] = new
        out[new] = n
    return out


def hidden(nodes, path):
    """Inside something invisible: whatever place it last had is never seen."""
    parts = path.split('/')
    return any(not nodes['/'.join(parts[:i])]['v'] for i in range(1, len(parts)) if '/'.join(parts[:i]) in nodes)


for name in sorted(os.listdir(java)):
    step = name[:-5]
    if not name.endswith('.json') or (only and step not in only) or not os.path.exists(os.path.join(rust, name)):
        continue
    a = load(os.path.join(java, name))
    b = load(os.path.join(rust, name))
    totals, bad, diffs = {}, {}, []
    for p, n in a.items():
        # animation phase / timing, not layout: the backdrop's moving layers (shooting star, the two drift copies), and the 3D
        # warm-up holder both launchers drop 25 s after start (which step it still shows in differs between the two runs)
        if p == '0/2' or p.startswith('0/2/'):
            continue
        r = region(p)
        totals[r] = totals.get(r, 0) + 1
        m = b.get(p)
        why = []
        if m is None:
            why.append('missing')
        elif not hidden(a, p):
            if n['v']:
                for k in ('x', 'y', 'w', 'h', 'tx', 'ty', 'tw', 'th'):
                    if p in ('0/0/3', '0/0/4', '0/0/5') and k in ('x', 'y'):
                        continue
                    if k in n and k in m and abs(n[k] - m[k]) > TOL:
                        why.append(f'{k} {n[k]}->{m[k]}')
                if n.get('shown') is not None and m.get('shown') is not None and n['shown'] != m['shown']:
                    why.append(f'shown {n["shown"]!r}->{m["shown"]!r}')
            if n['v'] != m['v']:
                why.append(f'visible {n["v"]}->{m["v"]}')
        if why:
            bad[r] = bad.get(r, 0) + 1
            if want_region and r != want_region:
                continue
            diffs.append(f'  {p} {n["t"]} {".".join(n["c"])[:40]} {(n.get("text") or "")[:20]!r}: ' + ', '.join(why[:5]))
    extra = [p for p in b if p not in a]
    line = ', '.join(f'{r} {totals[r] - bad.get(r, 0)}/{totals[r]}' for _, r in REGIONS if r in totals)
    print(f'{step}: {len(a) - sum(bad.values())}/{len(a)} nodes within 1 px ({line}); {len(extra)} extra in rust')
    if verbose:
        for d in diffs[:int(os.environ.get('DIFFS', 60))]:
            print(d)
        if extra:
            print('  extra:', [f'{p} {b[p]["t"]} {".".join(b[p]["c"])}' for p in extra[:12]])
