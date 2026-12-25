#!/usr/bin/env python3
"""Preview GIFs of the block pets, laid out like the reference previews: 720 x 360, the idle loop seen from the front
and from behind on a plain dark background, plus the first frame as <id>_static.png.

    PYTHONPATH=$HOME/.cache/velo-cape3d-deps python3 tools/cosmetics/blockpets/make_gifs.py [ids...]

Rendered from the game's pet files with the Store renderer (texel-exact sampling), 20 frames a second, one shared
palette without dithering so the flat pixel colours stay flat and the file stays small."""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))
import designs  # noqa: E402
import render_pet_previews as rpp  # noqa: E402

CELL, FPS = 360, 20
DARK = np.array([0.0105, 0.0105, 0.0135], dtype="f4")   # about #18181d after tone mapping


def make(r, pet_id, out):
    st = rpp.Studio(r, pet_id)
    pet = st.pet
    count = int(round(pet.frames / pet.d["fps"] * FPS))
    key = CELL * 3
    st.backdrops[key] = np.broadcast_to(DARK, (key, key, 3)).copy()
    frames = []
    for k in range(count):
        f = k / count * pet.frames
        im = Image.new("RGB", (CELL * 2, CELL))
        im.paste(st.shot(f, st.still_az, CELL, st.turn, ss=3), (0, 0))
        im.paste(st.shot(f, st.still_az + math.radians(180), CELL, st.turn, ss=3), (CELL, 0))
        frames.append(im)
    frames[0].save(out / f"{pet_id}_static.png", optimize=True)
    strip = Image.new("RGB", (CELL * 2, CELL * min(8, count)))
    for i in range(strip.height // CELL):
        strip.paste(frames[i * count // (strip.height // CELL)], (0, i * CELL))
    palette = strip.quantize(96, method=Image.MEDIANCUT, dither=Image.NONE)
    quant = [im.quantize(palette=palette, dither=Image.NONE) for im in frames]
    quant[0].save(out / f"{pet_id}_preview.gif", save_all=True, append_images=quant[1:], duration=1000 // FPS, loop=0, optimize=False, disposal=1)
    print(f"{pet_id}: {count} frames, {(out / f'{pet_id}_preview.gif').stat().st_size // 1024} KB")


def main():
    ids = sys.argv[1:] or [d().id for d in designs.ALL]
    out = HERE / "preview"
    out.mkdir(exist_ok=True)
    r = rpp.Renderer()
    for pet_id in ids:
        make(r, pet_id, out)


if __name__ == "__main__":
    main()
