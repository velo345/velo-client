#!/usr/bin/env python3
"""Pixel comparison of the frames GameGate (JavaFX) and gate_game (Rust) wrote: <name>.java.argb / <name>.rust.argb.

usage: pixdiff.py [scenario ...]    (default: frames)
Prints, per frame, the share of pixels that differ by more than 8 / 32 (max channel, over an opaque grey) and the
mean absolute difference; writes <scenario>/png/<name>.png = Java | Rust | difference x4 for a look.
"""
import struct, sys
from pathlib import Path
import numpy as np
from PIL import Image

# VELO_GATE_RUN=run-es2 compares against the GPU pipeline reference (frames-es2.sh)
import os
W = Path.home() / ".cache/velo-rs-gate/world" / os.environ.get("VELO_GATE_RUN", "run")


def load(path):
    b = path.read_bytes()
    w, h = struct.unpack(">ii", b[:8])
    a = np.frombuffer(b[8:], dtype=">u4").reshape(h, w).astype(np.uint32)
    return np.stack([(a >> 16) & 255, (a >> 8) & 255, a & 255, a >> 24], axis=-1).astype(np.float64)


def flat(px):
    """Straight ARGB over an opaque mid grey (so a transparent pixel and a grey one can be told apart from a black one)."""
    a = px[..., 3:4] / 255.0
    return px[..., :3] * a + 128.0 * (1 - a)


def main():
    names = sys.argv[1:] or ["frames"]
    total = bad = 0
    rows = []
    for scenario in names:
        d = W / scenario
        out = d / "png"
        out.mkdir(exist_ok=True)
        for jf in sorted(d.glob("*.java.argb")):
            rf = jf.with_name(jf.name.replace(".java.", ".rust."))
            name = jf.name[:-len(".java.argb")]
            if not rf.exists():
                print(f"{scenario}/{name}: no Rust picture")
                bad += 1
                continue
            j, r = load(jf), load(rf)
            if j.shape != r.shape:
                print(f"{scenario}/{name}: SIZE {j.shape} vs {r.shape}")
                bad += 1
                continue
            fj, fr = flat(j), flat(r)
            diff = np.abs(fj - fr)
            m = diff.max(axis=-1)
            n = m.size
            s8, s32 = (m > 8).sum() * 100.0 / n, (m > 32).sum() * 100.0 / n
            mean = diff.mean()
            alpha = (np.abs(j[..., 3] - r[..., 3]) > 8).sum() * 100.0 / n
            total += 1
            rows.append((scenario, name, s8, s32, mean, alpha))
            print(f"{scenario}/{name}: >8 {s8:6.2f}%  >32 {s32:6.2f}%  mean {mean:5.2f}  alpha>8 {alpha:5.2f}%")
            sheet = np.concatenate([fj, fr, np.clip(diff * 4, 0, 255)], axis=1).astype(np.uint8)
            Image.fromarray(sheet).save(out / f"{name}.png")
    if rows:
        print(f"{total} frames: mean of >8 {np.mean([r[2] for r in rows]):.2f}%, mean of >32 {np.mean([r[3] for r in rows]):.2f}%, "
              f"mean abs {np.mean([r[4] for r in rows]):.2f}; worst >32 {max(r[3] for r in rows):.2f}%")
    sys.exit(1 if bad else 0)


main()
