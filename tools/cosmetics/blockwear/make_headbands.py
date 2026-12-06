#!/usr/bin/env python3
"""The animated headbands: a band round the head just above the eyes, built like the owner's own Fast Client
headband (four slabs from 4 to 5 px out, y 4..7 above the neck; a plate, a knot and two tails where the design
has them) with an animated texture - a strip of frames, the same construction as his
headband_texture.png + .mcmeta.

    python3 tools/cosmetics/blockwear/make_headbands.py [id ...] [--seed] [--no-gifs]

Five are HD (16 texels per skin pixel, sampled smoothly): plain bands with one small motif that glitches or
switches. Five are pixel art (4 texels per skin pixel): a small panorama running round the band.

Writes, per band:
  models/headbands/<id>.bbmodel (+ <id>_texture.png, the frame strip, and its .mcmeta)
  server/cosmetics-seed/wear/<id>.vprop, <id>.png (the first frame: what older clients, the launcher and the
      website show), <id>_anim.png (all frames, one under the other), <id>_preview.png, <id>.json
  preview/headbands/<id>_static.png, <id>_preview.gif and contact_sheet.png (on the owner's skin)
--seed adds / refreshes the entries in server/cosmetics-seed/seed.json (slot "headband", testing); the entry's
model carries frames / frametime / smooth, files.anim the strip (see WearManager.animated in the client).

The texture of one frame, in units of a quarter skin pixel (x 4 for HD): 256 x 32.
  0..160 x 0..12   the panorama: front (from the wearer's right to the left), left side, back, right side
  the rest         small patches: top edge, bottom edge, cloth (knot, tails), plate edge, tail, plate front
"""
import base64
import hashlib
import io
import json
import math
import sys
import uuid
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import bb2vprop  # noqa: E402
import make_blockwear as mb  # noqa: E402
import wearrender as wr  # noqa: E402

ROOT = HERE.parents[2]
MODELS = HERE / "models/headbands"
OUT = bb2vprop.OUT
PREVIEW = HERE / "preview/headbands"
BG = (24, 24, 30)
N = 40                # frames
FRAME_MS = 100
TAU = 2 * math.pi
# patches: (x, y, w, h) in quarter pixels
PANO, TOP, BOTTOM, CLOTH, PLATE_EDGE, TAIL, PLATE = (0, 0, 160, 12), (2, 16, 6, 6), (12, 16, 6, 6), (22, 15, 16, 16), (42, 16, 6, 6), (52, 16, 28, 8), (166, 2, 20, 16)


def rgb(h):
    return np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)], float)


def hash01(*v):
    """A fixed pseudo-random number 0..1 for whole numbers."""
    n = 0x9E3779B9
    for a in v:
        n = (n ^ (int(a) + 0x7F4A7C15)) * 0x85EBCA6B & 0xFFFFFFFF
        n ^= n >> 13
    return (n * 0xC2B2AE35 & 0xFFFFFFFF) / 0xFFFFFFFF


class Frame:
    """One frame's parts while a design paints them. k: texels per quarter pixel (1 pixel art, 4 HD)."""

    def __init__(self, k):
        self.k = k
        self.pano = np.zeros((12 * k, 160 * k, 3))
        self.top = self.bottom = self.cloth = self.plate_edge = rgb("#202024")
        self.plate = None
        self.tail = None

    def atlas(self):
        k = self.k
        img = np.zeros((32 * k, 256 * k, 3))
        img[:] = self.cloth

        def put(region, art):
            x, y, w, h = (v * k for v in region)
            art = np.broadcast_to(art, (h, w, 3))
            g = k * 2 if region is not PANO else 0     # the patch's colours run on round it, so smooth sampling has no seams
            y0, y1, x0, x1 = max(0, y - g), min(img.shape[0], y + h + g), max(0, x - g), min(img.shape[1], x + w + g)
            yy = np.clip(np.arange(y0, y1) - y, 0, h - 1)
            xx = np.clip(np.arange(x0, x1) - x, 0, w - 1)
            img[y0:y1, x0:x1] = art[yy][:, xx]
        put(TOP, self.top), put(BOTTOM, self.bottom), put(CLOTH, self.cloth), put(PLATE_EDGE, self.plate_edge)
        if self.tail is not None:
            put(TAIL, self.tail)
        if self.plate is not None:
            put(PLATE, self.plate)
        put(PANO, self.pano)
        img[12 * k:12 * k + 2 * k, :160 * k] = self.pano[-1]
        return np.clip(img, 0, 255).astype(np.uint8)


# ---------------------------------------------------------------- HD: plain bands, one motif, glitches and hard cuts
def grid(k):
    """Skin-pixel coordinates of every panorama texel: u 0..40 round the head (5 = the middle of the front), v 0..3 down."""
    u = (np.arange(160 * k) + 0.5) / (4 * k)
    v = (np.arange(12 * k) + 0.5) / (4 * k)
    return np.meshgrid(u, v)


def split(img, dx):
    """The RGB split of a glitch: red one way, blue the other."""
    out = img.copy()
    out[:, :, 0] = np.roll(img[:, :, 0], dx, axis=1)
    out[:, :, 2] = np.roll(img[:, :, 2], -dx, axis=1)
    return out


def shift_rows(img, y0, y1, dx):
    out = img.copy()
    out[y0:y1] = np.roll(img[y0:y1], dx, axis=1)
    return out


