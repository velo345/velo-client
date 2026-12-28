"""The frame-by-frame pixel art of the animated auras (Wildfire, Riptide, Overgrowth, ...), all drawn here.

Every picture is small (mostly 24 x 24), hard-edged and in a handful of colours; `frames()` returns them in order with the Java
constants (index of the first frame of each run). aura_mini_art.py puts them behind its own cells, then a grey twin of each to tint.
Run this file with an output path for a contact sheet.
"""
import sys

import numpy as np
from PIL import Image, ImageDraw

N = 24
TAU = 2 * np.pi


def blank(w=N, h=N):
    return np.zeros((h, w, 4), np.uint8)


def dot(px, x, y, col, wrap=False):
    x, y = int(round(x)), int(round(y))
    if wrap:
        x %= px.shape[1]
    if 0 <= x < px.shape[1] and 0 <= y < px.shape[0]:
        px[y, x] = ((col >> 16) & 255, (col >> 8) & 255, col & 255, 255)


def fill(px, mask, col):
    px[mask] = ((col >> 16) & 255, (col >> 8) & 255, col & 255, 255)


def noise(x, y, px, py, seed):
    """Smooth noise repeating every px / py lattice steps."""
    grid = np.random.default_rng(seed).random((py, px))
    x0, y0 = np.floor(x).astype(int), np.floor(y).astype(int)
    fx, fy = x - x0, y - y0
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    at = lambda i, j: grid[(y0 + j) % py, (x0 + i) % px]
    return (at(0, 0) * (1 - fx) + at(1, 0) * fx) * (1 - fy) + (at(0, 1) * (1 - fx) + at(1, 1) * fx) * fy


def flame(t, seed, cols, lean=0.0):
    ys, xs = np.mgrid[0:N, 0:N]
    u = (xs + 0.5) / N * 2 - 1
    v = 1 - (ys + 0.5) / N
    sway = (0.16 * np.sin(TAU * (t + v * 0.9)) + lean) * v
    wide = 0.74 * np.clip(1 - v, 0, 1) ** 0.75 * np.sqrt(np.clip(v * 4.5, 0.06, 1))
    f = 1 - np.abs(u - sway) / np.maximum(wide, 0.02)
    lick = noise(u * 2.6 + 7, v * 3 - t * 4, 16, 4, seed)
    f = f * 0.9 + (lick - 0.56) * (0.5 + 1.7 * v) - 0.25 * v
    px = blank()
    for low, col in zip((0.0, 0.22, 0.46, 0.7), cols):
        fill(px, f > low, col)
    return px


