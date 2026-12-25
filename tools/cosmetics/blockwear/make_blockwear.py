#!/usr/bin/env python3
"""Builds the block bodywear: paints the textures, writes models/<id>.bbmodel (+ .png, _mask.png, .wear.json),
converts them to the game's .vprop (bb2vprop.py), checks the fit on a bare and an armored player and renders
the pictures.

    python3 tools/cosmetics/blockwear/make_blockwear.py [id ...] [--no-models] [--seed] [--gifs] [--out <folder>] [--skin <png> [--wide]]
        [--compare <folder of the owner's own set>]

--no-models: keep the .bbmodel files as they are (after editing them in Blockbench) and only convert + render.
--compare: also writes comparison.png, each item next to one of the owner's hand-made ones (the folder holds
    bodywear/<id>/<id>_static.png and headwear/<id>/<id>_static.png).
--gifs: also writes <id>_preview.gif, a turntable of each item on the skin (400 px, 48 frames).
Every run writes <id>.png (the fit card: bare and armored) and <id>_static.png (front + back on the skin).
--seed: add / refresh the items in server/cosmetics-seed/seed.json (new ones as "testing").
"""
import hashlib
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import bb2vprop  # noqa: E402
import weardesigns  # noqa: E402
import wearrender as wr  # noqa: E402

MODELS = HERE / "models"
OUT = bb2vprop.OUT
SEED = OUT.parent
BG = (24, 24, 30)
OLD_ITEMS = (HERE.parent / "wear/blender_wear.py").read_text()


def skin():
    """The wearer's skin: the one the owner has on in the launcher (or --skin <png> [--wide])."""
    if "--skin" in sys.argv:
        path, slim = Path(sys.argv[sys.argv.index("--skin") + 1]), "--wide" not in sys.argv
    else:
        folder = Path.home() / ".velo-client/skins"
        lib = json.loads((folder / "library.json").read_text())
        slim = next((s.get("slim", False) for s in lib["skins"] if s["id"] == lib.get("equippedId")), False)
        path = folder / f"{lib['equippedId']}.png"
    return np.array(Image.open(path).convert("RGBA"), float), slim


def views(meta):
    """Framed like the owner's own previews: the upper body for hats, the whole player for the back."""
    if meta["bone"] == "head":
        return dict(size=(360, 360), zoom=11.5, centre=(0, -3.0, 0))
    if meta["slot"] == "feet":
        return dict(size=(360, 360), zoom=13.0, centre=(0, 14.5, 0))
    return dict(size=(360, 360), zoom=9.0, centre=(0, 7.0, 0))


def card(id, meta, quads, report):
    tex, slim = skin()
    bare, fitted = wr.worn(OUT, id, meta), wr.worn(OUT, id, meta, fitted=True)
    feet, mask = meta["slot"] == "feet", meta["slot"] == "mask"
    # shoes: the last two in leggings (boots hide shoes in game); masks: from the side, then under a helmet
    shots = [(bare, -14, False), (bare, 200, False), (fitted, -70 if mask else -32, not mask), (fitted, -32 if mask else 150, True)]
    sheet = Image.new("RGB", (360 * len(shots), 360 + 26), BG)
    for k, (meshes, yaw, armor) in enumerate(shots):
        img, _ = wr.draw(wr.player(tex, slim, armor, boots=not feet) + meshes, yaw=yaw, pitch=10, background=BG, **views(meta))
        sheet.paste(img, (k * 360, 26))
    d = ImageDraw.Draw(sheet)
    note = "ok" if not report["bad"] else "FIX: " + ", ".join(report["bad"])
    what = "front / back / in leggings x2" if feet else "front / back / side / under a helmet" if mask else "front / back / in armor x2"
    d.text((10, 7), f"{meta['name']}  ({id}, {meta['slot']})  -  {quads} quads  -  {what}  -  fit: {note}",
           fill=(230, 232, 240) if not report["bad"] else (255, 120, 110))
    return sheet


