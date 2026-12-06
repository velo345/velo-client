"""Shield cosmetics: the model while it is built, its files and its offline previews.

A shield is cuboids (Blockbench cubes) with one base texture and an optional glow layer:

  space     Blockbench: y up, units 1/16 block, the FRONT faces north (-Z), the handle sticks out to +Z (to the
            holder). Vanilla's shield is the plate [-6,-11,-2]..[6,11,-1] and the handle [-1,-3,-1]..[1,3,5]; the
            hand grips the handle around the origin.
  texture   <id>.png, drawn lit, alpha < 0.1 cut out. UVs are in "tex units" (model.tex = [W, H]), so the base and
            the glow may have different resolutions.
  glow      <id>_glow.png (optional): `frames` frames stacked vertically, each with the base's aspect, drawn over the
            same faces full-bright with straight alpha, `frameMs` each, looping.
  model     the JSON the catalog item carries (game, launcher and site draw from it):
            {"shield":1,"tex":[W,H],"smooth":bool,"frames":N,"frameMs":ms,"boxes":[{"from","to","faces":{face:[u0,v0,u1,v1]},
            "origin","rotation","glow":bool}]} - faces as in Blockbench (uv = top-left .. bottom-right seen from outside),
            rotation in degrees, order ZYX around origin.

Pixel shields follow the owner's construction: 2 texels per unit, the outline built from half-unit row slabs one
unit thick, front and back painted separately, raised bosses as extra cubes. HD shields use the same slabs at 16
texels per unit with smooth sampling and an animated glow layer.

Written by `export`: server/cosmetics-seed/shields/<id>.png, <id>_glow.png, <id>_preview.png (card), <id>_sheet.jpg
(turntable, 8 x 6 frames of 176 px, 16 fps - the pets layout), models/<id>.bbmodel, out/<id>.item.json (the seed
entry) and preview/<id>.png (+ .gif when it glows)."""
import base64
import io
import json
import math
import uuid
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SEED_DIR = ROOT / "server/cosmetics-seed/shields"
FACES = ("north", "south", "east", "west", "up", "down")
# corner order per face seen from outside: top-left, top-right, bottom-right, bottom-left (0 = from, 1 = to)
CORNERS = {
    "south": ((0, 1, 1), (1, 1, 1), (1, 0, 1), (0, 0, 1)),
    "north": ((1, 1, 0), (0, 1, 0), (0, 0, 0), (1, 0, 0)),
    "east": ((1, 1, 1), (1, 1, 0), (1, 0, 0), (1, 0, 1)),
    "west": ((0, 1, 0), (0, 1, 1), (0, 0, 1), (0, 0, 0)),
    "up": ((0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)),
    "down": ((0, 0, 1), (1, 0, 1), (1, 0, 0), (0, 0, 0)),
}
NORMALS = {"south": (0, 0, 1), "north": (0, 0, -1), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}
BG = (16, 13, 13)


def euler(rot):
    x, y, z = (math.radians(v) for v in rot)
    rx = np.array([[1, 0, 0], [0, math.cos(x), -math.sin(x)], [0, math.sin(x), math.cos(x)]])
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rz = np.array([[math.cos(z), -math.sin(z), 0], [math.sin(z), math.cos(z), 0], [0, 0, 1]])
    return rz @ ry @ rx


