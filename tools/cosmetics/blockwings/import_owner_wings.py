#!/usr/bin/env python3
"""Takes wings the owner built himself in Blockbench (one group per wing: wing_r / wing_l, one texture without a
glow half) into models/ in the layout bb2vmesh.py reads, unchanged in shape and pixels.

    python3 tools/cosmetics/blockwings/import_owner_wings.py <model.bbmodel> <id> "<Name>" "<description>" <accent>

Then: make_blockwings.py is not needed - this converts, writes the seed item ("testing") and the previews itself.
"""
import base64
import io
import json
import sys
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import bb2vmesh  # noqa: E402

HINGE = (0.8, 19.2, 2.72)      # Velo's shoulder hinge (right wing), where the wing's own pivot goes
NAMES = {"wing_r": "wing_right", "wing_l": "wing_left"}


def main():
    src, id, name, description, accent = sys.argv[1:6]
    bb = json.loads(Path(src).read_text())
    by_id = {e["uuid"]: e for e in bb["elements"]}
    for group in bb["outliner"]:
        if not isinstance(group, dict) or group["name"] not in NAMES:
            continue
        group["name"] = NAMES[group["name"]]
        side = 1 if group["origin"][0] > 0 else -1
        move = [side * HINGE[0] - group["origin"][0], HINGE[1] - group["origin"][1], HINGE[2] - group["origin"][2]]
        group["origin"] = [group["origin"][i] + move[i] for i in range(3)]
        group["rotation"] = [0, 0, 0]       # the rest pose (swept back, a little up) comes from the game

        def shift(node):
            for child in node.get("children", []):
                if isinstance(child, dict):
                    child["origin"] = [child["origin"][i] + move[i] for i in range(3)]
                    shift(child)
                else:
                    e = by_id[child]
                    for key in ("from", "to", "origin"):
                        e[key] = [e[key][i] + move[i] for i in range(3)]
        shift(group)
    # the game's texture has the glow layer in the bottom half: add an empty one
    tex = bb["textures"][0]
    img = Image.open(io.BytesIO(base64.b64decode(tex["source"].split(",", 1)[1]))).convert("RGBA")
    tall = Image.new("RGBA", (img.width, img.height * 2), (0, 0, 0, 0))
    tall.paste(img, (0, 0))
    buf = io.BytesIO()
    tall.save(buf, "PNG")
    tex["source"] = "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()
    res = bb.get("resolution", {"width": img.width, "height": img.height})
    tex["height"] = tex["uv_height"] = res["height"] * 2
    bb["resolution"] = {"width": res["width"], "height": res["height"] * 2}
    bb["name"] = id
    models = HERE / "models"
    (models / f"{id}.bbmodel").write_text(json.dumps(bb))
    tall.save(models / f"{id}.png")
    rig = {"name": name, "description": description, "price": 2500, "accent": accent, "style": "bat", "glow": "none",
           "scale": 1.0, "bones": {}}
    (models / f"{id}.rig.json").write_text(json.dumps(rig, indent="\t") + "\n")
    halves, mode, texture, rig = bb2vmesh.convert(models / f"{id}.bbmodel")
    bb2vmesh.write_vmesh(bb2vmesh.SEED / "wings" / f"{id}.vmesh", halves, mode)
    bb2vmesh.export_texture(texture, bb2vmesh.SEED / "wings" / f"{id}.png")
    bb2vmesh.upsert_seed(bb2vmesh.seed_item(id, rig), bb2vmesh.COLLECTION)
    import make_blockwings
    out = HERE / "preview"
    make_blockwings.GIFS = True
    make_blockwings.card(id, name, sum(len(h["tris"]) for h in halves) // 2, out, 1.0)
    print(id, "span", round(halves[0]["span"], 2))


if __name__ == "__main__":
    main()
