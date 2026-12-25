#!/usr/bin/env python3
"""Pixel-art sprites of the hand and foot effects (cosmetics/aura/LimbEffects), painted at 16 x 16 and scaled up by
aura_pixel_art.py into atlas sub-cells 21..50. All white with alpha (the game tints them per quad), nested sprites share
one centre line so a smaller one sits exactly inside its bigger one:

    flame tongue, 4 frames x 4 layers (outer, mid, inner, core)      21..36  (core has 4 frames too)
    ice spikes (3) + a thin highlight + a snowflake                  37..41
    lightning bolts (3, wide) + their bright cores (3)               42..47
    smoke puffs (2), a leaf, wind arcs                               48..52

    python3 tools/cosmetics/limb_fx_art.py        # contact sheet to /tmp/limb_fx_sprites.png
"""
import math

import numpy as np

from PIL import Image

N = 16


def _grey(v):
    b = int(round(max(0.0, min(1.0, v)) * 255))
    return (b, b, b, 255)


def _empty():
    return np.zeros((N, N, 4), dtype=np.uint8)


# ---- flame tongues ----
# frame: (lean, curl, curl phase, tip rows, base half width, fork)
FRAMES = [
    (1.2, 2.2, 0.0, 16, 5.0, None),
    (3.0, 1.6, 1.6, 16, 4.6, (-3.6, 6)),
    (-3.0, 2.0, 3.2, 16, 5.0, None),
    (-0.6, -2.2, 0.8, 15, 5.4, (3.8, 5)),
]
# per layer: width factor, height factor, lift (rows the layer's base stands above the tongue's)
LAYERS = [(1.0, 1.0), (0.72, 0.8), (0.46, 0.58), (0.26, 0.38)]


def flame(frame, layer):
    lean, curl, ph, rows, bw, fork = FRAMES[frame]
    wf, hf = LAYERS[layer]
    a = _empty()
    height = rows * hf
    for y in range(N):
        t = (N - 1 - y + 0.5) / height  # 0 at the bottom edge, 1 at the tip
        if t >= 1.0:
            continue
        # a bulging base that tapers in a concave curve to the tip
        hw = bw * wf * (1 - t) ** 1.25 * (0.8 + 0.55 * (1 - t))
        cx = 7.5 + lean * t ** 1.5 + curl * math.sin(2.4 * t + ph) * t
        if layer == 0 and t > 0.8:
            hw *= 0.9
        for x in range(N):
            d = abs(x + 0.5 - cx)
            if d <= hw + 0.1 or (t < 0.06 and d <= hw + 0.6):
                a[y, x] = _grey(1.0)
        # a second tip licking out beside the first
        if fork is not None:
            off, at = fork
            ft = (N - 1 - y + 0.5 - at * hf) / (max(3.0, rows * 0.45) * hf)
            if 0 < ft < 1:
                fhw = 2.0 * wf * (1 - ft) ** 0.9
                fcx = cx + off * (0.35 + 0.65 * ft * 0.0) + off * 0.25 * ft
                for x in range(N):
                    if abs(x + 0.5 - fcx) <= fhw:
                        a[y, x] = _grey(1.0)
    return a


# ---- ice ----

def _spike(width, tip, kink=0.0, branch=None):
    """A faceted crystal spike pointing up: a light left facet, a ridge, a dark right facet."""
    a = _empty()
    for y in range(N):
        t = (N - 1 - y + 0.5) / tip
        if t >= 1:
            continue
        hw = width * (1 - t) ** 0.8 / 2 + 0.35
        cx = 7.5 + kink * t
        for x in range(N):
            d = x + 0.5 - cx
            if abs(d) <= hw:
                v = 1.0 if d < -0.4 * hw else 0.8 if d < 0.25 * hw else 0.55
                if abs(d) > hw - 0.7 and hw > 1.4:
                    v = min(1.0, v + 0.12)
                a[y, x] = _grey(v)
    if branch is not None:
        side, at, size = branch
        for k in range(size):
            for w in range(max(1, 3 - k)):
                x = int(round(7.5 + kink * ((N - 1 - at) / tip) + side * (2 + k) - 0.5)) + side * 0
                y = N - 1 - at - k * 2
                for dy in (0, 1):
                    xx, yy = x + side * w * 0, y - dy
                    if 0 <= xx < N and 0 <= yy < N:
                        a[yy, xx] = _grey(0.9 if side < 0 else 0.6)
    return a


