"""Pixel wings: low-resolution sprites (one texel = one skin pixel) on a few layered planes and small blocks, with a
texture that is really animated (FRAMES pictures played in a loop).

Units are skin pixels (1/16 block), relative to the shoulder hinge: x away from the body, y up, z backwards.
Only one wing is built, the other one is its mirror image.

  card     a flat sprite; its outline may change from frame to frame
  extrude  a sprite with thickness (side walls along its outline, like a held item); its outline must stay the same
  box      a small cuboid with a painted texture

A sprite is a pair (colour, glow) of arrays FRAMES x height x width x 4 (0..255). The atlas is laid out once for all frames, so
the mesh never changes: a frame is just another texture. Files: see write_frames().
"""
import io
import math
import struct
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "blockwings"))
import bb2vmesh  # noqa: E402

FRAMES = 16
HINGE = np.array([0.8, 19.2, 2.72])     # where the block wings hinge too
SIZE, REACH, FLOOR = 43.0, 46.0, -21.0  # every pair is brought to this size (root of width x height), at most this wide and this deep
FLAT_GAP = 0.05                         # how far apart the two faces of a card are


def rot(rx=0.0, ry=0.0, rz=0.0):
    return bb2vmesh.euler((rx, ry, rz))


class Wing:
    def __init__(self, id, name, description, accent, glow="steady", ms=90, price=2500, style="feathered"):
        self.id, self.name, self.ms = id, name, ms
        self.meta = {"name": name, "description": description, "accent": accent, "price": price, "style": style}
        self.mode = bb2vmesh.GLOW_MODES[glow]
        self.bones = [{"name": "root", "parent": -1, "pivot": np.zeros(3), "rig": {}}]
        self.tint = None        # "#rrggbb": grey art, coloured by the wearer; this is its own colour
        self.sprites = []       # (colour, glow)
        self.quads = []         # (bone, 4 corners tl tr br bl seen from outside, normal, sprite, 4 uv corners in its pixels)
        self.count = 0

    # ---- bones
    def bone(self, name, parent="root", pivot=(0, 0, 0), axis="y", bend=0.0, amp=0.0, hz=0.0, phase=0.0, bob=0.0):
        names = [b["name"] for b in self.bones]
        self.bones.append({"name": name, "parent": names.index(parent), "pivot": np.array(pivot, float),
                           "rig": dict(axis=axis, bend=bend, amp=amp, hz=hz, phase=phase, bob=bob)})
        return name

    def _bone(self, name):
        return [b["name"] for b in self.bones].index(name)

    def _sprite(self, art):
        colour, glow = art
        assert colour.shape == glow.shape and colour.shape[0] == FRAMES, colour.shape
        for i, (c, g) in enumerate(self.sprites):
            if c.shape == colour.shape and (c == colour).all() and (g == glow).all():
                return i
        self.sprites.append((colour, glow))
        return len(self.sprites) - 1

    def _quad(self, bone, pts, n, sprite, uv):
        self.quads.append((bone, np.array(pts, float), np.array(n, float), sprite, np.array(uv, float)))

    # ---- shapes
    def _place(self, x, y, z, angles, pivot):
        r = rot(*angles)
        at, pv = np.array([x, y, z], float), np.array(pivot, float)
        return lambda p: r @ (np.array(p, float) - pv) + at, r

    def card(self, bone, art, x, y, z, angles=(0, 0, 0), pivot=(0, 0), gap=FLAT_GAP):
        """The sprite's pixel ``pivot`` (column, row) sits at x y z."""
        self.extrude(bone, art, x, y, z, 0.0, angles, pivot, gap)

    def extrude(self, bone, art, x, y, z, thick=1.0, angles=(0, 0, 0), pivot=(0, 0), gap=FLAT_GAP):
        colour, glow = art
        union = (colour[..., 3] > 0).any(0)
        if thick > 0 and not ((colour[..., 3] > 0) == union).all():
            raise ValueError(f"{self.id}: the outline of an extruded sprite must not change")
        rows, cols = np.where(union)
        r0, r1, c0, c1 = rows.min(), rows.max() + 1, cols.min(), cols.max() + 1
        colour, glow, union = colour[:, r0:r1, c0:c1], glow[:, r0:r1, c0:c1], union[r0:r1, c0:c1]
        s, b = self._sprite((colour, glow)), self._bone(bone)
        h, w = union.shape
        at, r = self._place(x, y, z, angles, (pivot[0], -pivot[1], 0))
        # every shape is a hair thicker than the one before it, so crossing shapes never share a plane
        d = max(thick / 2, gap) + 0.004 * (self.count % 24)
        self.count += 1
        X = lambda c: c + c0
        Y = lambda q: -(q + r0)
        full = [(0, 0), (w, 0), (w, h), (0, h)]
        # seen from behind (+z) x runs to the right; the front face shows the same picture mirrored
        self._quad(b, [at((X(u), Y(v), d)) for u, v in full], r @ [0, 0, 1], s, full)
        turned = [(w, 0), (0, 0), (0, h), (w, h)]
        self._quad(b, [at((X(u), Y(v), -d)) for u, v in turned], r @ [0, 0, -1], s, turned)
        if thick <= 0:
            return
        pad = np.pad(union, 1)
        for dy, dx in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            edge = union & ~np.roll(pad, (-dy, -dx), (0, 1))[1:-1, 1:-1]
            line = edge if dy else edge.T
            for i, row in enumerate(line):
                j = 0
                while j < len(row):
                    if not row[j]:
                        j += 1
                        continue
                    k = j
                    while k < len(row) and row[k]:
                        k += 1
                    if dy:
                        yy = Y(i + (dy > 0))
                        a, e = (j, k) if dy < 0 else (k, j)
                        pts = [(X(a), yy, -d), (X(e), yy, -d), (X(e), yy, d), (X(a), yy, d)]
                        uv = [(a, i), (e, i), (e, i + 1), (a, i + 1)]
                        n = (0, -dy, 0)
                    else:
                        xx = X(i + (dx > 0))
                        zl, zr = (d, -d) if dx > 0 else (-d, d)
                        pts = [(xx, Y(j), zl), (xx, Y(j), zr), (xx, Y(k), zr), (xx, Y(k), zl)]
                        uv = [(i, j), (i + 1, j), (i + 1, k), (i, k)]
                        n = (dx, 0, 0)
                    self._quad(b, [at(p) for p in pts], r @ n, s, uv)
                    j = k

    def box(self, bone, size, paint, x, y, z, angles=(0, 0, 0)):
        """A cuboid centred on x y z. ``paint(face, w, h)`` -> sprite; face is back, front, top, bottom, out or in."""
        w, h, d = size
        at, r = self._place(x, y, z, angles, (0, 0, 0))
        g = 0.004 * (self.count % 24)
        self.count += 1
        a, b, c = w / 2 + g, h / 2 + g, d / 2 + g
        faces = {
            "back": ([(-a, b, c), (a, b, c), (a, -b, c), (-a, -b, c)], (0, 0, 1), w, h),
            "front": ([(a, b, -c), (-a, b, -c), (-a, -b, -c), (a, -b, -c)], (0, 0, -1), w, h),
            "top": ([(-a, b, -c), (a, b, -c), (a, b, c), (-a, b, c)], (0, 1, 0), w, d),
            "bottom": ([(-a, -b, c), (a, -b, c), (a, -b, -c), (-a, -b, -c)], (0, -1, 0), w, d),
            "out": ([(a, b, c), (a, b, -c), (a, -b, -c), (a, -b, c)], (1, 0, 0), d, h),
            "in": ([(-a, b, -c), (-a, b, c), (-a, -b, c), (-a, -b, -c)], (-1, 0, 0), d, h),
        }
        for face, (pts, n, fw, fh) in faces.items():
            fw, fh = max(1, round(fw)), max(1, round(fh))
            s = self._sprite(paint(face, fw, fh))
            self._quad(self._bone(bone), [at(p) for p in pts], r @ n, s, [(0, 0), (fw, 0), (fw, fh), (0, fh)])

    # ---- output
    def pack(self):
        """-> FRAMES x (2 * size) x size x 4: the colour atlas with the glow atlas below it, and each sprite's place."""
        order = sorted(range(len(self.sprites)), key=lambda i: (-self.sprites[i][0].shape[1], -self.sprites[i][0].shape[2]))
        for tw, th in ((32, 32), (64, 32), (64, 64), (128, 64), (128, 128), (256, 128)):
            places, x, y, shelf = {}, 0, 0, 0
            for i in order:
                h, w = self.sprites[i][0].shape[1:3]
                if x + w > tw:
                    x, y, shelf = 0, y + shelf, 0
                if w > tw or y + h > th:
                    break
                places[i] = (x, y)
                x, shelf = x + w + 1, max(shelf, h + 1)
            else:
                sheet = np.zeros((FRAMES, th * 2, tw, 4), np.uint8)
                for i, (px, py) in places.items():
                    c, g = self.sprites[i]
                    h, w = c.shape[1:3]
                    sheet[:, py:py + h, px:px + w] = c
                    sheet[:, th + py:th + py + h, px:px + w] = g
                return sheet, places
        raise ValueError(self.id + ": too many sprites")

    # ---- one size for all
    def turn(self, name, degrees):
        """Swings a finished bone and all that hangs on it up (+) or down (-) around its pivot."""
        top = self._bone(name)
        moved = [top]
        for i, b in enumerate(self.bones):
            if b["parent"] in moved:
                moved.append(i)
        r, pv = rot(0, 0, degrees), np.array(self.bones[top]["pivot"], float)
        for i in moved:
            self.bones[i]["pivot"] = r @ (np.array(self.bones[i]["pivot"], float) - pv) + pv
        self.quads = [(b, (pts - pv) @ r.T + pv, r @ n, s, uv) if b in moved else (b, pts, n, s, uv) for b, pts, n, s, uv in self.quads]

    def extent(self):
        """(reach, low, high) of the painted pixels, a few loose sparks left out."""
        found = []
        for _, pts, _, s, uv in self.quads:
            seen = self.sprites[s][0][..., 3].max(0) > 24
            to_quad = np.linalg.pinv(np.array([uv[1] - uv[0], uv[3] - uv[0]]).T)
            (x0, y0), (x1, y1) = np.floor(uv.min(0)).astype(int), np.ceil(uv.max(0)).astype(int)
            yy, xx = np.nonzero(seen[y0:y1, x0:x1])
            a = (np.stack([xx + x0 + .5, yy + y0 + .5], 1) - uv[0]) @ to_quad.T
            found.append(pts[0] + a[:, :1] * (pts[1] - pts[0]) + a[:, 1:] * (pts[3] - pts[0]))
        low, high = np.percentile(np.concatenate(found), [.5, 99.5], axis=0)
        return high[0], low[1], high[1]

    def fit(self):
        """Scales the wing to the common size and lifts it when it would reach into the ground."""
        reach, low, high = self.extent()
        k = min(SIZE / math.sqrt(reach * (high - low)), REACH / reach)
        lift = np.array([0, np.clip(FLOOR - low * k, 0, 4), 0])
        self.quads = [(b, pts * k + lift, n, s, uv) for b, pts, n, s, uv in self.quads]
        for b in self.bones:
            b["pivot"] = np.array(b["pivot"], float) * k + lift
            b["rig"] = dict(b["rig"], bob=b["rig"].get("bob", 0.0) * k)
        return k

    def build(self):
        """-> (halves for bb2vmesh.write_vmesh, frames)"""
        sheet, places = self.pack()
        th, tw = sheet.shape[1:3]
        lit = [bool(g[..., 3].any()) for _, g in self.sprites]
        halves = []
        for side in (-1, 1):
            # model space (y up, z towards the wearer's front) = half a turn around x from the body's; the kit's z points back
            to = lambda p: np.array([side * p[0], p[1], -p[2]])
            verts, norms, uvs, vbone, vglow, tris = [], [], [], [], [], []
            for bone, pts, n, s, uv in self.quads:
                px, py = places[s]
                base = len(verts)
                corners = [(HINGE * [side, 1, -1] + to(p)) / 16.0 for p in pts]
                nn = to(n)
                turn = np.dot(np.cross(corners[1] - corners[0], corners[2] - corners[0]), nn) > 0
                for k in ((0, 1, 2, 3) if turn else (0, 3, 2, 1)):      # counter-clockwise seen from outside
                    verts.append(corners[k]); norms.append(nn)
                    uvs.append(((px + uv[k][0]) / tw, (py + uv[k][1]) / th))
                    vbone.append(bone); vglow.append(lit[s])
                tris += [(base, base + 1, base + 2), (base, base + 2, base + 3)]
            verts = np.array(verts)
            hinge = HINGE * [side, 1, -1] / 16.0
            reach = np.abs(verts[:, 0] - hinge[0])
            span = float(reach.max())
            bones = [{"parent": b["parent"], "pivot": hinge + to(b["pivot"]) / 16.0,
                      "rig": dict(b["rig"], bob=b["rig"].get("bob", 0.0) / 16.0)} for b in self.bones]
            halves.append({"hinge": hinge, "span": span, "verts": verts, "norms": np.array(norms), "uvs": np.array(uvs),
                           "tris": np.array(tris), "bones": bones, "vbone": np.array(vbone, np.uint8),
                           "glow": np.where(vglow, 1 + np.round(np.minimum(1, reach / span) * 254), 0).astype(np.uint8)})
        return halves, sheet

    def save(self, seed):
        self.fit()
        halves, sheet = self.build()
        mode = self.mode if any(g[..., 3].any() for _, g in self.sprites) else -1
        mesh = seed / "wings" / f"{self.id}.vmesh"
        bb2vmesh.write_vmesh(mesh, halves, mode)
        write_frames(mesh, sheet, self.ms)
        # the still picture for clients without frames (and the Low quality level): the first frame, enlarged to 1024 px
        # tall at least 4x, because those sample smoothly
        half = sheet.shape[1] // 2
        still = np.concatenate([bb2vmesh.bleed(sheet[0][:half]), bb2vmesh.bleed(sheet[0][half:])])
        k = max(4, 1024 // max(still.shape[:2]))
        img = Image.fromarray(still, "RGBA")
        img.resize((img.width * k, img.height * k), Image.NEAREST).save(seed / "wings" / f"{self.id}.png", optimize=True)
        return halves, mode, sheet


def write_frames(mesh, sheet, ms):
    """Appends the animated texture to a .vmesh: "VFR1" int frames, int milliseconds per frame, int length, a PNG with the
    frames below each other (each one laid out like the item's normal texture). Older readers stop before it."""
    f, h, w = sheet.shape[:3]
    png = io.BytesIO()
    Image.fromarray(sheet.reshape(f * h, w, 4), "RGBA").save(png, "PNG", optimize=True)
    data = png.getvalue()
    with open(mesh, "ab") as out:
        out.write(b"VFR1" + struct.pack(">iii", f, ms, len(data)) + data)


def read_frames(mesh):
    """-> (frames, ms) of a written file, for the previews: exactly what a client gets."""
    b = Path(mesh).read_bytes()
    o = b.rindex(b"VFR1")
    f, ms, n = struct.unpack_from(">iii", b, o + 4)
    img = np.array(Image.open(io.BytesIO(b[o + 16:o + 16 + n])).convert("RGBA"))
    return img.reshape(f, img.shape[0] // f, img.shape[1], 4), ms


def tinted(sheet, colour):
    """The frames as a recolourable, always bright pair looks in the game: colour x tint, the glow layer untinted on top."""
    out = sheet.astype(float)
    half = out.shape[1] // 2
    body, light = out[:, :half], out[:, half:]
    k = light[..., 3:] / 255
    body[..., :3] *= rgb(colour) / 255
    light[..., :3] = body[..., :3] * (1 - k) + light[..., :3] * k
    light[..., 3] = body[..., 3]
    return np.round(out).astype(np.uint8)


# ---- painting ------------------------------------------------------------------------------------------------------------
def rgb(c):
    return np.array([int(c[i:i + 2], 16) for i in (1, 3, 5)], float)


def pal(*colours):
    return np.array([rgb(c) for c in colours])


BAYER = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0 + 1 / 32


def grid(w, h):
    """Pixel centres: (x, y) arrays."""
    return np.meshgrid(np.arange(w) + 0.5, np.arange(h) + 0.5)


def tone(v, palette, dither=0.0):
    """Values 0..1 -> palette steps (no blending: Minecraft-like ramps)."""
    h, w = v.shape[-2:]
    b = np.tile(BAYER, (h // 4 + 1, w // 4 + 1))[:h, :w] - 0.5
    i = np.clip(np.floor(v * len(palette) + b * dither), 0, len(palette) - 1).astype(int)
    return palette[i]


def blank(w, h):
    return np.zeros((FRAMES, h, w, 4)), np.zeros((FRAMES, h, w, 4))


def done(colour, glow=None):
    """``glow``: the light a pixel gives off (its colour x how strong). Stored as colour + alpha, because the game lays the glow
    layer over the normal one: alpha 1 = this pixel is always full bright."""
    c = np.clip(np.round(colour), 0, 255).astype(np.uint8)
    c[..., 3] = np.where(c[..., 3] > 127, 255, 0)
    c[c[..., 3] == 0] = 0
    g = np.zeros_like(c)
    if glow is not None:
        light = np.clip(glow[..., :3], 0, 255)
        k = np.clip(light.max(-1) / np.maximum(60, c[..., :3].max(-1)), 0, 1) * (c[..., 3] > 0)
        k[k < .04] = 0
        g[..., :3] = np.clip(np.round(light / np.maximum(k, .001)[..., None]), 0, 255) * (k > 0)[..., None]
        g[..., 3] = np.round(k * 255)
    return c, g


def polygon(w, h, pts):
    """Pixels whose centre lies in the polygon."""
    x, y = grid(w, h)
    inside = np.zeros((h, w), bool)
    for (x0, y0), (x1, y1) in zip(pts, pts[1:] + pts[:1]):
        if y0 == y1:
            continue
        cross = (y0 > y) != (y1 > y)
        inside ^= cross & (x < (x1 - x0) * (y - y0) / (y1 - y0) + x0)
    return inside


def rim(mask, diagonal=False):
    """The mask's outermost pixels."""
    p = np.pad(mask, 1)
    all_in = np.ones_like(p)
    for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)) + (((1, 1), (1, -1), (-1, 1), (-1, -1)) if diagonal else ()):
        all_in &= np.roll(p, (dy, dx), (0, 1))
    return mask & ~all_in[1:-1, 1:-1]


def noise(w, h, seed, cell=4, wrap=None):
    """Smooth value noise 0..1; repeats after ``wrap`` pixels in x when given (a multiple of cell)."""
    r = np.random.RandomState(seed)
    n = wrap // cell if wrap else w // cell + 2
    g = r.rand(h // cell + 2, n)
    x, y = grid(w, h)
    x, y = x / cell, y / cell
    xi, yi = np.floor(x).astype(int), np.floor(y).astype(int)
    fx, fy = x - xi, y - yi
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a, b = g[yi, xi % n], g[yi, (xi + 1) % n]
    c, d = g[yi + 1, xi % n], g[yi + 1, (xi + 1) % n]
    return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy


def path(points, steps=40):
    """A smooth curve through the points (Catmull-Rom), evenly spaced: N x 2."""
    p = np.array([points[0]] + list(points) + [points[-1]], float)
    out = []
    for i in range(1, len(p) - 2):
        for t in np.linspace(0, 1, steps, endpoint=False):
            a, b, c, d = p[i - 1:i + 3]
            out.append(0.5 * (2 * b + (c - a) * t + (2 * a - 5 * b + 4 * c - d) * t * t + (3 * b - a - 3 * c + d) * t ** 3))
    out = np.array(out + [p[-2]])
    s = np.r_[0, np.cumsum(np.linalg.norm(np.diff(out, axis=0), axis=1))]
    n = int(s[-1] * 4) + 2
    e = np.linspace(0, s[-1], n)
    return np.c_[np.interp(e, s, out[:, 0]), np.interp(e, s, out[:, 1])]


def along(w, h, curve):
    """Per pixel: (distance to the curve, how far along it 0..1, which side of it -1/1)."""
    x, y = grid(w, h)
    d = np.hypot(x[..., None] - curve[:, 0], y[..., None] - curve[:, 1])
    i = d.argmin(-1)
    t = np.gradient(curve, axis=0)[i]
    side = np.sign(t[..., 0] * (y - curve[i, 1]) - t[..., 1] * (x - curve[i, 0]))
    return d.min(-1), i / (len(curve) - 1), side


def solid(palette, seed=1, bright=0.5):
    """Box paint: speckled block texture, lighter at the top edge, darker at the bottom one. The same in every frame."""
    def paint(face, w, h):
        base = {"top": 0.25, "back": 0.0, "front": 0.0, "out": -0.05, "in": -0.1, "bottom": -0.25}[face]
        v = bright + base + (noise(w, h, seed + len(face), 2) - 0.5) * 0.5
        if h > 2:
            v[0] += 0.2
            v[-1] -= 0.2
        c, _ = blank(w, h)
        c[..., :3] = tone(v, palette)
        c[..., 3] = 255
        return done(c)
    return paint
