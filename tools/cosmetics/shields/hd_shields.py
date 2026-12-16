#!/usr/bin/env python3
"""The HD animated shields: bold flat graphics whose animation IS the design (like Velo's animated cloaks).

    python3 tools/cosmetics/shields/hd_shields.py [id ...]      # export (all without arguments)
    python3 tools/cosmetics/shields/hd_shields.py --preview id  # only preview/<id>.png + .gif + _frames.png

Each shield is a pattern function of (grid, t): flat fills from hard thresholds on a supersampled grid, so the
contours come out crisp and anti-aliased, a limited palette, one flat rim colour. The base texture is the pattern
at t = 0 with the rim (lit, static - what shows while the art loads); the glow layer is the moving pattern over the
whole face inside the rim, full-bright with alpha 255. The back is a calmer two-tone variant of the same pattern
with a flat strap graphic (the straps stay in the base). Every motion is built from phases that advance a whole
number of turns over the loop (t = frame / FRAMES), so the loops are exactly periodic."""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import shieldkit as kit  # noqa: E402

TPU, GLOW_TPU, FRAMES, FRAME_MS = 16, 12, 48, 62
SS = 3            # supersampling of the base
GSS = 3           # of the glow frames
TAU = 2 * math.pi
RIM = 0.5         # the flat rim's width, units
KEY = 0.14        # the dark keyline inside it


def rgb(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)], np.float32)


class Grid:
    def __init__(self, w, h, ppu):
        self.w, self.h, self.ppu, self.px = w, h, ppu, 1.0 / ppu
        xs = (np.arange(int(round(w * ppu))) + 0.5) / ppu - w / 2
        ys = (np.arange(int(round(h * ppu))) + 0.5) / ppu - h / 2
        self.X, self.Y = np.meshgrid(xs.astype(np.float32), ys.astype(np.float32))

    def flat(self, colour):
        img = np.empty(self.X.shape + (3,), np.float32)
        img[...] = colour
        return img


def poly_sdf(X, Y, pts):
    pts = np.asarray(pts, np.float32)
    d = np.full(X.shape, 1e9, np.float32)
    inside = np.zeros(X.shape, bool)
    n = len(pts)
    for i in range(n):
        ax, ay = pts[i]
        bx, by = pts[(i + 1) % n]
        ex, ey = bx - ax, by - ay
        wx, wy = X - ax, Y - ay
        t = np.clip((wx * ex + wy * ey) / max(ex * ex + ey * ey, 1e-9), 0, 1)
        d = np.minimum(d, np.hypot(wx - ex * t, wy - ey * t))
        c = ((ay <= Y) & (by > Y)) | ((by <= Y) & (ay > Y))
        xi = ax + (Y - ay) * ex / (ey if abs(ey) > 1e-9 else 1e-9)
        inside ^= c & (X < xi)
    return np.where(inside, -d, d)


def rbox(X, Y, cx, cy, hw, hh, r=0.0):
    qx, qy = np.abs(X - cx) - hw + r, np.abs(Y - cy) - hh + r
    return np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r


def put(img, colour, mask):
    img[mask] = colour


def bands(v, levels, colours):
    """Flat colour bands: colours[i] where levels[i-1] <= v < levels[i]."""
    idx = np.digitize(v, levels)
    return np.asarray(colours, np.float32)[idx]


