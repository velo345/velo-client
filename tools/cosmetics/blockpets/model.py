"""A block pet while it is being built: bones (Blockbench groups), cuboids (Blockbench cubes) and one small pixel atlas,
written out as a real .bbmodel (Blockbench "Generic Model") that opens and edits in Blockbench.

Design space (what designs.py draws in): the pet faces +z, y is up, its feet stand on y = 0; units are model pixels and
one unit is one texel. The .bbmodel is the same model turned half round, so it faces north like every Blockbench model.

Faces are painted as they look from outside, upright: F front (+z), B back, R the pet's +x side, L its -x side, U top
(the bottom of the picture is the front), D bottom (the top of the picture is the front)."""
import base64
import colorsys
import io
import json
import random
import uuid
import zlib

import numpy as np
from PIL import Image

SIDES = ("F", "B", "R", "L", "U", "D")
BB_FACE = {"F": "north", "B": "south", "R": "west", "L": "east", "U": "up", "D": "down"}
MID = 2


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def _toward(h, target, step):
    d = ((target - h + 0.5) % 1.0) - 0.5
    return (h + max(-step, min(step, d))) % 1.0


def ramp(base, n=5, hue=0.02, sat=0.06, val=0.085):
    """Five tones round a base colour, dark to light: shadows drift to blue-violet and gain saturation, lights drift to
    yellow and lose it - the hue-shifted shading of hand-made pixel art instead of plain darker / lighter."""
    h, s, v = colorsys.rgb_to_hsv(*(c / 255 for c in rgb(base)))
    out = []
    for i in range(n):
        k = i - n // 2
        if k < 0:
            hh, ss, vv = _toward(h, 0.72, hue * -k), min(1, s + sat * -k), max(0, v - val * -k)
        else:
            hh, ss, vv = _toward(h, 0.13, hue * k), max(0, s - sat * 0.8 * k), min(1, v + val * 0.62 * k)
        out.append(tuple(int(round(c * 255)) for c in colorsys.hsv_to_rgb(hh, ss if s > 0.04 else s, vv)))
    return out


