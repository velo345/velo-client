#!/usr/bin/env python3
"""A block pet's .bbmodel (Blockbench "Generic Model", from make_pets.py or edited by hand in Blockbench) -> the pet the
game loads: server/cosmetics-seed/assets/pets/<id>.json.gz + textures/pets/<id>_0.png (and <id>_1.png, the glow).

    python3 tools/cosmetics/blockpets/bb2pet.py [ids...]          every model in models/ when no id is given

Reads the groups (bones), cubes (with their own turn and per-face UVs) and the embedded textures back out of the file -
so moving a cube, repainting the texture or re-mapping a face in Blockbench is all it takes - and bakes the eight clips
(the pet's own acting from species.py on the shared layers of anim.py) at 30 fps, with their effect sprites, for the
bones the model has (see <id>.pet.json for the numbers the animator reads). Bone names are
what ties a model to its animation: keep them when editing. Cubes named lid* are the closed eyes (shown while blinking)."""
import base64
import gzip
import io
import json
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import anim  # noqa: E402
import species  # noqa: E402

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
ASSETS = ROOT / "server/cosmetics-seed/assets"
# design face -> its slot in the game's box (three.js BoxGeometry order: +x -x +y -y +z -z)
SLOT = {"west": 0, "east": 1, "up": 2, "down": 3, "north": 4, "south": 5}


def rx(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[1, 0, 0, 0], [0, c, -s, 0], [0, s, c, 0], [0, 0, 0, 1.0]])


def ry(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, 0, s, 0], [0, 1, 0, 0], [-s, 0, c, 0], [0, 0, 0, 1.0]])


def rz(a):
    c, s = math.cos(a), math.sin(a)
    return np.array([[c, -s, 0, 0], [s, c, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1.0]])


def tr(v):
    m = np.eye(4)
    m[:3, 3] = v
    return m


def sc(v):
    return np.diag([v[0], v[1], v[2], 1.0])


def bb_rot(r):
    """A Blockbench rotation (degrees, in the file's space) as a matrix in design space (the model turned half round)."""
    a = [math.radians(v) for v in r]
    return rz(-a[2]) @ ry(a[1]) @ rx(-a[0])


def turn(r):
    """An animator turn (pitch, yaw, roll)."""
    return ry(math.radians(r[1])) @ rx(math.radians(r[0])) @ rz(math.radians(r[2]))


def quat(m):
    r = m[:3, :3]
    t = r[0, 0] + r[1, 1] + r[2, 2]
    if t > 0:
        s = math.sqrt(t + 1) * 2
        q = ((r[2, 1] - r[1, 2]) / s, (r[0, 2] - r[2, 0]) / s, (r[1, 0] - r[0, 1]) / s, s / 4)
    elif r[0, 0] > r[1, 1] and r[0, 0] > r[2, 2]:
        s = math.sqrt(1 + r[0, 0] - r[1, 1] - r[2, 2]) * 2
        q = (s / 4, (r[0, 1] + r[1, 0]) / s, (r[0, 2] + r[2, 0]) / s, (r[2, 1] - r[1, 2]) / s)
    elif r[1, 1] > r[2, 2]:
        s = math.sqrt(1 + r[1, 1] - r[0, 0] - r[2, 2]) * 2
        q = ((r[0, 1] + r[1, 0]) / s, s / 4, (r[1, 2] + r[2, 1]) / s, (r[0, 2] - r[2, 0]) / s)
    else:
        s = math.sqrt(1 + r[2, 2] - r[0, 0] - r[1, 1]) * 2
        q = ((r[0, 2] + r[2, 0]) / s, (r[1, 2] + r[2, 1]) / s, s / 4, (r[1, 0] - r[0, 1]) / s)
    return q


def design(v):
    return np.array([-v[0], v[1], -v[2]], float)