def glitch(img, step, seed=0):
    """Frame number step (0, 1, 2 ...) of a short glitch burst."""
    h = img.shape[0]
    out = split(img, (10, -16, 6)[step % 3])
    y = int(h * (0.15 + 0.5 * hash01(seed, step)))
    out = shift_rows(out, y, y + h // 5, (28, -40, 14)[step % 3])
    if step % 3 == 1:
        y = int(h * 0.7 * hash01(seed, step, 7))
        out = shift_rows(out, y, y + h // 8, 22)
    return out


def stamp(pano, art, alpha, cu=5.0, cv=1.5, k=4):
    """Lays art (h, w, 3) with alpha (h, w) on the panorama, centred on skin pixel (cu, cv)."""
    h, w = alpha.shape
    x0, y0 = int(round(cu * 4 * k - w / 2)), int(round(cv * 4 * k - h / 2))
    part = pano[y0:y0 + h, x0:x0 + w]
    part[:] = part * (1 - alpha[:, :, None]) + art * alpha[:, :, None]


def bitmap(rows, cell, colour):
    """A small pixel motif enlarged: -> (art, alpha)."""
    a = np.array([[ch == "#" for ch in r] for r in rows], float).repeat(cell, 0).repeat(cell, 1)
    return np.broadcast_to(colour, a.shape + (3,)), a


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def around(U, centre):
    """Signed distance round the head (the band is 40 px round) from a centre."""
    return (U - centre + 20) % 40 - 20


def pulse(U, f, laps=1, width=3.0, phase=0.0):
    """A soft light running round the band: `laps` times per loop, so the loop has no jump."""
    return np.exp(-around(U, (40 * (f / N * laps + phase)) % 40) ** 2 / (2 * width ** 2))


def mix(img, colour, amount):
    return img * (1 - amount[:, :, None]) + colour * amount[:, :, None]


def plain(k, colour, line=None, top=0.16):
    """A band in one colour, a little lighter along its upper edge, a fine line near both edges if wanted."""
    U, V = grid(k)
    img = np.zeros(U.shape + (3,))
    img[:] = colour
    img *= (1 + top * np.clip(1 - V / 0.5, 0, 1) - 0.18 * np.clip((V - 2.5) / 0.5, 0, 1))[:, :, None]
    if line is not None:
        for v in (0.42, 2.58):
            img[np.abs(V - v) < 0.07] = line
    return img


def velo(f):
    fr = Frame(4)
    U, V = grid(4)
    img = plain(4, rgb("#141418"), None)
    # two red light lines run round the band all the time (one lap per loop each way), the band itself breathes a little
    for v, laps in ((0.42, 1), (2.58, -1)):
        line = np.abs(V - v) < 0.09
        glow = np.exp(-(V - v) ** 2 / 0.05)
        lit = 0.25 + 1.2 * pulse(U, f, laps, 4.0) + 0.9 * pulse(U, f, laps, 2.0, 0.5)
        img = mix(img, rgb("#ff3040"), np.clip(glow * 0.35 * lit, 0, 0.8))
        img[line] = np.clip(rgb("#b81c2a") * (0.55 + 0.9 * lit[line])[:, None], 0, 255)
    img = mix(img, rgb("#c01830"), 0.38 * pulse(U, f, 1, 5.0) * (1 - 0.4 * np.abs(V - 1.5) / 1.5))      # a red wash, one lap per loop
    img = mix(img, rgb("#c01830"), 0.22 * pulse(U, f, -1, 3.0, 0.5))
    img *= (1 + 0.12 * np.sin(TAU * (U / 10 - f / N)))[:, :, None]        # a slow sheen sliding round
    fr.pano = img
    logo = Image.open(ROOT / "Logo.png").convert("RGBA")
    logo = logo.crop(logo.getbbox())
    hgt = 30
    logo = np.array(logo.resize((round(hgt * logo.width / logo.height), hgt), Image.LANCZOS), float)
    glow = 0.5 + 0.5 * math.sin(TAU * f / N * 2)                           # the logo breathes twice per loop
    stamp(fr.pano, np.clip(logo[:, :, :3] * (1.0 + 0.3 * glow), 0, 255), logo[:, :, 3] / 255)
    halo = np.exp(-(around(U, 5) ** 2 / 1.6 + (V - 1.5) ** 2 / 0.5))
    fr.pano = mix(fr.pano, rgb("#e0243a"), halo * (0.12 + 0.2 * glow))
    for start, length in ((11, 3), (27, 2), (30, 2)):
        if start <= f < start + length:
            fr.pano = glitch(fr.pano, f - start, 1)
    fr.top, fr.bottom, fr.cloth = rgb("#26262c"), rgb("#0c0c0f"), rgb("#141418")
    return fr


FACES = [["..##.....##..", "..##.....##..", "..##.....##..", ".............", ".#.........#.", "..#.......#..", "...#######..."],
         ["..##.........", "..##...#####.", "..##.........", ".............", ".#.........#.", "..#.......#..", "...#######..."],
         ["..##.....##..", "..##.....##..", ".............", "....#####....", "....#...#....", "....#...#....", "....#####...."],
         [".##.......##.", "..##.....##..", ".##.......##.", ".............", "...#######...", "...#.#.#.#...", "...#######..."],
         ["..##.....##..", "..##.....##..", "..##.....##..", ".............", ".............", "...#######...", "............."]]


def mood(f):
    fr = Frame(4)
    U, V = grid(4)
    img = plain(4, rgb("#111114"))
    img = mix(img, rgb("#2a2a34"), 0.5 * (np.sin(TAU * (U / 2.5 - f / N * 2)) > 0.6) * (np.abs(V - 1.5) < 1.5))     # a dotted rail sliding round
    img = mix(img, rgb("#ffffff"), 0.22 * pulse(U, f, 1, 5.0) * np.clip(1 - np.abs(V - 1.5) / 1.6, 0, 1))          # a white wave running round
    img = mix(img, rgb("#ffffff"), 0.12 * pulse(U, f, -2, 2.0, 0.3))
    fr.pano = img
    which, into = f // 8, f % 8
    mood_colour = ["#f4f4f6", "#ffd24a", "#7cd8ff", "#ff7aa0", "#a8ff9a"][which % 5]
    art, a = bitmap(FACES[which % len(FACES)], 5, rgb("#f4f4f6"))
    glow = np.exp(-(around(U, 5) ** 2 / 3.0 + (V - 1.5) ** 2 / 0.8))
    fr.pano = mix(fr.pano, rgb(mood_colour), glow * (0.10 + 0.18 * math.sin(math.pi * into / 8)))
    stamp(fr.pano, art, a)
    if into >= 6:                                  # the face stands still, a short glitch, then the cut to the next one
        fr.pano = glitch(fr.pano, into - 6, which)
    fr.top, fr.bottom, fr.cloth = rgb("#232328"), rgb("#0a0a0c"), rgb("#111114")
    return fr


SYMBOLS = [(["..##.##..", ".#######.", ".#######.", ".#######.", "..#####..", "...###...", "....#...."], "#e0364a"),                       # heart
           (["....#....", "....#....", ".#######.", "..#####..", "...###...", "..##.##..", ".#.....#."], "#f2b632"),                       # star
           (["....##...", "...##....", "..#####..", "....##...", "...##....", "..##.....", "..#......"], "#35b6e8"),                       # bolt
           (["....#....", "...###...", "..#####..", ".#######.", "..#####..", "...###...", "....#...."], "#3fc47a"),                       # diamond
           (["...###...", "..##.....", ".##......", ".##......", ".##......", "..##.....", "...###..."], "#9a6cf0")]                       # moon


def cycle(f):
    fr = Frame(4)
    U, V = grid(4)
    which, into = f // 8, f % 8
    rows, colour = SYMBOLS[which % len(SYMBOLS)]
    fr.pano = plain(4, rgb("#e9e6df"), top=0.06)
    # a ring of the symbol's colour spreads from the symbol along the band, then the next symbol takes over
    radius = 1 + 20 * into / 8
    ring = np.exp(-(np.abs(around(U, 5)) - radius) ** 2 / 3.0) * np.clip(1 - into / 9, 0.15, 1)
    fr.pano = mix(fr.pano, rgb(colour), np.clip(ring * 0.75, 0, 0.8))
    fill = smooth(radius + 1, radius - 4, np.abs(around(U, 5)))
    fr.pano = mix(fr.pano, rgb(colour), fill * 0.25)
    fr.pano = mix(fr.pano, rgb("#ffffff"), 0.25 * pulse(U, f, -1, 4.0) * (1 - fill))
    art, a = bitmap(rows, 5, rgb("#17171b") if into < 6 else rgb(colour))
    stamp(fr.pano, art, a)
    if into >= 6:                                  # before the cut the symbol flashes in its colour with a glitch
        fr.pano = glitch(fr.pano, into - 6, which + 20)
    dot = (np.abs(U - 25) < 0.5) & (np.abs(V - 1.5) < 0.5)   # one small square at the back in the symbol's colour
    fr.pano[dot] = rgb(colour)
    fr.top, fr.bottom, fr.cloth = rgb("#f6f4ee"), rgb("#b9b5aa"), rgb("#dedad2")
    return fr


def galaxy(f):
    fr = Frame(4)
    U, V = grid(4)
    a = U / 40 * TAU + TAU * f / N                  # everything repeats once round the head, and the whole nebula turns once per loop
    cloud = 0.5 + 0.5 * np.sin(2 * a + 1.3 * np.sin(V * 1.4) + 0.6) * np.cos(a * 3 + V * 0.9)
    teal = 0.5 + 0.5 * np.sin(3 * a - V * 1.1 + 2.0)
    img = np.zeros(U.shape + (3,))
    img[:] = rgb("#0a0a22")
    img += rgb("#5a1f8a") * (cloud ** 2 * 0.75)[:, :, None]
    img += rgb("#b0306e") * (np.clip(cloud - 0.6, 0, 1) ** 2 * 1.6)[:, :, None]
    img += rgb("#1b5a8c") * (teal ** 3 * 0.45 * (1 - cloud))[:, :, None]
    img *= (1 - 0.35 * np.abs(V - 1.5) / 1.5)[:, :, None]
    X, Y = np.meshgrid(np.arange(img.shape[1]), np.arange(img.shape[0]))
    for s in range(90):                              # stars: most small, a few bright ones, each twinkling at its own pace
        x, y = (hash01(s, 1) * img.shape[1] + img.shape[1] * (f / N) * (1 + s % 2)) % img.shape[1], 3 + hash01(s, 2) * (img.shape[0] - 6)
        big = hash01(s, 3) > 0.85
        light = 0.25 + 0.75 * (0.5 + 0.5 * math.sin(TAU * (f / N * (2 + s % 3) + hash01(s, 4))))
        dx = np.minimum(np.abs(X - x), img.shape[1] - np.abs(X - x))
        d2 = dx ** 2 + (Y - y) ** 2
        glow = np.exp(-d2 / (2.2 if big else 0.7)) * light * (1.0 if big else 0.75)
        if big:
            glow += (np.exp(-dx ** 2 / 0.5 - (Y - y) ** 2 / 14) + np.exp(-dx ** 2 / 14 - (Y - y) ** 2 / 0.5)) * 0.5 * light
        img += rgb(("#ffffff", "#cfe0ff", "#ffe6c8")[s % 3]) * glow[:, :, None]
    if 22 <= f < 30:                                 # one shooting star over the front
        t = (f - 22) / 8
        hx, hy = (2.2 + 5.5 * t) * 16, (0.5 + 1.4 * t) * 16
        along = (X - hx) * 0.969 + (Y - hy) * 0.246
        across = -(X - hx) * 0.246 + (Y - hy) * 0.969
        trail = np.exp(-across ** 2 / 1.2) * np.clip(1 + along / 26, 0, 1) * (along <= 0) * math.sin(math.pi * t)
        img += rgb("#ffffff") * trail[:, :, None]
    fr.pano = img
    fr.top, fr.bottom, fr.cloth = rgb("#1c1640"), rgb("#07071a"), rgb("#121030")
    return fr


def shinobi(f):
    fr = Frame(4)
    U, V = grid(4)
    X, Y = np.meshgrid(np.arange(U.shape[1]), np.arange(U.shape[0]))
    cloth = np.zeros(U.shape + (3,))
    cloth[:] = rgb("#1b2440")
    cloth *= (1 + 0.07 * (((X + Y) // 3) % 2) - 0.05 * (((X - Y) // 3) % 2))[:, :, None]      # the weave
    cloth *= (1 + 0.14 * np.clip(1 - V / 0.5, 0, 1) - 0.2 * np.clip((V - 2.5) / 0.5, 0, 1))[:, :, None]
    for v in (0.3, 2.7):                              # stitching: dashes that run round the band
        dash = ((X + f * 2) // 8) % 2 == 0
        cloth[(np.abs(V - v) < 0.05) & dash] = rgb("#8f9bc4")
    sweep = (U - 40 * f / N + 20) % 40 - 20           # a soft light that wanders round once per loop
    cloth *= (1 + 0.8 * np.exp(-sweep ** 2 / 6.0))[:, :, None]
    cloth *= (1 + 0.16 * np.sin(TAU * (U / 10 - f / N * 2) + V * 1.2))[:, :, None]      # the cloth rippling round the head
    fr.pano = cloth
    # the plate: brushed steel, an engraved emblem of our own (a crescent holding a diamond), four rivets
    k = 16
    PX, PY = np.meshgrid((np.arange(20 * 4) + 0.5) / k, (np.arange(16 * 4) + 0.5) / k)   # 5 x 4 skin pixels
    steel = np.zeros(PX.shape + (3,))
    brushed = np.array([hash01(y, 9) for y in range(PX.shape[0])])[:, None]
    steel[:] = rgb("#aab2c2")
    steel *= (0.9 + 0.16 * brushed + 0.12 * (1 - PY / 4))[:, :, None]
    edge = (PX < 0.2) | (PX > 4.8) | (PY < 0.2) | (PY > 3.8)
    steel[edge] = rgb("#5b6272")
    cx, cy = 2.5, 2.0
    r = np.hypot(PX - cx, PY - cy)
    moon = (r < 1.35) & (np.hypot(PX - cx, PY - (cy - 0.55)) > 1.2)
    diamond = (np.abs(PX - cx) + np.abs(PY - (cy - 0.45))) < 0.5
    groove = moon | diamond
    lit = np.roll(groove, 2, axis=0) & ~groove          # the lower lip of the engraving catches the light
    emblem = 0.5 + 0.5 * math.sin(TAU * f / N * 2)
    steel[groove] = rgb("#3a4050") * (1 - emblem) + rgb("#9fb8ff") * emblem
    steel[lit] = rgb("#e6ebf4")
    for rx, ry in ((0.55, 0.55), (4.45, 0.55), (0.55, 3.45), (4.45, 3.45)):
        d = np.hypot(PX - rx, PY - ry)
        steel[d < 0.2] = rgb("#6c7486")
        steel[np.hypot(PX - rx + 0.05, PY - ry + 0.05) < 0.08] = rgb("#e6ebf4")
    if f % 20 < 12:                                   # a glint crossing the plate, twice per loop
        t = (f % 20) / 12
        band = np.exp(-((PX + PY * 0.5) - (-1 + 9 * t)) ** 2 / 0.25)
        steel += (rgb("#ffffff") - steel) * (band * 0.55 * ~edge)[:, :, None]
    fr.plate = steel
    fr.plate_edge = rgb("#5b6272")
    TX, TY = np.meshgrid(np.arange(28 * 4), np.arange(8 * 4))
    tail = np.zeros(TX.shape + (3,))
    tail[:] = rgb("#1b2440")
    tail *= (1 + 0.07 * (((TX + TY) // 3) % 2) - 0.05 * (((TX - TY) // 3) % 2))[:, :, None]
    tail[:, -10:-6] = rgb("#8f9bc4")
    fr.tail = tail
    fr.top, fr.bottom, fr.cloth = rgb("#2a3458"), rgb("#10162a"), rgb("#1b2440")
    return fr


# ---------------------------------------------------------------- pixel art: a small scene running round the band
def rows(colours):
    img = np.zeros((12, 160, 3))
    for y, c in enumerate(colours):
        img[y] = rgb(c)
    return img


def clouds_layer(U, V, f, seed, laps, y0, spread, count, width, thick):
    """Soft cloud streaks drifting round the band `laps` times per loop (so it loops without a jump): -> 0..1 density."""
    d = np.zeros(U.shape)
    for i in range(count):
        cx = (hash01(seed, i, 1) * 40 + 40 * f / N * laps) % 40
        cy = y0 + (hash01(seed, i, 2) - 0.5) * spread
        w = width * (0.6 + 0.8 * hash01(seed, i, 3))
        d = np.maximum(d, np.exp(-around(U, cx) ** 2 / (2 * w ** 2) - (V - cy) ** 2 / (2 * thick ** 2)))
    return d


def sunset(f):
    fr = Frame(4)
    U, V = grid(4)
    sky = np.zeros(U.shape + (3,))
    stops = [(0.0, "#2a1860"), (0.8, "#6a2a78"), (1.4, "#c8486e"), (1.9, "#f2804c"), (2.4, "#ffb35a"), (3.0, "#ffd88a")]
    for ch in range(3):
        sky[:, :, ch] = np.interp(V, [p for p, _ in stops], [rgb(c)[ch] for _, c in stops])
    # the sun low over the front: a disc with a wide halo, rays slowly turning, breathing a little
    breath = 1 + 0.04 * math.sin(TAU * f / N * 2)
    dist = np.hypot(around(U, 5) * 0.9, (V - 1.75))
    halo = np.exp(-dist ** 2 / (2 * (1.3 * breath) ** 2))
    sky = mix(sky, rgb("#ffcf7a"), np.clip(halo * 0.65, 0, 1))
    ang = np.arctan2(V - 1.75, around(U, 5) * 0.9)
    rays = 0.5 + 0.5 * np.sin(8 * ang + TAU * f / N)
    sky = mix(sky, rgb("#ffe6a0"), np.clip(rays * halo * 0.3, 0, 1))
    disc = smooth(0.62 * breath + 0.06, 0.62 * breath - 0.06, dist)
    sky = mix(sky, rgb("#fff4c8"), disc)
    # clouds in two layers, the far one slow, the near one a lap faster; they catch the light on the sun's side
    for seed, laps, y0, spread, count, width, thick, colour in ((3, 1, 1.0, 0.8, 7, 2.2, 0.16, "#ff9a78"), (5, 2, 1.6, 0.9, 6, 2.8, 0.14, "#ffc08a")):
        c = clouds_layer(U, V, f, seed, laps, y0, spread, count, width, thick)
        sky = mix(sky, rgb(colour), np.clip(c * 0.8, 0, 0.85))
    # a skyline: buildings of random width and height, windows that go on and off
    X = np.arange(U.shape[1])
    ground = np.zeros(U.shape[1])
    wins = np.zeros(U.shape)
    for b in range(40):
        x0 = (b * 16)
        w = 16
        height = 0.5 + hash01(b, 3) * 1.1
        if abs(around(np.array([b + 0.5]), 5)[0]) < 3:
            height = min(height, 0.4 + hash01(b, 5) * 0.2)
        ground[x0:x0 + w] = np.maximum(ground[x0:x0 + w], 3.0 - height)
    top = np.tile(ground, (U.shape[0], 1))
    base = (V >= top)
    sky[base] = rgb("#1a0f2e") * (1 + 0.25 * (1 - (V[base] - top[base]) / 1.2)).clip(0.8, 1.3)[:, None]
    for b in range(40):
        x0 = b * 16
        height = 3.0 - ground[x0]
        for wy in np.arange(ground[x0] + 0.3, 2.85, 0.36):
            for wx in (x0 + 3, x0 + 9):
                on = hash01(b, int(wy * 10), wx, (f + int(hash01(b, int(wy * 10), wx) * 40)) // 14) < 0.5
                if on:
                    yy = int(wy * 16)
                    sky[yy:yy + 4, wx:wx + 4] = rgb("#ffd36a")
    # birds crossing the sky
    for i in range(3):
        bx = (hash01(i, 40) * 40 + 40 * f / N * 1) % 40
        by = 0.7 + hash01(i, 41) * 0.8 + 0.1 * math.sin(TAU * (f / N * 2 + i / 3))
        flap = 0.5 + 0.5 * math.sin(TAU * (f / N * 6 + i))
        wing = np.abs(around(U, bx)) * 0.5
        bird = (np.abs(V - (by - 0.18 * flap * np.clip(0.5 - wing, 0, 1) * 2 + wing * 0.3)) < 0.06) & (np.abs(around(U, bx)) < 0.6)
        sky[bird] = rgb("#2a1740")
    fr.pano = sky
    fr.top, fr.bottom, fr.cloth = rgb("#2a1860"), rgb("#150c24"), rgb("#1a0f2e")
    return fr


def ocean(f):
    fr = Frame(1)
    img = rows(["#7cc4f0", "#8cd0f4", "#a0dcf6", "#b8e8f8", "#d0f0fa", "#2a7cc0", "#2470b4", "#1e64a8", "#1a589a", "#164c8c", "#12407c", "#0e346c"])
    for cx, cy, w in ((62, 1, 7), (104, 2, 5), (140, 1, 6)):          # a few still clouds away from the front
        img[cy, cx:cx + w] = rgb("#ffffff")
        img[cy + 1, cx - 1:cx + w + 1] = rgb("#ffffff")
    img[1:4, 96:99] = rgb("#fff2a8")                                  # the sun at the back
    for y in range(5, 12):                             # crests wandering towards the wearer's left, slower further out
        speed = 1 if y > 7 else 0.5
        for x in range(160):
            phase = (x + int(f * speed) + y * 3) % (8 if y > 7 else 10)
            if phase == 0 or (phase == 1 and y % 2 == 0):
                img[y, x] = rgb("#bfe6fa") if y < 8 else rgb("#6fb4e6")
    bob = 1 if (f // 10) % 2 else 0                    # a sailing boat riding the swell in front
    x, y = 17, 3 + bob
    img[y + 3, x:x + 7] = rgb("#7a4a2a")
    img[y + 4, x + 1:x + 6] = rgb("#5c3620")
    for i in range(4):
        img[y - 1 + i, x + 3] = rgb("#3a2a20")
        img[y - 1 + i, x + 4:x + 4 + i] = rgb("#fafafa")
    img[y + 1:y + 3, x + 1:x + 3] = rgb("#e8504a")
    fr.pano = img
    fr.top, fr.bottom, fr.cloth = rgb("#7cc4f0"), rgb("#0a2a58"), rgb("#12407c")
    return fr


def fireflies(f):
    fr = Frame(1)
    img = rows(["#0a1030", "#0c1438", "#0e1840", "#101c46", "#12204a", "#14244e", "#142650", "#142650", "#122448", "#102040", "#0c1830", "#08101c"])
    for s in range(26):
        x, y = int(hash01(s, 1) * 160), int(hash01(s, 2) * 5)
        if (f + s * 7) // 10 % 4 or s % 3:
            img[y, x] = rgb("#dfe8ff") if s % 4 else rgb("#8f9cd0")
    img[1:5, 9:13] = rgb("#f2f0d8")                    # the moon, front left
    img[1:4, 11:13] = img[0, 0]
    img[4, 12] = img[0, 0]
    for t in range(40):                                # pines: a far row and a near one
        for layer, colour in ((0, "#0e2a34"), (1, "#061418")):
            cx = int(hash01(t, layer, 1) * 160)
            height = (4 if layer == 0 else 5) + int(hash01(t, layer, 2) * 4)
            for i in range(height):
                half = 1 + (i * 3) // max(1, height) if i else 0
                xs = np.arange(cx - half, cx + half + 1) % 160
                img[12 - height + i, xs] = rgb(colour)
    img[11] = rgb("#061418")
    for s in range(16):                                # fireflies: each drifts round its own small loop and glows on and off
        a = TAU * (f / N * (1 + s % 2) + hash01(s, 5))
        x = int(hash01(s, 6) * 160 + 2.5 * math.cos(a)) % 160
        y = int(3 + hash01(s, 7) * 7 + 1.5 * math.sin(a * (1 + s % 2)))
        glow = math.sin(TAU * (f / N + hash01(s, 8)))
        if glow > -0.2:
            img[min(11, y), x] = rgb("#f0ff8a") if glow > 0.4 else rgb("#9ab83a")
    fr.pano = img
    fr.top, fr.bottom, fr.cloth = rgb("#0a1030"), rgb("#04080e"), rgb("#061418")
    return fr


def magma(f):
    fr = Frame(4)
    U, V = grid(4)
    t = f / N
    # two layers of slow plasma running against each other, folded into crust plates over a bright lava river
    warp = 1.4 * np.sin(TAU * (2 * U / 40 - t) + V * 1.7) + 0.9 * np.sin(TAU * (3 * U / 40 + t) - V * 2.3)
    plasma = 0.5 + 0.25 * np.sin(TAU * (U / 40 * 3 - t * 2) + warp) + 0.25 * np.sin(TAU * (U / 40 * 5 + t) - warp * 0.7 + V)
    crust = smooth(0.42, 0.55, plasma)                     # 1 = dark crust, 0 = open lava
    lava = np.zeros(U.shape + (3,))
    heat = np.clip(1 - plasma * 1.1 + 0.15 * np.sin(TAU * (U / 40 * 4 + t * 2)), 0, 1)
    for ch in range(3):
        lava[:, :, ch] = np.interp(heat, [0, 0.35, 0.65, 0.85, 1.0], [rgb(c)[ch] for c in ("#a82a10", "#e8541a", "#ff8a1e", "#ffc23a", "#fff0a0")])
    rock = rgb("#241619") * (0.8 + 0.5 * np.clip(np.sin(U * 5.3 + V * 3.1) * np.sin(U * 2.1 - V * 4.7), 0, 1))[:, :, None]
    img = mix(lava, rock, crust)
    edge = np.exp(-(plasma - 0.485) ** 2 / 0.0012)       # the crust's rim glows white-hot
    img = mix(img, rgb("#ffd05a"), np.clip(edge * 0.9, 0, 1))
    img = mix(img, rgb("#ff6a1a"), 0.25 * np.exp(-(plasma - 0.35) ** 2 / 0.02) * crust)
    # stalactites hanging from the top edge, dark, with a hot tip
    drip = np.abs(((U * 2.5) % 1) - 0.5)
    length = 0.15 + 0.7 * np.array([hash01(int(u * 2.5), 9) for u in U[0]])[None, :]
    tooth = V < length * (1 - drip * 1.6)
    img[tooth] = rgb("#140c10")
    img = mix(img, rgb("#ff7a20"), 0.5 * (tooth & (V > length * (1 - drip * 1.6) - 0.12)))
    # embers rising from the river and fading out
    for s in range(26):
        x = hash01(s, 11) * 40
        life = (t * (1 + s % 2) + hash01(s, 12)) % 1
        y = 2.9 - life * 2.8
        xx = x + 0.4 * math.sin(TAU * (life * 2 + hash01(s, 13)))
        e = np.exp(-(around(U, xx) ** 2 / 0.012 + (V - y) ** 2 / 0.02)) * (1 - life) ** 1.2
        img = mix(img, rgb("#ffe08a"), np.clip(e * 1.3, 0, 1))
    img *= (1 - 0.25 * np.clip((V - 2.4) / 0.6, 0, 1))[:, :, None]
    fr.pano = img
    fr.top, fr.bottom, fr.cloth = rgb("#140c10"), rgb("#8a2c12"), rgb("#241619")
    return fr


def drift(f):
    fr = Frame(4)
    U, V = grid(4)
    sky = np.zeros(U.shape + (3,))
    stops = [(0.0, "#3a8ee8"), (1.2, "#6cb8f6"), (2.2, "#a8dcfa"), (3.0, "#e2f4ff")]
    for ch in range(3):
        sky[:, :, ch] = np.interp(V, [p for p, _ in stops], [rgb(c)[ch] for _, c in stops])
    # light shafts sliding slowly round
    sky = mix(sky, rgb("#ffffff"), 0.12 * (0.5 + 0.5 * np.sin(TAU * (U / 40 * 4 - f / N))) * (1 - V / 3))
    # three layers of cloud: far ones small and pale, near ones big and bright; each layer drifts at its own speed
    for seed, laps, y0, spread, count, width, thick, hi, lo, a in ((1, 1, 2.0, 1.4, 9, 1.6, 0.12, "#f4fbff", "#c4e0f6", 0.55),
                                                                 (2, 2, 1.4, 1.2, 7, 2.4, 0.2, "#ffffff", "#bcd8f0", 0.8),
                                                                 (4, 3, 2.1, 1.0, 5, 3.4, 0.3, "#ffffff", "#aecbea", 0.95)):
        c = clouds_layer(U, V, f, seed, laps, y0, spread, count, width, thick)
        shade = smooth(0.0, 1.0, (V - (y0 - spread / 2)) / spread)
        col = np.zeros(U.shape + (3,))
        for ch in range(3):
            col[:, :, ch] = rgb(hi)[ch] * (1 - shade * 0.5) + rgb(lo)[ch] * shade * 0.5
        sky = mix(sky, col, np.clip(c * a * 1.3, 0, a))
    # birds with flapping wings, circling
    for i in range(4):
        bx = (hash01(i, 50) * 40 + 40 * f / N * (1 + i % 2)) % 40
        by = 0.6 + hash01(i, 51) * 1.4 + 0.1 * math.sin(TAU * (f / N * 3 + i))
        flap = math.sin(TAU * (f / N * 8 + i * 0.3))
        dx = around(U, bx)
        wing = np.abs(dx)
        line = by - 0.22 * flap * np.clip(1 - wing / 0.9, 0, 1) + 0.1 * wing
        bird = (np.abs(V - line) < 0.055) & (wing < 0.9)
        sky[bird] = rgb("#24406a")
    fr.pano = sky
    fr.top, fr.bottom, fr.cloth = rgb("#3a8ee8"), rgb("#e2f4ff"), rgb("#8cccf6")
    return fr


BANDS = [
    dict(id="headband_velo", name="Velo Headband", paint=velo, hd=True, price=1100, accent="#d8222f",
         description="A black band with the Velo logo on the front - every few seconds it glitches."),
    dict(id="headband_mood", name="Mood Headband", paint=mood, hd=True, price=1000, accent="#f4f4f6",
         description="A black band with a small face that switches moods with a glitch."),
    dict(id="headband_cycle", name="Cycle Headband", paint=cycle, hd=True, price=1000, accent="#e9e6df",
         description="A white band with one symbol that keeps switching: heart, star, bolt, diamond, moon."),
    dict(id="headband_galaxy", name="Galaxy Headband", paint=galaxy, hd=True, step=2, price=1200, accent="#7a3ab8",
         description="A band of deep space: twinkling stars over a violet nebula, and a shooting star now and then."),
    dict(id="headband_shinobi", name="Shinobi Headband", paint=shinobi, hd=True, step=2, price=1250, accent="#aab2c2", plate=True, tails=True,
         description="Navy cloth, a steel plate engraved with a crescent and a diamond, two tails at the back."),
    dict(id="headband_sunset", name="Sunset Skyline", paint=sunset, hd=True, price=900, accent="#f6924c",
         description="A smooth sunset skyline round your head: a glowing sun, drifting clouds, birds and windows lighting up."),
    dict(id="headband_ocean", name="Ocean Waves", paint=ocean, hd=False, price=900, accent="#2a7cc0",
         description="Pixel waves rolling round your head, a small sailing boat out in front."),
    dict(id="headband_fireflies", name="Firefly Forest", paint=fireflies, hd=False, price=950, accent="#f0ff8a",
         description="A pixel night forest under the moon, fireflies drifting between the pines."),
    dict(id="headband_magma", name="Magma Headband", paint=magma, hd=True, price=1000, accent="#ff8a1e",
         description="A river of lava under a cracked crust, glowing rims and embers rising - it never stops flowing."),
    dict(id="headband_drift", name="Drift Headband", paint=drift, hd=True, price=950, accent="#6cb8f6",
         description="A bright sky wrapped round your head: soft clouds drifting in three layers, birds on the wing."),
]

# ---------------------------------------------------------------- the model
B0, B1 = 28.0, 31.0     # the band's height in the .bbmodel (the neck is y = 24)


def uv(region, k, part=None):
    """A patch's corners in texels (part: left / right as shares of its width)."""
    x, y, w, h = (v * k for v in region)
    a, b = part or (0, 1)
    return [x + w * a, y, x + w * b, y + h]


def cubes(band):
    """-> [(name, from, to, origin, rotation, {face: region or (region, share of its width)})]"""
    p = lambda a, b: (PANO, (a / 40, b / 40))
    out = [("band_front", (-5, B0, -5), (5, B1, -4), None, None, {"north": p(0, 10), "west": p(10, 11), "east": p(39, 40), "up": TOP, "down": BOTTOM}),
           ("band_back", (-5, B0, 4), (5, B1, 5), None, None, {"south": p(20, 30), "west": p(19, 20), "east": p(30, 31), "up": TOP, "down": BOTTOM}),
           ("band_left", (-5, B0, -4), (-4, B1, 4), None, None, {"west": p(11, 19), "up": TOP, "down": BOTTOM}),
           ("band_right", (4, B0, -4), (5, B1, 4), None, None, {"east": p(31, 39), "up": TOP, "down": BOTTOM}),
           ]
    if band.get("plate"):
        out.append(("plate", (-2.5, B0 - 0.5, -5.5), (2.5, B1 + 0.5, -5), None, None,
                    {"north": PLATE, **{f: PLATE_EDGE for f in ("east", "west", "up", "down")}}))
    if band.get("tails"):
        out.append(("knot", (-1, B0 + 0.5, 5), (1, B1 - 0.5, 5.75), None, None, {f: CLOTH for f in ("south", "east", "west", "up", "down")}))
        for name, x, length, rot in (("tail_left", -1.25, 6, (22, -22, 0)), ("tail_right", 0.25, 5, (34, 18, 0))):
            share = (0, length / 7)      # the tail patch is 7 px long
            out.append((name, (x, B0 + 0.5, 5.5), (x + 1, B1 - 0.5, 5.5 + length), (x + 0.5, B0 + 1.5, 5.5), rot,
                        {"east": (TAIL, (share[1], 0)), "west": (TAIL, share), "south": CLOTH, "up": CLOTH, "down": CLOTH}))
    return out


def bbmodel(band, strip, k):
    w, h = 256 * k, 32 * k
    png = io.BytesIO()
    Image.fromarray(strip, "RGB").save(png, "PNG", optimize=True)
    uid = lambda s: str(uuid.uuid5(uuid.NAMESPACE_URL, f"velo-headband/{band['id']}/{s}"))
    elements = []
    for name, lo, hi, origin, rot, faces in cubes(band):
        fc = {}
        for f in ("north", "south", "east", "west", "up", "down"):
            r = faces.get(f)
            if r is None:
                fc[f] = {"uv": [0, 0, 0, 0], "texture": None}
            else:
                region, part = r if isinstance(r[0], tuple) else (r, None)
                fc[f] = {"uv": uv(region, k, part), "texture": 0}
        elements.append({"name": name, "box_uv": False, "rescale": False, "locked": False, "render_order": "default", "allow_mirror_modeling": True,
                         "from": list(lo), "to": list(hi), "autouv": 0, "color": 0, "origin": list(origin or (0, 24, 0)),
                         "rotation": list(rot or (0, 0, 0)), "faces": fc, "type": "cube", "uuid": uid(name)})
    ref = {"name": "wearer_head", "box_uv": False, "rescale": False, "locked": True, "render_order": "default", "allow_mirror_modeling": False,
           "from": [-4, 24, -4], "to": [4, 32, 4], "autouv": 0, "color": 8, "export": False, "origin": [0, 0, 0], "rotation": [0, 0, 0],
           "faces": {f: {"uv": [0, 0, 0, 0], "texture": None} for f in ("north", "south", "east", "west", "up", "down")}, "type": "cube", "uuid": uid("wearer")}
    group = lambda name, children, export=True: {"name": name, "origin": [0, 24, 0], "rotation": [0, 0, 0], "color": 0, "uuid": uid("group/" + name),
                                                 "export": export, "mirror_uv": False, "isOpen": export, "locked": not export, "visibility": True,
                                                 "autouv": 0, "children": children}
    return {"meta": {"format_version": "4.10", "model_format": "free", "box_uv": False}, "name": band["id"], "model_identifier": "",
            "visible_box": [4, 4, 1], "variable_placeholders": "", "variable_placeholder_buttons": [], "timeline_setups": [], "unhandled_root_fields": {},
            "resolution": {"width": w, "height": h}, "elements": elements + [ref],
            "outliner": [group("head", [e["uuid"] for e in elements]), group("wearer", [ref["uuid"]], False)],
            "textures": [{"path": "", "name": f"{band['id']}_texture.png", "folder": "", "namespace": "", "id": "0", "width": w, "height": h * N,
                          "uv_width": w, "uv_height": h, "particle": False, "layers_enabled": False, "sync_to_project": "", "render_mode": "default",
                          "render_sides": "auto", "frame_time": FRAME_MS // 50, "frame_order_type": "loop", "frame_order": "", "frame_interpolate": False,
                          "visible": True, "internal": True, "saved": False, "uuid": uid("texture"), "relative_path": f"{band['id']}_texture.png",
                          "source": "data:image/png;base64," + base64.b64encode(png.getvalue()).decode()}]}


# ---------------------------------------------------------------- build, pictures, seed
def build(band):
    k = 4 if band["hd"] else 1
    step = band.get("step", 1)     # step 2: every picture stays for two frames (half the texture memory in game)
    painted = {f: band["paint"](f).atlas() for f in range(0, N, step)}
    frames = [painted[f - f % step] for f in range(N)]
    strip = np.concatenate(frames, 0)
    id = band["id"]
    MODELS.mkdir(parents=True, exist_ok=True)
    Image.fromarray(strip, "RGB").save(MODELS / f"{id}_texture.png", optimize=True)
    (MODELS / f"{id}_texture.png.mcmeta").write_text(json.dumps({"animation": {"frametime": FRAME_MS // 50, "interpolate": False}}, indent=2) + "\n")
    (MODELS / f"{id}.bbmodel").write_text(json.dumps(bbmodel(band, strip, k), separators=(",", ":")))
    bone, verts, tris, _ = bb2vprop.convert(MODELS / f"{id}.bbmodel")
    bb2vprop.write_vprop(OUT / f"{id}.vprop", verts, tris)
    still = Image.fromarray(frames[0], "RGB")
    # pixel art enlarged without smoothing, so it stays crisp where the still is sampled smoothly (launcher, website)
    (still if band["hd"] else still.resize((still.width * 4, still.height * 4), Image.NEAREST)).save(OUT / f"{id}.png", optimize=True)
    Image.fromarray(strip, "RGB").save(OUT / f"{id}_anim.png", optimize=True)
    meta = {"slot": "headband", "name": band["name"], "price": band["price"], "accent": band["accent"], "description": band["description"],
            "bone": bone, "mirror": None, "tint": False, "frames": N, "frametime": FRAME_MS, "smooth": band["hd"]}
    (OUT / f"{id}.json").write_text(json.dumps(meta, indent=1, ensure_ascii=False))
    report = wr.fit(verts, tris, "headband", "head")
    return verts, tris, frames, meta, report


def pictures(band, verts, tris, frames, meta, gif=True):
    id = band["id"]
    tex, slim = mb.skin()
    textures = [np.dstack([fr, np.full(fr.shape[:2], 255, np.uint8)]).astype(float) for fr in frames]
    view = dict(zoom=11.5, centre=(0, -3.0, 0))
    wearer = wr.player(tex, slim)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    static = Image.new("RGB", (720, 360), BG)
    for k, yaw in enumerate((-14, 200)):
        img, _ = wr.draw(wearer + [(verts, tris, textures[0])], size=(360, 360), yaw=yaw, pitch=10, background=BG, **view)
        static.paste(img, (k * 360, 0))
    static.save(PREVIEW / f"{id}_static.png", optimize=True)
    # the Store picture: on the grey stand-in head, see-through background
    lo, hi = np.minimum(verts[:, :3].min(0), (-4, -8, -4)), np.maximum(verts[:, :3].max(0), (4, 1, 4))
    zoom = min(384 / (np.hypot(hi[0] - lo[0], hi[2] - lo[2]) + 1.5), 288 / (hi[1] - lo[1] + 3.0))
    img, a = wr.draw(wr.stand("head") + [(verts, tris, textures[0])], size=(384, 288), yaw=-30, pitch=14, zoom=zoom, centre=tuple((lo + hi) / 2), background=(0, 0, 0))
    img.putalpha(a)
    img.save(OUT / f"{id}_preview.png", optimize=True)
    if gif:
        # one turn in 50 steps of 80 ms = the 4 s of the texture's loop, so the GIF loops without a jump
        shots, size = [], 400
        for s in range(50):
            frame = textures[int(s * 80 / FRAME_MS) % N]
            img, _ = wr.draw(wearer + [(verts, tris, frame)], size=(size, size), yaw=-360.0 * s / 50, pitch=10, zoom=view["zoom"] * size / 360,
                             centre=view["centre"], ss=2 if band["hd"] else 1, background=BG)
            shots.append(img)
        sheet = Image.new("RGB", (size * 10 // 2, size * 5 // 2))
        for s, img in enumerate(shots):
            sheet.paste(img.resize((size // 2, size // 2), Image.NEAREST), (s % 10 * size // 2, s // 10 * size // 2))
        palette = sheet.quantize(255, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
        shots = [s.quantize(palette=palette, dither=Image.Dither.NONE) for s in shots]
        shots[0].save(PREVIEW / f"{id}_preview.gif", save_all=True, append_images=shots[1:], duration=80, loop=0, optimize=False, disposal=1)
    return static


def upsert_seed(ids):
    path = OUT.parent / "seed.json"
    text = path.read_text()
    seed = json.loads(text)
    known = {i["id"]: i for i in seed["items"]}
    for id in ids:
        meta = json.loads((OUT / f"{id}.json").read_text())
        files = {"mesh": f"wear/{id}.vprop", "texture": f"wear/{id}.png", "preview": f"wear/{id}_preview.png", "anim": f"wear/{id}_anim.png"}
        digest = hashlib.sha256(b"".join((OUT.parent / f).read_bytes() for f in files.values())).hexdigest()[:16]
        entry = {"id": "wear_" + id, "rev": 1, "hash": digest, "type": "wear", "name": meta["name"], "description": meta["description"],
                 "price": meta["price"], "status": "testing", "collection": "wardrobe", "accent": meta["accent"], "slot": meta["slot"],
                 "model": {"bone": meta["bone"], "frames": meta["frames"], "frametime": meta["frametime"], "smooth": meta["smooth"]}, "files": files}
        old = known.get(entry["id"])
        if old:
            entry["price"], entry["status"], entry["collection"] = old.get("price", entry["price"]), old.get("status", "testing"), old.get("collection", "wardrobe")
            entry["rev"] = old.get("rev", 1) + (old.get("hash") != digest)
            old.clear()
            old.update(entry)
        else:
            seed["items"].append(entry)
    path.write_text(mb.seed_text(text, seed))


def main():
    flags = [a for a in sys.argv[1:] if a.startswith("--")]
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    done, statics, failed = [], [], []
    for band in BANDS:
        if args and band["id"] not in args:
            continue
        verts, tris, frames, meta, report = build(band)
        static = pictures(band, verts, tris, frames, meta, gif="--no-gifs" not in flags)
        statics.append((band, static))
        done.append(band["id"])
        unique = len({fr.tobytes() for fr in frames})
        if report["bad"]:
            failed.append(band["id"])
        print(f"{band['id']}: {len(tris) // 2} quads, {N} frames ({unique} different), {'HD' if band['hd'] else 'pixel'}  "
              f"{json.dumps({k: v for k, v in report.items() if k != 'bad'})}  {'OK' if not report['bad'] else 'FIX ' + str(report['bad'])}")
    if "--seed" in flags:
        upsert_seed(done)
    if not args and statics:
        sheet = Image.new("RGB", (1440, (360 + 22) * ((len(statics) + 1) // 2)), BG)
        d = ImageDraw.Draw(sheet)
        for k, (band, static) in enumerate(statics):
            x, y = k % 2 * 720, k // 2 * 382
            sheet.paste(static, (x, y + 22))
            d.text((x + 10, y + 6), f"{band['name']}  ({band['id']})  -  {'HD, smooth' if band['hd'] else 'pixel art'}  -  {N} frames, {N * FRAME_MS / 1000:g} s loop",
                   fill=(230, 232, 240))
        sheet.save(PREVIEW / "contact_sheet.png")
    if failed:
        raise SystemExit("fit check failed: " + ", ".join(failed))


if __name__ == "__main__":
    main()