class Skin:
    """The six pictures of one cuboid. Every pixel has a ramp and a tone (0 dark .. 4 light); art() puts exact colours on
    top. The base shading is the classic block look: lighter top, darker underside, a lit upper edge and a shaded lower
    edge on the sides, and a few single-tone clusters so flat areas are not dead."""

    def __init__(self, w, h, d, base, seed=0, grain=0.07):
        self.size = (w, h, d)
        self.dim = {"F": (w, h), "B": (w, h), "R": (d, h), "L": (d, h), "U": (w, d), "D": (w, d)}
        self.ramps = [base if isinstance(base, list) else ramp(base)]
        self.tone, self.ramp_of, self.over, self.emi = {}, {}, {}, {}
        rnd = random.Random(seed)
        for f, (fw, fh) in self.dim.items():
            fw, fh = max(1, int(round(fw))), max(1, int(round(fh)))
            self.dim[f] = (fw, fh)
            t = np.full((fh, fw), {"U": 3, "D": 1}.get(f, MID), int)
            if f in "FBRL" and fh >= 3:
                t[0, :] += 1
                t[-1, :] -= 1
            if fw * fh >= 12 and grain > 0:
                for _ in range(int(fw * fh * grain)):
                    x, y = rnd.randrange(fw), rnd.randrange(fh)
                    t[y, x] += rnd.choice((-1, 1))
                    if rnd.random() < 0.5 and x + 1 < fw:
                        t[y, x + 1] = t[y, x]
            self.tone[f] = t
            self.ramp_of[f] = np.zeros((fh, fw), int)
            self.over[f] = np.zeros((fh, fw, 4), np.uint8)
            self.emi[f] = np.zeros((fh, fw, 4), np.uint8)

    def _ramp(self, r):
        r = r if isinstance(r, list) else ramp(r)
        if r not in self.ramps:
            self.ramps.append(r)
        return self.ramps.index(r)

    @staticmethod
    def _faces(faces):
        return SIDES if faces == "*" else faces

    def fill(self, faces, colour, x0=None, y0=None, x1=None, y1=None):
        """Another material on part of a face (a belly, a stripe); it keeps the shading under it."""
        i = self._ramp(colour)
        for f in self._faces(faces):
            self.ramp_of[f][y0:y1, x0:x1] = i
        return self

    def shade(self, faces, delta, x0=None, y0=None, x1=None, y1=None):
        for f in self._faces(faces):
            self.tone[f][y0:y1, x0:x1] += delta
        return self

    def flat(self, faces, tone=MID):
        for f in self._faces(faces):
            self.tone[f][:, :] = tone
        return self

    def art(self, face, x, y, rows, pal, glow=False):
        """Exact pixels: rows of characters, pal maps a character to a hex colour, an int (tone delta), a ramp (list)
        or None (a hole); '.' and ' ' leave the pixel alone. Negative x / y count from the right / bottom edge."""
        fw, fh = self.dim[face]
        x = x + fw if x < 0 else x
        y = y + fh if y < 0 else y
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch in ". ":
                    continue
                px, py = x + i, y + j
                if not (0 <= px < fw and 0 <= py < fh):
                    continue
                c = pal[ch]
                if c is None:
                    self.over[face][py, px] = (0, 0, 0, 1)   # alpha 1 marks a hole
                elif isinstance(c, int):
                    self.tone[face][py, px] += c
                elif isinstance(c, list):
                    self.ramp_of[face][py, px] = self._ramp(c)
                else:
                    self.over[face][py, px] = (*rgb(c), 255)
                    if glow:
                        self.emi[face][py, px] = (*rgb(c), 255)
        return self

    def sides(self, x, y, rows, pal, glow=False):
        """The same art on both flanks; rows are drawn for the R face (its left edge is the pet's front)."""
        self.art("R", x, y, rows, pal, glow)
        w = max(len(r) for r in rows)
        fw = self.dim["L"][0]
        x = x + fw if x < 0 else x
        self.art("L", fw - x - w, y, [r.ljust(w, ".")[::-1] for r in rows], pal, glow)
        return self

    def glow_fill(self, faces, strength=255, x0=None, y0=None, x1=None, y1=None):
        """Marks part of a face as glowing with its own colours."""
        self._glow = getattr(self, "_glow", [])
        for f in self._faces(faces):
            self._glow.append((f, strength, x0, y0, x1, y1))
        return self

    def clear(self, faces):
        for f in self._faces(faces):
            self.over[f][:, :] = (0, 0, 0, 1)
        return self

    def images(self):
        out = {}
        for f in SIDES:
            fw, fh = self.dim[f]
            img = np.zeros((fh, fw, 4), np.uint8)
            tone = np.clip(self.tone[f], 0, 4)
            for i, r in enumerate(self.ramps):
                lut = np.array(r, np.uint8)
                m = self.ramp_of[f] == i
                img[m, :3] = lut[tone[m]]
            img[:, :, 3] = 255
            o = self.over[f]
            hole = o[:, :, 3] == 1
            solid = o[:, :, 3] == 255
            img[solid] = o[solid]
            img[hole] = 0
            emi = self.emi[f].copy()
            for g in getattr(self, "_glow", []):
                if g[0] == f:
                    sl = (slice(g[3], g[5]), slice(g[2], g[4]))
                    emi[sl][:, :, :3] = img[sl][:, :, :3]
                    emi[sl][:, :, 3] = np.where(img[sl][:, :, 3] > 0, g[1], 0)
            out[f] = (img, emi)
        return out

    def mirrored(self):
        """The skin of the same cuboid on the other side of the pet."""
        m = Skin.__new__(Skin)
        m.size, m.ramps = self.size, self.ramps
        m.dim = dict(self.dim)
        swap = {"R": "L", "L": "R"}
        m.tone = {swap.get(f, f): self.tone[f][:, ::-1].copy() for f in SIDES}
        m.ramp_of = {swap.get(f, f): self.ramp_of[f][:, ::-1].copy() for f in SIDES}
        m.over = {swap.get(f, f): self.over[f][:, ::-1].copy() for f in SIDES}
        m.emi = {swap.get(f, f): self.emi[f][:, ::-1].copy() for f in SIDES}
        if hasattr(self, "_glow"):
            m._glow = []
            for f, s, x0, y0, x1, y1 in self._glow:
                fw = self.dim[f][0]
                a = 0 if x0 is None else (x0 if x0 >= 0 else fw + x0)
                b = fw if x1 is None else (x1 if x1 >= 0 else fw + x1)
                m._glow.append((swap.get(f, f), s, fw - b, y0, fw - a, y1))
        return m


