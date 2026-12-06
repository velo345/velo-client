"""A block-wing model while it is being built: bones (Blockbench groups), flat sprite planes and cuboids
(Blockbench cubes), one texture atlas - written out as a real .bbmodel (Blockbench "Generic Model") with both
wings in it plus a <id>.rig.json that says how each bone moves.

Half space (what the designs draw in): x = out from the shoulder, y = up, z = back, away from the wearer;
units are Blockbench pixels (1/16 block), the hinge is (0, 0, 0). Textures are 2 texels per unit (32 px a block).
In the .bbmodel the wearer faces north with the body's top at y = 24, the hinges sit at (+-0.8, 19.2, 2.72)."""
import base64
import io
import json
import uuid

import numpy as np
from PIL import Image

ATLAS_W, ATLAS_H = 256, 256      # colour in the top half, the glow layer below it at the same place
HINGE = (0.8, 19.2, 2.72)
TPU = 2                          # texels per unit
FACES = ("north", "south", "east", "west", "up", "down")


def _uid(seed):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "velo-blockwings/" + seed))


class Model:
    def __init__(self, id, name, **meta):
        self.id, self.name, self.meta = id, name, meta
        self.bones = {}       # name -> dict(parent, pivot, rig)
        self.parts = []       # dict(kind, bone, ...)
        self.images = []      # (colour, glow) arrays
        self.bone("root", None, (0, 0, 0))

    def bone(self, name, parent="root", pivot=(0, 0, 0), **rig):
        self.bones[name] = {"parent": parent, "pivot": tuple(float(v) for v in pivot), "rig": rig}
        return name

    def _image(self, img, emi):
        if emi is None:
            emi = np.zeros_like(img)
        for i, (a, b) in enumerate(self.images):
            if a.shape == img.shape and (a == img).all() and (b == emi).all():
                return i
        self.images.append((img.copy(), emi.copy()))
        return len(self.images) - 1

    def plane(self, bone, img, emi, x, y, z, rot=0.0, pivot=None, thick=0.4, name=None):
        """A sprite standing in the wing's plane: its top-left corner at (x, y), turned rot degrees (counter-clockwise
        seen from behind) around pivot. Empty borders are trimmed off."""
        a = img[:, :, 3] > 0
        if emi is not None:
            a |= emi[:, :, 3] > 0
        if not a.any():
            return
        ys, xs = np.where(a)
        x0, x1, y0, y1 = xs.min(), xs.max() + 1, ys.min(), ys.max() + 1
        sub = img[y0:y1, x0:x1]
        sube = None if emi is None else emi[y0:y1, x0:x1]
        px, py = x + x0 / TPU, y - y0 / TPU
        self.parts.append({"kind": "plane", "bone": bone, "image": self._image(sub, sube), "x": px, "y": py, "z": z,
                           "w": (x1 - x0) / TPU, "h": (y1 - y0) / TPU, "rot": rot, "pivot": pivot or (px, py), "thick": thick,
                           "name": name or f"{bone}_plane{len(self.parts)}"})

    def strips(self, img, emi, hinge, z, cuts, thick=0.4):
        """Cuts a painted wing into vertical strips, one per bone: cuts = [(x0, x1, bone)] in texels; hinge = the
        texel that sits on the shoulder hinge."""
        hx, hy = hinge
        for x0, x1, bone in cuts:
            sub = np.zeros_like(img)
            sub[:, x0:x1] = img[:, x0:x1]
            sube = None
            if emi is not None:
                sube = np.zeros_like(emi)
                sube[:, x0:x1] = emi[:, x0:x1]
            self.plane(bone, sub, sube, -hx / TPU, hy / TPU, z, thick=thick)

    def box(self, bone, frm, to, skin, rot=(0, 0, 0), origin=None, name=None):
        """A cuboid; skin = {face: (colour, glow or None)} (missing faces are not drawn)."""
        faces = {f: self._image(*skin[f]) for f in FACES if f in skin}
        self.parts.append({"kind": "box", "bone": bone, "from": tuple(map(float, frm)), "to": tuple(map(float, to)), "faces": faces,
                           "rot": tuple(map(float, rot)), "origin": tuple(map(float, origin or frm)), "name": name or f"{bone}_box{len(self.parts)}"})

    # ---- output
    def pack(self):
        order = sorted(range(len(self.images)), key=lambda i: -self.images[i][0].shape[0])
        pos = {}
        x = y = 1
        row = 0
        for i in order:
            h, w = self.images[i][0].shape[:2]
            if x + w + 1 > ATLAS_W:
                x, y, row = 1, y + row + 2, 0
            if y + h + 1 > ATLAS_H // 2:
                raise SystemExit(f"{self.id}: atlas is full")
            pos[i] = (x, y)
            x += w + 2
            row = max(row, h)
        atlas = np.zeros((ATLAS_H, ATLAS_W, 4), np.uint8)
        for i, (px, py) in pos.items():
            col, emi = self.images[i]
            h, w = col.shape[:2]
            atlas[py:py + h, px:px + w] = col
            atlas[py + ATLAS_H // 2:py + ATLAS_H // 2 + h, px:px + w] = emi
        return atlas, pos

    def quads(self):
        return 2 * sum(2 if p["kind"] == "plane" else len(p["faces"]) for p in self.parts)

    def write(self, folder):
        atlas, pos = self.pack()
        png = io.BytesIO()
        Image.fromarray(atlas, "RGBA").save(png, "PNG", optimize=True)
        (folder / f"{self.id}.png").write_bytes(png.getvalue())
        elements = []
        by_bone = {b: [] for b in self.bones}

        def rect(i):
            px, py = pos[i]
            h, w = self.images[i][0].shape[:2]
            return px, py, px + w, py + h

        for side, tag in ((1, "right"), (-1, "left")):
            def X(v):
                return side * (HINGE[0] + v)

            for p in self.parts:
                uid = _uid(f"{self.id}/{tag}/{p['name']}")
                faces = {f: {"uv": [0, 0, 0, 0], "texture": None} for f in FACES}
                if p["kind"] == "plane":
                    xa, xb = X(p["x"]), X(p["x"] + p["w"])
                    frm = [min(xa, xb), HINGE[1] + p["y"] - p["h"], HINGE[2] + p["z"]]
                    to = [max(xa, xb), HINGE[1] + p["y"], HINGE[2] + p["z"] + p["thick"]]
                    u0, v0, u1, v1 = rect(p["image"])
                    a, b = (u0, u1) if side > 0 else (u1, u0)
                    faces["south"] = {"uv": [a, v0, b, v1], "texture": 0}
                    faces["north"] = {"uv": [b, v0, a, v1], "texture": 0}
                    origin = [X(p["pivot"][0]), HINGE[1] + p["pivot"][1], HINGE[2] + p["z"]]
                    rotation = [0, 0, side * p["rot"]]
                else:
                    xa, xb = X(p["from"][0]), X(p["to"][0])
                    frm = [min(xa, xb), HINGE[1] + p["from"][1], HINGE[2] + p["from"][2]]
                    to = [max(xa, xb), HINGE[1] + p["to"][1], HINGE[2] + p["to"][2]]
                    for f, i in p["faces"].items():
                        u0, v0, u1, v1 = rect(i)
                        target = f
                        if side < 0:
                            target = {"east": "west", "west": "east"}.get(f, f)
                            u0, u1 = u1, u0
                        faces[target] = {"uv": [u0, v0, u1, v1], "texture": 0}
                    origin = [X(p["origin"][0]), HINGE[1] + p["origin"][1], HINGE[2] + p["origin"][2]]
                    rotation = [p["rot"][0], side * p["rot"][1], side * p["rot"][2]]
                elements.append({"name": p["name"], "box_uv": False, "rescale": False, "locked": False, "render_order": "default",
                                 "allow_mirror_modeling": True, "from": [round(v, 4) for v in frm], "to": [round(v, 4) for v in to],
                                 "autouv": 0, "color": 0, "origin": [round(v, 4) for v in origin], "rotation": rotation,
                                 "faces": faces, "type": "cube", "uuid": uid})
                by_bone[p["bone"]].append((tag, uid))

        def group(bone, side, tag):
            b = self.bones[bone]
            piv = [side * (HINGE[0] + b["pivot"][0]), HINGE[1] + b["pivot"][1], HINGE[2] + b["pivot"][2]]
            children = [u for t, u in by_bone[bone] if t == tag]
            children += [group(c, side, tag) for c, cb in self.bones.items() if cb["parent"] == bone]
            return {"name": ("wing_" + tag) if bone == "root" else f"{bone}_{tag}", "origin": [round(v, 4) for v in piv], "rotation": [0, 0, 0],
                    "color": 0, "uuid": _uid(f"{self.id}/{tag}/bone/{bone}"), "export": True, "mirror_uv": False, "isOpen": bone == "root",
                    "locked": False, "visibility": True, "autouv": 0, "children": children}

        data = base64.b64encode(png.getvalue()).decode()
        bb = {"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False},
              "name": self.id, "model_identifier": "", "visible_box": [4, 4, 1], "variable_placeholders": "",
              "variable_placeholder_buttons": [], "timeline_setups": [], "unhandled_root_fields": {},
              "resolution": {"width": ATLAS_W, "height": ATLAS_H},
              "elements": elements,
              "outliner": [group("root", 1, "right"), group("root", -1, "left")],
              "textures": [{"path": "", "name": f"{self.id}.png", "folder": "", "namespace": "", "id": "0", "width": ATLAS_W, "height": ATLAS_H,
                            "uv_width": ATLAS_W, "uv_height": ATLAS_H, "particle": False, "layers_enabled": False, "sync_to_project": "",
                            "render_mode": "default", "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop", "frame_order": "",
                            "frame_interpolate": False, "visible": True, "internal": True, "saved": False,
                            "uuid": _uid(f"{self.id}/texture"), "relative_path": f"{self.id}.png", "source": "data:image/png;base64," + data}]}
        (folder / f"{self.id}.bbmodel").write_text(json.dumps(bb, separators=(",", ":")))
        rig = {"name": self.name, **self.meta,
               "bones": {n: b["rig"] for n, b in self.bones.items() if b["rig"]}}
        (folder / f"{self.id}.rig.json").write_text(json.dumps(rig, indent="\t") + "\n")


# ---- cuboid skins
def skin(w, h, d, mat_fn):
    """Faces for a w x h x d cuboid (units): mat_fn(face, tw, th) -> (colour, glow)."""
    s = lambda v: max(1, int(round(v * TPU)))
    dims = {"north": (s(w), s(h)), "south": (s(w), s(h)), "east": (s(d), s(h)), "west": (s(d), s(h)), "up": (s(w), s(d)), "down": (s(w), s(d))}
    return {f: mat_fn(f, *dims[f]) for f in FACES}
