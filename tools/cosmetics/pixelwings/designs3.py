"""The third set of pixel wings: ten pairs, each with its own way of being a wing. Same rules as designs.py."""
import math

import numpy as np

from designs2 import TAU, drift, quill, vine, wrap
from kit import FRAMES, Wing, along, blank, done, grid, noise, pal, path, polygon, rim, solid, tone


def step(v, n=4):
    return np.floor(np.clip(v, 0, 1) * n) / n


def art(w, h, mask, paint):
    """``paint(t)`` gives the colour and the light (0..1) of every pixel at the time t = 0..1; ``mask`` may be a function of t."""
    c, g = blank(w, h)
    for f in range(FRAMES):
        t = f / FRAMES
        z = mask(t) if callable(mask) else mask
        col, lit = paint(t)
        c[f][z, :3] = col[z]
        c[f][z, 3] = 255
        g[f][z, :3] = (col * np.broadcast_to(lit, (h, w))[..., None])[z]
    return done(c, g)


# ---- 18. Geode: thick crystals break out of dark stone, light wanders through them -------------------------------------------------
def geode():
    m = Wing("geode", "Geode Wings", "Crack a grey stone open and this is what was waiting inside.", "#b06cff", ms=100)
    rock = pal("#121118", "#1d1b26", "#2b2836", "#3d394a")
    gem = pal("#24104a", "#3d1c7c", "#5c30b0", "#8250de", "#a274f2", "#bd98fa", "#d9c2ff")

    def crystal(w, h, seed, late):
        """Three long facets under a slanted point."""
        x, y = grid(w, h)
        q = (y - h / 2) / (h / 2)
        half = np.minimum(np.minimum(.62 + x * .06, 1), (w - x) / (h * .85))
        mask = np.abs(q - .12 * (x > w - h)) < half
        facet = np.where(q < -.34, .74, np.where(q < .36, .50, .22))
        tip = x > w - h * .95 + np.abs(q) * 1.5
        v = facet + .16 * tip + .10 * (x / w) + (noise(w, h, seed, 3) - .5) * .12
        v = np.where(rim(mask) & (q < 0), v + .12, v)
        flaw = (np.abs(np.mod(x + y * 1.4 + seed * 3, 11) - 5) < .6) & (np.abs(q) < .7)
        v = np.where(flaw, v + .14, v)

        def paint(t):
            k = step(1 - wrap(x / w * .7 + q * .08 + late - t) * 5)
            deep = .5 + .5 * math.cos(TAU * (t - late))
            return tone(np.clip(v + .24 * k, 0, .999), gem), .05 + .07 * deep * (q > -.3) + .15 * k
        return art(w, h, mask, paint)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (6, 7, 3.4), solid(rock, 3, .5), 2, .2, .6, (0, 0, 30))
    m.box(arm, (12, 5, 3.6), solid(rock, 5, .5), 6, 4.6, .8, (0, 0, 44))
    m.box(arm, (7, 4.4, 3.2), solid(rock, 8, .6), 12.5, 10, .8, (0, 0, 20))
    for i, (w, h, x, y, a) in enumerate(((27, 7, 13, 11, 66), (34, 8, 14, 10.5, 42), (29, 7, 14.5, 9.5, 20), (33, 8, 12.5, 7.5, -3),
                                         (25, 7, 10, 5.5, -26), (27, 8, 7.5, 3, -49), (19, 6, 4, 0, -72))):
        b = m.bone(f"gem{i}", arm, (x, y, .5), "y", .05 + .05 * i, .025, .2, i * .1)
        m.extrude(b, crystal(w, h, 20 + i, i * .13), x, y, 1.2 - i * .45, 2.4, (0, 0, a), (0, h / 2))
    for i, (w, h, x, y, a) in enumerate(((13, 5, 13.5, 10.5, 54), (15, 5, 13, 9.5, 8), (12, 5, 10, 6.5, -16), (13, 5, 7, 4, -36), (9, 4, 4, 2, -62), (8, 4, 6, 6, 98))):
        m.extrude(arm, crystal(w, h, 40 + i, .4 + i * .17), x, y, 3.0 - i * .12, 2.0, (0, -8, a), (0, h / 2))
    return m


