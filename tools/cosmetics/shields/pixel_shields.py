#!/usr/bin/env python3
"""The seven pixel-art shields (2 texels per unit, half-unit row slabs, front and back painted, raised bosses).

    python3 tools/cosmetics/shields/pixel_shields.py [id ...]      export (all without arguments)
    python3 tools/cosmetics/shields/pixel_shields.py --preview [id ...]   only preview/<id>.png + preview/<id>_tex.png
    python3 tools/cosmetics/shields/pixel_shields.py --compare     preview/pixel_vs_reference.png

Outlines are a (left, right) texel span per row, fields are painted by small rules, emblems are character maps."""
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
import shieldkit as kit  # noqa: E402


# ---------------------------------------------------------------------------------------------------------------
# helpers

def rgb(h):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16))


def mask_from(spans, w):
    m = np.zeros((len(spans), w), bool)
    for y, s in enumerate(spans):
        for a, b in (s if s and isinstance(s[0], tuple) else [s]):
            m[y, a:b] = True
    return m


def sym(halves, w):
    """Half widths per row (texels from the centre line) -> spans."""
    return [(w // 2 - h, w // 2 + h) for h in halves]


def edges(m):
    p = np.pad(m, 1)
    up, dn, lf, rt = p[:-2, 1:-1], p[2:, 1:-1], p[1:-1, :-2], p[1:-1, 2:]
    edge = m & ~(up & dn & lf & rt)
    lit = edge & (~up | ~lf) & ~(~dn | ~rt)
    dark = edge & (~dn | ~rt) & ~(~up | ~lf)
    return edge, lit, dark


def put(img, m, colour):
    img[m, :3] = colour
    img[m, 3] = 255


def rim(img, m, mid, light, dark):
    """Paints the outermost ring of m (lit from the top left) and returns what is inside it."""
    edge, lit, drk = edges(m)
    put(img, edge, mid)
    put(img, lit, light)
    put(img, drk, dark)
    return m & ~edge


def stamp(img, rows, pal, x, y, flip=False):
    for j, row in enumerate(rows):
        if flip:
            row = row[::-1]
        for i, ch in enumerate(row):
            if ch in pal and 0 <= y + j < img.shape[0] and 0 <= x + i < img.shape[1]:
                img[y + j, x + i, :3] = pal[ch]
                img[y + j, x + i, 3] = 255


def auto_shade(rows, mid, light, dark):
    """Gives a one-letter emblem map a rim light (top / left edges) and a shadow (bottom / right edges)."""
    h, w = len(rows), max(len(r) for r in rows)
    g = [list(r.ljust(w, ".")) for r in rows]

    def on(x, y):
        return 0 <= x < w and 0 <= y < h and rows[y].ljust(w, ".")[x] == mid

    for y in range(h):
        for x in range(w):
            if not on(x, y):
                continue
            if not on(x, y - 1) or (not on(x - 1, y) and on(x, y + 1)):
                g[y][x] = light
            elif not on(x, y + 1) or not on(x + 1, y):
                g[y][x] = dark
    return ["".join(r) for r in g]


def paint_back(s, m, wood, seam, lightwood, rim_cols, strap, strap_dark, strap_light, rivet, plank=6, straps=(0.3, 0.62), brace=None):
    """The inside: planks (or plates), the front's rim wrapping round in a darker tone, two leather straps with
    rivets. m = the front's mask; the back is painted as seen from behind (mirrored outline)."""
    b = s.back()
    mb = m[:, ::-1]
    h, w = mb.shape
    put(b, mb, wood)
    inner = rim(b, mb, *rim_cols)
    yy, xx = np.mgrid[0:h, 0:w]
    put(b, inner & (xx % plank == plank // 2), seam)
    put(b, inner & (xx % plank == plank // 2 + 1) & (yy % 7 != 3), lightwood)
    # nail-ish wear marks
    put(b, inner & ((xx * 7 + yy * 13) % 37 == 0) & (xx % plank != plank // 2), seam)
    if brace:
        by = int(h * brace[0])
        put(b, inner & (yy >= by) & (yy < by + 2), brace[1])
        put(b, inner & (yy == by + 2), brace[2])
    for f in straps:
        y0 = int(round(h * f))
        row = inner[y0]
        xs = np.nonzero(row)[0]
        if xs.size == 0:
            continue
        cx = w // 2
        x0, x1 = max(xs.min() + 1, cx - 8), min(xs.max(), cx + 8)
        band = np.zeros_like(inner)
        band[y0:y0 + 3, x0:x1] = True
        band &= inner
        put(b, band, strap)
        put(b, band & (yy == y0), strap_light)
        put(b, band & (yy == y0 + 2), strap_dark)
        for rx in (x0, x1 - 1):
            if inner[y0 + 1, rx]:
                b[y0 + 1, rx, :3] = rivet
    return b


def paint_handle(s, leather, dark, light, cap):
    t = s.tpu
    side = s.region(2 * s.pw, 0, 6, 6)
    end = s.region(2 * s.pw + 6, 0, 2, 6)
    top = s.region(2 * s.pw + 6, 6, 2, 6)
    for reg in (side, end, top):
        h, w = reg.shape[:2]
        yy, xx = np.mgrid[0:h, 0:w]
        reg[..., :3] = leather
        reg[..., 3] = 255
        wrap = (xx + yy) % 4 == 0
        reg[wrap, :3] = dark
        reg[((xx + yy) % 4 == 1), :3] = light
    # side: the grip's two posts joining the plate are darker, the outer bar keeps the wrap
    side[:, 0:2, :3] = cap
    side[0, :, :3] = np.minimum(255, side[0, :, :3].astype(int) + 14)
    side[-1, :, :3] = (side[-1, :, :3].astype(int) * 0.75).astype(np.uint8)
    end[0:2, :, :3] = cap
    end[-2:, :, :3] = cap
    del t


def shimmer(s, g, m, i, n, tint, strength=64):
    """A soft light that wanders diagonally across the whole face (and the back) once per loop: every pixel of the shield
    breathes with the animation, so no part of the design stands still under the moving details. Only where the
    detail layer has not already put light (alpha 0); the band wraps, so the loop closes exactly."""
    h, w = m.shape
    yy, xx = np.mgrid[0:h, 0:w]
    pos = ((xx + 0.7 * yy) / (w + 0.7 * h) - i / n) % 1.0
    d = np.minimum(pos, 1.0 - pos)
    k = np.exp(-(d / 0.11) ** 2) * 0.8 + 0.2 * (0.5 + 0.5 * np.cos(2 * np.pi * (i / n + xx / w * 0.5)))       # the band plus a slow breath
    for region, mask in ((s.front(g), m), (s.back(g), m[:, ::-1])):
        free = mask & (region[:, :, 3] == 0)
        region[free, :3] = np.array(np.clip(np.asarray(tint, float) * 255 if np.max(tint) <= 1 else tint, 0, 255), np.uint8)
        region[free, 3] = (strength * k[free]).astype(np.uint8)


def boss(s, x0, y0, w, h, depth, ax, ay, glow=None):
    """A raised cube on the front: (x0, y0) = its top-left on the front in units (as seen from the front), painted
    at (ax, ay) in the atlas (units): the front w x h, sides taken from its border texels."""
    px = 1.0 / s.tpu
    mx1 = s.pw / 2 - x0
    mx0 = mx1 - w
    my1 = s.ph / 2 - y0
    my0 = my1 - h
    faces = {"north": [ax, ay, ax + w, ay + h],
             "east": [ax, ay, ax + px, ay + h], "west": [ax + w - px, ay, ax + w, ay + h],
             "up": [ax + w, ay, ax, ay + px], "down": [ax + w, ay + h - px, ax, ay + h]}
    return s.box([mx0, my0, -2 - depth], [mx1, my1, -2], faces, glow=glow)


def boss_region(s, ax, ay, w, h, layer=None):
    return s.region(ax, ay, w, h, layer)


# ---------------------------------------------------------------------------------------------------------------
# Lionheart

def lionheart():
    s = kit.Shield("lionheart", "Lionheart", "A royal heater shield: a golden lion rampant on deep blue, bound in gold.",
                   12, 17, accent="#2c4eb2", price=1500)
    w, h = 24, 34
    halves = [11] + [12] * 17 + [12, 12, 11, 11, 10, 10, 9, 8, 8, 7, 6, 5, 4, 3, 2, 1]
    m = mask_from(sym(halves, w), w)
    f = s.front()
    B0, B1, B2, B3 = rgb("1c2470"), rgb("2440a0"), rgb("2f5cc4"), rgb("4a86e0")
    Y, G, D, DD = rgb("ffe27a"), rgb("f0b63c"), rgb("b8742c"), rgb("70402e")
    put(f, m, B1)
    inner = rim(f, m, G, Y, D)
    inner2 = rim(f, inner, D, G, DD)
    yy, xx = np.mgrid[0:h, 0:w]
    # field: lighter towards the top left, a purple shade towards the bottom right, two sheen stripes
    put(f, inner2 & (xx + yy < 16), B2)
    put(f, inner2 & (xx + yy > 38), B0)
    put(f, inner2 & ((xx + yy == 10) | (xx + yy == 11) | (xx + yy == 14)), B3)
    # dither between the tones
    put(f, inner2 & (xx + yy == 16) & (xx % 2 == 0), B2)
    put(f, inner2 & (xx + yy == 38) & (xx % 2 == 0), B0)
    lion = [
        "......GGG.....",
        ".G...GGGGG..G.",
        "GG..GGGGGG.GG.",
        ".GG.GGeGGG.G..",
        "..GGGGGGG..G..",
        "G..GGGGGG.GG..",
        "GGGGGGGGGGG...",
        ".GG.GGGGGG....",
        "....GGGGGG....",
        "..GGGGGGGGG...",
        ".GGG.GGGGGGG..",
        ".G...GGGGGGG..",
        ".....GGG.GGG..",
        "....GGG..GGG..",
        "...GGG...GGG..",
        "..GGG....GGGG.",
        "..G.......GGG.",
        ".........GGG..",
    ]
    lion = auto_shade(lion, "G", "Y", "D")
    stamp(f, lion, {"G": G, "Y": Y, "D": D, "e": B0}, 5, 5)
    # drop shadow of the crest on the field
    paint_back(s, m, rgb("3a2a36"), rgb("261a2a"), rgb("4a3640"), (rgb("8a5a2c"), rgb("b8742c"), rgb("54301f")),
               rgb("7a4a2c"), rgb("4c2a22"), rgb("a06a3a"), rgb("d8c080"))
    paint_handle(s, rgb("6a3e2a"), rgb("4a2822"), rgb("8a5a36"), rgb("54301f"))
    s.plate().handle()
    return s


# ---------------------------------------------------------------------------------------------------------------
# Black Tide

def blacktide():
    s = kit.Shield("blacktide", "Black Tide", "A battered pirate shield of tarred planks and iron, a bone-white skull over crossed cutlasses.",
                   12, 16, accent="#2a2c3a", price=1400)
    w, h = 24, 32
    spans = []
    for y in range(h):
        if y < 22:
            a, b = 0, w
        else:
            k = y - 21
            cut = [1, 1, 2, 3, 4, 5, 6, 8, 10, 12][min(k - 1, 9)]
            a, b = cut, w - cut
        spans.append([(a, b)])
    # battered top: bites out of the edge
    # battered: the top right corner is broken off, a nick in the top edge and one in the side
    spans[0] = [(0, 9), (12, 16)]
    spans[1] = [(0, 10), (11, 18)]
    spans[2] = [(0, 20)]
    spans[3] = [(0, 22)]
    spans[4] = [(0, 23)]
    spans[16] = [(1, 24)]
    spans[17] = [(1, 24)]
    spans = [sp for sp in spans if sp[0][1] > sp[0][0]]
    h = len(spans)
    s.ph = 16
    m = mask_from(spans, w)
    m = np.vstack([m, np.zeros((32 - m.shape[0], w), bool)]) if m.shape[0] < 32 else m
    h = 32
    f = s.front()
    K0, K1, K2, K3 = rgb("15141f"), rgb("23232f"), rgb("32333f"), rgb("464857")
    I0, I1, I2 = rgb("3c3e4c"), rgb("6c7080"), rgb("9aa0aa")
    W0, W1, W2 = rgb("8e8a9c"), rgb("d8d2c4"), rgb("f6f2e2")
    GO = rgb("d8a03a")
    RED = rgb("b0303a")
    put(f, m, K1)
    inner = rim(f, m, I0, I1, K0)
    yy, xx = np.mgrid[0:h, 0:w]
    # tarred planks
    put(f, inner & (xx % 6 == 0), K0)
    put(f, inner & (xx % 6 == 1) & (yy % 5 != 2), K2)
    put(f, inner & ((xx * 5 + yy * 11) % 31 == 0) & (xx % 6 > 1), K0)
    put(f, inner & ((xx * 3 + yy * 7) % 29 == 0) & (xx % 6 > 1), K2)
    # iron bands with rivets
    for by in (5, 24):
        band = inner & (yy >= by) & (yy < by + 3)
        put(f, band, I1)
        put(f, band & (yy == by), I2)
        put(f, band & (yy == by + 2), I0)
        put(f, band & (yy == by + 1) & (xx % 6 == 3), W1)
    # crossed cutlasses (behind the skull): blades from the lower corners up, hilts below
    blade = [(5, 23), (6, 22), (7, 21), (8, 20), (9, 19), (10, 18), (11, 17), (12, 16), (13, 15), (14, 14), (15, 13), (16, 12), (17, 11), (18, 10), (19, 9), (19, 8)]
    for flip in (False, True):
        for i, (x, y) in enumerate(blade):
            for dx, col in ((0, W1), (1, I2)):
                px = x + dx
                if flip:
                    px = w - 1 - px
                if inner[y, px]:
                    f[y, px, :3] = col if i > 1 else GO
            px = (x + 2) if not flip else (w - 1 - (x + 2))
            if i > 1 and inner[y + 1, px] and tuple(f[y + 1, px, :3]) not in (W1, I2):
                f[y + 1, px, :3] = K0
        for (x, y) in ((6, 20), (5, 21), (8, 22), (9, 23), (4, 20), (10, 24)):
            px = x if not flip else w - 1 - x
            if inner[y, px]:
                f[y, px, :3] = GO
    skull = [
        "...wwwwww...",
        "..wWWWWWWw..",
        ".wWWWWWWWWs.",
        ".wWWWWWWWWs.",
        ".wkkWWWWkks.",
        ".wkkkWWkkks.",
        ".wWkkWWkkWs.",
        "..wWWkkWWs..",
        "..wsWWWWss..",
        "...wkWkWs...",
        "...sWsWss...",
    ]
    stamp(f, skull, {"w": W2, "W": W1, "s": W0, "k": K0}, 6, 9)
    f[15, 9, :3] = RED    # a glint in one eye socket
    paint_back(s, m, rgb("1e1c26"), rgb("121018"), rgb("2a2832"), (rgb("32343f"), rgb("4e5260"), rgb("15141f")),
               rgb("5a3a2c"), rgb("38221e"), rgb("7a543a"), rgb("9aa0aa"), brace=(0.47, rgb("4e5260"), rgb("23232f")), straps=(0.26, 0.66))
    paint_handle(s, rgb("4c3028"), rgb("2e1c1c"), rgb("6a4634"), rgb("32343f"))
    s.plate().handle()
    return s


# ---------------------------------------------------------------------------------------------------------------
# Sculk Ward

def sculkward():
    s = kit.Shield("sculkward", "Sculk Ward", "A coffin-shaped shield grown over with sculk: bone ribs around a soul core whose light runs out along the veins.",
                   12, 18, accent="#1cc4c4", price=1800, frame_ms=120)
    w, h = 24, 36
    halves = [6, 7, 8, 9, 10, 11, 12, 12, 12, 12] + [12, 12, 11, 11, 11, 11, 10, 10, 10, 10, 9, 9, 9, 9, 8, 8, 8, 8, 7, 7, 7, 6, 6, 6, 5, 5]
    m = mask_from(sym(halves, w), w)
    f = s.front()
    K0, K1, K2, K3 = rgb("050a14"), rgb("0a1a26"), rgb("102c38"), rgb("1a4650")
    C1, C2, C3 = rgb("0e6e78"), rgb("1cc4c4"), rgb("9cf6e6")
    N0, N1, N2 = rgb("6e6a70"), rgb("c8c2a6"), rgb("f2ecd0")
    put(f, m, K1)
    inner = rim(f, m, K2, K3, K0)
    yy, xx = np.mgrid[0:h, 0:w]
    # sculk: a dark mottled skin with a few faint specks
    put(f, inner & ((xx * 7 + yy * 13) % 11 == 0), K2)
    put(f, inner & ((xx * 5 + yy * 3) % 13 == 0), K0)
    put(f, inner & ((xx * 11 + yy * 17) % 53 == 7), C1)
    put(f, inner & (xx + yy < 9), K2)
    # veins from the core out to the rim (hand-placed)
    veins = [(11, 13), (11, 12), (10, 11), (10, 10), (9, 9), (9, 8), (8, 7), (8, 6), (7, 5), (7, 4), (6, 3),
             (12, 12), (13, 11), (13, 10), (14, 9), (15, 8), (15, 7), (16, 6), (17, 5), (17, 4),
             (9, 15), (8, 15), (7, 16), (6, 16), (5, 17), (4, 17), (3, 18), (2, 18), (4, 16), (3, 15), (2, 14),
             (14, 15), (15, 15), (16, 16), (17, 16), (18, 17), (19, 17), (20, 18), (21, 18), (19, 16), (20, 15), (21, 14),
             (11, 19), (11, 20), (11, 21), (12, 22), (12, 23), (12, 24), (11, 25), (11, 26), (11, 27), (12, 28), (12, 29), (12, 30), (11, 31), (11, 32), (11, 33),
             (10, 22), (9, 23), (8, 24), (7, 25), (6, 26), (13, 24), (14, 25), (15, 26), (16, 27), (17, 27),
             (10, 28), (9, 29), (8, 30), (13, 30), (14, 31)]
    for (x, y) in veins:
        if inner[y, x]:
            f[y, x, :3] = C1
    for (x, y) in ((6, 3), (17, 4), (2, 18), (21, 18), (2, 14), (21, 14), (6, 26), (17, 27), (8, 30), (14, 31), (11, 33)):
        if inner[y, x]:
            f[y, x, :3] = C2
    ribs = [
        "..bb....bb..",
        ".bB.bbbb.Bb.",
        "bB.b....b.Bb",
        "b.b......b.b",
        "..b......b..",
        "............",
        ".bb......bb.",
        "b..b....b..b",
        "...b....b...",
        ".bb......bb.",
        "b..b....b..b",
        "...b....b...",
    ]
    stamp(f, ribs, {"b": N1, "B": N2}, 6, 9)
    for (x, y) in ((17, 11), (17, 12), (15, 13), (17, 16), (14, 17), (17, 19), (14, 20), (16, 15), (16, 18)):
        if tuple(f[y, x, :3]) == N1:
            f[y, x, :3] = N0
    # the soul core: a raised cube, lit
    ax, ay = 2 * s.pw, 6
    core = ["cCCc", "CWWC", "CWWC", "cCCc"]
    cpal = {"c": C1, "C": C2, "W": C3}
    reg = boss_region(s, ax, ay, 2, 2)
    reg[:, :, 3] = 255
    stamp(reg, core, cpal, 0, 0)
    put(f, inner & (xx >= 9) & (xx < 15) & (yy >= 13) & (yy < 19), K0)
    stamp(f, core, cpal, 10, 14)
    boss(s, 5.0, 7.0, 2, 2, 0.6, ax, ay, glow=True)
    # glow: the core beats and its light runs out along the veins (12 frames)
    n = 12
    lit = [(x, y) for (x, y) in veins if inner[y, x]]
    for i in range(n):
        g = s.new_glow_frame()
        gf = s.front(g)
        ph = i / n
        beat = max(0.0, np.cos(2 * np.pi * ph)) ** 2
        gr = boss_region(s, ax, ay, 2, 2, g)
        for j, rowc in enumerate(core):
            for x, ch in enumerate(rowc):
                gr[j, x, :3] = C3 if ch != "c" else C2
                gr[j, x, 3] = int({"c": 60, "C": 110, "W": 150}[ch] + 100 * beat)
        for (x, y) in lit:
            d = np.hypot(x - 11.5, y - 15.5)
            k = max(0.0, np.cos(2 * np.pi * (ph - d / 16.0))) ** 3
            a = int(30 + 200 * k)
            gf[y, x, :3] = C3 if k > 0.6 else C2
            gf[y, x, 3] = a
        shimmer(s, g, inner, i, n, C2, 58)
    paint_back(s, m, rgb("0c1c26"), rgb("050a14"), rgb("123038"), (rgb("102c38"), rgb("1a4650"), rgb("050a14")),
               rgb("4a4a50"), rgb("2a2a34"), rgb("6e6a70"), rgb("1cc4c4"), plank=5, straps=(0.3, 0.56))
    paint_handle(s, rgb("3a3c46"), rgb("1e2030"), rgb("56585e"), rgb("102c38"))
    s.plate().handle()
    return s


# ---------------------------------------------------------------------------------------------------------------
# Toadstool

def toadstool():
    s = kit.Shield("toadstool", "Toadstool", "A whole toadstool to hide behind: red cap with raised white spots on a pale stem.",
                   12, 15, accent="#e04030", price=1300)
    w, h = 24, 30
    halves = [5, 7, 9, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12, 11, 10, 8, 6, 5, 4, 6, 5, 4, 4, 4, 4, 5, 5, 5, 4, 3]
    m = mask_from(sym(halves, w), w)
    f = s.front()
    O0, O1, O2 = rgb("240c1c"), rgb("4a1028"), rgb("7a1a30")
    R0, R1, R2, R3 = rgb("8a1634"), rgb("c0262c"), rgb("e4442e"), rgb("ff8452")
    W0, W1, W2 = rgb("c4b0c0"), rgb("f4ecdc"), rgb("ffffff")
    S0, S1, S2 = rgb("a48a7c"), rgb("e0cca8"), rgb("faf0d2")
    GI, GD = rgb("c89c78"), rgb("8a5e56")
    put(f, m, R1)
    inner = rim(f, m, O1, O2, O0)
    yy, xx = np.mgrid[0:h, 0:w]
    cap = inner & (yy < 16)
    put(f, cap, R1)
    put(f, cap & (xx + yy < 13), R2)
    put(f, cap & (xx + yy == 13) & (yy % 2 == 0), R2)
    put(f, cap & (yy >= 12), R0)
    put(f, cap & (yy == 11) & (xx % 2 == 0), R0)
    put(f, cap & (xx - yy > 12) & (yy > 5), R0)
    # the sheen along the dome
    for (x, y) in ((8, 2), (7, 2), (6, 3), (5, 3), (4, 4), (3, 5), (3, 6), (2, 7), (9, 1), (10, 1)):
        if cap[y, x]:
            f[y, x, :3] = R3
    spots = [(5, 5, ["ww.", "WWW", "WWs", ".ss"]), (13, 2, ["wWW", "WWs"]), (9, 9, ["wW", "Ws"]), (2, 10, ["wW", "Ws"]), (20, 11, ["wW", "ss"]), (14, 12, ["wWW", ".ss"])]
    for (x, y, rows) in spots:
        stamp(f, rows, {"w": W2, "W": W1, "s": W0}, x, y)
    # two big spots raised
    ax, ay = 2 * s.pw, 6
    big = ["wwWW", "wWWW", "WWWs", "WWss"]
    reg = boss_region(s, ax, ay, 2, 2)
    reg[:, :, 3] = 255
    stamp(reg, big, {"w": W2, "W": W1, "s": W0}, 0, 0)
    boss(s, 8.0, 2.5, 2, 2, 0.4, ax, ay)
    stamp(f, big, {"w": W0, "W": W0, "s": W0}, 16, 5)
    small = ["wWW", "WWs", "Wss"]
    reg2 = boss_region(s, ax + 2, ay, 1.5, 1.5)
    reg2[:, :, 3] = 255
    stamp(reg2, small, {"w": W2, "W": W1, "s": W0}, 0, 0)
    boss(s, 5.5, 5.5, 1.5, 1.5, 0.4, ax + 2, ay)
    # gills under the cap
    gills = inner & (yy >= 16) & (yy < 19)
    put(f, gills, GI)
    put(f, gills & (xx % 2 == 0), GD)
    # stem with its skirt
    stem = inner & (yy >= 19)
    put(f, stem, S1)
    put(f, stem & (xx <= 10), S2)
    put(f, stem & (xx >= 14), S0)
    put(f, stem & (yy == 19), S2)
    put(f, stem & (yy == 20), S0)
    put(f, stem & (yy >= 27) & (xx >= 12), S0)
    for (x, y) in ((11, 23), (12, 25), (10, 26), (13, 22)):
        if stem[y, x]:
            f[y, x, :3] = S0
    paint_back(s, m, rgb("b08e74"), rgb("7a5650"), rgb("d0b494"), (rgb("4a1028"), rgb("7a1a30"), rgb("240c1c")),
               rgb("6a4630"), rgb("402820"), rgb("8e6440"), rgb("f4ecdc"), plank=3, straps=(0.2, 0.42))
    bk = s.back()
    stem_b = (m & ~edges(m)[0])[:, ::-1] & (yy >= 19)
    put(bk, stem_b, rgb("b8a488"))
    put(bk, stem_b & (xx >= 13), rgb("8e7868"))
    paint_handle(s, rgb("6a4630"), rgb("402820"), rgb("8e6440"), rgb("4a1028"))
    s.plate().handle(frm=(-1, 0.5, -1), to=(1, 6.5, 5))
    return s


# ---------------------------------------------------------------------------------------------------------------
# Geode

def geode():
    s = kit.Shield("geode", "Geode", "A split geode: grey stone rind, a band of quartz and a heart of amethyst, crowned with crystal points that twinkle.",
                   12, 16, accent="#9a54e0", price=1700, frame_ms=125)
    w, h = 24, 32
    peaks = [(2, 6), (6, 1), (11, 4), (16, 0), (21, 5)]
    owner = [min(range(len(peaks)), key=lambda i: (abs(x - peaks[i][0]), i)) for x in range(w)]
    top = [min(9, peaks[owner[x]][1] + 2 * abs(x - peaks[owner[x]][0])) for x in range(w)]
    halves = [12] * 22 + [11, 11, 10, 10, 9, 8, 7, 6, 4, 2]
    m = np.zeros((h, w), bool)
    for y in range(h):
        for x in range(w):
            m[y, x] = y >= top[x] and (w // 2 - halves[y] <= x < w // 2 + halves[y])
    f = s.front()
    S0, S1, S2 = rgb("2a2636"), rgb("4c485c"), rgb("747088")
    Q0, Q1 = rgb("cfc2ee"), rgb("ffffff")
    P0, P1, P2, P3, P4 = rgb("34186a"), rgb("6430b0"), rgb("9656e2"), rgb("c698ff"), rgb("f2e2ff")
    put(f, m, S1)
    yy, xx = np.mgrid[0:h, 0:w]
    edge, lit, drk = edges(m)
    inner = rim(f, m, S1, S2, S0)
    body = inner & (yy >= 10)
    put(f, body & ((xx * 7 + yy * 5) % 9 == 0), S0)
    in2 = rim(f, body, S1, S2, S0)
    in3 = rim(f, in2, Q0, Q1, Q0)
    in4 = rim(f, in3, P0, P1, P0)
    # the amethyst heart: shards fanning out from the middle
    cx, cy = 11.5, 20.0
    ang = np.arctan2(yy - cy, xx - cx)
    sector = np.floor((ang + np.pi) / (2 * np.pi) * 11).astype(int) % 11
    rad = np.hypot(xx - cx, (yy - cy) * 0.9)
    shades = [P1, P2, P1, P3, P0, P2, P1, P3, P2, P0, P2]
    for k, col in enumerate(shades):
        put(f, in4 & (sector == k), col)
    put(f, in4 & (rad < 2.2), P0)
    put(f, in4 & (rad >= 5.5) & (rad < 6.4) & (sector % 2 == 0), P1)
    # crystal points: lit left face, dark right face, a bright ridge
    spikes = m & (yy < 10)
    for x in range(w):
        px, py = peaks[owner[x]]
        col = P3 if x < px else (P1 if x > px else P4)
        for y in range(top[x], 10):
            if spikes[y, x]:
                f[y, x, :3] = col
                if x < px and y == top[x]:
                    f[y, x, :3] = P4
                if x > px and (y == top[x] or x == w - 1 or owner[min(x + 1, w - 1)] != owner[x]):
                    f[y, x, :3] = P0
                if x < px and (x == 0 or owner[x - 1] != owner[x]) and y > top[x]:
                    f[y, x, :3] = P2
    put(f, spikes & (yy == 9) & ~np.all(f[..., :3] == P4, axis=-1), P0)
    # sparkles
    sparks = [(6, 3), (16, 2), (8, 16), (15, 22), (11, 13), (5, 21), (18, 15), (11, 27)]
    for (x, y) in sparks:
        if m[y, x]:
            f[y, x, :3] = P4
    # a raised crystal in the middle
    ax, ay = 2 * s.pw, 6
    cr = [".lLd", "lLLd", "lLRd", "lLRd", "lRRd", ".RRd", ".Rd.", "..d."]
    cpal = {"l": P4, "L": P3, "R": P2, "d": P1}
    reg = boss_region(s, ax, ay, 2, 4)
    reg[:, :, 3] = 0
    stamp(reg, cr, cpal, 0, 0)
    boss(s, 5.0, 8.0, 2, 4, 0.7, ax, ay, glow=True)
    put(f, in4 & (xx >= 9) & (xx < 15) & (yy >= 15) & (yy < 25), P0)
    # glow: the sparkles twinkle one after the other, the crystal's ridge shimmers (8 frames)
    n = 8
    for i in range(n):
        g = s.new_glow_frame()
        gf = s.front(g)
        for j, (x, y) in enumerate(sparks):
            k = max(0.0, np.cos(2 * np.pi * (i / n - j * 3 / n))) ** 4
            if k > 0.05 and m[y, x]:
                gf[y, x] = (255, 255, 255, int(255 * k))
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    if 0 <= y + dy < h and 0 <= x + dx < w and m[y + dy, x + dx] and k > 0.5:
                        gf[y + dy, x + dx] = (*P4, int(150 * k))
        gr = boss_region(s, ax, ay, 2, 4, g)
        k = 0.5 - 0.5 * np.cos(2 * np.pi * i / n)
        for jy, rowc in enumerate(cr):
            for x, ch in enumerate(rowc):
                if ch in "lL":
                    gr[jy, x] = (*P4, int(40 + 110 * k))
        shimmer(s, g, m, i, n, P3, 60)
    paint_back(s, m, rgb("3a3648"), rgb("242030"), rgb("4c485c"), (rgb("4c485c"), rgb("747088"), rgb("2a2636")),
               rgb("5a3a6a"), rgb("34224a"), rgb("7e56a0"), rgb("c698ff"), plank=8, straps=(0.42, 0.68), brace=(0.56, rgb("747088"), rgb("2a2636")))
    paint_handle(s, rgb("5a3a6a"), rgb("34224a"), rgb("7e56a0"), rgb("4c485c"))
    s.plate().handle(frm=(-1, -5, -1), to=(1, 1, 5))
    return s


# ---------------------------------------------------------------------------------------------------------------
# Drakescale

def drakescale():
    s = kit.Shield("drakescale", "Drakescale", "A horned kite shield of overlapping green scales with a dragon's amber eye that smoulders in the middle.",
                   12, 18, accent="#3c9a4a", price=1800, frame_ms=110)
    w, h = 24, 36
    spans = []
    top = [
        [(0, 2), (22, 24)],
        [(0, 3), (11, 13), (21, 24)],
        [(0, 4), (10, 14), (20, 24)],
        [(0, 6), (9, 15), (18, 24)],
        [(0, 8), (8, 16), (16, 24)],
    ]
    spans += top
    halves = [12] * 11 + [12, 11, 11, 10, 10, 9, 9, 8, 8, 7, 6, 6, 5, 4, 4, 3, 2, 2, 1, 1]
    spans += [[sp] for sp in sym(halves, w)]
    m = mask_from(spans, w)
    f = s.front()
    G0, G1, G2, G3 = rgb("15403e"), rgb("1f6a44"), rgb("3c9a4a"), rgb("86cc5a")
    N0, N1, N2 = rgb("8a7868"), rgb("d8ccaa"), rgb("f8f2d4")
    A0, A1, A2, A3 = rgb("9a3a1e"), rgb("e8861e"), rgb("ffc232"), rgb("fff0a0")
    K = rgb("101820")
    put(f, m, G1)
    inner = rim(f, m, N1, N2, N0)
    yy, xx = np.mgrid[0:h, 0:w]
    # scales: scallops 6 wide, 4 tall, every other row shifted by 3
    row = yy // 4
    sx = (xx + np.where(row % 2 == 0, 0, 3)) % 6
    sy = yy % 4
    put(f, inner, G2)
    put(f, inner & (sy == 0) & (sx >= 1) & (sx <= 4), G3)                 # lit top of each scale
    put(f, inner & (sy == 1) & (sx == 1), G3)
    put(f, inner & (sy == 3) & (sx >= 1) & (sx <= 4), G0)                 # shadow under it
    put(f, inner & ((sx == 0) | (sx == 5)) & (sy >= 1), G1)
    put(f, inner & (sx == 0) & (sy == 3), G0)
    put(f, inner & (sy == 2) & (sx == 4), G1)
    # darker towards the point
    low = inner & (yy > 27)
    for c_from, c_to in ((G3, G2), (G2, G1)):
        sel = low & np.all(f[..., :3] == c_from, axis=-1)
        put(f, sel, c_to)
    # the eye socket on the plate (the raised eye sits over it)
    ex, ey, ew, eh = 3.5, 6.0, 5.0, 3.0
    sock = inner & (xx >= 6) & (xx < 18) & (yy >= 11) & (yy < 19)
    put(f, sock, G0)
    eye = [
        "..nnnnnn..",
        ".naAAAAan.",
        "nAYYkkYYAn",
        "nAYYkkYYAn",
        ".naAkkAan.",
        "..nnnnnn..",
    ]
    ax, ay = 2 * s.pw, 6
    reg = boss_region(s, ax, ay, ew, eh)
    reg[:, :, :3] = G0
    reg[:, :, 3] = 255
    pal = {"n": N0, "a": A0, "A": A1, "Y": A2, "k": K}
    stamp(reg, eye, pal, 0, 0)
    reg[0, 2:8, :3] = N1
    reg[2, 2, :3] = A3
    # glow: the iris smoulders (8 frames, in and out)
    n = 8
    for i in range(n):
        g = s.new_glow_frame()
        gr = boss_region(s, ax, ay, ew, eh, g)
        k = 0.5 - 0.5 * np.cos(2 * np.pi * i / n)
        for j, rowc in enumerate(eye):
            for x, ch in enumerate(rowc):
                if ch in "AY":
                    base = np.array(A3 if ch == "Y" else A2, float)
                    gr[j, x, :3] = base
                    gr[j, x, 3] = int((70 if ch == "A" else 110) + 120 * k)
        shimmer(s, g, m, i, n, A2, 52)
    boss(s, ex, ey, ew, eh, 0.6, ax, ay, glow=True)
    # bone horn tips
    for (x, y) in ((0, 0), (1, 0), (22, 0), (23, 0), (11, 1), (12, 1)):
        f[y, x, :3] = N2
    paint_back(s, m, rgb("1c3034"), rgb("101e24"), rgb("264044"), (rgb("8a7868"), rgb("b4a488"), rgb("54483e")),
               rgb("6a4630"), rgb("402820"), rgb("8e6440"), rgb("d8ccaa"), straps=(0.36, 0.6))
    paint_handle(s, rgb("5c3c2c"), rgb("38241e"), rgb("7e5638"), rgb("54483e"))
    s.plate().handle()
    return s


# ---------------------------------------------------------------------------------------------------------------
# Hive

def hive():
    s = kit.Shield("hive", "Hive", "A honeycomb shield dripping with amber honey, guarded by a fat little bee.",
                   12, 14, accent="#f0a81e", price=1200)
    w, h = 24, 28
    halves = [6, 8, 9, 10, 11, 11, 12, 12, 12, 12, 12, 12, 12, 12, 12, 12, 12, 12, 11, 11, 10, 9, 8, 6]
    spans = [[sp] for sp in sym(halves, w)]
    # honey drips under the edge
    spans.append([(5, 7), (10, 13), (17, 18)])
    spans.append([(5, 7), (11, 13)])
    spans.append([(5, 6), (11, 12)])
    spans.append([(11, 12)])
    m = mask_from(spans, w)
    f = s.front()
    X0, X1, X2 = rgb("3a1e22"), rgb("5c3222"), rgb("84501e")
    H0, H1, H2, H3, H4 = rgb("b4521a"), rgb("e08a1c"), rgb("f8b428"), rgb("ffd84a"), rgb("fff6b0")
    put(f, m, H1)
    body = np.zeros_like(m)
    body[:24] = m[:24]
    inner = rim(f, body, X1, X2, X0)
    yy, xx = np.mgrid[0:h, 0:w]
    # comb: pointy-top hexagons, 6 wide, rows 5 apart, every other row shifted by 3
    put(f, inner, H2)
    for y in range(h):
        for x in range(w):
            if not inner[y, x]:
                continue
            r = (y + 1) // 5
            ly = (y + 1) % 5
            lx = (x + (3 if r % 2 else 0)) % 6
            wall = (ly == 0 and lx in (2, 3)) or (ly == 1 and lx in (1, 4)) or (ly in (2, 3, 4) and lx == 0) \
                or (ly == 4 and lx in (1, 5) and False)
            if ly == 0 and lx in (1, 4):
                wall = True
            if wall:
                f[y, x, :3] = H0
            else:
                cell = (r * 7 + ((x + (3 if r % 2 else 0)) // 6) * 3) % 5
                col = H2 if cell < 3 else (H3 if cell == 3 else H1)
                f[y, x, :3] = col
                if ly == 2 and lx == 2:
                    f[y, x, :3] = H4 if cell == 3 else H3
    # honey running down from the top and off the bottom edge
    for (x, y0, y1) in ((4, 3, 9), (5, 2, 7), (18, 2, 10), (19, 3, 6)):
        for y in range(y0, y1):
            if inner[y, x]:
                f[y, x, :3] = H3
        if inner[y1, x]:
            f[y1, x, :3] = H4
    drip = m & ~body
    put(f, drip, H2)
    de, dl, dd = edges(drip | body)
    put(f, drip & dd, H1)
    put(f, drip & (xx % 6 == 5), H3)
    f[26, 11, :3] = H3
    f[27, 11, :3] = H4 if m[27, 11] else f[27, 11, :3]
    # the bee: a raised body, a raised head, two wings standing off the plate
    ax, ay = 2 * s.pw, 6
    K, KY, KL, WG, WGL = rgb("241a22"), rgb("ffcc30"), rgb("fff0a0"), rgb("d8ecf4"), rgb("ffffff")
    KD = rgb("3a2a30")
    body_px = [
        ".kyyk.",
        "kYyyyk",
        "KKkkkk",
        "yYyyyd",
        "KKkkkk",
        "yyyyyd",
        ".kkkk.",
        "..kk..",
    ]
    reg = boss_region(s, ax, ay, 3, 4)
    reg[:, :, 3] = 0
    stamp(reg, body_px, {"k": K, "K": KD, "y": KY, "Y": KL, "d": rgb("e08a1c")}, 0, 0)
    boss(s, 4.5, 4.5, 3, 4, 1.0, ax, ay)
    head = boss_region(s, ax + 3, ay, 2, 1.5)
    head[:, :, 3] = 0
    stamp(head, [".KK.", "kwkw", "kkkk"], {"k": K, "K": KD, "w": WGL}, 0, 0)
    boss(s, 5.0, 3.0, 2, 1.5, 0.8, ax + 3, ay)
    wing = boss_region(s, ax + 3, ay + 2, 2.5, 2)
    wing[:, :, 3] = 0
    stamp(wing, [".WWW.", "WwwwW", "wwwbb", ".bb.."], {"W": WGL, "w": WG, "b": rgb("9cc0d8")}, 0, 0)
    boss(s, 2.0, 5.0, 2.5, 2, 0.3, ax + 3, ay + 2)
    b = boss(s, 7.5, 5.0, 2.5, 2, 0.3, ax + 3, ay + 2)
    b["faces"]["north"] = [ax + 5.5, ay + 2, ax + 3, ay + 4]
    paint_back(s, m, rgb("4a2a20"), rgb("301a1c"), rgb("5e3a24"), (rgb("5c3222"), rgb("84501e"), rgb("3a1e22")),
               rgb("b4721e"), rgb("7a4218"), rgb("e09a2a"), rgb("ffd84a"), straps=(0.28, 0.58))
    bk = s.back()
    dm = drip[:, ::-1]
    put(bk, dm, H1)
    paint_handle(s, rgb("7a4a22"), rgb("4e2c1c"), rgb("a06a2c"), rgb("5c3222"))
    s.plate(y_top=7.0).handle()
    return s


SHIELDS = {"lionheart": lionheart, "blacktide": blacktide, "drakescale": drakescale, "hive": hive, "sculkward": sculkward, "toadstool": toadstool,
           "geode": geode}
REF = Path("/home/daviseib/Dokumente/VSCode/Fast Client/shields")


def tex_sheet(s):
    t = s.tpu
    both = Image.fromarray(s.base, "RGBA")
    k = 10
    big = both.resize((both.width * k, both.height * k), Image.NEAREST)
    bg = Image.new("RGBA", big.size, (40, 40, 48, 255))
    bg.alpha_composite(big)
    del t
    return bg.convert("RGB")


def held_pair(s, frame=0):
    """Front and back held, laid out like the owner's 720 x 360 statics."""
    img = Image.new("RGB", (720, 360), kit.BG)
    img.paste(kit.render_held(s, 360, 360, 25, frame), (0, 0))
    img.paste(kit.render_held(s, 360, 360, 205, frame), (360, 0))
    return img


def compare(shields):
    refs = sorted(REF.glob("*/*_static.png"))
    cols = 2
    cells = [Image.open(p).convert("RGB") for p in refs] + [held_pair(s) for s in shields]
    rows = (len(cells) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * 720, rows * 360), kit.BG)
    for i, c in enumerate(cells):
        sheet.paste(c, ((i % cols) * 720, (i // cols) * 360))
    out = kit.HERE / "preview" / "pixel_vs_reference.png"
    out.parent.mkdir(exist_ok=True)
    sheet.save(out)
    return out


def main(argv):
    mode = "export"
    if argv and argv[0].startswith("--"):
        mode = argv.pop(0)[2:]
    ids = argv or list(SHIELDS)
    built = [SHIELDS[i]() for i in ids]
    if mode == "compare":
        print(compare(built))
        return
    for s in built:
        (kit.HERE / "preview").mkdir(exist_ok=True)
        if mode == "preview":
            kit.preview(s, gif=False)
            tex_sheet(s).save(kit.HERE / "preview" / f"{s.id}_tex.png")
        else:
            kit.export(s)
            tex_sheet(s).save(kit.HERE / "preview" / f"{s.id}_tex.png")
        print(s.id, "boxes", len(s.boxes), "colours", len({tuple(p) for p in s.base.reshape(-1, 4) if p[3]}), "glow", len(s.glow))


if __name__ == "__main__":
    main(sys.argv[1:])
