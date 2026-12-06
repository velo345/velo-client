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


def find_skin():
    """The owner's equipped skin from the launcher's library (never copied into the repository): (pixels, slim) or (None, False)."""
    import json
    root = Path.home() / ".velo-client" / "skins"
    try:
        lib = json.loads((root / "library.json").read_text())
        entry = next(s for s in lib["skins"] if s["id"] == lib["equippedId"])
        return np.array(Image.open(root / f"{entry['id']}.png").convert("RGBA")), bool(entry.get("slim"))
    except Exception:
        return None, False


SKIN, SLIM = find_skin()
BG = (26, 26, 30)
IMPORTED = [("onyx", "Onyx Wings"), ("ivory", "Ivory Wings")]
GIFS = "--gifs" in sys.argv
POSE = dict(sweep=0.42, lift=0.07)      # the reference's rest pose: 24 degrees back, 4 up


def static(halves, mode, tex):
    """Front + back on the owner's skin, 720x360 - the same picture the reference wings come with."""
    kw = dict(skin=SKIN, slim=SLIM, seconds=1.0, background=BG, size=(360, 360), zoom=100, pitch=4, **POSE)
    out = Image.new("RGB", (720, 360), BG)
    out.paste(render.draw(halves, mode, tex, yaw=180, centre=(0, 0.48), **kw)[0], (0, 0))
    out.paste(render.draw(halves, mode, tex, yaw=0, centre=(0, 0.48), **kw)[0], (360, 0))
    return out


def preview_gif(halves, mode, tex, path, frames=40, ms=90):
    """The moving preview, like the reference's: front and back side by side, the wings beating twice a loop while
    the view sways once."""
    import math
    shots = []
    for f in range(frames):
        p = f / frames
        turn = 32 * math.sin(p * 2 * math.pi)
        kw = dict(skin=SKIN, slim=SLIM, seconds=p * frames * ms / 1000, background=BG, size=(360, 360), zoom=100, pitch=4, ss=1,
                  sweep=POSE["sweep"] + 0.28 * math.sin(p * 4 * math.pi), lift=POSE["lift"])
        shot = Image.new("RGB", (720, 360), BG)
        shot.paste(render.draw(halves, mode, tex, yaw=180 + turn, centre=(0, 0.48), **kw)[0], (0, 0))
        shot.paste(render.draw(halves, mode, tex, yaw=turn, centre=(0, 0.48), **kw)[0], (360, 0))
        shots.append(shot)
    pal = Image.new("RGB", (720, 360 * 4))
    for i in range(4):
        pal.paste(shots[i * frames // 4], (0, 360 * i))
    pal = pal.quantize(96, dither=Image.Dither.NONE)
    shots = [s.quantize(palette=pal, dither=Image.Dither.NONE) for s in shots]
    shots[0].save(path, save_all=True, append_images=shots[1:], duration=ms, loop=0, optimize=True, disposal=1)


def card(id, name, quads, out, scale):
    halves, mode = render.load(SEED / "wings" / f"{id}.vmesh", scale)
    tex = np.array(Image.open(SEED / "wings" / f"{id}.png").convert("RGBA"))
    st = static(halves, mode, tex)
    st.save(out / f"{id}_static.png")
    if GIFS:
        preview_gif(halves, mode, tex, out / f"{id}_preview.gif")
    kw = dict(skin=SKIN, slim=SLIM, seconds=1.0, background=BG, **POSE)
    views = [("three-quarter", render.draw(halves, mode, tex, size=(400, 360), yaw=50, pitch=14, zoom=100, centre=(0, 0.45), **kw)[0]),
             ("side", render.draw(halves, mode, tex, size=(300, 360), yaw=90, pitch=0, zoom=150, centre=(0.3, 0.45), **kw)[0]),
             ("top", render.draw(halves, mode, tex, size=(400, 360), yaw=0, pitch=89, zoom=125, centre=(0, 0.5), **kw)[0])]
    sheet = Image.new("RGB", (720 + sum(v.width for _, v in views), 390), BG)
    d = ImageDraw.Draw(sheet)
    sheet.paste(st, (0, 30))
    x = 720
    for label, v in views:
        sheet.paste(v, (x, 30))
        d.text((x + 10, 34), label, fill=(150, 154, 170))
        x += v.width
    d.text((12, 8), f"{name}   -   {quads} quads   -   front / back", fill=(230, 232, 240))
    sheet.save(out / f"{id}.png")
    # the catalog thumbnail: 3/4 from behind, no figure, see-through background
    img, a = render.draw(halves, mode, tex, size=(384, 288), yaw=28, pitch=12, zoom=105, centre=(0, 0.3), seconds=1.0, figure=False,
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
    built = []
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
        built.append((m.id, m.name))
        print(f"{m.id}: {quads} quads")
    if not args and cards:
        # the comparison: the owner's own wings first, then ours, all in the same front + back picture
        ref = Path.home() / "Dokumente/VSCode/Fast Client/wings"
        tiles = []
        for r in ("dragon_ember", "bat_black", "butterfly_wings"):
            p = ref / r / f"{r}_static.png"
            if p.exists():
                tiles.append(("REFERENCE  " + r, Image.open(p).convert("RGB")))
        tiles += [(mm, Image.open(out / f"{i}_static.png")) for i, mm in built]
        # the owner's own wings taken in as they are (import_owner_wings.py)
        tiles += [(mm, Image.open(out / f"{i}_static.png")) for i, mm in IMPORTED if (out / f"{i}_static.png").exists()]
        cols = 3
        rows = (len(tiles) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * 720, rows * 384), BG)
        d = ImageDraw.Draw(sheet)
        for i, (label, t) in enumerate(tiles):
            sheet.paste(t, (i % cols * 720, i // cols * 384 + 24))
            d.text((i % cols * 720 + 12, i // cols * 384 + 8), label, fill=(230, 232, 240))
        sheet.save(out / "contact_sheet.png")
        depth = [Image.open(out / f"{i}.png").crop((720, 0, 1820, 390)) for i, _ in built]
        sheet = Image.new("RGB", (2200, 390 * ((len(depth) + 1) // 2)), BG)
        for i, t in enumerate(depth):
            sheet.paste(t, (i % 2 * 1100, i // 2 * 390))
            ImageDraw.Draw(sheet).text((i % 2 * 1100 + 12, i // 2 * 390 + 8), built[i][1], fill=(230, 232, 240))
        sheet.save(out / "depth_sheet.png")


if __name__ == "__main__":
    main()
