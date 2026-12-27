"""The second round of frame-by-frame auras: three of space (Black Hole, Planets, Spiral Galaxy), then bats, jellyfish, a phoenix,
sharks, a glitched skull, arcade critters and thunderclouds. Same rules as aura_anim_art.py; a picture may be up to 48 x 48, wide ones
(48 x 24) fill one cell and get their shape back from the quad. Run it with an output path for a contact sheet.
"""
import sys

import numpy as np
from PIL import Image, ImageDraw

from aura_anim_art import N, TAU, blank, dot, fill, noise

BIG = 48


def grid(w, h):
    ys, xs = np.mgrid[0:h, 0:w]
    return xs + 0.5 - w / 2, ys + 0.5 - h / 2


def rim(px, col):
    """A one pixel outline round what is drawn."""
    seen = px[..., 3] > 0
    p = np.pad(seen, 1)
    near = p[:-2, 1:-1] | p[2:, 1:-1] | p[1:-1, :-2] | p[1:-1, 2:]
    fill(px, near & ~seen, col)
    return px


def poly(px, points, col):
    im = Image.new("1", (px.shape[1], px.shape[0]))
    ImageDraw.Draw(im).polygon([(round(x), round(y)) for x, y in points], fill=1)
    fill(px, np.array(im), col)


def steps(px, mask, v, cols, low=0.0, high=1.0):
    """Fills the mask with flat steps of colour, dark to bright."""
    k = np.clip(((v - low) / (high - low) * len(cols)).astype(int), 0, len(cols) - 1)
    for i, col in enumerate(cols):
        fill(px, mask & (k == i), col)


def rows(art, pal):
    px = blank(len(art[0]), len(art))
    for y, row in enumerate(art):
        for x, ch in enumerate(row):
            if ch in pal:
                dot(px, x, y, pal[ch])
    return px


def blackhole(t):
    cols = (0x4A1480, 0x8A22C8, 0xE040D8, 0xFF9AE8, 0xFFFFFF)
    px = blank(BIG, BIG)
    x, y = grid(BIG, BIG)
    lean = -0.3
    u, v = x * np.cos(lean) - y * np.sin(lean), x * np.sin(lean) + y * np.cos(lean)
    d = np.hypot(x, y)
    flat = 0.27
    r = np.hypot(u, v / flat)
    a = np.arctan2(v / flat, u) / TAU
    # the disk: streaks running round, faster to the eye on the bright side
    streak = noise((a - t / 3) * 12 + r * 0.22, r * 0.45, 4, 64, 3)
    light = 0.95 - (r - 11) / 15 + (streak - 0.5) * 0.9 + 0.12 * -np.sign(u) * np.minimum(1, np.abs(u) / 12)
    disk = (r > 11.5) & (r < 23.3 + 1.5 * (streak - 0.5))
    steps(px, disk, light, cols)
    # light bent up and over the hole, then the hole, then the near half of the disk
    bent = noise((np.arctan2(y, x) / TAU - t / 3) * 12, d * 0.4, 4, 16, 5)
    steps(px, (d < 12.6) & (d >= 9), 1.0 - (d - 9) / 5 + (bent - 0.5) * 0.7, cols[1:])
    fill(px, d < 9.6, 0xFFFFFF)
    fill(px, d < 8.7, 0x07030F)
    steps(px, disk & (v > 0), light + 0.1, cols)
    return px


def globe(t, seed, size, cols, bands=0.0, caps=None, land=None, spot=None):
    """A turning ball; its map repeats after half a turn, so eight pictures close the loop."""
    px = blank()
    x, y = grid(N, N)
    d = np.hypot(x, y) / size
    on = d < 1
    z = np.sqrt(np.clip(1 - d * d, 0, 1))
    lat = np.clip(y / size, -1, 1)
    lon = np.arctan2(x / size, np.maximum(z, 1e-3)) / TAU + t / 2
    n = noise(lon * 8, lat * 2.6 + 4, 4, 16, seed)
    if bands:
        n = 0.5 + 0.5 * np.sin(lat * bands + (n - 0.5) * 1.6)
    light = (-0.55 * x - 0.6 * y) / size + 0.62 * z
    if land:
        sea = n < 0.52
        steps(px, on & sea, light, cols, -0.1, 0.8)
        steps(px, on & ~sea, light, land, -0.1, 0.8)
    else:
        steps(px, on, n * 0.62 + light * 0.45, cols, 0.05, 0.95)
    if spot:
        s = (((lon * 2 + 0.5) % 1 - 0.5) * 6) ** 2 + ((lat - 0.3) * 4.5) ** 2
        fill(px, on & (s < 0.75), spot)
    if caps:
        fill(px, on & (np.abs(lat) > 0.8 + 0.12 * (n - 0.5)), caps)
    # the night side
    dark = on & (light < -0.02)
    px[dark, :3] = (px[dark, :3] * 0.42 + np.array((8, 6, 26))).astype(np.uint8)
    return px


