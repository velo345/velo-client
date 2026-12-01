#!/usr/bin/env python3
"""Samples one process from /proc once a second: `sample.py <comm> <cmdline-tag> <out>`. The process is the one whose
command name is <comm> and whose command line contains <cmdline-tag>. First line: its start time (epoch ms, from the
kernel's start tick, the same source as Java's ProcessHandle). Then `<epoch ms> <rss kB> <pss kB> <cpu ticks> <threads>`
each second, and `gone <epoch ms>` when it ends. Stops after 10 minutes at the latest."""
import os, sys, time

comm, tag, out = sys.argv[1:4]
tick = os.sysconf('SC_CLK_TCK')


def find():
    for d in os.listdir('/proc'):
        if not d.isdigit():
            continue
        try:
            if open(f'/proc/{d}/comm').read().strip() != comm:
                continue
            if tag.encode() in open(f'/proc/{d}/cmdline', 'rb').read():
                return int(d)
        except OSError:
            pass
    return None


deadline = time.time() + 600
pid = None
while pid is None and time.time() < deadline:
    pid = find()
    time.sleep(0.02)
if pid is None:
    sys.exit(1)
with open(out, 'w') as f:
    stat = open(f'/proc/{pid}/stat').read().rsplit(')', 1)[1].split()
    up = float(open('/proc/uptime').read().split()[0])
    f.write(f'start {int((time.time() - up + int(stat[19]) / tick) * 1000)}\n')
    f.flush()
    while time.time() < deadline:
        try:
            stat = open(f'/proc/{pid}/stat').read().rsplit(')', 1)[1].split()
            rss = pss = 0
            for l in open(f'/proc/{pid}/smaps_rollup'):
                if l.startswith('Rss:'):
                    rss = int(l.split()[1])
                elif l.startswith('Pss:'):
                    pss = int(l.split()[1])
            f.write(f'{int(time.time() * 1000)} {rss} {pss} {int(stat[11]) + int(stat[12])} {stat[17]}\n')
            f.flush()
            if os.environ.get('PERF_THREADS'):
                with open(out + '.threads', 'a') as th:
                    for t in os.listdir(f'/proc/{pid}/task'):
                        try:
                            ts = open(f'/proc/{pid}/task/{t}/stat').read()
                            name = ts.split('(', 1)[1].rsplit(')', 1)[0]
                            r = ts.rsplit(')', 1)[1].split()
                            th.write(f'{int(time.time() * 1000)} {t} {name.replace(" ", "_")} {int(r[11]) + int(r[12])}\n')
                        except OSError:
                            pass
        except OSError:
            f.write(f'gone {int(time.time() * 1000)}\n')
            break
        time.sleep(1)