def down(a, ss):
    h, w = a.shape[:2]
    return a.reshape(h // ss, ss, w // ss, ss, -1).mean(axis=(1, 3))


def to8(col, alpha):
    out = np.zeros(col.shape[:2] + (4,), np.uint8)
    out[..., :3] = np.clip(col * 255 + 0.5, 0, 255)
    out[..., 3] = np.clip(alpha * 255 + 0.5, 0, 255)
    return out


def stars(img, g, items, t, colour):
    """Four-pointed stars that twinkle: items = (x, y, size, whole turns per loop, phase)."""
    for x, y, size, f, ph in items:
        s = size * (0.3 + 0.7 * (0.5 + 0.5 * math.cos(TAU * (f * t + ph))) ** 1.5)
        j0, j1 = np.searchsorted(g.X[0], [x - s, x + s])
        i0, i1 = np.searchsorted(g.Y[:, 0], [y - s, y + s])
        if j1 <= j0 or i1 <= i0:
            continue
        dx, dy = np.abs(g.X[i0:i1, j0:j1] - x), np.abs(g.Y[i0:i1, j0:j1] - y)
        m = (np.sqrt(dx) + np.sqrt(dy) < math.sqrt(s)) | (np.hypot(dx, dy) < s * 0.22)
        img[i0:i1, j0:j1][m] = colour


def star_field(seed, n, ph, big=0.42, small=0.16):
    rng = np.random.default_rng(seed)
    return [(rng.uniform(-5.2, 5.2), rng.uniform(-ph / 2 + 0.8, ph / 2 - 0.8), rng.uniform(small, big), int(rng.integers(1, 4)), rng.uniform(0, 1))
            for _ in range(n)]


def heater(top=-10.0, straight=-1.5, tip=10.0, power=2.3, corner=0.45):
    pts = [(-6 + corner, top), (6 - corner, top), (6, top + corner), (6, straight)]
    for i in range(1, 25):
        u = i / 24
        pts.append((6 * (1 - u ** power), straight + (tip - straight) * u))
    for i in range(23, 0, -1):
        u = i / 24
        pts.append((-6 * (1 - u ** power), straight + (tip - straight) * u))
    pts += [(-6, straight), (-6, top + corner)]
    return pts


class Design:
    id = name = description = accent = ""
    price = 2500
    ph = 20
    rim = "#ffffff"
    key = "#05060c"
    strap = "#15161e"       # the flat straps on the back
    strap_line = "#ffffff"  # their stitching line and buckles

    def outline(self):
        raise NotImplementedError

    def front(self, g, t):
        raise NotImplementedError

    def back(self, g, t):
        raise NotImplementedError

    def sil(self, g):
        return poly_sdf(g.X, g.Y, self.outline())

    def frame_it(self, g, d, img):
        """The flat rim and the keyline inside it."""
        put(img, rgb(self.key), d > -(RIM + KEY))
        put(img, rgb(self.rim), d > -RIM)
        return img

    def straps(self, g, d, img=None):
        """The back's flat strap graphic: two bands with a square buckle each and the grip plate between them.
        Returns the mask it covers (the moving layer leaves it alone)."""
        mask = np.zeros(g.X.shape, bool)
        inner = d < -(RIM + KEY)
        plate = rbox(g.X, g.Y, 0, 0, 1.9, 3.9, 0.5)
        bandsm = []
        for y, bx in ((-self.ph / 2 + 4.6, 2.6), (self.ph / 2 - 6.4, -2.6)):
            band = (np.abs(g.Y - y) < 0.7) & inner
            bandsm.append((band, y, bx))
            mask |= band
        mask |= (plate < 0) & inner
        if img is not None:
            line = rgb(self.strap_line)
            for band, y, bx in bandsm:
                put(img, rgb(self.strap), band)
                put(img, line, band & (np.abs(np.abs(g.Y - y) - 0.42) < 0.05) & ((g.X * 1.6) % 1.0 < 0.6))
                buckle = rbox(g.X, g.Y, bx, y, 0.72, 0.98, 0.12)
                put(img, line, (buckle < 0) & (buckle > -0.2) & inner)
                put(img, line, (np.abs(g.Y - y) < 0.08) & (np.abs(g.X - bx) < 0.6) & inner)
            put(img, rgb(self.strap), (plate < 0) & inner)
            put(img, line, (plate < -0.22) & (plate > -0.34) & inner)
        return mask

    def paint_handle(self, shield):
        x0 = 2 * 12
        for rx, ry, rw, rh in ((x0, 0, 6, 6), (x0 + 6, 0, 2, 6), (x0 + 6, 6, 2, 6)):
            g = Grid(rw, rh, TPU * SS)
            img = g.flat(rgb(self.strap))
            put(img, rgb(self.strap_line), np.abs(np.abs(g.Y) - 2.3) < 0.12)
            put(img, rgb(self.rim), np.abs(g.Y) > 2.62)
            shield.region(rx, ry, rw, rh)[...] = to8(down(img, SS), np.ones((rh * TPU, rw * TPU), np.float32))

    frames = FRAMES
    unlock = None

    def build(self, frames=None):
        frames = self.frames if frames is None else frames
        s = kit.Shield(self.id, self.name, self.description, 12, self.ph, tpu=TPU, smooth=True, accent=self.accent, price=self.price,
                       glow_tpu=GLOW_TPU, frame_ms=FRAME_MS)
        g = Grid(12, self.ph, TPU * SS)
        d = self.sil(g)
        alpha = down((d < 0).astype(np.float32)[..., None], SS)[..., 0]
        hard = np.clip((alpha - 0.35) / 0.3, 0, 1)
        s.front()[...] = to8(down(self.frame_it(g, d, self.front(g, 0.0)), SS), hard)
        back = self.back(g, 0.0)
        self.straps(g, d, back)
        s.back()[...] = to8(down(self.frame_it(g, d, back), SS), hard)
        self.paint_handle(s)
        gg = Grid(12, self.ph, GLOW_TPU * GSS)
        gd = self.sil(gg)
        inside = gd < -(RIM + KEY)
        a_front = down(inside.astype(np.float32)[..., None], GSS)[..., 0]
        a_back = down((inside & ~self.straps(gg, gd)).astype(np.float32)[..., None], GSS)[..., 0]
        for i in range(frames):
            t = i / frames
            layer = s.new_glow_frame()
            for region, fn, a in ((s.front(layer), self.front, a_front), (s.back(layer), self.back, a_back)):
                col = down(fn(gg, t), GSS)
                region[...] = to8(np.where(a[..., None] > 0, col, 0), a)
        hd_plate(s)
        s.handle()
        return s


def hd_plate(s, z0=-2.0, z1=-1.0, row=0.25, inset=3):
    """The plate for painted art: the front and the back are one face each, cut by the painting's alpha (a smooth
    outline), and the rim is thin slabs (side faces only) that follow the outline from just inside it."""
    t, pw, ph = s.tpu, s.pw, s.ph
    s.back()[:, :, 3] = s.front()[:, ::-1, 3]
    # one texel in from the left and right: smooth sampling would pull the neighbouring region in along the edge
    e = 1.0 / t
    s.box([-pw / 2 + e, -ph / 2, z0], [pw / 2 - e, ph / 2, z0], {"north": [e, 0, pw - e, ph]})
    s.box([-pw / 2 + e, -ph / 2, z1], [pw / 2 - e, ph / 2, z1], {"south": [pw + e, 0, 2 * pw - e, ph]})
    alpha = s.front()[:, :, 3] >= 250
    step = int(round(row * t))
    rows = []
    for r in range(0, ph * t, step):
        band = alpha[r:r + step].all(axis=0)
        runs, start = [], None
        for x in range(band.size + 1):
            on = x < band.size and band[x]
            if on and start is None:
                start = x
            if not on and start is not None:
                if x - start >= 4:
                    runs.append((start, x))
                start = None
        rows.append(runs)

    def free(runs, a, b):
        out, cur = [], a
        for rs, re in sorted(runs):
            if re <= cur or rs >= b:
                continue
            if rs > cur:
                out.append((cur, rs))
            cur = max(cur, re)
        if cur < b:
            out.append((cur, b))
        return out

    px = 1.0 / t
    ein, eout = inset * px, (inset + 1) * px
    i = 0
    while i < len(rows):
        j = i
        while j + 1 < len(rows) and rows[j + 1] == rows[i]:
            j += 1
        v0, v1 = i * row, (j + 1) * row
        y1, y0 = ph / 2 - v0, ph / 2 - v1
        for a, b in rows[i]:
            u0, u1 = a / t, b / t
            x0, x1 = pw / 2 - u1, pw / 2 - u0
            s.box([x0, y0, z0], [x1, y1, z1], {"east": [u0 + ein, v0, u0 + eout, v1], "west": [u1 - eout, v0, u1 - ein, v1]})
            for name, other, vv, yy in (("up", rows[i - 1] if i > 0 else [], (v0 + ein, v0 + eout), y1),
                                        ("down", rows[j + 1] if j + 1 < len(rows) else [], (v1 - eout, v1 - ein), y0)):
                for fs, fe in free(other, a, b):
                    s.box([pw / 2 - fe / t, yy, z0], [pw / 2 - fs / t, yy, z1], {name: [fe / t, vv[0], fs / t, vv[1]]})
        i = j + 1
    return s


# ---------------------------------------------------------------------------------------------------- designs
class Stardrift(Design):
    id, name = "stardrift", "Stardrift"
    description = "A two-armed galaxy in flat bands of indigo, magenta and pink, turning slowly while its stars twinkle."
    accent, price, ph = "#b44dff", 3000, 20
    rim, key, strap, strap_line = "#8a5cff", "#070616", "#2a2068", "#8a5cff"
    C = (0.2, -1.4)
    STARS = star_field(7, 26, 20)

    def outline(self):
        return heater()

    def field(self, g, t, turn=1):
        x, y = g.X - self.C[0], (g.Y - self.C[1]) * 1.12
        r = np.hypot(x, y)
        th = np.arctan2(y, x)
        # two arms; the cloud breathes on circular time so it drifts as it turns
        wob = 0.35 * np.sin(1.1 * x + TAU * t) * np.cos(0.9 * y - TAU * t)
        arms = 0.5 + 0.5 * np.cos(2 * th - 3.4 * np.log(r + 0.55) + turn * TAU * t + wob)
        return 0.62 * arms * np.exp(-r / 7.5) + 1.05 * np.exp(-(r / 1.75) ** 2) + 0.07 * np.sin(0.8 * x - 0.6 * y + TAU * t)

    def front(self, g, t):
        v = self.field(g, t)
        img = bands(v, [0.17, 0.30, 0.44, 0.60, 0.86], [rgb(c) for c in ("#0a0920", "#1c1554", "#47208f", "#b02fa0", "#ff6fae", "#ffe6c4")])
        stars(img, g, self.STARS, t, rgb("#f4ecff"))
        return img

    def back(self, g, t):
        v = self.field(g, -t)
        img = bands(v, [0.30, 0.60], [rgb(c) for c in ("#0a0920", "#18134a", "#2c1d70")])
        stars(img, g, self.STARS[::3], t, rgb("#6d58c8"))
        return img


class LavaLamp(Design):
    id, name = "lavalamp", "Lava Lamp"
    description = "Blobs of hot pink, orange and yellow rise, merge and split in deep violet - always moving, never the same shape twice."
    accent, price, ph = "#ff3d81", 2800, 20
    rim, key, strap, strap_line = "#ffd23d", "#14062a", "#431a70", "#ffd23d"
    # (x centre, x amplitude, x turns, x phase, laps per loop (negative: sinking), phase, radius): blobs that rise from the pool at
    # the bottom, swell and thin out as they go, merge with each other on the way and split off again, then melt into the top
    BLOBS = [(-3.2, 1.2, 1, 0.00, 1, 0.00, 1.9), (0.2, 1.6, 1, 0.30, 1, 0.22, 1.5), (3.2, 1.0, 2, 0.60, 1, 0.47, 1.7),
             (-1.5, 1.4, 1, 0.85, 1, 0.70, 1.3), (1.9, 1.5, 2, 0.15, 1, 0.90, 1.2),
             (-3.6, 1.0, 1, 0.50, -1, 0.10, 1.4), (0.0, 1.8, 1, 0.20, -1, 0.40, 1.6), (3.5, 1.1, 2, 0.75, -1, 0.65, 1.3),
             (-1.8, 1.3, 2, 0.05, -1, 0.85, 1.1), (1.6, 1.2, 1, 0.55, 1, 0.35, 1.0)]

    def outline(self):
        pts = []
        for i in range(0, 33):
            a = math.pi + math.pi * i / 32
            pts.append((6 * math.cos(a), -4 + 6 * math.sin(a)))
        for i in range(1, 32):
            a = math.pi * i / 32
            pts.append((6 * math.cos(a), 5.2 + 4.8 * math.sin(a)))
        return pts

    def field(self, g, t):
        f = np.zeros(g.X.shape, np.float32)
        span = self.ph + 4.0
        for x0, ax, nx, px, laps, ph, rad in self.BLOBS:
            u = (laps * t + ph) % 1.0
            u = u if laps > 0 else 1 - u
            by = self.ph / 2 + 2.0 - u * span
            bx = x0 + ax * math.sin(TAU * (nx * t + px))
            r = rad * (0.5 + 0.5 * math.sin(math.pi * u) ** 0.6)
            f += r * r / ((g.X - bx) ** 2 + (g.Y - by) ** 2 + 0.05)
        # the pools at the top and at the bottom the blobs melt into: their surface moves too
        f += (1.25 / np.maximum(self.ph / 2 + 0.9 - g.Y - 0.6 * np.sin(g.X * 0.9 + TAU * t) - 0.3 * np.sin(g.X * 2.1 - TAU * 2 * t), 0.2)) ** 2
        f += (1.1 / np.maximum(self.ph / 2 + 1.0 + g.Y - 0.5 * np.sin(g.X * 1.1 - TAU * t) - 0.25 * np.sin(g.X * 2.3 + TAU * 2 * t), 0.2)) ** 2
        return f

    def front(self, g, t):
        f = self.field(g, t)
        img = bands(f, [1.0, 1.75, 3.2], [rgb(c) for c in ("#2a0f4a", "#ff3d81", "#ff8a3d", "#ffd23d")])
        # small bubbles rising right through (they leave at the top as they come in at the bottom)
        for i, (x, sz, ph) in enumerate(((-3.6, 0.28, 0.0), (3.9, 0.22, 0.37), (-1.4, 0.18, 0.71), (2.1, 0.25, 0.52))):
            y = self.ph / 2 + 1 - ((t + ph) % 1.0) * (self.ph + 2)
            put(img, rgb("#5a2a8c"), (np.hypot(g.X - x - 0.3 * math.sin(TAU * (2 * t + ph)), g.Y - y) < sz) & (f < 1.0))
        return img

    def back(self, g, t):
        f = self.field(g, t)
        img = bands(f, [1.0], [rgb("#1c0a33"), rgb("#2a0f4a")])
        gy, gx = np.gradient(f, g.px)
        edge = np.abs(f - 1.0) / np.maximum(np.hypot(gx, gy), 1e-4)
        put(img, rgb("#b12a6b"), edge < 0.09)
        return img


class HexPulse(Design):
    id, name = "hexpulse", "Hex Pulse"
    description = "A honeycomb of cyan cells that swell and brighten as a pulse rolls out from the middle, ring after ring."
    accent, price, ph = "#35d6ff", 2600, 21
    rim, key, strap, strap_line = "#35d6ff", "#030b14", "#123a5a", "#35d6ff"
    SIZE = 1.0     # a cell's circumradius

    def outline(self):
        return [(0, -10.5), (6, -6.6), (6, 6.6), (0, 10.5), (-6, 6.6), (-6, -6.6)]

    def cells(self, g):
        """Pointy-top hex grid: (distance of the cell's middle from the shield's, hex distance inside the cell 0..1)."""
        s = self.SIZE
        q = (math.sqrt(3) / 3 * g.X - 1 / 3 * g.Y) / s
        r = (2 / 3 * g.Y) / s
        x, z = q, r
        y = -x - z
        rx, ry, rz = np.round(x), np.round(y), np.round(z)
        dx, dy, dz = np.abs(rx - x), np.abs(ry - y), np.abs(rz - z)
        fx = (dx > dy) & (dx > dz)
        fy = ~fx & (dy > dz)
        rx = np.where(fx, -ry - rz, rx)
        rz = np.where(~fx & ~fy, -rx - ry, rz)
        cx = s * math.sqrt(3) * (rx + rz / 2)
        cy = s * 1.5 * rz
        lx, ly = np.abs(g.X - cx), np.abs(g.Y - cy)
        inner = np.maximum(lx, lx * 0.5 + ly * math.sqrt(3) / 2) / (s * math.sqrt(3) / 2)
        # ring index: how many cells out from the middle (hex distance)
        ring = np.maximum(np.maximum(np.abs(rx), np.abs(rz)), np.abs(-rx - rz))
        return ring, inner

    def front(self, g, t):
        ring, inner = self.cells(g)
        lvl = 0.5 + 0.5 * np.cos(TAU * (ring / 5.0 - t))
        img = g.flat(rgb("#040d18"))
        tone = bands(lvl, [0.25, 0.5, 0.75, 0.93], [rgb(c) for c in ("#0a2740", "#0e4a73", "#1486b8", "#35d6ff", "#d2f8ff")])
        size = 0.56 + 0.34 * lvl
        cell = inner < size
        img[cell] = tone[cell]
        # a dark eye in the lit cells
        put(img, rgb("#040d18"), (inner < 0.2) & (lvl > 0.75))
        return img

    def back(self, g, t):
        ring, inner = self.cells(g)
        lvl = 0.5 + 0.5 * np.cos(TAU * (ring / 5.0 + t))
        img = g.flat(rgb("#040d18"))
        tone = bands(lvl, [0.6], [rgb("#0c2f4a"), rgb("#1670a0")])
        line = (inner < 0.84) & (inner > 0.7)
        img[line] = tone[line]
        return img


class PolarNight(Design):
    id, name = "polarnight", "Polar Night"
    description = "Northern lights in flat green, teal and violet curtains waving over a starry night and a black treeline."
    accent, price, ph = "#3df29a", 3000, 22
    rim, key, strap, strap_line = "#3df29a", "#04060f", "#16294d", "#3df29a"
    STARS = star_field(19, 22, 22, big=0.34, small=0.13)
    # (base y, wave amplitude, wave number, turns, phase, height, palette)
    CURTAINS = [(-3.6, 1.1, 0.55, 1, 0.0, 5.2, ("#7a4dd8", "#1a9e8f", "#3df29a", "#c8ffd9")),
                (0.6, 0.9, 0.7, -1, 0.4, 4.2, ("#5a3db8", "#168a8f", "#2fd9a0", "#b6ffe0")),
                (3.9, 0.7, 0.9, 1, 0.75, 3.0, ("#4a2f9c", "#12707a", "#27b98c", "#9af5d2"))]

    def outline(self):
        right = []
        for i in range(0, 15):
            u = i / 14
            right.append((6 * math.sin(math.pi / 2 * u) ** 0.85, -11 + 7.2 * u))
        for i in range(1, 25):
            u = i / 24
            right.append((6 * (1 - u ** 1.9), -3.8 + 14.8 * u))
        return right + [(-x, y) for x, y in reversed(right[1:-1])]

    def curtain(self, g, t, c):
        y0, amp, k, turns, ph, height, _ = c
        base = y0 + amp * np.sin(k * g.X + TAU * (turns * t + ph)) + 0.35 * amp * np.sin(2.3 * k * g.X - TAU * (2 * turns * t + ph * 3))
        h = height * (0.72 + 0.28 * np.sin(1.3 * k * g.X + TAU * (turns * t + ph + 0.3)))
        return (base - g.Y) / h, base      # 0 at the bright lower edge, 1 at the top

    def ground(self, g, t=0.0):
        sway = 0.14 * np.sin(g.X * 0.9 + TAU * t) * np.clip((11.0 - g.Y) / 6.0, 0, 1)        # the treetops sway in the wind (the roots stay put)
        ridge = 6.7 + 0.9 * np.abs(((g.X + 0.7) % 3.4) - 1.7) - 0.35 * np.abs(((g.X * 2.3 + 0.3) % 1.6) - 0.8) * 2
        trees = 5.3 + 2.6 * np.abs((((g.X + sway) * 1.0 + 0.45) % 1.3) - 0.65)
        return (g.Y > np.minimum(ridge, np.where(np.abs(g.X) > 1.0, trees, 99)))

    def sky(self, g, t):
        """Slow bands of night sky sliding across (a hazy drift, no two moments alike), brighter towards the horizon."""
        v = g.Y + 0.9 * np.sin(g.X * 0.45 + TAU * t) + 0.7 * np.sin(g.X * 0.8 - g.Y * 0.2 - TAU * t) + 0.4 * np.sin(g.Y * 0.6 + TAU * 2 * t)
        return bands(v, [-2.5, 0.0, 2.5, 5.0], [rgb(c) for c in ("#050818", "#070b1f", "#0a1230", "#0e1a42", "#12214e")])

    def shooting(self, img, g, t):
        """Two shooting stars a loop, on their own diagonals."""
        for k, (x0, y0, ph) in enumerate(((-5.5, -9.5, 0.0), (1.0, -7.0, 0.5))):
            u = ((t + ph) % 1.0) / 0.35
            if u > 1:
                continue
            hx, hy = x0 + 9.0 * u, y0 + 4.0 * u
            along = (g.X - hx) * 0.914 + (g.Y - hy) * 0.406
            across = -(g.X - hx) * 0.406 + (g.Y - hy) * 0.914
            trail = (np.abs(across) < 0.09 * (1 + along / 2.4)) & (along < 0) & (along > -2.4)
            put(img, rgb("#f2f8ff"), trail)

    def front(self, g, t):
        img = self.sky(g, t)
        stars(img, g, self.STARS, t, rgb("#e9f3ff"))
        self.shooting(img, g, t)
        for c in self.CURTAINS:
            u, base = self.curtain(g, t, c)
            pal = [rgb(x) for x in c[6]]
            inside = (u > 0) & (u < 1)
            # rays: the upper part breaks into vertical streaks that sway with the curtain
            ray = np.sin(g.X * 7.0 + 2.0 * np.sin(g.X * 0.9 + TAU * (c[3] * t + c[4]))) > (u * 2.4 - 1.25)
            tone = bands(u, [0.07, 0.3, 0.62], [pal[3], pal[2], pal[1], pal[0]])
            m = inside & ray
            img[m] = tone[m]
        ground = self.ground(g, t)
        put(img, rgb("#03050d"), ground)
        mist = ground & (np.sin(g.X * 1.7 + g.Y * 2.2 + TAU * t) > 0.55)       # snow mist drifting across the dark ground
        put(img, rgb("#0a1428"), mist)
        return img

    def back(self, g, t):
        img = bands(g.Y + 0.9 * np.sin(g.X * 0.45 - TAU * t), [0.0], [rgb("#050818"), rgb("#080d24")])
        stars(img, g, self.STARS[::3], t, rgb("#45608f"))
        for c in self.CURTAINS:
            u, base = self.curtain(g, t, c)
            put(img, rgb("#0d2a3a"), (u > 0) & (u < 0.5))
            put(img, rgb("#1f8f78"), np.abs(base - g.Y) < 0.1)
        ground = self.ground(g, t)
        put(img, rgb("#03050d"), ground)
        put(img, rgb("#08122a"), ground & (np.sin(g.X * 1.7 - g.Y * 2.2 - TAU * t) > 0.5))
        return img


class Contour(Design):
    id, name = "contour", "Contour"
    description = "A living map: amber contour lines flow over deep teal terrain as its hills rise, sink and wander."
    accent, price, ph = "#ffb35c", 2600, 20
    rim, key, strap, strap_line = "#ffb35c", "#061417", "#1a4a4c", "#ffb35c"
    N = 2.3     # contour lines per unit of height

    def outline(self):
        return heater(top=-10.0, straight=1.0, tip=10.0, power=1.7, corner=1.6)

    # (x wave number, y wave number, turns per loop, phase, amplitude): travelling waves in different directions, so the
    # hills slide, rise and sink and the lines flow along continuously instead of wobbling in place
    WAVES = [(0.56, 0.22, 1, 0.00, 1.00), (-0.31, 0.58, -1, 0.31, 0.95), (0.27, -0.49, 2, 0.58, 0.55), (0.83, 0.34, -2, 0.12, 0.34),
             (-0.12, 0.31, 1, 0.77, 0.7)]

    def height(self, g, t, flip=1.0):
        x, y = g.X * flip, g.Y
        h = np.zeros(g.X.shape, np.float32)
        for kx, ky, n, ph, amp in self.WAVES:
            h += amp * np.sin(kx * x + ky * y + TAU * (n * t + ph))
        return h

    def lines(self, g, h, width):
        v = h * self.N
        gy, gx = np.gradient(v, g.px)
        dist = np.abs(((v + 0.5) % 1.0) - 0.5) / np.maximum(np.hypot(gx, gy), 1e-4)
        index = np.abs(((v / 4 + 0.5) % 1.0) - 0.5) * 4 / np.maximum(np.hypot(gx, gy), 1e-4)
        return dist < width, index < width * 2.1

    def front(self, g, t):
        h = self.height(g, t)
        img = bands(h, [-1.3, 0.0, 1.3], [rgb(c) for c in ("#0a2126", "#0f3136", "#164449", "#1f5a58")])
        thin, bold = self.lines(g, h, 0.055)
        put(img, rgb("#ffb35c"), thin)
        put(img, rgb("#fff0cf"), bold)
        return img

    def back(self, g, t):
        h = self.height(g, -t, flip=-1.0)
        img = bands(h, [0.0], [rgb("#081b1f"), rgb("#0c272b")])
        thin, bold = self.lines(g, h, 0.05)
        put(img, rgb("#1d5a57"), bold)
        return img


_LOGO = None


def logo_art():
    """The real logo (Logo.png in the repo's root, the same file the logo cloaks use): its alpha cropped to the
    mark, and its own shading split into a light and a dark tone."""
    global _LOGO
    if _LOGO is None:
        from PIL import ImageFilter
        src = Image.open(kit.ROOT / "Logo.png").convert("RGBA")
        a = np.asarray(src)[..., 3]
        ys, xs = np.where(a > 8)
        src = src.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))
        lum = np.asarray(src.convert("L").filter(ImageFilter.GaussianBlur(2.2)), np.float32)
        opaque = np.asarray(src)[..., 3] > 128
        light = Image.fromarray(((lum > np.median(lum[opaque])) * 255).astype(np.uint8))
        _LOGO = (src.getchannel("A"), light)
    return _LOGO


