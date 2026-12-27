"""The first ten pixel wings (the others: designs2.py). Every function builds one Wing (see kit.py for units and shapes); FRAMES pictures loop seamlessly
(everything that moves is a function of f / FRAMES with a whole number of turns)."""
import math

import numpy as np

from designs2 import MORE
from kit import (BAYER, FRAMES, Wing, along, blank, done, grid, noise, pal, path, polygon, rgb, rim, solid, tone)

TAU = 2 * math.pi


def wrap(v):
    """Distance on a loop 0..1 -> 0..0.5"""
    v = np.mod(v, 1.0)
    return np.minimum(v, 1 - v)


# ---- 1. Magma Forge: four fanned blades of cooled rock, lava runs out through the cracks -----------------------------------
def magma():
    m = Wing("magma_forge", "Magma Forge Wings", "Slabs of cooled basalt fanned out like blades. Fresh lava runs through the cracks and drips off the tips.",
             "#ff7a1e", ms=95)
    rock = pal("#1f1518", "#2c1e20", "#3b2a2a", "#4d3936", "#665049")
    lava = pal("#8c1a0c", "#c8300c", "#f05a10", "#ff8c1c", "#ffc23a", "#fff0a0")

    def blade(w, h, seed):
        top = [0, 0, 0, 1] if h > 6 else [0, 0, 1, 1]
        pts = [(0, h * .45), (2, 1), (w * .35, 0), (w * .8, top[2]), (w, h * .30), (w - 1, h * .55), (w * .82, h * .62), (w * .78, h * .85),
               (w * .55, h * .8), (w * .5, h), (w * .25, h * .9), (2, h)]
        mask = polygon(w, h, pts)
        c, g = blank(w, h)
        x, y = grid(w, h)
        n = noise(w, h, seed, 3)
        # the crack: a wandering line from the root to the tip with two side branches
        r = np.random.RandomState(seed)
        mid = h * .45 + np.cumsum(r.choice([-1, 0, 0, 1], w)) * .7
        mid = np.clip(mid, 1.5, h * .68)
        crack = np.abs(y - mid[None, :]) < 0.75
        for bx in (int(w * .3), int(w * .58)):
            up = r.choice([-1, 1])
            for k in range(1, 3):
                yy, xx = int(mid[bx] + up * k), min(w - 1, bx + k)
                if 0 <= yy < h:
                    crack[yy, xx] = True
        tip = x > w - 2.6 + (y - h * .4) * .4
        hot = (crack | tip) & mask
        edge = rim(mask)
        v = .45 + (n - .5) * .9 - .25 * (y / h - .4)
        v[edge & (y < h * .5)] += .25
        v[edge & (y > h * .5)] -= .25
        near = np.zeros_like(mask)
        for dy, dx in ((0, 1), (0, -1), (1, 0), (-1, 0)):
            near |= np.roll(hot, (dy, dx), (0, 1))
        for f in range(FRAMES):
            t = f / FRAMES
            c[f, ..., :3] = tone(v, rock)
            glowing = near & ~hot & mask
            wave = .5 + .5 * np.cos(TAU * (x / 13.0 - t + n * .35))
            c[f][glowing, :3] = c[f][glowing, :3] * .55 + np.array([96, 24, 8]) * (.35 + .65 * wave[glowing][:, None])
            heat = np.clip(.04 + .58 * wave + .22 * (x / w) ** 2, 0, .999)
            heat[tip] = np.clip(.45 + .4 * wave[tip], 0, .999)
            c[f][hot, :3] = tone(heat, lava)[hot]
            c[f][mask, 3] = 255
            g[f][hot, :3] = tone(heat, lava)[hot] * (.35 + .5 * heat[hot][:, None])
        return done(c, g)

    m.box("root", (6, 6, 2), solid(rock, 3), 2.6, .5, .6, (0, 0, 20))
    m.box("root", (9, 2.4, 2.4), solid(rock, 5, .65), 7, 3.4, .9, (0, 0, 32))
    #        length height  at          angle bend  z   thickness
    blades = [(22, 8, (6.5, 4.5), 47, .10, 1.6, 1.6), (23, 7, (6.5, 2.5), 22, .28, 1.0, 1.4),
              (20, 7, (5.0, 0.5), -3, .48, .4, 1.2), (15, 6, (3.2, -1.2), -30, .70, -.2, 1.0)]
    for i, (w, h, at, a, bend, z, thick) in enumerate(blades):
        b = m.bone(f"blade{i}", pivot=(at[0], at[1], z), axis="y", bend=bend, amp=.03, hz=.22, phase=i * .13)
        m.extrude(b, blade(w, h, 11 + i * 7), at[0], at[1], z, thick, (0, -3 * i, a), (1, h * .45))

    # drops falling off the tips
    c, g = blank(17, 14)
    for x0, off, col in ((2, 0, 4), (8, 6, 3), (14, 11, 4)):
        for f in range(FRAMES):
            k = (f + off) % FRAMES
            y0 = int(13 * (k / FRAMES) ** 1.6)
            for q, l in ((0, col), (1, col - 1)):
                if 0 <= y0 - q < 14 and k < 15:
                    c[f, y0 - q, x0] = [*lava[l], 255]
                    g[f, y0 - q, x0] = [*(lava[l] * .7), 255]
    m.card("root", done(c, g), 7, -4, .2)
    return m