def preview(id, meta):
    """The Store picture: the item on a grey stand-in, see-through background."""
    meshes = wr.worn(OUT, id, meta)
    verts = np.concatenate([m[0] for m in meshes])
    lo, hi = verts[:, :3].min(0), verts[:, :3].max(0)
    if meta["bone"] == "head":
        lo, hi = np.minimum(lo, (-4, -8, -4)), np.maximum(hi, (4, 1, 4))
        yaw = -30
    elif meta["slot"] == "feet":
        lo, hi = np.minimum(lo, (-4, 15, -2)), np.maximum(hi, (4, 24, 2))
        yaw = -38
    else:
        lo, hi = np.minimum(lo, (-6, -6, -2)), np.maximum(hi, (6, 12, 2))
        yaw = 152
    centre = (lo + hi) / 2
    zoom = min(384 / (np.hypot(hi[0] - lo[0], hi[2] - lo[2]) + 1.5), 288 / (hi[1] - lo[1] + 3.0))
    img, a = wr.draw(wr.stand(meta["bone"]) + meshes, size=(384, 288), yaw=yaw, pitch=14, zoom=zoom, centre=tuple(centre), background=(0, 0, 0))
    img.putalpha(a)
    img.save(OUT / f"{id}_preview.png", optimize=True)