def logo_on(g, cx, cy, width):
    """(coverage, light-tone coverage, distance outside the mark in units) of the logo, `width` units wide, on a grid."""
    alpha, light = logo_art()
    w = int(round(width * g.ppu))
    h = int(round(w * alpha.height / alpha.width))
    a = np.zeros(g.X.shape, np.float32)
    lt = np.zeros(g.X.shape, np.float32)
    x0 = int(round((cx + g.w / 2) * g.ppu - w / 2))
    y0 = int(round((cy + g.h / 2) * g.ppu - h / 2))
    a[y0:y0 + h, x0:x0 + w] = np.asarray(alpha.resize((w, h), Image.LANCZOS), np.float32) / 255
    lt[y0:y0 + h, x0:x0 + w] = np.asarray(light.resize((w, h), Image.LANCZOS), np.float32) / 255
    from scipy import ndimage
    dist = ndimage.distance_transform_edt(a < 0.5).astype(np.float32) * g.px
    return a, lt, dist


class VeloCrest(Design):
    id, name = "velo", "Velo Crest"
    description = "The Velo mark in full red over rays that turn behind it while rings of light roll outward - the crest breathes with them."
    accent, price, ph = "#ff2e4a", 3000, 20
    rim, key, strap, strap_line = "#e2183a", "#0b0306", "#3a0a16", "#e2183a"
    C = (0.0, -1.7)
    LOGO_W = 8.2

    def __init__(self):
        self.cache = {}

    def outline(self):
        return heater()

    def logo(self, g, key, cx, cy, width):
        k = (key, g.ppu)
        if k not in self.cache:
            self.cache[k] = logo_on(g, cx, cy, width)
        return self.cache[k]

    def rays(self, g, t, turns):
        x, y = g.X - self.C[0], g.Y - self.C[1] - 0.6
        th = np.arctan2(y, x)
        return np.sin(12 * th + turns * TAU * t) > 0, np.hypot(x, y)

    def front(self, g, t):
        ray, r = self.rays(g, t, 1)
        img = g.flat(rgb("#12040a"))
        put(img, rgb("#2e0711"), ray)
        # rings rolling out from behind the mark: one new ring every half loop
        ring = ((r / 4.4 - 2 * t) % 1.0)
        put(img, rgb("#5e0d1f"), ray & (ring < 0.5))
        put(img, rgb("#22050c"), ~ray & (ring < 0.5))
        put(img, rgb("#ff2e4a"), (ring < 0.045) & (r > 0.4))
        a, lt, dist = self.logo(g, "front", self.C[0], self.C[1], self.LOGO_W)
        # the breathing halo, then the keyline, then the mark in its own two tones
        breath = 0.5 + 0.5 * math.cos(TAU * 2 * t)
        halo = np.exp(-dist / (0.45 + 0.25 * breath)) * (0.32 + 0.3 * breath)
        img += (rgb("#ff2e4a") - img) * halo[..., None]
        put(img, rgb(self.key), dist < 0.17)
        tone = rgb("#b20d2a") + (rgb("#ff3350") - rgb("#b20d2a")) * lt[..., None]
        img += (tone - img) * a[..., None]
        return img

    def back(self, g, t):
        ray, r = self.rays(g, -t, 1)
        img = g.flat(rgb("#12040a"))
        put(img, rgb("#200509"), ray)
        ring = ((r / 4.4 - t) % 1.0)
        put(img, rgb("#4a0b19"), (ring < 0.04) & (r > 0.4))
        a, lt, dist = self.logo(g, "back", 0.0, self.ph / 2 - 3.9, 2.9)
        img += (rgb("#8f1227") - img) * a[..., None]
        return img