# ---- 19. Verdigris: hammered copper that turns green and is polished again -----------------------------------------------------------
def verdigris():
    m = Wing("verdigris", "Verdigris Wings", "Copper by morning, green by night. Nobody has found the right moment to wax them.", "#4fc7a0", ms=130)
    copper = pal("#3f1a14", "#6e2f20", "#9c4a30", "#c56a47", "#e08c66", "#f6b896")
    patina = pal("#123a38", "#1c5a52", "#2b8070", "#43a88e", "#6acbac", "#a4e8cc")

    def vane(w, h, seed, late):
        """A long vane of bent sheet: cut off at a slant, overlapping scales, one rivet per scale."""
        x, y = grid(w, h)
        q, s = (y - h / 2) / (h / 2), x / w
        mask = (np.abs(q) < np.clip(.45 + x * .10, 0, 1)) & (x < w - 1 - (q + 1) * 2.2)
        # scales: every six pixels a new one, its end is round
        u = np.mod(x + q * q * 2.4, 6)
        v = .72 - .30 * (u < 1) - .16 * q + .13 * ((u > 4.6)) + (noise(w, h, seed, 2) - .5) * .14
        v = np.where(rim(mask) & (q > 0), v - .24, v)
        rivet = (np.abs(u - 3) < .6) & (np.abs(y - h / 2) < .8)
        v = np.where(rivet, .95, v)
        n = noise(w, h, seed + 9, 3)

        def paint(t):
            # the green creeps in from the end and out of the joints, then it goes back
            level = .50 + .30 * math.sin(TAU * (t + late))
            green = (s * .75 + n * .5 - .12 * (u > 2) * (u < 5)) > 1.08 - level * .85
            edge = green & ~((s * .75 + n * .5 - .12 * (u > 2) * (u < 5)) > 1.16 - level * .85)
            k = step(1 - wrap(s * .7 + late - t) * 6, 3)
            vv = np.clip(v + .10 * edge + .16 * k * ~green, 0, .999)
            return np.where(green[..., None], tone(vv, patina), tone(vv, copper)), .03 + .12 * edge + .10 * k * ~green
        return art(w, h, mask, paint)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (6, 6, 3), solid(copper, 3, .5), 2, .4, .7, (0, 0, 30))
    m.box(arm, (15, 3.6, 3), solid(copper, 5, .55), 6.6, 6.2, .9, (0, 0, 50))
    m.box(arm, (12, 3, 2.6), solid(copper, 6, .6), 16.4, 12.6, .8, (0, 0, 8))
    for i, (w, x, y, a) in enumerate(((27, 20, 13, 18), (30, 18.6, 12.4, 2), (31, 16.6, 11.8, -14), (30, 14.2, 11.2, -30), (28, 11.8, 10.2, -45),
                                      (25, 9, 7.6, -59), (21, 6, 4.4, -72), (16, 3.6, 1.6, -84))):
        b = m.bone(f"vane{i}", arm, (x, y, .5), "y", .05 + .045 * i, .03, .2, i * .1)
        m.extrude(b, vane(w, 7, 20 + i, i * .06), x, y, 1.6 - i * .36, 1.0, (0, 0, a), (0, 3.5))
    for i, (w, x, y, a) in enumerate(((13, 19, 13, 0), (14, 16, 12.4, -20), (14, 13, 11.6, -36), (13, 9.6, 8.6, -52), (11, 6.2, 5, -66))):
        m.extrude(arm, vane(w, 6, 40 + i, .3 + i * .08), x, y, 2.8 - i * .12, .9, (0, 0, a), (0, 3))
    return m