def wave(t, w=48):
    """One breaker, a wavelength wide, rolling left by one wavelength in a loop; seamless left to right."""
    px = blank(w)
    ys, xs = np.mgrid[0:N, 0:w]
    x = (xs + t * w) % w
    # height of the back: steep behind the lip, running out into the trough
    back = np.where(x >= 15, 3 + 16 * np.exp(-(np.maximum(x - 15, 0) / 13.0) ** 1.25), 3 + 0.0 * x)
    back = np.where(x > 44, 3, back)
    body = (N - 1 - ys) < back
    # the lip thrown forward and the hollow under it
    ring = np.hypot((x - 13) / 1.15, ys - 11.5)
    lip = (ring < 7.6) & (x < 17)
    hollow = np.hypot((x - 11.5) / 1.1, ys - 13.2) < 4.9
    tip = (x < 8) & (ys > 14)
    foot = (N - 1 - ys) < 3 + np.clip((x - 6) / 3.0, 0, 6) * (x < 16)
    water = (body | lip | foot) & ~(hollow & (x < 16.5)) & ~tip
    solid = np.pad(water, ((1, 1), (0, 0)))
    up = ~solid[:-2]
    left, right = ~np.roll(water, 1, 1), ~np.roll(water, -1, 1)
    depth = np.zeros_like(xs)
    run = np.zeros(w, int)
    for y in range(N):
        run = np.where(water[y], run + 1, 0)
        depth[y] = run
    fill(px, water, 0x1F6FD6)
    fill(px, water & (depth > 9), 0x1650A8)
    fill(px, water & (depth <= 4), 0x3FA8F0)
    # streaks following the back
    fill(px, water & (depth == 7) & (x > 18) & (xs % 6 < 4), 0x7FD4FF)
    foam = water & (up | ((x < 17) & (ys < 17) & (left | right)))
    fill(px, foam, 0xF4FCFF)
    fill(px, water & (depth == 2) & (x < 24), 0xBFEBFF)
    # foam flecks thrown off the crest, a new handful every frame
    rng = np.random.default_rng(int(t * 8) + 3)
    for _ in range(6):
        a = rng.uniform(2.4, 5.0)
        r = rng.uniform(9, 11.5)
        dot(px, 13 + r * np.cos(a) - t * w, 11.5 + r * np.sin(a), 0xF4FCFF, True)
    # the lower edge torn, not cut
    for i in range(w):
        for k in range((i * 7 + i // 3) % 3):
            px[N - 1 - k, i] = 0
    return px


def drop():
    px = blank(8, 8)
    ys, xs = np.mgrid[0:8, 0:8]
    m = np.hypot(xs - 3.5, ys - 4.5) < 2.7
    m[1, 3:5] = m[2, 3:5] = True
    fill(px, m, 0x3FA8F0)
    px[3:5, 3] = (244, 252, 255, 255)
    return px


def vine():
    px = blank(12, 6)
    for x in range(12):
        y = 2.5 + 1.1 * np.sin(TAU * x / 12)
        for k, col in ((-1, 0x7ED348), (0, 0x4CA82F), (1, 0x2C7024)):
            dot(px, x, y + k, col)
    return px


LEAF = (0x2C7024, 0x4CA82F, 0x8FE04F)


def leaf(px, x, y, side, size):
    """A pointed leaf growing sideways and up from (x, y)."""
    for i in range(int(round(size))):
        f = i / max(1, size - 1)
        tall = int(round(2.4 * np.sin(np.pi * min(1, f * 0.85 + 0.15)) * min(1, size / 6)))
        cy = y - 0.55 * i
        for k in range(-tall, tall + 1):
            dot(px, x + side * (i + 1), cy + k, LEAF[0] if k == tall and tall else LEAF[2] if k < 0 else LEAF[1])


def plant(g, kind):
    """Growing from a bud (g 0) to full bloom (g 1), rooted at the middle of the lower edge."""
    px = blank()
    tall = 2 + 13 * min(1, g * 1.5)
    bow = lambda h: 11.5 + 1.5 * np.sin(h * 0.32 + kind)
    for h in range(int(tall)):
        dot(px, bow(h), N - 1 - h, LEAF[1])
        dot(px, bow(h) + 1, N - 1 - h, LEAF[0])
    for at, side in ((4, 1), (7, -1)) + (((11, 1), (13, -1)) if kind == 2 else ()):
        size = 7 * np.clip((tall - at) / 6, 0, 1) * (0.75 if at > 9 else 1)
        if size >= 1:
            leaf(px, bow(at) + (side > 0), N - 1 - at, side, size)
    bx, by = bow(tall) + 0.5, N - 1 - tall
    if kind == 2:
        curl = np.clip(g * 1.6 - 0.6, 0, 1)
        for i in range(int(12 * curl)):
            a = -np.pi / 2 + i * 0.55
            r = 3.4 - i * 0.22
            dot(px, bx + 3 + r * np.cos(a + np.pi / 2 + 1.6), by - 1 + r * np.sin(a + np.pi / 2 + 1.6), LEAF[2])
        return px
    petal, dark, heart = ((0xFF6FA8, 0xC93A78, 0xFFE05A), (0x7FA8FF, 0x4668D8, 0xFFF3B0))[kind]
    o = np.clip((g - 0.45) / 0.55, 0, 1)
    ys, xs = np.mgrid[0:N, 0:N]
    if o <= 0:
        fill(px, np.hypot(xs - bx, ys - by) < 1.6, LEAF[2])
        return px
    if o < 0.35:
        fill(px, np.hypot((xs - bx) * 1.3, ys - by) < 2.8, dark)
        fill(px, np.hypot((xs - bx) * 1.3, ys - by + 1) < 1.8, petal)
        return px
    r = 2 + 3.2 * o
    for i in range(5):
        a = -np.pi / 2 + i * TAU / 5
        cx, cy = bx + r * 0.72 * np.cos(a), by + r * 0.72 * np.sin(a)
        d = np.hypot(xs - cx, ys - cy)
        fill(px, d < r * 0.56, petal)
        fill(px, (d < r * 0.56) & (np.hypot(xs - bx, ys - by) < r * 0.62), dark)
    fill(px, np.hypot(xs - bx, ys - by) < 1.7, heart)
    return px


def walk(seed, rough):
    """A jagged way from the top to the bottom edge."""
    rng = np.random.default_rng(seed)
    pts, x, y, way = [(11.5, 0.0)], 11.5, 0.0, 1
    while y < N - 1:
        y = min(N - 1, y + rng.uniform(3, 5.5))
        x = np.clip(x + way * rng.uniform(2.5, rough), 3, N - 4)
        way = -way
        pts.append((x, y))
    return pts


def line(px, a, b, col, thick=0):
    n = int(max(abs(b[0] - a[0]), abs(b[1] - a[1]))) + 1
    for i in range(n + 1):
        x, y = a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n
        for k in range(-thick, thick + 1):
            dot(px, x + k, y, col)


def bolt(f, seed):
    px = blank()
    pts = walk(seed * 10 + f // 2, 7.5)
    rng = np.random.default_rng(seed * 100 + f)
    if f == 0:
        pts = pts[:len(pts) // 2 + 1]
    rim, mid, core = 0xF08A00, 0xFFD21F, 0xFFFFE0
    segs = list(zip(pts, pts[1:]))
    if f == 4:
        for a, b in segs:
            for k in (0.0, 0.15, 0.5, 0.65):
                dot(px, a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, core)
                dot(px, a[0] + (b[0] - a[0]) * k + 1, a[1] + (b[1] - a[1]) * k, mid)
        return px
    if f == 5:
        for _ in range(9):
            a, b = segs[rng.integers(len(segs))]
            k = rng.random()
            dot(px, a[0] + (b[0] - a[0]) * k + rng.uniform(-2, 2), a[1] + (b[1] - a[1]) * k, mid)
        return px
    if f in (1, 2, 3):
        for a, b in segs[1::2]:
            way = np.sign(b[0] - a[0]) or 1
            c = (b[0] + way * 4, b[1] + 3)
            line(px, b, c, mid)
            if f == 2:
                line(px, c, (c[0] - way * 2, c[1] + 4), rim)
    if f in (1, 2):
        for a, b in segs:
            line(px, a, b, rim, 2)
    if f < 4:
        for a, b in segs:
            line(px, a, b, mid, 1)
    for a, b in segs:
        line(px, a, b, core)
    return px


def spark(f):
    """A four-pointed glint opening and closing."""
    px = blank(12, 12)
    reach = (1, 3, 5, 3, 1)[f]
    for i in range(reach + 1):
        col = 0xFFFFE0 if i < 2 else 0xFFD21F if i < 4 else 0xF08A00
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            dot(px, 5 + dx * i, 5 + dy * i, col)
    if f == 2:
        for dx, dy in ((1, 1), (-1, 1), (1, -1), (-1, -1)):
            dot(px, 5 + dx, 5 + dy, 0xFFD21F)
    return px


SPIRIT = (0x1538A8, 0x1F86F2, 0x58D8FF, 0xE6FDFF)


def wisp(t, blink):
    px = flame(t, 21, SPIRIT)
    ys, xs = np.mgrid[0:N, 0:N]
    d = np.hypot(xs - 11.5, ys - 16.5)
    for r, col in zip((7.4, 6.4, 5.2), SPIRIT[:3]):
        fill(px, d < r, col)
    fill(px, np.hypot(xs - 11.5, ys - 17.5) < 4.2, SPIRIT[3])
    ink = 0x0B1A52
    for x in (9, 13):
        for y in ((17,) if blink else (15, 16, 17)):
            dot(px, x, y, ink)
            dot(px, x + 1, y, ink)
    if not blink:
        dot(px, 11, 19, ink)
        dot(px, 12, 19, ink)
    return px


def puff(f):
    px = blank(12, 12)
    ys, xs = np.mgrid[0:12, 0:12]
    d = np.abs(xs - 5.5) + np.abs(ys - 5.5)
    for r, col in zip(((6, 4, 2.5), (5, 3, 1.5), (4, 2, 0), (2, 0, 0))[f], SPIRIT):
        fill(px, d < r, col)
    return px


def slash(f, w=144):
    """A sword swing unrolled: a crescent sweeping left to right, white at its edge; the tail catches up and breaks into lines."""
    px = blank(w)
    ys, xs = np.mgrid[0:N, 0:w]
    head = (34, 82, 124, 143, 143, 143, 143, 143)[f]
    tail = (0, 4, 16, 42, 72, 98, 118, 132)[f]
    k = (xs - tail) / (head - tail)
    inside = (k >= 0) & (k <= 1)
    k = np.clip(k, 0, 1)
    thick = 17 * k ** 0.9 * np.clip((1 - k) * 4.5, 0, 1) ** 0.6 * (0.7, 1, 1, 1, 0.75, 0.5, 0.35, 0.2)[f] + 0.6
    edge = 21 - 5 * np.sin(np.pi * xs / w)
    up = edge - ys
    for part, col in ((1.0, 0x7A0B22), (0.76, 0xE0203C), (0.46, 0xFF7A86), (0.24, 0xFFFFFF)):
        fill(px, inside & (up >= 0) & (up < np.maximum(1, thick * part)), col)
    for off, lag, col in ((20, 26, 0xE0203C), (15, 44, 0xFF7A86)):
        fill(px, inside & (np.round(up) == off - 3 * (f > 4)) & (xs > tail + 6) & (xs < head - lag) & ((xs // 3 + f) % 5 < 3), col)
    return px


def gust(f, w=72):
    """Wind drawn as lines running left to right, each ending in a curl; every frame shows the piece between tail and head."""
    px = blank(w)
    head, tail = f / 7 * 1.5 + 0.25, f / 7 * 1.5 - 0.55
    for y0, x0, x1, radius, way, lag in ((13, 0, 50, 6.0, -1, 0.0), (18, 10, 44, 4.0, 1, 0.12), (8, 4, 30, 0, 1, 0.2)):
        pts = [(x, y0 + 1.6 * np.sin(x * 0.11 + y0)) for x in np.arange(x0, x1, 0.5)]
        ex, ey = pts[-1]
        for i in range(int(radius * 13)):
            a = i / (radius * 13)
            r = radius * (1 - 0.72 * a)
            th = np.pi / 2 - a * TAU * 1.35
            pts.append((ex + r * np.cos(th) + 0.4, ey + way * radius - way * r * np.sin(th)))
        n = len(pts)
        lo, hi = int(np.clip(tail - lag, 0, 1) * n), int(np.clip(head - lag, 0, 1) * n)
        for i in range(lo, hi):
            dot(px, pts[i][0], pts[i][1] + 1, 0x7FA6C4)
            if lag == 0 and (i - lo) / max(1, hi - lo) > 0.3:
                dot(px, pts[i][0], pts[i][1] - 1, 0xFFFFFF)
        for i in range(lo, hi):
            if (i - lo) / max(1, hi - lo) > 0.15:
                dot(px, *pts[i], 0xFFFFFF)
            else:
                dot(px, *pts[i], 0xCFE4F0)
    return px


def tendril(t):
    px = blank()
    ys, xs = np.mgrid[0:N, 0:N]
    pts, x, y, a = [], 11.5, N + 0.0, -np.pi / 2
    for i in range(44):
        k = i / 43
        a += 0.045 * np.sin(TAU * (t - k * 0.9)) + (0.2 * k ** 2 if k > 0.45 else 0)
        x += 0.62 * np.cos(a)
        y += 0.62 * np.sin(a)
        pts.append((x, y, 3.6 * (1 - k) ** 0.8 + 0.55))
    for grow, col in ((1.0, 0x7A3FE0), (0.0, 0x1C0A38)):
        for x, y, r in pts:
            fill(px, np.hypot(xs - x, ys - y) < r + grow, col)
    for i in range(4, 40, 5):
        x, y, r = pts[i]
        if r > 1.4:
            dot(px, x - r * 0.4, y, 0x4A2391)
    return px


def eyes(f):
    px = blank(16, 16)
    for side in (-1, 1):
        for i in range(4):
            x = 7.5 + side * (2.5 + i)
            top = 8 - i * 0.7 + (0, 1, 2)[f]
            for k in range((3, 2, 1)[f]):
                dot(px, x, top + k, 0xF3E6FF if i < 2 else 0xC08BFF)
    return px


ICE = (0x2E7FC4, 0x7CCBF7, 0xC9F1FF, 0xFFFFFF)
SPIKES = ((0.0, 12.5, 3.1), (-0.62, 9.5, 2.4), (0.68, 9, 2.4), (3.0, 9, 2.5), (-1.5, 7, 1.9), (1.62, 6.5, 1.9), (2.3, 6.5, 1.8), (-2.35, 6, 1.8))


def crystal(f):
    px = blank()
    ys, xs = np.mgrid[0:N, 0:N]
    if f < 6:
        g = (0.18, 0.42, 0.68, 0.9, 1.0, 1.0)[f]
        for n, (a, tall, wide) in reversed(list(enumerate(SPIKES))):
            tall = tall * np.clip(g * 1.25 - n * 0.05, 0, 1)
            if tall < 2:
                continue
            dx, dy = np.sin(a), -np.cos(a)
            u = (xs - 11.5) * dx + (ys - 12.5) * dy
            v = (xs - 11.5) * -dy + (ys - 12.5) * dx
            half = wide * np.minimum(1, (tall - u) / (wide * 1.9))
            m = (u > -1) & (u < tall) & (np.abs(v) <= half)
            fill(px, m, ICE[1])
            fill(px, m & (v > half * 0.3), ICE[0])
            fill(px, m & (v < -half * 0.35), ICE[2])
        if f == 5:
            for i in range(-3, 4):
                dot(px, 9 + i, 6, ICE[3])
                dot(px, 9, 6 + i, ICE[3])
        return px
    rng = np.random.default_rng(5)
    out = (0.55, 1.0)[f - 6]
    for i in range(15):
        a = rng.uniform(-np.pi, np.pi)
        r = rng.uniform(5, 13) * out
        x, y = 11.5 + r * np.cos(a) * 0.85, 11 + r * np.sin(a) * 0.8 + 3 * out * out
        size = rng.integers(1, 4) if f == 6 else 1
        for k in range(size):
            for j in range(size - k):
                dot(px, x + j, y + k, ICE[(i + k) % 4])
    return px


def burst(f, cols):
    rim, mid, core = cols
    px = blank()
    c0 = 11.5
    ys, xs = np.mgrid[0:N, 0:N]
    d = np.hypot(xs - c0, ys - c0)
    if f < 3:
        fill(px, d < (1.6, 3.2, 3.0)[f], mid)
        fill(px, d < (1.0, 2.2, 1.6)[f], core)
    lo, hi = ((0, 0), (3, 5), (4, 9), (6.5, 10.5), (8.5, 11), (10, 11.4), (11, 11.6))[f]
    for i in range(12 if f else 0):
        a = i * TAU / 12
        long = i % 3 == 0
        top = hi if long else hi * 0.78
        low = lo if long else lo * 0.86
        n = int((top - low) * 2) + 1
        for k in range(n):
            r = low + (top - low) * k / max(1, n - 1)
            col = core if k > n * 0.66 and f < 4 else mid if f < 5 and k > n * 0.3 else rim
            dot(px, c0 + r * np.cos(a), c0 + r * np.sin(a) + (0.12 * f if f > 3 else 0), col)
    if f in (3, 4):
        for i in range(6):
            a = (i + 0.5) * TAU / 6
            r = 5 + f * 0.6
            dot(px, c0 + r * np.cos(a), c0 + r * np.sin(a), rim if f == 4 else mid)
    return px


def petal():
    """Fast Client's sakura petal: 4 x 4, its corners off, pale at the tip."""
    rows = (".AA.", "BAAB", "BBBB", ".CB.")
    pal = {"A": 0xFFD9E8, "B": 0xFFA6C9, "C": 0xE86FA0}
    px = blank(4, 4)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                dot(px, x, y, pal[ch])
    return px


def split(px):
    return [px[:, i:i + N] for i in range(0, px.shape[1], N)]


def frames():
    runs = []
    fire = (0xB81E12, 0xF2621A, 0xFFB52A, 0xFFF2B0)
    runs.append(("A_FLAME", [flame(f / 8, 4 + v, fire, (-0.1, 0.12)[v]) for v in range(2) for f in range(8)]))
    runs.append(("A_WAVE", [c for f in range(8) for c in split(wave(f / 8))]))
    runs.append(("A_DROP", [drop()]))
    runs.append(("A_VINE", [vine()]))
    runs.append(("A_PLANT", [plant(f / 7, k) for k in range(3) for f in range(8)]))
    runs.append(("A_BOLT", [bolt(f, v + 1) for v in range(3) for f in range(6)]))
    runs.append(("A_SPARK", [spark(f) for f in range(5)]))
    runs.append(("A_WISP", [wisp(f / 8, False) for f in range(8)] + [wisp(0, True)]))
    runs.append(("A_PUFF", [puff(f) for f in range(4)]))
    runs.append(("A_SLASH", [c for f in range(8) for c in split(slash(f))]))
    runs.append(("A_GUST", [c for f in range(8) for c in split(gust(f))]))
    runs.append(("A_TENDRIL", [tendril(f / 8) for f in range(8)]))
    runs.append(("A_EYES", [eyes(f) for f in range(3)]))
    runs.append(("A_CRYSTAL", [crystal(f) for f in range(8)]))
    runs.append(("A_BURST", [burst(f, c) for c in ((0xF08A00, 0xFFD21F, 0xFFFFE0), (0xC2207E, 0xFF5CB0, 0xFFE6F4), (0x1668D8, 0x3FC8FF, 0xE6FBFF)) for f in range(7)]))
    runs.append(("A_PETAL", [petal()]))
    return runs


def main():
    runs = frames()
    s = 100
    wide = max(len(p) for _, p in runs)
    sheet = Image.new("RGB", (wide * s, len(runs) * (s + 14)), (34, 36, 46))
    d = ImageDraw.Draw(sheet)
    for j, (name, pics) in enumerate(runs):
        d.text((4, j * (s + 14)), name, fill=(220, 220, 230))
        for i, px in enumerate(pics):
            im = Image.fromarray(px, "RGBA").resize((96, 96), Image.NEAREST)
            sheet.paste(im, (i * s + 2, j * (s + 14) + 12), im)
    sheet.save(sys.argv[1])
    print(sum(len(p) for _, p in runs), "frames")


if __name__ == "__main__":
    main()
