"""Pixel-art painting kit for the block wings: every pixel has a material and a shade (0 dark .. 1 light);
render() maps that onto the material's colour ramp with ordered dithering in the transitions and draws the
outline. No anti-aliasing anywhere - shapes are filled pixel by pixel like a hand-drawn sprite."""
import math

import numpy as np
from PIL import Image, ImageDraw

BAYER = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0 + 1 / 32


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


class Mat:
    """A material: its ramp (dark to light), outline colour (None: no outline) and how wide the dithered bands are."""

    def __init__(self, ramp, outline=None, dither=0.45, glow=None):
        self.ramp = [rgb(c) for c in ramp]
        self.outline = rgb(outline) if outline else None
        self.dither = dither
        self.glow = [rgb(c) for c in glow] if glow else None


class Canvas:
    def __init__(self, w, h, k=1.0):
        """k: texels per coordinate unit - shapes are given in coordinates, lines and rims stay one texel."""
        self.k = k
        self.w, self.h = int(round(w * k)), int(round(h * k))
        w, h = self.w, self.h
        self.mat = -np.ones((h, w), int)
        self.val = np.zeros((h, w))
        self.emi = np.zeros((h, w))
        self.noline = np.zeros((h, w), bool)
        self.PY, self.PX = np.mgrid[0:h, 0:w]
        self.Y, self.X = (self.PY + (0.5 if k != 1.0 else 0.0)) / k, (self.PX + (0.5 if k != 1.0 else 0.0)) / k

    # ---- masks
    def poly(self, pts):
        im = Image.new("1", (self.w, self.h))
        ImageDraw.Draw(im).polygon([(float(x) * self.k, float(y) * self.k) for x, y in pts], fill=1)
        return np.array(im, bool)

    def line(self, p0, p1, width=1):
        im = Image.new("1", (self.w, self.h))
        ImageDraw.Draw(im).line([(float(p0[0]) * self.k, float(p0[1]) * self.k), (float(p1[0]) * self.k, float(p1[1]) * self.k)], fill=1, width=width)
        return np.array(im, bool)

    def path(self, pts, width=1):
        m = np.zeros((self.h, self.w), bool)
        for a, b in zip(pts, pts[1:]):
            m |= self.line(a, b, width)
        return m

    def ellipse(self, cx, cy, rx, ry=None):
        ry = rx if ry is None else ry
        return ((self.X - cx) / rx) ** 2 + ((self.Y - cy) / ry) ** 2 <= 1.0

    def rect(self, x0, y0, x1, y1):
        return (self.X >= x0) & (self.X < x1) & (self.Y >= y0) & (self.Y < y1)

    def opaque(self):
        return self.mat >= 0

    @staticmethod
    def shift(mask, dx, dy):
        out = np.zeros_like(mask)
        h, w = mask.shape
        xs, xe = max(0, dx), min(w, w + dx)
        ys, ye = max(0, dy), min(h, h + dy)
        out[ys:ye, xs:xe] = mask[ys - dy:ye - dy, xs - dx:xe - dx]
        return out

    def erode(self, mask, n=1):
        for _ in range(n):
            mask = mask & self.shift(mask, 1, 0) & self.shift(mask, -1, 0) & self.shift(mask, 0, 1) & self.shift(mask, 0, -1)
        return mask

    def dilate(self, mask, n=1):
        for _ in range(n):
            mask = mask | self.shift(mask, 1, 0) | self.shift(mask, -1, 0) | self.shift(mask, 0, 1) | self.shift(mask, 0, -1)
        return mask

    def rim(self, mask, dx, dy):
        """The pixels of mask whose neighbour towards (dx, dy) is outside it."""
        return mask & ~self.shift(mask, -dx, -dy)

    def border(self, mask):
        return mask & ~self.erode(mask)

    # ---- shade fields
    def lin(self, x0, y0, x1, y1, v0=0.0, v1=1.0):
        dx, dy = x1 - x0, y1 - y0
        t = ((self.X - x0) * dx + (self.Y - y0) * dy) / (dx * dx + dy * dy)
        return v0 + (v1 - v0) * np.clip(t, 0, 1)

    def radial(self, cx, cy, r, v0=1.0, v1=0.0):
        t = np.sqrt((self.X - cx) ** 2 + (self.Y - cy) ** 2) / r
        return v0 + (v1 - v0) * np.clip(t, 0, 1)

    def dist_line(self, p0, p1):
        x0, y0 = p0
        x1, y1 = p1
        dx, dy = x1 - x0, y1 - y0
        t = np.clip(((self.X - x0) * dx + (self.Y - y0) * dy) / (dx * dx + dy * dy), 0, 1)
        return np.sqrt((self.X - x0 - t * dx) ** 2 + (self.Y - y0 - t * dy) ** 2)

    # ---- painting
    def put(self, mask, mat, val=0.5, emi=0.0):
        self.mat[mask] = mat
        self.val[mask] = val[mask] if isinstance(val, np.ndarray) else val
        self.emi[mask] = emi[mask] if isinstance(emi, np.ndarray) else emi
        self.noline[mask] = False

    def add(self, mask, dv):
        mask = mask & (self.mat >= 0)
        self.val[mask] = np.clip(self.val[mask] + (dv[mask] if isinstance(dv, np.ndarray) else dv), 0, 1)

    def set(self, mask, val):
        mask = mask & (self.mat >= 0)
        self.val[mask] = val[mask] if isinstance(val, np.ndarray) else val

    def glow(self, mask, strength=1.0):
        mask = mask & (self.mat >= 0)
        self.emi[mask] = strength

    def erase(self, mask):
        self.mat[mask] = -1
        self.emi[mask] = 0

    def render(self, mats, outline=True):
        """-> (colour RGBA, emissive RGBA) as uint8 arrays."""
        out = np.zeros((self.h, self.w, 4), np.uint8)
        emi = np.zeros((self.h, self.w, 4), np.uint8)
        bay = BAYER[(self.PY % 4), (self.PX % 4)]
        op = self.mat >= 0
        edge = op & ~self.erode(np.pad(op, 1)[1:-1, 1:-1] if False else op) & ~self.noline
        # pixels on the canvas border count as edge too (erode treats outside as empty)
        for i, m in enumerate(mats):
            sel = self.mat == i
            if not sel.any():
                continue
            n = len(m.ramp)
            f = np.clip(np.nan_to_num(self.val), 0, 1) * (n - 1)
            idx = np.clip(np.floor(f + 0.5 + (bay - 0.5) * m.dither), 0, n - 1).astype(int)
            ramp = np.array(m.ramp, np.uint8)
            col = ramp[idx]
            out[sel, :3] = col[sel]
            out[sel, 3] = 255
            if outline and m.outline is not None:
                e = sel & edge
                out[e, :3] = m.outline
            g = sel & (self.emi > 0)
            if g.any():
                gc = col if m.glow is None else np.array(m.glow, np.uint8)[np.clip(np.floor(np.clip(self.val, 0, 1) * (len(m.glow) - 1) + 0.5), 0, len(m.glow) - 1).astype(int)]
                emi[g, :3] = gc[g]
                emi[g, 3] = np.clip(self.emi[g] * 255, 0, 255).astype(np.uint8)
                # the lit colour shows through in the colour layer as well
                out[g & ~edge, :3] = gc[g & ~edge]
        return out, emi


