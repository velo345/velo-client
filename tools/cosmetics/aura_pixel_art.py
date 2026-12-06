#!/usr/bin/env python3
"""The pixel-art sprites of the voxel auras (Payday, Pixel Cosmos, 8-Bit Love, Thunderhead, Arcane Runes, Fire Crown,
Chiptune, Toxic Slime), painted at their native size (16, 28 or 56 px a side) and scaled up with NEAREST into the
free cells of the aura atlas, so they stay crisp under the atlas' linear filtering.

Layout: the atlas' free 256 px cells (50-63) are cut into 128 px sub-cells; a sprite's art fills the middle 112 px,
the 8 px around it repeat its edge pixels (block faces fill their quad right to the edge without a seam).
Sprite n is AuraEffects shape PIXEL_SHAPES + n (see AuraEffects.cell / cellX / cellY / cellSize).

Grey sprites are tinted by the game (block, sparkle, heart, bolts, notes, glyphs, slime); the others carry their
own colours and are drawn with a white tint.

    python3 tools/cosmetics/aura_pixel_art.py     # paints them into the existing atlas.png
"""
import math
import random
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ATLAS = ROOT / "src/client/resources/assets/velo-client/textures/cosmetics/aura/atlas.png"
SUB = 128
ART = 112
MARGIN = (SUB - ART) // 2


def slot(n):
    """Pixel position of sub-cell n: the right 12 of rows 12-13 of the 16 x 16 sub-grid, then rows 14-15."""
    if n < 24:
        col, row = 4 + n % 12, 12 + n // 12
    else:
        col, row = (n - 24) % 16, 14 + (n - 24) // 16
    return col * SUB, row * SUB


def rgb(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255, 255)


def grey(v):
    b = int(round(max(0.0, min(1.0, v)) * 255))
    return (b, b, b, 255)


class Art:
    def __init__(self, n):
        self.n = n
        self.px = np.zeros((n, n, 4), dtype=np.uint8)

    def set(self, x, y, c):
        if 0 <= x < self.n and 0 <= y < self.n:
            self.px[y, x] = c

    def get(self, x, y):
        return tuple(self.px[y, x]) if 0 <= x < self.n and 0 <= y < self.n else (0, 0, 0, 0)

    def solid(self, x, y):
        return 0 <= x < self.n and 0 <= y < self.n and self.px[y, x, 3] > 0

    def rect(self, x0, y0, x1, y1, c):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                self.set(x, y, c)

    def rows(self, rows, palette, ox=0, oy=0):
        for y, row in enumerate(rows):
            for x, ch in enumerate(row):
                if ch in palette:
                    self.set(ox + x, oy + y, palette[ch])

    def bevel(self, light, dark):
        """Pixel shading: body pixels open to the top/left get `light`, open to the bottom/right `dark`."""
        src = self.px.copy()
        inside = lambda x, y: 0 <= x < self.n and 0 <= y < self.n and src[y, x, 3] > 0
        for y in range(self.n):
            for x in range(self.n):
                if not inside(x, y):
                    continue
                if not inside(x + 1, y) or not inside(x, y + 1):
                    self.px[y, x] = dark
                elif not inside(x - 1, y) and not inside(x, y - 1):
                    self.px[y, x] = light

    def outline(self, c, diagonal=False):
        src = self.px.copy()
        inside = lambda x, y: 0 <= x < self.n and 0 <= y < self.n and src[y, x, 3] > 0
        near = [(1, 0), (-1, 0), (0, 1), (0, -1)] + ([(1, 1), (-1, 1), (1, -1), (-1, -1)] if diagonal else [])
        for y in range(self.n):
            for x in range(self.n):
                if not inside(x, y) and any(inside(x + dx, y + dy) for dx, dy in near):
                    self.px[y, x] = c

    def image(self):
        k = ART // self.n
        assert k * self.n == ART, self.n
        big = np.repeat(np.repeat(self.px, k, axis=0), k, axis=1)
        return np.pad(big, ((MARGIN, MARGIN), (MARGIN, MARGIN), (0, 0)), mode="edge")