# ---- 20. Peacock: open plumes with an eye at the end that looks at you ---------------------------------------------------------------
def peacock():
    m = Wing("royal_peacock", "Royal Peacock Wings", "Every feather has an eye, and every eye has seen you.", "#19b8b0", ms=95)
    green = pal("#04211f", "#07403a", "#0b665a", "#12917c", "#2cc4a0", "#7df0c8")
    blue = pal("#070b2e", "#101a5c", "#1a34a0", "#2a5ee6", "#58a4ff", "#b8e2ff")

    def plume(w, seed, late, r=5):
        h = 2 * r + 1
        x, y = grid(w, h)
        dx, dy = x - (w - r - .5), y - h / 2
        d = np.hypot(dx * .86, dy) / (r + .5)
        d = np.where(dx < 0, np.hypot(dx * .62, dy) / (r + .5), d)      # a drop, not a ball
        eye = d < 1
        stem = (np.abs(dy) < .6) & (dx < 0)
        reach = 1.2 + 2.6 * np.clip(x / w * 1.4, 0, 1)
        barbs = (np.abs(dy) < reach) & (dx < 0) & (x > 2)
        comb = np.mod(np.floor(x - np.abs(dy)), 3) == 0
        mask = eye | stem | barbs
        n = noise(w, h, seed, 2)

        def paint(t):
            k = step(1 - wrap(x / w * .7 + late - t) * 4)
            g = tone(np.clip(.34 + .22 * (x / w) + (n - .5) * .2 - .1 * np.sign(dy) + .30 * k + .26 * stem - .20 * comb * ~stem, 0, .999), green)
            wide = .05 * math.sin(TAU * (t + late))
            col = np.where((d < .82)[..., None], tone(np.clip(.80 - .1 * dy / r + .2 * k, 0, .999), green), g)
            col = np.where((d < .64 + wide)[..., None], tone(np.clip(.62 - .12 * dy / r + .25 * k, 0, .999), blue), col)
            pupil = np.hypot(dx + .4, dy) / (r + .5) < .34 + wide
            col = np.where(pupil[..., None], blue[0], col)
            spark = (np.abs(dx - .6) < .6) & (np.abs(dy + 1) < .6)
            col = np.where(spark[..., None], blue[5], col)
            lit = .04 + .16 * k + .16 * (d < .82) * ~pupil
            return col, lit + .4 * spark
        return art(w, h, mask, paint)

    def scale(w, h, seed, late):
        mask, x, y, s, q = quill(w, h, 1.6, .6, 1.5)
        v = .30 + .5 * s - .15 * q + (noise(w, h, seed, 2) - .5) * .15
        v[rim(mask) & (s > .5)] += .16
        return art(w, h, mask, lambda t: ((lambda k: (tone(np.clip(v + .3 * k, 0, .999), blue), .04 + .2 * k))(step(1 - wrap(s * .5 + late - t) * 4))))

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (5, 6, 2.6), solid(blue[:5], 3, .4), 2, .4, .7, (0, 0, 30))
    m.box(arm, (12, 3.6, 2.8), solid(blue[:5], 5, .5), 5.6, 5.0, .9, (0, 0, 46))
    for i, (w, a) in enumerate(((34, 74), (38, 57), (40, 40), (40, 23), (38, 6), (35, -11), (31, -28), (27, -45), (22, -63))):
        b = m.bone(f"plume{i}", arm, (8, 7, .5), "y", .04 + .05 * i, .05, .22, i * .11)
        m.extrude(b, plume(w, 20 + i, i * .07), 9.4 - i * .6, 8.6 - i * .8, 1.2 - i * .34, .9, (0, 0, a), (0, 5.5))
    for i, (w, a) in enumerate(((22, 65), (25, 48), (26, 31), (26, 14), (24, -3), (21, -20), (18, -37))):
        b = m.bone(f"inner{i}", arm, (8, 7, 1.6), "y", .03, .04, .22, .3 + i * .1)
        m.extrude(b, plume(w, 40 + i, .35 + i * .07, 4), 9 - i * .6, 8.2 - i * .8, 2.4 - i * .1, .8, (0, 0, a), (0, 4.5))
    for i, (w, a) in enumerate(((13, 70), (14, 46), (14, 22), (13, -2), (12, -26), (11, -52))):
        m.extrude(arm, scale(w, 7, 60 + i, i * .1), 8.4 - i * .9, 7.8 - i * 1.0, 3.6 - i * .1, .8, (0, 0, a), (0, 3.5))
    return m


# ---- 21. Luna Moth: pale and quiet, with two long tails --------------------------------------------------------------------------------
def luna():
    m = Wing("luna_moth", "Luna Moth Wings", "She only flies when the moon is full. Tonight she made an exception.", "#a8f0d0", ms=110)
    pale = pal("#2f7a6c", "#4fa48e", "#78c8ac", "#a2e4c8", "#c8f6e0", "#ecfff6")
    night = pal("#1c1230", "#2e1f4a", "#483468", "#6c5490")

    def pane(w, h, outline, root, reach, eye, veins, seed):
        mask = polygon(w, h, outline)
        x, y = grid(w, h)
        far = np.hypot(x - root[0], y - root[1]) / reach
        ang = np.arctan2(y - root[1], x - root[0])
        vein = np.zeros_like(mask)
        for a in veins:
            vein |= (np.abs(np.sin(ang - a)) * far * reach < .55) & (np.cos(ang - a) > 0) & (far > .12)
        edge = rim(mask)
        n = noise(w, h, seed, 3)
        band = mask & (np.abs(far - .80) < .025)
        d = np.hypot(x - eye[0], y - eye[1])
        v = .74 - .26 * np.clip(.5 - far, 0, 1) + (n - .5) * .16

        def paint(t):
            k = step(1 - wrap(far * .6 - t) * 3.2)
            col = tone(np.clip(v - .16 * vein - .22 * band + .22 * k, 0, .999), pale)
            col = np.where(edge[..., None], pale[1], col)
            for size, c in ((4.0, pale[2]), (3.1, night[1]), (1.9, night[3]), (.8, pale[5])):
                col = np.where((d < size)[..., None], c, col)
            return col, .05 + .12 * k * (d > 3.1) + .30 * (d < .8)
        return art(w, h, mask, paint)

    up = pane(34, 27, [(0, 25), (3, 17), (9, 9), (18, 3), (27, 0), (34, 2), (33, 6), (29, 10), (28, 15), (25, 20), (18, 24), (9, 27), (0, 27)],
              (0, 26), 38, (19.5, 12.5), (-.15, -.42, -.68, -.95), 3)
    down = pane(24, 36, [(0, 0), (10, 0), (18, 3), (21, 8), (19, 13), (15, 17), (13, 21), (13, 25), (16, 29), (19, 32), (18, 35), (15, 35), (11, 31), (8, 26), (8, 21), (7, 16), (3, 9), (0, 5)],
                (0, 1), 24, (11.5, 8.5), (.12, .5, .95, 1.25), 5)
    a = m.bone("upper", pivot=(1, 0, .8), axis="y", bend=.42, amp=.05, hz=.25)
    b = m.bone("lower", pivot=(1, -1, .2), axis="y", bend=.72, amp=.06, hz=.25, phase=.15)
    m.extrude(a, up, 1, 0, 1.2, .9, (0, 0, 4), (0, 26))
    m.extrude(b, down, 1, 1, 0, .8, (0, 0, 8), (0, 1))
    # the dark leading edge and a furry body
    m.extrude(a, vine(34, 27, [(0, 25), (4, 16), (10, 9), (19, 3), (31, 1)], 1.6, night, 4), 1, .6, 1.9, 1.2, (0, 0, 4), (0, 26))
    m.box("root", (3.4, 10, 3), solid(pale[2:], 3, .6), 1.4, -.6, .7, (0, 0, -6))
    drift(m, "root", [pale[5], pale[4]], 30, 30, (3, 14, 2.8), ((3, 0), (12, 9), (20, 4), (27, 12)), down=False, lit=.6)
    return m


