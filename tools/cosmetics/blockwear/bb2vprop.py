#!/usr/bin/env python3
"""Turns a Blockbench model of a piece of bodywear (.bbmodel, "Generic Model") into Velo Client's bodywear files.

    python3 tools/cosmetics/blockwear/bb2vprop.py tools/cosmetics/blockwear/models/<id>.bbmodel [more.bbmodel ...]

Writes server/cosmetics-seed/wear/<id>.vprop (shoes: also <id>_l.vprop, the mirror image for the left leg), <id>.png,
<id>_mask.png (when it can be recoloured) and <id>.json
(what tools/cosmetics/make_wear.py reads). The picture <id>_preview.png and the seed entry come from
make_blockwear.py (--no-models keeps the .bbmodel files as edited in Blockbench).

What the model needs (make_blockwear.py writes exactly this, and it survives editing in Blockbench):
  - the wearer faces north and stands on y = 0 (neck at y = 24); the locked "wearer" group is only there to model against
  - one top-level group named after the bone the item rides on: head or body (rightArm, leftArm, rightLeg, leftLeg work too);
    shoes are modelled on the right leg only ("mirror": "leftLeg" in <id>.wear.json gives the left one)
  - one texture (64, 128 or 256 px, 4 texels per skin pixel)
  - next to it <id>.wear.json (name, slot, price, accent, description) and, for recolourable items, <id>_mask.png:
    white where a colour pick repaints, laid out like the texture

.vprop: "VPRP", int 1, int vertices, vertices * 8 floats (x y z, normal, u v), int indices, indices * int -
bone space in skin pixels: x = the wearer's left, y down, z back.
"""
import base64
import io
import json
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.append(str(Path(__file__).resolve().parents[1] / "blockwings"))
from bb2vmesh import CORNERS, bleed, euler  # noqa: E402

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "server/cosmetics-seed/wear"
# the bones' pivots in the model (wearer facing north, y up)
PIVOTS = {"head": (0, 24, 0), "body": (0, 24, 0), "rightArm": (5, 22, 0), "leftArm": (-5, 22, 0), "rightLeg": (1.9, 12, 0), "leftLeg": (-1.9, 12, 0)}


def convert(path):
    """-> (bone, vertices (n, 8), triangles (m, 3), texture RGBA at model resolution)"""
    path = Path(path)
    bb = json.loads(path.read_text())
    tex = bb["textures"][0]
    texture = np.array(Image.open(io.BytesIO(base64.b64decode(tex["source"].split(",", 1)[1]))).convert("RGBA"))
    res = bb.get("resolution", {"width": texture.shape[1], "height": texture.shape[0]})
    ru, rv = res["width"], res["height"]
    elements = {e["uuid"]: e for e in bb["elements"] if e.get("type", "cube") == "cube"}
    groups = {g["uuid"]: g for g in bb.get("groups", [])}     # newer Blockbench: groups in their own list
    verts, tris = [], []

    def walk(node, mat, off, pivot):
        if isinstance(node, str) and node in groups:
            node = groups[node]
        if isinstance(node, str):
            e = elements.get(node)
            if e is None or e.get("visibility") is False or e.get("export") is False:
                return
            r = euler(e.get("rotation", (0, 0, 0)))
            o = np.array(e.get("origin", (0, 0, 0)), float)
            lo, hi = np.array(e["from"], float), np.array(e["to"], float)
            for face, corners in CORNERS.items():
                f = e["faces"].get(face)
                if not f or f.get("texture") is None:
                    continue
                u0, v0, u1, v1 = f["uv"]
                if u0 == u1 or v0 == v1:
                    continue
                pts = []
                for cx, cy, cz in corners:
                    p = np.array([hi[0] if cx else lo[0], hi[1] if cy else lo[1], hi[2] if cz else lo[2]])
                    pts.append(mat @ (r @ (p - o) + o) + off)
                uv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
                turn = int(f.get("rotation", 0)) // 90 % 4
                uv = uv[-turn:] + uv[:-turn] if turn else uv
                n = np.cross(pts[3] - pts[0], pts[1] - pts[0])
                if np.linalg.norm(n) < 1e-9:
                    continue
                n = n / np.linalg.norm(n)
                base = len(verts)
                for k in (0, 3, 2, 1):      # counter-clockwise seen from outside
                    p = pts[k] - pivot
                    verts.append((-p[0], -p[1], p[2], -n[0], -n[1], n[2], uv[k][0] / ru, uv[k][1] / rv))
                tris.extend([(base, base + 1, base + 2), (base, base + 2, base + 3)])
            return
        if node.get("export") is False or node.get("visibility") is False:
            return
        r = euler(node.get("rotation", (0, 0, 0)))
        o = np.array(node.get("origin", (0, 0, 0)), float)
        for child in node.get("children", []):
            walk(child, mat @ r, mat @ (o - r @ o) + off, pivot)

    bone = None
    for top in bb["outliner"]:
        if isinstance(top, str):
            top = groups.get(top)
        if isinstance(top, dict) and top["name"] in PIVOTS and top.get("export") is not False:
            if bone not in (None, top["name"]):
                raise SystemExit(f"{path.name}: one bone per item ({bone} and {top['name']})")
            bone = top["name"]
            walk(top, np.eye(3), np.zeros(3), np.array(PIVOTS[bone], float))
    if bone is None or not verts:
        raise SystemExit(f"{path.name}: needs a top-level group named head or body with cubes in it")
    return bone, np.array(verts), np.array(tris), texture


