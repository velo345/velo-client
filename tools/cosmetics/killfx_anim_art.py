"""The hand-drawn pictures of the pixel kill effects (Pixel Nuke, Hellfire, Man-Eater, ...), 48 x 48 at most.

Same rules as aura_anim_art.py: hard edges, few flat colours, a dark outline where a thing stands alone. `frames()` returns the runs
(K_* constants for KillFxEffects), `KEEP` what a chosen colour leaves alone. aura_mini_art.py packs them behind the auras' pictures.
Run it with an output path for a contact sheet.
"""
import sys

import numpy as np
from PIL import Image, ImageDraw

from aura_anim_art import TAU, blank, dot, fill, noise
from aura_anim_more import grid, poly, rim, rows

S = 48
INK = 0x17131F
WHITE = 0xFFFFFF
yy, xx = np.mgrid[0:S, 0:S] + 0.5


def ball(px, x, y, r, tones):
    """A cloud ball, lit from the upper left in flat steps (dark to bright)."""
    if r <= 0:
        return
    fill(px, np.hypot(xx - x, yy - y) < r, tones[0])
    for k, col in enumerate(tones[1:], 1):
        q = k / len(tones)
        fill(px, np.hypot(xx - x + r * 0.42 * q, yy - y + r * 0.5 * q) < r * (1 - 0.72 * q), col)


def box(px, x, y, w, h, col):
    x, y = int(round(x)), int(round(y))
    px[max(0, y):max(0, y + h), max(0, x):max(0, x + w)] = ((col >> 16) & 255, (col >> 8) & 255, col & 255, 255)


def stroke(px, pts, width, col):
    im = Image.new("1", (S, S))
    d = ImageDraw.Draw(im)
    d.line([(round(x), round(y)) for x, y in pts], fill=1, width=width, joint="curve")
    fill(px, np.array(im), col)


# ---- Pixel Nuke

FIRE = (0xB8261A, 0xF0621A, 0xFFB52E, 0xFFF3B0)
SMOKE = (0x3A333E, 0x5D545F, 0x8A7F88, 0xB9AFB4)


def bomb():
    px = blank(24, 48)
    y, x = np.mgrid[0:48, 0:24] + 0.5
    body = np.hypot((x - 12) / 7, (y - 30) / 13) < 1
    fill(px, body, 0x3E4350)
    fill(px, body & (x < 11), 0x5A6172)
    fill(px, body & (x > 6.5) & (x < 9) & (y > 21) & (y < 33), 0x98A2B8)
    fill(px, body & (y > 24) & (y < 28), 0xFFC22E)
    fill(px, body & (y > 24) & (y < 28) & ((x + y).astype(int) % 5 < 2), INK)
    poly(px, [(4, 8), (9, 13), (9, 20), (4, 17)], 0xE23A2A)
    poly(px, [(19, 8), (14, 13), (14, 20), (19, 17)], 0xA82018)
    box(px, 10, 8, 4, 11, 0xF0584A)
    return rim(px, INK)


def nuke(f):
    """Grows from a fire ball to a mushroom, cools to smoke, then breaks up into shrinking balls."""
    px = blank(S, S)
    g = min(1, (f + 1) / 6)
    old = max(0, f - 8) / 3
    heat = np.clip(1.25 - f * 0.12, 0, 1)
    rise = 1 - (1 - g) ** 2
    cy = 42 - 27 * rise - f * 0.25
    size = 0.4 + 0.6 * rise
    left = 1 - 0.75 * old
    rng = np.random.default_rng(6)

    def tones(q):
        # cooler outside; q: how hot this ball is
        h = heat + q
        return FIRE if h > 0.95 else (SMOKE[0], FIRE[0], FIRE[1], FIRE[2]) if h > 0.62 else (SMOKE[0], SMOKE[1], FIRE[0], FIRE[1]) if h > 0.42 else SMOKE
    # the skirt of dust along the ground
    if f > 1:
        for k in range(7):
            side = (k - 3) / 3
            reach = 20 * min(1, (f - 1) / 4)
            ball(px, 24 + side * reach, 45 - 1.5 * (1 - abs(side)), (4.6 - 1.4 * abs(side)) * left, SMOKE if f > 4 else tones(-0.2))
    # the stem, boiling upwards
    if f > 0:
        for k in range(7):
            q = k / 6
            y = 45 + (cy + 4 - 45) * q
            w = 3.4 + 2.2 * abs(q - 0.45) * 2
            ball(px, 24 + 1.6 * np.sin(k * 2.4 - f * 0.9), y, w * (0.6 + 0.4 * g) * left, tones(0.18 - 0.1 * q))
    # the ring under the cap, then the cap
    for k in (0, 4, 1, 3, 2):
        side = (k - 2) / 2
        ball(px, 24 + side * 14 * size, cy + 4.5 * size - 1.5 * abs(side), 5.2 * size * left, tones(-0.12))
    for k, (dx, dy, r) in enumerate(((-11, -1, 6.5), (11, -1, 6.5), (-6.5, -6, 7.5), (6.5, -6, 7.5), (0, -8, 8), (0, -1, 8.5), (-4, 0, 5), (6, 1, 5))):
        w = rng.uniform(-0.6, 0.6, 2) * f * 0.5
        ball(px, 24 + dx * size * (1 + 0.15 * old) + w[0], cy + dy * size + w[1], r * size * left, tones(0.1 if k > 4 else 0))
    return rim(px, INK if f > 2 else 0x7A1410)


# ---- Hellfire

HELL = (0x9E1420, 0xE8401C, 0xFF9A22, 0xFFE872)


def pillar(f):
    """0-2 shooting up, 3-6 roaring (a loop), 7-9 burning out from below."""
    px = blank(24, 48)
    y, x = np.mgrid[0:48, 0:24] + 0.5
    v = 1 - y / 48
    t = f / 4
    top = (0.4, 0.78, 1.0)[f] if f < 3 else 0.99
    low = (0.22, 0.5, 0.74)[f - 7] if f > 6 else -0.1
    wide = 7.6 + 2.6 * np.clip(0.14 - v, 0, 1) / 0.14 + 0.9 * np.sin(TAU * (v * 1.5 - t))
    wide *= np.sqrt(np.clip((top - v) * 5, 0, 1)) * np.clip((v - low) * 6, 0, 1)
    lick = noise(x * 0.3 + 3, (v * 5 + 100 - t * 8) % 8, 16, 8, 13)
    fine = noise(x * 0.55, (v * 9 + 100 - t * 16) % 16, 16, 16, 31)
    core = 1 - np.abs(x - 12 - 1.4 * np.sin(TAU * (v - t))) / np.maximum(wide, 0.01)
    h = core + (lick - 0.5) * 0.9 + (fine - 0.5) * 0.35
    on = wide > 0.6
    for q, col in zip((0.02, 0.24, 0.5, 0.8), HELL):
        fill(px, on & (h > q), col)
    return px