# ---- 22. Dragonfly: four slim wings like leaded glass, the light runs through the cells ------------------------------------------------
def dragonfly():
    m = Wing("dragonfly", "Dragonfly Wings", "Four slim wings and the shimmer of a summer pond. They never quite hold still.", "#2fd6e8", ms=80)
    frame = pal("#07131c", "#0e2a38", "#1a4a58")
    glass = pal("#123a86", "#1a5cb4", "#1c86cc", "#22b0d6", "#4cd8dc", "#94f2e4", "#dcfff6")

    def blade(w, h, seed, late, curve):
        """Slim at the shoulder, broad behind the middle, round at the end; long veins run through it and fork."""
        x, y = grid(w, h)
        s = x / w
        top = h * .30 - h * .27 * np.sin(np.pi * np.clip(s * .94, 0, 1) ** .7)
        low = h * .36 + h * .62 * np.sin(np.pi * np.clip(s * .985, 0, 1) ** curve) ** .8
        mask = (y > top) & (y < low)
        u = (y - top) / np.maximum(low - top, .1)               # 0 = leading edge, 1 = trailing edge
        edge = rim(mask)
        lead = mask & (y < top + 1.7)
        vein = np.zeros_like(mask)
        for a, start in ((.36, 0), (.66, 0), (.51, .46), (.82, .40)):
            vein |= (np.abs(u - a) * (low - top) < .55) & (s > start) & (s < .93)
        spot = mask & (s > .80) & (s < .90) & (u < .30)
        n = noise(w, h, seed, 3)

        def paint(t):
            wave = .5 + .5 * np.sin(TAU * (s * 1.1 + u * .45 + late - t))
            k = step(1 - wrap(s * .8 + u * .25 + late - t) * 5)
            v = .08 + .30 * wave + .18 * (1 - u) + (n - .5) * .12
            col = tone(np.clip(v + .24 * k, 0, .999), glass)
            col = np.where(vein[..., None], tone(np.clip(v + .20 + .24 * k, 0, .999), glass), col)
            dark = lead | edge | spot
            col = np.where(dark[..., None], tone(np.clip(.4 + .5 * (lead & ~edge), 0, .999), frame), col)
            return col, np.where(dark, 0, .06 + .08 * wave + .12 * k + .08 * vein)
        return art(w, h, mask, paint)

    m.box("root", (3.4, 11, 3.4), solid(frame, 3, .7), 1.2, -1, .7, (0, 0, -6))
    for i, (w, h, y, a, curve, z) in enumerate(((44, 14, 3.5, 36, 1.35, 1.4), (38, 18, -.5, -8, 1.15, 0))):
        b = m.bone(f"wing{i}", pivot=(1, y, .8), axis="y", bend=.36 + .3 * i, amp=.09, hz=.9, phase=i * .5)
        m.extrude(b, blade(w, h, 3 + i, i * .3, curve), 1.4, y, z, .8, (0, 0, a), (0, h * .33))
    drift(m, "root", [glass[5], glass[6]], 30, 26, (4, 14, 2.8), ((3, 0), (12, 9), (20, 4), (27, 12)), lit=.6)
    return m