def turntable(id, meta, out, frames=48, native=200, scale=2):
    """<id>_preview.gif: the item on the owner's skin, turning once - drawn small without smoothing and enlarged
    pixel for pixel, so it stays crisp and the file small."""
    tex, slim = skin()
    v = views(meta)
    meshes = wr.player(tex, slim) + wr.worn(OUT, id, meta)
    shots = []
    for k in range(frames):
        img, _ = wr.draw(meshes, size=(native, native), yaw=-360.0 * k / frames, pitch=10, zoom=v["zoom"] * native / 360,
                         centre=v["centre"], ss=1, background=BG)
        shots.append(img.resize((native * scale, native * scale), Image.NEAREST))
    # one palette for the whole loop, so only the pixels that move are stored
    strip = Image.new("RGB", (native * 8, native * (frames // 8)))
    for k, s in enumerate(shots):
        strip.paste(s.resize((native, native), Image.NEAREST), (k % 8 * native, k // 8 * native))
    palette = strip.quantize(255, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
    shots = [s.quantize(palette=palette, dither=Image.Dither.NONE) for s in shots]
    shots[0].save(out / f"{id}_preview.gif", save_all=True, append_images=shots[1:], duration=80, loop=0, optimize=False, disposal=1)


def compare(reference, out):
    ref = sorted(reference.glob("bodywear/*/*_static.png")) + sorted(reference.glob("headwear/*/*_static.png"))
    mine = [m.__name__ for m in weardesigns.ALL]
    mine = [i for i in mine if (out / f"{i}.png").exists()]
    slot = lambda i: json.loads((OUT / f"{i}.json").read_text())["slot"]
    # the back items first, like the reference folders - the Velo backpack next to his own backpack
    mine.sort(key=lambda i: (i != "velo_backpack", slot(i) != "back"))
    w, h = 480, 240
    n = len(mine)
    ref = [ref[k % len(ref)] for k in range(n)]
    sheet = Image.new("RGB", (w * 4, (h + 18) * ((n + 1) // 2) + 24), BG)
    d = ImageDraw.Draw(sheet)
    d.text((10, 6), "left of each pair: the owner's own set   -   right: the new block bodywear (same framing, the owner's skin)", fill=(230, 232, 240))
    for k in range(n):
        x, y = k % 2 * 2 * w, 24 + k // 2 * (h + 18)
        sheet.paste(Image.open(ref[k]).convert("RGB").resize((w, h), Image.LANCZOS), (x, y + 18))
        sheet.paste(Image.open(out / f"{mine[k]}.png").crop((0, 26, 720, 386)).resize((w, h), Image.LANCZOS), (x + w, y + 18))
        d.text((x + 8, y + 3), ref[k].stem.replace("_static", ""), fill=(150, 154, 170))
        d.text((x + w + 8, y + 3), mine[k], fill=(240, 200, 90))
    sheet.save(out / "comparison.png")


def seed_text(original, seed):
    """seed.json again, every item that did not change exactly as it was written (some hold long one-line lists
    other tools write that way), new and changed ones in the plain tab-indented form."""
    lines = original.split("\n")
    start = lines.index('\t"items": [')
    blocks, k = {}, start + 1
    while lines[k] == "\t\t{":
        end = next(j for j in range(k, len(lines)) if lines[j] in ("\t\t}", "\t\t},"))
        body = "\n".join(lines[k:end] + ["\t\t}"])
        blocks[json.loads(body)["id"]] = body
        k = end + 1
    assert lines[k] == "\t]", lines[k]
    ascii_only = original.isascii()
    out = []
    for item in seed["items"]:
        body = blocks.get(item["id"])
        if body is None or json.loads(body) != item:
            body = "\n".join("\t\t" + line for line in json.dumps(item, indent="\t", ensure_ascii=ascii_only).split("\n"))
        out.append(body)
    text = "\n".join(lines[:start + 1]) + "\n" + ",\n".join(out) + "\n" + "\n".join(lines[k:])
    assert json.loads(text) == seed
    return text


def upsert_seed(ids):
    """The same entry tools/cosmetics/make_wear.py writes; price, status and collection already in the seed are kept."""
    path = SEED / "seed.json"
    text = path.read_text()
    seed = json.loads(text)
    known = {i["id"]: i for i in seed["items"]}
    for id in ids:
        meta = json.loads((OUT / f"{id}.json").read_text())
        files = {"mesh": f"wear/{id}.vprop", "texture": f"wear/{id}.png", "preview": f"wear/{id}_preview.png"}
        if meta.get("mirror"):
            files["mesh_l"] = f"wear/{id}_l.vprop"
        if meta.get("tint"):
            files["mask"] = f"wear/{id}_mask.png"
        digest = hashlib.sha256(b"".join((SEED / f).read_bytes() for f in files.values())).hexdigest()[:16]
        entry = {"id": "wear_" + id, "rev": 1, "hash": digest, "type": "wear", "name": meta["name"], "description": meta["description"],
                 "price": meta["price"], "status": "testing", "collection": "wardrobe", "accent": meta["accent"], "slot": meta["slot"],
                 "model": {"bone": meta["bone"], **({"mirror": meta["mirror"]} if meta.get("mirror") else {})}, "files": files}
        old = known.get(entry["id"])
        if old:
            entry["price"], entry["status"], entry["collection"] = old.get("price", entry["price"]), old.get("status", "testing"), old.get("collection", "wardrobe")
            entry["rev"] = old.get("rev", 1) + (old.get("hash") != digest)
            old.clear()
            old.update(entry)
        else:
            seed["items"].append(entry)
    path.write_text(seed_text(text, seed))


def main():
    flags = [a for a in sys.argv[1:] if a.startswith("--")]
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    out = HERE / "preview"
    for flag in ("--out", "--skin", "--compare"):
        if flag in flags:
            args.remove(sys.argv[sys.argv.index(flag) + 1])
    if "--out" in flags:
        out = Path(sys.argv[sys.argv.index("--out") + 1])
    out.mkdir(parents=True, exist_ok=True)
    MODELS.mkdir(exist_ok=True)
    cards, done, failed = [], [], []
    for make in weardesigns.ALL:
        if args and make.__name__ not in args:
            continue
        if f'"{make.__name__}":' in OLD_ITEMS:
            raise SystemExit(f"{make.__name__}: that id belongs to an older bodywear item (tools/cosmetics/wear/blender_wear.py)")
        if "--no-models" not in flags:
            make().write(MODELS)
        id, meta, quads = bb2vprop.build(MODELS / f"{make.__name__}.bbmodel")
        verts, tris = wr.load(OUT / f"{id}.vprop")
        report = wr.fit(verts, tris, meta["slot"], meta["bone"])
        preview(id, meta)
        c = card(id, meta, quads, report)
        c.save(out / f"{id}.png")
        c.crop((0, 26, 720, 386)).save(out / f"{id}_static.png", optimize=True)      # front + back, like the owner's own _static.png
        cards.append(c)
        done.append(id)
        if "--gifs" in flags:
            turntable(id, meta, out)
        if report["bad"]:
            failed.append(id)
        print(f"{id}: {quads} quads  {json.dumps({k: v for k, v in report.items() if k != 'bad'})}  {'OK' if not report['bad'] else 'FIX ' + str(report['bad'])}")
    if "--seed" in flags:
        upsert_seed(done)
    if not args and cards:
        sheet = Image.new("RGB", (cards[0].width, sum(c.height for c in cards)), BG)
        y = 0
        for c in cards:
            sheet.paste(c, (0, y))
            y += c.height
        sheet.save(out / "contact_sheet.png")
    if "--compare" in flags:
        compare(Path(sys.argv[sys.argv.index("--compare") + 1]), out)
    if failed:
        raise SystemExit("fit check failed: " + ", ".join(failed))


if __name__ == "__main__":
    main()
