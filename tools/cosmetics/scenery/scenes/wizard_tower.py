"""Wizard Tower: a crooked tower on a hill under a sky full of stars - lit windows, green smoke curling
from the chimney, sparks circling the spire, a constellation drawing itself, lanterns along the path.
Light: the windows and lanterns (warm) against a cold night."""
from pixkit import *

P = Pal(
    n0="#0d0a24", n1="#171040", n2="#24185c", n3="#3a2478", n4="#5a3a94",
    s0="#4a4690", s1="#a8a4e0", s2="#ffffff",
    hl0="#120e26", hl1="#1c1838", hl2="#2c2850", hl3="#434070",
    tw0="#2a2440", tw1="#454062", tw2="#6a648a", tw3="#9a94b4",
    rf0="#3a1a50", rf1="#6a2a80", rf2="#a04ab0",
    wn0="#ff9a2e", wn1="#ffd45a", wn2="#fff6c0",
    mg0="#1f7a5a", mg1="#3fd08a", mg2="#b8ffd0",
)


def make():
    sky = Canvas(P.n0)
    sky.bands([(0, P.n0), (22, P.n1), (46, P.n2), (66, P.n3), (82, P.n4)], y1=96)
    far = below(ridge([(0, 86), (14, 80), (30, 88), (50, 84), (66, 78), (79, 84)], 3))
    hill = below(np.array([int(round(118 - 34 * math.exp(-((x - 42) / 26.0) ** 2))) for x in range(W)]))
    front = below(ridge([(0, 114), (12, 118), (30, 124), (50, 126), (66, 121), (79, 116)], 7, 0))
    const = [(12, 14), (20, 9), (29, 15), (26, 26), (14, 28), (12, 14)]      # a kite of stars, top left
    # tower: leaning stack of three drums
    def tower(cv, fl):
        base_y = 85
        segs = ((40, base_y, 7, 22, 0), (41, base_y - 22, 6, 18, 1), (43, base_y - 40, 5, 14, 2))
        for cx, by, hw, hgt, k in segs:
            for y in range(by - hgt, by + 1):
                u = (by - y) / hgt
                xx = cx + int(round(u * (1 if k < 2 else 1.5)))
                cv.h(xx - hw, xx + hw, y, P.tw1)
                cv.h(xx - hw, xx - hw + 1, y, P.tw3); cv.px(xx - hw + 2, y, P.tw2)
                cv.h(xx + hw - 1, xx + hw, y, P.tw0)
                if y % 4 == 0:
                    for bx in range(xx - hw + 3, xx + hw - 1, 4):
                        cv.px(bx + (y // 4) % 2 * 2, y, P.tw0)
            cv.h(cx - hw - 1 + (1 if k else 0), cx + hw + 2, by - hgt, P.tw3)       # ledge
            cv.h(cx - hw - 1 + (1 if k else 0), cx + hw + 2, by - hgt + 1, P.tw0)
        # door, windows
        cv.fill(rect(38, 79, 41, 85), P.hl0); cv.px(39, 78, P.hl0); cv.px(40, 78, P.hl0); cv.px(41, 82, P.wn0)
        for i, (wx, wy) in enumerate(((43, 68), (39, 52), (44, 56), (45, 36))):
            on = flick(f_ + i * 7, [2, 2, 2, 1, 2, 2, 2, 2, 2, 1, 2, 2, 0, 2, 2, 2])
            c = (P.wn0, P.wn0, P.wn1)[on]
            cv.fill(rect(wx, wy, wx + 1, wy + 3), c); cv.px(wx, wy, P.wn2 if on == 2 else P.wn1)
            cv.h(wx - 1, wx + 2, wy + 4, P.tw0)
            if on == 2:
                cv.px(wx - 1, wy + 1, P.rf2); cv.px(wx + 2, wy + 2, P.rf2)
        # balcony and a side turret
        cv.h(33, 37, 62, P.tw3); cv.v(33, 59, 62, P.tw2); cv.v(35, 59, 62, P.tw2); cv.h(33, 36, 59, P.tw3)
        cv.fill(rect(49, 50, 53, 62), P.tw1); cv.v(49, 50, 62, P.tw3); cv.v(53, 50, 62, P.tw0)
        cv.fill(poly([(48, 50), (54, 50), (51, 43)]), P.rf1); cv.fill(line(48, 50, 51, 43), P.rf2)
        cv.px(51, 54, P.wn1 if fl else P.wn0); cv.h(49, 53, 63, P.tw0)
        # the great roof
        cv.fill(poly([(37, 31), (53, 31), (47, 12), (46, 12)]), P.rf1)
        cv.fill(poly([(37, 31), (42, 31), (46, 12)]), P.rf2)
        cv.fill(poly([(49, 31), (53, 31), (47, 12)]), P.rf0)
        cv.h(36, 54, 31, P.rf0); cv.h(36, 54, 32, P.tw0)
        for y in range(16, 31, 4):
            cv.fill(rect(38, y, 52, y) & cv.where(P.rf1), P.rf0)
        cv.v(46, 6, 11, P.tw3); cv.px(47, 12, P.rf1)

    f_ = 0

    def scene(t, f):
        nonlocal f_
        f_ = f
        cv = sky.copy()
        stars(cv, f, 70, (0, 0, 79, 78), (P.s0, P.s1, P.s2), 17)
        # the constellation: lines grow from star to star, hold, fade
        n = len(const) - 1
        prog = min(1.0, t / 0.6) * n
        for i in range(n):
            (x0, y0), (x1, y1) = const[i], const[i + 1]
            k = min(1.0, max(0.0, prog - i))
            if k > 0 and t < 0.9:
                steps = int(math.hypot(x1 - x0, y1 - y0))
                for s in range(int(steps * k) + 1):
                    if s % 2 == 0 or t < 0.8:
                        xx, yy = int(round(x0 + (x1 - x0) * s / steps)), int(round(y0 + (y1 - y0) * s / steps))
                        if (s % 2 == 0):
                            cv.px(xx, yy, P.s0 if t < 0.8 else P.n1)
        for (x0, y0) in const[:-1]:
            cv.px(x0, y0, P.s2); cv.px(x0 + 1, y0, P.s1); cv.px(x0 - 1, y0, P.s1); cv.px(x0, y0 + 1, P.s1); cv.px(x0, y0 - 1, P.s1)
        # shooting star
        k = (t - 0.44) / 0.1
        if 0 <= k < 1:
            x, y = int(76 - 30 * k), int(40 + 12 * k)
            for i, c in enumerate((P.s2, P.s2, P.s1, P.s0, P.n3)):
                cv.px(x + i * 2, y - i, c); cv.px(x + i * 2 + 1, y - i, c)
        cv.fill(far, P.hl1); cv.fill(rim(far, 0, -1), P.hl2)
        x = 0
        while x < W:
            pine(cv, x, 84 + hashi(5, x, 1), 4 + hashi(4, x, 2), P.hl1, P.hl2, None)
            x += 3 + hashi(3, x, 3)
        cv.fill(hill, P.hl2)
        cv.fill(rim(hill, 0, -1), P.hl3)
        cv.fill(hill & scatter(0.05, 5), P.hl3)
        # winding path with lanterns
        for y in range(86, 120):
            u = (y - 86) / 34
            cx = 40 + 9 * math.sin(u * 5.2) * u + u * 6
            half = 1 + u * 3
            cv.h(int(cx - half), int(cx + half), y, P.tw1 if (y % 3) else P.tw0)
        for i, (lx, ly) in enumerate(((35, 92), (53, 100), (44, 110))):
            on = flick(f + i * 9, [1, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 0])
            cv.v(lx, ly - 5, ly, P.hl0); cv.px(lx, ly - 6, P.wn1 if on else P.wn0); cv.px(lx, ly - 7, P.hl0)
            if on:
                cv.px(lx - 1, ly - 6, P.wn0); cv.px(lx + 1, ly - 6, P.wn0)
                cv.fill(ell(lx, ly + 1, 4, 1.5) & hill & checker(), P.hl3)
        fl = flick(f, [1, 1, 0, 1, 1, 1, 0, 1])
        tower(cv, fl)
        # green smoke from the turret chimney: a rising curl
        for i in range(10):
            life = (t + i / 10) % 1.0
            x = 51 + int(round(4 * math.sin(TAU * (life * 1.5 + i * 0.07)) * life * 2 + life * 6))
            y = 42 - int(round(life * 34))
            c = P.mg2 if life < 0.15 else (P.mg1 if life < 0.5 else P.mg0)
            cv.px(x, y, c)
            if life < 0.7:
                cv.px(x + 1, y, c if life < 0.4 else P.mg0); cv.px(x, y + 1, P.mg0)
        # sparks orbiting the spire tip
        for i in range(4):
            a = TAU * (t * 2 + i / 4)
            x, y = 46 + int(round(7 * math.cos(a))), 8 + int(round(3 * math.sin(a)))
            if math.sin(a) > -0.3 or abs(x - 46) > 1:
                cv.px(x, y, P.wn2 if i % 2 else P.mg2)
                cv.px(x - int(round(math.sin(a + 3.6) * -1.5)), y, P.wn0 if i % 2 else P.mg1) if False else None
        cv.px(46, 5, P.wn2 if (f // 6) % 2 else P.wn1)
        # dark firs in front, an owl on a branch
        cv.fill(front, P.hl0)
        cv.fill(rim(front, 0, -1), P.hl1)
        for x, base, h in ((5, 120, 30), (15, 123, 20), (70, 122, 34), (61, 126, 18), (77, 120, 22)):
            pine(cv, x, base, h, P.hl0, P.hl1, None, light=1 if x < 40 else -1)
        cv.sprite(["o.o", "ooo", "oeo" if (f % 48) not in (30, 31) else "ooo", "ooo"], {"o": P.hl0, "e": P.wn1}, 22, 101)
        cv.h(16, 27, 105, P.hl0)
        # fireflies low over the grass
        for i in range(9):
            ph = hashf(i, 31)
            if (t * 2 + ph) % 1.0 < 0.6:
                x = hashi(W, i, 32) + int(round(2 * wave(t, 1, ph)))
                y = 108 + hashi(16, i, 33) + int(round(1.5 * wave(t, 2, ph)))
                cv.px(x, y, P.mg1)
        return cv.a

    return scene
