#!/usr/bin/env python3
"""Resolves a VELO_PROFILE sample file: `prof.py <samples> <binary> [--thread NAME] [--from MS --to MS] [--step NAME --perf perf.log] [--top N] [--paths N]`.
Threads' sample counts (4 ms apart while running), then for the chosen thread (default: the busiest): top functions by self and by
inclusive samples (inlined frames count). --step NAME limits to the time span of one lag_step of perf.log. --paths N prints the N
most common call stacks (12 frames deep) of the top self function."""
import argparse, collections, subprocess, sys

ap = argparse.ArgumentParser()
ap.add_argument('samples'); ap.add_argument('binary')
ap.add_argument('--thread'); ap.add_argument('--top', type=int, default=28); ap.add_argument('--paths', type=int, default=0)
ap.add_argument('--under', help='only samples whose stack contains this text'); ap.add_argument('--step'); ap.add_argument('--perf'); ap.add_argument('--from', dest='t0', type=float); ap.add_argument('--to', dest='t1', type=float)
a = ap.parse_args()
t0, t1 = a.t0, a.t1
if a.step:
    marks = [(float(l.split(' ', 1)[0]), l.split(' ', 1)[1].strip()) for l in open(a.perf) if ' lag_step ' in l or ' lag_end' in l]
    for i, (t, w) in enumerate(marks):
        if w == f'lag_step {a.step}':
            t0, t1 = t, marks[i + 1][0] if i + 1 < len(marks) else t + 5000
samples = []
for l in open(a.samples):
    p = l.split()
    if p[0] == 'base':
        continue
    ts = float(p[0])
    if (t0 and ts < t0) or (t1 and ts > t1):
        continue
    samples.append((p[1], [int(x, 16) for x in p[2:]]))
by_thread = collections.Counter(s[0] for s in samples)
print('samples by thread:', ', '.join(f'{k}={v}' for k, v in by_thread.most_common(12)))
thread = a.thread or by_thread.most_common(1)[0][0]
mine = [s[1] for s in samples if s[0] == thread]
ips = sorted({ip for s in mine for ip in s})
cache = {}
for i in range(0, len(ips), 4000):
    chunk = ips[i:i + 4000]
    out = subprocess.run(['addr2line', '-f', '-i', '-C', '-a', '-e', a.binary] + [hex(ip - 1) for ip in chunk], capture_output=True, text=True).stdout.splitlines()
    cur, fr = None, []
    for line in out:
        if line.startswith('0x'):
            if cur is not None:
                cache[cur] = fr
            cur, fr, pending = int(line, 16) + 1, [], None
        elif pending is None:
            pending = line
        else:
            fr.append((pending, line)); pending = None
    if cur is not None:
        cache[cur] = fr
def short(fn):
    import re
    fn = re.sub(r'<[^<>]*>', '<>', fn); fn = re.sub(r'<[^<>]*>', '<>', fn); fn = re.sub(r'\{\{closure\}\}', 'cl', fn)
    return fn[:110]
def names(s):
    return [short(fn) for ip in s for fn, _ in cache.get(ip, [('?', '?')])]
if a.under:
    mine = [s for s in mine if any(a.under in f for f in names(s))]
selfc, incl = collections.Counter(), collections.Counter()
for s in mine:
    first = True; seen = set()
    for ip in s:
        for fn, loc in cache.get(ip, [('?', '?')]):
            f = short(fn)
            if first and (f.endswith('on_signal') or f == '??'):
                continue
            if first:
                selfc[f] += 1; first = False
            if f not in seen:
                incl[f] += 1; seen.add(f)
n = len(mine)
print(f'thread {thread}: {n} samples ({n*4/1000:.2f} s CPU)')
NOISE = ('catch_unwind', 'call_once', 'do_call', 'std::rt', 'std::panic', 'winit', 'pump_events', 'run_on_demand', 'single_iteration', '_start', '__rust_begin', 'guard<', 'Fn<>', 'poll_events', '??', 'velo_launcher::main', 'app::run', 'run_app', 'closure#0}<>', 'drop_glue', 'deallocate', 'alloc::', 'try_construct', 'construct<>', 'RCHandle', 'C_Gr', 'C_Sk', 'GrDrawingManager', 'GrGLGpu', 'skgpu', '__rdl', 'realloc_nonnull', 'dealloc_nonnull', 'Gr', 'Sk', '(anonymous')
print('--- self'); [print(f'{c*100/n:5.1f}% {c:6d}  {f}') for f, c in selfc.most_common(a.top)]
print('--- inclusive (engine / std noise left out)')
shown = 0
for f, c in incl.most_common(400):
    if f in ('main', 'run', 'about_to_wait', 'pulse') or any(f.startswith(x) or x in f[:40] for x in NOISE):
        continue
    print(f'{c*100/n:5.1f}% {c:6d}  {f}'); shown += 1
    if shown >= a.top * 2:
        break
if a.paths:
    top = selfc.most_common(1)[0][0]
    paths = collections.Counter()
    for s in mine:
        fr = [short(fn) for ip in s for fn, _ in cache.get(ip, [('?', '?')])]
        while fr and (fr[0].endswith('on_signal') or fr[0] == '??'):
            fr.pop(0)
        if fr and fr[0] == top:
            paths[' < '.join(fr[:12])] += 1
    print('--- stacks of', top)
    for p, c in paths.most_common(a.paths):
        print(c, p)

if a.paths and False:
    pass
