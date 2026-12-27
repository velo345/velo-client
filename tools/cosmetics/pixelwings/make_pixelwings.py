#!/usr/bin/env python3
"""Builds the pixel wings into server/cosmetics-seed (mesh with animated texture, still picture, thumbnail, seed entry).

    python3 tools/cosmetics/pixelwings/make_pixelwings.py [id ...] [--gifs] [--no-seed] [--out <folder for the pictures>]
"""
import argparse
import json
import math
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path[:0] = [str(HERE), str(HERE.parent / "blockwings")]
_argv, sys.argv = sys.argv, sys.argv[:1]
import bb2vmesh  # noqa: E402
import designs  # noqa: E402
import kit  # noqa: E402
import make_blockwings as shots  # noqa: E402  (the skin and the picture settings)
import render  # noqa: E402
sys.argv = _argv

SEED = bb2vmesh.SEED
COLLECTION = {"id": "pixelcraft", "name": "Pixelcraft", "tag": "ANIMATED COLLECTION",
              "description": "Half flat, half 3D: chunky pixel wings with textures that really move."}
BG = shots.BG


def seed_text(seed):
    """seed.json as it is kept in git: tabs, but the models of shields on one line each."""
    seed = json.loads(json.dumps(seed))         # the caller's copy keeps its models
    models = []
    for item in seed["items"]:
        if "bone" not in (item.get("model") or {"bone": 0}):
            models.append(json.dumps(item["model"], separators=(",", ":")))
            item["model"] = f"@model{len(models) - 1}@"
    text = json.dumps(seed, indent="\t") + "\n"
    return re.sub(r'"@model(\d+)@"', lambda m: models[int(m[1])], text)


def shot(halves, mode, frames, ms, seconds, yaw, size=(300, 330), zoom=86, ss=1, centre=(0, .42), sweep=.36, **kw):
    tex = frames[int(seconds * 1000 / ms) % len(frames)]
    args = dict(skin=shots.SKIN, slim=shots.SLIM, background=BG, pitch=4, lift=.06)
    args.update(kw)
    return render.draw(halves, mode, tex, size=size, yaw=yaw, zoom=zoom, ss=ss, centre=centre, seconds=seconds, sweep=sweep, **args)


def thumbnail(halves, mode, frames, ms, size=(384, 288), margin=8):
    """The shop picture: the whole wings, as large as they fit."""
    pic, alpha = shot(halves, mode, frames, ms, .5, 28, (760, 760), 110, 2, (0, .32), figure=False, background=(0, 0, 0), pitch=12, glow_boost=False)
    pic.putalpha(alpha)
    pic = pic.crop(alpha.point(lambda v: 255 * (v > 24)).getbbox())
    k = min((size[0] - 2 * margin) / pic.width, (size[1] - 2 * margin) / pic.height)
    pic = pic.resize((round(pic.width * k), round(pic.height * k)), Image.Resampling.LANCZOS)
    out = Image.new("RGBA", size)
    out.paste(pic, ((size[0] - pic.width) // 2, (size[1] - pic.height) // 2))
    return out


def gif(images, path, ms):
    pal = Image.new("RGB", (images[0].width, images[0].height * 4))
    for i in range(4):
        pal.paste(images[i * len(images) // 4], (0, images[0].height * i))
    pal = pal.quantize(200, dither=Image.Dither.NONE)
    images = [i.quantize(palette=pal, dither=Image.Dither.NONE) for i in images]
    images[0].save(path, save_all=True, append_images=images[1:], duration=ms, loop=0, disposal=1)


def main():
    p = argparse.ArgumentParser()
    p.add_argument("ids", nargs="*")
    p.add_argument("--gifs", action="store_true")
    p.add_argument("--no-seed", action="store_true")
    p.add_argument("--out", type=Path, default=HERE / "preview")
    a = p.parse_args()
    a.out.mkdir(parents=True, exist_ok=True)
    cards = []
    for make in designs.ALL:
        w = make()
        if a.ids and w.id not in a.ids:
            continue
        old = SEED / "wings" / f"{w.id}.vmesh"
        if old.exists() and b"VFR1" not in old.read_bytes():
            raise SystemExit(f"{w.id}: other wings already use this id (their mesh has no frames), pick another one")
        w.save(SEED)
        # from here on only the written files are used: the pictures show what a client gets
        mesh = SEED / "wings" / f"{w.id}.vmesh"
        halves, mode = render.load(mesh)
        frames, ms = kit.read_frames(mesh)
        grey = frames
        if w.tint:
            frames = kit.tinted(grey, w.tint)
        thumbnail(halves, mode, frames, ms).save(SEED / "wings" / f"{w.id}_preview.png", optimize=True)
        if not a.no_seed:
            before = seed_text(json.loads((SEED / "seed.json").read_text()))
            assert before == (SEED / "seed.json").read_text(), "seed.json is written differently than expected"
            item = bb2vmesh.seed_item(w.id, dict(w.meta, collection=COLLECTION["id"]))
            if w.meta.get("glow"):
                item["glow"] = True
            bb2vmesh.upsert_seed(item, COLLECTION)
            (SEED / "seed.json").write_text(seed_text(json.loads((SEED / "seed.json").read_text())))
        row = [shot(halves, mode, frames, ms, 0, 180, ss=2)[0], shot(halves, mode, frames, ms, 0, 0, ss=2)[0], shot(halves, mode, frames, ms, 5 * ms / 1000, 42, ss=2)[0],
               shot(halves, mode, frames, ms, 10 * ms / 1000, 88, ss=2)[0]]
        card = Image.new("RGB", (1200, 330), BG)
        for i, s in enumerate(row):
            card.paste(s, (300 * i, 0))
        ImageDraw.Draw(card).text((10, 8), w.name, fill=(235, 235, 245))
        card.save(a.out / f"{w.id}.png")
        cards.append(card)
        if w.tint:
            show = [shot(halves, mode, kit.tinted(grey, c), ms, .3, 0, ss=2)[0] for c in ("#ff2626", "#ffb526", "#33ff26", "#26ffff", "#b526ff", "#ff26b5", "#ffffff")]
            strip = Image.new("RGB", (300 * len(show), 330), BG)
            for i, s in enumerate(show):
                strip.paste(s, (300 * i, 0))
            strip.save(a.out / f"{w.id}_colours.png")
        if a.gifs:
            # two wingbeats over a whole number of texture loops
            loops = max(1, round(3200 / (ms * len(frames))))
            total = loops * len(frames)
            pics = []
            for f in range(total):
                q = f / total
                swing = dict(sweep=.36 + .22 * math.sin(q * 4 * math.pi), bend=.18 * math.sin(q * 4 * math.pi - .8))
                pic = Image.new("RGB", (600, 330), BG)
                for i, yaw in enumerate((0, 180)):
                    pic.paste(shot(halves, mode, frames, ms, f * ms / 1000, yaw + 26 * math.sin(q * 2 * math.pi), **swing)[0], (300 * i, 0))
                pics.append(pic)
            gif(pics, a.out / f"{w.id}.gif", ms)
        print(f"{w.id}: {sum(len(h['tris']) for h in halves) // 2} quads, atlas {frames.shape[2]}x{frames.shape[1]} x{len(frames)}, {mesh.stat().st_size // 1024} KB")
    if len(cards) > 1:
        sheet = Image.new("RGB", (1200, 330 * len(cards)), BG)
        for i, c in enumerate(cards):
            sheet.paste(c, (0, 330 * i))
        sheet.save(a.out / "_all.png")


if __name__ == "__main__":
    main()