SKULL = [
    ".......OOOOOOOOOO.......", ".....OOWWWWWWWWWWOO.....", "....OWWWWWWWWWWWWWBO....", "...OWWWWWWWWWWWWWWBBO...",
    "..OWWWWWWWWWWWWWWWWBBO..", "..OWWWWWWWWWWWWWWWWBBO..", "..OWWWWWWWWWWWWWWWWBBO..", "..OWWOOOOWWWWWOOOOWBBO..",
    "..OWOOOOOOWWWOOOOOOBBO..", "..OWOOFFOOWWWOOFFOOBBO..", "..OWOFGGFOWWWOFGGFOBBO..", "..OWOOFFOOWOWOOFFOOBBO..",
    "...OWOOOOWOOOWOOOOBBO...", "...OBWWWWWOOOWWWWBBBO...", "....OBWWWWWWWWWWBBBO....", ".....OBWOWWOWWOWBBO.....",
    ".....OWWOWWOWWOWWBO.....", ".....OBBOBBOBBOBBBO.....", "......OOOOOOOOOOOO......"]
JAW = [".....OOOOOOOOOOOOOO.....", ".....OWWOWWOWWOWWBO.....", ".....OBWWWWWWWWWBBO.....", "......OBBBBBBBBBBO......", ".......OOOOOOOOOO......."]


def skull(f):
    """The jaw drops, frame by frame, fire behind the teeth."""
    px = blank(24, 32)
    pal = {"O": INK, "W": 0xF6EFDC, "B": 0xBFAF9C, "F": 0xFF7A1C, "G": 0xFFE872}
    drop = (0, 3, 7)[f]
    if drop:
        box(px, 7, 17, 10, drop + 2, 0xB8261A)
        box(px, 8, 18, 8, drop, 0xFF7A1C)
        box(px, 10, 19, 4, max(1, drop - 2), 0xFFE872)
        box(px, 5, 17, 2, drop + 2, INK)
        box(px, 17, 17, 2, drop + 2, INK)
    j = rows(JAW, pal)
    jaw = blank(24, 32)
    jaw[18 + drop:23 + drop] = j
    px[jaw[..., 3] > 0] = jaw[jaw[..., 3] > 0]
    head = blank(24, 32)
    head[0:19] = rows(SKULL, pal)
    px[head[..., 3] > 0] = head[head[..., 3] > 0]
    return px


# ---- Man-Eater

LEAF = (0x1D5A24, 0x36962E, 0x78D040)


def chomp(f):
    """0-1 sprouting, 2-4 opening, 5 snapping, 6-8 chewing, 9 a burp."""
    px = blank(S, S)
    grow = (0.3, 0.7, 1, 1, 1, 1, 1, 1, 1, 1)[f]
    gape = (4, 6, 22, 48, 66, 20, 5, 9, 5, 16)[f]
    fat = (0, 0, 0, 0, 0, 0.1, 0.34, 0.22, 0.34, 0.05)[f]
    lean = (0, 0, 0, 0, 0, 0, -1.5, 1.5, -1, 0)[f]
    hx, hy = 24 + lean, 47 - 14 * grow
    # leaves at the foot, then the stem
    for side in (-1, 1):
        for reach, high in ((17, 7), (12, 13)):
            r, h = reach * grow, high * grow
            poly(px, [(24, 48), (24 + side * r * 0.5, 47 - h), (24 + side * r, 46 - h * 0.7), (24 + side * r * 0.75, 47)], LEAF[1] if side < 0 else LEAF[0])
            stroke(px, [(24 + side * 2, 47), (24 + side * r * 0.85, 46 - h * 0.6)], 1, LEAF[2] if side < 0 else LEAF[1])
    stroke(px, [(24, 48), (24 - 3 * grow, 48 - 6 * grow), (hx, hy)], 5, LEAF[0])
    stroke(px, [(23, 48), (23 - 3 * grow, 48 - 6 * grow), (hx - 1, hy)], 2, LEAF[2])
    rim(px, INK)
    # two lobes on a hinge
    long = 24 * grow
    for side in (1, -1):
        a = np.radians(gape) * side
        ux, uy = np.sin(a), -np.cos(a)            # along the lobe
        ox, oy = np.cos(a) * side, np.sin(a) * side   # out of the mouth
        u = ((xx - hx) * ux + (yy - hy) * uy) / long
        w = ((xx - hx) * ox + (yy - hy) * oy) / long
        bulge = (0.46 + fat) * np.sqrt(np.clip(1 - ((u - 0.48) / 0.52) ** 2, 0, 1))
        on = (u > -0.04) & (u < 1) & (w > -0.03) & (w < bulge)
        lobe = blank(S, S)
        fill(lobe, on, LEAF[1])
        fill(lobe, on & (w > bulge * 0.62), LEAF[0] if side > 0 else LEAF[2])
        for su, sw, sr in ((0.36, 0.3, 0.07), (0.62, 0.33, 0.09), (0.82, 0.24, 0.05)):
            fill(lobe, on & (np.hypot(u - su, w - sw - fat * 0.6) < sr), LEAF[2] if side > 0 else LEAF[0])
        if gape > 12:
            fill(lobe, on & (w < 0.17), 0xFF5C8A)
            fill(lobe, on & (w < 0.07), 0xC42A5C)
        else:
            fill(lobe, on & (w < 0.06), 0xC42A5C)
        rim(lobe, INK)
        # teeth along the edge
        for k in range(5):
            q = 0.3 + k * 0.16
            bx, by = hx + ux * q * long, hy + uy * q * long
            tip = 0.17 * long
            half = 0.055 * long
            pts = [(bx - ux * half, by - uy * half), (bx + ux * half, by + uy * half), (bx - ox * tip, by - oy * tip)]
            poly(lobe, pts, 0xFFF8E4)
        on = lobe[..., 3] > 0
        px[on] = lobe[on]
    return px


# ---- Tidal Wave

SEA = (0x103C8E, 0x1C6CD0, 0x34A4F0, 0x8FE0FF)


