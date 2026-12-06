#!/usr/bin/env python3
"""Turns a Blockbench model of a pair of wings (.bbmodel, "Generic Model") into Velo Client's wing assets.

    python3 tools/cosmetics/blockwings/bb2vmesh.py tools/cosmetics/blockwings/models/<id>.bbmodel [more.bbmodel ...]

Writes server/cosmetics-seed/wings/<id>.vmesh, <id>.png (1024 px, the model's texture enlarged 4x without
smoothing so the pixels stay crisp under the client's smooth sampling) and adds / updates the item in
server/cosmetics-seed/seed.json (new items start as "testing"). Put it on a running server with
tools/cosmetics/publish_wings.py <id>.

What the model needs (make_blockwings.py writes exactly this, and it survives editing in Blockbench):
  - two top-level groups, wing_right (+X) and wing_left (-X), their pivots on the shoulder hinge; the wearer
    faces north, body top at y = 24
  - groups inside them are the bones; <id>.rig.json next to the model says how each bone moves (by group
    name without the _right / _left ending): axis x|y|z, bend (how far it folds with the wingbeat), amp / hz /
    phase (its own flutter, radians / beats per second / 0..1), bob (floats up and down, blocks)
  - one texture: colour in the top half, the glow layer in the bottom half at the same place (left empty: no glow)

.vmesh: the layout import_wings.py describes (older clients read just that and bend the wing smoothly), then
    "VBN1" int glowMode (-1 none, 0 steady, 1 breathing, 2 flicker, 3 running out from the shoulder), per half:
    int bones, bones * (int parent, float pivotX pivotY pivotZ, int axis, float bend amp hz phase bob),
    vertexCount * byte bone, vertexCount * byte glow (0 = this face has none, else 1 + where along the wing)
"""
import base64
import io
import json
import math
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
SEED = ROOT / "server/cosmetics-seed"
UPSCALE = 4
GROW_STEP = 0.0025   # model units per cuboid (see convert)
FLAT_GAP = 0.04      # model units (a quarter of a texel at 1/16 block): how far apart the two faces of a flat cuboid sit
GLOW_MODES = {"none": -1, "steady": 0, "breathe": 1, "flicker": 2, "chase": 3}

# corner order per face, seen from outside: top-left, top-right, bottom-right, bottom-left (0 = from, 1 = to)
CORNERS = {
    "south": ((0, 1, 1), (1, 1, 1), (1, 0, 1), (0, 0, 1)),
    "north": ((1, 1, 0), (0, 1, 0), (0, 0, 0), (1, 0, 0)),
    "east": ((1, 1, 1), (1, 1, 0), (1, 0, 0), (1, 0, 1)),
    "west": ((0, 1, 0), (0, 1, 1), (0, 0, 1), (0, 0, 0)),
    "up": ((0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)),
    "down": ((0, 0, 1), (1, 0, 1), (1, 0, 0), (0, 0, 0)),
}


def euler(rot):
    """Blockbench / three.js order ZYX, degrees."""
    x, y, z = (math.radians(v) for v in rot)
    rx = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rz = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return rz @ ry @ rx


