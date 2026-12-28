"""The second round of frame-by-frame auras: three of space (Black Hole, Planets, Spiral Galaxy), then bats, jellyfish, saucers,
a glitched skull, arcade critters and thunderclouds. Same rules as aura_anim_art.py; a picture may be up to 48 x 48, wide ones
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


def saucer(f):
    """Its lamps run round the rim; the pilot blinks once."""
    px = blank()
    x, y = grid(N, N)
    dome = (np.hypot(x / 5.6, (y + 1.5) / 6.6) < 1) & (y < 0)
    fill(px, dome, 0x1E6FA8)
    fill(px, np.hypot(x / 3, (y + 2.2) / 3.4) < 1, 0x6CF04A)
    for side in (9, 13):
        for k in range(1 if f == 5 else 2):
            dot(px, side, 10 - k, 0x101018)
            dot(px, side + 1, 10 - k, 0x101018)
    for dx, dy in ((8, 5), (7, 6), (7, 7)):
        dot(px, dx, dy, 0xD8F6FF)
    hull = np.hypot(x / 11.6, (y - 2.6) / 3.9) < 1
    steps(px, hull, 0.5 - (y - 2.6) / 6 - x / 40, (0x4A5270, 0x7D87A8, 0xB9C2DA, 0xF2F5FF))
    fill(px, hull & (np.abs(y - 2.5) < 0.6), 0x343A54)
    for i, at in enumerate((2, 6, 11, 16, 20)):
        lit = (i + f) % 3 == 0
        for j in range(2):
            dot(px, at + j, 14, 0xFFE23A if lit else 0xC02848)
            dot(px, at + j, 15, 0xFFE23A if lit else 0x7A1630)
    fill(px, (np.abs(x) < 4) & (y > 6) & (y < 8), 0x5CFF9A)
    return px


def beam(f):
    """Rings of light running up a widening cone."""
    px = blank()
    x, y = grid(N, N)
    half = 3.5 + (y + 12) * 0.33
    arc = y - 1.6 * (1 - (x / half) ** 2)
    on = np.abs(x) < half
    k = np.floor(arc + 2 * f + 0.5) % 8
    fill(px, on & (k < 3), 0x5CFF9A)
    fill(px, on & (k == 0), 0xD6FFE2)
    fill(px, on & (np.abs(x) > half - 1.1), 0x2FC46C)
    return px


COW = (
    "..H......H..",
    "..HKWWWWKH..",
    ".PKKWWWWKKP.",
    "..KXWWWWXK..",
    "..WWWWWWWW..",
    "..WPPPPPPW..",
    "..WPXPPXPW..",
    "...PPPPPP...",
    "..KWWWWKKK..",
    "..KKWWWWKK..",
    "..WW....WW..",
    "..XX....XX..",
)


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


GHOST = (
    "......WWWWWW......",
    "....WWWWWWWWWW....",
    "...WWWWWWWWWWWS...",
    "..WWWWWWWWWWWWSS..",
    "..WWWWWWWWWWWWSS..",
    ".WWWWWWWWWWWWWWSS.",
    ".WWWWXXWWWWXXWWSS.",
    ".WWWWXXWWWWXXWWSS.",
    ".WWWWXXWWWWXXWWSS.",
    ".WWPPWWWWWWWWPPSS.",
    ".WWWWWWWXXWWWWWSS.",
    ".WWWWWWWWWWWWWWSS.",
)
# its other face: wide eyes, a big mouth, the tongue out
BOO = GHOST[:5] + (
    ".WWWXXXWWWXXXWWSS.",
    ".WWWXVXWWWXVXWWSS.",
    ".WWWXXXWWWXXXWWSS.",
    ".WWWWWWWWWWWWWWSS.",
    ".WWWWWXXXXXXWWWSS.",
    ".WWWWWXXTTXXWWWSS.",
    ".WWWWWWXTTXWWWWSS.",
)


def ghost(f):
    """Pictures 0-7 float, the hem waving; 8 and 9 say boo; 10-12 fall apart into pixels."""
    px = blank()
    art = BOO if f in (8, 9) else GHOST
    pal = {"W": 0xF4F6FF, "S": 0xB9A8FF, "X": 0x141020, "V": 0xFFFFFF, "P": 0xFF9FB4, "T": 0xF0506A}
    top = 2
    px[top:top + 12, 3:21] = rows(art, pal)
    if f == 5:
        # a blink
        px[top + 6:top + 8, 8:10] = px[top + 6:top + 8, 14:16] = px[top + 4, 8]
    t = (f % 8) / 8
    for x in range(4, 20):
        long = 3 + round(1.7 * np.sin(TAU * (x / 5.4 - t)) + 0.2)
        for k in range(long):
            dot(px, x, top + 12 + k, 0xB9A8FF if x > 17 or k == long - 1 and k > 0 else 0xF4F6FF)
    # little arms, thrown up for the boo
    up = 5 if f in (8, 9) else 0
    for x, y in ((2, 11), (3, 11), (2, 12), (3, 12), (1, 10)):
        dot(px, x, top + y - up, 0xF4F6FF)
        dot(px, 23 - x, top + y - up, 0xB9A8FF)
    rim(px, 0x6A4CF0)
    if f >= 10:
        rng = np.random.default_rng(5)
        order = np.repeat(np.repeat(rng.random((12, 12)), 2, 0), 2, 1) * 0.7 + 0.3 * (1 - np.arange(N) / N)[:, None]
        px[order < (0.32, 0.55, 0.78)[f - 10]] = 0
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
    pops = (
        ("............", "............", "............", "....A..A....", "...AWWWWA...", "....WWWW....", "....WWWW....", "...AWWWWA...", "....A..A....", "............", "............", "............"),
        ("............", "..A..AA..A..", "...A.AA.A...", "....AWWA....", ".AAAWWWWAAA.", ".AAWWWWWWAA.", ".AAWWWWWWAA.", ".AAAWWWWAAA.", "....AWWA....", "...A.AA.A...", "..A..AA..A..", "............"),
        ("A....AA....A", ".A...AA...A.", "..A......A..", "............", "............", "AAA......AAA", "AAA......AAA", "............", "............", "..A......A..", ".A...AA...A.", "A....AA....A"),
    )
    out += [rows(art, {"A": 0xFFC21A, "W": 0xFFFFFF}) for art in pops]
    return out + [rows([".....AA....."] * 2 + [".....WW....."] * 6 + [".....AA....."] * 2 + ["............"] * 2, {"A": 0xFF5A3A, "W": 0xFFFFFF})]


SHIP = (
    ".......WW.......",
    ".......WW.......",
    "......WWWG......",
    "......WCCG......",
    "......WCCG......",
    "R....WWCCGG....R",
    "R....WWWWGG....R",
    "W...WWWWWGGG...G",
    "W..WWWRRRRGGG..G",
    "W.WWWWWRRGGGGG.G",
    "WWWWWWWRRGGGGGGG",
    "WWWRRWWWGGGRRGGG",
    "WW...DDDDDD...GG",
    "R.....DDDD.....R",
)


def ship(f):
    """The player's fighter from above, nose up, its engine burning."""
    px = blank()
    px[2:16, 4:20] = rows(SHIP, {"W": 0xF4F7FF, "G": 0xA4B0CC, "C": 0x2FB4FF, "R": 0xF03A3A, "D": 0x505A78})
    long = (5, 7, 4)[f]
    for k in range(long):
        half = 2 if k < 2 else 1 if k < long - 1 else 0.5
        for x in range(N):
            if abs(x - 11.5) < half:
                dot(px, x, 16 + k, 0xFFF2A0 if k < 2 else 0xFFA51F if k < 4 else 0xF0461A)
    return px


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