def saturn(t):
    ball = globe(t, 9, 6.9, (0xA8743A, 0xD6A052, 0xF0CC82, 0xFFEBB8), bands=9)
    px = blank()
    x, y = grid(N, N)
    lean = -0.32
    u, v = x * np.cos(lean) - y * np.sin(lean), x * np.sin(lean) + y * np.cos(lean)
    r = np.hypot(u, v / 0.3)
    ring = (r > 8.4) & (r < 12.2)
    band = np.where(r < 9.6, 0, np.where(r < 11.2, 2, 1))
    for i, col in enumerate((0x9A7850, 0xC49C68, 0xF4DCAA)):
        fill(px, ring & (band == i), col)
    on = ball[..., 3] > 0
    px[on] = ball[on]
    for i, col in enumerate((0x9A7850, 0xC49C68, 0xF4DCAA)):
        fill(px, ring & (v > 0) & (band == i), col)
    return px


def spiral(t):
    cols = (0x3D2BA8, 0x4F5CF0, 0x6FB0FF, 0xD0EEFF)
    px = blank(BIG, BIG)
    x, y = grid(BIG, BIG)
    lean = 0.35
    u, v = x * np.cos(lean) - y * np.sin(lean), (x * np.sin(lean) + y * np.cos(lean)) / 0.62
    r = np.hypot(u, v)
    a = np.arctan2(v, u) + t * np.pi
    wind = 2.5 * np.log(np.maximum(r, 1) / 3)
    arm = 0.5 + 0.5 * np.cos(2 * (a - wind))
    speck = noise((a / np.pi) * 7, r * 0.55, 7, 32, 12)
    light = arm ** 0.8 * (1.3 - r / 30) + (speck - 0.5) * 0.55
    on = (light > 0.42) & (r < 23)
    steps(px, on, light, cols, 0.42, 1.15)
    # young pink stars along the arms, the bright heart
    fill(px, on & (speck > 0.8) & (arm > 0.6) & (r > 7), 0xFF6AD0)
    core = np.hypot(u, v * 0.8)
    fill(px, core < 6.2, 0xFFB46A)
    fill(px, core < 4.6, 0xFFE3A0)
    fill(px, core < 2.8, 0xFFFFFF)
    return px


def comet(f):
    """Flying to the right, its tail flickering."""
    px = blank(24, 8)
    rng = np.random.default_rng(40 + f)
    for x in range(19):
        k = x / 18
        half = 0.4 + 1.9 * k * k
        for y in range(8):
            off = abs(y - 3.5)
            if off <= half + 0.3 and rng.random() < 0.35 + 0.9 * k:
                dot(px, x, y, 0xE9F7FF if off < half * 0.4 and k > 0.5 else 0x7FD0FF if k > 0.35 else 0x4A6CF0)
    for x, y in ((c, r) for c in range(17, 23) for r in range(1, 7)):
        if np.hypot(x - 19.5, y - 3.5) < 2.6:
            dot(px, x, y, 0xFFFFFF)
    return px