def surf(f):
    """0-3 swelling, 4-6 curling over, 7-9 crashed: foam shooting up and falling."""
    px = blank(S, S)
    rng = np.random.default_rng(12)
    foam = (0xA8DCF8, 0xE4F6FF, WHITE)
    if f < 7:
        g = (0.3, 0.55, 0.78, 0.95, 1, 1, 0.9)[f]
        curl = (0, 0.05, 0.25, 0.5, 0.75, 1, 1.25)[f]
        big = 18.5 * g
        cx, cy = 16 + f * 0.4, 48 - big * 1.05
        # the hollow in front, seen from the side
        hx, hy, hr = cx + big * 0.42, cy + big * 0.18, big * 0.78
        back = yy > cy - big + np.clip((cx - xx) / 20, 0, 9) ** 1.5 * big * 1.5
        disc = np.hypot(xx - cx, yy - cy) < big
        hollow = np.hypot(xx - hx, yy - hy) < hr
        body = (disc | (back & (xx <= cx)) | (yy > 48 - 5 * g) & (xx < cx + big * 1.25)) & ~(hollow & (yy < 48 - 4 * g))
        # how far the lip has come over: angle from straight up, clockwise
        ang = np.arctan2(xx - hx, -(yy - hy))
        body &= ~((ang > 0.2 + curl * 1.3) & (yy < 48 - 5 * g) & (xx > hx - 1))
        d = np.hypot(xx - hx, yy - hy) - hr
        streak = noise((ang / TAU + 0.5) * 16 - f * 0.7, d * 0.42 + 3, 16, 16, 9)
        light = np.clip(0.75 - d / (big * 1.5), 0, 1) + (streak - 0.5) * 0.85
        for q, col in zip((-9, 0.25, 0.52, 0.86), SEA):
            fill(px, body & (light > q), col)
        rim(px, 0x0A2258)
        # foam along the crest down to the lip
        end = 0.2 + curl * 1.3
        n = 8
        for k in range(n):
            a = -0.75 + (end + 0.75) * k / (n - 1)
            rr = hr + big * 0.2
            ball(px, hx + rr * np.sin(a) + rng.uniform(-1, 1), hy - rr * np.cos(a) + rng.uniform(-1, 1), (1.5 + 2.3 * k / n + curl * 0.9) * (0.5 + 0.5 * g), foam)
        for k in range(6):
            ball(px, 3 + k * 8 + rng.uniform(-1, 1), 47, 2.2 * g + rng.uniform(0, 1), foam)
        if curl > 0.6:
            for k in range(7):
                a = end + rng.uniform(-0.1, 0.5)
                rr = hr + rng.uniform(-2, 7)
                box(px, hx + rr * np.sin(a), hy - rr * np.cos(a), 1 + k % 2, 1 + k % 2, foam[1])
    else:
        k = f - 7
        up = (28, 34, 16)[k]
        width = (11, 17, 21)[k]
        top = 48 - up * np.clip(1 - np.abs(xx - 24) / width, 0, 1) ** 0.8 * (0.5 + 0.9 * noise(xx * 0.33, yy * 0, 16, 2, 40 + k))
        on = (yy > top) & (np.abs(xx - 24) < width)
        v = (yy - top) / np.maximum(48 - top, 1)
        for q, col in zip((-1, 0.12, 0.34, 0.62), (WHITE, SEA[3], SEA[2], SEA[1])):
            fill(px, on & (v + 0.3 * (noise(xx * 0.5, yy * 0.2, 24, 16, 7) - 0.5) > q), col)
        for i in range(9):
            ball(px, 24 + (i - 4) / 4 * width, 46.5, 3.4 - 0.4 * k + rng.uniform(-0.6, 0.6), foam)
        for i in range(16):
            a = rng.uniform(-1.1, 1.1)
            rr = up * rng.uniform(0.7, 1.15)
            s = 1 + i % 3
            box(px, 24 + np.sin(a) * rr * 0.9, 46 - np.cos(a) * rr + k * 3, s, s, (foam[1], SEA[3], SEA[2])[i % 3])
    return px


# ---- Blade Combo

def cut(f):
    """A sweep from the upper left over to the lower right: out, whole, thinning, torn."""
    px = blank(S, S)
    a = np.arctan2(yy - 30, xx - 20) / np.pi        # -1 .. 1, 0 to the right
    r = np.hypot(xx - 20, (yy - 30))
    q = np.clip((a + 0.98) / 1.25, 0, 1)            # 0 at the tail, 1 at the tip
    mid = 22
    head, tail, thick = ((0.55, 0, 6.5), (1, 0.05, 8), (1, 0.3, 5.5), (1, 0.5, 3.6), (1, 0.72, 2.2))[f]
    along = np.clip((q - tail) / max(head - tail, 0.01), 0, 1)
    wide = thick * np.clip(np.sin(np.pi * along ** 1.6), 0, 1) ** 0.8
    d = mid - r
    on = (a > -0.98) & (a < 0.27) & (q > tail) & (q < head) & (d > -wide * 0.35) & (d < wide)
    if f > 2:
        on &= noise(q * 14, r * 0.3, 16, 16, 21) > (0.36 if f == 3 else 0.46)
    fill(px, on, 0xC81E50)
    fill(px, on & (d < wide * 0.62), 0xFF5C8A)
    fill(px, on & (d < wide * 0.34), WHITE)
    return px


def clash(f):
    """The hit: a four-pointed star bursting, its points flying off."""
    px = blank(S, S)
    x, y = grid(S, S)
    size, hole = ((13, 0), (23, 0), (23, 7), (23, 15))[f]
    for turn, scale, slim in ((0.0, 1.0, 0.16), (np.pi / 4, 0.62, 0.2)):
        c, s = np.cos(turn + 0.2), np.sin(turn + 0.2)
        u, v = np.abs(x * c - y * s), np.abs(x * s + y * c)
        far, near = np.maximum(u, v), np.minimum(u, v)
        L = size * scale
        for grow, col in ((1.0, 0xC81E50), (0.72, 0xFF5C8A), (0.42, WHITE)):
            fill(px, (far > hole) & (near < (L * (0.7 + 0.3 * grow) - far) * slim * grow * (1 if f < 2 else 0.6) + 0.2) & (far < L * (0.75 + 0.25 * grow)), col)
    return px


# ---- Bonk

def hammer(f):
    """A mallet as tall as you, swung down to the right hand side; the head lands in the middle of the picture's floor."""
    px = blank(S, S)
    a = np.radians((18, 8, 36, 64, 90)[f])      # 0: straight up, 90: lying to the left, its head at the end
    ux, uy = -np.sin(a), -np.cos(a)
    px0, py0 = (35, 35)
    at = lambda along, across: (px0 + ux * along - uy * across, py0 + uy * along + ux * across)
    slab = lambda a0, a1, c0, c1, col: poly(px, [at(a0, c0), at(a1, c0), at(a1, c1), at(a0, c1)], col)
    slab(-4, 24, -2, 2, 0x7A4A26)
    slab(-4, 24, -2, 0, 0xA86C3A)
    slab(-4, 1, -2, 2, 0x3A2A3A)
    slab(20, 33, -12, 12, 0xD23A3A)
    slab(20, 24, -12, 12, 0x9A2030)
    slab(29, 33, -12, 12, 0xF47A62)
    for lo, hi in ((-13, -9), (9, 13)):
        slab(19, 34, lo, hi, 0xFFC93A)
        slab(19, 23, lo, hi, 0xC98A1E)
    rim(px, INK)
    return px


def dust(f):
    """Two puffs racing apart along the ground."""
    px = blank(S, 24)
    full = blank(S, S)
    reach = (5, 11, 16, 19, 21)[f]
    r = (4.5, 5.5, 4.6, 3.2, 1.8)[f]
    for side in (-1, 1):
        for k, (dx, dy, q) in enumerate(((-6, 1.5, 0.6), (-3, 0, 0.8), (0, -1.5, 1))):
            ball(full, 24 + side * (reach + dx * (f + 1) / 3), 47 - r * 0.7 + dy - f * 0.8, r * q, (0x8C7A68, 0xC4B29A, 0xEFE4D0))
    rim(full, 0x4A3E38)
    px[:] = full[24:]
    return px


