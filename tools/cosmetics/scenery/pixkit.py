"""Small pixel-art kit for the scenery cloaks: boolean masks on an 80 x 128 canvas (the cloak's outside at
8 art pixels per cloak pixel), flat palette colours only, integer movement only.

Everything is a mask (numpy bool, H x W) that a Canvas fills with one palette colour - shapes are combined
with & | ~ and shifted by whole pixels, so every edge stays a deliberate pixel edge.
"""
import math

import numpy as np
from PIL import Image, ImageDraw

W, H = 80, 128
Y, X = np.mgrid[0:H, 0:W]
TAU = math.tau
BAYER = (np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) + 0.5) / 16


def col(h):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


class Pal(dict):
    """name -> rgb; attribute access."""

    def __init__(self, **kw):
        super().__init__({k: col(v) for k, v in kw.items()})

    def __getattr__(self, k):
        return self[k]


# ---- masks ----

def none():
    return np.zeros((H, W), bool)


def rect(x0, y0, x1, y1):
    """Inclusive pixel rectangle."""
    return (X >= x0) & (X <= x1) & (Y >= y0) & (Y <= y1)


def ell(cx, cy, rx, ry=None):
    ry = rx if ry is None else ry
    return ((X - cx) / rx) ** 2 + ((Y - cy) / ry) ** 2 <= 1.0


def poly(pts):
    im = Image.new("1", (W, H))
    ImageDraw.Draw(im).polygon([(int(x), int(y)) for x, y in pts], fill=1)
    return np.array(im, bool)


def line(x0, y0, x1, y1):
    im = Image.new("1", (W, H))
    ImageDraw.Draw(im).line([(int(x0), int(y0)), (int(x1), int(y1))], fill=1)
    return np.array(im, bool)


def below(h):
    """Mask of everything at or under the height line h (one y per column)."""
    return Y >= np.asarray(h)[None, :]


def shift(m, dx, dy):
    out = np.zeros_like(m)
    ys0, ys1 = max(0, dy), min(m.shape[0], m.shape[0] + dy)
    xs0, xs1 = max(0, dx), min(m.shape[1], m.shape[1] + dx)
    out[ys0:ys1, xs0:xs1] = m[ys0 - dy:ys1 - dy, xs0 - dx:xs1 - dx]
    return out


def roll(m, dx, dy=0):
    return np.roll(np.roll(m, dx, axis=1), dy, axis=0)


def rim(m, dx, dy):
    """Pixels of m whose neighbour towards (dx, dy) is outside m - the edge that faces that way."""
    return m & ~shift(m, -dx, -dy)


def grow(m, n=1):
    for _ in range(n):
        m = m | shift(m, 1, 0) | shift(m, -1, 0) | shift(m, 0, 1) | shift(m, 0, -1)
    return m


def checker(phase=0):
    return ((X + Y + phase) % 2) == 0


def sparse(phase=0):
    """One pixel in four, staggered - the light step of a hand dither."""
    return ((X + 2 * (Y % 2) + phase) % 4 == 0) & (Y % 2 == phase % 2)


def scatter(p, seed=0):
    """Loose single pixels (fixed per seed): for specks that must not line up in a grid."""
    return np.random.default_rng(seed).random((H, W)) < p


def hashf(*k):
    """Deterministic 0..1 from integers (no RNG state, so layers never shift each other)."""
    n = 0x9E3779B1
    for v in k:
        n = (n ^ (int(v) + 0x7F4A7C15)) * 0x85EBCA6B & 0xFFFFFFFF
        n ^= n >> 13
        n = n * 0xC2B2AE35 & 0xFFFFFFFF
        n ^= n >> 16
    return n / 0xFFFFFFFF


def hashi(n, *k):
    return int(hashf(*k) * n) % n


