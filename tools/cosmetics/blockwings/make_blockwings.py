#!/usr/bin/env python3
"""Builds the block wings: paints the textures, writes models/<id>.bbmodel (+ .png, .rig.json), converts them
to the game's .vmesh (bb2vmesh.py) and renders the previews.

    python3 tools/cosmetics/blockwings/make_blockwings.py [id ...] [--no-models] [--out <folder for the pictures>]

--no-models: keep the .bbmodel files as they are (after editing them in Blockbench) and only convert + render.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import bb2vmesh  # noqa: E402
import designs  # noqa: E402
import render  # noqa: E402

MODELS = HERE / "models"
SEED = bb2vmesh.SEED


def card(id, name, quads, out, scale):
    halves, mode = render.load(SEED / "wings" / f"{id}.vmesh", scale)
    tex = np.array(Image.open(SEED / "wings" / f"{id}.png").convert("RGBA"))
    back, _ = render.draw(halves, mode, tex, size=(520, 560), yaw=0, pitch=6, zoom=230, centre=(0, 0.5), seconds=1.0)
    side, _ = render.draw(halves, mode, tex, size=(460, 560), yaw=48, pitch=14, zoom=230, centre=(0, 0.5), seconds=1.0)
    # close from the side and above: the frame's thickness
    flap, _ = render.draw(halves, mode, tex, size=(460, 560), yaw=66, pitch=30, zoom=330, centre=(0.05, 0.38), seconds=1.0, sweep=0.6)
    sheet = Image.new("RGB", (520 + 460 + 460, 600), (17, 18, 24))
    sheet.paste(back, (0, 40))
    sheet.paste(side, (520, 40))
    sheet.paste(flap, (980, 40))
    d = ImageDraw.Draw(sheet)
    d.text((16, 12), f"{name}   -   {quads} quads   -   back / three-quarter / close side view", fill=(230, 232, 240))
    sheet.save(out / f"{id}.png")
    # the catalog thumbnail: 3/4 from behind, no figure, see-through background
    img, a = render.draw(halves, mode, tex, size=(384, 288), yaw=28, pitch=12, zoom=190, centre=(0, 0.42), seconds=1.0, figure=False,
                         background=(0, 0, 0), glow_boost=False)
    img.putalpha(a)
    img.save(SEED / "wings" / f"{id}_preview.png", optimize=True)
    return sheet


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    out = Path(sys.argv[sys.argv.index("--out") + 1]) if "--out" in sys.argv else HERE / "preview"
    if "--out" in sys.argv:
        args.remove(str(out))
    out.mkdir(parents=True, exist_ok=True)
    MODELS.mkdir(exist_ok=True)
    cards = []
    for make in designs.ALL:
        m = make()
        if args and m.id not in args:
            continue
        if "--no-models" not in sys.argv:
            m.write(MODELS)
        halves, mode, texture, rig = bb2vmesh.convert(MODELS / f"{m.id}.bbmodel")
        bb2vmesh.write_vmesh(SEED / "wings" / f"{m.id}.vmesh", halves, mode)
        bb2vmesh.export_texture(texture, SEED / "wings" / f"{m.id}.png")
        quads = sum(len(h["tris"]) for h in halves) // 2
        if "--no-seed" not in sys.argv:
            bb2vmesh.upsert_seed(bb2vmesh.seed_item(m.id, rig), bb2vmesh.COLLECTION)
        cards.append(card(m.id, m.name, quads, out, rig.get("scale", 1.0)))
        print(f"{m.id}: {quads} quads")
    if not args and cards:
        thumbs = [c.resize((960, 400), Image.LANCZOS) for c in cards]
        cols = 2
        rows = (len(thumbs) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * 960, rows * 400), (17, 18, 24))
        for i, t in enumerate(thumbs):
            sheet.paste(t, (i % cols * 960, i // cols * 400))
        sheet.save(out / "contact_sheet.png")


if __name__ == "__main__":
    main()
