"""A piece of block bodywear while it is being built (hats, things on the back): plain cuboids, every face
painted as chunky pixel art, written out as a real .bbmodel (Blockbench "Generic Model") the owner can open and
edit - the same construction as his hand-made Fast Client set: stepped axis-aligned boxes, a small texture at
4 texels per skin pixel, flat colours with a fine grain.

Shares the block wings' kit (tools/cosmetics/blockwings): model.Model keeps the parts, pix.Canvas / pix.Mat paint.
A face is painted in "chunks" of half a skin pixel (2 x 2 texels), then gets its grain per texel.

Space the designs draw in: skin pixels around the neck (the head's and the body's pivot) - x = the wearer's
right, y = up, z = back. The head is the box x -4..4, y 0..8, z -4..4 (face at z = -4), the body x -4..4,
y -12..0, z -2..2. In the .bbmodel the wearer faces north and stands on y = 0, so the neck is (0, 24, 0).

Faces, as a painter sees them (left to right, top to bottom of its canvas):
    north (front)  +x .. -x, top .. bottom        south (back)  -x .. +x, top .. bottom
    east (+x side) back .. front, top .. bottom   west          front .. back, top .. bottom
    up             -x .. +x, front .. back        down          -x .. +x, back .. front
"""
import base64
import io
import json
import sys
import uuid
import zlib
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.append(str(Path(__file__).resolve().parents[1] / "blockwings"))
from model import FACES, Model  # noqa: E402
from pix import Canvas  # noqa: E402

NECK = (0.0, 24.0, 0.0)
CHUNKS = 2      # painted chunks per skin pixel
TEXELS = 2      # texels per chunk (so 4 texels per skin pixel)
GRAIN = 0.035   # how far a texel strays from its chunk's colour
SWAP = {"east": "west", "west": "east"}


def _uid(seed):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "velo-blockwear/" + seed))