class Shield:
    """pw x ph: the plate's size in units (the front is painted at (0,0), the back at (pw,0) of the texture; to the
    right of them 8 units for the handle and extras: handle side 6x6 at (2pw,0), handle end 2x6 at (2pw+6,0), handle
    top/bottom 2x6 at (2pw+6,6), the rest (2pw, 6)..(2pw+6, ph) is free for bosses)."""

    def __init__(self, id, name, description, pw, ph, tpu=2, smooth=False, accent="#ffffff", price=1500, glow_tpu=None, frame_ms=62):
        self.id, self.name, self.description = id, name, description
        self.pw, self.ph, self.tpu, self.smooth = pw, ph, tpu, smooth
        self.accent, self.price = accent, price
        self.W, self.H = 2 * pw + 8, max(ph, 12)
        self.base = np.zeros((self.H * tpu, self.W * tpu, 4), np.uint8)
        self.glow_tpu = glow_tpu or tpu
        self.glow = []          # frames, each (H*glow_tpu, W*glow_tpu, 4)
        self.frame_ms = frame_ms
        self.boxes = []

    # ---- painting helpers: regions of the base texture as views (paint into them)
    def region(self, x, y, w, h, layer=None):
        t = self.tpu if layer is None else self.glow_tpu
        a = self.base if layer is None else layer
        return a[int(y * t):int((y + h) * t), int(x * t):int((x + w) * t)]

    def front(self, layer=None):
        return self.region(0, 0, self.pw, self.ph, layer)

    def back(self, layer=None):
        return self.region(self.pw, 0, self.pw, self.ph, layer)

    def new_glow_frame(self):
        f = np.zeros((self.H * self.glow_tpu, self.W * self.glow_tpu, 4), np.uint8)
        self.glow.append(f)
        return f

    # ---- geometry
    def box(self, frm, to, faces, origin=None, rotation=None, glow=None):
        b = {"from": [float(v) for v in frm], "to": [float(v) for v in to], "faces": {k: [float(x) for x in v] for k, v in faces.items()}}
        if rotation is not None and any(rotation):
            b["origin"] = [float(v) for v in (origin or frm)]
            b["rotation"] = [float(v) for v in rotation]
        if glow is not None:
            b["glow"] = bool(glow)
        self.boxes.append(b)
        return b

    def plate(self, z0=-2.0, z1=-1.0, row=0.5, inset=None, y_top=None):
        """Builds the plate from the painted front: one slab per row of `row` units and per run of opaque texels in
        it (so notches and holes work). North = the front painting, south = the back painting (mirrored, so both
        sides have the same outline - paint the back as you see it from behind), the rim takes the colour of the
        front's outermost texels. Call after painting the front's alpha."""
        t = self.tpu
        alpha = self.front()[:, :, 3] >= 128
        if inset is None:
            inset = 0 if not self.smooth else 3
        step = int(round(row * t))
        # both sides share the outline: the back's alpha is the front's, mirrored
        self.back()[:, :, 3] = self.front()[:, ::-1, 3]
        top = self.ph / 2 if y_top is None else y_top
        rows = []
        for r in range(0, self.ph * t, step):
            band = alpha[r:r + step].all(axis=0) if self.smooth else alpha[r:r + step].any(axis=0)
            runs, start = [], None
            for x in range(band.size + 1):
                on = x < band.size and band[x]
                if on and start is None:
                    start = x
                if not on and start is not None:
                    runs.append((start, x))
                    start = None
            rows.append(runs)

        def covered(runs, a, b):
            # the parts of [a, b) not covered by the neighbour row's runs
            out, cur = [], a
            for s, e in sorted(runs):
                if e <= cur or s >= b:
                    continue
                if s > cur:
                    out.append((cur, s))
                cur = max(cur, e)
            if cur < b:
                out.append((cur, b))
            return out

        px = 1.0 / t
        for i, runs in enumerate(rows):
            v0, v1 = i * row, (i + 1) * row
            y1, y0 = top - v0, top - v1
            for s, e in runs:
                u0, u1 = s / t, e / t
                # the front painting is authored as seen from the front: its left texel column sits at the model's +x
                x0, x1 = self.pw / 2 - u1, self.pw / 2 - u0
                faces = {"north": [u0, v0, u1, v1]}
                # the back, seen from behind: its left is the model's -x = the front's right edge
                faces["south"] = [self.pw + (self.pw - u1), v0, self.pw + (self.pw - u0), v1]
                ein, eout = inset * px, (inset + 1) * px
                # east (+x) = the front's left edge, west (-x) = its right edge
                faces["east"] = [u0 + ein, v0, u0 + eout, v1]
                faces["west"] = [u1 - eout, v0, u1 - ein, v1]
                box = self.box([x0, y0, z0], [x1, y1, z1], faces)
                above = rows[i - 1] if i > 0 else []
                below = rows[i + 1] if i + 1 < len(rows) else []
                for name, other, vv in (("up", above, (v0 + ein, v0 + eout)), ("down", below, (v1 - eout, v1 - ein))):
                    free = covered(other, s, e)
                    if not free:
                        continue
                    if free == [(s, e)]:
                        box["faces"][name] = [u1, vv[0], u0, vv[1]]
                    else:
                        for fs, fe in free:
                            # exposed only in part: a face-only sliver
                            sx0, sx1 = self.pw / 2 - fe / t, self.pw / 2 - fs / t
                            yy = y1 if name == "up" else y0
                            self.box([sx0, yy, z0], [sx1, yy, z1], {name: [fe / t, vv[0], fs / t, vv[1]]})
        return self

    def handle(self, frm=(-1, -3, -1), to=(1, 3, 5)):
        """The grip (vanilla's place and size by default), textured from the handle regions."""
        x = 2 * self.pw
        d = to[2] - frm[2]
        h = to[1] - frm[1]
        w = to[0] - frm[0]
        self.box(frm, to, {"east": [x + d, 0, x, h], "west": [x, 0, x + d, h], "south": [x + 6, 0, x + 6 + w, h],
                           "up": [x + 6, 6, x + 6 + w, 6 + d], "down": [x + 6, 6 + d, x + 6 + w, 6]})
        return self

    # ---- model json
    def model(self):
        boxes = []
        for b in self.boxes:
            o = {"from": [round(v, 4) for v in b["from"]], "to": [round(v, 4) for v in b["to"]],
                 "faces": {k: [round(x, 4) for x in v] for k, v in b["faces"].items()}}
            if "rotation" in b:
                o["origin"], o["rotation"] = b["origin"], b["rotation"]
            g = b.get("glow")
            if g is None:
                g = self._has_glow(b)
            if g:
                o["glow"] = True
            boxes.append(o)
        m = {"shield": 1, "tex": [self.W, self.H], "smooth": self.smooth, "boxes": boxes}
        if self.glow:
            m["frames"], m["frameMs"] = len(self.glow), self.frame_ms
        return m

    def _has_glow(self, b):
        t = self.glow_tpu
        for u0, v0, u1, v1 in b["faces"].values():
            xa, xb = sorted((u0, u1))
            ya, yb = sorted((v0, v1))
            for f in self.glow:
                if f[int(math.floor(ya * t)):int(math.ceil(yb * t)), int(math.floor(xa * t)):int(math.ceil(xb * t)), 3].any():
                    return True
        return False

    def glow_strip(self):
        return np.concatenate(self.glow, axis=0) if self.glow else None

    # ---- geometry for the renderer: (corners[4,3], uv[4,2] in 0..1, normal, glow)
    def quads(self):
        out = []
        for b in self.boxes:
            f, t = np.array(b["from"]), np.array(b["to"])
            rot = euler(b["rotation"]) if "rotation" in b else None
            org = np.array(b.get("origin", [0, 0, 0]))
            g = b.get("glow")
            if g is None:
                g = self._has_glow(b)
            for name, (u0, v0, u1, v1) in b["faces"].items():
                pts = np.array([[t[k] if c[k] else f[k] for k in range(3)] for c in CORNERS[name]], float)
                n = np.array(NORMALS[name], float)
                if rot is not None:
                    pts = (pts - org) @ rot.T + org
                    n = rot @ n
                uv = np.array([[u0, v0], [u1, v0], [u1, v1], [u0, v1]], float) / (self.W, self.H)
                out.append((pts, uv, n, g))
        return out