class VeloBasic(VeloCrest):
    """The free shield every account owns: the Velo mark on plain black, no animation (no glow layer)."""
    id, name = "velo_basic", "Velo Basic"
    description = "The Velo mark on a dark red fade to black. Free for everyone."
    accent, price, ph = "#ff2e4a", 0, 20
    rim, key, strap, strap_line = "#26262c", "#000000", "#141418", "#3a3a42"
    frames = 0
    unlock = "everyone"

    def gradient(self, g, top, bottom):
        """Dark red at the top fading to black at the tip."""
        v = np.clip((g.Y + self.ph / 2) / self.ph, 0, 1)[..., None] ** 0.8
        return rgb(top) + (rgb(bottom) - rgb(top)) * v

    def front(self, g, t):
        img = self.gradient(g, "#3a0610", "#060506")
        a, lt, dist = self.logo(g, "front", self.C[0], self.C[1], self.LOGO_W)
        tone = rgb("#b20d2a") + (rgb("#ff3350") - rgb("#b20d2a")) * lt[..., None]
        img += (tone - img) * a[..., None]
        return img

    def back(self, g, t):
        img = self.gradient(g, "#24050b", "#060506")
        a, lt, dist = self.logo(g, "back", 0.0, self.ph / 2 - 3.9, 2.9)
        img += (rgb("#5a0b18") - img) * a[..., None]
        return img