class WearModel(Model):
    """mats: the pix.Mat list the painters index into; tint: the indices of the materials a colour pick repaints."""

    def __init__(self, id, name, slot, bone, mats, tint=(), **meta):
        super().__init__(id, name, **meta)
        self.slot, self.wear_bone, self.mats, self.tint = slot, bone, mats, list(tint)
        self.masks = {}

    def group(self, name, parent="root", pivot=(0, 0, 0), rot=(0, 0, 0), flip=False):
        """A Blockbench group turned rot degrees around pivot (flip: its mirror image on the other side)."""
        if flip:
            pivot, rot = (-pivot[0], pivot[1], pivot[2]), (rot[0], -rot[1], -rot[2])
        return self.bone(name, parent, pivot, rot=tuple(float(v) for v in rot))

    def cube(self, frm, to, paint, bone="root", rot=(0, 0, 0), origin=None, skip=(), name=None, flip=False, mirror=False, chunk=1.0 / CHUNKS):
        """A cuboid from frm to to. paint(canvas, face, tw, th) fills each face's canvas. skip: faces nobody can see.
        flip: build its mirror image instead; mirror: build both.
        chunk: the size of one painted chunk (voxel sprites paint one chunk per sprite pixel)."""
        frm, to = [float(v) for v in frm], [float(v) for v in to]
        s = lambda v: max(1, int(round(v / chunk)))
        w, h, d = (to[i] - frm[i] for i in range(3))
        dims = {"north": (s(w), s(h)), "south": (s(w), s(h)), "east": (s(d), s(h)), "west": (s(d), s(h)), "up": (s(w), s(d)), "down": (s(w), s(d))}
        images, masks = {}, {}
        for f in FACES:
            if f in skip:
                continue
            tw, th = dims[f]
            c = Canvas(tw, th)
            paint(c, f, tw, th)
            if (c.mat < 0).any():
                raise SystemExit(f"{self.id}: {name or bone} {f} has unpainted pixels")
            col, _ = c.render(self.mats, outline=False)
            col = col.repeat(TEXELS, 0).repeat(TEXELS, 1)
            rng = np.random.default_rng(zlib.crc32(f"{self.id}/{len(self.parts)}/{f}".encode()))
            grain = 1 + GRAIN * rng.uniform(-1, 1, col.shape[:2])
            col[:, :, :3] = np.clip(col[:, :, :3] * grain[:, :, None], 0, 255).astype(np.uint8)
            images[f] = (col, np.zeros_like(col))
            masks[f] = np.isin(c.mat, self.tint).repeat(TEXELS, 0).repeat(TEXELS, 1)
        origin = list(origin) if origin is not None else [(frm[i] + to[i]) / 2 for i in range(3)]
        base = name or f"{bone}_{len(self.parts)}"
        for fl in ((False, True) if mirror else (flip,)):
            if fl:
                f2, t2 = [-to[0], frm[1], frm[2]], [-frm[0], to[1], to[2]]
                skin = {SWAP.get(f, f): (col[:, ::-1], emi[:, ::-1]) for f, (col, emi) in images.items()}
                mk = {SWAP.get(f, f): m[:, ::-1] for f, m in masks.items()}
                self.box(bone, f2, t2, skin, (rot[0], -rot[1], -rot[2]), (-origin[0], origin[1], origin[2]), base + ("_l" if mirror else ""))
            else:
                skin, mk = images, masks
                self.box(bone, frm, to, skin, rot, origin, base)
            for f, i in self.parts[-1]["faces"].items():
                self.masks[i] = mk[f]

    def pack(self):
        """Shelf-packs the faces into the smallest texture that holds them (64, 128 or 256 px). -> (atlas, positions)"""
        order = sorted(range(len(self.images)), key=lambda i: (-self.images[i][0].shape[0], -self.images[i][0].shape[1]))
        for size in (64, 128, 256):
            pos, x, y, row = {}, 0, 0, 0
            for i in order:
                h, w = self.images[i][0].shape[:2]
                if x + w > size:
                    x, y, row = 0, y + row + 1, 0
                if w > size or y + h > size:
                    break
                pos[i] = (x, y)
                x += w + 1
                row = max(row, h)
            else:
                break
        else:
            raise SystemExit(f"{self.id}: does not fit a 256 px texture")
        self.size = size
        atlas = np.zeros((size, size, 4), np.uint8)
        for i, (px, py) in pos.items():
            col = self.images[i][0]
            atlas[py:py + col.shape[0], px:px + col.shape[1]] = col
        return atlas, pos

    def write(self, folder):
        atlas, pos = self.pack()
        ATLAS_W = ATLAS_H = self.size
        mask = np.zeros((ATLAS_H, ATLAS_W), np.uint8)
        for i, (px, py) in pos.items():
            m = self.masks[i]
            mask[py:py + m.shape[0], px:px + m.shape[1]] = m * 255
        png = io.BytesIO()
        Image.fromarray(atlas, "RGBA").save(png, "PNG", optimize=True)
        (folder / f"{self.id}.png").write_bytes(png.getvalue())
        if self.tint:
            Image.fromarray(mask, "L").save(folder / f"{self.id}_mask.png", optimize=True)
        elements, by_bone = [], {b: [] for b in self.bones}
        for p in self.parts:
            uid = _uid(f"{self.id}/{p['name']}/{len(elements)}")
            faces = {f: {"uv": [0, 0, 0, 0], "texture": None} for f in FACES}
            for f, i in p["faces"].items():
                px, py = pos[i]
                ih, iw = self.images[i][0].shape[:2]
                faces[f] = {"uv": [px, py, px + iw, py + ih], "texture": 0}
            elements.append({"name": p["name"], "box_uv": False, "rescale": False, "locked": False, "render_order": "default",
                             "allow_mirror_modeling": True, "from": [round(p["from"][k] + NECK[k], 4) for k in range(3)],
                             "to": [round(p["to"][k] + NECK[k], 4) for k in range(3)], "autouv": 0, "color": 0,
                             "origin": [round(p["origin"][k] + NECK[k], 4) for k in range(3)], "rotation": list(p["rot"]),
                             "faces": faces, "type": "cube", "uuid": uid})
            by_bone[p["bone"]].append(uid)

        def group(bone):
            b = self.bones[bone]
            children = list(by_bone[bone]) + [group(c) for c, cb in self.bones.items() if cb["parent"] == bone]
            return {"name": self.wear_bone if bone == "root" else bone, "origin": [round(b["pivot"][k] + NECK[k], 4) for k in range(3)],
                    "rotation": list(b["rig"].get("rot", (0, 0, 0))), "color": 0, "uuid": _uid(f"{self.id}/group/{bone}"), "export": True,
                    "mirror_uv": False, "isOpen": bone == "root", "locked": False, "visibility": True, "autouv": 0, "children": children}

        # the wearer, to model against in Blockbench: locked, never exported
        ref = []
        for name, lo, hi in (("head", (-4, 24, -4), (4, 32, 4)), ("body", (-4, 12, -2), (4, 24, 2)), ("right_arm", (4, 12, -2), (8, 24, 2)),
                             ("left_arm", (-8, 12, -2), (-4, 24, 2)), ("right_leg", (0, 0, -2), (4, 12, 2)), ("left_leg", (-4, 0, -2), (0, 12, 2))):
            uid = _uid(f"{self.id}/wearer/{name}")
            elements.append({"name": "wearer_" + name, "box_uv": False, "rescale": False, "locked": True, "render_order": "default",
                             "allow_mirror_modeling": False, "from": list(lo), "to": list(hi), "autouv": 0, "color": 8, "export": False,
                             "origin": [0, 0, 0], "rotation": [0, 0, 0], "faces": {f: {"uv": [0, 0, 0, 0], "texture": None} for f in FACES},
                             "type": "cube", "uuid": uid})
            ref.append(uid)
        wearer = {"name": "wearer", "origin": [0, 0, 0], "rotation": [0, 0, 0], "color": 8, "uuid": _uid(f"{self.id}/group/wearer"), "export": False,
                  "mirror_uv": False, "isOpen": False, "locked": True, "visibility": True, "autouv": 0, "children": ref}
        data = base64.b64encode(png.getvalue()).decode()
        bb = {"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False},
              "name": self.id, "model_identifier": "", "visible_box": [4, 4, 1], "variable_placeholders": "",
              "variable_placeholder_buttons": [], "timeline_setups": [], "unhandled_root_fields": {},
              "resolution": {"width": ATLAS_W, "height": ATLAS_H},
              "elements": elements,
              "outliner": [group("root"), wearer],
              "textures": [{"path": "", "name": f"{self.id}.png", "folder": "", "namespace": "", "id": "0", "width": ATLAS_W, "height": ATLAS_H,
                            "uv_width": ATLAS_W, "uv_height": ATLAS_H, "particle": False, "layers_enabled": False, "sync_to_project": "",
                            "render_mode": "default", "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop", "frame_order": "",
                            "frame_interpolate": False, "visible": True, "internal": True, "saved": False,
                            "uuid": _uid(f"{self.id}/texture"), "relative_path": f"{self.id}.png", "source": "data:image/png;base64," + data}]}
        (folder / f"{self.id}.bbmodel").write_text(json.dumps(bb, separators=(",", ":")))
        info = {"name": self.name, "slot": self.slot, "bone": self.wear_bone, "tint": bool(self.tint), **self.meta}
        (folder / f"{self.id}.wear.json").write_text(json.dumps(info, indent="\t", ensure_ascii=False) + "\n")