# ---------------------------------------------------------------------------------------------------------------
# software renderer (orthographic, z-buffer, supersampled)

LIGHT = np.array([-0.35, 0.8, -0.5])
LIGHT = LIGHT / np.linalg.norm(LIGHT)


def _sample(tex, u, v, smooth):
    h, w = tex.shape[:2]
    if not smooth:
        x = np.clip((u * w).astype(int), 0, w - 1)
        y = np.clip((v * h).astype(int), 0, h - 1)
        return tex[y, x].astype(np.float32)
    fx = np.clip(u * w - 0.5, 0, w - 1)
    fy = np.clip(v * h - 0.5, 0, h - 1)
    x0 = np.floor(fx).astype(int)
    y0 = np.floor(fy).astype(int)
    x1 = np.minimum(x0 + 1, w - 1)
    y1 = np.minimum(y0 + 1, h - 1)
    ax = (fx - x0)[:, None]
    ay = (fy - y0)[:, None]
    t = tex.astype(np.float32)
    return (t[y0, x0] * (1 - ax) + t[y0, x1] * ax) * (1 - ay) + (t[y1, x0] * (1 - ax) + t[y1, x1] * ax) * ay


class Canvas:
    def __init__(self, w, h, ss=3):
        self.w, self.h, self.ss = w, h, ss
        self.rgb = np.zeros((h * ss, w * ss, 3), np.float32)
        self.cov = np.zeros((h * ss, w * ss), np.float32)
        self.z = np.full((h * ss, w * ss), 1e9, np.float32)

    def tri_quad(self, pts, uv, tex, shade, smooth, glow=False, flat=None):
        """pts: [4,3] screen x, y (pixels, already * ss) and depth (smaller = nearer)."""
        for idx in ((0, 1, 2), (0, 2, 3)):
            p = pts[list(idx)]
            t = uv[list(idx)] if uv is not None else None
            x0 = max(int(math.floor(p[:, 0].min())), 0)
            x1 = min(int(math.ceil(p[:, 0].max())), self.rgb.shape[1] - 1)
            y0 = max(int(math.floor(p[:, 1].min())), 0)
            y1 = min(int(math.ceil(p[:, 1].max())), self.rgb.shape[0] - 1)
            if x1 < x0 or y1 < y0:
                continue
            gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            d = (p[1, 1] - p[2, 1]) * (p[0, 0] - p[2, 0]) + (p[2, 0] - p[1, 0]) * (p[0, 1] - p[2, 1])
            if abs(d) < 1e-9:
                continue
            a = ((p[1, 1] - p[2, 1]) * (gx - p[2, 0]) + (p[2, 0] - p[1, 0]) * (gy - p[2, 1])) / d
            b = ((p[2, 1] - p[0, 1]) * (gx - p[2, 0]) + (p[0, 0] - p[2, 0]) * (gy - p[2, 1])) / d
            c = 1 - a - b
            inside = (a >= -1e-6) & (b >= -1e-6) & (c >= -1e-6)
            if not inside.any():
                continue
            zz = a * p[0, 2] + b * p[1, 2] + c * p[2, 2]
            zb = self.z[y0:y1 + 1, x0:x1 + 1]
            inside &= zz <= zb + (0.02 if glow else 0.0)
            ys, xs = np.nonzero(inside)
            if ys.size == 0:
                continue
            aa, bb, cc = a[ys, xs], b[ys, xs], c[ys, xs]
            if flat is not None:
                col = np.tile(np.array(flat, np.float32), (ys.size, 1))
            else:
                col = _sample(tex, aa * t[0, 0] + bb * t[1, 0] + cc * t[2, 0], aa * t[0, 1] + bb * t[1, 1] + cc * t[2, 1], smooth)
            Y, X = ys + y0, xs + x0
            if glow:
                al = (col[:, 3:4] / 255.0)
                self.rgb[Y, X] = self.rgb[Y, X] * (1 - al) + col[:, :3] * al
                self.cov[Y, X] = np.maximum(self.cov[Y, X], al[:, 0])
            else:
                keep = col[:, 3] >= 26
                Y, X = Y[keep], X[keep]
                self.rgb[Y, X] = col[keep, :3] * shade
                self.cov[Y, X] = 1
                self.z[Y, X] = zz[ys, xs][keep]

    def image(self, bg=None):
        ss = self.ss
        rgb = self.rgb.reshape(self.h, ss, self.w, ss, 3).mean(axis=(1, 3))
        cov = self.cov.reshape(self.h, ss, self.w, ss).mean(axis=(1, 3))
        if bg is None:
            # un-premultiply for a transparent picture
            out = np.zeros((self.h, self.w, 4), np.uint8)
            with np.errstate(divide="ignore", invalid="ignore"):
                un = np.where(cov[..., None] > 0, rgb / np.maximum(cov[..., None], 1e-6), 0)
            out[..., :3] = np.clip(un, 0, 255)
            out[..., 3] = np.clip(cov * 255, 0, 255)
            return Image.fromarray(out, "RGBA")
        bgc = np.array(bg, np.float32) if not isinstance(bg, np.ndarray) else bg.astype(np.float32)
        out = rgb + bgc * (1 - cov[..., None])
        return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), "RGB")