# ---- 2. Echo Antler: branching antlers, every heartbeat runs out through them ------------------------------------------------
def echo():
    m = Wing("echo_antler", "Echo Antler Wings", "Something deep below is listening. Its heartbeat runs through every branch and leaves the tips as rings of sound.",
             "#29dfeb", ms=85)
    dark = pal("#071c28", "#0c2d3c", "#134456", "#1d6074", "#2e8296")
    glow = pal("#0b5c74", "#0f8a9e", "#1cc0cc", "#4af0ee", "#c8fffa")
    w, h = 27, 33

    def antler(branches, w, h, seed):
        best, dist = np.full((h, w), 9.0), np.zeros((h, w))
        width = np.zeros((h, w))
        tips = []
        for pts, w0, w1, d0, d1 in branches:
            cv = path(pts)
            d, s, _ = along(w, h, cv)
            ww = w0 + (w1 - w0) * s
            take = (d - ww) < (best - width)
            best[take], width[take] = d[take], ww[take]
            dist[take] = (d0 + (d1 - d0) * s)[take]
            if d1 >= .6:
                tips.append((cv[-1], d1))
        mask = best < width
        x, y = grid(w, h)
        bulb = np.zeros_like(mask)
        for p, d1 in tips:
            near = np.maximum(np.abs(x - p[0]), np.abs(y - p[1])) < 1.2
            bulb |= near
            dist[near] = d1
        mask |= bulb
        core = (best < width * .45) & mask | bulb
        n = noise(w, h, seed, 2)
        spots = (n > .72) & mask & ~core
        c, g = blank(w, h)
        edge = rim(mask)
        v = .5 + (n - .5) * .6
        v[edge] -= .18
        v[edge & (np.roll(mask, 1, 0) == 0)] += .5
        for f in range(FRAMES):
            t = f / FRAMES
            beat = np.maximum(np.clip(1 - wrap(dist * .9 - t) * 7, 0, 1), .75 * np.clip(1 - wrap(dist * .9 - t + .2) * 9, 0, 1))
            c[f, ..., :3] = tone(v, dark)
            e = np.clip(.08 + .91 * beat, 0, .999)
            c[f][core, :3] = tone(e, glow)[core]
            c[f][spots, :3] = tone(np.clip(e * .8, 0, .999), glow)[spots]
            c[f][mask, 3] = 255
            g[f][core, :3] = (tone(e, glow) * (.08 + .75 * e[..., None]))[core]
            g[f][spots, :3] = (tone(e * .8, glow) * .5 * e[..., None])[spots]
        return done(c, g)

    big = antler([([(1, 25), (8, 20), (13, 12), (13, 2)], 2.2, .8, 0, .85), ([(8, 20), (15, 17), (20, 11), (21, 4)], 1.7, .7, .25, .9),
                  ([(12, 15), (9, 10), (7, 5)], 1.2, .7, .45, .8), ([(16, 16), (22, 16), (25, 11)], 1.3, .7, .5, .95),
                  ([(9, 20), (17, 22), (24, 21)], 1.5, .7, .3, .85), ([(17, 22), (21, 26), (22, 29)], 1.1, .7, .6, .9)], w, h, 3)
    small = antler([([(1, 3), (7, 6), (12, 11), (12, 18)], 1.9, .7, .1, .8), ([(7, 6), (14, 7), (19, 11)], 1.4, .7, .4, .85),
                    ([(9, 8), (6, 12), (6, 16)], 1.1, .7, .45, .8)], 22, 21, 8)
    a = m.bone("antler", pivot=(1, 1, 1), axis="y", bend=.35, amp=.04, hz=.2)
    b = m.bone("lower", pivot=(1, -1, 0), axis="y", bend=.65, amp=.05, hz=.2, phase=.25)
    m.extrude(a, big, 1, 1, 1.2, 1.6, (0, 0, 0), (1, 25))
    m.extrude(b, small, 1, -2, -.2, 1.2, (0, 0, 0), (1, 3))

    # rings of sound around the outer tips
    size = 17
    c, g = blank(size, size)
    x, y = grid(size, size)
    rad = np.hypot(x - size / 2, y - size / 2)
    ang = np.arctan2(y - size / 2, x - size / 2)
    for f in range(FRAMES):
        for off in (0,):
            t = f / FRAMES * 1.35
            on = (np.abs(rad - (1 + 6.6 * t)) < .5) & ((np.cos(ang * 4) < .6) | (t < .5)) & (t < 1)
            col = glow[4 if t < .3 else 3 if t < .65 else 2]
            c[f][on] = [*col, 255]
            g[f][on] = [*(col * (.75 - .5 * t)), 255]
    ring = done(c, g)
    m.card(a, ring, 18, 13, 2.8, (0, 0, 0), (size / 2, size / 2))
    m.card(b, ring, 12, -11, .9, (0, 0, 0), (size / 2, size / 2))
    m.box("root", (5, 5, 2.4), solid(dark, 9, .55), 2.2, 0, .5, (0, 0, 45))
    return m


