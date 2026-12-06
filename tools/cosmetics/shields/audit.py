#!/usr/bin/env python3
"""Animation audit of the shield glow layers: how much of the front / back face never changes over the loop (a static
part under an animated one), and whether the loop closes (the jump from the last frame to the first against the usual
step between frames).

    python3 tools/cosmetics/shields/audit.py [id ...]"""
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
SEED = ROOT / "server/cosmetics-seed"


def main():
    seed = json.loads((SEED / "seed.json").read_text())
    want = sys.argv[1:]
    for item in seed["items"]:
        if item["type"] != "shield" or "glow" not in item["files"] or (want and item["id"][7:] not in want):
            continue
        m = item["model"]
        W, H = m["tex"]
        n = m["frames"]
        g = np.array(Image.open(SEED / item["files"]["glow"]).convert("RGBA"), np.int16)
        gh = g.shape[0] // n
        gt = g.shape[1] / W
        frames = g.reshape(n, gh, g.shape[1], 4)
        pw = (W - 8) // 2
        out = []
        for name, x0 in (("front", 0), ("back", pw)):
            sl = frames[:, :int(m["tex"][1] * gt) if False else gh, int(x0 * gt):int((x0 + pw) * gt)]
            sl = sl[:, :int(pw * 0 + sl.shape[1] * 0 + sl.shape[1])]
            alpha = sl[..., 3].min(axis=0) > 200                   # inside the face in every frame
            rgb = sl[..., :3]
            span = rgb.max(axis=0).max(axis=-1) - rgb.min(axis=0).min(axis=-1)
            static = alpha & (span < 12)
            steps = [np.abs(rgb[(i + 1) % n] - rgb[i]).sum(-1)[alpha].mean() for i in range(n)]
            seam = steps[-1]
            typical = float(np.median(steps[:-1]))
            out.append(f"{name}: static {static.sum() / max(1, alpha.sum()) * 100:4.1f}%  seam {seam:5.1f} vs step {typical:5.1f}")
        print(f"{item['id'][7:]:12s} " + "   ".join(out))


main()
