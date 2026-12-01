#!/usr/bin/env python3
"""Reads a gate/perf/run.sh result folder and prints the numbers: `analyze.py <folder>`."""
import os, re, sys
from bisect import bisect_left

d = sys.argv[1]
TICK = os.sysconf('SC_CLK_TCK')


def samples():
    rows, start, gone = [], None, None
    for l in open(f'{d}/proc.txt'):
        p = l.split()
        if p[0] == 'start':
            start = int(p[1])
        elif p[0] == 'gone':
            gone = int(p[1])
        else:
            rows.append(tuple(int(x) for x in p))
    return start, gone, rows


start, gone, rows = samples()
times = [r[0] for r in rows]


def at(ms):
    i = min(bisect_left(times, ms), len(rows) - 1)
    return rows[i]


def window_stats(a, b, what):
    ra, rb = at(a), at(b)
    secs = (rb[0] - ra[0]) / 1000
    cpu = (rb[3] - ra[3]) / TICK / secs * 100 if secs > 0 else float('nan')
    peak = max(r[1] for r in rows if a <= r[0] <= b) / 1024
    print(f'{what}: {secs:.0f} s, CPU {cpu:.2f} %, RSS {ra[1]/1024:.0f} -> {rb[1]/1024:.0f} MB (peak {peak:.0f}), PSS {rb[2]/1024:.0f} MB, threads {rb[4]}')


if not os.path.exists(f'{d}/perf.log'):
    # Java: no perf file; what its own log says, and the same window statistics over the whole run
    print(f'process start (epoch ms) {start}')
    log = open(f'{d}/launcher.log').read() if os.path.exists(f'{d}/launcher.log') else ''
    for l in log.splitlines():
        if 'Startup:' in l:
            print(l.strip())
    for l in open(f'{d}/run.log'):
        if 'navtiming' in l:
            print(l.rstrip())
    n = len(rows)
    for secs in (30, 60):
        if rows[-1][0] - rows[0][0] > secs * 1000:
            for lo in (45, 55):
                pass
    t0 = rows[0][0]
    for lo, hi in ((30000, 60000), (35000, 65000), (60000, 85000)):
        if rows[-1][0] - t0 >= hi:
            window_stats(t0 + lo, t0 + hi, f'  samples {lo // 1000}-{hi // 1000} s after the first sample')
    print(f'final RSS {rows[-1][1]/1024:.0f} MB, PSS {rows[-1][2]/1024:.0f} MB, peak RSS {max(r[1] for r in rows)/1024:.0f} MB')
    sys.exit(0)

marks, frames = {}, []
gate_marks = []
mems = []
slow = []
pages = []
for l in open(f'{d}/perf.log'):
    t, what = l.split(' ', 1)
    t, what = float(t), what.strip()
    if what.startswith('frame '):
        _, p, s = what.split()
        frames.append((t, int(p), int(s)))
    elif what.startswith('nav '):
        pages.append([what[4:], t, None])
    elif what.startswith('nav_done '):
        pages[-1][2] = t
    elif what.startswith('render_gate '):
        gate_marks.append((t, what.split()[1]))
    elif what.startswith(('slow_task ', 'slow_timers ', 'slow_anim_action ')):
        slow.append((t, what))
    elif what.startswith('mem '):
        mems.append(what[4:])
    elif what.startswith('running') or what.startswith('paint_requests') or what.startswith('raster3d'):
        pass
    else:
        marks.setdefault(what, t)
ft = [f[0] for f in frames]


def first_frame_after(t):
    i = bisect_left(ft, t)
    return frames[i] if i < len(frames) else None


def frames_between(a, b):
    return bisect_left(ft, b) - bisect_left(ft, a)


print(f'process start -> main {marks["main"] - start:.0f} ms (includes dynamic linking and Rust runtime init)')
print(f'-> window shown ({marks["window_visible"] - start:.0f} ms), first frame (splash) {ft[0] - start:.0f} ms, '
      f'Home built {marks["home_built"] - start:.0f} ms, first frame with Home {first_frame_after(marks["home_built"])[0] - start:.0f} ms')
print(f'frames drawn during start (to Home built + 2.5 s): {frames_between(start, marks["idle_home_start"])}')
a, b = marks['idle_home_start'], marks['idle_home_end']
off = [t for t, w in gate_marks if w == 'active=false' and t > a - 1000]
if off:
    window_stats(a, off[0] - 500, 'Home, window in use (first 30 s after the last input)')
    print(f'  frames drawn: {frames_between(a, off[0] - 500)} in {(off[0] - 500 - a) / 1000:.0f} s')
    window_stats(off[0] + 3000, b, 'Home, untouched for 30 s (animations paused)')
    print(f'  frames drawn: {frames_between(off[0] + 3000, b)} in {(b - off[0] - 3000) / 1000:.0f} s')
else:
    window_stats(a, b, 'idle on Home (never went idle)')
    print(f'  frames drawn: {frames_between(a, b)} in {(b - a) / 1000:.0f} s')
print('page switches (build = navigate() call; present = until the first frame after it is on screen):')
worst = 0
for i, (name, t0, t1) in enumerate(pages):
    end = pages[i + 1][1] if i + 1 < len(pages) else marks['tour_end']
    f = first_frame_after(t1 or t0)
    present = (f[0] - t0) if f else float('nan')
    steady = frames_between(end - 1000, end)
    paints = [p for (t, p, s) in frames if t0 <= t < t0 + 600]
    print(f'  {name:15s} build {(t1 - t0) if t1 else float("nan"):6.1f} ms  present {present:6.1f} ms  max paint in 600 ms {max(paints, default=0)/1000:5.1f} ms  frames/s at the end {steady}')
    worst = max(worst, present)
    for st, what in slow:
        if t0 <= st < t0 + 600:
            print(f'      +{st - t0:4.0f} ms  {what[:150]}')
print(f'  slowest present {worst:.0f} ms')
window_stats(marks['idle_home_end'], marks['tour_end'], 'tour (all pages)')
a, b = marks['idle_static_start'], marks['idle_static_end']
window_stats(a, b, 'idle on a still page (Settings, window in use)')
print(f'  frames drawn: {frames_between(a, b)} in {(b - a) / 1000:.0f} s')
print(f'peak RSS {max(r[1] for r in rows)/1024:.0f} MB')
if os.environ.get('MEM'):
    print('resident MB by kind of mapping, after each page:')
    for m in mems:
        print('  ' + m)
if 'exit' in marks:
    print(f'exit: asked -> loop ended {marks.get("loop_ended", float("nan")) - marks["exit"]:.0f} ms, process gone {(gone or float("nan")) - marks["exit"]:.0f} ms after the request')