# ---- 3. Stained Glass: a butterfly out of a church window --------------------------------------------------------------------
def glass():
    m = Wing("stained_glass", "Stained Glass Wings", "A butterfly out of an old cathedral window. The sun behind it never quite sets.", "#ffb03a", ms=100)
    lead = pal("#15131c", "#221f2c", "#35313f")

    def pane(w, h, outline, seeds, seed, root):
        mask = polygon(w, h, outline)
        x, y = grid(w, h)
        d = np.stack([np.hypot(x - sx, y - sy) * k for sx, sy, k, _ in seeds])
        cell = d.argmin(0)
        line = rim(mask)
        # lead between two panes: on the pixel whose right or lower neighbour belongs to another one
        line |= mask & ((cell != np.roll(cell, -1, 1)) | (cell != np.roll(cell, -1, 0)))
        r = np.random.RandomState(seed)
        tilt = noise(w, h, seed, 2)
        cols = np.array([rgb(s[3]) for s in seeds])
        far = np.hypot(x - root[0], y - root[1])
        far /= far[mask].max()
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            sweep = np.clip(1 - wrap((x - y * .8) / 34 - t) * 7, 0, 1)
            own = .5 + .5 * np.sin(TAU * (t + cell * .37))
            v = .70 + .16 * (tilt - .5) + .22 * own + .55 * np.floor(sweep * 3) / 3
            col = cols[cell]
            lit = np.clip(col * np.floor(v * 7)[..., None] / 7, 0, 255)
            lit += (255 - lit) * (np.floor(sweep * 3) / 3 * .5)[..., None]
            c[f, ..., :3] = lit
            c[f][line, :3] = lead[1]
            c[f][line & (sweep > .5), :3] = lead[2] + 25
            c[f][rim(mask), :3] = lead[0]
            c[f][mask, 3] = 255
            inside = mask & ~line
            g[f][inside, :3] = (lit * (.18 + .16 * own + .34 * sweep)[..., None])[inside]
        return done(c, g)

    R, O, Y, G, T, B, V, P = "#f02a3c", "#ff7a1c", "#ffc62a", "#3cd25a", "#1fc8c8", "#2a6cf0", "#8a3cf0", "#f04cb4"
    up = pane(26, 23, [(0, 22), (2, 16), (7, 8), (14, 2), (20, 0), (25, 1), (26, 5), (24, 12), (20, 17), (13, 21), (4, 23)],
              [(4, 19, 1, Y), (8, 14, 1, O), (12, 18, 1, R), (13, 9, 1, P), (18, 14, 1, V), (18, 5, 1, B), (23, 3, 1, T), (23, 9, 1, G)], 3, (0, 22))
    down = pane(20, 21, [(0, 0), (8, 0), (16, 3), (20, 8), (18, 13), (14, 14), (14, 20), (11, 21), (9, 15), (4, 10), (0, 5)],
                [(3, 3, 1, Y), (8, 4, 1, G), (14, 6, 1, T), (17, 10, 1, B), (11, 11, 1, V), (6, 9, 1, O), (12, 18, 1, P)], 5, (0, 0))
    a = m.bone("upper", pivot=(1, 0, .8), axis="y", bend=.45, amp=.03, hz=.3)
    b = m.bone("lower", pivot=(1, -1, .2), axis="y", bend=.8, amp=.04, hz=.3, phase=.15)
    m.extrude(a, up, 1, -1, 1.2, 1.1, (0, 0, 6), (0, 22))
    m.extrude(b, down, 1, -1, 0, 1.0, (0, 0, 0), (0, 1))
    m.box("root", (3, 8, 2.4), solid(lead, 3, .6), 1.4, -.5, .6, (0, 0, -8))

    def gem(face, w, h):
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = .75 + .25 * math.sin(TAU * f / FRAMES)
            c[f, ..., :3] = rgb(Y) * k + 20
            c[f, 0, 0, :3] = 255
            c[f, ..., 3] = 255
            g[f, ..., :3] = rgb(O) * k * .7
        return done(c, g)
    m.box("root", (2, 2, 3.2), gem, 1.6, .8, .6, (0, 0, 45))
    # sparks of coloured light
    c, g = blank(22, 24)
    for i, (x0, y0) in enumerate(((3, 4), (10, 1), (18, 8), (20, 18), (7, 21), (13, 14))):
        for f in range(FRAMES):
            k = (f + i * 5) % FRAMES
            if k < 6:
                col = rgb((R, Y, T, B, P, G)[i]) * .5 + 127
                for dx, dy in [(0, 0)] + ([(1, 0), (-1, 0), (0, 1), (0, -1)] if k in (2, 3) else []):
                    c[f, y0 + dy, x0 + dx] = [*col, 255]
                    g[f, y0 + dy, x0 + dx] = [*(col * .7), 255]
    m.card(m.bone("sparks", pivot=(12, 0, 2), hz=.25, bob=.6), done(c, g), 5, 16, 2.8)
    return m


