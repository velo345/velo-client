#!/usr/bin/env python3
"""Compares two streams of big-endian floats: floatdiff.py <java.bin> <rust.bin> [tolerance]"""
import sys
import numpy as np
a = np.fromfile(sys.argv[1], dtype=">u4"); b = np.fromfile(sys.argv[2], dtype=">u4")
tol = float(sys.argv[3]) if len(sys.argv) > 3 else 0.0
print("values: java %d, rust %d" % (a.size, b.size))
n = min(a.size, b.size)
same = a[:n] == b[:n]
bad = np.nonzero(~same)[0]
print("bit-identical: %d, different: %d" % (same.sum(), bad.size))
if bad.size:
    fa = a[:n][bad].view(">f4") if False else np.frombuffer(a[:n][bad].tobytes(), dtype=">f4")
    fb = np.frombuffer(b[:n][bad].tobytes(), dtype=">f4")
    with np.errstate(invalid="ignore"):
        d = np.abs(fa.astype(np.float64) - fb.astype(np.float64))
    print("largest float difference %g" % np.nanmax(d))
    for i in bad[:8]:
        print("  at %d: java %08x %r  rust %08x %r" % (i, a[i], float(np.frombuffer(a[i:i+1].tobytes(), ">f4")[0]), b[i], float(np.frombuffer(b[i:i+1].tobytes(), ">f4")[0])))
    sys.exit(0 if a.size == b.size and np.nanmax(d) <= tol else 1)
sys.exit(0 if a.size == b.size else 1)