def view_matrix(yaw, pitch):
    """Camera turned `yaw` degrees around the model (0 = looking at the front / north side), tilted down `pitch`."""
    y, p = math.radians(yaw), math.radians(pitch)
    # looking along +z at yaw 0 (the front faces -z, towards the camera)
    ry = np.array([[math.cos(y), 0, math.sin(y)], [0, 1, 0], [-math.sin(y), 0, math.cos(y)]])
    rx = np.array([[1, 0, 0], [0, math.cos(p), -math.sin(p)], [0, math.sin(p), math.cos(p)]])
    return rx @ ry


def draw(canvas, shield, frame, view, scale, cx, cy, place=None):
    """Draws the shield; `place` = (3x3 rotation, translation) puts it somewhere first (in the player's hand)."""
    s = canvas.ss
    glow_tex = shield.glow[frame % len(shield.glow)] if shield.glow else None
    todo = []
    for pts, uv, n, g in shield.quads():
        if place is not None:
            pts = pts @ place[0].T + place[1]
            n = place[0] @ n
        shade = 0.6 + 0.4 * max(0.0, float(n @ LIGHT))
        v = pts @ view.T
        scr = np.stack([(cx - v[:, 0] * scale) * s, (cy - v[:, 1] * scale) * s, v[:, 2]], axis=1)
        todo.append((scr, uv, shade, g))
    for scr, uv, shade, g in todo:
        canvas.tri_quad(scr, uv, shield.base, shade, shield.smooth)
    if glow_tex is not None:
        for scr, uv, shade, g in todo:
            if g:
                canvas.tri_quad(scr, uv, glow_tex, 1.0, True, glow=True)