# ---- 4. Netherite Plume: a real bird's wing out of sword-like feathers, the enchantment glint slides over them --------------------
def netherite():
    m = Wing("netherite_plume", "Netherite Plume Wings", "Every feather is forged, folded and enchanted. Unbreaking III, obviously.", "#a45cff", ms=90)
    metal = pal("#17141a", "#252129", "#353038", "#4a434c", "#665c66", "#8d808a")
    glint = pal("#4a1c9a", "#7a34e0", "#b06cff", "#e4c4ff")
    gold = pal("#8a4a14", "#c8801e", "#f4bc3c", "#fff0a0")

    def feather(w, h, seed, shift):
        x, y = grid(w, h)
        mid = h / 2
        s = x / w
        half = np.minimum(mid, np.minimum(1.0 + x * .35, (w - x) * .55 + .35))
        mask = np.abs(y - mid) < half
        for k in range(int(w * .45), w - 4, 5):         # nicks in the trailing edge
            mask[h - 1, k] = False
        n = noise(w, h, seed, 3)
        v = .50 + (n - .5) * .35 - .30 * (y - mid) / mid + .12 * s
        e = rim(mask)
        v[e & (y < mid)] += .28
        v[e & (y > mid)] -= .30
        v[(np.abs(y - mid) < .6) & (x < w * .8)] = .12
        c, g = blank(w, h)
        for f in range(FRAMES):
            band = wrap((x + y * 1.5) / 30 - f / FRAMES + shift)
            k = np.clip(1 - band * 7, 0, 1) + .45 * np.clip(1 - wrap((x + y * 1.5) / 30 - f / FRAMES + shift + .22) * 14, 0, 1)
            k = np.floor(np.clip(k, 0, 1) * 4) / 4
            col = tone(v, metal)
            shine = tone(np.clip(k * .8 + v * .2, 0, .999), glint)
            c[f, ..., :3] = np.where(k[..., None] > 0, col * (1 - k[..., None] * .75) + shine * k[..., None] * .8, col)
            c[f][mask, 3] = 255
            g[f][mask, :3] = (shine * k[..., None] * .6)[mask]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box(arm, (11, 3.4, 2.6), solid(metal, 3, .6), 5.6, 4.0, .9, (0, 0, 38))
    m.box(arm, (8, 2.8, 2.2), solid(metal, 5, .7), 12.8, 8.0, .9, (0, 0, 8))
    m.box(arm, (2.6, 2.6, 3.4), solid(gold, 6, .6), 9.6, 7.4, .9, (0, 0, 45))
    m.box("root", (4, 5, 2.4), solid(metal, 7, .5), 1.8, .4, .7, (0, 0, 20))
    # primaries: fan out of the wrist
    for i, (w, a) in enumerate(((17, 38), (19, 18), (19, -2), (18, -22), (16, -42))):
        b = m.bone(f"prime{i}", arm, (13, 7.5, .8), "y", .16 + .09 * i, .03, .22, i * .1)
        m.extrude(b, feather(w, 5, 20 + i, i * .07), 14.5 - i * 1.1, 8.4 - i * .35, 1.3 - i * .42, .9, (0, -2 * i, a), (0, 2.5))
    # secondaries: hang off the arm
    for i, (w, a) in enumerate(((17, -58), (15, -68), (12, -78))):
        b = m.bone(f"second{i}", arm, (8 - i * 3, 5 - i * 2, 0), "y", .45, .03, .22, .5 + i * .1)
        m.extrude(b, feather(w, 5, 30 + i, .4 + i * .07), 9.2 - i * 3, 5.8 - i * 2.3, -.7 - i * .3, .9, (0, 0, a), (0, 2.5))
    # coverts: a short second row on top
    for i, (w, a) in enumerate(((11, 30), (11, 5), (10, -20), (9, -45), (8, -66))):
        m.extrude(arm, feather(w, 4, 40 + i, .7 + i * .06), 14 - i * 2.4, 8.4 - i * 1.2, 2.5 - i * .1, .8, (0, 0, a), (0, 2))
    return m


# ---- 5. Venomfang: long curved fangs of black chitin, venom creeps along their edges ------------------------------------------------
def venom():
    m = Wing("venomfang", "Venomfang Wings", "Ten fangs and not a single antidote. The venom never quite dries.", "#7dff2e", ms=90)
    shell = pal("#0c1210", "#161f1a", "#223027", "#334638", "#4e6650", "#7c9a78")
    acid = pal("#17500e", "#2c8a14", "#56c81c", "#92f43a", "#e2ffa0")

    def fang(w, h, pts, thick, seed, shift):
        """A sickle: thick at the root, sharp at the end; the inner edge is wet with venom."""
        d, s, side = along(w, h, path(pts))
        ww = thick * np.clip(1.06 - s, 0, 1) ** .62 * np.clip(.62 + s * 3, 0, 1)
        mask = d < np.maximum(ww, .55 * (s < .985))
        q = side * d / np.maximum(ww, .4)
        v = .44 - .34 * q + (noise(w, h, seed, 2) - .5) * .25 + .10 * (np.mod(s * 7, 1) < .22)
        wet = mask & ((q > .42) | (s > .80))
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = np.clip(1 - wrap(s - f / FRAMES + shift) * 3.4, 0, 1)
            heat = np.clip(.22 + .55 * k + .22 * s, 0, .999)
            col = tone(heat, acid)
            c[f, ..., :3] = tone(np.clip(v, 0, .999), shell)
            c[f][wet, :3] = col[wet]
            c[f][mask, 3] = 255
            g[f][wet, :3] = (col * (.18 + .5 * heat)[..., None])[wet]
        return done(c, g)

    m.box("root", (6, 6, 2.6), solid(shell, 3, .5), 2.5, .6, .7, (0, 0, 25))
    m.box("root", (9, 3.2, 2.8), solid(shell, 5, .6), 6.6, 4.2, .9, (0, 0, 40))
    #        size      curve (the first point is the root)                        thickness at          angle bend z
    for i, (w, h, pts, thick, at, a, bend, z) in enumerate((
            (28, 20, [(2, 15), (9, 6), (18, 4), (26, 11)], 2.9, (8.5, 6), 30, .10, 1.6),
            (28, 19, [(2, 12), (10, 5), (19, 5), (26, 13)], 2.8, (8.2, 4.6), 4, .22, 1.0),
            (25, 18, [(2, 10), (9, 5), (17, 6), (23, 14)], 2.6, (7, 3), -18, .36, .4),
            (21, 16, [(2, 8), (8, 4), (14, 6), (19, 13)], 2.3, (5.4, 1.2), -38, .52, -.2),
            (16, 13, [(2, 6), (6, 3), (11, 5), (14, 11)], 1.9, (3.4, -1), -58, .68, -.8))):
        b = m.bone(f"fang{i}", pivot=(at[0], at[1], z), axis="y", bend=bend, amp=.03, hz=.22, phase=i * .14)
        m.extrude(b, fang(w, h, pts, thick, 7 + i, i * .1), at[0], at[1], z, 1.7 - i * .12, (0, -2 * i, a), pts[0])

    def gland(face, w, h):
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = .75 + .25 * math.cos(TAU * f / FRAMES)
            c[f, ..., :3] = acid[3] * k
            c[f, 0, 0, :3] = acid[4]
            c[f, ..., 3] = 255
            g[f, ..., :3] = acid[2] * k * .8
        return done(c, g)
    m.box("root", (2.4, 2.4, 3.4), gland, 9.2, 6.2, .9, (0, 0, 45))
    # drops of venom
    c, g = blank(22, 16)
    for x0, off, y1 in ((3, 0, 3), (9, 6, 1), (15, 11, 0), (20, 3, 2)):
        for f in range(FRAMES):
            k = (f + off) % FRAMES
            y0 = y1 + int(11 * (k / FRAMES) ** 1.7)
            for q, col in ((0, acid[3]), (1, acid[2])):
                if k < 14 and y0 - q >= 0:
                    c[f, y0 - q, x0] = [*col, 255]
                    g[f, y0 - q, x0] = [*(col * .5), 255]
    m.card("root", done(c, g), 6, -3, .2)
    return m