def spike(n):
    return [lambda: _spike(6.0, 16, 0.6), lambda: _spike(7.0, 13.5, -1.2, (1, 4, 3)), lambda: _spike(8.0, 9.5, 0.0)][n]()


def spike_hi():
    """A thin bright line down the left facet of a spike (tinted lighter, drawn over it)."""
    a = _empty()
    for y in range(3, 15):
        t = (N - 1 - y + 0.5) / 16
        x = int(round(7.5 + 0.6 * t - 1.6 * (1 - t) - 0.5))
        a[y, x] = _grey(1.0)
        if y > 8:
            a[y, x + 1] = _grey(0.85)
    return a


def snowflake():
    a = _empty()
    for k in range(-5, 6):
        for (x, y) in ((8 + k, 8), (8, 8 + k)):
            if 0 <= x < N and 0 <= y < N and abs(k) <= 4:
                a[y, x] = _grey(1.0 if abs(k) < 3 else 0.85)
    for k in range(-3, 4):
        for (x, y) in ((8 + k, 8 + k), (8 + k, 8 - k)):
            a[y, x] = _grey(0.75 if abs(k) > 1 else 1.0)
    for dx, dy in ((0, 0),):
        a[8, 8] = _grey(1.0)
    return a


# ---- lightning ----

BOLTS = [
    [8, 8, 9, 10, 10, 9, 8, 7, 7, 8, 9, 9, 8, 7, 7, 6],
    [7, 8, 8, 9, 10, 10, 9, 8, 7, 6, 6, 7, 8, 9, 9, 10],
    [9, 9, 8, 7, 7, 8, 9, 10, 10, 9, 8, 8, 7, 6, 6, 5],
]


def bolt(n, core=False):
    a = _empty()
    path = BOLTS[n]
    for row, cx in enumerate(path):
        y = N - 1 - row
        w = 1 if core else 3
        lo = cx - (w - 1) // 2 - (0 if core else 0)
        for x in range(lo, lo + w):
            a[y, x] = _grey(1.0)
        # a joint is as thick as the jump between the rows
        if row + 1 < len(path):
            prev, nxt = cx, path[row + 1]
            for x in range(min(prev, nxt), max(prev, nxt) + 1):
                if core and abs(x - nxt) > 0 and abs(x - prev) > 0:
                    continue
                for xx in range(x, x + (1 if core else 3)):
                    if 0 <= xx < N:
                        a[y, xx] = _grey(1.0)
    if not core:
        # a short fork
        for k in range(4):
            x, y = path[6] + 1 + k, N - 1 - 6 - k // 2 * 1 - (1 if k > 1 else 0)
            if 0 <= x < N and 0 <= y < N:
                a[y, x] = _grey(1.0)
    else:
        for k in range(4):
            x, y = path[6] + 1 + k, N - 1 - 6 - k // 2 * 1 - (1 if k > 1 else 0)
            if 0 <= x < N and 0 <= y < N:
                a[y, x] = _grey(1.0)
    return a


# ---- smoke, leaf, wind ----

def puff(n):
    import random
    rng = random.Random(40 + n)
    a = _empty()
    discs = [(8, 9, 5.2), (5.0, 10, 3.6), (11, 10.5, 3.8), (8, 5.5, 3.4)] if n == 0 else [(8, 9, 4.6), (4.5, 8.5, 3.2), (11.5, 8, 3.4), (7, 12, 3.4), (10, 12.5, 3.0)]
    for y in range(N):
        for x in range(N):
            f = max(1 - math.hypot(x + 0.5 - cx, y + 0.5 - cy) / r for cx, cy, r in discs)
            edge = f < 0.3
            if f > 0.0 and (not edge or (x + y) % 2 == 0 or f > 0.16):
                a[y, x] = _grey(0.78 + 0.22 * min(1.0, f * 1.6))
    return a