# a plain player to hold it (Minecraft proportions, faces north, feet at y = 0)
PLAYER = [((-4, 24, -4), (4, 32, 4), (92, 96, 110)), ((-4, 12, -2), (4, 24, 2), (58, 61, 72)),
          ((-8, 12, -2), (-4, 24, 2), (74, 78, 92)), ((4, 12, -2), (8, 24, 2), (74, 78, 92)),
          ((-4, 0, -2), (0, 12, 2), (44, 46, 56)), ((0, 0, -2), (4, 12, 2), (48, 50, 60))]
HOLD = (euler((0, 18, 0)), np.array([-7.6, 14.5, -5.0]))


def draw_player(canvas, view, scale, cx, cy):
    s = canvas.ss
    for f, t, colour in PLAYER:
        f, t = np.array(f, float), np.array(t, float)
        for name in FACES:
            pts = np.array([[t[k] if c[k] else f[k] for k in range(3)] for c in CORNERS[name]], float)
            shade = 0.6 + 0.4 * max(0.0, float(np.array(NORMALS[name]) @ LIGHT))
            v = pts @ view.T
            scr = np.stack([(cx - v[:, 0] * scale) * s, (cy - v[:, 1] * scale) * s, v[:, 2]], axis=1)
            canvas.tri_quad(scr, None, None, shade, False, flat=(*colour, 255))