# ---- 23. Bladestorm: swords for feathers --------------------------------------------------------------------------------------------------
def blades():
    m = Wing("bladestorm", "Bladestorm Wings", "Fourteen swords and not one sheath.", "#d8263c", ms=80)
    steel = pal("#1c222e", "#343d4e", "#566276", "#8290a6", "#b2c0d2", "#dfe8f2", "#ffffff")
    red = pal("#2c060e", "#560c1a", "#8e1428", "#cc2238", "#ff5060")
    dark = pal("#0f0d14", "#1c1822", "#2c2632", "#40384a")

    def sword(w, seed, late):
        """Grip, a swept guard with a red stone, a blade with a fuller and a long point."""
        h = 11
        x, y = grid(w, h)
        dy = y - h / 2
        g = 6                                       # where the guard sits
        blade = (x > g + 1) & (np.abs(dy) < np.minimum(3.5 - .02 * x, (w - x) * .62))
        guard = (np.abs(x - g - .5 + np.abs(dy) * -.4) < 1.2) & (np.abs(dy) < 5.4)
        grip = (x < g) & (x > 1) & (np.abs(dy) < 1.4)
        knob = (x < 2) & (np.abs(dy) < 1.9)
        stone = (np.abs(x - g - .5) < 1.1) & (np.abs(dy) < 1)
        mask = blade | guard | grip | knob
        v = np.where(dy < -2.4, .86, np.where(dy < -.6, .62, np.where(dy < .6, .22, np.where(dy < 2.4, .46, .30))))
        v = np.where((np.abs(dy) > (w - x) * .62 - 1.2) & (x > w - 7), .86 - .45 * (dy > 0), v)
        s = x / w

        def paint(t):
            k = step(1 - wrap(s * .75 + dy * .02 + late - t) * 8, 3)
            col = tone(np.clip(v + .5 * k, 0, .999), steel)
            col = np.where((guard | knob)[..., None], tone(np.clip(.72 - .1 * dy, 0, .999), dark), col)
            col = np.where((grip & ~knob)[..., None], tone(.30 + .28 * (np.mod(np.floor(x + y), 3) == 0), red), col)
            beat = .5 + .5 * math.cos(TAU * (t - late))
            col = np.where(stone[..., None], red[3 + (beat > .5)], col)
            return col, np.where(stone, .3 + .4 * beat, blade * (.03 + .32 * k))
        return art(w, h, mask, paint)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.12, amp=.02, hz=.2)
    m.box("root", (5, 6, 3), solid(dark, 3, .5), 2, .4, .7, (0, 0, 30))
    m.box(arm, (17, 3.6, 3), solid(dark, 5, .5), 6.6, 6.8, .3, (0, 0, 52))
    for i, (w, x, y, a) in enumerate(((37, 14, 17, 62), (42, 13.6, 15, 42), (43, 12.4, 12.4, 23), (41, 10.6, 9.6, 4), (37, 8.6, 6.8, -15), (32, 6.4, 4, -35), (26, 4, 1.4, -57))):
        b = m.bone(f"sword{i}", arm, (x, y, .5), "y", .04 + .05 * i, .03, .24, i * .12, bob=.35)
        m.extrude(b, sword(w, 20 + i, i * .08), x, y, 2.2 - i * .6, 1.3, (0, 0, a), (1, 5.5))
    return m