def write_vprop(path, verts, tris):
    out = io.BytesIO()
    out.write(b"VPRP")
    out.write(struct.pack(">ii", 1, len(verts)))
    out.write(verts.astype(">f4").tobytes())
    flat = tris.reshape(-1).astype(">i4")
    out.write(struct.pack(">i", len(flat)))
    out.write(flat.tobytes())
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(out.getvalue())


def scale(texture):
    return max(1, 512 // texture.shape[0])


def export_texture(texture, path):
    """Opaque, like the other bodywear textures: the gaps between the faces take their neighbours' colour, so smooth
    sampling (launcher, website) has no dark seams; enlarged without smoothing so the pixels stay crisp there."""
    done = bleed(texture, 4)
    done[done[:, :, 3] == 0, :3] = (24, 24, 28)
    img = Image.fromarray(done[:, :, :3], "RGB")
    img.resize((img.width * scale(texture), img.height * scale(texture)), Image.NEAREST).save(path, optimize=True)


def export_mask(mask_path, texture, path):
    img = Image.open(mask_path).convert("L").resize(texture.shape[1::-1], Image.NEAREST).convert("RGB")
    img.resize((img.width * scale(texture), img.height * scale(texture)), Image.NEAREST).save(path, optimize=True)


def build(path):
    """Converts one model into the seed folder. -> (id, info, quads)"""
    path = Path(path)
    id = path.stem
    info = json.loads(path.with_name(id + ".wear.json").read_text())
    bone, verts, tris, texture = convert(path)
    write_vprop(OUT / f"{id}.vprop", verts, tris)
    if info.get("mirror"):
        write_vprop(OUT / f"{id}_l.vprop", verts * (-1, 1, 1, -1, 1, 1, 1, 1), tris[:, ::-1])
    export_texture(texture, OUT / f"{id}.png")
    mask_path = path.with_name(id + "_mask.png")
    tint = bool(info.get("tint")) and mask_path.exists()
    if tint:
        export_mask(mask_path, texture, OUT / f"{id}_mask.png")
    meta = {"slot": info["slot"], "name": info["name"], "price": info.get("price", 1200), "accent": info.get("accent", "#ffffff"),
            "description": info.get("description", ""), "bone": bone, "mirror": info.get("mirror"), "tint": tint}
    (OUT / f"{id}.json").write_text(json.dumps(meta, indent=1, ensure_ascii=False))
    return id, meta, len(tris) // 2


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    for arg in sys.argv[1:]:
        id, meta, quads = build(arg)
        print(f"{id}: {quads} quads on the {meta['bone']} ({meta['slot']})")


if __name__ == "__main__":
    main()