class Outrun(Design):
    id, name = "outrun", "Outrun"
    description = "A striped retro sun sinking behind black hills while a neon grid races towards you, forever."
    accent, price, ph = "#ff4fa3", 2900, 20
    rim, key, strap, strap_line = "#ff4fa3", "#0a0418", "#2a1058", "#ff4fa3"
    HZ = 2.2            # the horizon's y
    SUN = (0.0, -1.5, 3.9)
    STARS = [st for st in star_field(31, 26, 20, big=0.3, small=0.12) if st[1] < -2.5]

    def outline(self):
        pts = []
        for i in range(0, 33):
            a = math.pi + math.pi * i / 32
            pts.append((6 * math.cos(a), -4 + 6 * math.sin(a)))
        pts += [(6, 4.6), (0, 10), (-6, 4.6)]
        return pts

    def grid(self, g, t, width=0.07):
        dy = np.maximum(g.Y - self.HZ, 1e-3)
        z = 3.0 / dy
        fz = (z * 0.9 + 2 * t) % 1.0                     # two lines pass per loop, towards the viewer
        hl = np.minimum(fz, 1 - fz) / (0.9 * 3.0 / dy ** 2) < width
        fx = (g.X / dy * 1.15 + 0.5) % 1.0
        vl = np.minimum(fx, 1 - fx) / (1.15 / dy) < width
        return (hl | vl) & (g.Y > self.HZ + 0.22), g.Y > self.HZ

    def hills(self, g):
        ridge = self.HZ - 0.25 - 1.5 * np.clip(1 - np.abs(np.abs(g.X) - 4.6) / 2.2, 0, 1) - 0.7 * np.clip(1 - np.abs(np.abs(g.X) - 2.9) / 1.0, 0, 1)
        return (g.Y > ridge) & (g.Y <= self.HZ)

    def front(self, g, t):
        img = bands(g.Y, [-5.5, -1.5], [rgb("#160a3a"), rgb("#34105f"), rgb("#6a1a7c")])
        stars(img, g, self.STARS, t, rgb("#ffe9ff"))
        sx, sy, sr = self.SUN
        sun = np.hypot(g.X - sx, g.Y - sy) < sr
        tone = bands(g.Y - sy, [-1.6, 0.2, 1.8], [rgb("#fff07a"), rgb("#ffb347"), rgb("#ff6a5c"), rgb("#ff3d8b")])
        # the slits: they sink through the lower half and widen on the way down
        v = (g.Y - sy + 0.6) / (sr + 0.6)
        slit = (((g.Y - sy) * 1.05 - 2 * t) % 1.0) < (0.12 + 0.42 * np.clip(v, 0, 1))
        m = sun & ~(slit & (g.Y > sy - 0.6))
        img[m] = tone[m]
        put(img, rgb("#0d0520"), self.hills(g))
        lines, floor = self.grid(g, t)
        put(img, rgb("#120628"), floor)
        put(img, rgb("#35e0ff"), lines)
        put(img, rgb("#ff4fa3"), np.abs(g.Y - self.HZ - 0.1) < 0.12)
        return img

    def back(self, g, t):
        img = g.flat(rgb("#110726"))
        sx, sy, sr = self.SUN
        put(img, rgb("#3a1466"), np.abs(np.hypot(g.X - sx, g.Y - sy) - sr) < 0.08)
        put(img, rgb("#110726"), g.Y > self.HZ)
        fz = ((3.0 / np.maximum(g.Y - self.HZ, 1e-3)) * 0.9 + t) % 1.0
        dy = np.maximum(g.Y - self.HZ, 1e-3)
        hl = np.minimum(fz, 1 - fz) / (2.7 / dy ** 2) < 0.06
        fx = (g.X / dy * 1.15 + 0.5) % 1.0
        vl = np.minimum(fx, 1 - fx) / (1.15 / dy) < 0.06
        put(img, rgb("#27407a"), (hl | vl) & (g.Y > self.HZ + 0.22))
        put(img, rgb("#7a2a63"), np.abs(g.Y - self.HZ - 0.1) < 0.1)
        return img