def ridge(points, seed=0, rough=1):
    """Height line through control points (x, y), with small hand-like steps (no smooth ramps)."""
    pts = sorted(points)
    xs = np.arange(W)
    h = np.interp(xs, [p[0] for p in pts], [p[1] for p in pts])
    out = np.zeros(W, int)
    for x in range(W):
        j = (hashi(3, seed, x // 2) - 1) * rough if rough else 0
        out[x] = int(round(h[x])) + (j if hashf(seed, x, 9) < 0.5 else 0)
    return out


def wave(t, n=1, ph=0.0):
    """Looping sine: n whole turns per loop."""
    return math.sin(TAU * (n * t + ph))


def tri(t):
    """0..1..0 triangle over one loop."""
    t = t % 1.0
    return 1 - abs(2 * t - 1)


def ease(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


class Canvas:
    def __init__(self, fill=(0, 0, 0), a=None):
        self.a = np.empty((H, W, 3), np.uint8) if a is None else a.copy()
        if a is None:
            self.a[:] = fill

    def copy(self):
        return Canvas(a=self.a)

    def fill(self, m, c):
        self.a[m] = c
        return self

    def px(self, x, y, c):
        if 0 <= x < W and 0 <= y < H:
            self.a[int(y), int(x)] = c

    def h(self, x0, x1, y, c):
        if 0 <= y < H:
            self.a[int(y), max(0, int(x0)):max(0, int(x1) + 1)] = c

    def v(self, x, y0, y1, c):
        if 0 <= x < W:
            self.a[max(0, int(y0)):max(0, int(y1) + 1), int(x)] = c

    def bands(self, stops, y1=H, dither=4, clip=None):
        """Vertical colour bands: stops = [(y, colour), ...]. Each band runs into the next through an
        ordered (Bayer) dither `dither` rows either side of the join - a stepped gradient, never a blend."""
        for i, (y, c) in enumerate(stops):
            end = stops[i + 1][0] if i + 1 < len(stops) else y1
            m = (Y >= y - (dither if i else 0)) & (Y < end)
            if i and dither:
                p = (Y - (y - dither) + 0.5) / (2.0 * dither)
                m &= p > BAYER[Y % 4, X % 4]
            if clip is not None:
                m &= clip
            self.fill(m, c)
        return self

    def sprite(self, rows, key, x, y, flip=False):
        """ASCII sprite: key maps characters to colours, '.' and ' ' stay clear. (x, y) is the top left."""
        for j, r in enumerate(rows):
            r = r[::-1] if flip else r
            for i, ch in enumerate(r):
                if ch in key:
                    self.px(x + i, y + j, key[ch])
        return self

    def where(self, c):
        return (self.a == np.array(c, np.uint8)).all(-1)


def sprite_mask(rows, chars, x, y, flip=False):
    m = none()
    for j, r in enumerate(rows):
        r = r[::-1] if flip else r
        for i, ch in enumerate(r):
            if ch in chars and 0 <= x + i < W and 0 <= y + j < H:
                m[y + j, x + i] = True
    return m


def snap(rgb, palette):
    """Nearest palette colour for every pixel of a float/uint8 image (keeps the scene on its ramp)."""
    p = np.array(palette, float)
    d = ((rgb[..., None, :].astype(float) - p[None, None]) ** 2 * np.array([0.9, 1.2, 0.8])).sum(-1)
    return p[d.argmin(-1)].astype(np.uint8)


def remap(a, table):
    """Swaps colours: table = {from_rgb: to_rgb}. Colours not listed stay."""
    out = a.copy()
    for src, dst in table.items():
        out[(a == np.array(src, np.uint8)).all(-1)] = dst
    return out


def reflect(cv, waterline, depth, t, table=None, amp=1, rows=3, squash=1.0):
    """Mirrors what stands above the waterline into the water below it, row by row with a small sideways
    wobble that grows with distance (whole pixels, looping) - still water with a slow swell."""
    a = cv.a
    for d in range(depth):
        src = waterline - 1 - int(d * squash)
        dst = waterline + d
        if dst >= H:
            break
        src = max(0, src)
        k = d // rows
        off = int(round(amp * min(1.0, 0.35 + d / 14) * math.sin(TAU * (t + k * 0.23))))
        a[dst] = np.roll(a[src], off, axis=0)
    if table is not None:
        seg = a[waterline:waterline + depth]
        a[waterline:waterline + depth] = remap(seg, table)


def glints(cv, t, f, n, region, c, seed=0, length=(2, 4), frames=48):
    """Short horizontal light dashes on water that come and go (each one lives a third of the loop)."""
    x0, y0, x1, y1 = region
    for i in range(n):
        ph = hashf(seed, i, 1)
        life = (t + ph) % 1.0
        if life > 0.34:
            continue
        x = x0 + hashi(x1 - x0 + 1, seed, i, 2)
        y = y0 + hashi(y1 - y0 + 1, seed, i, 3)
        ln = length[0] + hashi(length[1] - length[0] + 1, seed, i, 4)
        if life < 0.06 or life > 0.28:
            ln = max(1, ln - 2)
        cv.h(x, min(x1, x + ln - 1), y, c)


def stars(cv, f, n, region, cols, seed=0, avoid=None, frames=48):
    """Fixed stars; a few twinkle (two-step) on their own beat. cols = (dim, mid, bright)."""
    x0, y0, x1, y1 = region
    for i in range(n):
        x = x0 + hashi(x1 - x0 + 1, seed, i, 1)
        y = y0 + hashi(y1 - y0 + 1, seed, i, 2)
        if avoid is not None and avoid[y, x]:
            continue
        kind = hashf(seed, i, 3)
        if kind < 0.55:
            cv.px(x, y, cols[0])
        elif kind < 0.86:
            beat = (f + hashi(frames, seed, i, 4)) % frames
            cv.px(x, y, cols[1] if beat > 6 else cols[0])
        else:
            beat = (f + hashi(frames, seed, i, 5)) % frames
            cv.px(x, y, cols[2])
            if beat < 8:
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    if avoid is None or (0 <= y + dy < H and 0 <= x + dx < W and not avoid[y + dy, x + dx]):
                        cv.px(x + dx, y + dy, cols[1] if 2 <= beat < 6 else cols[0])


def cloud(cx, cy, w, seed=0):
    """A cumulus mask: a flat base with a few humps of different size on top."""
    m = none()
    n = max(2, w // 4)
    for i in range(n):
        u = (i + 0.5) / n
        r = 1.5 + (w / 7) * math.sin(math.pi * u) * (0.75 + 0.5 * hashf(seed, i))
        x = cx - w / 2 + u * w
        m |= ell(x, cy - r * 0.55, r + 1.2, r)
    m &= Y <= cy
    m |= rect(int(cx - w / 2) + 1, cy, int(cx + w / 2) - 1, cy)
    return m


def pine(cv, x, base, h, dark, mid, lit=None, light=-1):
    """A fir: trunk pixel, stacked tiers that widen downwards, the light side picked out in mid/lit."""
    tiers = max(2, h // 4)
    top = base - h
    cv.v(x, base - 1, base, dark)
    for k in range(tiers):
        y0 = top + int(k * (h - 2) / tiers)
        y1 = top + int((k + 1) * (h - 2) / tiers) + 1
        for y in range(y0, y1 + 1):
            half = int((y - y0) * (1.0 + 0.9 * k / tiers) * 0.8) + (1 if k else 0)
            half = min(half, 1 + h // 3)
            cv.h(x - half, x + half, y, dark)
            if half >= 1:
                s = x + light * half
                e = x + light * max(0, half - 1 - k // 2)
                cv.h(min(s, e), max(s, e), y, mid)
                if lit is not None and y == y0 + 1 and half >= 2:
                    cv.px(x + light * half, y, lit)
    cv.px(x, top - 1, dark)


def flick(f, pattern):
    return pattern[f % len(pattern)]


# ---- export ----

UNIT = 8          # art pixels per cloak pixel
TEX_SCALE = 2     # texture pixels per art pixel -> 1024 x 512, 16 texels per cloak pixel


def to_texture(art, u=UNIT):
    """Outside art (H x W x 3) -> the 64 x 32 cloak layout at UNIT px per cloak pixel: the scene on the
    outside, a dim mirrored copy on the inside, edges that carry on the border rows and columns."""
    tex = np.zeros((32 * u, 64 * u, 3), np.uint8)
    tex[u:17 * u, u:11 * u] = art
    dim = lambda a, k: (a.astype(np.float32) * k).astype(np.uint8)
    tex[u:17 * u, 12 * u:22 * u] = dim(art[:, ::-1], 0.42)
    tex[u:17 * u, 0:u] = dim(np.repeat(art[:, :1], u, axis=1), 0.78)            # left edge
    tex[u:17 * u, 11 * u:12 * u] = dim(np.repeat(art[:, -1:], u, axis=1), 0.78)  # right edge
    tex[0:u, u:11 * u] = dim(np.repeat(art[:1], u, axis=0), 0.88)                # top edge
    tex[0:u, 11 * u:21 * u] = dim(np.repeat(art[-1:], u, axis=0), 0.7)           # bottom edge
    return tex


def save_gif(frames, path, delay, scale=1):
    """Exact-palette GIF (pixel art has few colours: no quantiser, no dither)."""
    stack = np.stack(frames)
    flat = stack.reshape(-1, 3)
    colours, inverse = np.unique(flat, axis=0, return_inverse=True)
    if len(colours) > 256:
        raise ValueError(f"{path}: {len(colours)} colours")
    idx = inverse.reshape(stack.shape[:3]).astype(np.uint8)
    palette = np.zeros((256, 3), np.uint8)
    palette[:len(colours)] = colours
    ims = []
    for i in range(len(frames)):
        im = Image.fromarray(idx[i], "P")
        im.putpalette(palette.tobytes())
        if scale != 1:
            im = im.resize((im.width * scale, im.height * scale), Image.NEAREST)
        ims.append(im)
    ims[0].save(path, save_all=True, append_images=ims[1:], duration=delay, loop=0, disposal=1, optimize=False)
    return len(colours)


# ---- scenery pieces ----

def peak(cv, cx, top, wl, wr, base, lit, shade, light=1, seed=0, snow=None, streak=None, lean=0.2):
    """One mountain: jagged flanks, a ridge line that wanders down from the summit and splits the lit
    face from the shaded one. snow = (lit, shade, depth); streak = (colour on lit face, colour on shade face).
    light = +1: the right face is lit. Returns the mountain's mask."""
    m = none()
    R = np.full(H, cx)
    rx = cx
    span = max(1, base - top)
    for y in range(max(0, top), min(H, base + 1)):
        d = y - top
        xl = cx - int(round(d * wl / span)) - hashi(2, seed, y // 2, 1)
        xr = cx + int(round(d * wr / span)) + hashi(2, seed, y // 2, 2)
        m[y, max(0, xl):max(0, min(W, xr + 1))] = True
        if d and d % 2 == 0:
            r = hashf(seed, d // 2, 3)
            rx += (-light if r < 0.3 + lean else (light if r > 0.86 else 0))
        R[y] = rx
    side = (X - R[:, None]) * light
    litm = m & (side >= 0)
    shm = m & ~litm
    cv.fill(litm, lit).fill(shm, shade)
    if streak is not None:
        for i in range(2 + span // 9):
            y0 = top + 5 + i * 7 + hashi(3, seed, i, 5)
            ln = 4 + hashi(5, seed, i, 6) + i
            for k in range(ln):                       # gullies running down each face, away from the ridge
                y = y0 + k
                if not 0 <= y < H:
                    break
                for sgn, c, region in ((1, streak[0], litm), (-1, streak[1], shm)):
                    x = R[y0] + sgn * light * (2 + k // 2 + i)
                    if 0 <= x < W and region[y, x]:
                        cv.px(x, y, c)
    if snow is not None:
        teeth = np.array([hashi(4, seed, x // 2, 7) + (2 if (x // 3) % 3 == 0 else 0) for x in range(W)])
        sm = m & (Y <= top + snow[2] + teeth[None, :] - np.abs(X - cx) // 3)
        cv.fill(sm & litm, snow[0]).fill(sm & shm, snow[1])
    return m


def water_table(colours, tint, k=0.35, palette=None):
    """Colour swap for a reflection: every colour pulled towards the water tint, then put back on the palette."""
    palette = list(palette or colours)
    src = np.array(list(colours), float)[None]
    mixed = src * (1 - k) + np.array(tint, float) * k
    out = snap(mixed, palette)[0]
    return {tuple(int(v) for v in s): tuple(int(v) for v in o) for s, o in zip(src[0], out)}


def tile(m, period):
    """Repeats what is in the first `period` columns across the canvas."""
    out = none()
    for k in range(0, W, period):
        out[:, k:k + period] = m[:, :min(period, W - k)]
    return out


def scroll(m, t, period, turns=1, direction=1):
    """A layer that drifts sideways by whole pixels and loops: `turns` periods per loop. The layer is what
    stands in the first `period` columns, repeated across the canvas."""
    period = min(period, W)
    off = direction * (int(round(t * period * turns)) % period)
    rolled = np.roll(m[:, :period], off, axis=1)
    out = none()
    for k in range(0, W, period):
        out[:, k:k + period] = rolled[:, :min(period, W - k)]
    return out