def bat(f):
    """Seen from the front; the wings beat down and fold on the way up."""
    lift = (0.95, 0.45, -0.2, -0.75, -0.35, 0.5)[f]
    span = (10.5, 11.5, 11.5, 9.0, 8.0, 9.0)[f]
    px = blank()
    c, y0 = 11.5, 11 - 1.2 * lift
    for side in (-1, 1):
        for i in range(2, int(span) + 1):
            k = i / span
            top = y0 - lift * 7.5 * np.sin(min(1, k * 1.25) * np.pi / 2) + 3.2 * lift * max(0, k - 0.55) * 2 - 1
            scallop = abs(np.sin(k * np.pi * 2.6)) * 2.2
            low = top + 1 + (1 - k) * 4.2 + scallop * (1 - k * 0.5)
            for y in range(int(round(top)), int(round(low)) + 1):
                bone = y == int(round(top)) or i in (int(span * 0.42), int(span * 0.78))
                dot(px, c + side * (i + 0.5) - 0.01, y, 0xC49CFF if bone else 0x7440C4)
    x, y = grid(N, N)
    fill(px, np.hypot(x / 2.6, (y + 11.5 - y0 - 1) / 4) < 1, 0x4A2690)
    fill(px, np.hypot(x / 3.2, (y + 11.5 - y0 + 2) / 2.6) < 1, 0x5A30A8)
    top = int(round(y0)) - 5
    for side in (0, 1):
        ear = 9 if side == 0 else 14
        dot(px, ear, top, 0x5A30A8)
        dot(px, ear, top - 1, 0x5A30A8)
        dot(px, ear + (1 if side == 0 else -1), top, 0x5A30A8)
        eye = 10 if side == 0 else 13
        dot(px, eye, top + 3, 0xFF3048)
        dot(px, eye, top + 5, 0xFFFFFF)
    return px


def jelly(t):
    cols = (0x7A2AC0, 0xC050E8, 0xFF8CE0, 0xFFD6F6)
    px = blank()
    beat = np.sin(TAU * t)
    wide, tall = 7.6 + 1.5 * beat, 7.6 - 1.3 * beat
    base = 11
    x, y = grid(N, N)
    y = y + 12 - base
    # tentacles first, trailing behind the beat
    for i, at in enumerate((-0.72, -0.36, 0, 0.36, 0.72)):
        long = (8, 11, 9, 12, 8)[i]
        for k in range(long):
            sway = np.sin(TAU * (t - k * 0.085) + i * 0.7) * (0.3 + k * 0.17)
            col = (0x49C8F0 if i % 2 else 0xC050E8) if k < long * 0.7 else 0x8AF0FF if i % 2 else 0xFF8CE0
            dot(px, 11.5 + at * wide * (1 - k * 0.02) + sway, base + k, col)
            if i % 2 == 0 and k < long * 0.5:
                dot(px, 12.5 + at * wide + sway, base + k, 0x7A2AC0)
    dome = (np.hypot(x / wide, y / tall) < 1) & (y < 0.6)
    steps(px, dome, 0.62 - (x * 0.6 + y * 0.55) / 9 - np.hypot(x / wide, y / tall) * 0.45, cols, -0.1, 0.95)
    fill(px, dome & (y > -1), 0x7A2AC0)
    for i in range(5):
        dot(px, 11.5 + (i - 2) * wide * 0.44, base, 0xFFD6F6)
    dot(px, 11.5 - wide * 0.45, base - tall * 0.55, 0xFFFFFF)
    dot(px, 12.5 - wide * 0.45, base - tall * 0.62, 0xFFFFFF)
    return px