# ---- 6. Soulfire: feathers of blue flame on charred quills ---------------------------------------------------------------------------
def soulfire():
    m = Wing("soulfire", "Soulfire Wings", "Lit on soul sand, fed by whispers. Pick the colour it burns in, or let it run through all of them.", "#2f8cff", ms=70)
    m.meta["glow"] = True        # always full bright
    m.tint = "#2c7cff"           # WingRigs.ownTint: the art is grey, the game multiplies it by the wearer's colour
    fire = pal("#4a4a4a", "#747474", "#9c9c9c", "#c8c8c8", "#ececec", "#ffffff", "#ffffff")
    heat = np.array([0, 0, 0, 0, .28, .62, .95])      # how white-hot each step is
    char = pal("#141414", "#202020", "#303030", "#444444")

    def flame(w, h, seed):
        x, y = grid(w, h)
        mid = h / 2
        r = np.random.RandomState(seed)
        p1, p2 = r.rand(2)
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            s = x / w
            sway = (1.3 * np.sin(TAU * (s * 1.1 - t + p1)) + .6 * np.sin(TAU * (s * 2.3 - 2 * t + p2))) * s
            q = y - mid - sway
            body = (mid - 1.2) * np.clip(np.minimum(s * 5 + .35, 1.12 - s), 0, 1) ** .75
            lick = 1.7 * np.maximum(0, np.sin(TAU * (s * 3 - 2 * t + p2 + (q > 0) * .45))) * (s > .12)
            half = body + lick * np.clip(1.25 - s, 0, 1) - .5
            reach = w * (.90 + .09 * math.sin(TAU * (2 * t + p1)))
            mask = (np.abs(q) < half) & (x < reach)
            depth = np.clip(1 - np.abs(q) / np.maximum(half, .3), 0, 1)
            v = np.clip(.06 + depth * 1.05 - s * .42 + .10 * np.sin(TAU * (s * 4 - 3 * t)), 0, .999)
            # sparks that tore off the tip
            for k in range(2):
                a = (t + k * .5 + p1) % 1
                sx, sy = int(w * (.72 + .28 * a)), int(mid + (-1) ** (k + seed) * (1 + 2.5 * a))
                if a < .95 and sx < w and 0 <= sy < h:
                    mask[sy, sx], v[sy, sx] = True, .7 - .4 * a
            col = tone(v, fire)
            c[f, ..., :3] = col
            c[f][mask, 3] = 255
            g[f][mask, :3] = (255 * tone(v, heat[:, None]))[mask]
        return done(c, g)

    m.box("root", (6, 5, 2.2), solid(char, 3, .5), 2.6, .8, .6, (0, 0, 28))
    m.box("root", (10, 2.2, 2), solid(char, 5, .65), 7.4, 4.6, .8, (0, 0, 36))
    for i, (w, h, at, a, bend, z) in enumerate(((27, 9, (8, 6), 52, .10, 1.8), (28, 9, (8.5, 5), 31, .20, 1.2), (26, 9, (8, 3.8), 10, .32, .6),
                                               (22, 9, (6.5, 2.2), -12, .46, 0), (18, 8, (4.8, .6), -36, .6, -.6), (14, 7, (3, -1), -62, .75, -1.1))):
        b = m.bone(f"flame{i}", pivot=(at[0], at[1], z), axis="y", bend=bend, amp=.05, hz=.3, phase=i * .15)
        m.card(b, flame(w, h, 3 + i), at[0], at[1], z, (0, -2 * i, a), (1, h / 2), gap=.3)
        n = int(w * .42)
        c, g = blank(n, 1)
        c[..., :3] = tone(np.linspace(.8, .2, n)[None], char)
        c[..., 3] = 255
        m.extrude(b, done(c, g), at[0], at[1], z, 1.0, (0, -2 * i, a), (1, .5))
    return m