GLYPHS = {
    "B": ("####.", "##.##", "####.", "##.##", "##.##", "####."), "O": (".###.", "##.##", "##.##", "##.##", "##.##", ".###."),
    "N": ("##..#", "###.#", "#####", "##.##", "##..#", "##..#"), "K": ("##.##", "##.#.", "###..", "###..", "##.#.", "##.##"),
    "!": ("##", "##", "##", "##", "..", "##"), "+": (".....", "..#..", "..#..", "#####", "..#..", "..#.."),
    "J": ("..###", "...##", "...##", "##.##", "##.##", ".###."), "A": (".###.", "##.##", "##.##", "#####", "##.##", "##.##"),
    "C": (".####", "##...", "##...", "##...", "##...", ".####"), "P": ("####.", "##.##", "##.##", "####.", "##...", "##..."),
    "T": ("######", "..##..", "..##..", "..##..", "..##..", "..##.."),
    "1": (".##..", "###..", ".##..", ".##..", ".##..", "####."), "0": (".###.", "##.##", "##.##", "##.##", "##.##", ".###."),
}


def word(text, light, mid, dark, big=1, tilt=0):
    """Block letters: bright at the top, darker below, a thick dark edge."""
    px = blank(S, 24)
    w = sum(len(GLYPHS[ch][0]) + 1 for ch in text) - 1
    x = (S - w * big) // 2
    y0 = (24 - 6 * big) // 2
    for i, ch in enumerate(text):
        hop = round(tilt * ((i % 2) * 2 - 1))
        for r, row in enumerate(GLYPHS[ch]):
            for k, on in enumerate(row):
                if on == "#":
                    box(px, x + k * big, y0 + hop + r * big, big, big, (light, light, mid, mid, dark, dark)[r])
        x += (len(GLYPHS[ch][0]) + 1) * big
    low = blank(S, 24)
    low[1:] = px[:-1]
    under = (low[..., 3] > 0) & (px[..., 3] == 0)
    fill(px, under, INK)
    return rim(px, INK)


def star():
    return rim(rows([".....A.....", ".....A.....", "....AAB....", "....AAB....", ".AAAAWAABB.", "..AAAAABB..", "...AAABB...", "...AAABB...", "..AAB.ABB..",
                     "..A.....B..", "..........."], {"A": 0xFFE23A, "B": 0xF09A1C, "W": WHITE}), INK)


# ---- Zapped

def strike(f):
    """The bolt coming down: whole and fat, thinner, only scraps."""
    px = blank(24, 48)
    ways = ([(15, 0), (8, 11), (14, 14), (7, 26), (14, 29), (11, 48)], [(9, 0), (15, 9), (8, 15), (16, 27), (9, 32), (12, 48)], [(15, 0), (8, 11), (14, 14), (7, 26), (14, 29), (11, 48)])
    im = lambda w: (lambda i: (ImageDraw.Draw(i).line(ways[f], fill=1, width=w), np.array(i))[1])(Image.new("1", (24, 48)))
    for w, col in (((8, 0x3450E0), (6, 0x68B4FF), (3, WHITE)), ((6, 0x3450E0), (4, 0x68B4FF), (2, WHITE)), ((3, 0x68B4FF), (1, WHITE)))[f]:
        fill(px, im(w), col)
    if f == 2:
        y, x = np.mgrid[0:48, 0:24]
        px[(noise(x * 0.2, y * 0.22, 16, 16, 5) < 0.5)] = 0
    return px


# ---- High Score