# ---- shared ----

def block():
    """A block face: lit top-left edge, dark bottom-right edge, a little grain. Tinted."""
    a = Art(16)
    rng = random.Random(7)
    for y in range(16):
        for x in range(16):
            v = 0.86 + rng.choice([-0.05, 0, 0, 0.04])
            if x == 0 or y == 0:
                v = 1.0
            if x == 15 or y == 15:
                v = 0.6
            if (x == 1 or y == 1) and 0 < x < 15 and 0 < y < 15:
                v = 0.93
            if (x == 14 or y == 14) and 0 < x < 15 and 0 < y < 15:
                v = 0.74
            a.set(x, y, grey(v))
    return a


def spark():
    """A four-armed pixel glint. Tinted."""
    a = Art(16)
    for i in range(1, 15):
        v = 1.0 if 4 <= i <= 11 else 0.8
        for j in (7, 8):
            a.set(i, j, grey(v))
            a.set(j, i, grey(v))
    a.rect(6, 6, 9, 9, grey(1.0))
    for x, y in ((5, 5), (10, 5), (5, 10), (10, 10)):
        a.set(x, y, grey(0.8))
    return a


# ---- Payday ----

def bill():
    """A banknote, 28 x 14 (the square's top and bottom stay empty)."""
    a = Art(28)
    edge, rim, body, low, line, pale, ink = rgb(0x17402A), rgb(0xA6EE9A), rgb(0x55C267), rgb(0x3E9E55), rgb(0x2F8548), rgb(0xD6FBC4), rgb(0x1F5A36)
    y0 = 7
    a.rect(0, y0, 27, y0 + 13, edge)
    a.rect(1, y0 + 1, 26, y0 + 12, rim)
    a.rect(2, y0 + 2, 25, y0 + 11, body)
    a.rect(2, y0 + 10, 25, y0 + 11, low)
    # the inner frame
    for x in range(4, 24):
        a.set(x, y0 + 3, line)
        a.set(x, y0 + 10, line)
    for y in range(y0 + 3, y0 + 11):
        a.set(4, y, line)
        a.set(23, y, line)
    # corner marks
    for cx, cy in ((6, y0 + 5), (21, y0 + 5), (6, y0 + 8), (21, y0 + 8)):
        a.set(cx, cy, pale)
    # the seal in the middle with a "V"
    for y in range(y0 + 3, y0 + 11):
        for x in range(10, 18):
            if (x - 13.5) ** 2 + (y - (y0 + 6.5)) ** 2 <= 4.3 ** 2:
                a.set(x, y, pale)
    a.rows(["#....#", "#....#", ".#..#.", ".#..#.", "..##.."], {"#": ink}, 11, y0 + 4)
    return a