def box_geometry(half, faces, size):
    """The 24 corners and UVs of a box in the game's order; faces = the cube's Blockbench faces."""
    w, h, d = half
    W, H = size
    planes = [  # u axis, v axis, fixed axis, u dir, v dir, fixed sign
        (2, 1, 0, -1, -1, 1), (2, 1, 0, 1, -1, -1), (0, 2, 1, 1, 1, 1), (0, 2, 1, 1, -1, -1), (0, 1, 2, 1, -1, 1), (0, 1, 2, -1, -1, -1)]
    pos, uv = [], []
    by_slot = {SLOT[name]: face for name, face in faces.items() if name in SLOT}
    ext = (w, h, d)
    for slot, (ua, va, fa, ud, vd, fs) in enumerate(planes):
        face = by_slot.get(slot)
        if face is None or face.get("texture") is None:
            u0, v0, u1, v1 = 1.2, 1.2, 1.8, 1.8   # the atlas' empty corner: drawn as nothing
        else:
            u0, v0, u1, v1 = face["uv"]
            if slot in (2, 3):   # Blockbench lays top and bottom the other way up
                u0, v0, u1, v1 = u1, v1, u0, v0
            rot = int(face.get("rotation", 0)) % 360
            if rot:
                print(f"  note: a face is rotated {rot} deg in the UV editor - ignored, re-map it instead")
        for iy in (0, 1):
            for ix in (0, 1):
                p = [0.0, 0.0, 0.0]
                p[ua] = (ix * 2 - 1) * ud * ext[ua]
                p[va] = (iy * 2 - 1) * vd * ext[va]
                p[fa] = fs * ext[fa]
                pos += p
                uv += [(u0 + (u1 - u0) * ix) / W, 1 - (v0 + (v1 - v0) * iy) / H]
    return pos, uv


