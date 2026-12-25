#!/usr/bin/env python3
"""The Store / Locker pictures of the hand and foot effects (wear_fx_*): the launcher's own 3D player (the same code that
draws them live in the Locker and on the Store pages) rendered with the Rust example `limb_fx_gate` on a transparent
background, cut to the hands or the feet.

    GATE_TRANSPARENT=1 limb_fx_gate <resources> <steve.png> <dir> 0 "" 1100 1560 -95      # renders <dir>/<effect>_<k>.png
    python3 tools/cosmetics/blockwear/fx_previews.py <dir> [--seed]

Writes server/cosmetics-seed/wear/fx_<id>_preview.png (384 x 288) and, with --seed, bumps the seed entries' rev + hash."""
import hashlib
import json
import sys
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import make_blockwear as mb  # noqa: E402

OUT = mb.OUT
HANDS = ("flamegloves", "frostgloves", "voltgloves")
FEET = ("flameboots", "voidboots", "galeboots")
# which render of a run to show, and the box (in the 1100 x 1560 render) cut out: hands / feet, 4 : 3
FRAME = {"flamegloves": "1", "frostgloves": "2", "voltgloves": "2", "flameboots": "1", "voidboots": "1", "galeboots": "1"}
HAND_BOX = (170, 560, 930, 1130)
FOOT_BOX = (170, 925, 930, 1495)


def card(dir_, id):
    im = Image.open(Path(dir_) / f"{id}_{FRAME[id]}.png").convert("RGBA")
    box = HAND_BOX if id in HANDS else FOOT_BOX
    w = box[2] - box[0]
    h = round(w * 3 / 4)
    box = (box[0], box[1], box[2], box[1] + h)
    return im.crop(box).resize((384, 288), Image.LANCZOS)


def main():
    dir_ = sys.argv[1]
    for id in HANDS + FEET:
        card(dir_, id).save(OUT / f"fx_{id}_preview.png", optimize=True)
        print("wrote", f"fx_{id}_preview.png")
    if "--seed" in sys.argv:
        path = OUT.parent / "seed.json"
        text = path.read_text()
        seed = json.loads(text)
        for item in seed["items"]:
            if item["id"].startswith("wear_fx_"):
                f = item["files"]
                digest = hashlib.sha256(b"".join((OUT.parent / p).read_bytes() for p in f.values())).hexdigest()[:16]
                if item.get("hash") != digest:
                    item["rev"] = item.get("rev", 0) + 1
                    item["hash"] = digest
        path.write_text(mb.seed_text(text, seed))


if __name__ == "__main__":
    main()
