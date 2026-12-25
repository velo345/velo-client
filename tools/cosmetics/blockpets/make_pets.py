#!/usr/bin/env python3
"""Builds the block pets: designs.py -> models/<id>.bbmodel (+ <id>.pet.json) -> the game's pet files (bb2pet.py), and a
contact sheet of all of them (three-quarter and side view) rendered from those files.

    PYTHONPATH=$HOME/.cache/velo-cape3d-deps python3 tools/cosmetics/blockpets/make_pets.py [ids...] [--keep] [--sheet FILE] [--clips ID]

--keep     leave the .bbmodel files alone (they were edited in Blockbench) and only convert + render them
--sheet    where the contact sheet goes (default tools/cosmetics/blockpets/preview/contact.png)
--clips    also a strip of frames from every clip of that pet (preview/clips_<id>.png), to check the animation

Afterwards: tools/cosmetics/render_pet_previews.py <ids> for the Store / Locker pictures, tools/assets/remote_assets.py
for the manifests."""
import argparse
import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))

import bb2pet  # noqa: E402
import designs  # noqa: E402


def contact(ids, path, cell=384):
    import render_pet_previews as rpp
    from PIL import Image
    r = rpp.Renderer()
    sheet = Image.new("RGB", (cell * 2 * min(5, len(ids)), cell * math.ceil(len(ids) / 5)))
    for i, pet_id in enumerate(ids):
        st = rpp.Studio(r, pet_id)
        x, y = (i % 5) * cell * 2, (i // 5) * cell
        sheet.paste(st.shot(0.0, st.still_az, cell), (x, y))
        sheet.paste(st.shot(0.0, math.radians(-90), cell, st.turn), (x + cell, y))
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(path)
    print("contact sheet:", path)


def clip_strip(pet_id, path, cell=256, shots=8):
    import render_pet_previews as rpp
    from PIL import Image
    r = rpp.Renderer()
    names = list(rpp.Pet(pet_id).d["clips"])
    sheet = Image.new("RGB", (cell * shots, cell * len(names)))
    for row, name in enumerate(names):
        st = rpp.Studio(r, pet_id, clip=name)
        for k in range(shots):
            sheet.paste(st.shot(k / shots * st.pet.clip["frames"], st.still_az, cell, st.turn), (k * cell, row * cell))
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(path)
    print("clip strip:", path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ids", nargs="*")
    ap.add_argument("--keep", action="store_true")
    ap.add_argument("--sheet", default=str(HERE / "preview/contact.png"))
    ap.add_argument("--clips")
    args = ap.parse_args()
    made = []
    for design in designs.ALL:
        pet = design()
        if args.ids and pet.id not in args.ids:
            continue
        if not args.keep:
            pet.write(HERE / "models")
        bb2pet.convert(pet.id)
        made.append(pet.id)
    contact(made, Path(args.sheet))
    if args.clips:
        clip_strip(args.clips, HERE / f"preview/clips_{args.clips}.png")


if __name__ == "__main__":
    main()