def phoenix(t):
    """Flying to the right, 48 x 48: tail of flames, two wings beating."""
    px = blank(BIG, BIG)
    beat = np.sin(TAU * t)
    drop = 2.0 * -np.sin(TAU * t + 0.6)
    y0 = 25 + drop
    red, orange, gold, pale = 0xC81E14, 0xF2641A, 0xFFB52A, 0xFFF0A8

    def wing(x, y, h, cols):
        # a broad wing h high (negative: beaten down), feathers fingering out behind
        for col, part in zip(cols, (1.0, 0.72, 0.42)):
            tip, rear = (x - 7 * part, y - h * part), (x - 9 * part, y + 1)
            pts = [(x + 6, y + 1), (x + 5 * part, y - h * 0.55 * part), tip]
            for k in range(1, 6):
                mx, my = tip[0] + (rear[0] - tip[0]) * k / 6, tip[1] + (rear[1] - tip[1]) * k / 6
                out = 7 * part * (1 - k * 0.1)
                pts += [(mx + 1, my), (mx - out, my + (0.12 * h - 1) * part)]
            poly(px, pts + [rear], col)

    up = 5 + 15 * beat
    wing(30, y0 - 1, up * 0.85 + 3, (0x8E1410, 0xA81A10, 0xC8361A))
    # tail: three streamers waving behind
    for i, (long, lift, col) in enumerate(((21, 0.28, red), (17, -0.12, red), (23, 0.08, orange))):
        for k in range(long):
            y = y0 + 2 + lift * k + np.sin(TAU * (t + k * 0.045) + i * 1.3) * (0.4 + k * 0.1)
            thick = 2 if k < long * 0.55 else 1
            for j in range(-thick + 1, thick):
                dot(px, 20 - k, y + j, gold if j == 0 and k < long * 0.6 else col)
        eye = 20 - long
        dot(px, eye, y, pale)
        dot(px, eye + 1, y, gold)
    x, y = grid(BIG, BIG)
    x, y = x + 24 - 26, y + 24 - y0
    body = np.hypot((x + y * 0.3) / 9, y / 4.4) < 1
    steps(px, body, 0.5 + (y + 1) / 8, (red, orange, gold))
    poly(px, [(31, y0 - 2), (37, y0 - 8), (41, y0 - 7), (39, y0 - 3), (33, y0 + 3)], orange)
    hx, hy = 39, int(round(y0 - 7))
    xx, yy = np.mgrid[0:BIG, 0:BIG][::-1]
    fill(px, np.hypot(xx - hx, yy - hy) < 3.2, orange)
    fill(px, np.hypot(xx - hx - 0.5, yy - hy - 0.8) < 2, gold)
    for k, (dx, dy) in enumerate(((-2, -4), (-3, -5), (-4, -5), (0, -4), (-1, -5), (-2, -6), (-3, -7))):
        dot(px, hx + dx, hy + dy, gold if k > 2 else red)
    for dx, dy in ((3, 0), (4, 0), (5, 1), (3, 1), (4, 1)):
        dot(px, hx + dx, hy + dy, pale)
    dot(px, hx + 1, hy - 1, 0x3A0A08)
    wing(26, y0, up, (red, orange, gold))
    return px


SKULL = (
    "................",
    "...XXXXXXXXXX...",
    "..XWWWWWWWWWWX..",
    ".XWWWWWWWWWWWGX.",
    ".XWWWWWWWWWWWGX.",
    ".XWXXXWWWXXXWGX.",
    ".XWXXXWWWXXXWGX.",
    ".XWXXXWWWXXXGGX.",
    ".XWWWWWXWWWWGGX.",
    "..XWWWXXXWWGGX..",
    "...XWWWWWWGGX...",
    "...XWXWXWXWGX...",
    "...XWXWXWXWGX...",
    "...XGGGGGGGGX...",
    "....XXXXXXXX....",
    "................",
)


def glitch(f):
    """A skull on a broken screen: torn rows, its red and blue pulled apart, bars of noise."""
    art = rows(SKULL, {"X": 0x14101E, "W": 0xF4F6FF, "G": 0xA9B0CC})
    px = blank()
    rng = np.random.default_rng(70 + f)
    shift = np.zeros(16, int)
    apart = (1, 1, 2, 1, 3, 1, 1, 4)[f]
    for _ in range((0, 1, 3, 1, 4, 0, 2, 5)[f]):
        y = rng.integers(1, 13)
        shift[y:y + rng.integers(1, 4)] = rng.integers(-4, 5)
    light = art[..., 0] > 100
    for off, col in ((-apart, 0x18E8F0), (apart, 0xFF2070)):
        for y in range(16):
            for x in range(16):
                if art[y, x, 3] and (light[y, x] or x in (1, 2, 13, 14)):
                    dot(px, 4 + x + off + shift[y], 4 + y, col)
    for y in range(16):
        for x in range(16):
            if art[y, x, 3] and not (f == 7 and y % 4 == 1):
                dot(px, 4 + x + shift[y], 4 + y, (int(art[y, x, 0]) << 16) | (int(art[y, x, 1]) << 8) | int(art[y, x, 2]))
    for _ in range((1, 2, 4, 2, 5, 1, 3, 7)[f]):
        x, y, w = rng.integers(0, 18), rng.integers(1, 22), rng.integers(2, 7)
        col = (0x18E8F0, 0xFF2070, 0xF4F6FF, 0xB6FF3A)[rng.integers(0, 4)]
        for k in range(w):
            dot(px, x + k, y, col)
    return px