def render_alone(shield, size, yaw, pitch=0, frame=0, bg=None, fit=None):
    c = Canvas(size, size)
    scale = size / (fit or (max(shield.pw, shield.ph) + 5))
    draw(c, shield, frame, view_matrix(yaw, pitch), scale, size / 2, size / 2)
    return c.image(bg)


def render_held(shield, w, h, yaw, frame=0, bg=BG):
    c = Canvas(w, h)
    view = view_matrix(yaw, 8)
    scale = h / 40.0
    off = np.array([0, 16, 0]) @ view.T
    cx, cy = w / 2 + off[0] * scale, h / 2 + off[1] * scale
    draw_player(c, view, scale, cx, cy)
    draw(c, shield, frame, view, scale, cx, cy, place=HOLD)
    return c.image(bg)


def contact(shield, frame=0):
    """Front, back, and held seen from the front-left and from behind, on one sheet."""
    sheet = Image.new("RGB", (4 * 360, 360), BG)
    sheet.paste(render_alone(shield, 360, 0, 0, frame, BG), (0, 0))
    sheet.paste(render_alone(shield, 360, 180, 0, frame, BG), (360, 0))
    sheet.paste(render_held(shield, 360, 360, 25, frame), (720, 0))
    sheet.paste(render_held(shield, 360, 360, 205, frame), (1080, 0))
    return sheet


def turntable(shield, frames=48, size=176):
    out = []
    n = max(1, len(shield.glow))
    # the glow loop runs a whole number of times per turn
    loops = max(1, round(frames / n)) if shield.glow else 0
    yy, xx = np.mgrid[0:size, 0:size]
    r = np.hypot(xx - size / 2, yy - size * 0.52) / (size * 0.62)
    bg = np.array(BG, np.float32) + np.clip(1 - r, 0, 1)[..., None] ** 1.6 * np.array([26, 24, 30], np.float32)
    for i in range(frames):
        f = int(i * loops * n / frames) % n if shield.glow else 0
        out.append(render_alone(shield, size, 20 + 360.0 * i / frames, 10, f, bg, fit=max(shield.pw, shield.ph) + 4))
    return out