class Tidal(Design):
    id, name = "tidal", "Tidebreak"
    description = "Four ranks of curling waves roll past each other under a full moon, foam flying from every crest."
    accent, price, ph = "#2f8fe0", 2800, 18
    rim, key, strap, strap_line = "#f4ead2", "#06102a", "#12305e", "#f4ead2"
    STARS = [st for st in star_field(43, 22, 18, big=0.28, small=0.12) if st[1] < -1.5]
    # (base y, amplitude, wave number, whole wavelengths per loop (sign = direction), phase, colour)
    WAVES = [(-0.6, 1.5, 0.62, 1, 0.0, "#0c2f66"), (2.0, 1.7, 0.78, -1, 1.3, "#1557a8"),
             (4.6, 1.5, 0.95, 1, 2.6, "#2f8fe0"), (7.0, 1.2, 1.25, -2, 0.7, "#7fcfff")]

    def outline(self):
        return [(6 * math.cos(TAU * i / 72), 9 * math.sin(TAU * i / 72)) for i in range(72)]

    def wave(self, g, t, w):
        base, amp, k, n, ph, _ = w
        u = g.X * k + ph - TAU * n * t
        # a crest leaning forward: a pointed bump whose tip is pushed the way it runs
        lean = u + 0.55 * np.sign(n) * np.sin(u)
        c = (0.5 + 0.5 * np.cos(lean)) ** 2.0
        du = ((lean + math.pi) % TAU) - math.pi
        return base - amp * c, c, du

    def front(self, g, t):
        img = bands(g.Y, [-4.0], [rgb("#0a1638"), rgb("#12224f")])
        stars(img, g, self.STARS, t, rgb("#eef4ff"))
        put(img, rgb("#f4ead2"), np.hypot(g.X + 2.2, g.Y + 5.3) < 1.9)
        put(img, rgb("#e0d2b0"), (np.hypot(g.X + 2.9, g.Y + 5.9) < 0.42) | (np.hypot(g.X + 1.5, g.Y + 4.6) < 0.3))
        for w in self.WAVES:
            top, c, du = self.wave(g, t, w)
            body = g.Y > top
            put(img, rgb(w[5]), body)
            # the foam cap with its scalloped lower edge, and the spray thrown ahead of the crest
            foam = body & (g.Y < top + 0.16 + 0.75 * c ** 1.5 + 0.13 * np.sin(g.X * 7.0 + w[4] * 3 - TAU * w[3] * 3 * t) * c)
            put(img, rgb("#f6fbff"), foam)
            d = np.sign(w[3])
            for ox, oy, rr in ((0.75, -0.45, 0.17), (1.25, -0.05, 0.13), (0.35, -0.85, 0.11)):
                put(img, rgb("#f6fbff"), np.hypot(du / w[2] * 1.0 + d * ox, g.Y - (w[0] - w[1]) - oy) < rr)
            # a darker line of shade under the foam
            put(img, rgb(self.key), body & ~foam & (g.Y < top + 0.24 + 0.75 * c ** 1.5 + 0.13 * np.sin(g.X * 7.0 + w[4] * 3 - TAU * w[3] * 3 * t) * c + 0.0) & (c > 2.0))
        return img

    def back(self, g, t):
        img = g.flat(rgb("#0a1638"))
        put(img, rgb("#1b3a78"), np.abs(np.hypot(g.X - 2.2, g.Y + 5.3) - 1.9) < 0.07)
        for i, w in enumerate(self.WAVES):
            top, c, du = self.wave(g, -t, w)
            put(img, rgb("#0c2250") if i % 2 == 0 else rgb("#0f2a60"), g.Y > top)
            gy, gx = np.gradient(g.Y - top, g.px)
            put(img, rgb("#2f6fc0"), np.abs(g.Y - top) / np.maximum(np.hypot(gx, gy), 1e-4) < 0.07)
        return img


