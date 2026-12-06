#!/usr/bin/env python3
"""Renders the pixel-art scenery cloaks (seamless loops) into cloak GIFs for the server catalog.

    python3 tools/cosmetics/scenery/make_scenery_cloaks.py [name ...]     (all when none given)
    python3 tools/cosmetics/scenery/make_scenery_cloaks.py --look name    (three frames, enlarged, to look at)

Each cloak is one small landscape painted by code as real pixel art: 80 x 128 art pixels for the cloak's
outside (8 per cloak pixel), flat palette colours, whole-pixel movement. The art goes into the 64 x 32 cloak
layout (outside, dim mirrored inside, matching edges) and is scaled 2x with NEAREST to 1024 x 512, so every
art pixel is a crisp 2 x 2 block. Written to server/cosmetics-seed/capes/<name>.gif, with a preview GIF per
cloak and a contact sheet in build/cape-previews/scenery/.
"""
import importlib
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import pixkit  # noqa: E402

ROOT = HERE.parents[2]
OUT = ROOT / "server/cosmetics-seed/capes"
PREVIEW = ROOT / "build/cape-previews/scenery"
FRAMES = 96
DELAY_MS = 60

SCENES = [
    "alpine_dawn", "moon_pagoda", "neon_alley", "coral_deep", "ember_peak",
    "aurora_cabin", "oasis_night", "sky_isles", "lantern_path", "orbital_view",
    "viaduct_express", "wizard_tower", "canyon_bridge", "savanna_gold", "ice_cave",
]


def frames_of(name):
    scene = importlib.import_module("scenes." + name).make()
    return [scene(f / FRAMES, f) for f in range(FRAMES)]


def up(a, k):
    return np.repeat(np.repeat(a, k, axis=0), k, axis=1)


def look(name, k=4, picks=(0, 32, 64)):
    fr = frames_of(name)
    sheet = np.full((pixkit.H * k, (pixkit.W * k + 8) * len(picks), 3), 24, np.uint8)
    for i, f in enumerate(picks):
        sheet[:, i * (pixkit.W * k + 8):i * (pixkit.W * k + 8) + pixkit.W * k] = up(fr[f], k)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    path = PREVIEW / f"look_{name}.png"
    Image.fromarray(sheet).save(path)
    colours = len(np.unique(np.stack(fr).reshape(-1, 3), axis=0))
    seam = np.abs(fr[0].astype(int) - fr[-1].astype(int)).mean()
    step = np.max([np.abs(fr[i].astype(int) - fr[i + 1].astype(int)).mean() for i in range(FRAMES - 1)])
    print(f"{name}: {path}  colours={colours}  seam diff {seam:.2f} vs step {step:.2f}")


def render(name):
    fr = frames_of(name)
    OUT.mkdir(parents=True, exist_ok=True)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{name}.gif"
    n = pixkit.save_gif([pixkit.to_texture(a) for a in fr], path, DELAY_MS, scale=pixkit.TEX_SCALE)
    pixkit.save_gif(fr, PREVIEW / f"{name}.gif", DELAY_MS, scale=4)
    seam = np.abs(fr[0].astype(int) - fr[-1].astype(int)).mean()
    step = np.max([np.abs(fr[i].astype(int) - fr[i + 1].astype(int)).mean() for i in range(FRAMES - 1)])
    print(f"{name}: {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KB, {n} colours, seam {seam:.2f} / step {step:.2f})")
    return fr


def contact(all_frames):
    """First frame of every cloak (4x), then one filmstrip row each (8 frames, 2x)."""
    k, pad = 4, 10
    names = list(all_frames)
    cw, ch = pixkit.W * k, pixkit.H * k
    per_row = 5
    rows = (len(names) + per_row - 1) // per_row
    top_h = rows * (ch + pad) + pad
    sk = 2
    strip_h = pixkit.H * sk + pad
    width = max(per_row * (cw + pad) + pad, 10 * (pixkit.W * sk + 6) + 2 * pad)
    sheet = np.full((top_h + len(names) * strip_h + pad, width, 3), 22, np.uint8)
    for i, n in enumerate(names):
        x, y = pad + (i % per_row) * (cw + pad), pad + (i // per_row) * (ch + pad)
        sheet[y:y + ch, x:x + cw] = up(all_frames[n][0], k)
    for i, n in enumerate(names):
        y = top_h + i * strip_h
        for j in range(10):
            f = j * FRAMES // 10
            x = pad + j * (pixkit.W * sk + 6)
            sheet[y:y + pixkit.H * sk, x:x + pixkit.W * sk] = up(all_frames[n][f], sk)
    path = PREVIEW / "contact_sheet.png"
    Image.fromarray(sheet).save(path)
    print("contact sheet:", path)


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] == "--look":
        for a in args[1:]:
            look(a)
    else:
        done = {n: render(n) for n in (args or SCENES)}
        if not args:
            contact(done)
