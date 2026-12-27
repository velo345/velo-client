"""The second set of pixel wings: three black pairs, three white ones, leaves, flowers and an eagle. Same rules as designs.py."""
import math

import numpy as np

from kit import FRAMES, Wing, along, blank, done, grid, noise, pal, path, polygon, rgb, rim, solid, tone

TAU = 2 * math.pi


def wrap(v):
    v = np.mod(v, 1.0)
    return np.minimum(v, 1 - v)


def quill(w, h, root=1.2, open_=.5, tip=1.25, sharp=False):
    """A feather's outline and coordinates: (mask, x, y, s = 0..1 along it, q = -1..1 across it)."""
    x, y = grid(w, h)
    mid = h / 2
    end = (w - x) * .45 + .4 if sharp else np.sqrt(np.maximum(0, w - x)) * tip
    half = np.minimum(mid, np.minimum(root + x * open_, end))
    return np.abs(y - mid) < half, x, y, x / w, (y - mid) / mid


def shaded(mask, x, y, s, q, seed, base=.6, grain=.15, shaft=-.22):
    """The usual feather shading: lit upper vane, dark lower edge, a shaft."""
    h, w = mask.shape
    v = base - .22 * q - .08 * s + (noise(w, h, seed, 2) - .5) * grain
    v[rim(mask) & (q > 0)] -= .28
    v[(np.abs(q) < 1.2 / h) & (s < .78)] += shaft
    return np.clip(v, 0, .999)


