#!/usr/bin/env python3
"""Renders the black & white HD cloaks: one central motif each, minimal, finely drawn, animated.

    python3 tools/cosmetics/scenery/make_bw_cloaks.py [name ...]     (all when none given)

Not pixel art: every frame is drawn at three times the texture resolution (480 x 768 for the outside) and
scaled down once with LANCZOS, so lines stay sharp and smooth at 1024 x 512. Greys only. Three cloaks are
white on black, two are black ink on white. 96 frames, 60 ms, every motion a function of the loop phase.
Written to server/cosmetics-seed/capes/<name>.gif, previews in build/cape-previews/scenery/.
"""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
OUT = ROOT / "server/cosmetics-seed/capes"
PREVIEW = ROOT / "build/cape-previews/scenery"
FRAMES = 96
DELAY_MS = 60
TS = 16                         # texels per cloak pixel
FW, FH = 10 * TS, 16 * TS       # outside face: 160 x 256
SS = 3
W, H = FW * SS, FH * SS
TAU = math.tau
# u: -1 .. 1 across the cloak, v: -1.6 .. 1.6 down it
V, U = np.mgrid[0:H, 0:W].astype(np.float32)
U = (U + 0.5) / W * 2 - 1
V = ((V + 0.5) / H * 2 - 1) * 1.6
PX = 2.0 / W                    # one supersample pixel in u units


def sm(x):
    x = np.clip(x, 0, 1)
    return x * x * (3 - 2 * x)