class Hypno(Design):
    id, name = "hypno", "Hypnosis"
    description = "A black and yellow spiral that never stops turning, rings pulsing through it - try not to stare."
    accent, price, ph = "#ffd400", 2600, 21
    rim, key, strap, strap_line = "#ffd400", "#08080a", "#26220c", "#ffd400"
    C = (0.0, -1.6)

    def outline(self):
        return [(0, -10.5), (2.2, -8.6), (6, -4.4), (6, -1.4), (0, 10.5), (-6, -1.4), (-6, -4.4), (-2.2, -8.6)]

    def polar(self, g):
        x, y = g.X - self.C[0], g.Y - self.C[1]
        return np.hypot(x, y), np.arctan2(y, x)

    def front(self, g, t):
        r, th = self.polar(g)
        arms = np.sin(6 * th + 1.55 * r - TAU * 2 * t)
        rings = np.sin(2.1 * r + TAU * 2 * t)
        on = (arms > 0) ^ (rings > 0.55)
        img = g.flat(rgb("#0b0b0e"))
        # two hot tones: the arms alternate yellow and orange
        arm = np.floor((6 * th + 1.55 * r - TAU * 2 * t) / TAU).astype(int) % 2
        put(img, rgb("#ffd400"), on & (arm == 0))
        put(img, rgb("#ff7a1a"), on & (arm == 1))
        beat = 0.5 + 0.5 * math.cos(TAU * 2 * t)
        put(img, rgb("#0b0b0e"), r < 1.25 + 0.12 * beat)
        put(img, rgb("#fff6cf"), r < 1.0 + 0.12 * beat)
        put(img, rgb("#0b0b0e"), r < 0.36 + 0.1 * beat)
        return img

    def back(self, g, t):
        r, th = self.polar(g)
        v = 6 * th + 1.55 * r + TAU * t
        img = g.flat(rgb("#0b0b0e"))
        put(img, rgb("#1a180c"), np.sin(v) > 0)
        edge = np.abs(np.sin(v)) / np.maximum(np.hypot(6 / np.maximum(r, 0.2), 1.55), 1e-4)
        put(img, rgb("#6b5a08"), (edge < 0.05) & (r > 0.6))
        put(img, rgb("#6b5a08"), np.abs(r - 1.0) < 0.06)
        return img