def leaf():
    a = _empty()
    for y in range(N):
        for x in range(N):
            # a leaf lying along the diagonal from bottom left to top right
            u = (x + 0.5 - 8 + (8 - y - 0.5)) / math.sqrt(2)   # along
            v = (x + 0.5 - 8 - (8 - y - 0.5)) / math.sqrt(2)   # across
            if abs(u) < 7.2 and abs(v) < 3.6 * (1 - (u / 7.4) ** 2) ** 0.7 + 0.3:
                shade = 0.95 if v < 0 else 0.7
                if abs(v) < 0.6:
                    shade = 0.55
                a[y, x] = _grey(shade)
    # a stalk
    a[13, 3] = a[14, 2] = _grey(0.5)
    return a


def swirl():
    """Three wind arcs round a ring, each thick in the middle and thin at both ends, lying flat."""
    a = _empty()
    for y in range(N):
        for x in range(N):
            dx, dy = x + 0.5 - 8, y + 0.5 - 8
            r, th = math.hypot(dx, dy), math.atan2(dy, dx)
            seg = (th % (2 * math.pi)) / (2 * math.pi) * 3
            f = seg - math.floor(seg)
            if f > 0.82:
                continue
            thick = math.sin(f / 0.82 * math.pi)
            ring = 5.9 + 0.7 * f
            if abs(r - ring) <= 0.55 + 1.25 * thick:
                a[y, x] = _grey(0.6 + 0.4 * thick)
    return a


def swoosh():
    """A wind streak: a thin tapered stroke curving from the bottom left to the top right."""
    a = _empty()
    for x in range(N):
        t = x / (N - 1)
        cy = 12.0 - 8.5 * t + 3.0 * math.sin(t * math.pi) * (1 - t * 0.4)
        th = 0.35 + 1.0 * math.sin(math.pi * t) ** 1.2
        for y in range(N):
            d = y + 0.5 - cy
            if abs(d) <= th:
                a[y, x] = _grey(1.0 if d < 0 else 0.7)
    return a


def sprites():
    """In atlas order from sub-cell 21."""
    out = [lambda f=f, l=l: flame(f, l) for l in range(4) for f in range(len(FRAMES))]
    out += [lambda n=n: spike(n) for n in range(3)] + [spike_hi, snowflake]
    out += [lambda n=n: bolt(n) for n in range(3)] + [lambda n=n: bolt(n, True) for n in range(3)]
    out += [lambda: puff(0), lambda: puff(1), leaf, swirl, swoosh]
    return out


def contact():
    sheet = Image.new("RGBA", (N * 8 * 8 + 10, N * 8 * 4 + 10), (40, 44, 60, 255))
    cols = [(200, 40, 14), (255, 110, 20), (255, 200, 50), (255, 245, 190)]
    fl = len(FRAMES)
    for f in range(fl):
        tile = Image.new("RGBA", (N, N), (0, 0, 0, 0))
        for l in range(4):
            px = flame(f, l).copy()
            px[..., :3] = cols[l]
            tile.alpha_composite(Image.fromarray(px, "RGBA"))
        sheet.alpha_composite(tile.resize((N * 8, N * 8), Image.NEAREST), (10 + f * N * 8, 10))
    for i, make in enumerate(sprites()[16:]):
        px = make().copy()
        px[..., :3] = (150, 220, 255) if i < 5 else (255, 240, 120) if i < 11 else (190, 120, 255) if i < 13 else (120, 230, 120)
        px[..., :3] = (px[..., :3] * (np.asarray(make())[..., :3] / 255.0)).astype(np.uint8)
        im = Image.fromarray(px, "RGBA").resize((N * 8, N * 8), Image.NEAREST)
        sheet.alpha_composite(im, (10 + (i % 8) * N * 8, 10 + (1 + i // 8) * N * 8))
    return sheet


if __name__ == "__main__":
    contact().save("/tmp/limb_fx_sprites.png")
    print("ok")