def cash_face():
    """A wrapped bundle of notes as a block face: the notes' edges in layers, a paper band round the middle."""
    a = Art(16)
    edge, light, dark, band, band_low, band_edge, ink = rgb(0x17402A), rgb(0x66D077), rgb(0x3E9E55), rgb(0xFBF1D2), rgb(0xE2D2A4), rgb(0x9C8A5C), rgb(0x2F8548)
    for y in range(16):
        for x in range(16):
            a.set(x, y, light if (y // 2) % 2 == 0 else dark)
    a.rect(5, 0, 10, 15, band)
    a.rect(9, 0, 10, 15, band_low)
    for y in range(16):
        a.set(4, y, band_edge)
        a.set(11, y, band_edge)
    a.rect(7, 6, 8, 9, ink)
    for i in range(16):
        a.set(i, 0, edge)
        a.set(i, 15, edge)
        a.set(0, i, edge)
        a.set(15, i, edge)
    return a


# ---- Pixel Cosmos ----

BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]


def dither(x, y, v):
    return v > (BAYER[y % 4][x % 4] + 0.5) / 16


def shade(c, k):
    return (int(c[0] * k), int(c[1] * k), int(c[2] * k), 255)


def planet():
    """A banded planet with a tilted ring: the ring passes behind its top and in front of its bottom."""
    a = Art(28)
    cx, cy, r = 13.5, 13.5, 8.2
    bands = [rgb(0xFFD08A), rgb(0xFF9F5E), rgb(0xF27A5A), rgb(0xFFB56E), rgb(0xD95F6C), rgb(0xB24A78)]
    ring_light, ring_dark, edge = rgb(0xFFF0B8), rgb(0xC8A2FF), rgb(0x2B1638)
    tilt = math.radians(-20)

    def ring(x, y):
        dx, dy = x - cx, y - cy
        u = dx * math.cos(tilt) + dy * math.sin(tilt)
        v = -dx * math.sin(tilt) + dy * math.cos(tilt)
        d = math.hypot(u / 13.2, v / 3.6)
        return (2 if 0.9 <= d <= 1.0 else 1) if 0.7 <= d <= 1.0 else 0, v

    for y in range(28):
        for x in range(28):
            band, v = ring(x, y)
            inside = math.hypot(x - cx, y - cy) <= r
            if inside and not (band and v > 0):
                wave = (y - cy + r) / (2 * r) * len(bands) + 0.35 * math.sin(x * 0.9)
                c = bands[max(0, min(len(bands) - 1, int(wave)))]
                # lit from the top left, a dithered terminator towards the bottom right
                lit = ((x - cx) * 0.6 + (y - cy) * 0.8) / r
                if lit > 0.55 or (lit > 0.25 and dither(x, y, (lit - 0.25) / 0.3)):
                    c = shade(c, 0.62)
                elif lit < -0.55 and dither(x, y, 0.5):
                    c = (min(255, c[0] + 30), min(255, c[1] + 30), min(255, c[2] + 30), 255)
                a.set(x, y, c)
            elif band:
                a.set(x, y, ring_light if band == 2 else ring_dark)
    a.outline(edge)
    return a


def moonlet():
    """A small cratered moon."""
    a = Art(16)
    cx, cy, r = 7.5, 7.5, 5.6
    for y in range(16):
        for x in range(16):
            if math.hypot(x - cx, y - cy) <= r:
                lit = ((x - cx) * 0.6 + (y - cy) * 0.8) / r
                c = rgb(0xC9D4F2)
                if lit > 0.45:
                    c = rgb(0x8793BC)
                elif lit < -0.5:
                    c = rgb(0xEEF3FF)
                a.set(x, y, c)
    for x, y, big in ((5, 5, True), (9, 8, False), (6, 10, False)):
        a.set(x, y, rgb(0x7480AC))
        if big:
            a.set(x + 1, y, rgb(0x7480AC))
            a.set(x, y + 1, rgb(0x7480AC))
            a.set(x + 1, y + 1, rgb(0x9BA8D0))
    a.outline(rgb(0x1E2440))
    return a


def spiral():
    """A spiral galaxy seen from above: a bright core, two dithered arms, stray stars."""
    a = Art(56)
    cx = cy = 27.5
    rng = random.Random(11)
    for y in range(56):
        for x in range(56):
            dx, dy = x - cx, y - cy
            d = math.hypot(dx, dy)
            if d > 27:
                continue
            if d < 3.2:
                a.set(x, y, rgb(0xFFFBE0))
                continue
            if d < 5.2:
                a.set(x, y, rgb(0xFFE08A) if dither(x, y, 0.75) else rgb(0xFFB5E8))
                continue
            th = math.atan2(dy, dx)
            arm = math.cos(2 * (th - 2.3 * math.log(d / 3.0)))
            fade = 1 - d / 27
            v = (arm + 0.1) / 1.1 * (0.6 + 0.6 * fade)
            if v <= 0:
                continue
            if dither(x, y, min(1.0, v * 1.5)):
                t = d / 27
                c = rgb(0xFFD9F5) if t < 0.3 else rgb(0xD58BFF) if t < 0.55 else rgb(0x8C7BFF) if t < 0.8 else rgb(0x4F63E8)
                if v > 0.75 and t < 0.6:
                    c = rgb(0xFFF3FF)
                a.set(x, y, c)
    for _ in range(26):
        th, d = rng.uniform(0, math.tau), rng.uniform(8, 26.5)
        a.set(int(cx + d * math.cos(th)), int(cy + d * math.sin(th)), rgb(rng.choice([0xFFFFFF, 0xBFE8FF, 0xFFE9A8])))
    return a


# ---- 8-Bit Love ----

def heart():
    """A pixel heart with a glint and a shaded side. Tinted."""
    a = Art(16)
    rows = ["..###.....###..",
            ".#ooo#...#ooo#.",
            "#ohhoo#.#ooooo#",
            "#ohooooooooooo#",
            "#ohoooooooooos#",
            "#oooooooooooos#",
            ".#ooooooooooss#"[:15],
            ".#oooooooooos#.",
            "..#oooooooos#..",
            "...#ooooooss#.."[:15],
            "....#oooos#....",
            ".....#oos#.....",
            "......#s#......",
            ".......#......."]
    rows[6] = ".#ooooooooooos#"
    rows[9] = "...#oooooos#..."
    a.rows(rows, {"#": grey(0.2), "o": grey(0.84), "h": grey(1.0), "s": grey(0.58)}, 0, 1)
    return a


# ---- Thunderhead ----

def bolt(seed):
    """A thin, jagged lightning bolt striking down, with small forks: a white core one pixel wide (two where it
    kinks), pale blue forks, a dark blue pixel edge. Three different ones."""
    a = Art(28)
    rng = random.Random(seed)
    core, pale, edge = rgb(0xFFFFFF), rgb(0xBFE2FF), rgb(0x2F56C8)
    x, y, lean = 13 + rng.choice([-2, 0, 2]), 1, rng.choice([-1, 1])
    forks = []
    while y < 26:
        run = rng.randint(2, 5)
        for _ in range(run):
            if y >= 26:
                break
            a.set(x, y, core)
            y += 1
            if rng.random() < 0.55:
                x += lean
                a.set(x, y - 1, core)
        if y < 22 and rng.random() < 0.7:
            forks.append((x, y, lean))
        # a kink: jump sideways against the lean, then lean the other way
        jump = rng.randint(2, 3)
        for k in range(1, jump + 1):
            a.set(x - lean * k, y - 1, core)
        x -= lean * jump
        lean = -lean if rng.random() < 0.6 else lean
        x = max(4, min(23, x))
    for fx, fy, lean in forks[:3]:
        for k in range(rng.randint(3, 6)):
            fx += lean
            fy += rng.choice([0, 1, 1])
            if a.solid(fx, fy) or fy > 25:
                break
            a.set(fx, fy, pale)
    a.outline(edge)
    return a


# ---- Arcane Runes ----

RUNES = [
    ["#.....#", "##...##", "#.#.#.#", "...#...", "...#...", "..###..", ".#...#."],
    ["#######", "#......", "#.###..", "#.#.#..", "#.###.#", "#.....#", "#######"],
    ["...#...", "..###..", ".#.#.#.", "#..#..#", "...#...", "#######", "...#..."],
    [".#####.", "#.....#", "..###..", ".#...#.", "..###..", "#.....#", ".#####."],
    ["...#...", "..#.#..", ".#...#.", "#######", ".#...#.", "..#.#..", "...#..."],
    ["#.#.#.#", ".#...#.", "#..#..#", "..###..", "#..#..#", ".#...#.", "#.#.#.#"],
]


def rune_glyph(i):
    """A rune, strokes two pixels thick with a dark edge down-right. Tinted."""
    a = Art(16)
    for y, row in enumerate(RUNES[i]):
        for x, ch in enumerate(row):
            if ch == "#":
                a.rect(1 + x * 2, 1 + y * 2, 2 + x * 2, 2 + y * 2, grey(1.0))
    src = a.px.copy()
    for y in range(16):
        for x in range(16):
            if src[y, x, 3] == 0 and x > 0 and y > 0 and src[y - 1, x - 1, 3] > 0:
                a.set(x, y, grey(0.32))
    return a


def rune_face(i):
    """A dark stone block face with a rune glowing in it."""
    a = Art(16)
    rng = random.Random(40 + i)
    for y in range(16):
        for x in range(16):
            c = rgb(rng.choice([0x2B2145, 0x2B2145, 0x33284F, 0x241B3A]))
            if x == 0 or y == 0:
                c = rgb(0x54457C)
            if x == 15 or y == 15:
                c = rgb(0x150F26)
            a.set(x, y, c)
    glow, core = rgb(0x2E7FB8), rgb(0x9CFBFF)
    cells = [(x, y) for y, row in enumerate(RUNES[i]) for x, ch in enumerate(row) if ch == "#"]
    for x, y in cells:
        a.rect(1 + x * 2, 1 + y * 2, 2 + x * 2, 2 + y * 2, core)
    src = a.px.copy()
    for y in range(1, 15):
        for x in range(1, 15):
            if tuple(src[y, x]) != core and any(tuple(src[y + dy, x + dx]) == core for dx, dy in ((1, 0), (0, 1))):
                a.set(x, y, glow)
    return a


# ---- Fire Crown ----

def flame(frame):
    """A pixel flame, three frames: nested tongues from deep red to white-hot."""
    a = Art(16)
    outer = [[2, 5, 8, 10, 13, 11, 9, 12, 8, 5, 3, 1],
             [1, 4, 7, 12, 10, 12, 14, 10, 7, 6, 3, 2],
             [2, 4, 9, 9, 12, 14, 11, 9, 10, 6, 4, 1]][frame]
    layers = [(rgb(0xD92B0B), 1.0, 0), (rgb(0xFF7A1A), 0.74, 1), (rgb(0xFFC933), 0.5, 2), (rgb(0xFFF6C2), 0.28, 3)]
    for c, scale, inset in layers:
        for i, h in enumerate(outer):
            if i < inset or i >= len(outer) - inset:
                continue
            # tongues keep their shape as they shrink: lower neighbours pull a column down
            hh = int(round(h * scale)) - (1 if inset and min(outer[i - 1], outer[i + 1]) < h * 0.6 else 0)
            for y in range(max(0, hh)):
                a.set(2 + i, 14 - y, c)
    # a rounded foot
    for x in (2, 13):
        a.px[14, x] = 0
    a.outline(rgb(0x6B1206))
    return a


# ---- Chiptune ----

def disc():
    """A record seen from above: grooves, two sheen wedges (so its turning shows), a bright label."""
    a = Art(28)
    cx = cy = 13.5
    for y in range(28):
        for x in range(28):
            dx, dy = x - cx, y - cy
            d = math.hypot(dx, dy)
            if d > 13.3:
                continue
            th = math.atan2(dy, dx)
            if d < 1.2 or d > 12.3:
                c = rgb(0x0C0C14)
            elif d < 5.2:
                c = rgb(0xFFD84D) if (th % math.pi) < 0.9 else rgb(0xFF4FD8)
                if d > 4.2:
                    c = shade(c, 0.8)
            else:
                sheen = abs(math.sin(th - 0.6)) > 0.93
                groove = int(d) % 2 == 0
                c = rgb(0x6A6A8C) if sheen and groove else rgb(0x4A4A66) if sheen else rgb(0x30303F) if groove else rgb(0x1C1C28)
            a.set(x, y, c)
    return a


def note(kind):
    """Music notes: a quaver, a beamed pair, a crotchet. Tinted."""
    a = Art(16)
    body = grey(0.86)
    if kind == 0:
        a.rect(8, 2, 9, 11, body)
        a.rect(4, 10, 8, 13, body)
        a.rect(5, 9, 7, 9, body)
        a.rows(["##..", "###.", ".###", "..##", "..##", "..#."], {"#": body}, 10, 2)
    elif kind == 1:
        a.rect(5, 3, 6, 11, body)
        a.rect(12, 2, 13, 10, body)
        a.rect(5, 2, 13, 3, body)
        a.rect(5, 4, 13, 4, body)
        a.rect(2, 10, 5, 13, body)
        a.rect(9, 9, 12, 12, body)
    else:
        a.rect(9, 1, 10, 11, body)
        a.rect(5, 10, 9, 13, body)
        a.rect(6, 9, 8, 9, body)
        a.rect(6, 14, 8, 14, body)
    a.bevel(grey(1.0), grey(0.66))
    a.outline(grey(0.2))
    return a


# ---- Toxic Slime ----

def slime_face():
    """A gel block face: a darker skin, glints and bubbles inside. Tinted."""
    a = Art(16)
    for y in range(16):
        for x in range(16):
            v = 0.9
            if x in (0, 15) or y in (0, 15):
                v = 0.55
            elif x in (1, 14) or y in (1, 14):
                v = 0.74
            a.set(x, y, grey(v))
    a.rows(["hh.", "h..", "..."], {"h": grey(1.0)}, 3, 3)
    for x, y in ((10, 5), (6, 10), (11, 11)):
        a.set(x, y, grey(0.95))
    a.rows([".dd.", "d..d", "d..d", ".dd."], {"d": grey(0.7)}, 8, 8)
    return a


def drip():
    """A drop of goo, round below, drawn out above. Tinted."""
    a = Art(16)
    rows = ["...oo...",
            "...oo...",
            "...oo...",
            "..oooo..",
            "..oooo..",
            ".oooooo.",
            ".oooooo.",
            "oooooooo",
            "oooooooo",
            "oooooooo",
            ".oooooo.",
            "..oooo.."]
    a.rows(rows, {"o": grey(0.84)}, 4, 2)
    a.bevel(grey(0.84), grey(0.6))
    a.rows(["h.", "hh", "h."], {"h": grey(1.0)}, 6, 9)
    a.outline(grey(0.22))
    return a


def splat():
    """A puddle of goo seen from above. Tinted."""
    a = Art(16)
    rows = ["................",
            ".....ooo....o...",
            "..o.ooooo..ooo..",
            "...ooooooooooo..",
            "..oooooooooooo..",
            ".oooooooooooooo.",
            ".ooooooooooooo..",
            "..ooooooooooooo.",
            ".oooooooooooooo.",
            ".ooooooooooooo..",
            "..ooooooooooo...",
            "..oooooooooooo..",
            "...oooo..oooo.o.",
            "..o.oo....oo....",
            "................",
            "................"]
    a.rows(rows, {"o": grey(0.82)})
    a.bevel(grey(0.95), grey(0.6))
    for x, y in ((5, 5), (6, 5), (5, 6), (10, 8), (8, 10)):
        a.set(x, y, grey(1.0))
    return a


SPRITES = [block, spark, bill, cash_face, planet, moonlet, spiral, heart, lambda: bolt(3), lambda: bolt(8),
           lambda: flame(0), lambda: flame(1), lambda: flame(2), disc, lambda: note(0), lambda: note(1), lambda: note(2)] \
          + [lambda i=i: rune_glyph(i) for i in range(6)] + [lambda i=i: rune_face(i) for i in range(4)] + [slime_face, drip, splat, lambda: bolt(21)]


# ---- The coarse set: few, big pixels (one pixel is about 1/32 block in the world), built like little voxel models ----

def bill_small():
    """A banknote, 12 x 6."""
    a = Art(14)
    a.rows(["eeeeeeeeeeee",
            "erbbbbbbbbre",
            "ebbddppddbbe",
            "ebbddppddbbe",
            "erllllllllre",
            "eeeeeeeeeeee"], {"e": rgb(0x1C5A34), "r": rgb(0xB9F5A8), "b": rgb(0x58C86A), "l": rgb(0x43A858), "d": rgb(0x2F8548), "p": rgb(0xDDFCCB)}, 1, 4)
    return a


def heart_small():
    """A heart, 9 x 8. Tinted."""
    a = Art(14)
    a.rows([".oo...oo.",
            "ohoo.oooo",
            "ohooooooo",
            "ooooooooo",
            ".ooooooo.",
            "..ooooo..",
            "...ooo...",
            "....o...."], {"o": grey(0.84), "h": grey(1.0)}, 2, 3)
    a.bevel(grey(0.84), grey(0.56))
    a.set(3, 4, grey(1.0))
    a.set(3, 5, grey(1.0))
    return a


def bolt_small(seed):
    """A small thin lightning bolt, one pixel wide, kinked: pale yellow, a gold pixel in each kink."""
    a = Art(14)
    rng = random.Random(seed)
    core, gold = rgb(0xFFF0A0), rgb(0xE8A81E)
    x, y, lean = 7 + rng.choice([-1, 0, 1]), 1, rng.choice([-1, 1])
    while y < 13:
        for _ in range(rng.randint(2, 3)):
            if y >= 13:
                break
            a.set(x, y, core)
            y += 1
            if rng.random() < 0.6:
                x += lean
        if y < 13:
            jump = rng.randint(1, 2)
            for k in range(0, jump + 1):
                a.set(x - lean * k, y, core if k < jump else gold)
            x = max(2, min(11, x - lean * jump))
            y += 1
            lean = -lean if rng.random() < 0.5 else lean
    return a


def flame_small(frame):
    """A small flame, three frames."""
    a = Art(14)
    outer = [[2, 5, 7, 10, 8, 9, 6, 3], [3, 4, 8, 9, 11, 7, 5, 2], [2, 6, 7, 9, 10, 8, 4, 3]][frame]
    for c, scale, inset in [(rgb(0xE23A0E), 1.0, 0), (rgb(0xFF8A1F), 0.7, 1), (rgb(0xFFD23F), 0.45, 2), (rgb(0xFFF6C2), 0.22, 3)]:
        for i, h in enumerate(outer):
            if inset <= i < len(outer) - inset:
                for y in range(int(round(h * scale))):
                    a.set(3 + i, 12 - y, c)
    return a


def note_small(kind):
    """Small notes. Tinted."""
    a = Art(14)
    o = grey(0.9)
    if kind == 0:
        a.rect(7, 2, 7, 10, o)
        a.rect(5, 9, 7, 10, o)
        a.rect(4, 10, 6, 11, o)
        a.rows(["o.", "oo", ".o", ".o"], {"o": o}, 8, 2)
    elif kind == 1:
        a.rect(4, 3, 4, 10, o)
        a.rect(10, 2, 10, 9, o)
        a.rect(4, 2, 10, 3, o)
        a.rect(2, 9, 4, 10, o)
        a.rect(8, 8, 10, 9, o)
    else:
        a.rect(8, 1, 8, 10, o)
        a.rect(5, 9, 8, 11, o)
    a.bevel(grey(1.0), grey(0.62))
    return a


def rune_small(i):
    """A rune, seven pixels a side, drawn two pixels thick. Tinted."""
    a = Art(14)
    for y, row in enumerate(RUNES[i]):
        for x, ch in enumerate(row):
            if ch == "#":
                a.rect(x * 2, y * 2, x * 2 + 1, y * 2 + 1, grey(1.0 if (x + y) % 3 else 0.82))
    return a


def record_small():
    """A record seen from above."""
    a = Art(14)
    for y in range(14):
        for x in range(14):
            d = math.hypot(x - 6.5, y - 6.5)
            if d > 6.6:
                continue
            c = rgb(0x17171F) if int(d) % 2 else rgb(0x2B2B3A)
            if d < 2.3:
                c = rgb(0xFF4FD8) if x < 7 else rgb(0xFFD84D)
            if d < 0.8:
                c = rgb(0x0C0C14)
            if d >= 2.3 and abs((x - 6.5) + (y - 6.5)) < 1.2:
                c = rgb(0x55556E)
            a.set(x, y, c)
    return a


def planet_small():
    """A small ringed planet."""
    a = Art(14)
    bands = [rgb(0xFFD08A), rgb(0xFF9F5E), rgb(0xF27A5A), rgb(0xD95F6C), rgb(0xB24A78)]
    for y in range(14):
        for x in range(14):
            if math.hypot(x - 6.5, y - 6.5) <= 3.6:
                c = bands[max(0, min(4, int((y - 3) / 7 * 5)))]
                a.set(x, y, shade(c, 0.7) if (x - 6.5) + (y - 6.5) > 2.2 else c)
    ring = rgb(0xFFF0B8)
    for x, y in ((0, 8), (1, 8), (2, 7), (3, 7), (10, 5), (11, 5), (12, 4), (13, 4), (4, 8), (5, 8), (6, 7), (7, 7), (8, 6), (9, 6)):
        if x < 3 or x > 9 or y >= 7:
            a.set(x, y + (1 if 3 < x < 10 else 0), ring if x % 2 else rgb(0xC8A2FF))
    return a


def splat_small():
    """A small puddle seen from above. Tinted."""
    a = Art(14)
    a.rows(["...oooo....",
            ".oooooooo.o",
            "oooooooooo.",
            "ooooooooooo",
            ".oooooooooo",
            "oooooooooo.",
            ".oooooooo..",
            "...ooo.o..."], {"o": grey(0.8)}, 1, 3)
    a.bevel(grey(0.95), grey(0.6))
    return a


def slime_small():
    """A gel block face, 8 x 8: darker skin, one glint, one bubble. Tinted."""
    a = Art(8)
    for y in range(8):
        for x in range(8):
            a.set(x, y, grey(0.6 if x in (0, 7) or y in (0, 7) else 0.9))
    a.set(2, 2, grey(1.0))
    a.set(3, 2, grey(1.0))
    a.set(2, 3, grey(1.0))
    a.set(5, 5, grey(0.72))
    return a


SPRITES = [block, spark, bill_small, cash_face, planet_small, moonlet, spiral, heart_small, lambda: bolt_small(4), lambda: bolt_small(11),
           lambda: flame_small(0), lambda: flame_small(1), lambda: flame_small(2), record_small, lambda: note_small(0), lambda: note_small(1),
           lambda: note_small(2)] + [lambda i=i: rune_small(i) for i in range(6)] + [lambda i=i: rune_face(i) for i in range(4)] \
          + [slime_small, drip, splat_small, lambda: bolt_small(23)]


def paint(atlas):
    """Paints every sprite into its sub-cell of the RGBA atlas image."""
    for n, make in enumerate(SPRITES):
        atlas.paste(Image.fromarray(make().image(), "RGBA"), slot(n))
    return atlas


def main():
    atlas = Image.open(ATLAS).convert("RGBA")
    paint(atlas).save(ATLAS, optimize=True)
    print("painted", len(SPRITES), "pixel sprites into", ATLAS.relative_to(ROOT))


if __name__ == "__main__":
    main()
