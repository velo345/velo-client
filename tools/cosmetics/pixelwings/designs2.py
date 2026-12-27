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


# ---- 15. Ashen Crane (white): white feathers that burn away to black, a glowing seam between the two ------------------------------------------
def crane():
    m = Wing("ashen_crane", "Ashen Crane Wings", "Still white where the fire has not been. It creeps, it glows, it never quite arrives.", "#ff3b4e", ms=90)
    white = pal("#848da8", "#adb6cb", "#d0d7e4", "#e8ecf3", "#f8f9fc", "#ffffff")
    coal = pal("#07070b", "#0f0f16", "#1a1a24", "#282834", "#3c3c4c")
    seam = pal("#5c0818", "#b01028", "#f42c3c", "#ff7a68", "#fff0e0")

    def feather(w, h, seed, late, burnt, ragged=True):
        """``burnt``: where the black begins, 0..1 along the feather. The seam creeps to and fro around it."""
        mask, x, y, s, q = quill(w, h, 1.3, .5, sharp=True)
        if ragged:                                                  # the burnt part is torn on its lower side
            mask &= ~((s > burnt + .10) & (q > .15) & (np.mod(x + seed, 4) < 1.2) & (s < .93))
        n = noise(w, h, seed, 2)
        v = np.clip(.82 - .20 * q - .18 * (s < .22) + (n - .5) * .08, 0, .999)
        v[rim(mask) & (q > 0)] -= .30
        v[(np.abs(q) < 1.2 / h) & (s < .8)] -= .14
        crack = (np.abs(np.mod(x * .8 + np.abs(y - h / 2) * 1.6 + seed, 6) - 3) < .6) | (np.abs(q) < 1.2 / h)      # fire in the vanes
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            line = burnt + .055 * np.sin(TAU * (t + late)) + (n - .5) * .16 - .07 * np.abs(q)
            far = (s - line) * w                                    # pixels behind the seam
            wave = np.clip(1 - wrap(s * .8 + late - t) * 4, 0, 1)
            col = tone(np.clip(v - .34 * (far > -2.4), 0, .999), white)
            black = far >= 0
            col[black] = tone(np.clip(.52 - .24 * q + (n - .5) * .3, 0, .999), coal)[black]
            heat = np.where(black, 1 - far / 2.7, 1 - np.abs(far) / 1.1) * (.82 + .3 * np.sin(TAU * (t * 2 + n * 2)))
            inner = black & crack & (far > 1.5)
            heat = np.where(inner, np.maximum(heat, .55 * wave * np.clip(1.2 - (s - burnt) * 1.6, 0, 1)), heat)
            hot = (heat > .12) & mask
            fire = tone(np.clip(heat, 0, .999), seam)
            col[hot] = fire[hot]
            c[f, ..., :3] = col
            c[f][mask, 3] = 255
            g[f][hot, :3] = (fire * (.18 + .42 * np.clip(heat, 0, 1))[..., None])[hot]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (5, 6, 2.6), solid(white, 7, .75), 2, .4, .7, (0, 0, 28))
    m.box(arm, (15, 3.6, 2.8), solid(white, 3, .9), 6.8, 6.4, .9, (0, 0, 50))
    m.box(arm, (7, 3.2, 2.6), solid(white, 5, .95), 13.4, 12, .9, (0, 0, 4))
    for i, (w, a) in enumerate(((27, 47), (31, 29), (32, 11), (31, -7), (28, -24), (25, -41))):
        b = m.bone(f"prime{i}", arm, (13.5, 11.6, .8), "y", .06 + .07 * i, .04, .22, i * .1)
        m.extrude(b, feather(w, 6, 20 + i, i * .08, .50 + i * .02), 14.6 - i * 1.0, 13.2 - i * .9, 1.7 - i * .4, .9, (0, -2 * i, a), (0, 3))
    for i, (w, a) in enumerate(((24, -55), (22, -67), (19, -78), (15, -88))):
        b = m.bone(f"second{i}", arm, (9 - i * 2, 8 - i * 2, 0), "y", .42, .03, .22, .5 + i * .08)
        m.extrude(b, feather(w, 6, 30 + i, .5 + i * .06, .60 + i * .02), 10.4 - i * 2.4, 9.4 - i * 2.3, -.7 - i * .28, .9, (0, 0, a), (0, 3))
    for i, (w, a) in enumerate(((16, 34), (17, 12), (17, -12), (16, -34), (15, -52), (13, -66), (10, -78))):
        m.extrude(arm, feather(w, 5, 40 + i, .3 + i * .07, .66, False), 14.2 - i * 1.8, 12.8 - i * 1.75, 2.5 - i * .08, .8, (0, 0, a), (0, 2.5))
    for i, (w, a) in enumerate(((8, 6), (8, -22), (8, -46), (7, -62))):
        m.extrude(arm, feather(w, 4, 50 + i, i * .05, 1.6, False), 13 - i * 2.8, 12.4 - i * 2.6, 3.3 - i * .06, .7, (0, 0, a), (0, 2))

    # ash: flakes rise from the burnt ends, tumble and break up
    c, g = blank(34, 40)
    for i, (x0, off) in enumerate(((3, 3), (9, 11), (15, 6), (20, 0), (25, 13), (30, 8))):
        for f in range(FRAMES):
            k = (f + off) % FRAMES
            y0, x1 = 37 - int(k * 2.3), x0 + (0, 1, 1, 0)[(k // 3) % 4]
            shape = ((0, 0), (1, 0), (0, 1)) if k < 5 else ((0, 0), (1, 1)) if k < 11 else ((0, 0),)
            for j, (dx, dy) in enumerate(shape):
                if 0 <= y0 + dy < 40:
                    ember = k < 6 and j == 0
                    c[f, y0 + dy, x1 + dx] = [*(seam[2] if ember else coal[4]), 255]
                    if ember:
                        g[f, y0 + dy, x1 + dx] = [*(seam[2] * .4), 255]
    m.card("root", done(c, g), 10, 34, 3.6)
    return m


# ---- 16. Opal (white): sharp white plumes, colours roll through them like through an opal -------------------------------------
def opal():
    m = Wing("opal", "Opal Wings", "White, until it moves. Then it is every colour you can think of.", "#d9a8ff", ms=95)
    white = pal("#8b88b4", "#b6b3d4", "#d8d6ea", "#efeef8", "#ffffff")
    ring = np.array([rgb(k) for k in ("#ff7ec8", "#e07cff", "#a07cff", "#6c9cff", "#5cd8ff", "#62f4d4", "#a8b8ff", "#ff98e0")])

    def paint(mask, s, q, seed, late, start):
        """White at the root; from ``start`` on the colours come in as slanted bands that travel outwards."""
        h, w = mask.shape
        n = noise(w, h, seed, 3)
        v = .84 - .20 * q + (n - .5) * .10
        e = rim(mask)
        v[e & (q > 0)] -= .30
        lead = e & (q < 0)
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            phase = np.mod(s * .9 + q * .10 + late - t + (n - .5) * .12, 1)
            hue = ring[(phase * len(ring)).astype(int) % len(ring)]
            much = np.floor(np.clip((s - start) * 2.6 + (n - .5) * .3, 0, 1) * 4) / 4 * .92
            shine = np.floor(np.clip(1 - wrap(s * .9 - q * .15 + late * 2 - t) * 9, 0, 1) * 2) / 2
            col = tone(np.clip(v, 0, .999), white)
            col = col * (1 - much[..., None]) + hue * (.62 + .46 * np.clip(v, 0, 1))[..., None] * much[..., None]
            col = col + (255 - col) * (.75 * shine + .35 * lead * (shine == 0))[..., None]
            c[f, ..., :3] = col
            c[f][mask, 3] = 255
            g[f][mask, :3] = (np.minimum(col, 255) * (.05 + .20 * much + .16 * shine)[..., None])[mask]
        return done(c, g)

    def plume(w, h, seed, late, start=.22):
        """A blade with two barbs cut into its lower side."""
        mask, x, y, s, q = quill(w, h, 1.2, .42, sharp=True)
        for at in (.52, .74):
            mask &= ~((q > .1) & (np.abs(x - w * at - (y - h / 2) * .9) < .9))
        return paint(mask, s, q, seed, late, start)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (5, 6, 2.6), solid(white, 7, .6), 2, .4, .7, (0, 0, 30))
    m.box(arm, (13, 3.4, 2.8), solid(white, 3, .8), 6.2, 5.8, .9, (0, 0, 50))
    for i, (w, a) in enumerate(((30, 66), (34, 49), (34, 32), (32, 15), (28, -2), (23, -19))):
        b = m.bone(f"prime{i}", arm, (10.5, 10.4, .8), "y", .06 + .07 * i, .045, .22, i * .1)
        m.extrude(b, plume(w, 6, 20 + i, i * .09), 11.2 - i * .7, 11.6 - i * 1.1, 1.7 - i * .4, .9, (0, -2 * i, a), (0, 3))
    for i, (w, a) in enumerate(((15, 58), (16, 36), (16, 13), (14, -10), (12, -34))):
        m.extrude(arm, plume(w, 5, 40 + i, .4 + i * .09, .45), 10.8 - i * 1.6, 11 - i * 1.8, 2.6 - i * .08, .8, (0, 0, a), (0, 2.5))
    for i, (w, a) in enumerate(((27, -38), (28, -54), (26, -68), (21, -81))):
        b = m.bone(f"second{i}", arm, (8 - i * 1.7, 7.4 - i * 1.9, 0), "y", .42, .035, .22, .5 + i * .08)
        m.extrude(b, plume(w, 6, 30 + i, .5 + i * .07), 8.8 - i * 2.0, 8.4 - i * 2.2, -.8 - i * .28, .9, (0, 0, a), (0, 3))
    return m


# ---- 17. Overgrowth (plants): jungle leaves at night, light runs through their veins ---------------------------------------------------------------------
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
    m = Wing("overgrowth", "Overgrowth Wings", "By day a few leaves. By night the whole jungle lights up.", "#8be860", ms=100)
    wood = pal("#1a120c", "#2b1d12", "#3f2b1a", "#573d25")
    leafy = pal("#0a2210", "#123518", "#1c4c20", "#2a6829", "#3f8a34")
    tips = pal("#1c4c20", "#2f722b", "#4c9a38", "#74c04a", "#a6e068")
    vein = pal("#3f8a34", "#74cc50", "#b4f47c", "#efffd0")
    bright = pal("#74c04a", "#aaec70", "#d8ffa4", "#f6ffe4")

    def frond(w, h, seed, late):
        """A jungle leaf with a toothed edge. Light runs from the root through the vein and out into the side veins."""
        x, y = grid(w, h)
        c0, s = h / 2, x / w
        half = np.minimum(c0, c0 * np.clip(np.sin(np.pi * s ** .66), 0, 1) ** .8 + .4)
        half = half - 1.5 * (np.mod(x + np.abs(y - c0) * .6, 4) < 1.2) * (s > .15) * (s < .9)
        mask = np.abs(y - c0) < np.maximum(half, .55)
        n = noise(w, h, seed, 2)
        v = np.where(y < c0, .66, .40) + (n - .5) * .2
        v[rim(mask) & (y > c0)] -= .2
        young = s + (n - .5) * .25 > .70
        main = (np.abs(y - c0) < .6) & (s < .93)
        side = (np.mod(x - np.abs(y - c0) * 1.3 + 1, 5) < 1) & (s > .10) & (s < .86) & ~main & ~rim(mask)
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            # the pulse reaches a side vein's end later than its start
            k = np.clip(1 - wrap(s * .55 + np.abs(y - c0) * .035 + late - t) * 3.4, 0, 1)
            c[f, ..., :3] = np.where(young[..., None], tone(np.clip(v, 0, .999), tips), tone(np.clip(v + .18 * k, 0, .999), leafy))
            for lines, base, power in ((main, .26, .28), (side, .05, .34)):
                on = lines & mask
                for zone, ramp in ((~young, vein), (young, bright)):
                    z = on & zone
                    lit = tone(np.clip(base + .62 * k, 0, .999), ramp)
                    c[f][z, :3] = lit[z]
                    g[f][z, :3] = (lit * (.08 + power * k)[..., None])[z]
            c[f][mask, 3] = 255
        return done(c, g)

    def hanging(n, seed):
        """A vine with small leaves and a glowing bell at its end."""
        c, g = blank(7, n)
        for f in range(FRAMES):
            p = .5 + .5 * math.cos(TAU * (f / FRAMES - seed * .3))
            for y in range(n - 4):
                x0 = 3 + (1 if (y // 3 + seed) % 2 else 0)
                c[f, y, x0] = [*leafy[3 + y % 2], 255]
                if y % 4 == 2:
                    for dx in (1, 2):
                        c[f, y, x0 + (dx if y % 8 == 2 else -dx)] = [*leafy[5 - dx], 255]
            for y, half, l in ((n - 4, 0, 1), (n - 3, 1, 1), (n - 2, 1, 2), (n - 1, 2, 0)):
                for dx in range(-half, half + 1):
                    if half == 2 and dx % 2:
                        continue
                    col = bright[min(3, l + (dx == 0) * (p > .5))]
                    c[f, y, 3 + dx] = [*col, 255]
                    g[f, y, 3 + dx] = [*(col * (.05 + .20 * p)), 255]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (5, 5, 2.4), solid(wood, 3, .5), 2, .4, .6, (0, 0, 25))
    m.extrude(arm, vine(27, 23, [(1, 21), (5, 13), (12, 6), (19, 4), (25, 1)], 1.9, wood, 4), 1.5, .4, .9, 2.2, (0, 0, 0), (1, 21))
    for i, (w, a) in enumerate(((24, 52), (28, 33), (30, 14), (29, -5), (27, -24), (23, -42))):
        b = m.bone(f"prime{i}", arm, (14, 13, .8), "y", .08 + .08 * i, .05, .24, i * .12)
        m.extrude(b, frond(w, 9, 20 + i, i * .06), 17 - i * 1.6, 16.4 - i * .9, 1.7 - i * .42, .9, (0, -2 * i, a), (0, 4.5))
    for i, (w, a) in enumerate(((21, -57), (18, -70), (15, -83))):
        b = m.bone(f"second{i}", arm, (7 - i * 1.6, 9 - i * 2.4, 0), "y", .42, .04, .24, .5 + i * .1)
        m.extrude(b, frond(w, 8, 30 + i, .36 + i * .06), 8.4 - i * 1.9, 11 - i * 3, -.8 - i * .28, .9, (0, 0, a), (0, 4))
    for i, (w, a) in enumerate(((13, 40), (15, 12), (15, -14), (14, -38), (11, -60))):
        b = m.bone(f"cover{i}", arm, (13 - i * 2.4, 14 - i * 2.4, 2), "y", 0, .04, .24, .2 + i * .1)
        m.extrude(b, frond(w, 7, 40 + i, i * .06), 15.4 - i * 2.7, 15.4 - i * 2.4, 2.6 - i * .08, .8, (0, 0, a), (0, 3.5))
    for i, (n, x0, y0) in enumerate(((17, 21, 16.5), (20, 13, 13.5), (15, 6.4, 8))):
        b = m.bone(f"vine{i}", arm, (x0, y0, 3.4), "z", 0, .08, .28, i * .3)
        m.card(b, hanging(n, i), x0, y0, 3.8, (0, 0, 0), (3, 0))
    drift(m, "root", [vein[2], bright[1], vein[1]], 30, 30, (3, 20, 4), ((3, 0), (10, 9), (17, 4), (24, 12), (27, 6)), down=False, lit=.5)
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


MORE = [nightfall, shadow, morpho, empyrean, crane, opal, overgrowth, bloom, eagle]