def night(col):
    """What globe() makes of a colour on the dark side."""
    r, g, b = (int(((col >> k) & 255) * 0.42 + n) for k, n in ((16, 8), (8, 6), (0, 26)))
    return r << 16 | g << 8 | b


# What a chosen colour leaves alone: eyes, white, black, leaves, hulls. "all": the whole picture.
ALL = "all"
LAND = (0x1F7A34, 0x3CB44A, 0x84DC5A, 0xF4FBFF, 0xFFF0E4)
KEEP = {
    "A_WAVE": (0xF4FCFF,),
    "A_VINE": ALL,
    "A_PLANT": (0x2C7024, 0x4CA82F, 0x8FE04F, 0x7ED348, 0xFFE05A, 0xFFF3B0),
    "A_WISP": (0x0B1A52, 0xE6FDFF),
    "A_SLASH": (0xFFFFFF,),
    "A_CRYSTAL": (0xFFFFFF,),
    "A_JELLY": (0xFFFFFF,),
    "A_HOLE": (0x07030F, 0xFFFFFF),
    "A_GLOBE": LAND + tuple(map(night, LAND)),
    "A_SPIRAL": (0xFFB46A, 0xFFE3A0, 0xFFFFFF),
    "A_COMET": (0xFFFFFF,),
    "A_BAT": (0xFF3048, 0xFFFFFF),
    "A_SAUCER": (0x1E6FA8, 0x101018, 0xD8F6FF, 0x4A5270, 0x7D87A8, 0xB9C2DA, 0xF2F5FF, 0x343A54, 0xFFE23A, 0xC02848, 0x7A1630),
    "A_COW": ALL,
    "A_GLITCH": (0x14101E, 0xF4F6FF, 0xA9B0CC),
    "A_GHOST": (0xF4F6FF, 0x141020, 0xFFFFFF, 0xFF9FB4, 0xF0506A),
    "A_CRITTER": (0xFFFFFF, 0x101018),
    "A_SHIP": (0xF4F7FF, 0xA4B0CC, 0x505A78),
    "A_CLOUD": ALL,
}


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
        ("A_SAUCER", [saucer(f) for f in range(6)]),
        ("A_BEAM", [beam(f) for f in range(4)]),
        ("A_COW", [rows(COW, {"H": 0xE8DCC0, "K": 0x2A2430, "W": 0xFFFFFF, "P": 0xFF9FB4, "X": 0x101018})]),
        ("A_GLITCH", [glitch(f) for f in range(8)]),
        ("A_GHOST", [ghost(f) for f in range(13)]),
        ("A_CRITTER", critters()),
        ("A_SHIP", [ship(f) for f in range(3)]),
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