# ---- 7. Dawnlight Angel: snow white feathers, a streak of light runs across them -------------------------------------------------------
def angel():
    m = Wing("dawnlight_angel", "Dawnlight Angel Wings", "Snow white, not a feather out of place. Now and then the light runs across them.", "#dfe9ff", ms=90)
    white = pal("#6f7da8", "#93a2c8", "#b7c4e2", "#d3ddf1", "#e8eefa", "#f8faff")

    def feather(w, h, seed, shift):
        x, y = grid(w, h)
        mid = h / 2
        s = x / w
        half = np.minimum(mid, np.minimum(1.3 + x * .5, np.sqrt(np.maximum(0, w - x)) * 1.25))
        mask = np.abs(y - mid) < half
        v = .70 - .24 * (y - mid) / mid - .10 * s + (noise(w, h, seed, 2) - .5) * .12
        v[rim(mask) & (y > mid)] -= .34
        v[(np.abs(y - mid) < .6) & (x < w * .75)] -= .24
        c, g = blank(w, h)
        for f in range(FRAMES):
            # one narrow streak of light, hard steps, a thin second one right behind it
            at = (x + y * 1.4) / 44 - f / FRAMES + shift
            k = np.where(wrap(at) < .022, 1.0, np.where(wrap(at) < .045, .45, 0))
            col = tone(np.clip(v, 0, .999), white)
            c[f, ..., :3] = col + (255 - col) * k[..., None]
            c[f][mask, 3] = 255
            g[f][mask, :3] = (np.array([170, 205, 255]) * (k * .3)[..., None])[mask]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (4, 6, 2.6), solid(white, 7, .6), 1.8, .6, .7, (0, 0, 20))
    m.box(arm, (12, 4, 3), solid(white, 3, .7), 5.4, 6.2, .9, (0, 0, 58))
    m.box(arm, (8, 3.6, 2.6), solid(white, 5, .75), 10.6, 12.2, .9, (0, 0, 20))
    # long primaries sweep out and down from a high wrist
    for i, (w, a) in enumerate(((20, 14), (23, -8), (25, -27), (25, -44), (23, -58))):
        b = m.bone(f"prime{i}", arm, (12, 12.5, .8), "y", .12 + .08 * i, .03, .22, i * .1)
        m.extrude(b, feather(w, 6, 20 + i, i * .05), 13 - i * 1.2, 12.8 - i * .5, 1.4 - i * .42, .9, (0, -2 * i, a), (0, 3))
    for i, (w, a) in enumerate(((20, -68), (16, -76), (12, -84))):
        b = m.bone(f"second{i}", arm, (7 - i * 2, 9 - i * 3, 0), "y", .42, .03, .22, .5 + i * .1)
        m.extrude(b, feather(w, 6, 30 + i, .28 + i * .05), 7.6 - i * 2.2, 10 - i * 3.2, -.7 - i * .3, .9, (0, 0, a), (0, 3))
    for i, (w, a) in enumerate(((12, 4), (13, -20), (13, -42), (12, -60), (10, -74))):
        m.extrude(arm, feather(w, 5, 40 + i, .1 + i * .05), 13 - i * 2.1, 12.8 - i * 1.9, 2.6 - i * .1, .8, (0, 0, a), (0, 2.5))
    # small stars flash on the feathers
    c, g = blank(30, 32)
    for i, (x0, y0) in enumerate(((6, 9), (15, 5), (24, 9), (27, 18), (19, 17), (11, 20), (21, 26), (8, 28))):
        for f in range(FRAMES):
            k = (f + i * 6) % FRAMES
            if k < 5:
                arms = 2 if k == 2 else 1 if k in (1, 3) else 0
                for q in range(-arms, arms + 1):
                    for dx, dy in ((q, 0), (0, q)):
                        col = np.array([255, 255, 255]) if q == 0 else np.array([196, 218, 255])
                        c[f, y0 + dy, x0 + dx] = [*col, 255]
                        g[f, y0 + dy, x0 + dx] = [*(col * .5), 255]
    m.card(arm, done(c, g), 4, 18, 3.6)
    return m