def convert(pet_id, models=HERE / "models", out=ASSETS, quiet=False):
    bb = json.loads((models / f"{pet_id}.bbmodel").read_text())
    meta = json.loads((models / f"{pet_id}.pet.json").read_text())
    W, H = bb["resolution"]["width"], bb["resolution"]["height"]
    elements = {e["uuid"]: e for e in bb["elements"] if e.get("type", "cube") == "cube"}
    images = [Image.open(io.BytesIO(base64.b64decode(t["source"].split(",", 1)[1]))).convert("RGBA") for t in bb["textures"]]

    nodes, names, rest, lids = [], [], [], []

    def walk(group, parent, parent_pivot):
        pivot = design(group["origin"])
        index = len(nodes)
        nodes.append({"parent": parent, "type": "bone"})
        names.append(group["name"])
        rest.append(tr(pivot - parent_pivot) @ bb_rot(group.get("rotation", [0, 0, 0])))
        for child in group["children"]:
            if isinstance(child, dict):
                walk(child, index, pivot)
                continue
            e = elements.get(child)
            if e is None or e.get("visibility") is False:
                continue
            a, b = design(e["from"]), design(e["to"])
            lo, hi = np.minimum(a, b), np.maximum(a, b)
            inflate = float(e.get("inflate", 0))
            centre, half = (lo + hi) / 2, (hi - lo) / 2 + inflate
            origin = design(e.get("origin", [0, 0, 0]))
            pos, uv = box_geometry(half, e["faces"], (W, H))
            nodes.append({"parent": index, "type": "box", "material": 0, "pos": [round(v, 4) for v in pos], "uv": [round(v, 6) for v in uv]})
            names.append(e["name"])
            rest.append(tr(origin - pivot) @ bb_rot(e.get("rotation", [0, 0, 0])) @ tr(centre - origin))
            if e["name"].lower().startswith("lid"):
                lids.append(len(nodes) - 1)

    for top in bb["outliner"]:
        if isinstance(top, dict):
            walk(top, -1, np.zeros(3))
    bones = {n: i for i, n in enumerate(names) if nodes[i]["type"] == "bone"}
    animator = species.animator(meta, bones)
    scale = float(meta.get("scale", 0.6))

    def channel(rows, width):
        rows = [[round(float(v), 4) + 0.0 for v in r] for r in rows]
        if all(r == rows[0] for r in rows):
            return rows[0]
        return [v for r in rows for v in r]

    clips = {}
    for name in anim.LENGTH:
        frames, fn = animator.clip(name)
        animator.now = name
        root_p, root_q = [], []
        per_node = [([], [], []) for _ in nodes]
        blinks = []
        sprite_rows, sprite_counts = [], []
        for f in range(frames):
            animator.fx = []
            pos, ypr, pose, blink = fn(f / anim.FPS)
            # effects: points on the pet go through its "pet" bone and the root into the clip's space
            root_m = tr(pos) @ turn(ypr) @ sc((scale, scale, scale))
            if "pet" in pose:
                r, t, _ = pose["pet"]
                root_m = root_m @ tr(t) @ turn(r)
            for kind, at, size, opacity, rgb, space in animator.fx:
                q = np.array(at, float) if space == "frame" else (root_m @ np.array([at[0], at[1], at[2], 1.0]))[:3]
                sprite_rows += [kind, *(int(round(v * 8)) for v in q), int(round(size * 100)), int(round(opacity * 1000)), *rgb]
            sprite_counts.append(len(animator.fx))
            root_p.append(pos)
            root_q.append(quat(turn(ypr)))
            blinks.append(1 if blink else 0)
            for i, node in enumerate(nodes):
                m = rest[i]
                if node["type"] == "bone" and names[i] in pose:
                    r, t, s = pose[names[i]]
                    m = tr(t) @ m @ turn(r)
                    per_node[i][2].append(s)
                else:
                    per_node[i][2].append((1, 1, 1))
                per_node[i][0].append(m[:3, 3])
                per_node[i][1].append(quat(m))
        # quaternions of one bone keep their sign from frame to frame (the game blends them linearly)
        for qs in [root_q] + [n[1] for n in per_node]:
            for k in range(1, len(qs)):
                if sum(a * b for a, b in zip(qs[k - 1], qs[k])) < 0:
                    qs[k] = tuple(-v for v in qs[k])
        clip = {"frames": frames, "root": {"p": channel(root_p, 3), "q": channel(root_q, 4), "s": [scale, scale, scale]}, "nodes": [],
                "materials": [{"e": [1.0], "o": [1], "c": [1, 1, 1]}]}
        for i, (ps, qs, ss) in enumerate(per_node):
            ch = {"p": channel(ps, 3), "q": channel(qs, 4), "s": channel(ss, 3)}
            if i in lids:
                ch["v"] = blinks if any(b != blinks[0] for b in blinks) else [blinks[0]]
            clip["nodes"].append(ch)
        if sprite_rows:
            raw = np.clip(np.array(sprite_rows), -32768, 32767).astype("<i2").tobytes()
            clip["sprites"] = {"data": base64.b64encode(raw).decode(), "counts": sprite_counts}
        clips[name] = clip

    textures = [f"textures/pets/{pet_id}_0.png"]
    (out / "textures/pets").mkdir(parents=True, exist_ok=True)
    images[0].save(out / textures[0], optimize=True)
    emissive = -1
    if len(images) > 1:
        textures.append(f"textures/pets/{pet_id}_1.png")
        images[1].save(out / textures[1], optimize=True)
        emissive = 1
    data = {"id": pet_id, "name": meta["name"].upper(), "kind": meta["kind"], "accent": meta.get("accent", "#ffffff"),
            "follow": meta["follow"], "perch": meta["perch"], "hoverY": 0, "fps": anim.FPS, "pixel": True, "nodes": nodes,
            "materials": [{"color": 0, "emissive": emissive, "emissiveIntensity": float(meta.get("glow", 1.6)), "opacity": 1, "transparent": False,
                           "alphaTest": 0.5, "doubleSide": False, "skin": False}],
            "textures": textures, "sprites": anim.SPRITES, "clips": clips}
    (out / "pets").mkdir(parents=True, exist_ok=True)
    raw = json.dumps(data, separators=(",", ":")).encode()
    with open(out / "pets" / f"{pet_id}.json.gz", "wb") as fh:
        with gzip.GzipFile(fileobj=fh, mode="wb", mtime=0, compresslevel=9) as gz:
            gz.write(raw)
    if not quiet:
        boxes = sum(1 for n in nodes if n["type"] == "box")
        print(f"{pet_id}: {boxes} cubes, {len(bones)} bones, atlas {W}x{H}, {(out / 'pets' / f'{pet_id}.json.gz').stat().st_size // 1024} KB")


def main():
    ids = sys.argv[1:] or sorted(p.name[:-len(".bbmodel")] for p in (HERE / "models").glob("*.bbmodel"))
    for pet_id in ids:
        convert(pet_id)


if __name__ == "__main__":
    main()
