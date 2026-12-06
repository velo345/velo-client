#!/usr/bin/env python3
"""Tint check for all recolourable bodywear: every item in its own colours and in four picked colours (what the game's
and the launcher's WearTint.colorize makes of its mask), one row per item, on the grey stand like the Store picture.

    python3 tools/cosmetics/blockwear/tintsweep.py [--out <png-prefix>] [--cover] [id ...]

--cover: only list how much of each item's surface the mask reaches (share of mesh area)."""
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import wearrender as wr  # noqa: E402

SEED = HERE.parents[2] / "server/cosmetics-seed"
COLOURS = [0xD62E3A, 0x2F6FE0, 0x1C1C20, 0xF2F2F2]


def lum(c):
    return (0.3 * c[..., 0] + 0.59 * c[..., 1] + 0.11 * c[..., 2]) / 255.0


def colorize(tex, mask, rgb):
    """WearTint.colorize in numpy."""
    out = tex.copy()
    sel = mask > 5
    if not sel.any():
        return out
    w = mask / 255.0
    bins = np.zeros(256)
    np.add.at(bins, np.minimum(255, (lum(tex)[sel] * 255).astype(int)), w[sel])
    median = int(np.searchsorted(np.cumsum(bins), bins.sum() / 2))
    base = max(0.006, (min(median, 255) + 0.5) / 255.0)     # the median of the masked brightness, like WearTint.colorize
    t = np.array([(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255]) / 255.0
    ratio = (lum(tex) / base)[..., None]
    low = t * ratio
    lift = np.minimum(0.6, (ratio - 1) * 0.45)
    high = t + (1 - t) * lift
    new = np.where(ratio <= 1, low, high)
    o = tex[..., :3] / 255.0
    amount = (mask / 255.0)[..., None]
    res = np.where(sel[..., None], o + (new - o) * amount, o)
    out[..., :3] = np.clip(np.round(res * 255), 0, 255)
    return out


def items():
    for i in json.loads((SEED / "seed.json").read_text())["items"]:
        f = i["files"]
        if i["type"] == "wear" and "mesh" in f and "mask" in f:
            yield i


def surface_cover(i):
    f = i["files"]
    v, t = wr.load(SEED / f["mesh"])
    n = 8
    w = np.array([(a, b, 1 - a - b) for a, b in [((p + 0.5) / n, (q + 0.5) / n) for p in range(n) for q in range(n - p)] if 1 - a - b > 0.02])
    uv = np.einsum("sk,tkc->tsc", w, v[t][:, :, 6:8]).reshape(-1, 2)
    m = np.array(Image.open(SEED / f["mask"]).convert("L"))
    h, wd = m.shape
    return float((m[np.clip((uv[:, 1] * h).astype(int), 0, h - 1), np.clip((uv[:, 0] * wd).astype(int), 0, wd - 1)] > 5).mean())


def tile(i, tex):
    f = i["files"]
    meta_bone = i["model"]["bone"]
    mirror = i["model"].get("mirror")
    ms = []
    for left in ((False, True) if mirror else (False,)):
        verts, tris = wr.load(SEED / (f["mesh_l"] if left else f["mesh"]))
        ms.append((wr.placed(verts, mirror if left else meta_bone), tris, tex))
    verts = np.concatenate([m[0] for m in ms])
    lo, hi = verts[:, :3].min(0), verts[:, :3].max(0)
    slot = i["slot"]
    if meta_bone == "head":
        lo, hi, yaw = np.minimum(lo, (-4, -8, -4)), np.maximum(hi, (4, 1, 4)), -30
    elif slot == "feet":
        lo, hi, yaw = np.minimum(lo, (-4, 15, -2)), np.maximum(hi, (4, 24, 2)), -38
    elif slot in ("wrist", "ankle"):
        lo, hi, yaw = lo - 2.0, hi + 2.0, -40
    else:
        lo, hi, yaw = np.minimum(lo, (-6, -6, -2)), np.maximum(hi, (6, 12, 2)), 152
    centre = (lo + hi) / 2
    zoom = min(224 / (np.hypot(hi[0] - lo[0], hi[2] - lo[2]) + 1.5), 168 / (hi[1] - lo[1] + 3.0))
    img, _ = wr.draw(wr.stand(meta_bone) + ms, size=(224, 168), yaw=yaw, pitch=14, zoom=zoom, centre=tuple(centre), background=(70, 74, 86))
    return img


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if "--out" in sys.argv:
        out = sys.argv[sys.argv.index("--out") + 1]
        args.remove(out)
    else:
        out = "/tmp/tintsweep"
    its = [i for i in items() if not args or i["id"][5:] in args or i["id"] in args]
    if "--cover" in sys.argv:
        for c, i in sorted((surface_cover(i), i) for i in its):
            print(f"{c:5.2f} {i['id']}")
        return
    per = 12
    for page in range(0, len(its), per):
        chunk = its[page:page + per]
        sheet = Image.new("RGB", (224 * 5, 168 * len(chunk)), (70, 74, 86))
        d = ImageDraw.Draw(sheet)
        for r, i in enumerate(chunk):
            f = i["files"]
            tex = np.array(Image.open(SEED / f["texture"]).convert("RGBA"), float)
            mask = np.array(Image.open(SEED / f["mask"]).convert("L"), float)
            for k, rgb in enumerate([None] + COLOURS):
                sheet.paste(tile(i, tex if rgb is None else colorize(tex, mask, rgb)), (k * 224, r * 168))
            d.text((6, r * 168 + 4), i["id"][5:], fill=(255, 255, 255))
        sheet.save(f"{out}_{page // per}.png")
        print(f"{out}_{page // per}.png")


main()