# ---- 8. Bloodraven: torn black feathers thrown up high, their edges glow with the heartbeat ------------------------------------------------
def raven():
    m = Wing("bloodraven", "Bloodraven Wings", "Black as the night, until the heart beats. Then every feather remembers what it cost.", "#ff2338", ms=80)
    black = pal("#0e090d", "#1a1116", "#291b22", "#3b2831", "#574049")
    blood = pal("#3a060c", "#7a0c16", "#c4142a", "#ff3040", "#ff8a78")

    def feather(w, h, seed, far):
        """``far``: how far from the heart the feather's root is (0..1), the beat arrives later there."""
        x, y = grid(w, h)
        mid = h / 2
        s = x / w
        r = np.random.RandomState(seed)
        half = np.minimum(mid, np.minimum(1.0 + x * .4, (w - x) * .38 + .45))
        mask = np.abs(y - mid) < half
        for k in (int(w * .38), int(w * .58), int(w * .76)):      # torn: slanted cuts in the lower vane, one in the upper
            k += r.randint(-1, 2)
            for q in range(2):
                if h - 1 - q > mid:
                    mask[h - 1 - q, max(0, k - q):k - q + 2 - q] = False
        mask[0, int(w * .5) + r.randint(-2, 3)] = False
        v = .52 - .26 * (y - mid) / mid + (noise(w, h, seed, 2) - .5) * .35
        v[(np.abs(y - mid) < .6) & (x < w * .8)] = .80
        e = rim(mask)
        hot = mask & ((e & (y > mid) & (s > .15)) | (s > .80 + .10 * noise(w, h, seed + 1, 2)))
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES - far * .25 - s * .30
            beat = np.maximum(np.clip(1 - np.mod(t, 1) * 3, 0, 1), .75 * np.clip(1 - np.mod(t - .25, 1) * 3.2, 0, 1))
            col = tone(np.clip(.16 + .30 * s + .52 * beat, 0, .999), blood)
            c[f, ..., :3] = tone(np.clip(v, 0, .999), black)
            c[f][hot, :3] = col[hot]
            c[f][mask, 3] = 255
            g[f][hot, :3] = (col * (.12 + .55 * beat)[..., None])[hot]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (5, 6, 2.6), solid(black, 7, .5), 2, .4, .7, (0, 0, 20))
    m.box(arm, (12, 3.4, 2.6), solid(black, 3, .6), 6.4, 3.4, .9, (0, 0, 30))
    # long feathers thrown up and out
    for i, (w, a) in enumerate(((23, 76), (26, 60), (27, 44), (25, 28), (22, 12))):
        b = m.bone(f"prime{i}", arm, (11, 6, .8), "y", .06 + .09 * i, .03, .24, i * .1)
        m.extrude(b, feather(w, 6, 20 + i, .5 + i * .08), 9 + i * .7, 6.8 - i * .5, 1.5 - i * .4, .9, (0, -2 * i, a), (0, 3))
    # a few short ones hang down below
    for i, (w, a) in enumerate(((19, -10), (16, -32), (13, -54), (9, -74))):
        b = m.bone(f"low{i}", arm, (9 - i * 2, 3 - i, 0), "y", .45 + .06 * i, .03, .24, .5 + i * .1)
        m.extrude(b, feather(w, 5, 30 + i, .5 - i * .1), 10 - i * 2.1, 4.4 - i * 1.3, -.6 - i * .3, .9, (0, 0, a), (0, 2.5))
    for i, (w, a) in enumerate(((13, 66), (13, 44), (12, 22), (10, -4), (9, -30))):
        m.extrude(arm, feather(w, 5, 40 + i, .2 + i * .05), 9 - i * .9, 6 - i * 1.1, 2.6 - i * .1, .8, (0, 0, a), (0, 2.5))
    # small feathers and embers coming off
    c, g = blank(28, 32)
    for i, (x0, off) in enumerate(((4, 0), (10, 10), (17, 5), (23, 13), (26, 2))):
        for f in range(FRAMES):
            k = (f + off) % FRAMES
            if k < 13:
                y0, xx = 30 - 2 * k, min(27, x0 + (k // 3) % 2)
                col = blood[3 if k < 7 else 2]
                c[f, y0, xx] = [*col, 255]
                g[f, y0, xx] = [*(col * .6), 255]
    m.card(m.bone("embers", pivot=(12, 0, 3), hz=.2, bob=.5), done(c, g), 4, 22, 3.6)
    return m


# ---- 9. Frostshard: a glacier's worth of crystals with the northern lights caught inside ------------------------------------------------
def frost():
    m = Wing("frostshard", "Frostshard Wings", "Broken out of a glacier under the northern lights. They never went out inside the ice.", "#5cf0d0", ms=100)
    ice = pal("#0a1738", "#12295c", "#1d4688", "#3474bc", "#6cb4e8", "#c4ecff")
    lights = [pal(*p) for p in (("#0c5c6c", "#1cc0a0", "#8cffd4"), ("#14548c", "#28a4e8", "#a4e8ff"), ("#40309c", "#8c5cf4", "#d8b8ff"), ("#7c2488", "#e058d0", "#ffc0f0"))]

    def shard(w, h, seed, late, wild=True):
        """Dark clear ice with bright edges; a curtain of light waves along the inside and changes its colour on the way."""
        x, y = grid(w, h)
        mid, s = h / 2, x / w
        half = np.minimum(np.minimum(1.2 + x * .34, mid), (w - x) * .5 + .25)
        if wild:                                            # small crystals break out of the lower edge
            saw = np.mod(x + seed * 2, 6) / 6
            half = np.where((y > mid) & (s > .15) & (s < .85), half - 1.6 * saw, half)
        mask = np.abs(y - mid) < half
        r = np.random.RandomState(seed)
        facet = np.floor((x + (y - mid) * 1.5) / 5).astype(int)
        step = r.rand(facet.max() - facet.min() + 1)[facet - facet.min()]
        v = np.where(y < mid - .5, .48, .20) + (step - .5) * .26 + .10 * s
        e = rim(mask)
        c, g = blank(w, h)
        for f in range(FRAMES):
            t = f / FRAMES
            wave = mid + mid * .42 * np.sin(TAU * (x / 24 - t + late))
            curtain = np.clip(1 - np.abs(y - wave) / (1.4 + 1.2 * np.sin(TAU * (x / 16 + t + late)) ** 2), 0, 1)
            fall = curtain * (.74 + .26 * np.sin(TAU * (x / 14 + t + seed * .3)))
            hue = np.clip(s * 3.2 + .7 * np.sin(TAU * (t + late)), 0, 3.99).astype(int)
            col = tone(np.clip(v, 0, .999), ice)
            c[f, ..., :3] = col
            for i, ramp in enumerate(lights):
                on = mask & ~e & (hue == i) & (fall > .16)
                light = tone(np.clip(fall, 0, .999), ramp)
                c[f][on, :3] = light[on]
                g[f][on, :3] = (light * (.25 + .40 * fall)[..., None])[on]
            glint = np.clip(1 - wrap((x + y) / 48 - t + late) * 14, 0, 1)
            up = e & (y < mid)
            c[f][up, :3] = tone(np.clip(.80 + .19 * glint, 0, .999), ice)[up]
            g[f][up, :3] = (ice[5] * (.04 + .5 * glint)[..., None])[up]
            c[f][mask, 3] = 255
        return done(c, g)

    m.box("root", (5, 6, 3), solid(ice, 3, .4), 2.2, .6, .7, (0, 0, 25))
    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box(arm, (12, 3.6, 3), solid(ice, 5, .55), 6.4, 5.2, .9, (0, 0, 48))
    m.box(arm, (4.4, 4.4, 3.4), solid(ice, 9, .7), 10.4, 9.8, .9, (0, 0, 20))
    for i, (w, h, a, thick) in enumerate(((27, 7, 72, 2.0), (31, 8, 50, 2.2), (31, 8, 28, 2.1), (28, 8, 7, 2.0), (25, 7, -14, 1.8), (21, 7, -35, 1.6), (17, 6, -56, 1.5), (13, 5, -76, 1.4))):
        x0, y0 = 10.6 - i * 1.15, 11 - i * 1.55
        b = m.bone(f"shard{i}", arm, (x0, y0, .8), "y", .05 + .08 * i, .025, .2, i * .1)
        m.extrude(b, shard(w, h, 5 + i, i * .09), x0, y0, 1.8 - i * .42, thick, (0, -2 * i, a), (1, h / 2))
    for i, (w, a) in enumerate(((13, 84), (14, 58), (14, 34), (13, 8), (12, -20), (10, -46))):      # a second, shorter row in front
        m.extrude(arm, shard(w, 5, 25 + i, .4 + i * .09, False), 10.4 - i * 1.5, 10.6 - i * 1.9, 3.0 - i * .12, 1.4, (0, 0, a), (1, 2.5))
    for i, (w, x0, y0) in enumerate(((8, 9.6, 7.4), (6, 7.2, 4.8), (5, 5.0, 2.4))):                  # icicles under the arm
        m.extrude(arm, shard(w, 4, 40 + i, i * .2, False), x0, y0, 2.4, 1.2, (0, 0, -92), (1, 2))
    # real snowflakes: small crosses that turn while they fall
    c, g = blank(34, 36)
    for i, (x0, off) in enumerate(((5, 0), (14, 9), (22, 4), (29, 12))):
        for f in range(FRAMES):
            k = (f + off) % FRAMES
            y0 = 2 + 2 * k
            arms = ((1, 0), (-1, 0), (0, 1), (0, -1)) if k // 2 % 2 else ((1, 1), (-1, -1), (1, -1), (-1, 1))
            for dx, dy, l in ((0, 0, 1), *((dx, dy, .6) for dx, dy in arms)):
                if 0 <= y0 + dy < 36:
                    c[f, y0 + dy, x0 + dx] = [*(ice[5] * (.6 + .4 * l)), 255]
                    g[f, y0 + dy, x0 + dx] = [*(ice[5] * .3 * l), 255]
    m.card("root", done(c, g), 2, 20, 4)
    return m


# ---- 10. Stormcaller: wings of pure lightning ---------------------------------------------------------------------------------------------
def storm():
    m = Wing("stormcaller", "Stormcaller Wings", "Five bolts that struck at once and decided to stay.", "#ffe23a", ms=65)
    bolt = pal("#a04a04", "#f08c08", "#ffc414", "#ffe650", "#fffbe0")
    iron = pal("#1a1c26", "#282b3a", "#3a3f54", "#545b76", "#7c86a6")

    def strike(w, h, seed):
        """A thick jagged bolt from the left middle to the right; it is struck anew four times a loop and flickers in between."""
        c, g = blank(w, h)
        mid = h / 2
        r = np.random.RandomState(seed)
        corners = list(np.arange(0, w - 3, 4.0)) + [w - 1.0]
        base = [0.0] + [(1 if (k + seed) % 2 else -1) * r.uniform(1.0, 2.0) for k in range(1, len(corners) - 1)] + [0.0]
        x, y = grid(w, h)

        def near(pts):
            d = np.full((h, w), 99.0)
            for (ax, ay), (bx, by) in zip(pts, pts[1:]):
                q = np.clip(((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / ((bx - ax) ** 2 + (by - ay) ** 2 + 1e-6), 0, 1)
                d = np.minimum(d, np.hypot(x - ax - q * (bx - ax), y - ay - q * (by - ay)))
            return d
        for hit in range(4):
            pts = [(cx, mid + b + (r.uniform(-.9, .9) if 0 < k < len(corners) - 1 else 0)) for k, (cx, b) in enumerate(zip(corners, base))]
            main = near(pts)
            forks = np.full((h, w), 99.0)
            for k in r.choice(np.arange(1, len(pts) - 1), 2, replace=False):
                px, py = pts[k]
                up = -1 if py < mid else 1
                forks = np.minimum(forks, near([(px, py), (px + 2.5, py + up * 1.6), (px + 4, py + up * 1.4), (px + 6.5, py + up * 3.4)]))
            for sub in range(4):
                f = hit * 4 + sub
                power = (1, .8, .55, .75)[sub]
                thick = (1.55 - .85 * x / w) * (.8 + .25 * power)
                body = main < thick
                core = main < thick * .36
                fork = (forks < .55) & ~body & (sub < 3)
                c[f][body, :3] = bolt[2 if power > .6 else 1]
                c[f][core, :3] = bolt[4 if power > .6 else 3]
                c[f][fork, :3] = bolt[3 - sub]
                on = body | fork
                c[f][on, 3] = 255
                g[f][on, :3] = c[f][on, :3] * (.22 + .30 * power)
        return done(c, g)

    m.box("root", (6, 5, 2.6), solid(iron, 3, .5), 2.6, .8, .7, (0, 0, 28))
    m.box("root", (9, 2.8, 2.6), solid(iron, 5, .6), 7.0, 4.4, .9, (0, 0, 38))

    def spark(face, w, h):
        c, g = blank(w, h)
        for f in range(FRAMES):
            k = (1, .8, .55, .75)[f % 4]
            c[f, ..., :3] = bolt[2] * k + 40 * k
            c[f, 0, 0, :3] = 255
            c[f, ..., 3] = 255
            g[f, ..., :3] = bolt[2] * k * .9
        return done(c, g)
    m.box("root", (2.4, 2.4, 3.4), spark, 10, 6.8, .9, (0, 0, 45))
    m.box("root", (2, 2, 3.4), spark, 2.6, .8, .7, (0, 0, 45))
    for i, (w, at, a, bend, z) in enumerate(((27, (9.6, 6.8), 58, .10, 1.5), (29, (10, 6.4), 34, .20, 1.0), (27, (9, 5.4), 10, .32, .5),
                                            (23, (7.4, 3.6), -14, .46, 0), (18, (5, 1), -40, .62, -.5))):
        b = m.bone(f"bolt{i}", pivot=(at[0], at[1], z), axis="y", bend=bend, amp=.03, hz=.35, phase=i * .15)
        m.card(b, strike(w, 13, 3 + i), at[0], at[1], z, (0, -2 * i, a), (0, 6.5), gap=.45)
    return m


ALL = [magma, echo, glass, netherite, venom, soulfire, angel, raven, frost, storm] + MORE