def _uid(seed):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "velo-blockpets/" + seed))


class Pet:
    def __init__(self, id, name, **meta):
        self.id, self.name, self.meta = id, name, meta
        self.bones = {}     # name -> (parent, pivot)
        self.cubes = []
        self.bone("pet", None, (0, 0, 0))

    def bone(self, name, parent="pet", pivot=(0, 0, 0)):
        self.bones[name] = (parent, tuple(float(v) for v in pivot))
        return name

    def cube(self, name, bone, frm, to, base, rot=(0, 0, 0), origin=None, seed=None, grain=0.07, skin=None):
        """A cuboid from corner frm to corner to; returns its Skin for painting."""
        frm, to = [float(v) for v in frm], [float(v) for v in to]
        size = [to[i] - frm[i] for i in range(3)]
        if skin is None:
            skin = Skin(size[0], size[1], size[2], base, seed if seed is not None else zlib.crc32(f"{self.id}/{name}".encode()) & 0xffff, grain)
        self.cubes.append({"name": name, "bone": bone, "from": frm, "to": to, "rot": tuple(float(v) for v in rot),
                           "origin": tuple(float(v) for v in (origin or [(frm[i] + to[i]) / 2 for i in range(3)])), "skin": skin})
        return skin

    def pair(self, name, bone, frm, to, base, rot=(0, 0, 0), origin=None, paint=None, **kw):
        """The cuboid on the pet's +x side and its mirror image on the -x side, on bones <bone>R / <bone>L when those
        exist (else both on <bone>). paint(skin) decorates the +x one; the other is its mirror."""
        s = self.cube(name + "R", bone + "R" if bone + "R" in self.bones else bone, frm, to, base, rot, origin, **kw)
        if paint:
            paint(s)
        mf = (-to[0], frm[1], frm[2])
        mt = (-frm[0], to[1], to[2])
        mo = None if origin is None else (-origin[0], origin[1], origin[2])
        self.cube(name + "L", bone + "L" if bone + "L" in self.bones else bone, mf, mt, base, (rot[0], -rot[1], -rot[2]), mo, skin=s.mirrored())
        return s

    # ---- output
    def pack(self):
        images, where = [], {}
        for ci, c in enumerate(self.cubes):
            for f, (img, emi) in c["skin"].images().items():
                for i, (a, b) in enumerate(images):
                    if a.shape == img.shape and (a == img).all() and (b == emi).all():
                        where[(ci, f)] = i
                        break
                else:
                    images.append((img, emi))
                    where[(ci, f)] = len(images) - 1
        order = sorted(range(len(images)), key=lambda i: (-images[i][0].shape[0], -images[i][0].shape[1]))
        for size in (32, 64, 128, 256):
            pos, x, y, row, ok = {}, 3, 0, 0, True   # the first texels of the first row stay empty: faces without art point there
            for i in order:
                h, w = images[i][0].shape[:2]
                if x + w + 2 > size:
                    x, y, row = 0, y + row, 0
                if y + h + 2 > size:
                    ok = False
                    break
                pos[i] = (x + 1, y + 1)
                x += w + 2
                row = max(row, h + 2)
            if ok:
                break
        else:
            raise SystemExit(f"{self.id}: atlas is full")
        atlas = np.zeros((size, size, 4), np.uint8)
        glow = np.zeros((size, size, 4), np.uint8)
        for i, (px, py) in pos.items():
            img, emi = images[i]
            h, w = img.shape[:2]
            # a one-texel border of the edge colours round every face, so a sample on the seam never picks up a neighbour
            atlas[py - 1:py + h + 1, px - 1:px + w + 1] = np.pad(img, ((1, 1), (1, 1), (0, 0)), mode="edge")
            glow[py - 1:py + h + 1, px - 1:px + w + 1] = np.pad(emi, ((1, 1), (1, 1), (0, 0)), mode="edge")
        rects = {k: (*pos[i], pos[i][0] + images[i][0].shape[1], pos[i][1] + images[i][0].shape[0]) for k, i in where.items()}
        return atlas, glow, rects, size

    def write(self, folder):
        atlas, glow, rects, size = self.pack()
        has_glow = bool(glow[:, :, 3].any())

        def png(a):
            b = io.BytesIO()
            Image.fromarray(a, "RGBA").save(b, "PNG", optimize=True)
            return b.getvalue()

        elements, by_bone = [], {b: [] for b in self.bones}
        for ci, c in enumerate(self.cubes):
            uid = _uid(f"{self.id}/cube/{c['name']}")
            faces = {}
            for f in SIDES:
                u0, v0, u1, v1 = rects[(ci, f)]
                faces[BB_FACE[f]] = {"uv": [u1, v1, u0, v0] if f in "UD" else [u0, v0, u1, v1], "texture": 0}
            frm, to, o, r = c["from"], c["to"], c["origin"], c["rot"]
            elements.append({"name": c["name"], "box_uv": False, "rescale": False, "locked": False, "render_order": "default",
                             "allow_mirror_modeling": True, "from": [-to[0], frm[1], -to[2]], "to": [-frm[0], to[1], -frm[2]],
                             "autouv": 0, "color": 0, "origin": [-o[0], o[1], -o[2]], "rotation": [-r[0], r[1], -r[2]],
                             "faces": faces, "type": "cube", "uuid": uid})
            by_bone[c["bone"]].append(uid)

        def group(name):
            parent, piv = self.bones[name]
            children = list(by_bone[name]) + [group(n) for n, (p, _) in self.bones.items() if p == name]
            return {"name": name, "origin": [-piv[0], piv[1], -piv[2]], "rotation": [0, 0, 0], "color": 0,
                    "uuid": _uid(f"{self.id}/bone/{name}"), "export": True, "mirror_uv": False, "isOpen": name == "pet",
                    "locked": False, "visibility": True, "autouv": 0, "children": children}

        def texture(i, name, data):
            return {"path": "", "name": name, "folder": "", "namespace": "", "id": str(i), "width": size, "height": size,
                    "uv_width": size, "uv_height": size, "particle": False, "layers_enabled": False, "sync_to_project": "",
                    "render_mode": "default", "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop", "frame_order": "",
                    "frame_interpolate": False, "visible": True, "internal": True, "saved": False,
                    "uuid": _uid(f"{self.id}/texture/{name}"), "relative_path": name, "source": "data:image/png;base64," + base64.b64encode(data).decode()}

        textures = [texture(0, f"{self.id}.png", png(atlas))]
        if has_glow:
            textures.append(texture(1, f"{self.id}_glow.png", png(glow)))
        bb = {"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False},
              "name": self.id, "model_identifier": "", "visible_box": [2, 2, 0], "variable_placeholders": "",
              "variable_placeholder_buttons": [], "timeline_setups": [], "unhandled_root_fields": {},
              "resolution": {"width": size, "height": size}, "elements": elements, "outliner": [group("pet")], "textures": textures}
        folder.mkdir(parents=True, exist_ok=True)
        (folder / f"{self.id}.bbmodel").write_text(json.dumps(bb, separators=(",", ":")))
        (folder / f"{self.id}.pet.json").write_text(json.dumps({"id": self.id, "name": self.name, **self.meta}, indent="\t") + "\n")
        return folder / f"{self.id}.bbmodel"