def convert(path):
    """-> (halves, glow mode, texture RGBA array (model resolution), rig)"""
    path = Path(path)
    bb = json.loads(path.read_text())
    rig_path = path.with_suffix(".rig.json")
    rig = json.loads(rig_path.read_text()) if rig_path.exists() else {}
    tex = bb["textures"][0]
    texture = np.array(Image.open(io.BytesIO(base64.b64decode(tex["source"].split(",", 1)[1]))).convert("RGBA"))
    th, tw = texture.shape[:2]
    res = bb.get("resolution", {"width": tw, "height": th})
    ru, rv = res["width"], res["height"]
    elements = {e["uuid"]: e for e in bb["elements"] if e.get("type", "cube") == "cube"}
    # newer Blockbench keeps the groups in their own list and only their ids in the outliner
    groups = {g["uuid"]: g for g in bb.get("groups", [])}
    halves = []
    to_model = lambda p: np.array([-p[0], p[1], -p[2]]) / 16.0      # half a turn: the model's +z points at the wearer
    for top in bb["outliner"]:
        if isinstance(top, str):
            top = groups.get(top)
        if not isinstance(top, dict) or not top["name"].startswith("wing_"):
            continue
        bones, verts, uvs, norms, vbone, vglow, tris = [], [], [], [], [], [], []
        counter = [0]

        def walk(node, parent, mat, off):
            if isinstance(node, str) and node in groups:
                node = groups[node]
            if isinstance(node, str):
                e = elements.get(node)
                if e is None or e.get("visibility") is False or e.get("export") is False:
                    return
                r = euler(e.get("rotation", (0, 0, 0)))
                o = np.array(e.get("origin", (0, 0, 0)), float)
                lo, hi = np.array(e["from"], float), np.array(e["to"], float)
                # Every cuboid is a hair bigger than the one before it (at most 0.1 px), so two cuboids never have faces
                # in exactly the same plane (z-fighting where finger bars meet): the bigger one is simply in front.
                grow = GROW_STEP * (counter[0] % 40)
                counter[0] += 1
                flat = np.abs(hi - lo) < 1e-6
                lo, hi = lo - np.where(flat, 0.0, grow), hi + np.where(flat, 0.0, grow)
                for face, corners in CORNERS.items():
                    f = e["faces"].get(face)
                    if not f or f.get("texture") is None:
                        continue
                    u0, v0, u1, v1 = f["uv"]
                    if u0 == u1 or v0 == v1:
                        continue
                    pts = []
                    # A flat (zero-thickness) cuboid has both of its faces in one plane: drawn without culling they
                    # z-fight (two shades, two textures flickering). Each face moves a hair outward instead, so the
                    # one facing the viewer is always in front.
                    axis = {"north": 2, "south": 2, "east": 0, "west": 0, "up": 1, "down": 1}[face]
                    push = FLAT_GAP * (1 if face in ("south", "east", "up") else -1) if abs(hi[axis] - lo[axis]) < 1e-6 else 0.0
                    for cx, cy, cz in corners:
                        p = np.array([hi[0] if cx else lo[0], hi[1] if cy else lo[1], hi[2] if cz else lo[2]])
                        p[axis] += push
                        p = r @ (p - o) + o
                        pts.append(mat @ p + off)
                    uv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
                    turn = int(f.get("rotation", 0)) // 90 % 4
                    uv = uv[-turn:] + uv[:-turn] if turn else uv
                    n = np.cross(pts[3] - pts[0], pts[1] - pts[0])
                    if np.linalg.norm(n) < 1e-9:
                        continue
                    n = n / np.linalg.norm(n)
                    # does this face glow? any pixel of its rectangle in the glow half
                    ua, ub = sorted((int(math.floor(min(u0, u1) * tw / ru)), int(math.ceil(max(u0, u1) * tw / ru))))
                    va, vb = sorted((int(math.floor(min(v0, v1) * th / rv)), int(math.ceil(max(v0, v1) * th / rv))))
                    lit = texture[va + th // 2:vb + th // 2, ua:ub, 3].any()
                    base = len(verts)
                    for k in (0, 3, 2, 1):      # counter-clockwise seen from outside
                        verts.append(to_model(pts[k]))
                        norms.append(to_model(n) * 16.0)
                        uvs.append((uv[k][0] / ru, uv[k][1] / rv))
                        vbone.append(parent)
                        vglow.append(1 if lit else 0)
                    tris.extend([(base, base + 1, base + 2), (base, base + 2, base + 3)])
                return
            name = node["name"]
            key = name.rsplit("_", 1)[0] if name.endswith(("_right", "_left")) else name
            r = euler(node.get("rotation", (0, 0, 0)))
            o = np.array(node.get("origin", (0, 0, 0)), float)
            m2 = mat @ r
            off2 = mat @ (o - r @ o) + off
            params = rig.get("bones", {}).get(key, {}) if parent >= 0 else rig.get("bones", {}).get("root", {})
            index = len(bones)
            bones.append({"parent": parent, "pivot": to_model(mat @ o + off), "rig": params, "name": name})
            for child in node.get("children", []):
                walk(child, index, m2, off2)

        walk(top, -1, np.eye(3), np.zeros(3))
        verts = np.array(verts)
        hinge = bones[0]["pivot"]
        span = float(np.abs(verts[:, 0] - hinge[0]).max())
        reach = np.abs(verts[:, 0] - hinge[0]) / span
        glow = np.where(np.array(vglow) > 0, 1 + np.round(reach * 254), 0).astype(np.uint8)
        halves.append({"hinge": hinge, "span": span, "verts": verts, "norms": np.array(norms), "uvs": np.array(uvs),
                       "tris": np.array(tris), "bones": bones, "vbone": np.array(vbone, np.uint8), "glow": glow})
    if len(halves) != 2:
        raise SystemExit(f"{path.name}: needs the two groups wing_right and wing_left")
    halves.sort(key=lambda h: h["verts"][:, 0].mean())      # the model's -x half first, like import_wings.py
    mode = GLOW_MODES[rig.get("glow", "steady")] if texture[th // 2:, :, 3].any() else -1
    return halves, mode, texture, rig


def write_vmesh(path, halves, mode):
    out = io.BytesIO()
    out.write(b"VMSH")
    out.write(struct.pack(">ii", 1, len(halves)))
    for h in halves:
        out.write(struct.pack(">ffff", *h["hinge"], h["span"]))
        out.write(struct.pack(">i", len(h["verts"])))
        out.write(np.c_[h["verts"], h["norms"], h["uvs"]].astype(">f4").tobytes())
        flat = h["tris"].reshape(-1).astype(">i4")
        out.write(struct.pack(">i", len(flat)))
        out.write(flat.tobytes())
    out.write(b"VBN1")
    out.write(struct.pack(">i", mode))
    for h in halves:
        out.write(struct.pack(">i", len(h["bones"])))
        for b in h["bones"]:
            r = b["rig"]
            out.write(struct.pack(">ifffifffff", b["parent"], *b["pivot"], "xyz".index(r.get("axis", "y")), r.get("bend", 0.0),
                                  r.get("amp", 0.0), r.get("hz", 0.0), r.get("phase", 0.0), r.get("bob", 0.0)))
        out.write(h["vbone"].tobytes())
        out.write(h["glow"].tobytes())
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(out.getvalue())


def bleed(tex, rounds=3):
    """Gives see-through pixels the colour of their neighbours, so smooth sampling has no dark fringe."""
    tex = tex.copy()
    rgb = tex[:, :, :3].astype(float)
    known = tex[:, :, 3] > 0
    for _ in range(rounds):
        acc = np.zeros_like(rgb)
        cnt = np.zeros(known.shape)
        for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
            k = np.roll(known, (dy, dx), (0, 1))
            acc += np.roll(rgb, (dy, dx), (0, 1)) * k[:, :, None]
            cnt += k
        new = ~known & (cnt > 0)
        rgb[new] = acc[new] / cnt[new][:, None]
        known |= new
    tex[:, :, :3] = np.round(rgb).astype(np.uint8)
    return tex


def export_texture(texture, path):
    h = texture.shape[0] // 2
    done = np.concatenate([bleed(texture[:h]), bleed(texture[h:])])
    img = Image.fromarray(done, "RGBA")
    img.resize((img.width * UPSCALE, img.height * UPSCALE), Image.NEAREST).save(path, optimize=True)


def upsert_seed(item, collection=None):
    path = SEED / "seed.json"
    seed = json.loads(path.read_text())
    if collection and not any(c["id"] == collection["id"] for c in seed["collections"]):
        seed["collections"].append(collection)
    previous = next((e for e in seed["items"] if e["id"] == item["id"]), None)
    if previous:
        merged = dict(item)
        for key in ("description", "price", "status", "collection", "accent", "offsetY", "availableFrom", "availableUntil", "rev"):
            if previous.get(key) not in (None, ""):
                merged[key] = previous[key]
        seed["items"][seed["items"].index(previous)] = merged
    else:
        seed["items"].append(item)
    path.write_text(json.dumps(seed, indent="\t") + "\n")


COLLECTION = {"id": "blockcraft", "name": "Blockcraft", "tag": "HANDCRAFTED COLLECTION",
              "description": "Natural wings built block by block: bird, bat and dragon, each on a frame of real cuboids."}


def seed_item(id, rig):
    files = {"mesh": f"wings/{id}.vmesh", "texture": f"wings/{id}.png", "preview": f"wings/{id}_preview.png"}
    return {"id": "wings_" + id, "type": "wings", "name": rig.get("name", id.title() + " Wings"),
            "description": rig.get("description", ""), "price": rig.get("price", 2500), "status": "testing",
            "collection": rig.get("collection", COLLECTION["id"]), "accent": rig.get("accent", "#ffffff"),
            "style": rig.get("style", "feathered"), "scale": rig.get("scale", 1.0), "files": files}


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    for arg in sys.argv[1:]:
        path = Path(arg)
        id = path.stem
        halves, mode, texture, rig = convert(path)
        write_vmesh(SEED / "wings" / f"{id}.vmesh", halves, mode)
        export_texture(texture, SEED / "wings" / f"{id}.png")
        upsert_seed(seed_item(id, rig), COLLECTION)
        quads = sum(len(h["tris"]) for h in halves) // 2
        print(f"{id}: {quads} quads, {sum(len(h['bones']) for h in halves)} bones, span {halves[0]['span']:.2f}, glow {mode}")


if __name__ == "__main__":
    main()