# ---- 24. Endgate: a wing-shaped window into the End ----------------------------------------------------------------------------------------
def endgate():
    m = Wing("endgate", "Endgate Wings", "Not a picture of the sky. An opening.", "#7c5cff", ms=90)
    frame = pal("#07060d", "#120e1e", "#221938", "#3a2a60", "#6a4cb0")
    space = pal("#04060f", "#070d1c", "#0a1a2c", "#0e2c40", "#134656")
    stars = pal("#3f7c8c", "#5cc4bc", "#8a7cf0", "#c8bcff")

    def window(w, h, outline, seed, drop=0.0):
        mask = polygon(w, h, outline)
        x, y = grid(w, h)
        edge = rim(mask, True)
        second = rim(mask & ~edge)
        ix, iy = np.floor(x).astype(int), np.floor(y).astype(int)
        r = np.random.RandomState(seed)
        # three star fields, each one slides its own way and is back in place after one loop
        fields = []
        for size, vx, vy, many in ((16, 1, 1, 7), (16, 0, 1, 6), (32, 2, -2, 16)):
            tile = -np.ones((size, size), int)
            for j in range(many):
                tile[r.randint(size), r.randint(size)] = j % 4
            fields.append((tile, size, vx, vy))
        cloud = [noise(48, 48, seed + j, 4, 16) for j in (1, 2)]
        ang = np.arctan2(y - h / 2, x - w / 2)

        def paint(t):
            f = int(round(t * FRAMES))
            n = (cloud[0][iy % 48, (ix + f) % 16] + cloud[1][iy % 48, (ix - f) % 16]) / 2
            col = tone(np.clip((n - .22) * 1.5, 0, .999), space)
            lit = .25 + .3 * n
            for tile, size, vx, vy in fields:
                z = tile[(iy + vy * f) % size, (ix + vx * f) % size]
                col = np.where((z >= 0)[..., None], stars[np.maximum(z, 0)], col)
                lit = np.where(z >= 0, .85, lit)
            k = step(1 - wrap(ang / TAU * 1.0 - t) * 5)
            col = np.where(second[..., None], tone(np.clip(.55 + .44 * k, 0, .999), frame), col)
            col = np.where(edge[..., None], tone(np.clip(.22 + .30 * k, 0, .999), frame), col)
            lit = np.where(second, .10 + .55 * k, np.where(edge, .12 * k, lit))
            return col, lit
        return art(w, h, mask, paint)

    big = [(0, 26), (3, 18), (8, 10), (15, 4), (24, 0), (36, 0), (33, 5), (38, 7), (33, 12), (37, 15), (31, 19), (33, 23), (26, 25), (27, 30), (20, 30), (19, 35), (13, 33), (9, 37), (6, 32), (0, 31)]
    a = m.bone("gate", pivot=(1, 0, .8), axis="y", bend=.40, amp=.03, hz=.22)
    m.extrude(a, window(39, 38, big, 3), 1, 0, .8, 1.6, (0, 0, 0), (0, 28))
    m.box("root", (4, 9, 3), solid(frame[:4], 3, .4), 1.6, -.4, .7, (0, 0, -10))
    # pieces broken out of its rim, they hold their own bit of sky
    for i, (w, h, x, y, pts) in enumerate(((7, 8, 39, 21, [(0, 3), (4, 0), (7, 4), (3, 8)]), (6, 6, 39, 9, [(0, 2), (4, 0), (6, 4), (2, 6)]), (6, 7, 29, -4, [(1, 0), (6, 2), (4, 7), (0, 4)]))):
        b = m.bone(f"piece{i}", a, (x, y, .8), "z", 0, .16, .2, i * .3, bob=.8)
        m.extrude(b, window(w, h, pts, 11 + i), x, y, 1.0, 1.4, (0, 0, 0), (w / 2, h / 2))
    return m


# ---- 25. Maple: a crown of October leaves ---------------------------------------------------------------------------------------------------
def maple():
    m = Wing("red_maple", "Red Maple Wings", "They have been falling since October and there are always more.", "#e8432a", ms=110)
    wood = pal("#170c0a", "#291612", "#3f231b", "#5a3527")
    warm = pal("#3c0a0c", "#651012", "#961a18", "#c62e1e", "#e8502a", "#fa7c42", "#ffae78")
    HALF = [(0, .06), (.20, .01), (.38, .07), (.30, .18), (.25, .27), (.42, .33), (.60, .50), (.44, .53), (.36, .62), (.19, .54), (.20, .66), (.23, .79), (.10, .85), (0, 1)]

    def leaf(n, seed, late, base):
        """A maple leaf, its stalk at the left, its tip at the right."""
        k = n - 3
        pts = [(3 + v * k, n / 2 - u * k * .98) for u, v in HALF] + [(3 + v * k, n / 2 + u * k * .98) for u, v in HALF[::-1]]
        x, y = grid(n, n)
        dy = y - n / 2
        dx = x - 3 - .14 * k
        mask = polygon(n, n, pts) | ((np.abs(dy) < .6) & (x < 5))
        ang, far = np.arctan2(dy, dx), np.hypot(dx, dy)
        vein = np.zeros_like(mask)
        for a in (0, .80, -.80):
            vein |= (np.abs(np.sin(ang - a)) * far < .55) & (np.cos(ang - a) > 0) & (far < k * .62)
        v = base + .20 * far / k - .10 * np.sign(dy) + (noise(n, n, seed, 3) - .5) * .16
        v = np.where(rim(mask), v - .24, v)
        v = np.where(vein, v + .20, v)

        def paint(t):
            q = step(1 - wrap(far / k * .5 + late - t) * 3.4)
            return tone(np.clip(v + .20 * q, 0, .999), warm), .03 + .20 * q + .10 * vein * q
        return art(n, n, mask, paint)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (5, 5, 2.6), solid(wood, 3, .5), 2, .4, .6, (0, 0, 25))
    m.extrude(arm, vine(32, 26, [(1, 24), (7, 15), (14, 9), (23, 5), (30, 2)], 1.9, wood, 4), 1.5, .4, .4, 2.0, (0, 0, 0), (1, 24))
    m.extrude(arm, vine(24, 16, [(1, 1), (8, 3), (15, 7), (22, 14)], 1.5, wood, 6), 5, 5, .2, 1.6, (0, 0, 0), (1, 1))
    rows = (((23, 19, 18, 72), (25, 24, 14, 34), (24, 23, 7, -2), (23, 17, 1, -36), (20, 9, -3, -68)),
            ((19, 14, 13, 58), (20, 14, 7, 8), (18, 9, 2, -36)))
    for j, row in enumerate(rows):
        for i, (n, x, y, a) in enumerate(row):
            b = m.bone(f"leaf{j}_{i}", arm, (x, y, j), "y" if i % 2 else "z", .08, .07, .24, i * .17 + j * .3)
            m.extrude(b, leaf(n, 10 * j + i, i * .12 + j * .2, (.46, .62, .38)[(i + 2 * j) % 3]), x, y, 2.0 + j * 1.7 + .7 * (i % 2), .8, (0, -8 * j, a), (0, n / 2))
    b = m.bone("fall", pivot=(12, 0, 5), hz=.2, bob=.4)
    drift(m, b, [warm[4], warm[3], warm[5]], 34, 36, (4, 18, 5.4), ((3, 0), (13, 9), (22, 4), (30, 12)), lit=.12, size=2)
    return m