def bbmodel(shield):
    t = shield.tpu
    png = io.BytesIO()
    Image.fromarray(shield.base, "RGBA").save(png, "PNG")

    def uid(seed):
        return str(uuid.uuid5(uuid.NAMESPACE_URL, f"velo-shields/{shield.id}/{seed}"))

    elements = []
    for i, b in enumerate(shield.boxes):
        faces = {f: {"uv": [0, 0, 0, 0], "texture": None} for f in FACES}
        for f, uv in b["faces"].items():
            faces[f] = {"uv": [round(v * t, 4) for v in uv], "texture": 0}
        elements.append({"name": f"cube{i}", "box_uv": False, "rescale": False, "locked": False, "render_order": "default",
                         "allow_mirror_modeling": True, "from": b["from"], "to": b["to"], "autouv": 0, "color": 0,
                         "origin": b.get("origin", [0, 0, 0]), "rotation": b.get("rotation", [0, 0, 0]), "faces": faces,
                         "type": "cube", "uuid": uid(f"cube{i}")})
    textures = [{"path": "", "name": f"{shield.id}.png", "folder": "", "namespace": "", "id": "0", "width": shield.W * t, "height": shield.H * t,
                 "uv_width": shield.W * t, "uv_height": shield.H * t, "particle": False, "layers_enabled": False, "sync_to_project": "",
                 "render_mode": "default", "render_sides": "auto", "frame_time": 1, "frame_order_type": "loop", "frame_order": "",
                 "frame_interpolate": False, "visible": True, "internal": True, "saved": False, "uuid": uid("texture"),
                 "relative_path": f"{shield.id}.png", "source": "data:image/png;base64," + base64.b64encode(png.getvalue()).decode()}]
    return {"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False}, "name": shield.id, "model_identifier": "",
            "visible_box": [2, 2, 0], "variable_placeholders": "", "variable_placeholder_buttons": [], "timeline_setups": [],
            "unhandled_root_fields": {}, "resolution": {"width": shield.W * t, "height": shield.H * t}, "elements": elements,
            "outliner": [{"name": "shield", "origin": [0, 0, 0], "rotation": [0, 0, 0], "color": 0, "uuid": uid("group"), "export": True,
                          "mirror_uv": False, "isOpen": True, "locked": False, "visibility": True, "autouv": 0,
                          "children": [e["uuid"] for e in elements]}],
            "textures": textures, "animations": []}


def preview(shield, gif=True):
    """Only the look-at-it files: preview/<id>.png (contact sheet) and preview/<id>.gif (held, turning, glowing)."""
    (HERE / "preview").mkdir(exist_ok=True)
    contact(shield).save(HERE / "preview" / f"{shield.id}.png")
    if gif and shield.glow:
        n = len(shield.glow)
        frames = [contact(shield, i).resize((720, 180), Image.LANCZOS) for i in range(0, n, max(1, n // 12))]
        frames[0].save(HERE / "preview" / f"{shield.id}.gif", save_all=True, append_images=frames[1:], duration=shield.frame_ms * max(1, n // 12), loop=0)


def export(shield):
    for d in (SEED_DIR, HERE / "models", HERE / "out", HERE / "preview"):
        d.mkdir(parents=True, exist_ok=True)
    Image.fromarray(shield.base, "RGBA").save(SEED_DIR / f"{shield.id}.png", optimize=True)
    files = {"texture": f"shields/{shield.id}.png"}
    if shield.glow:
        Image.fromarray(shield.glow_strip(), "RGBA").save(SEED_DIR / f"{shield.id}_glow.png", optimize=True)
        files["glow"] = f"shields/{shield.id}_glow.png"
    render_alone(shield, 512, 28, 10, 0, None, fit=max(shield.pw, shield.ph) + 3).save(SEED_DIR / f"{shield.id}_preview.png", optimize=True)
    files["preview"] = f"shields/{shield.id}_preview.png"
    frames = turntable(shield)
    sheet = Image.new("RGB", (8 * 176, 6 * 176))
    for i, f in enumerate(frames):
        sheet.paste(f, ((i % 8) * 176, (i // 8) * 176))
    sheet.save(SEED_DIR / f"{shield.id}_sheet.jpg", quality=88)
    files["sheet"] = f"shields/{shield.id}_sheet.jpg"
    (HERE / "models" / f"{shield.id}.bbmodel").write_text(json.dumps(bbmodel(shield), separators=(",", ":")))
    item = {"id": f"shield_{shield.id}", "type": "shield", "name": shield.name, "description": shield.description, "price": shield.price,
            "status": "testing", "collection": "shields", "accent": shield.accent, "files": files, "model": shield.model(), "rev": 1}
    (HERE / "out" / f"{shield.id}.item.json").write_text(json.dumps(item, separators=(",", ":")))
    preview(shield)
    turn = [f.resize((176, 176)) for f in frames]
    turn[0].save(HERE / "preview" / f"{shield.id}_turn.gif", save_all=True, append_images=turn[1:], duration=62, loop=0)
    return item
