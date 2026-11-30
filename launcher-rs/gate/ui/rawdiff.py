#!/usr/bin/env python3
"""Compares *.raw (premultiplied ARGB words) of two directories. usage: rawdiff.py <java> <rust> [tolerance]"""
import sys, os
import numpy as np
java, rust = sys.argv[1], sys.argv[2]
tol = int(sys.argv[3]) if len(sys.argv) > 3 else 4
rows = []
for n in sorted(os.listdir(java)):
    if not n.endswith(".raw"):
        continue
    a = np.fromfile(os.path.join(java, n), dtype=np.uint8).astype(np.int16)
    p = os.path.join(rust, n)
    if not os.path.exists(p):
        rows.append((1e9, 0, 0, 0, n + " missing")); continue
    b = np.fromfile(p, dtype=np.uint8).astype(np.int16)
    if a.size != b.size:
        rows.append((1e9, 0, 0, 0, n + " size")); continue
    d = np.abs(a - b).reshape(-1, 4).max(axis=1)
    used = ((a.reshape(-1, 4) != a.reshape(-1, 4)[0]).any(axis=1)).sum()
    rows.append(((d > 24).mean() * 100, (d > tol).mean() * 100, d.mean(), int(used), n))
for r in sorted(rows, reverse=True):
    print("%7.3f%% over 24, %7.3f%% over %d, mean %5.2f  %s" % (r[0], r[1], tol, r[2], r[4]))
worst = max(rows)[0]
print("files %d, worst %.3f%% over 24" % (len(rows), worst))