DESIGNS = [Stardrift(), LavaLamp(), HexPulse(), PolarNight(), Contour(), VeloCrest(), Outrun(), Tidal(), Hypno(), VeloBasic()]


def frames_sheet(shield, path, count=4, size=560):
    n = len(shield.glow)
    sheet = Image.new("RGB", (count * size, size), kit.BG)
    for i in range(count):
        sheet.paste(kit.render_alone(shield, size, 0, 0, i * n // count, kit.BG), (i * size, 0))
    sheet.save(path)


def seam(shield):
    f = [x.astype(np.float32) for x in shield.glow]
    if len(f) < 2:
        return 0.0, 0.0, 0.0
    steps = [float(np.abs(f[(i + 1) % len(f)] - f[i]).mean()) for i in range(len(f))]
    return steps[-1], float(np.mean(steps[:-1])), float(np.max(steps[:-1]))


def main(argv):
    only_preview = "--preview" in argv
    ids = [a for a in argv if not a.startswith("--")]
    done = []
    for design in DESIGNS:
        if ids and design.id not in ids:
            continue
        shield = design.build()
        s = seam(shield)
        print(f"{design.id}: {len(shield.boxes)} boxes, {len(shield.glow)} frames, seam {s[0]:.3f} vs mean {s[1]:.3f} max {s[2]:.3f}")
        if only_preview:
            kit.preview(shield)
        else:
            kit.export(shield)
            for f in sorted(kit.SEED_DIR.glob(f"{shield.id}*")):
                print(f"  {f.name}: {f.stat().st_size / 1024:.0f} KB")
        frames_sheet(shield, kit.HERE / "preview" / f"{shield.id}_frames.png")
        done.append(design.id)
    have = [x.id for x in DESIGNS if (kit.HERE / "preview" / f"{x.id}.png").exists()]
    sheet = Image.new("RGB", (1440, 360 * len(have)), kit.BG)
    for i, n in enumerate(have):
        sheet.paste(Image.open(kit.HERE / "preview" / f"{n}.png").convert("RGB"), (0, 360 * i))
    sheet.save(kit.HERE / "preview" / "hd_contact.png")

if __name__ == "__main__":
    main(sys.argv[1:])
