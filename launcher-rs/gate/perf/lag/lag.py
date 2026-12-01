#!/usr/bin/env python3
"""Reads a gate/perf/lag/run.sh folder: per tour step the frames drawn, UI-thread time and CPU by thread.   lag.py <folder>
UI work per step = sum of `pulse` (animations, layout, queued jobs; only > 0.5 ms logged) + `frame` paint (record + flush; the swap, which waits for the compositor, is shown apart); `worst` = slowest
single piece; `fps` = frames drawn per second of the step (dwell included, so a still page ends well under 60)."""
import os, re, sys

d = sys.argv[1]
TICK = os.sysconf('SC_CLK_TCK')
steps = []   # [name, t0, frames, pulses, cpu]
cur = None
for line in open(f'{d}/perf.log'):
    t, what = line.split(' ', 1)
    t = float(t); what = what.strip()
    if what.startswith('lag_step '):
        cur = {'name': what[9:], 't0': t, 'frames': [], 'pulses': [], 'cpu': None, 'slow': [], 'r3d': [], 'missing': 0, 'actions': []}
        steps.append(cur)
    elif cur is None:
        continue
    elif what.startswith('lag_cpu '):
        cpu = {}
        for kv in what[8:].split():
            k, v = kv.rsplit('=', 1)
            cpu[k] = cpu.get(k, 0) + int(v)
        cur['cpu'] = cpu
    elif what.startswith('frame '):
        _, p, s = what.split(); cur['frames'].append((t, int(p), int(s)))
    elif what.startswith('pulse '):
        cur['pulses'].append((t, int(what.split()[1])))
    elif what.startswith('slow_'):
        cur['slow'].append(what)
    elif what.startswith('raster3d '):
        cur['r3d'].append(int(what.split()[1]))
    elif what.startswith('lag_action '):
        us = int(what.rsplit(' ', 1)[1])
        cur['actions'].append(us)
        # the first frame drawn after the action = navigate / click to first painted frame; the swap (it waits for the compositor) is not counted
        cur.setdefault('first', []).append((t - us / 1000, t, what.split(' ')[1].split(':')[0]))
    elif what.startswith('lag_missing'):
        cur['missing'] += 1
    elif what.startswith('lag_end'):
        cur['t1'] = t
for i, s in enumerate(steps):
    s['t1'] = steps[i + 1]['t0'] if i + 1 < len(steps) else s.get('t1', s['t0'])
def first_frame(s):
    for start, end, kind in s.get('first', []):
        if kind not in ('nav', 'click'):
            continue
        for t, p, w in s['frames']:
            if t >= end:
                return f"{t - w / 1000 - start:.0f}"
    return '-'


print(f"{'step':24} {'s':>5} {'frames':>6} {'fps':>5} {'ui ms/s':>8} {'ui busy%':>8} {'paint avg':>9} {'paint max':>9} {'swap avg':>8} {'pulse max':>9} {'pulses>8':>8} {'action ms':>9} {'1st frame':>9}  cpu ms/s: ui | 3d | other threads")
for i, s in enumerate(steps):
    dur = (s['t1'] - s['t0']) / 1000
    f = s['frames']; p = s['pulses']
    paint = [a for _, a, b in f]
    swap = [b for _, a, b in f]
    ui_us = sum(paint) + sum(u for _, u in p)
    nxt = steps[i + 1]['cpu'] if i + 1 < len(steps) else None
    cpu = ''
    if s['cpu'] and nxt:
        dd = {k: (nxt[k] - s['cpu'].get(k, 0)) * 1000 / TICK / dur for k in nxt}
        main = dd.get('velo-launcher', 0)
        d3 = sum(v for k, v in dd.items() if k.startswith(('velo-3d', 'velo_3d', 'raster', 'rayon')))
        other = sorted(((v, k) for k, v in dd.items() if v > 20 and k != 'velo-launcher' and not k.startswith('velo-3d')), reverse=True)[:4]
        cpu = f"{main:6.0f} | {d3:6.0f} | " + ' '.join(f'{k}={v:.0f}' for v, k in other)
    print(f"{s['name']:24} {dur:5.1f} {len(f):6d} {len(f)/dur:5.1f} {ui_us/1000/dur:8.0f} {ui_us/10/dur/1000*1000/1000:8.1f} {sum(paint)/max(1,len(paint))/1000:9.2f} {max(paint, default=0)/1000:9.1f} {sum(swap)/max(1,len(swap))/1000:8.1f} {max((u for _, u in p), default=0)/1000:9.1f}  {sum(1 for _, u in p if u > 8000):8d} {max(s['actions'], default=0)/1000:9.1f} {first_frame(s):>9}  {cpu}" + (f"  MISSING x{s['missing']}" if s['missing'] else ''))