# ---- 26. Tidecaller: two breaking waves ------------------------------------------------------------------------------------------------------
def tide():
    m = Wing("tidecaller", "Tidecaller Wings", "A wave, a moment before it breaks. It has been that moment for a while.", "#2a9dff", ms=85)
    sea = pal("#06183a", "#0a2a62", "#0e4590", "#1468c0", "#2a94e2", "#62c0f4", "#a8e4ff")
    foam = pal("#a8d8f4", "#d4eefc", "#ffffff")

    def wave(w, h, spine, thick, seed, late):
        curve = path(spine)
        d, s, side = along(w, h, curve)
        full = thick * np.clip(.42 + 1.1 * np.sin(np.pi * np.clip(s, 0, 1) ** .8) ** .8, 0, 1) * np.where(s > .82, np.clip((1.04 - s) / .22, .25, 1), 1)
        body = d < full
        u = side * d / np.maximum(full, .1)                     # -1 = the crest, 1 = the hollow
        x, y = grid(w, h)
        n = noise(w, h, seed, 2)
        crest = body & (u < -.62 + .25 * (s > .7)) & (s > .30)

        def spray(t):
            # fingers of foam reach over the crest
            fing = np.abs(np.mod(s * 9 - t * 1, 1) - .5) * 2
            return body | ((side < 0) & (s > .38) & (d < full + 2.6 * fing ** 2 * np.clip((s - .38) * 3, 0, 1)))

        def paint(t):
            flow = np.mod(u * 1.9 + .22 * np.sin(TAU * (s * 1.5 - t)) + .5, 1)
            stripe = step(1 - np.abs(flow - .5) * 3.4, 3)
            k = step(1 - wrap(s * 1.0 - t + late + (n - .5) * .1) * 4)
            col = tone(np.clip(.30 - .16 * u + .34 * stripe + .20 * k * (stripe > 0) + (n - .5) * .08, 0, .999), sea)
            white = ~body | crest & (np.mod(s * 9 - t + n * .5, 1) < .72) | body & (s > .90)
            col = np.where(white[..., None], tone(np.clip(.95 - .5 * n + .2 * k, 0, .999), foam), col)
            return col, np.where(white, .16, .06 + .10 * stripe + .22 * k * (stripe > 0))
        return art(w, h, spray, paint)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.22, amp=.03, hz=.22)
    low = m.bone("low", pivot=(1, 0, .2), axis="y", bend=.45, amp=.05, hz=.22, phase=.2)
    m.box("root", (4, 7, 2.6), solid(sea[:5], 3, .5), 1.8, .2, .6, (0, 0, 10))
    for i, (z, dx, dy, a, late) in enumerate(((1.0, 0, 0, 0, 0), (.1, -1, -5, -11, .35))):
        m.extrude(arm, wave(46, 44, [(3, 36), (10, 22), (20, 12), (31, 9), (39, 14), (39, 22)], 6.5, 3 + i, late), 1 + dx, dy, z, 0, (0, 0, a), (2, 36), gap=.45)
    for i, (z, dx, dy, a, late) in enumerate(((-.8, 0, -1, 0, .6), (-1.6, -1, -4, -16, .85))):
        m.extrude(low, wave(38, 32, [(3, 8), (13, 8), (23, 11), (30, 17), (29, 24)], 5.4, 6 + i, late), 1 + dx, dy, z, 0, (0, 0, a), (2, 8), gap=.45)
    drift(m, "root", [foam[2], sea[6], foam[1]], 36, 34, (4, 20, 2.8), ((4, 0), (13, 9), (22, 4), (31, 12), (27, 7)), lit=.4, size=2)
    return m


