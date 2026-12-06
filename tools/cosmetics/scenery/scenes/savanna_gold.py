"""Savanna Gold: golden hour on the plain - a huge sun sinking behind a flat-topped acacia, giraffes
grazing, a snow-capped mountain in the haze, birds heading home, tall grass moving. Light: the sun, behind
everything (silhouettes with warm rims)."""
from pixkit import *

P = Pal(
    sk0="#5a2a5a", sk1="#a03a5a", sk2="#e05a44", sk3="#f58a3a", sk4="#fcb944", sk5="#ffe07a", sun="#fff6cc",
    m0="#8a3a5e", m1="#b85064", ms="#ffd0a0",
    p0="#5a2a3a", p1="#8a3a34", p2="#c05a2e", p3="#e88a34", p4="#fbc04a",
    s0="#1e0f1e", s1="#34162a", s2="#5a2434",
)
SUN = (30, 66)
HORIZON = 86


def make():
    bg = Canvas(P.sk0)
    bg.bands([(0, P.sk0), (14, P.sk1), (30, P.sk2), (46, P.sk3), (60, P.sk4), (74, P.sk5)], y1=HORIZON)
    for r, lo, hi in ((30, P.sk3, P.sk4), (30, P.sk2, P.sk3), (23, P.sk4, P.sk5)):
        bg.fill(ell(SUN[0], SUN[1], r, r * 0.9) & bg.where(lo), hi)
    mt = poly([(46, HORIZON), (58, 62), (62, 60), (70, 60), (74, 63), (79, 72), (79, HORIZON)])
    canopy_blobs = [(54, 44, 17, 4.5), (40, 47, 9, 3), (68, 46, 9, 3.2), (56, 39, 10, 3), (47, 51, 6, 2), (63, 51, 6, 2)]

    def giraffe(cv, x, y, nod, flip, col):
        rows = [
            "......hh.",
            ".....hhhh",
            "......nn.",
            "......nn.",
            ".....nn..",
            ".....nn..",
            "....nn...",
            "bbbbbbn..",
            "bbbbbbb..",
            "tbbbbbb..",
            "tl..l.l..",
            ".l..l.l..",
            ".l..l.l..",
            ".l..l.l..",
        ]
        if nod:
            rows[0], rows[1], rows[2] = ".........", ".......hh", "......hhh"
        cv.sprite(rows, {c: col for c in "hnbtl"}, x, y, flip=flip)

    def scene(t, f):
        cv = bg.copy()
        # the sun: big, banded by heat haze near the ground
        sun = ell(SUN[0], SUN[1], 15)
        cv.fill(sun & (Y < HORIZON), P.sun)
        for k, y in enumerate(range(SUN[1] + 2, HORIZON, 3)):
            yy = y + (f // 8) % 3
            cv.fill(sun & (Y == yy), P.sk5)
            if k > 2:
                cv.fill(sun & (Y == yy + 1), P.sk4)
        # long clouds lit from below
        bars = ell(12, 22, 13, 1.4) | ell(32, 12, 8, 1.1) | ell(28, 36, 9, 1.2) | ell(6, 40, 6, 1.0)
        m = scroll(bars, t, 40)
        cv.fill(m & (Y < 28), P.sk1); cv.fill(m & (Y >= 28), P.sk2)
        cv.fill(rim(m, 0, 1), P.sk4)
        # the mountain, far off, snow on its flat top
        cv.fill(mt, P.m0)
        cv.fill(mt & (Y < 66) & ((Y < 63) | ((X + Y) % 3 == 0)), P.ms)
        cv.fill(rim(mt, -1, 0) & (Y >= 66), P.m1)
        # birds heading home in a loose V
        for i in range(5):
            x = (W + 6 - int(round(t * (W + 30))) + abs(i - 2) * 4 + 10) 
            y = 26 + (i - 2) * 3 + int(round(wave(t, 2, i * 0.15)))
            up_ = (f // 4 + i) % 2
            cv.px(x - 1, y - up_, P.s1); cv.px(x, y, P.s1); cv.px(x + 1, y - up_, P.s1)
        # ---- the plain: bands of grass getting darker towards us
        cv.fill(rect(0, HORIZON, W - 1, H - 1), P.p3)
        cv.bands([(HORIZON, P.p4), (HORIZON + 3, P.p3), (HORIZON + 12, P.p2), (HORIZON + 24, P.p1), (HORIZON + 36, P.p0)], dither=3, clip=Y >= HORIZON)
        cv.h(0, W - 1, HORIZON, P.p1)
        for x in range(SUN[0] - 12, SUN[0] + 13):             # the sun's path over the grass tops
            for y in range(HORIZON + 1, HORIZON + 10):
                if (x * 3 + y * 5 + f // 8) % 7 == 0 and abs(x - SUN[0]) < 13 - (y - HORIZON):
                    cv.px(x, y, P.sk5)
        # far bushes and a second, small acacia on the horizon
        for bx, bw in ((4, 5), (14, 3), (46, 4), (72, 6)):
            cv.fill(ell(bx, HORIZON, bw, 2.2) & (Y <= HORIZON), P.s2)
        # giraffes: one browsing the canopy, one further off walking its neck up and down
        giraffe(cv, 5, HORIZON - 12, (f // 24) % 2 == 1, False, P.s1)
        giraffe(cv, 22, HORIZON - 9, (f // 16) % 3 == 0, True, P.s2)
        tail = (f // 6) % 2
        cv.px(4, HORIZON - 2 + tail, P.s1)
        # ---- the acacia: forked trunk, flat layered crown, rim light on the sun side
        trunk = poly([(55, 104), (59, 104), (58, 86), (60, 74), (66, 58), (64, 57), (58, 70), (56, 78)])
        trunk |= poly([(57, 78), (52, 64), (46, 54), (48, 53), (54, 62), (59, 74)])
        trunk |= poly([(60, 72), (70, 60), (72, 52), (70, 52), (68, 59), (59, 69)])
        cv.fill(trunk, P.s0)
        cv.fill(rim(trunk, -1, 0), P.p2)
        sway = int(round(0.6 * wave(t, 1)))
        crown = none()
        for i, (cx, cy, rx, ry) in enumerate(canopy_blobs):
            crown |= ell(cx + (sway if i % 2 else 0), cy, rx, ry)
        cv.fill(crown, P.s0)
        cv.fill(crown & ~shift(crown, 0, 1) & (X < 52), P.p2)                     # light under the leaves, sun side
        cv.fill(rim(crown, 0, -1) & (X < 58), P.s2)
        cv.fill(crown & scatter(0.07, 3), P.s1)
        holes = crown & scatter(0.035, 8) & shift(crown, 0, 2) & shift(crown, 0, -2)
        cv.fill(holes, P.sk4)
        # weaver nests hanging, swinging
        for i, (nx, ny) in enumerate(((44, 52), (62, 54), (70, 51))):
            s = int(round(0.7 * wave(t, 1, i * 0.3)))
            cv.px(nx, ny, P.s0); cv.px(nx + s, ny + 1, P.s0); cv.fill(rect(nx + s - 1, ny + 2, nx + s, ny + 3), P.s0)
        # ---- foreground grass: tall blades with seed heads, moving in the wind
        for i in range(44):
            x = (i * 2 + hashi(3, i, 1)) % W
            hgt = 8 + hashi(14, i, 2)
            lean = wave(t, 1, x / 90.0 + hashf(i, 3) * 0.15)
            col = P.s0 if i % 3 else P.s1
            for k in range(hgt):
                xx = x + int(round((lean * 1.6 + 0.4) * (k / hgt) ** 2 * 3))
                cv.px(xx, H - 1 - k, col)
            if i % 4 == 0:
                xx = x + int(round((lean * 1.6 + 0.4) * 3))
                cv.v(xx, H - hgt - 2, H - hgt, P.p2 if i % 8 else P.p4)
        cv.fill(rect(0, H - 4, W - 1, H - 1), P.s0)
        # insects catching the light
        for i in range(10):
            ph = hashf(i, 21)
            x = (hashi(W, i, 22) + int(round(3 * wave(t, 1, ph)))) % W
            y = 96 + hashi(20, i, 23) + int(round(2 * wave(t, 2, ph)))
            if (t * 3 + ph) % 1.0 < 0.7:
                cv.px(x, y, P.sk5)
        return cv.a

    return scene
