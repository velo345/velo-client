#!/usr/bin/env python3
"""The pixel-art sprites of the voxel auras (Payday, Pixel Cosmos, Arcane Runes, Toxic Slime; the
others are built of plain blocks), painted at their native size (16, 28 or 56 px a side) and scaled up with NEAREST into the
free cells of the aura atlas, so they stay crisp under the atlas' linear filtering.

Layout: the atlas' free 256 px cells (50-63) are cut into 128 px sub-cells; a sprite's art fills the middle 112 px,
the 8 px around it repeat its edge pixels (block faces fill their quad right to the edge without a seam).
Sprite n is AuraEffects shape PIXEL_SHAPES + n (see AuraEffects.cell / cellX / cellY / cellSize).

Grey sprites are tinted by the game (block, sparkle, glyphs, slime); the others carry their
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


# ---- Arcane Runes ----

RUNES = [
    ["#.....#", "##...##", "#.#.#.#", "...#...", "...#...", "..###..", ".#...#."],
    ["#######", "#......", "#.###..", "#.#.#..", "#.###.#", "#.....#", "#######"],
    ["...#...", "..###..", ".#.#.#.", "#..#..#", "...#...", "#######", "...#..."],
    [".#####.", "#.....#", "..###..", ".#...#.", "..###..", "#.....#", ".#####."],
    ["...#...", "..#.#..", ".#...#.", "#######", ".#...#.", "..#.#..", "...#..."],
    ["#.#.#.#", ".#...#.", "#..#..#", "..###..", "#..#..#", ".#...#.", "#.#.#.#"],
]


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


# ---- Toxic Slime ----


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


def rune_small(i):
    """A rune, seven pixels a side, drawn two pixels thick. Tinted."""
    a = Art(14)
    for y, row in enumerate(RUNES[i]):
        for x, ch in enumerate(row):
            if ch == "#":
                a.rect(x * 2, y * 2, x * 2 + 1, y * 2 + 1, grey(1.0 if (x + y) % 3 else 0.82))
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


class Grey:
    """A sprite without its colours: brightness only, the brightest pixel white - the tintable twin of a coloured sprite."""

    def __init__(self, art):
        self.art = art

    def image(self):
        px = self.art.image().copy()
        lum = px[..., :3].max(axis=2).astype(np.float32)
        lum = np.clip(lum * 255.0 / max(1.0, lum.max()), 0, 255).astype(np.uint8)
        px[..., 0] = px[..., 1] = px[..., 2] = lum
        return px


SPRITES = [block, spark, bill_small, cash_face, planet_small, moonlet, spiral] + [lambda i=i: rune_small(i) for i in range(6)] \
          + [lambda i=i: rune_face(i) for i in range(4)] + [slime_small, drip, splat_small, lambda: Grey(bill_small())]
# sub-cells 21.. : the hand and foot effects' sprites (limb_fx_art.py; they're plain 16 x 16 arrays, wrapped to look like an Art)
import aura_mini_art  # noqa: E402
import limb_fx_art  # noqa: E402


class _Raw:
    def __init__(self, px):
        self.art = Art(16)
        self.art.px = px

    def image(self):
        return self.art.image()


SPRITES += [lambda make=make: _Raw(make()) for make in limb_fx_art.sprites()]
# sub-cells that earlier sets used and that are empty now
CLEARED = 56


def paint(atlas):
    """Paints every sprite into its sub-cell of the RGBA atlas image."""
    for n in range(len(SPRITES), CLEARED):
        atlas.paste(Image.new("RGBA", (SUB, SUB), (0, 0, 0, 0)), slot(n))
    for n, make in enumerate(SPRITES):
        atlas.paste(Image.fromarray(make().image(), "RGBA"), slot(n))
    # the block-model auras' small textures lie below the grid
    return aura_mini_art.paint(atlas)


def main():
    atlas = Image.open(ATLAS).convert("RGBA")
    paint(atlas).save(ATLAS, optimize=True)
    print("painted", len(SPRITES), "pixel sprites into", ATLAS.relative_to(ROOT))


if __name__ == "__main__":
    main()