PROFILES = {
    # half-width (0..1) along the blade, t = 0 root .. 1 tip
    "feather": lambda t: (0.42 + 0.58 * min(1.0, t / 0.4)) if t < 0.68 else math.sqrt(max(0.0, 1 - ((t - 0.68) / 0.32) ** 2)),
    "primary": lambda t: (0.5 + 0.5 * min(1.0, t / 0.3)) if t < 0.55 else math.sqrt(max(0.0, 1 - ((t - 0.55) / 0.45) ** 2)) ** 1.4,
    "slab": lambda t: 0.55 + 0.45 * min(1.0, t / 0.18) if t < 0.62 else max(0.12, 1.0 - 0.88 * (t - 0.62) / 0.38),
    "covert": lambda t: (0.6 + 0.4 * min(1.0, t / 0.3)) if t < 0.5 else math.sqrt(max(0.0, 1 - ((t - 0.5) / 0.5) ** 2)),
    "shard": lambda t: 0.25 + 0.75 * t / 0.16 if t < 0.16 else 1.0 if t < 0.66 else max(0.0, (1 - t) / 0.34),
    "plate": lambda t: 0.55 + 0.45 * min(1.0, t / 0.12) if t < 0.8 else 1.0 - 0.75 * (t - 0.8) / 0.2,
    "flame": lambda t: math.sin(math.pi * min(1.0, t ** 0.62)) ** 0.8 if t < 1 else 0.0,
    "petal": lambda t: math.sin(math.pi * min(1.0, t ** 0.75)) ** 0.65,
}


def blade(c, base, tip, width, shape="feather", wobble=0.0, waves=1.5, phase=0.0, skew=0.0):
    """A long shape from base to tip (feather, crystal shard, armour plate, flame...). -> (mask, t, s): t = 0..1 along
    it, s = -1..1 across it (negative = the side to the left of the direction base -> tip on screen)."""
    prof = PROFILES[shape]
    bx, by = base
    dx, dy = tip[0] - bx, tip[1] - by
    length = math.hypot(dx, dy)
    dx, dy = dx / length, dy / length
    nx, ny = dy, -dx
    steps = max(8, int(length * 1.5))
    left, right = [], []
    for i in range(steps + 1):
        t = i / steps
        w = prof(t) * width / 2
        off = wobble * math.sin(t * waves * 2 * math.pi + phase) * t + skew * width * math.sin(math.pi * t)
        px, py = bx + dx * t * length + nx * off, by + dy * t * length + ny * off
        left.append((px + nx * w, py + ny * w))
        right.append((px - nx * w, py - ny * w))
    mask = c.poly(left + right[::-1])
    t = ((c.X - bx) * dx + (c.Y - by) * dy) / length
    off = wobble * np.sin(t * waves * 2 * math.pi + phase) * t + skew * width * np.sin(math.pi * np.clip(t, 0, 1))
    s = ((c.X - bx) * nx + (c.Y - by) * ny - off) / (width / 2)
    return mask, np.clip(t, 0, 1), s


def feather(c, base, tip, width, mat, v0=0.3, v1=0.9, line=0.05, shaft=-0.14, shape="feather", lit=0.1):
    """One feather: shaded root to tip, the side away from the light a touch darker, a fine shaft, and a dark rim so
    it stays readable on top of its neighbours."""
    mask, t, s = blade(c, base, tip, width, shape)
    c.put(mask, mat, v0 + (v1 - v0) * t - lit * np.clip(s, -1, 1))
    if shaft:
        c.add(c.line(base, (base[0] + (tip[0] - base[0]) * 0.8, base[1] + (tip[1] - base[1]) * 0.8)) & mask, shaft)
    c.set(c.border(mask), line)
    return mask


def to_image(arr):
    return Image.fromarray(arr, "RGBA")
