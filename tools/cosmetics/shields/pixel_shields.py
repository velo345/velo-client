#!/usr/bin/env python3
"""The five pixel-art shields (2 texels per unit, half-unit row slabs, front and back painted, raised bosses).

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
# Ronin

def ronin():
    s = kit.Shield("ronin", "Ronin", "A tall lacquered war shield: blood-red, a white fan crest in a ring, black rim with gold studs.",
                   11, 18, accent="#b4262c", price=1600)
    w, h = 22, 36
    halves = [8, 9, 10] + [11] * 30 + [10, 9, 8]
    m = mask_from(sym(halves, w), w)
    f = s.front()
    R0, R1, R2, R3 = rgb("6e1430"), rgb("a81e2c"), rgb("cc3430"), rgb("ee6040")
    K0, K1, K2 = rgb("120e18"), rgb("221c2a"), rgb("3a3244")
    W1, W2, W0 = rgb("ece6da"), rgb("ffffff"), rgb("b4a8b4")
    GO, GOL, GOD = rgb("e0aa3c"), rgb("ffe08a"), rgb("96622a")
    put(f, m, R1)
    inner = rim(f, m, K1, K2, K0)
    inner2 = rim(f, inner, K1, K2, K0)
    yy, xx = np.mgrid[0:h, 0:w]
    # lacquer: a lighter panel at the top, a darker foot, a long sheen line down the left
    put(f, inner2 & (yy < 9), R2)
    put(f, inner2 & (yy == 9) & (xx % 2 == 0), R2)
    put(f, inner2 & (yy > 27), R0)
    put(f, inner2 & (yy == 27) & (xx % 2 == 1), R0)
    put(f, inner2 & (xx == 3) & (yy > 3) & (yy < 22), R3)
    put(f, inner2 & (xx == 4) & (yy > 5) & (yy < 12), R3)
    # black bands with a gold line
    for by in (5, 29):
        put(f, inner2 & (yy == by), K1)
        put(f, inner2 & (yy == by + 1), GO)
        put(f, inner2 & (yy == by + 2), K1)
    mon = [
        ".....WWWWWW.....",
        "...WWW....WWW...",
        "..WW........WW..",
        ".WW.WWWWWWWW.WW.",
        ".W.WWWrWWrWWW.W.",
        "WW.WWWrWWrWWW.WW",
        "W..WWWrWWrWWW..W",
        "W...WWrWWrWW...W",
        "W...WWWrrWWW...W",
        "W....WWrrWW....W",
        "WW....WWWW....WW",
        ".W.....WW.....W.",
        ".WW....GG....WW.",
        "..WW...GG...WW..",
        "...WWW....WWW...",
        ".....WWWWWW.....",
    ]
    stamp(f, mon, {"W": W1, "s": W0, "r": R0, "G": GO}, 3, 10)
    # light on the ring's top-left
    for (x, y) in ((8, 10), (9, 10), (6, 11), (7, 11), (5, 12), (4, 13), (4, 14), (3, 15), (9, 13), (10, 13), (7, 14), (8, 14), (4, 13), (5, 13), (6, 13)):
        if tuple(f[y, x, :3]) == W1:
            f[y, x, :3] = W2
    # studs: painted, and the corner / middle ones raised
    studs = [(1.0, 1.5), (9.0, 1.5), (1.0, 15.5), (9.0, 15.5), (0.0, 8.5), (10.0, 8.5)]
    ax, ay = 2 * s.pw, 6
    st = boss_region(s, ax, ay, 1, 1)
    st[:, :, :3] = GO
    st[:, :, 3] = 255
    st[0, 0, :3] = GOL
    st[1, 1, :3] = GOD
    for (ux, uy) in studs:
        boss(s, ux, uy, 1, 1, 0.5, ax, ay)
        px, py = int(ux * 2), int(uy * 2)
        f[py:py + 2, px:px + 2, :3] = GOD
    for y in range(8, 30, 4):
        for x in (1, w - 2):
            if tuple(f[y, x, :3]) in (K1, K2, K0):
                f[y, x, :3] = GO
    paint_back(s, m, rgb("2a1a26"), rgb("1a1018"), rgb("3a2630"), (rgb("221c2a"), rgb("3a3244"), rgb("120e18")),
               rgb("8a2a2c"), rgb("54182a"), rgb("b44a3a"), rgb("e0aa3c"), plank=5, straps=(0.3, 0.6), brace=(0.46, rgb("3a3244"), rgb("120e18")))
    paint_handle(s, rgb("7a2428"), rgb("4a1626"), rgb("a84434"), rgb("221c2a"))
    s.plate().handle()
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


SHIELDS = {"lionheart": lionheart, "blacktide": blacktide, "ronin": ronin, "drakescale": drakescale, "hive": hive}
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