def shark(t):
    """Swimming to the right, 48 x 24; from the side a beating tail grows and shrinks."""
    px = blank(BIG, N)
    beat = np.sin(TAU * t)
    back, side, belly, dark = 0x3E5C7E, 0x5F86AC, 0xE8F2FA, 0x263C58
    reach = 7.5 + 2.5 * beat
    x0 = 10
    mid = 12.5
    poly(px, [(x0 + 2, mid - 1), (x0 - reach, mid - 9), (x0 - reach * 0.45, mid - 1), (x0 - reach * 0.8, mid + 6), (x0 + 2, mid + 1)], back)
    poly(px, [(24, 7), (20.5, 1), (19, 1), (17, 7)], back)
    poly(px, [(13, 10), (10, 7), (10, 11)], back)
    for x in range(x0, 46):
        k = (x - x0) / 36
        top = mid - 1 - 5.4 * np.sin(min(1, k * 1.5) * np.pi / 2) * (1 if k < 0.66 else 1 - ((k - 0.66) / 0.34) ** 2 * 0.8)
        low = mid + 0.6 + 4.6 * np.sin(min(1, k * 1.7) * np.pi / 2) * (1 if k < 0.6 else 1 - ((k - 0.6) / 0.4) ** 1.6)
        for y in range(int(round(top)), int(round(low)) + 1):
            v = (y - top) / max(1, low - top)
            dot(px, x, y, back if v < 0.36 else side if v < 0.62 else belly)
    poly(px, [(30, 16), (23 - 1.5 * beat, 22), (21 - 1.5 * beat, 22), (24, 15)], back)
    for k in range(3):
        for j in range(4):
            dot(px, 31 + k * 2 - (j == 3), 10 + j, dark)
    dot(px, 40, 10, 0x0A101C)
    dot(px, 40, 9, 0x0A101C)
    dot(px, 41, 9, 0xFFFFFF)
    # the mouth: a dark cut under the snout, teeth in it
    for k in range(6):
        dot(px, 37 + k, 15 - k // 3, 0x7A1426)
        if k % 2 == 0:
            dot(px, 37 + k, 16 - k // 3, 0xFFFFFF)
    return px


CRITTERS = (
    ((".....BB.....", "......B.....", "...AAAAAA...", "..AAWWWWAA..", ".AAWWXXWWAA.", ".AAWWXXWWAA.", ".AAAWWWWAAA.", ".AAAAAAAAAA.", ".ABAABBAABA.", ".A..A..A..A."),
     (".....BB.....", ".....B......", "...AAAAAA...", "..AAWWWWAA..", ".AAWXXWWWAA.", ".AAWXXWWWAA.", ".AAAWWWWAAA.", ".AAAAAAAAAA.", ".ABAABBAABA.", "..A..AA..A..")),
    (("....AAAA....", "..AAAAAAAA..", ".AAAAAAAAAA.", ".AXXAAAAXXA.", ".AXWAAAAXWA.", ".AAAAAAAAAA.", ".BBAABBAABB.", "..A..AA..A..", ".A..A..A..A.", "A..........A"),
     ("....AAAA....", "..AAAAAAAA..", ".AAAAAAAAAA.", ".AXXAAAAXXA.", ".AWXAAAAWXA.", ".AAAAAAAAAA.", ".BBAABBAABB.", "...A.AA.A...", "..A.A..A.A..", "...A....A...")),
    ((".....AA.....", "....AAAA....", "...AAAAAA...", "..AAXAAXAA..", ".AAAXAAXAAA.", ".AAAAAAAAAA.", ".B.BAAAAB.B.", "....A..A....", "...A.AA.A...", "..A.A..A.A.."),
     (".....AA.....", "....AAAA....", "...AAAAAA...", "..AAXAAXAA..", ".AAAXAAXAAA.", ".AAAAAAAAAA.", "..BBAAAABB..", "...A.AA.A...", "..A......A..", "...A....A...")),
)


def critters():
    out = []
    for (one, two), (a, b) in zip(CRITTERS, ((0x5CFF6A, 0x1FA83C), (0xFF4FD0, 0xA81E90), (0x3FD8FF, 0x1878D0))):
        for art in (one, two):
            px = blank(12, 12)
            px[1:11] = rows(art, {"A": a, "B": b, "X": 0x101018, "W": 0xFFFFFF})
            out.append(px)
    pop = ("............", ".A...AA...A.", "..A..AA..A..", "...A....A...", "............", "AAA......AAA", "AAA......AAA", "............", "...A....A...", "..A..AA..A..", ".A...AA...A.", "............")
    shot = ["....."[:5] + "AA" + "....."] * 8
    out.append(rows(pop, {"A": 0xFFE23A}))
    px = blank(12, 12)
    px[2:10] = rows(shot, {"A": 0xFFFFFF})
    return out + [px]


def cloud(f):
    """In the middle of 48 x 48; pictures 0-3 billow, 4 is the flash of its lightning."""
    px = blank(BIG, N)
    ys, xs = np.mgrid[0:N, 0:BIG]
    t = f / 4 if f < 4 else 0
    puffs = ((9, 15, 6), (17, 11, 8), (27, 9, 8.5), (36, 13, 7), (41, 16, 5), (23, 16, 7), (32, 17, 6), (14, 17, 6))
    height = np.full((N, BIG), -9.0)
    for i, (x, y, r) in enumerate(puffs):
        y = y + 0.8 * np.sin(TAU * t + i * 2.1)
        r = r + 0.5 * np.sin(TAU * t + i * 1.3)
        height = np.maximum(height, r - np.hypot(xs + 0.5 - x, (ys + 0.5 - y) * 1.08) - (ys - y) * 0.42)
    on = np.zeros((N, BIG), bool)
    for i, (x, y, r) in enumerate(puffs):
        y = y + 0.8 * np.sin(TAU * t + i * 2.1)
        on |= np.hypot(xs + 0.5 - x, (ys + 0.5 - y) * 1.08) < r + 0.5 * np.sin(TAU * t + i * 1.3)
    on &= ys < 21
    cols = (0x2C3048, 0x434A68, 0x646E90, 0x98A4C4) if f < 4 else (0x7C80B0, 0xB4B8E0, 0xE6E6FF, 0xFFFFFF)
    steps(px, on, height, cols, -1.5, 9)
    return np.pad(px, ((12, 12), (0, 0), (0, 0)))


def frames():
    earth = lambda t: globe(t, 21, 10.4, (0x123A8C, 0x1E62D0, 0x3F96F4), land=(0x1F7A34, 0x3CB44A, 0x84DC5A), caps=0xF4FBFF)
    mars = lambda t: globe(t, 5, 8.9, (0x8A2A16, 0xC44820, 0xE8703A, 0xF8A468), caps=0xFFF0E4)
    jupiter = lambda t: globe(t, 8, 11.3, (0xA05A34, 0xD08A58, 0xF0C090, 0xFFEED8), bands=12, spot=0xC83A20)
    ice = lambda t: globe(t, 14, 9.3, (0x3A1E9A, 0x7A3CE0, 0xB878FF, 0xF0D0FF), bands=5)
    return [
        ("A_HOLE", [blackhole(f / 8) for f in range(8)]),
        ("A_GLOBE", [g(f / 8) for g in (earth, saturn, mars, jupiter, ice) for f in range(8)]),
        ("A_SPIRAL", [spiral(f / 8) for f in range(8)]),
        ("A_COMET", [comet(f) for f in range(4)]),
        ("A_BAT", [bat(f) for f in range(6)]),
        ("A_JELLY", [jelly(f / 8) for f in range(8)]),
        ("A_PHOENIX", [phoenix(f / 8) for f in range(8)]),
        ("A_GLITCH", [glitch(f) for f in range(8)]),
        ("A_SHARK", [shark(f / 8) for f in range(8)]),
        ("A_CRITTER", critters()),
        ("A_CLOUD", [cloud(f) for f in range(5)]),
    ]


def main():
    runs = [(n, p[i:i + 8]) for n, p in frames() for i in range(0, len(p), 8)]
    s = 200
    sheet = Image.new("RGB", (8 * s, len(runs) * s), (54, 58, 72))
    for j, (name, pics) in enumerate(runs):
        for i, px in enumerate(pics):
            h, w = px.shape[:2]
            k = 192 // max(h, w)
            im = Image.fromarray(px, "RGBA").resize((w * k, h * k), Image.NEAREST)
            sheet.paste(im, (i * s + 4, j * s + 4), im)
    sheet.save(sys.argv[1])
    print(sum(len(p) for _, p in runs), "frames")


if __name__ == "__main__":
    main()