def drift(m, bone, colours, w, h, at, falls, down=True, lit=.5, size=1):
    """Small things floating down (or up) past the wing. ``falls``: (column, frame offset) each."""
    c, g = blank(w, h)
    for i, (x0, off) in enumerate(falls):
        for f in range(FRAMES):
            k = (f + off) % FRAMES
            if k > 13:
                continue
            y0 = int((h - 2) * k / 13)
            y0 = y0 if down else h - 2 - y0
            x1 = min(w - 2, x0 + (0, 1, 1, 0)[(k // 2) % 4])
            col = colours[i % len(colours)]
            for dx, dy in ((0, 0), (1, 0) if k % 4 < 2 else (0, 1))[:size]:
                c[f, y0 + dy, x1 + dx] = [*col, 255]
                if lit:
                    g[f, y0 + dy, x1 + dx] = [*(col * lit), 255]
    m.card(bone, done(c, g), *at)


# ---- 11. Nightfall (black): long falcon feathers, a night sky drifts through them -----------------------------------------------
def nightfall():
    m = Wing("nightfall", "Nightfall Wings", "Cut out of the sky at midnight. The stars never noticed and kept on shining.", "#6a5cff", ms=110)
    night = pal("#06060c", "#0c0c16", "#141424", "#1f1f36", "#30304e")
    haze = pal("#17122e", "#221848", "#33226a")

    def feather(w, h, seed, shift):
        mask, x, y, s, q = quill(w, h, sharp=True)
        v = shaded(mask, x, y, s, q, seed, .5, .15, .25)
        n = noise(w + 16, h, seed + 50, 4, 16)
        r = np.random.RandomState(seed)
        stars = [(r.randint(2, w - 2), r.randint(0, h), r.randint(FRAMES), r.rand()) for _ in range(w // 4)]
        c, g = blank(w, h)
        for f in range(FRAMES):
            sky = np.stack([n[:, (i + f) % 16] for i in range(w)], 1)
            col = tone(v, night)
            cloud = (sky > .68) & ~rim(mask)
            col[cloud] = tone(np.clip((sky - .68) * 2.2, 0, .999), haze)[cloud]
            c[f, ..., :3] = col
            c[f][mask, 3] = 255
            g[f][cloud & mask, :3] = col[cloud & mask] * .30
            for sx, sy, off, big in stars:
                k = .5 + .5 * math.cos(TAU * (f - off) / FRAMES)
                if mask[sy, sx] and k > .25:
                    c[f, sy, sx, :3] = np.array([200, 205, 255]) * k + 55 * k
                    g[f, sy, sx, :3] = np.array([200, 210, 255]) * k * .9
                    if big > .6 and k > .85:
                        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                            if 0 <= sy + dy < h and mask[sy + dy, sx + dx]:
                                c[f, sy + dy, sx + dx, :3] = [130, 130, 215]
                                g[f, sy + dy, sx + dx, :3] = [80, 80, 160]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (5, 5, 2.4), solid(night, 7, .5), 2, .6, .7, (0, 0, 20))
    m.box(arm, (13, 3.4, 2.6), solid(night, 3, .7), 6.6, 5.4, .9, (0, 0, 44))
    m.box(arm, (7, 3, 2.4), solid(night, 5, .75), 13, 9.6, .9, (0, 0, 0))
    for i, (w, a) in enumerate(((21, 30), (25, 14), (26, -1), (24, -16), (21, -32))):
        b = m.bone(f"prime{i}", arm, (14, 9.5, .8), "y", .10 + .09 * i, .03, .22, i * .1)
        m.extrude(b, feather(w, 6, 20 + i, 0), 15.4 - i * 1.2, 10.4 - i * .5, 1.5 - i * .42, .9, (0, -2 * i, a), (0, 3))
    for i, (w, a) in enumerate(((20, -48), (18, -62), (15, -74), (11, -84))):
        b = m.bone(f"second{i}", arm, (9 - i * 2, 7 - i * 2, 0), "y", .42, .03, .22, .5 + i * .1)
        m.extrude(b, feather(w, 6, 30 + i, 0), 10 - i * 2.4, 8 - i * 2.2, -.6 - i * .3, .9, (0, 0, a), (0, 3))
    for i, (w, a) in enumerate(((12, 18), (12, -8), (12, -32), (10, -54))):
        m.extrude(arm, feather(w, 5, 40 + i, 0), 14.5 - i * 2.8, 10.4 - i * 1.9, 2.6 - i * .1, .8, (0, 0, a), (0, 2.5))
    return m


# ---- 12. Shadowveil (black): long plumes that hang down like a cloak, their ends dissolve into smoke -------------------------------------
def shadow():
    m = Wing("shadowveil", "Shadowveil Wings", "Worn like a cloak. Where it ends, nobody can say.", "#8a7cb8", ms=90)
    black = pal("#050507", "#0c0c11", "#16151d", "#24222e", "#3a3748")
    mist = pal("#2a2836", "#4a4660", "#7a7496")

    def plume(w, h, seed, late):
        """Solid at the root; towards the tip pixels break off and drift away."""
        x, y = grid(w, h)
        s, mid = x / w, h / 2
        q = (y - mid) / mid
        half = np.minimum(mid - .6, 1.4 + x * .4) * np.clip(1.25 - s * .75, 0, 1)
        body = np.abs(y - mid) < half
        v = shaded(body, x, y, s, q, seed, .55, .18, .22)
        n = noise(w + 16, h, seed + 9, 2, 16)
        c, g = blank(w, h)
        for f in range(FRAMES):
            sky = np.stack([n[:, (i - f) % 16] for i in range(w)], 1)       # moves outwards
            gone = np.clip((s - .52) / .5, 0, 1)
            mask = (np.abs(y - mid) < half + 1.0 * (s > .5)) & (sky > gone * .80 - .04) & (body | (sky > .6))
            c[f, ..., :3] = tone(v, black)
            loose = mask & (s > .60) & (sky < gone * .80 + .10)
            c[f][loose, :3] = tone(np.clip(gone, 0, .999), mist)[loose]
            c[f][mask, 3] = 255
            k = np.clip(1 - wrap(s * .6 + late - f / FRAMES) * 6, 0, 1)
            lit = mask & rim(body) & (q < 0) & (k > .4)
            c[f][lit, :3] = mist[1]
            g[f][loose, :3] = (mist[2] * .22)
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.16, amp=.02, hz=.2)
    m.box("root", (5, 6, 2.6), solid(black, 7, .5), 2, .4, .7, (0, 0, 24))
    m.box(arm, (15, 3.6, 2.8), solid(black, 3, .7), 6.6, 6.6, .9, (0, 0, 58))
    m.box(arm, (6, 3.2, 2.6), solid(black, 5, .75), 11.8, 12.6, .9, (0, 0, -12))
    for i, (w, a) in enumerate(((27, -26), (31, -44), (32, -58), (31, -69), (29, -79))):
        b = m.bone(f"prime{i}", arm, (12, 12, .8), "y", .10 + .08 * i, .035, .2, i * .12)
        m.card(b, plume(w, 7, 20 + i, i * .1), 13.6 - i * 1.3, 13 - i * .7, 1.7 - i * .4, (0, -2 * i, a), (0, 3.5), gap=.9)
    for i, (w, a) in enumerate(((25, -84), (21, -89), (17, -94))):
        b = m.bone(f"second{i}", arm, (6 - i, 7 - i * 2, 0), "y", .44, .03, .2, .5 + i * .1)
        m.card(b, plume(w, 7, 30 + i, .5 + i * .1), 7.6 - i * 2, 9 - i * 2.6, -.5 - i * .3, (0, 0, a), (0, 3.5), gap=.9)
    for i, (w, a) in enumerate(((14, -18), (14, -46), (13, -66), (11, -80))):
        x0, y0 = 12.6 - i * 2.4, 12.6 - i * 2.7
        mask, x, y, s, q = quill(w, 5)
        c, g = blank(w, 5)
        c[..., :3] = tone(shaded(mask, x, y, s, q, 40 + i, .72, .15), black)
        c[:, mask, 3] = 255
        m.extrude(arm, done(c, g), x0, y0, 2.6 - i * .1, .8, (0, 0, a), (0, 2.5))
    return m


# ---- 13. Midnight Morpho (black): a swallowtail, blue scales shimmer when the light crosses them --------------------------------------
def morpho():
    m = Wing("midnight_morpho", "Midnight Morpho Wings", "Black velvet at first glance. Then the light hits the scales.", "#2f7bff", ms=95)
    velvet = pal("#08070c", "#100f17", "#1b1924", "#2a2736")
    scales = pal("#0b1024", "#0f1a44", "#14348c", "#1e66dc", "#4cb4ff")

    def pane(w, h, outline, root, reach, seed, veins):
        mask = polygon(w, h, outline)
        x, y = grid(w, h)
        far = np.hypot(x - root[0], y - root[1]) / reach
        ang = np.arctan2(y - root[1], x - root[0])
        vein = np.zeros_like(mask)
        for a in veins:
            vein |= (np.abs(np.sin(ang - a)) * far * reach < .55) & (np.cos(ang - a) > 0) & (far > .16)
        edge = rim(mask, True)
        inner = mask & ~edge
        band = inner & ~vein & (far > .34) & (far < .80 + .05 * np.sin(ang * 14))
        r = np.random.RandomState(seed)
        n = noise(w, h, seed, 2)
        dots = inner & ~vein & (far > .88) & (np.mod(np.floor(ang * 9), 2) == 0)
        v = .45 + (n - .5) * .5
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = np.clip(1 - wrap((x * .8 + y) / 40 - f / FRAMES) * 4.5, 0, 1)
            e = np.clip(.34 - .35 * np.abs(far - .56) / .3 * .5 + .62 * k + (n - .5) * .25, 0, .999)
            col = tone(e, scales)
            c[f, ..., :3] = tone(np.clip(v, 0, .999), velvet)
            c[f][edge, :3] = velvet[0]
            c[f][vein, :3] = velvet[0]
            c[f][band, :3] = col[band]
            c[f][dots, :3] = [150, 176, 224]
            c[f][mask, 3] = 255
            g[f][band, :3] = (col * (.04 + .30 * k)[..., None])[band]
            g[f][dots, :3] = 20
        return done(c, g)

    up = pane(30, 24, [(0, 22), (3, 15), (9, 8), (17, 2), (25, 0), (30, 1), (29, 6), (26, 11), (24, 17), (18, 21), (9, 24), (0, 24)],
              (0, 23), 36, 3, (-.12, -.38, -.62, -.86, -1.12))
    down = pane(21, 28, [(0, 0), (9, 0), (17, 3), (21, 8), (19, 13), (16, 16), (16, 21), (18, 26), (16, 28), (13, 27), (12, 20), (8, 15), (3, 9), (0, 5)],
                (0, 1), 27, 5, (.18, .5, .82, 1.12))
    a = m.bone("upper", pivot=(1, 0, .8), axis="y", bend=.42, amp=.04, hz=.3)
    b = m.bone("lower", pivot=(1, -1, .2), axis="y", bend=.78, amp=.05, hz=.3, phase=.15)
    m.extrude(a, up, 1, 0, 1.2, .9, (0, 0, 4), (0, 23))
    m.extrude(b, down, 1, 1, 0, .8, (0, 0, 0), (0, 1))
    m.box("root", (3, 9, 2.4), solid(velvet, 3, .7), 1.4, -.3, .6, (0, 0, -8))
    drift(m, "root", [scales[3], scales[4]], 26, 24, (3, 10, 2.4), ((3, 0), (10, 9), (16, 4), (22, 12)), lit=.7)
    return m


# ---- 14. Empyrean (white): three slim wings on every side, light breathes out through them ---------------------------------------------
def empyrean():
    m = Wing("empyrean", "Empyrean Wings", "Six wings, one light. It breathes out through every feather.", "#e6dcff", ms=95)
    white = pal("#79749a", "#a19cc0", "#c6c1dc", "#e2deee", "#f4f2fa", "#ffffff")
    glow = rgb("#cbb8ff")

    def feather(w, h, seed, late):
        mask, x, y, s, q = quill(w, h, 1.0, .4, sharp=True)
        v = shaded(mask, x, y, s, q, seed, .72, .10, -.18)
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = np.floor(np.clip(1 - wrap(s * .55 + late - f / FRAMES) * 5, 0, 1) * 3) / 3
            col = tone(v, white)
            c[f, ..., :3] = col + (np.array([236, 226, 255]) - col) * (k * .7)[..., None]
            c[f][mask, 3] = 255
            g[f][mask, :3] = (glow * (k * .32)[..., None])[mask]
        return done(c, g)

    m.box("root", (4, 9, 2.6), solid(white, 7, .6), 1.8, .4, .6, (0, 0, 8))
    #         root     direction  length  z
    for j, (at, a, size, z) in enumerate((((2.5, 3.5), 66, 27, 1.6), ((3, .5), 12, 25, .5), ((2.5, -2.5), -46, 21, -.6))):
        b = m.bone(f"wing{j}", pivot=(at[0], at[1], z), axis="y", bend=.10 + .24 * j, amp=.05, hz=.24, phase=j * .22)
        r = math.radians(a)
        dx, dy = math.cos(r), math.sin(r)
        m.box(b, (size * .42, 2.4, 2.2), solid(white, 3 + j, .8), at[0] + dx * size * .2, at[1] + dy * size * .2, z, (0, 0, a))
        for i, (o, l, turn) in enumerate(((.36, .70, 6), (.30, .68, -9), (.22, .60, -24), (.13, .50, -40), (.05, .38, -56))):
            w = int(size * l)
            m.extrude(b, feather(w, 5, 20 + j * 9 + i, j * .12 + i * .03), at[0] + dx * size * o, at[1] + dy * size * o, z + .5 - i * .28, .8,
                      (0, -2 * i, a + turn), (0, 2.5))
        for i, (o, turn) in enumerate(((.30, -4), (.14, -30))):
            m.extrude(b, feather(int(size * .36), 4, 60 + j * 9 + i, j * .12), at[0] + dx * size * o, at[1] + dy * size * o, z + 1.4, .7, (0, 0, a + turn), (0, 2))
    return m


# ---- 15. Ossuary (white): the bare bones of a wing, cold light creeps through the cracks -----------------------------------------------
def bones():
    m = Wing("ossuary", "Ossuary Wings", "Whatever wore these before you has no use for them any more. Something in the marrow is still awake.", "#bfe9ff", ms=95)
    bone = pal("#5c5c68", "#8a8a96", "#b6b6c0", "#d8d8de", "#f0f0f4", "#ffffff")
    soul = pal("#3a7c9c", "#6cc4e4", "#c4f4ff")

    def finger(w, h, pts, thick, joints, seed, late):
        d, s, side = along(w, h, path(pts))
        ww = thick * (1 - .55 * s)
        for j in joints:
            ww = ww + .95 * np.clip(1 - np.abs(s - j) * 13, 0, 1)
        ww = np.where(s > .9, thick * np.clip((1.02 - s) * 6, 0, 1) * .6, ww)
        mask = d < np.maximum(ww, .55 * (s < .99))
        q = side * d / np.maximum(ww, .4)
        v = .62 - .34 * q + (noise(w, h, seed, 2) - .5) * .25
        r = np.random.RandomState(seed)
        crack = np.zeros_like(mask)
        for at in r.uniform(.12, .85, 3):
            crack |= (np.abs(s - at + q * .03) < .022) & (d < 1.6)
        crack |= (d < .5) & (np.sin(s * 23 + seed) > .15) & (s < .85)
        crack &= mask
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = np.clip(1 - wrap(s * .7 + late - f / FRAMES) * 3.4, 0, 1)
            col = tone(np.clip(k, 0, .999), soul)
            c[f, ..., :3] = tone(np.clip(v, 0, .999), bone)
            c[f][crack, :3] = (bone[0] * .8 * (1 - k[..., None]) + col * k[..., None])[crack]
            c[f][mask, 3] = 255
            g[f][crack, :3] = (col * (k * .5)[..., None])[crack]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (4.6, 5, 2.8), solid(bone, 7, .55), 1.8, .2, .7, (0, 0, 20))
    m.box(arm, (12, 2.4, 2.4), solid(bone, 3, .65), 6, 5.4, .9, (0, 0, 52))
    m.box(arm, (3.8, 3.8, 3.4), solid(bone, 9, .7), 9.8, 10.4, .9, (0, 0, 20))
    m.box(arm, (8, 2.2, 2.2), solid(bone, 5, .7), 14, 12.2, .9, (0, 0, 22))
    m.box(arm, (3.2, 3.2, 3), solid(bone, 11, .7), 17.8, 13.8, .9, (0, 0, 45))
    # a claw on the wrist, then the long fingers
    m.extrude(arm, finger(9, 9, [(1, 8), (3, 3), (8, 1)], 1.2, (), 2, 0), 17.6, 14.4, 1.4, 1.2, (0, 0, 24), (1, 8))
    for i, (w, h, pts, at, a) in enumerate((
            (24, 12, [(1, 9), (9, 3), (17, 4), (23, 10)], (17.6, 13.6), -14), (27, 12, [(1, 8), (10, 3), (19, 4), (26, 10)], (17, 13), -40),
            (26, 11, [(1, 7), (9, 3), (18, 4), (25, 9)], (16, 12.6), -62), (23, 10, [(1, 6), (9, 3), (16, 4), (22, 8)], (13, 11.6), -80))):
        b = m.bone(f"finger{i}", arm, (at[0], at[1], .8), "y", .14 + .12 * i, .03, .22, i * .12)
        m.extrude(b, finger(w, h, pts, 1.5 - i * .08, (.33, .66), 5 + i, i * .1), at[0], at[1], 1.5 - i * .5, 1.5, (0, -2 * i, a), pts[0])
    # short ribs along the arm
    for i, (l, a) in enumerate(((13, -74), (11, -80), (8, -86))):
        b = m.bone(f"rib{i}", arm, (8 - i * 2.4, 8 - i * 2.8, 0), "y", .4, .03, .22, .5 + i * .1)
        m.extrude(b, finger(l, 7, [(1, 5), (l * .5, 2), (l - 1, 4)], 1.1, (), 12 + i, .4 + i * .06), 8.4 - i * 2.5, 8 - i * 2.9, .2, 1.1, (0, 0, a), (1, 5))
    return m


# ---- 16. Pearl Fairy (white): four slender wings of fine white lace, mother-of-pearl shimmers between the veins -----------------------------
def fairy():
    m = Wing("pearl_fairy", "Pearl Fairy Wings", "Woven from spider silk and morning dew. Weighs nothing, tears never.", "#f2e8ff", ms=90)
    pearl = pal("#fde2f0", "#eee4fd", "#dfecfd", "#e2faf4", "#ffffff")
    lace = pal("#a4a8c8", "#c6cae0", "#ffffff")

    def lobe(w, h, thin, seed):
        """A long drop, narrow at the root on the left, round at the end."""
        x, y = grid(w, h)
        mid = h / 2
        s = x / w
        half = mid * np.clip(np.sin(np.pi * np.clip(s, 0, 1) ** thin), 0, 1) ** .75 + .3
        mask = np.abs(y - mid) < half
        q = (y - mid) / np.maximum(half, .5)
        edge = rim(mask, True)
        # long veins that follow the outline
        veins = np.zeros_like(mask)
        for a in (-.45, 0, .45):
            veins |= (np.abs(y - mid - a * half) < .5) & (s < .82 - abs(a) * .3)
        veins &= mask & ~edge
        n = noise(w, h, seed, 3)
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            k = np.clip(1 - wrap((x + y * .8) / 36 - t) * 5, 0, 1)
            hue = np.floor(np.mod(s * 1.3 + q * .25 + n * .5 - t, 1) * 4).astype(int)
            film = mask & ~edge & ~veins
            c[f][film, :3] = pearl[hue][film]
            c[f][film, :3] += (255 - c[f][film, :3]) * (k * .5)[film][:, None]
            c[f][veins, :3] = lace[1]
            c[f][edge, :3] = lace[2]
            c[f][edge & (y > mid), :3] = lace[1]
            c[f][film | veins | edge, 3] = 255
            g[f][film, :3] = (pearl[hue] * .10 * k[..., None])[film]
            g[f][veins | edge, :3] = (lace[2] * .12 * k[..., None])[veins | edge]
        return done(c, g)

    m.box("root", (3, 7, 2.2), solid(lace, 3, .7), 1.4, .2, .6, (0, 0, -6))
    for i, (w, h, thin, at, a, bend, z) in enumerate(((34, 12, 1.5, (1.5, 2.5), 48, .22, 1.7), (31, 11, 1.5, (2, 1.2), 14, .40, 1.0),
                                                     (24, 10, 1.4, (1.8, -.6), -24, .60, .3), (18, 8, 1.3, (1.4, -2), -58, .80, -.4))):
        b = m.bone(f"lobe{i}", pivot=(1, at[1], z), axis="y", bend=bend, amp=.07, hz=.5, phase=i * .2)
        m.card(b, lobe(w, h, thin, 3 + i), at[0], at[1], z, (0, -2 * i, a), (0, h / 2), gap=.35)
    drift(m, "root", [pearl[0], pearl[4], pearl[2]], 28, 30, (3, 18, 2.6), ((3, 0), (9, 9), (15, 4), (20, 13), (25, 7)), lit=.8)
    return m


# ---- 17. Overgrowth (plants): big jungle leaves on a vine, red berries hang off it ------------------------------------------------------
LEAF = pal("#12301a", "#1c4a22", "#2a6a2c", "#3f8c38", "#62b048", "#9cd668")


def leaf(w, h, seed, notch=0, light=0.0):
    x, y = grid(w, h)
    mid = h / 2
    s = x / w
    half = mid * np.sin(np.pi * np.clip(s, 0, 1) ** .72) ** .8 + .25
    if notch:           # the deep cuts of a jungle leaf
        cut = np.mod(x - np.abs(y - mid) * .9, notch) < 1.1
        half = np.where(cut & (s > .22) & (s < .88), half * .55, half)
    mask = np.abs(y - mid) < half
    v = .50 + light - .20 * (y > mid) + (noise(w, h, seed, 2) - .5) * .22
    v[(np.mod(x - np.abs(y - mid) * .9 + 2, 4) < 1) & mask] += .13
    v[rim(mask)] -= .16
    v[(y > mid - 1) & (y <= mid) & (s < .85)] = .74
    c, g = blank(w, h)
    for f in range(FRAMES):
        k = np.floor(np.clip(1 - wrap((x + y * .7) / 40 - f / FRAMES + seed * .06) * 6, 0, 1) * 3) / 3
        c[f, ..., :3] = tone(np.clip(v + .26 * k, 0, .999), LEAF)
        c[f][mask, 3] = 255
        g[f][mask, :3] = (c[f, ..., :3] * (k * .16)[..., None])[mask]
    return done(c, g)


def vine(w, h, pts, thick, palette, seed):
    d, s, side = along(w, h, path(pts))
    mask = d < thick * (1 - .55 * s)
    v = .55 - .3 * side * d + (noise(w, h, seed, 2) - .5) * .4
    c, g = blank(w, h)
    c[..., :3] = tone(np.clip(v, 0, .999), palette)
    c[:, mask, 3] = 255
    return done(c, g)


def overgrowth():
    m = Wing("overgrowth", "Overgrowth Wings", "Left alone in a lush cave for one summer. The berries are ripe, the leaves still growing.", "#5fc24a", ms=100)
    wood = pal("#24180f", "#382616", "#503820", "#6c4e2c")
    berry = pal("#5c0c1c", "#a01828", "#dc3040", "#ff8c88")
    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (5, 5, 2.6), solid(wood, 3, .5), 2, .4, .6, (0, 0, 25))
    m.extrude(arm, vine(26, 21, [(1, 19), (6, 12), (13, 5), (24, 2)], 1.9, wood, 4), 1.5, .5, .8, 2.0, (0, 0, 0), (1, 19))
    #                     size       at           angle  z   cuts
    for i, (w, h, at, a, z, cut) in enumerate((
            (19, 9, (19, 17), 38, 1.0, 5), (22, 10, (20, 16.5), 6, 1.7, 5), (23, 10, (17, 15.5), -24, 1.1, 5), (22, 10, (13, 13.4), -46, .5, 5),
            (19, 9, (9.5, 10), -62, 0, 5), (14, 8, (5.6, 5.4), -76, -.5, 0), (12, 7, (11, 13), 74, .4, 0), (10, 6, (6, 7.6), 100, .3, 0))):
        b = m.bone(f"leaf{i}", arm, (at[0], at[1], z), "y", .10 + .06 * min(i, 5), .05, .24, i * .13)
        m.extrude(b, leaf(w, h, 7 + i, cut, .05 * (i % 3) - .05), at[0], at[1], z, .8, (0, -2 * i, a), (0, h / 2))
    for i, (w, h, at, a) in enumerate(((11, 6, (16, 16), -8), (12, 6, (12.4, 13), -36), (11, 6, (8, 9), -50), (8, 5, (4.4, 4.4), -58))):
        m.extrude(arm, leaf(w, h, 20 + i, 0, .14), at[0], at[1], 2.5, .8, (0, 0, a), (0, h / 2))

    def berries(n, seed):
        c, g = blank(5, n)
        for y in range(n):
            x0 = 2 + (y // 3 + seed) % 2 * (y > 1)
            c[:, y, x0] = [*LEAF[2 + (y + seed) % 2], 255]
            if y % 4 == 2:
                c[:, y, max(0, min(4, x0 + (1 if y % 8 == 2 else -1)))] = [*LEAF[4], 255]
        for k, y in enumerate((n - 2, n // 2)):
            for f in range(FRAMES):
                p = .5 + .5 * math.cos(TAU * (f / FRAMES + k * .4 + seed * .3))
                for dx, dy, l in ((1, 0, 2), (2, 0, 1), (1, 1, 1), (2, 1, 0)):
                    col = berry[min(3, l + (p > .6))]
                    c[f, y + dy, dx] = [*col, 255]
                    g[f, y + dy, dx] = [*(col * (.10 + .25 * p)), 255]
        return done(c, g)
    for i, (n, at) in enumerate(((13, (22, 15)), (16, (15.4, 13)), (12, (8.6, 8.6)))):
        b = m.bone(f"berries{i}", arm, (at[0], at[1], 2.8), "z", 0, .07, .3, i * .3)
        m.card(b, berries(n, i), at[0], at[1], 3.4, (0, 0, 0), (2, 0))
    return m


# ---- 18. Wildbloom (flowers): a wing out of blossoms ---------------------------------------------------------------------------------------
def bloom():
    m = Wing("wildbloom", "Wildbloom Wings", "A whole meadow on your back. Bees will follow, that is not a bug.", "#ff7ab8", ms=100)
    stem = pal("#1c4420", "#2c642c", "#418a3a", "#62ac4c")
    heart = pal("#a85a0c", "#eaa01c", "#ffdc5a")
    kinds = {"pink": pal("#a02a6c", "#d8488e", "#f878b4", "#ffaad2", "#ffdcee"), "violet": pal("#4c2a9c", "#7244cc", "#9a6cf0", "#c09cff", "#e4d4ff"),
             "white": pal("#a0a0c4", "#c8c8e0", "#e6e6f4", "#f8f8ff", "#ffffff"), "red": pal("#7c1020", "#b81c30", "#ec3a44", "#ff6c68", "#ffb0a4"),
             "blue": pal("#1e3c9c", "#2c60d0", "#4a8cf4", "#80b8ff", "#c4e2ff")}

    def flower(size, petals, kind, seed):
        x, y = grid(size, size)
        dx, dy = x - size / 2, y - size / 2
        rad, ang = np.hypot(dx, dy) / (size / 2), np.arctan2(dy, dx) + seed
        wave = np.abs(np.cos(ang * petals / 2))
        mask = rad < .62 + .42 * wave ** .7
        gap = (wave < .28) & (rad > .38)
        core = rad < (.30 if size > 8 else .34)
        v = .30 + .50 * rad + .12 * (dy < 0) - .05
        v[gap] = .08
        v[rim(mask) & ~gap] += .10
        c, g = blank(size, size)
        for f in range(FRAMES):
            k = np.floor(np.clip(1 - wrap((x + y) / 36 - f / FRAMES + seed * .13) * 6, 0, 1) * 3) / 3
            col = tone(np.clip(v + .24 * k, 0, .999), kinds[kind])
            c[f, ..., :3] = col
            c[f][core, :3] = tone(np.clip(.75 - dy * .22, 0, .999), heart)[core]
            c[f][mask, 3] = 255
            g[f][mask, :3] = (col * (.14 * k)[..., None])[mask]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.14, amp=.02, hz=.2)
    m.extrude(arm, vine(29, 21, [(1, 19), (6, 11), (13, 5), (21, 3), (28, 8)], 1.5, stem, 4), 1.5, .5, .4, 1.4, (0, 0, 0), (1, 19))
    for i, (pts, at) in enumerate((([(1, 2), (8, 7), (17, 8)], (9, 11)), ([(1, 1), (6, 8), (13, 13)], (7, 8)), ([(1, 1), (3, 8), (7, 14)], (4, 5)))):
        m.extrude(arm, vine(19, 16, pts, 1.1, stem, 6 + i), at[0], at[1], .3, 1.0, (0, 0, 0), pts[0])
    # leaves look out from behind the blossoms
    for i, (w, at, a) in enumerate(((10, (27, 14), 20), (10, (28, 10), -30), (9, (20, 19), 70), (9, (11, 17), 105), (10, (25, 3), -35), (10, (18, -4), -55),
                                    (9, (10, -9), -75), (8, (4, 9), 130))):
        m.extrude(arm, leaf(w, 5, 30 + i, 0, .08), at[0], at[1], -.2 - .1 * (i % 3), .7, (0, 0, a), (1, 2.5))
    #   blossoms: size, petals, colour, place
    for i, (size, petals, kind, x, y) in enumerate((
            (11, 5, "pink", 26, 13), (9, 6, "white", 19.5, 17.5), (11, 5, "violet", 12, 14.5), (7, 5, "red", 6, 10), (9, 5, "blue", 27, 5.5), (11, 6, "red", 19.5, 9),
            (9, 5, "white", 11.5, 6.5), (7, 5, "pink", 4.4, 3.4), (9, 5, "pink", 20.5, 0), (9, 5, "blue", 13, -1.5), (7, 6, "violet", 6.4, -2.6), (7, 5, "white", 13.6, -8),
            (7, 5, "red", 25, -1.6), (5, 4, "violet", 23, 18.5), (5, 4, "blue", 15.4, 19), (5, 4, "pink", 7, -8))):
        z = 1.4 + .5 * (i % 3)
        b = m.bone(f"bloom{i}", arm, (x, y, z), "z", 0, .06, .22, i * .17)
        m.extrude(b, flower(size, petals, kind, i * .7), x, y, z, 1.0, ((-8, 6, 0)[i % 3], (6, -8, 4, 0)[i % 4], 0), (size / 2, size / 2))
    drift(m, "root", [kinds["pink"][3], kinds["white"][3], kinds["violet"][3]], 28, 30, (3, 12, 4), ((3, 0), (10, 9), (17, 4), (23, 12)), lit=.25, size=2)
    return m


# ---- 19. Golden Eagle: broad brown wings with spread fingers, the sun slides over them -------------------------------------------------------
def eagle():
    m = Wing("golden_eagle", "Golden Eagle Wings", "Two metres of patience and one second of dive. Found on the highest peak around.", "#c98a3c", ms=100)
    brown = pal("#20140d", "#332114", "#4a311d", "#644427", "#805a34", "#a27846")
    dark = pal("#120d0b", "#1e1613", "#2e221c", "#413128", "#584438")
    gold = pal("#5c3814", "#86561e", "#b27a2c", "#d8a044", "#f2c870")
    cream = pal("#a08c70", "#c8b698", "#e6dac2", "#f8f2e4")

    def feather(w, h, seed, shift, kind):
        """prime: pale root, dark finger; second: barred brown; cover: brown with golden edges."""
        mask, x, y, s, q = quill(w, h, 1.4, .5, sharp=kind == "prime")
        if kind == "prime":
            mask &= ~((s > .52) & (q > .55))        # the finger is narrower than its base
        v = shaded(mask, x, y, s, q, seed, .56, .25, .28)
        r = noise(w, h, seed + 9, 2)
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = np.floor(np.clip(1 - wrap((x + y * 1.4) / 46 - f / FRAMES + shift) * 8, 0, 1) * 3) / 3
            u = np.clip(v + .24 * k, 0, .999)
            if kind == "prime":
                col = np.where((s + (r - .5) * .16 < .34)[..., None], tone(u, cream), np.where((s + (r - .5) * .1 < .5)[..., None], tone(u, brown), tone(u, dark)))
            elif kind == "second":
                bars = (np.mod(x + (r - .5) * 1.5, 5) < 1.6) | (s > .84)
                col = np.where(bars[..., None], tone(u, dark), tone(u, brown))
            else:
                edge = rim(mask) & (s > .35)
                col = np.where(edge[..., None], tone(np.clip(u + .25, 0, .999), gold), tone(u, brown))
            c[f, ..., :3] = col
            c[f][mask, 3] = 255
            g[f][mask, :3] = (np.array([255, 214, 150]) * (k * .10)[..., None])[mask]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (5, 6, 2.8), solid(brown, 7, .5), 2, .4, .7, (0, 0, 20))
    m.box(arm, (13, 4, 3), solid(gold, 3, .4), 6.8, 5, .9, (0, 0, 36))
    m.box(arm, (7, 3.4, 2.8), solid(gold, 5, .5), 14, 8.8, .9, (0, 0, 8))
    for i, (w, a) in enumerate(((19, 46), (21, 30), (22, 14), (22, -2), (20, -18), (18, -34))):
        b = m.bone(f"prime{i}", arm, (15, 8.8, .8), "y", .08 + .07 * i, .035, .22, i * .1)
        m.extrude(b, feather(w, 5, 20 + i, i * .04, "prime"), 16.4 - i * .8, 10 - i * .7, 1.7 - i * .36, .9, (0, -2 * i, a), (0, 2.5))
    for i, (w, a) in enumerate(((18, -48), (18, -58), (17, -68), (15, -78), (12, -88))):
        b = m.bone(f"second{i}", arm, (11 - i * 2, 7 - i * 1.4, 0), "y", .40, .03, .22, .5 + i * .08)
        m.extrude(b, feather(w, 6, 30 + i, .24 + i * .04, "second"), 12.6 - i * 2.4, 8.2 - i * 1.7, -.5 - i * .25, .9, (0, 0, a), (0, 3))
    for i, (w, a) in enumerate(((11, 26), (12, 2), (12, -22), (12, -44), (11, -60), (9, -74))):
        m.extrude(arm, feather(w, 5, 40 + i, i * .05, "cover"), 15.6 - i * 2.2, 9.6 - i * 1.4, 2.4 - i * .06, .8, (0, 0, a), (0, 2.5))
    for i, (w, a) in enumerate(((7, 14), (7, -14), (7, -38), (7, -54), (6, -68))):
        m.extrude(arm, feather(w, 4, 50 + i, i * .05, "cover"), 14.4 - i * 2.5, 9.6 - i * 1.6, 3.2 - i * .06, .7, (0, 0, a), (0, 2))
    return m


MORE = [nightfall, shadow, morpho, empyrean, bones, fairy, overgrowth, bloom, eagle]