def boom(f):
    """An arcade explosion: a flash, a ball, a ring, sparks."""
    px = blank(S, S)
    x, y = grid(S, S)
    d = np.hypot(x, y)
    a = np.arctan2(y, x)
    ragged = 1 + 0.16 * np.sign(np.sin(a * 6 + 0.6)) + 0.1 * np.sin(a * 11 + f)
    r = (7, 14, 19, 22, 23.5, 24, 24, 24)[f]
    hole = (0, 0, 0, 7, 13, 17.5, 20.5, 22.5)[f]
    v = d / ragged
    if f < 6:
        on = (v < r * 0.88) & (d >= hole * (1 + 0.12 * np.sin(a * 7 + 2)))
        if f > 3:
            on &= np.sin(a * (8 if f == 4 else 6) + f) > (-0.35 if f == 4 else 0.35)
        for q, col in zip((1, 0.8, 0.58, 0.34), (0xC8281E, 0xFF7A1C, 0xFFD23A, WHITE)):
            edge = hole + (r * 0.88 - hole) * q
            fill(px, on & (v < edge), col)
    for k in range(12 if f > 1 else 0):
        an = k * TAU / 12 + 0.2 * (k % 3)
        far = (0, 0, 17, 20, 21, 22, 22.5, 23)[f] * (0.75 + 0.25 * (k * 5 % 4) / 3)
        s = max(1, 3 - (f - 2) // 2 - k % 2)
        if f < 7 or k % 2:
            box(px, 24 + np.cos(an) * far - s / 2, 24 + np.sin(an) * far - s / 2, s, s, (0xFFD23A, 0xFF7A1C, WHITE)[k % 3])
    return px


# ---- Ascended

def angel(f):
    """The soul going up: a little ghost, eyes shut, pleased with itself, feather wings beating, a halo."""
    px = blank(S, S)
    lift = (-0.95, -0.35, 0.35, -0.15)[f]
    for side in (-1, 1):
        for k in range(5):
            a = lift + k * 0.27
            n = 19 - k * 2.4
            for q in np.arange(5, n, 0.5):
                x, y = 24 + side * np.cos(a) * q, 26 + np.sin(a) * q + (q / 19) ** 2 * 3
                box(px, x - 1, y - 1, 3, 3, WHITE if k < 3 else 0xC9D6F2)
            box(px, 24 + side * np.cos(a) * n - 1, 26 + np.sin(a) * n + (n / 19) ** 2 * 3, 2, 2, 0xC9D6F2)
    rim(px, 0x5A6A9C)
    body = (np.hypot((xx - 24) / 8, (yy - 24) / 8.5) < 1) | (np.abs(xx - 24) < 8) & (yy > 24) & (yy < 38 + 2.2 * np.sin((xx - 16) / 16 * TAU * 1.5 + f * np.pi / 2))
    own = blank(S, S)
    fill(own, body, 0xF4F6FF)
    fill(own, body & (xx > 28.5), 0xC9CFF0)
    fill(own, body & (yy > 35), 0xC9CFF0)
    rim(own, INK)
    on = own[..., 3] > 0
    px[on] = own[on]
    for x in (19, 25):
        box(px, x + 1, 22, 2, 1, INK)
        dot(px, x, 23, INK)
        dot(px, x + 3, 23, INK)
    for x in (18, 27):
        box(px, x, 25, 2, 1, 0xFF9FB4)
    box(px, 22, 26, 3, 1, INK)
    dot(px, 21, 25, INK)
    dot(px, 25, 25, INK)
    ring = np.hypot((xx - 24) / 8, (yy - 11) / 2.8)
    y0 = (0, 0, 1, 1)[f]
    halo = blank(S, S)
    fill(halo, ring < 1.35, 0x9A5A10)
    halo[ring < 0.55] = 0
    fill(halo, (ring < 1) & (ring > 0.55), 0xFFD23A)
    fill(halo, (ring < 1) & (ring > 0.55) & (yy < 11) & (xx < 26), 0xFFF3A0)
    halo = np.roll(halo, y0, 0)
    on = halo[..., 3] > 0
    px[on] = halo[on]
    return px


def ray(f):
    """Light falling from above, in bars; the edges step."""
    px = blank(24, 48)
    y, x = np.mgrid[0:48, 0:24]
    d = np.abs(x - 11.5)
    odd = (x + y + f) % 2 == 0
    fill(px, (d < 10.5) & odd & ((y + f * 6) % 12 < 9), 0xFFD23A)
    fill(px, (d < 8) & (odd | (d < 6.5)), 0xFFE680)
    fill(px, (d < 4), 0xFFF6CC)
    return px


def glint(f):
    px = blank(16, 16)
    n = (2, 5, 7, 4)[f]
    for k in range(-n, n + 1):
        col = WHITE if abs(k) < n * 0.6 else 0xFFE680
        dot(px, 8 + k, 8, col)
        dot(px, 8, 8 + k, col)
    if 0 < f < 3:
        box(px, 7, 7, 3, 3, WHITE)
    return px


# ---- Samurai

def katana():
    """The sword lying across the picture, grip at the lower left, its edge to the lower right."""
    px = blank(S, S)
    bend = lambda q: (5 + 38 * q + 2.6 * np.sin(np.pi * q), 43 - 38 * q + 2.6 * np.sin(np.pi * q))
    run = lambda a, b, off, width, col: stroke(px, [(bend(q)[0] + off, bend(q)[1] + off) for q in np.linspace(a, b, 14)], width, col)
    run(0.28, 0.99, 0, 4, 0x8E9CB8)
    run(0.28, 1.0, -0.6, 3, 0xD6DEEE)
    run(0.28, 0.97, 1, 1, WHITE)
    run(0.0, 0.25, 0, 4, 0x2A2438)
    for k in range(4):
        x, y = bend(0.03 + 0.06 * k)
        box(px, x - 1, y - 1, 2, 2, 0xD23A5A)
    x, y = bend(0.265)
    stroke(px, [(x - 4, y - 4), (x + 4, y + 4)], 3, 0xF0B02E)
    stroke(px, [(x - 4, y - 4), (x + 1, y + 1)], 1, 0xFFE68A)
    return rim(px, INK)


def slash(f):
    """One straight cut: racing out, whole, thin, torn."""
    px = blank(S, S)
    lo, hi, wide = ((0, 0.62, 3.6), (0, 1, 5), (0.1, 1, 3.4), (0.25, 1, 2.4))[f]
    q = np.clip((xx / S - lo) / (hi - lo), 0, 1)
    w = wide * np.sin(np.pi * q ** 1.5) ** 0.7
    on = (np.abs(yy - 24) < w) & (xx / S > lo) & (xx / S < hi)
    if f == 3:
        on &= noise(xx * 0.3, yy * 0, 16, 2, 8) > 0.35
    fill(px, on, 0xE0407A)
    fill(px, on & (np.abs(yy - 24) < w * 0.72), 0xFF9CC4)
    fill(px, on & (np.abs(yy - 24) < w * 0.45), WHITE)
    return px


PETALS = [
    ("..BB....BB..", ".BAAB..BAAB.", ".BAAABBAAAB.", "BAAAAAAAAAAC", "BAAAAAAAAAAC", "BAAAAAAAAAAC", ".BAAAAAAAAC.", ".BAAAAAAAAC.", "..CAAAAAAC..", "...CDAADC...", "....CDDC....", ".....CC....."),
    ("............", "............", "........BB..", "...BBBBBAAB.", ".BBAAAAAABC.", "BAAAAAAAAC..", "CDAAAAAAAAB.", ".CCDDAAAAAC.", "...CCCCCCC..", "............", "............", "............"),
    ("....BB......", "...BAAB.BB..", "...BAAABAAB.", "...BAAAAAAC.", "..BAAAAAAAC.", "..BAAAAAAC..", "..BAAAAAAC..", "..BAAAAAC...", "..CAAAAC....", "..CDAAC.....", "..CDCC......", "..CC........")]


def petal(f):
    return rows(PETALS[f], {"A": 0xFFB7D5, "B": 0xFFE0EE, "C": 0xE86A9E, "D": 0xF58AB8})


# ---- Lucky Sevens

SLOT_GOLD = (0xB06A14, 0xFFC22E, 0xFFEE9A)


def slot(f):
    """The machine: 0 lever up, 1 lever down, 2 as 0 with the other lamps lit. The three reels (12 x 12 each) come on top at (3, 17)."""
    px = blank(S, S)
    # lever
    box(px, 41, 28, 4, 5, 0x5A6172)
    if f == 1:
        box(px, 44, 30, 2, 10, 0xB9C2DA)
        box(px, 42, 38, 5, 5, 0xE8303A)
        box(px, 43, 39, 2, 2, 0xFF9A9A)
    else:
        box(px, 44, 17, 2, 14, 0xB9C2DA)
        box(px, 42, 13, 5, 5, 0xE8303A)
        box(px, 43, 14, 2, 2, 0xFF9A9A)
    # the crown with its lamps
    fill(px, np.hypot((xx - 21) / 17, (yy - 14) / 13) < 1, SLOT_GOLD[1])
    fill(px, np.hypot((xx - 21) / 14, (yy - 14.5) / 10.5) < 1, 0x8E1428)
    for k in range(7):
        a = np.pi * (k + 0.5) / 7
        box(px, 21 - np.cos(a) * 15.5 - 1, 14 - np.sin(a) * 11.6 - 1, 2, 2, WHITE if (k + f // 2) % 2 else 0xE8303A)
    for k in range(3):       # three small stars
        x, y = 13 + k * 8, 9 - (k == 1) * 2
        box(px, x - 1, y, 3, 1, 0xFFEE9A)
        box(px, x, y - 1, 1, 3, 0xFFEE9A)
    # the body
    box(px, 1, 14, 40, 31, 0xD8283C)
    box(px, 1, 14, 2, 31, 0xFF6A6A)
    box(px, 38, 14, 3, 31, 0x8E1428)
    box(px, 1, 14, 40, 2, SLOT_GOLD[1])
    box(px, 2, 16, 38, 14, SLOT_GOLD[1])
    box(px, 2, 29, 38, 1, SLOT_GOLD[0])
    box(px, 2, 16, 38, 1, SLOT_GOLD[2])
    box(px, 3, 17, 36, 12, 0xF6EFDC)
    # buttons and the tray
    for k in range(3):
        box(px, 8 + k * 10, 32, 6, 2, (0xFFC22E, 0x5CFF9A, 0x68B4FF)[k] if (f != 2) else WHITE)
        box(px, 8 + k * 10, 34, 6, 1, 0x8E1428)
    box(px, 8, 37, 26, 6, SLOT_GOLD[0])
    box(px, 9, 38, 24, 5, INK)
    box(px, 0, 45, 42, 3, SLOT_GOLD[1])
    box(px, 0, 47, 42, 1, SLOT_GOLD[0])
    return rim(px, INK)


REELS = [
    ("KWWWWWWWWWWK", "KWOOOOOOOOWK", "KWORRRRRROWK", "KWOPRRRRROWK", "KWOOOORRROWK", "KWWWWORROOWK", "KWWWORRROWWK", "KWWWORROOWWK", "KWWORRROWWWK", "KWWORRROWWWK", "KWWOOOOOWWWK", "KSSSSSSSSSSK"),
    ("KWWWWWWWWWWK", "KWWWWWWGGWWK", "KWWWWWGGGGWK", "KWWWWGWGWWWK", "KWWWGWWGWWWK", "KWWGWWWWGWWK", "KWRRRWWRRRWK", "KRPRRRRPRRRK", "KRRRRRRRRRRK", "KWRRRWWRRRWK", "KWWWWWWWWWWK", "KSSSSSSSSSSK"),
    ("KWWWWWWWWWWK", "KWWWWYYWWWWK", "KWWWYYYYWWWK", "KWWYLYYYYWWK", "KWWYLYYYYWWK", "KWWYLYYYYWWK", "KWYYLYYYYYWK", "KWYYYYYYYYWK", "KWTTTTTTTTWK", "KWWWWTTWWWWK", "KWWWWWWWWWWK", "KSSSSSSSSSSK"),
    ("KSSSSSSSSSSK", "KWWRRRRRRWWK", "KWWWPPPPWWWK", "KSSSSSSSSSSK", "KWWWYYYYWWWK", "KWWYYYYYYWWK", "KSSSSSSSSSSK", "KWWGGGGGGWWK", "KWWWGGGGWWWK", "KSSSSSSSSSSK", "KWWWRRRRWWWK", "KSSSSSSSSSSK")]


def reel(f):
    """What a reel shows: a seven, cherries, a bell, all of it rushing by."""
    return rows(REELS[f], {"K": 0x3A2A3A, "W": 0xFFFDF2, "S": 0xD8CDB8, "O": INK, "R": 0xE8202E, "P": 0xFF8A8A, "G": 0x2E9A3A, "Y": 0xFFC22E, "L": 0xFFF3B0, "T": 0xB06A14})


def coin(f):
    """A gold coin turning: face, half, edge, half."""
    px = blank(16, 16)
    x, y = grid(16, 16)
    w = (6.4, 4.2, 1.6, 4.2)[f]
    d = np.hypot(x / w, y / 6.4)
    fill(px, d < 1, 0xE08A1A)
    fill(px, (np.hypot((x + 0.5) / w, (y + 0.5) / 6.4) < 0.88), 0xFFD23A)
    if f != 2:
        fill(px, (np.abs(x) < w * 0.24) & (np.abs(y) < 3), 0xE08A1A)
        fill(px, (x < -w * 0.5) & (d < 0.8) & (y < 1), 0xFFF6C0)
    return rim(px, 0x6A3A0C)


# ---- Shark Bite

def shark(f):
    """Straight up out of the water: 0 the snout, 1 half out, 2 whole with its jaws wide, 3 snapped shut, 4 sliding back."""
    down = (31, 14, 1, 0, 19)[f]
    gape = (10, 24, 31, 0, 0)[f]
    own = blank(S, S)
    back, dark, belly = 0x4E7396, 0x34506E, 0xEAF2F6
    Y = 21                    # where the jaws hinge
    # the trunk
    left = lambda y: 13 + 2.5 * np.clip((Y + 2 - y) / 8, 0, 1) - 1.5 * np.sin(np.clip((y - Y) / 27, 0, 1) * np.pi)
    trunk = (yy >= Y - 2) & (xx > left(yy)) & (xx < 34)
    fill(own, trunk, back)
    fill(own, trunk & (xx < left(yy) + 3), dark)
    fill(own, trunk & (xx > 26 - 1.5 * np.sin(yy * 0.5)), belly)
    # back fin and side fin
    poly(own, [(13, 28), (3, 41), (4, 44), (13, 42)], dark)
    poly(own, [(13, 29), (6, 40), (13, 40)], back)
    # the upper jaw with the snout (left), the lower jaw (right), each turned about the hinge
    def jaw(pts, a, cols):
        c, s = np.cos(np.radians(a)), np.sin(np.radians(a))
        poly(own, [(25 + x * c - y * s, Y + x * s + y * c) for x, y in pts], cols)
    a = gape * 0.75
    b = gape * 1.45
    if gape:
        poly(own, [(25, Y + 4), (25 - 17 * np.sin(np.radians(a)), Y - 15), (25 + 13 * np.sin(np.radians(b)) + 2, Y - 11)], 0x9A1430)
        poly(own, [(25, Y + 3), (25 - 10 * np.sin(np.radians(a)), Y - 7), (25 + 9 * np.sin(np.radians(b)) + 1, Y - 6)], 0xE8405A)
    jaw([(-12, 4), (-11, -8), (-6, -17), (-1, -20), (1, -18), (0, 3)], -a, back)
    jaw([(-12, 4), (-11, -8), (-6, -17), (-4, -18), (-8, -7), (-9, 4)], -a, dark)
    jaw([(-2, 2), (-1.5, -16), (1, -18), (0, 3)], -a, 0xE8405A if gape else belly)
    jaw([(0, 4), (0, -13), (4, -14), (8, -6), (9, 5)], b, belly)
    jaw([(6, 4), (5, -10), (8, -6), (9, 5)], b, 0xB4C6D4)
    if gape:
        jaw([(0, 2), (0, -13), (2, -13), (2, 2)], b, 0xE8405A)
    else:
        stroke(own, [(26, Y - 17), (25, Y - 8), (25, Y + 2)], 1, INK)
    for k in range(5):
        jaw([(0, -2.5 - 3 * k), (0, -5.5 - 3 * k), (3.4, -4 - 3 * k)], -a, WHITE)
        if k < 4:
            jaw([(0, -1 - 3 * k), (0, -4 - 3 * k), (-3.2, -2.5 - 3 * k)], b, WHITE)
    # eye and gills
    c, s = np.cos(np.radians(-a)), np.sin(np.radians(-a))
    ex, ey = 25 - 6 * c + 7 * s, Y - 6 * s - 7 * c
    box(own, ex - 1, ey - 1, 3, 3, INK)
    dot(own, ex - 1, ey - 1, WHITE)
    for k in range(3):
        stroke(own, [(18 + k * 3, Y + 6), (17 + k * 3, Y + 11)], 1, dark)
    rim(own, INK)
    px = blank(S, S)
    px[down:] = own[:S - down] if down else own
    # the water it breaks through
    rng = np.random.default_rng(3 + f)
    for col, r in ((0x1C6CD0, 0), (0x34A4F0, 1)):
        fill(px, (yy > 44 + r) & (np.abs(xx - 24) < 21 - 2 * r), col)
    for k in range(9):
        ball(px, 6 + k * 4.5, 45.5 - (1.5 if f in (1, 2) else 0) * (k % 2), 2.6 + rng.uniform(0, 1), (0xA8DCF8, 0xE4F6FF, WHITE))
    for k in range((4, 12, 12, 7, 6)[f]):
        side = rng.choice((-1, 1))
        n = 1 + k % 2
        box(px, 24 + side * rng.uniform(13, 22), rng.uniform(24, 42), n, n, (0xE4F6FF, 0x8FE0FF)[k % 2])
    return px


# ---- Sword Rain

def sword():
    """A broad sword, point down."""
    px = blank(24, 48)
    poly(px, [(8, 15), (15, 15), (15, 41), (12, 47), (11, 47), (8, 41)], 0xAEBBD4)
    poly(px, [(8, 15), (11, 15), (11, 47), (8, 41)], 0xF2F6FF)
    box(px, 11, 15, 2, 24, 0x7486A8)
    box(px, 3, 12, 18, 3, 0xF0B02E)
    box(px, 3, 12, 18, 1, 0xFFE68A)
    box(px, 2, 11, 2, 5, 0xB06A14)
    box(px, 20, 11, 2, 5, 0xB06A14)
    box(px, 10, 5, 4, 7, 0x6A3A24)
    box(px, 10, 6, 4, 1, 0xA86C3A)
    box(px, 10, 9, 4, 1, 0xA86C3A)
    box(px, 9, 1, 6, 4, 0xF0B02E)
    box(px, 11, 2, 2, 2, 0x3EA8FF)
    box(px, 11, 12, 2, 2, 0x3EA8FF)
    return rim(px, INK)


# ---- Volcano

ROCK = (0x2E2630, 0x4A3C46, 0x6B5860)


def volcano(f):
    """0-2 pushing up out of the ground, 3-5 the lava running down."""
    px = blank(S, S)
    high = (9, 19, 27, 28, 28, 28)[f]
    top = 48 - high
    v = np.clip((yy - top) / high, 0, 1)
    wide = (5.5 + 17 * v ** 1.35) * (0.55 + 0.45 * high / 28) + 1.3 * (noise(yy * 0.35, xx * 0, 16, 2, 4) - 0.5)
    on = (yy > top) & (np.abs(xx - 24) < wide)
    light = (24 - xx) / np.maximum(wide, 1) + (noise(xx * 0.28, yy * 0.22, 16, 16, 11) - 0.5) * 1.5
    fill(px, on, ROCK[1])
    fill(px, on & (light > 0.35), ROCK[2])
    fill(px, on & (light < -0.3), ROCK[0])
    # glowing cracks, then streams
    run = (0, 0, 0.12, 0.45, 0.8, 1.02)[f]
    for start, lean, w, reach in ((-2.5, -9, 2.4, 1.0), (1, 2, 3.0, 0.85), (3.5, 12, 2.2, 0.95), (-1, -3, 1.8, 0.6)):
        mid = 24 + start + lean * v ** 1.2 + 1.3 * np.sin(v * 9 + start)
        stream = on & (v < run * reach)
        tip = np.clip((run * reach - v) * 8, 0.45, 1)
        fill(px, stream & (np.abs(xx - mid) < w * tip), HELL[1])
        fill(px, stream & (np.abs(xx - mid) < w * tip * 0.62), HELL[2])
        fill(px, stream & (np.abs(xx - mid + 0.4) < w * tip * 0.28), HELL[3])
    rim(px, INK)
    mouth = np.hypot((xx - 24) / (5.5 * (0.55 + 0.45 * high / 28)), (yy - top - 0.5) / 2)
    fill(px, mouth < 1, HELL[2])
    fill(px, mouth < 0.6, HELL[3])
    return px


def lava(f):
    """A lump of lava."""
    px = blank(16, 16)
    x, y = grid(16, 16)
    d = np.hypot(x, y) / (1 + 0.07 * np.sin(np.arctan2(y, x) * 3 + f * 2))
    for r, col in zip((6.6, 5.2, 3.6, 2), HELL):
        fill(px, d < r, col)
    return px


# ---- Kraken

def tentacle(f):
    """An arm out of the ground at the left: 0-1 shooting up, 2-3 swaying, 4 coming down to the right, 5 flat on the ground."""
    px = blank(S, S)
    # control points: root, belly, neck, tip
    way = [((10, 50), (9, 42), (12, 36), (17, 34)), ((10, 50), (3, 36), (12, 22), (22, 20)), ((10, 50), (0, 28), (10, 2), (27, 8)), ((10, 50), (5, 28), (1, 4), (20, 3)),
           ((9, 50), (4, 12), (30, 2), (43, 22)), ((9, 50), (10, 24), (26, 40), (46, 43))][f]
    curl = (4, 6, 8, 8, 5, 2)[f]
    pts = []
    for q in np.linspace(0, 1, 90):
        c = ((1 - q) ** 3, 3 * q * (1 - q) ** 2, 3 * q * q * (1 - q), q ** 3)
        pts.append((sum(a * p[0] for a, p in zip(c, way)), sum(a * p[1] for a, p in zip(c, way))))
    # the tip rolls in
    (ax, ay), (bx, by) = pts[-4], pts[-1]
    head = np.arctan2(by - ay, bx - ax)
    for k in range(curl * 5):
        head += 0.1 + 0.004 * k
        pts.append((pts[-1][0] + 0.75 * np.cos(head), pts[-1][1] + 0.75 * np.sin(head)))
    n = len(pts)
    size = (0.7, 0.85, 1, 1, 1, 1)[f]
    r = [size * (6.2 * (1 - i / n) ** 0.8 + 1.1) for i in range(n)]
    dark, mid, light = 0x5A2A8E, 0x8A44C8, 0xBE7CF0
    for col, dx, q in ((INK, 0, None), (dark, 0, 1), (mid, -0.22, 0.8), (light, -0.5, 0.34)):
        for i, (x, y) in enumerate(pts):
            j = min(i + 2, n - 1)
            ux, uy = pts[j][0] - pts[max(0, j - 4)][0], pts[j][1] - pts[max(0, j - 4)][1]
            u = max(np.hypot(ux, uy), 0.01)
            ox, oy = -uy / u, ux / u       # towards the inside of the bend
            rad = r[i] + 1 if q is None else r[i] * q
            if rad > 0.6:
                fill(px, np.hypot(xx - x - ox * r[i] * dx, yy - y - oy * r[i] * dx) < rad, col)
    # suckers along the inside
    i = 6
    while i < n - 10:
        x, y = pts[i]
        ux, uy = pts[i + 2][0] - pts[i - 2][0], pts[i + 2][1] - pts[i - 2][1]
        u = max(np.hypot(ux, uy), 0.01)
        cx, cy = x - uy / u * r[i] * 0.62, y + ux / u * r[i] * 0.62
        s = 3 if r[i] > 4 else 2
        box(px, cx - s / 2, cy - s / 2, s, s, 0xFFB0D8)
        if s == 3:
            dot(px, cx - 0.5, cy - 0.5, 0xC05A9A)
        i += int(6 + r[i] * 1.5)
    return px


# ---- Fireworks

def firework(f, cols):
    """A shell bursting: a flash, the ball opening, its arms, falling sparks, the last embers."""
    px = blank(S, S)
    if f == 0:
        x, y = grid(S, S)
        d = np.minimum(np.abs(x) + np.abs(y) * 3, np.abs(y) + np.abs(x) * 3)
        for r, col in ((15, cols[0]), (11, cols[1]), (6, WHITE)):
            fill(px, d < r, col)
        fill(px, np.hypot(x, y) < 5, WHITE)
        return px
    reach = (0, 12, 19, 22, 23)[f]
    for ring, arms in ((1.0, 16), (0.62, 10), (0.28, 5)):
        for k in range(arms):
            a = TAU * (k + 0.5 * (ring < 1)) / arms
            for i in range((0, 4, 5, 3, 1)[f]):
                rr = reach * ring - i * 2.6
                if rr < 1 or f == 4 and (k + int(ring * 10)) % 2:
                    continue
                x, y = 24 + np.cos(a) * rr, 24 + np.sin(a) * rr + (0, 0, 0, 1.5, 3)[f] * (1 - i * 0.2)
                s = 3 if i == 0 and f < 3 and ring == 1 else 2 if i < 3 and f < 4 else 1
                box(px, x - s / 2, y - s / 2, s, s, WHITE if i == 0 and f < 4 else cols[1] if i < 2 and f < 4 and ring != 0.62 else cols[0])
    return px


def rocket():
    return rim(rows(["....R....", "...RRR...", "..RRRRR..", "...WWR...", "...WRR...", "...RRW...", "...RWW...", "...WWR...", "..DWRRD..", ".DD.K.DD.", "....Y....", "...YLY...", "....Y....", "....Y...."],
                     {"R": 0xE8303A, "W": 0xFFF6E8, "D": 0x9A1430, "K": 0x6A3A24, "Y": 0xFFB52E, "L": 0xFFF3B0}), INK)


ALL = "all"
KEEP = {
    "K_BOMB": (0x3E4350, 0x5A6172, 0x98A2B8, INK),
    "K_NUKE": SMOKE + (INK,),
    "K_SKULL": (INK, 0xF6EFDC, 0xBFAF9C),
    "K_CHOMP": LEAF + (INK, 0xFFF8E4),
    "K_SURF": (WHITE, 0xE4F6FF),
    "K_CUT": (WHITE,),
    "K_CLASH": (WHITE,),
    "K_HAMMER": (0x7A4A26, 0xA86C3A, 0x3A2A3A, INK, 0xFFC93A, 0xC98A1E),
    "K_DUST": ALL,
    "K_BONK": (INK,),
    "K_STAR": ALL,
    "K_STRIKE": (WHITE,),
    "K_BOOM": (WHITE,),
    "K_SCORE": (INK,),
    "K_ANGEL": (WHITE, 0xC9D6F2, 0x5A6A9C, 0xF4F6FF, 0xC9CFF0, INK, 0xFF9FB4),
    "K_GLINT": (WHITE,),
    "K_KATANA": ALL,
    "K_SLASH": (WHITE,),
    "K_SLOT": (INK, 0xFFEE9A, WHITE, 0xB9C2DA, 0x5A6172, 0xF6EFDC, 0x5CFF9A, 0x68B4FF) + SLOT_GOLD,
    "K_REEL": ALL,
    "K_COIN": ALL,
    "K_JACKPOT": (INK,),
    "K_SHARK": (INK, WHITE, 0xEAF2F6, 0xB4C6D4, 0x9A1430, 0xE8405A, 0xE4F6FF, 0xA8DCF8),
    "K_SWORD": (INK, 0xF0B02E, 0xFFE68A, 0xB06A14, 0x6A3A24, 0xA86C3A, 0xAEBBD4, 0xF2F6FF, 0x7486A8),
    "K_VOLCANO": ROCK + (INK,),
    "K_TENTACLE": (INK, 0xFFB0D8, 0xC05A9A),
    "K_ROCKET": ALL,
}


def frames():
    return [
        ("K_BOMB", [bomb()]),
        ("K_NUKE", [nuke(f) for f in range(12)]),
        ("K_PILLAR", [pillar(f) for f in range(10)]),
        ("K_SKULL", [skull(f) for f in range(3)]),
        ("K_CHOMP", [chomp(f) for f in range(10)]),
        ("K_SURF", [surf(f) for f in range(10)]),
        ("K_CUT", [cut(f) for f in range(5)]),
        ("K_CLASH", [clash(f) for f in range(4)]),
        ("K_HAMMER", [hammer(f) for f in range(5)]),
        ("K_DUST", [dust(f) for f in range(5)]),
        ("K_BONK", [word("BONK!", 0xFFF08A, 0xFFC22E, 0xFF7A1C, 1, 1)]),
        ("K_STAR", [star()]),
        ("K_STRIKE", [strike(f) for f in range(3)]),
        ("K_BOOM", [boom(f) for f in range(8)]),
        ("K_SCORE", [word("+100", 0xC8FFD0, 0x5CFF6A, 0x1FB04A, 2)]),
        ("K_ANGEL", [angel(f) for f in range(4)]),
        ("K_RAY", [ray(f) for f in range(2)]),
        ("K_GLINT", [glint(f) for f in range(4)]),
        ("K_KATANA", [katana()]),
        ("K_SLASH", [slash(f) for f in range(4)]),
        ("K_PETAL", [petal(f) for f in range(3)]),
        ("K_SLOT", [slot(f) for f in range(3)]),
        ("K_REEL", [reel(f) for f in range(4)]),
        ("K_COIN", [coin(f) for f in range(4)]),
        ("K_JACKPOT", [word("JACKPOT", 0xFFF3B0, 0xFFC22E, 0xFF7A1C, 1, 0.6)]),
        ("K_SHARK", [shark(f) for f in range(5)]),
        ("K_SWORD", [sword()]),
        ("K_VOLCANO", [volcano(f) for f in range(6)]),
        ("K_LAVA", [lava(f) for f in range(2)]),
        ("K_TENTACLE", [tentacle(f) for f in range(6)]),
        ("K_SHELL", [firework(f, cols) for cols in ((0xE8408A, 0xFFB52E), (0x2A7CF0, 0x5CF0E0)) for f in range(5)]),
        ("K_ROCKET", [rocket()]),
    ]


def main():
    cells = [px for _, run in frames() for px in run]
    s, n = 150, 12
    sheet = Image.new("RGB", (n * s, -(-len(cells) // n) * s), (54, 58, 72))
    for i, px in enumerate(cells):
        h, w = px.shape[:2]
        k = 144 // max(h, w)
        im = Image.fromarray(px, "RGBA").resize((w * k, h * k), Image.NEAREST)
        sheet.paste(im, (i % n * s + 3, i // n * s + 3), im)
    sheet.save(sys.argv[1])
    print(len(cells), "frames")


if __name__ == "__main__":
    main()