# ---- 27. Glitch: feathers that do not load properly -----------------------------------------------------------------------------------------
def glitch():
    m = Wing("glitch", "Glitch Wings", "Feather not found. Showing feather instead.", "#ff2fa8", ms=70)
    ink = pal("#08080e", "#10111b", "#1a1c2b", "#282b40")
    cyan, pink = pal("#0a4a58", "#12a4b8", "#2cf0ff", "#c8fdff"), pal("#5a0c40", "#c01c80", "#ff2fa8", "#ffc4e8")

    def feather(w, h, seed, late):
        W, H = w + 6, h + 4
        x, y = grid(W, H)
        r = np.random.RandomState(seed)
        shape = lambda px, py: (np.abs(py) < np.minimum(h / 2, 1.2 + px * .4)) & (px > 0) & (px < w - (py + h / 2) * 1.1)
        cuts = np.sort(r.choice(np.arange(5, w - 2, 3), 3, replace=False))
        slab = np.searchsorted(cuts, x - 3)
        jumps = [r.randint(-2, 3, 4) for _ in range(4)]
        when = r.randint(0, FRAMES, 2)

        def shift(t):
            f = int(round(t * FRAMES))
            for j, a in enumerate(when):
                if (f - a) % FRAMES < 3:
                    j2 = (jumps[j] if (f - a) % FRAMES != 1 else jumps[j + 2]).copy()
                    j2[0] = 0
                    return j2[slab], True
            return np.zeros_like(slab), False

        def layers(t):
            dy, broken = shift(t)
            px, py = x - 3, y - H / 2 - dy
            o = 1 + broken
            return shape(px, py), shape(px - o, py - .0) , shape(px + o, py - 1), px, py, broken

        def paint(t):
            a, b, c, px, py, broken = layers(t)
            scan = np.mod(np.floor(px) - int(round(t * FRAMES)), 8) == 0
            col = tone(np.clip(.45 - .08 * py + .22 * scan, 0, .999), ink)
            lit = np.zeros((H, W)) + .02
            k = step(1 - wrap(px / w * .8 + late - t) * 4)
            for z, p in ((rim(a) & (py <= 0), cyan), (rim(a) & (py > 0), pink)):
                col = np.where(z[..., None], tone(np.clip(.45 + .5 * k, 0, .999), p), col)
                lit = np.where(z, .45 + .4 * k, lit)
            shaft = a & (np.abs(py) < .6) & (np.mod(np.floor(px), 4) < 2) & (px < w * .8)
            col = np.where(shaft[..., None], ink[3] + 20, col)
            for z, p in ((b & ~a, cyan), (c & ~a & ~b, pink)):
                col = np.where(z[..., None], p[2 if broken else 1], col)
                lit = np.where(z, .7 if broken else .35, lit)
            return col, lit

        def mask(t):
            a, b, c, *_ = layers(t)
            return a | b | c
        return art(W, H, mask, paint)

    def bar(face, w, h):
        c, g = blank(w, h)
        for f in range(FRAMES):
            c[f, ..., :3] = ink[1]
            c[f, ..., 3] = 255
            if face in ("back", "front", "top"):
                q = (np.mod(np.arange(w) - f, 8) < 2)
                c[f, h // 2, q, :3] = cyan[2]
                g[f, h // 2, q, :3] = cyan[2]
        return done(c, g)

    arm = m.bone("arm", pivot=(1, 0, .8), axis="y", bend=.13, amp=.02, hz=.2)
    m.box("root", (5, 6, 3), solid(ink, 3, .5), 2, .4, .7, (0, 0, 30))
    m.box(arm, (14, 3, 3), bar, 6.2, 5.8, .6, (0, 0, 50))
    for i, (w, a) in enumerate(((31, 62), (35, 46), (36, 30), (34, 14), (31, -3), (28, -20), (27, -37), (25, -54), (20, -72))):
        b = m.bone(f"f{i}", arm, (10, 10, .8), "y", .05 + .05 * i, .03, .22, i * .1)
        m.extrude(b, feather(w, 7, 20 + i, i * .09), 11 - i * 1.05, 11 - i * 1.15, 1.9 - i * .45, 0, (0, 0, a), (3, 5.5), gap=.35)
    for i, (w, a) in enumerate(((17, 54), (18, 30), (18, 6), (16, -18), (14, -44))):
        m.extrude(arm, feather(w, 6, 40 + i, .4 + i * .1), 10.4 - i * 1.6, 10.4 - i * 1.7, 3.2 - i * .1, 0, (0, 0, a), (3, 5), gap=.3)
    return m


THIRD = [geode, verdigris, peacock, luna, dragonfly, blades, endgate, maple, tide, glitch]