def ease(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


ZOOM = [1.0]                    # set while a motif is drawn in scaled coordinates, so edges stay one pixel soft


def line(d, w):
    """Coverage of a stroke of half-width w around the zero set of a distance field."""
    return np.clip((w - np.abs(d)) * ZOOM[0] / PX + 0.5, 0, 1)


def fill(d):
    return np.clip(-d * ZOOM[0] / PX + 0.5, 0, 1)


def noise(seed, blur, size=(H, W)):
    r = np.random.default_rng(seed).random(size).astype(np.float32)
    im = Image.fromarray((r * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(blur))
    a = np.asarray(im, np.float32)
    return (a - a.min()) / max(1e-6, a.max() - a.min())


def rot(x, y, a):
    c, s = math.cos(a), math.sin(a)
    return x * c + y * s, -x * s + y * c


def seg(x, y, ax, ay, bx, by):
    """Distance to a segment and the position along it (0..1)."""
    dx, dy = bx - ax, by - ay
    h = np.clip(((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy), 0, 1)
    return np.hypot(x - ax - dx * h, y - ay - dy * h), h


# ============================================================ 1  moon phases (dark)

def make_moon():
    R = 0.64
    cx, cy = 0.0, -0.18
    x, y = (U - cx) / R, (V - cy) / R
    r2 = x * x + y * y
    disc = fill((np.sqrt(r2) - 1) * R)
    z = np.sqrt(np.clip(1 - r2, 0, 1))
    rng = np.random.default_rng(11)
    height = np.zeros_like(U)
    for i in range(150):                                   # craters: bowl + raised rim, many small, few large
        a, rr = rng.uniform(0, TAU), math.sqrt(rng.uniform(0, 0.92))
        px, py = rr * math.cos(a), rr * math.sin(a)
        cr = 0.012 + 0.11 * rng.random() ** 6
        fore = math.sqrt(max(0.05, 1 - rr * rr))           # craters near the limb are squashed
        ux, uy = (px / rr, py / rr) if rr > 1e-3 else (1.0, 0.0)
        along = (x - px) * ux + (y - py) * uy
        across = -(x - px) * uy + (y - py) * ux
        d = np.hypot(along / fore, across) / cr
        m = d < 1.6
        dd = d[m]
        height[m] += cr * (-0.5 * np.clip(1 - dd * dd, 0, 1) ** 1.5 + 0.16 * np.exp(-((dd - 1.05) / 0.22) ** 2))
    height += 0.012 * (noise(3, 5) - 0.5) + 0.006 * (noise(4, 1.5) - 0.5)
    gy, gx = np.gradient(height, PX / R)
    k = 0.9
    nx, ny, nz = x - k * gx, y - k * gy, z
    ln = np.sqrt(nx * nx + ny * ny + nz * nz) + 1e-6
    nx, ny, nz = nx / ln, ny / ln, nz / ln
    maria = sm((noise(7, 34) - 0.47) * 6) * 0.42 + sm((noise(8, 16) - 0.55) * 5) * 0.16
    albedo = np.clip(0.93 - maria + 0.07 * (noise(9, 2.5) - 0.5), 0.3, 1)
    rays = np.zeros_like(U)                                # one young crater with a ray system
    rx, ry = x - 0.28, y - 0.42
    ang = np.arctan2(ry, rx)
    rr_ = np.hypot(rx, ry)
    rays = np.clip(np.sin(ang * 11 + 3 * np.sin(ang * 3)) - 0.55, 0, 1) * np.exp(-rr_ * 5.5) * 1.3
    albedo = np.clip(albedo + rays * 0.35, 0, 1.05)
    star_rng = np.random.default_rng(5)
    stars = [(star_rng.uniform(-0.95, 0.95), star_rng.uniform(-1.55, 1.55), star_rng.uniform(0.004, 0.011), star_rng.random()) for _ in range(46)]
    stars = [s for s in stars if math.hypot(s[0] - cx, s[1] - cy) > R + 0.08 and not (0.98 < s[1] < 1.3)]
    icons_y = 1.14

    def frame(t):
        phi = TAU * t
        lx, lz = math.sin(phi), math.cos(phi)
        lam = np.clip(nx * lx + nz * lz + ny * -0.12, 0, 1)
        lit = np.sqrt(lam) * 0.72 + lam * 0.28              # the moon is flatter than a matte ball
        img = disc * np.clip(albedo * lit * 1.12 + albedo * 0.05, 0, 1)  # plus a breath of earthshine
        img += line((np.sqrt(r2) - 1) * R - 0.006, 0.0022) * 0.16
        for sx, sy, sr, ph in stars:
            b = 0.45 + 0.35 * math.sin(TAU * (t * 2 + ph))
            img = np.maximum(img, fill(np.hypot(U - sx, V - sy) - sr) * b)
        # the cycle in small: nine phase marks, the current one picked out
        for i in range(9):
            ix = -0.72 + i * 0.18
            dx_, dy_ = (U - ix) / 0.052, (V - icons_y) / 0.052
            dd = np.hypot(dx_, dy_)
            zz = np.sqrt(np.clip(1 - dd * dd, 0, 1))
            p = TAU * i / 8
            li = (dx_ * math.sin(p) + zz * math.cos(p)) > 0
            mark = fill((dd - 1) * 0.052)
            near = 1 - min(abs(t * 8 - i), abs(t * 8 - i + 8), abs(t * 8 - i - 8))
            near = max(0.0, near)
            img = np.maximum(img, mark * np.where(li, 0.42 + 0.58 * near, 0.07))
            img = np.maximum(img, line((dd - 1) * 0.052, 0.0022) * (0.3 + 0.5 * near))
            if near > 0:
                img = np.maximum(img, fill(np.hypot(U - ix, V - icons_y - 0.105) - 0.011) * near)
        img = np.maximum(img, line(V - (icons_y - 0.16), 0.0018) * (np.abs(U) < 0.8) * 0.22)
        return img
    return frame, False


# ============================================================ 2  rose (dark)

def make_rose():
    NP_ = 30
    GA = math.radians(137.508)
    cx, cy = 0.0, -0.36
    grain = noise(21, 1.2)

    def leaf(img, x, y, ang, ln, wd, tone):
        lx, ly = rot(x, y, ang)
        u = lx / ln
        half = wd * np.clip(np.sin(np.clip(u, 0, 1) * math.pi), 0, 1) ** 0.8 * (1 - 0.35 * np.clip(u, 0, 1))
        d = np.abs(ly) - half
        inside = fill(np.where((u > 0) & (u < 1), d, 1.0))
        vein = line(ly, 0.004) + line(np.abs(ly) - (u * 0.7 % 0.11) * 0.9, 0.0028) * 0.7
        shade = tone * (0.55 + 0.45 * np.clip(-ly / (half + 1e-3) * 0.5 + 0.5, 0, 1))
        body = shade * (1 - np.clip(vein, 0, 1) * 0.75)
        img = img * (1 - inside) + body * inside
        img = np.maximum(img * (1 - line(np.where((u > 0) & (u < 1), d, 1.0), 0.004)), 0)
        return img

    def frame(t):
        b = 0.5 - 0.5 * math.cos(TAU * t)                   # bud -> full bloom -> bud
        b = ease(b)
        psi = 0.30 * math.sin(TAU * t)
        x, y = rot(U - cx, V - cy, psi)
        img = np.zeros_like(U)
        # stem and two leaves behind the bloom
        sd, sh = seg(U, V, cx + 0.02, cy + 0.2, cx - 0.06, 1.7)
        img = np.maximum(img, line(sd, 0.02) * (0.34 + 0.2 * np.clip((U - cx + 0.04) / 0.04, -1, 1)))
        img = leaf(img, U - (cx - 0.02), V - (cy + 0.78), math.radians(-28 - 6 * b), 0.46, 0.13, 0.5)
        img = leaf(img, U - (cx - 0.04), V - (cy + 1.02), math.radians(205 + 6 * b), 0.4, 0.115, 0.42)
        scale = 0.74 + 0.36 * b
        for k in range(NP_ - 1, -1, -1):                    # outer petals first, the heart last
            f = k / (NP_ - 1)
            th = k * GA
            rk = (0.012 + 0.60 * f ** 0.62 * (0.42 + 0.58 * b)) * 0.62 * scale / 0.62 * 0.62
            sk = (0.085 + 0.36 * f ** 0.8) * scale
            lx, ly = rot(x, y, th)                           # petal frame: +lx points outward
            a_, b_ = sk * 0.62, sk * 0.86                    # radial half-length, half-width
            ex = (lx - rk) / a_
            ey = ly / b_
            dd = np.sqrt(ex * ex + ey * ey)                  # 0 at the petal's centre, 1 on its rim
            # a notch at the tip and a pinch at the base turn the ellipse into a petal
            dd = dd * (1 + 0.10 * np.exp(-(ey / 0.22) ** 2) * (ex > 0)) + 0.16 * np.clip(-ex, 0, 1) * np.abs(ey)
            inside = np.clip((1 - dd) * a_ / PX + 0.5, 0, 1)
            if not inside.any():
                continue
            cup = np.clip(ex * 0.5 + 0.5, 0, 1)              # dark where it comes out from under the inner petals
            tone = 0.14 + 0.62 * cup ** 1.5
            lip = np.exp(-((dd - 0.90) / 0.075) ** 2) * (0.45 + 0.4 * cup)      # the curled, lit rim
            fold = np.exp(-((dd - 0.62) / 0.05) ** 2) * 0.10 * cup
            # engraving: fine lines that follow the petal, heavier in the shadow
            hatch = 0.5 + 0.5 * np.sin(dd * (38 + 10 * f) + ey * 3)
            tone = tone * (1 - (0.55 * (1 - cup) + 0.10) * sm((hatch - 0.45) * 4)) + lip + fold
            tone = tone * (0.88 + 0.24 * grain) * (0.62 + 0.38 * f ** 0.5 + 0.1 * (1 - f))
            tone = np.clip(tone, 0, 1) * (1 - sm((dd - 0.955) / 0.045))          # a dark keyline at the edge
            img = img * (1 - inside) + tone * inside
        return np.clip(img, 0, 1)
    return frame, False


# ============================================================ 3  sigils (dark)

def make_sigils():
    cx, cy = 0.0, -0.2
    x, y = U - cx, V - cy
    R = 0.5

    def ngon(n, r, a0):
        ang = np.arctan2(y, x) - a0
        k = TAU / n
        return np.hypot(x, y) * np.cos((ang + k / 2) % k - k / 2) - r

    shapes = [
        np.hypot(x, y) - R,                                               # ring
        ngon(3, R * 0.56, -math.pi / 2),                                  # triangle, point up
        (np.abs(x) + np.abs(y)) * 0.7071 - R * 0.74,                      # diamond
        ngon(6, R * 0.88, 0),                                             # hexagon
        (np.abs(x) ** 0.62 + np.abs(y) ** 0.62) ** (1 / 0.62) * 0.9 - R * 1.02,   # four-point star
        np.maximum(np.hypot(x, y) - R, -(np.hypot(x - 0.2, y + 0.06) - R * 0.84)),  # crescent
    ]
    n = len(shapes)
    ring_r = np.hypot(x, y)
    ang = np.arctan2(y, x)

    def frame(t):
        s = t * n
        i = int(s) % n
        u = s - int(s)
        m = ease((u - 0.58) / 0.42)                         # hold, then run into the next sign
        d = shapes[i] * (1 - m) + shapes[(i + 1) % n] * m
        gy, gx = np.gradient(d, PX)
        d = d / np.maximum(0.35, np.hypot(gx, gy))           # keep the stroke one width while it morphs
        flash = math.sin(math.pi * m) if 0 < m < 1 else 0.0
        img = fill(d) * (0.07 + 0.10 * flash)
        img = np.maximum(img, line(d, 0.017) * 1.0)
        img = np.maximum(img, line(d + 0.07, 0.005) * (0.55 - 0.3 * flash))
        img = np.maximum(img, line(d - 0.055, 0.003) * (0.22 + 0.5 * flash))
        img = np.maximum(img, fill(ring_r - 0.022) * (1 - flash))
        # dial around it: a hairline, ticks that creep round, a pointer at the current sign
        img = np.maximum(img, line(ring_r - 0.80, 0.0028) * 0.5)
        ta = (ang + TAU * t / 12) % (TAU / 72)
        tick = line((ta - TAU / 144) * ring_r, 0.003) * (ring_r > 0.83) * (ring_r < 0.87)
        long_ = line(((ang + TAU * t / 12) % (TAU / 12) - TAU / 24) * ring_r, 0.0045) * (ring_r > 0.83) * (ring_r < 0.905)
        img = np.maximum(img, np.maximum(tick * 0.4, long_ * 0.75))
        for k in range(n):                                  # six marks under the dial
            mx = (k - (n - 1) / 2) * 0.13
            on = 1.0 if k == i else 0.0
            if k == (i + 1) % n:
                on = m
            elif k == i:
                on = 1 - m
            dd = np.hypot(U - mx, V - 1.17)
            img = np.maximum(img, line(dd - 0.026, 0.003) * 0.5)
            img = np.maximum(img, fill(dd - 0.017) * on)
        return np.clip(img, 0, 1)
    return frame, False


# ============================================================ 4  hourglass (light: ink on white)

def make_hourglass():
    cx, cy = 0.0, -0.12
    HB, CAP = 0.86, 0.075                                  # half body height, cap thickness
    stip = np.random.default_rng(31).random((H, W)).astype(np.float32)
    stip2 = noise(32, 0.8)
    GAP = 0.2
    TOP0, NECK = 0.80, 0.045

    def width(yy):
        a = np.clip(np.abs(yy) / HB, 0, 1)
        return 0.05 + 0.47 * np.sin(a * math.pi / 2) ** 1.25

    def frame(t):
        fall = min(1.0, t / 0.80)
        flip = ease((t - 0.82) / 0.18)
        Z = 0.78
        ZOOM[0] = Z
        x, y = rot((U - cx) / Z, (V - cy) / Z, math.pi * flip)
        w = width(y)
        inside = (np.abs(x) < w - 0.012) & (np.abs(y) < HB - 0.02)
        ink = np.zeros_like(U)
        # glass: outline, a second hairline inside, highlights
        dg = np.abs(x) - w
        body = np.abs(y) < HB
        ink = np.maximum(ink, line(dg, 0.011) * body)
        ink = np.maximum(ink, line(dg + 0.035, 0.0028) * body * (np.abs(y) > 0.12) * 0.55)
        hl = line(dg + 0.085, 0.004) * (x * np.sign(y) > 0) * (np.abs(np.abs(y) - 0.5) < 0.2) * 0.5
        ink = np.maximum(ink, hl)
        # frame: caps with turned edges, two posts with a ring in the middle
        for sgn in (-1, 1):
            capd = np.maximum(np.abs(x) - 0.64, np.abs(y - sgn * (HB + CAP)) - CAP)
            cap = fill(capd)
            hatch = sm((np.sin((x + 0.6 * (y - sgn * (HB + CAP))) * 150) - 0.2) * 3) * (np.abs(y - sgn * (HB + CAP)) < CAP * 0.62)
            ink = np.maximum(ink, cap * (0.16 + 0.5 * hatch * (x * sgn < 0.25)))
            ink = np.maximum(ink, line(capd, 0.009))
            ink = np.maximum(ink, line(np.maximum(np.abs(x) - 0.69, np.abs(y - sgn * (HB + 2 * CAP + 0.02)) - 0.02), 0.007))
            px_ = sgn * 0.565
            postw = 0.022 + 0.014 * np.exp(-(y / 0.07) ** 2) + 0.01 * np.exp(-((np.abs(y) - 0.74) / 0.04) ** 2)
            pd = np.abs(x - px_) - postw
            ink = np.maximum(ink, line(pd, 0.007) * body)
            ink = np.maximum(ink, fill(pd) * body * 0.5 * (np.abs(x) - 0.565 > 0.004))
        # sand, in the glass's own frame: upper chamber is y < 0
        if flip > 0:                                       # turned over: the full chamber's air gap slides to the far end
            top_from, top_to = None, None
            lo = NECK + GAP * (1 - flip)
            hi = TOP0 - GAP * flip
            sand = inside & (y > lo) & (y < hi)
            stream = np.zeros_like(U)
        else:
            dip = 0.10 * math.sin(math.pi * fall)
            ys = -TOP0 + GAP + fall * (TOP0 - GAP - NECK)
            top = (y < -NECK) & (y > ys + dip * (1 - np.abs(x) / np.maximum(w, 1e-3)))
            heap = 0.13 * math.sin(math.pi * fall)
            yb = TOP0 - fall * (TOP0 - GAP - NECK)
            bot = (y > yb + heap * (np.abs(x) / np.maximum(w, 1e-3)) - heap * 0.5 * min(1.0, fall * 6)) & (y < TOP0)
            sand = inside & (top | bot)
            run = 1.0 if 0.005 < fall < 0.995 else 0.0
            grains = (np.sin((y - t * 9) * 95 + np.sin(y * 40) * 2) > -0.2)
            stream = line(x, 0.011) * (y > -NECK) * (y < yb) * grains * run
        dens = 0.80 - 0.25 * stip2
        ink = np.maximum(ink, np.where(sand, (stip < dens) * 0.92 + 0.06, 0))
        ink = np.maximum(ink, stream * 0.9)
        ZOOM[0] = 1.0
        # ground shadow: fine horizontal strokes under the stand (stays put while the glass turns)
        gx, gy = (U - cx) / Z, (V - cy) / Z - (HB + 2 * CAP + 0.14)
        sh = np.clip(1 - (gx / 0.75) ** 2 - (gy / 0.08) ** 2, 0, 1)
        ink = np.maximum(ink, sh * sm((np.sin(gy * 420) - 0.1) * 3) * 0.55 * (1 - 0.6 * math.sin(math.pi * flip)))
        return 1 - np.clip(ink, 0, 1) * 0.96
    return frame, True


# ============================================================ 5  geometry (light: ink on white)

def make_geometry():
    cx, cy = 0.0, -0.12
    S = int(1.9 / PX)                                      # the figure lives on a square, turned as a whole
    yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)
    x = (xx + 0.5) / S * 1.9 - 0.95
    y = (yy + 0.5) / S * 1.9 - 0.95
    R = 0.84
    elems = []                                              # (distance, position along the path 0..1, tracers, speed, weight)

    def circle(px, py, r, a0, n, sp, wt):
        d = np.hypot(x - px, y - py) - r
        s = ((np.arctan2(y - py, x - px) - a0) / TAU) % 1.0
        elems.append((d, s, n, sp, wt))

    def polygon(pts, n, sp, wt):
        segs = list(zip(pts, pts[1:] + pts[:1]))
        best = np.full_like(x, 9.0)
        par = np.zeros_like(x)
        for i, ((ax, ay), (bx, by)) in enumerate(segs):
            d, h = seg(x, y, ax, ay, bx, by)
            m = d < best
            best = np.where(m, d, best)
            par = np.where(m, (i + h) / len(segs), par)
        elems.append((best, par, n, sp, wt))

    circle(0, 0, R, 0, 6, 1, 1.0)
    circle(0, 0, R * 0.5, 0, 6, -1, 0.8)
    for k in range(6):                                      # six circles round the centre
        a = k * TAU / 6
        circle(R * 0.5 * math.cos(a), R * 0.5 * math.sin(a), R * 0.5, a, 1, 2, 0.8)
    for a0 in (-math.pi / 2, math.pi / 2):                  # two triangles: a hexagram
        polygon([(R * math.cos(a0 + j * TAU / 3), R * math.sin(a0 + j * TAU / 3)) for j in range(3)], 3, 1, 1.0)
    polygon([(R * 0.5774 * math.cos(math.pi / 6 + j * TAU / 6), R * 0.5774 * math.sin(math.pi / 6 + j * TAU / 6)) for j in range(6)], 6, -1, 0.9)
    spokes = np.full_like(x, 9.0)
    for j in range(3):
        a = j * TAU / 6
        d, _ = seg(x, y, -R * math.cos(a), -R * math.sin(a), R * math.cos(a), R * math.sin(a))
        spokes = np.minimum(spokes, d)
    rr = np.hypot(x, y)
    y0 = int((cy + 1.6) / 3.2 * H - S / 2)
    x0 = (W - S) // 2

    def frame(t):
        ink = line(spokes, 0.0022) * 0.45
        for d, s, n, sp, wt in elems:
            ph = (s * n - t * sp) % 1.0                                         # the pen: a swell of ink travelling along each line
            pen = np.sin(np.clip(ph / 0.34, 0, 1) * math.pi) ** 2
            ink = np.maximum(ink, line(d, 0.0034 + 0.0085 * wt * pen) * (0.78 + 0.22 * pen))
        for k in range(6):                                                      # nodes where the lines meet
            a = k * TAU / 6 + math.pi / 6
            for r_, sz in ((R, 0.022), (R * 0.5774, 0.014)):
                dd = np.hypot(x - r_ * math.cos(a - (math.pi / 6 if r_ == R else 0)), y - r_ * math.sin(a - (math.pi / 6 if r_ == R else 0)))
                ink = np.maximum(ink, fill(dd - sz))
                ink = ink * (1 - fill(dd - sz * 0.45))
        beat = 0.5 - 0.5 * math.cos(TAU * t * 3)
        ink = np.maximum(ink, fill(rr - 0.03 - 0.012 * beat))
        ink = np.maximum(ink, line(rr - 0.075 - 0.02 * beat, 0.003) * 0.7)
        ink = np.maximum(ink, line(rr - R - 0.05, 0.002) * 0.5)
        sq = Image.fromarray((np.clip(ink, 0, 1) * 255).astype(np.uint8)).rotate(60.0 * t, resample=Image.BICUBIC)
        full = np.zeros((H, W), np.float32)
        full[y0:y0 + S, x0:x0 + S] = np.asarray(sq, np.float32)[:, :W] / 255 if S > W else np.asarray(sq, np.float32) / 255
        # a small scale under the figure: a hairline with twelve ticks, one runner sliding along
        full = np.maximum(full, line(V - 1.2, 0.002) * (np.abs(U) < 0.62) * 0.6)
        tick = line(((U + 0.62) % (1.24 / 12)) - 0.002, 0.0024) * (np.abs(U) <= 0.625) * (V > 1.2) * (V < 1.235)
        full = np.maximum(full, tick * 0.6)
        rx = 0.62 * math.cos(TAU * t)
        full = np.maximum(full, fill(np.hypot(U - rx, V - 1.2) - 0.016))
        return 1 - np.clip(full, 0, 1) * 0.96
    return frame, True


CLOAKS = {
    "bw_moon": make_moon, "bw_rose": make_rose, "bw_sigils": make_sigils,
    "bw_hourglass": make_hourglass, "bw_geometry": make_geometry,
}


def to_texture(face, light):
    """160 x 256 grey outside -> 1024 x 512 cloak texture: dim mirrored inside, edges that carry on the border."""
    u = TS
    tex = np.zeros((32 * u, 64 * u), np.float32)
    tex[u:17 * u, u:11 * u] = face
    tex[u:17 * u, 12 * u:22 * u] = face[:, ::-1] * (0.5 if light else 0.42)
    tex[u:17 * u, 0:u] = np.repeat(face[:, :1], u, axis=1) * 0.8
    tex[u:17 * u, 11 * u:12 * u] = np.repeat(face[:, -1:], u, axis=1) * 0.8
    tex[0:u, u:11 * u] = np.repeat(face[:1], u, axis=0) * 0.9
    tex[0:u, 11 * u:21 * u] = np.repeat(face[-1:], u, axis=0) * 0.72
    return tex


def render(name, only=None):
    frame, light = CLOAKS[name]()
    grey = bytes(v for i in range(256) for v in (i, i, i))
    ims, faces = [], []
    for f in (range(FRAMES) if only is None else only):
        a = np.clip(frame(f / FRAMES), 0, 1)
        if not light:
            a = a ** 0.92
        face = Image.fromarray((a * 255 + 0.5).astype(np.uint8)).resize((FW, FH), Image.LANCZOS)
        faces.append(face)
        if only is None:
            im = Image.fromarray((to_texture(np.asarray(face, np.float32), light) + 0.5).astype(np.uint8), "L").convert("P")
            im.putpalette(grey)
            ims.append(im)
    if only is not None:
        return faces
    OUT.mkdir(parents=True, exist_ok=True)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{name}.gif"
    ims[0].save(path, save_all=True, append_images=ims[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    prev = []
    for fc in faces:
        p = fc.resize((FW * 2, FH * 2), Image.LANCZOS).convert("P")
        p.putpalette(grey)
        prev.append(p)
    prev[0].save(PREVIEW / f"{name}.gif", save_all=True, append_images=prev[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    a0, a1, a2 = (np.asarray(faces[i], float) for i in (0, 1, FRAMES - 1))
    print(f"{name}: {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KB, seam {np.abs(a0 - a2).mean():.2f} / step {np.abs(a0 - a1).mean():.2f})")
    return [np.asarray(p.convert("L")) for p in prev]


def contact(done):
    pad = 10
    names = list(done)
    fw, fh = FW * 2, FH * 2
    sw, sh = FW, FH
    width = max(len(names) * (fw + pad) + pad, 10 * (sw + 6) + 2 * pad)
    sheet = np.full((fh + 2 * pad + len(names) * (sh + pad) + pad, width), 40, np.uint8)
    for i, n in enumerate(names):
        sheet[pad:pad + fh, pad + i * (fw + pad):pad + i * (fw + pad) + fw] = done[n][0 if n != "bw_rose" else FRAMES // 2]
    for i, n in enumerate(names):
        y = fh + 2 * pad + i * (sh + pad)
        for j in range(10):
            sheet[y:y + sh, pad + j * (sw + 6):pad + j * (sw + 6) + sw] = done[n][j * FRAMES // 10][::2, ::2]
    path = PREVIEW / "contact_sheet_bw.png"
    Image.fromarray(sheet).save(path)
    print("contact sheet:", path)


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] == "--look":
        PREVIEW.mkdir(parents=True, exist_ok=True)
        for n in args[1:] or CLOAKS:
            fs = render(n, only=(0, 20, 44, 68, 86))
            sheet = Image.new("L", (5 * (FW * 2 + 8), FH * 2), 40)
            for i, fc in enumerate(fs):
                sheet.paste(fc.resize((FW * 2, FH * 2), Image.LANCZOS), (i * (FW * 2 + 8), 0))
            sheet.save(PREVIEW / f"look_{n}.png")
            print(PREVIEW / f"look_{n}.png")
    else:
        done = {n: render(n) for n in (args or CLOAKS)}
        if not args:
            contact(done)
