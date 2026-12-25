"""Coral Deep: a reef under shafts of sunlight - branching and brain corals, an anemone, kelp swaying in
the swell, a shoal passing, a turtle gliding through the blue, bubbles. Light: the surface, top left."""
from pixkit import *

P = Pal(
    w0="#0a1c44", w1="#0f2f66", w2="#16508c", w3="#1f78ac", w4="#3aa6c4", w5="#8adbd8", w6="#dcfcee",
    r0="#0a1530", r1="#14234a", r2="#22386a",
    c0="#7a1f4e", c1="#c93a5e", c2="#ff7a6b", c3="#ffc2a0",
    o0="#a8501e", o1="#f0962e", o2="#ffd75e",
    v0="#3d2a7a", v1="#7a4fc0", v2="#b88cf0",
    k0="#0f3d3a", k1="#1c6a4a", k2="#44a04e",
    f0="#ffe14a", f1="#ff8a2a",
)


def make():
    sea = Canvas(P.w0)
    sea.bands([(0, P.w4), (10, P.w3), (30, P.w2), (62, P.w1), (96, P.w0)])
    floor = below(ridge([(0, 104), (10, 100), (22, 106), (36, 110), (50, 106), (62, 100), (72, 103), (79, 98)], 5))
    back = below(ridge([(0, 92), (8, 86), (18, 93), (30, 97), (48, 95), (58, 88), (66, 84), (74, 90), (79, 86)], 7))

    def branch(cv, x, y, ang, ln, depth, cols, seed, sway):
        """Staghorn coral: recursive forks, the tips lighter."""
        for k in range(int(round(ln)) + 1):
            xx = x + math.cos(ang) * k + sway * (1 if depth < 2 else 0)
            yy = y - math.sin(ang) * k
            cv.px(int(round(xx)), int(round(yy)), cols[1] if depth > 0 else cols[0])
            if depth >= 2:
                cv.px(int(round(xx)) + 1, int(round(yy)), cols[0])
        ex, ey = x + math.cos(ang) * ln, y - math.sin(ang) * ln
        if depth == 0:
            cv.px(int(round(ex + sway)), int(round(ey)), cols[3]); cv.px(int(round(ex + sway)), int(round(ey)) + 1, cols[2])
            return
        for sgn in (-1, 1):
            branch(cv, ex, ey, ang + sgn * (0.42 + 0.2 * hashf(seed, depth, sgn)), ln * 0.72, depth - 1, cols, seed * 3 + sgn, sway)

    def scene(t, f):
        cv = sea.copy()
        # ---- light shafts: slanted bars that step each band up one tone, drifting and breathing
        for i, (x0, wd, ph) in enumerate(((6, 7, 0.0), (22, 4, 0.3), (36, 9, 0.55), (58, 5, 0.8), (70, 3, 0.15))):
            xx = x0 + int(round(2 * wave(t, 1, ph)))
            wd2 = wd + int(round(1.2 * wave(t, 1, ph + 0.25)))
            m = (X - (Y * 0.38) >= xx - 8) & (X - (Y * 0.38) < xx - 8 + wd2) & (Y < 92 - i * 6)
            for lo, hi in ((P.w4, P.w5), (P.w3, P.w4), (P.w2, P.w3), (P.w1, P.w2)):
                cv.fill(m & cv.where(lo) & ~((Y > 60) & checker()), hi)
        # the surface: bright ripples sliding along the top
        for x in range(W):
            y = int(round(1.5 + 1.2 * math.sin(TAU * (x / 20.0 + t)) + 0.8 * math.sin(TAU * (x / 9.0 - t * 2))))
            cv.v(x, 0, y, P.w6 if (x + f // 4) % 5 else P.w5)
            cv.px(x, y + 1, P.w5)
        # ---- far reef silhouettes
        cv.fill(back, P.r2)
        cv.fill(rim(back, 0, -1), P.w2)
        for x, hgt in ((6, 9), (61, 12), (66, 8), (72, 6), (12, 5)):
            for k in range(hgt):
                cv.px(x + int(round(wave(t, 1, x * 0.03) * (k / hgt) * 1.5)), 88 - k + (x % 5), P.r2)
        # ---- turtle crossing the middle distance
        tx = W + 10 - int(round(t * (W + 30)))
        ty = 44 + int(round(2 * wave(t, 2)))
        flap = (f // 6) % 2
        cv.sprite([
            "....ssss......",
            "..hssSSsss....",
            ".hhsSssSsst...",
            "..hssSSsss....",
            "....ffff......" if flap else "...f....f.....",
            ".....ff......." if flap else "..f......f....",
        ], {"s": P.k1, "S": P.k2, "h": P.k2, "t": P.k1, "f": P.k1}, tx, ty)
        cv.px(tx + 2, ty + 1, P.r0)
        # ---- a shoal: small fish in loose formation, turning light and dark
        for i in range(13):
            gx = int(round(t * (W + 40))) - 20
            x = gx + (i * 8) % 29 - (i // 4) * 2
            y = 62 + (i * 7) % 19 - 9 + int(round(1.5 * wave(t, 2, i * 0.13)))
            c = P.f0 if (i + f // 8) % 4 else P.w6
            cv.h(x, x + 2, y, c); cv.px(x + 1, y - 1, c); cv.px(x + 1, y + 1, P.f1)
            cv.px(x - 1, y, P.f1); cv.px(x - 2, y - 1, P.f1); cv.px(x - 2, y + 1, P.f1)
        # ---- sea floor
        cv.fill(floor, P.r1)
        cv.fill(rim(floor, 0, -1), P.r2)
        cv.fill(floor & (Y > 114), P.r0)
        cv.fill(floor & (Y > 110) & (Y <= 114) & checker(), P.r0)
        for i in range(26):                                        # pebbles and shell grit
            x, y = hashi(W, i, 1), 104 + hashi(22, i, 2)
            if floor[y, x]:
                cv.px(x, y, P.r2 if i % 3 else P.w2)
        # caustics crawling over the sand
        for i in range(12):
            life = (t + hashf(i, 3)) % 1.0
            if life < 0.5:
                x, y = hashi(W - 6, i, 4), 101 + hashi(10, i, 5)
                if floor[y, x] and floor[y, x + 3]:
                    cv.h(x, x + 2 + i % 3, y, P.w2 if 0.1 < life < 0.4 else P.r2)
        # ---- kelp, left: ribbons that bend with the swell, leaves either side
        for i, (x, hgt) in enumerate(((3, 60), (9, 46), (14, 30))):
            for k in range(hgt):
                u = k / hgt
                xx = x + int(round(3.2 * u * math.sin(TAU * (t - u * 0.9 + i * 0.21))))
                y = 108 - k
                cv.px(xx, y, P.k1); cv.px(xx + 1, y, P.k0)
                if k % 6 == 3:
                    sgn = 1 if (k // 6) % 2 else -1
                    cv.px(xx + sgn * 2, y - 1, P.k2); cv.px(xx + sgn * 3, y - 2, P.k2); cv.px(xx + sgn * 2, y, P.k1)
        # ---- corals
        sway = 0.6 * wave(t, 1, 0.1)
        # purple fan, back right
        fx, fy = 68, 101
        fan = poly([(fx, fy), (fx - 10, fy - 14), (fx - 7, fy - 21), (fx, fy - 24), (fx + 7, fy - 21), (fx + 10, fy - 13)])
        cv.fill(fan, P.v0)
        for k in range(-4, 5):                                     # ribs fanning out from the foot
            cv.fill(line(fx, fy, fx + k * 3, fy - 24) & fan, P.v1)
        cv.fill(fan & ((Y - fy) % 5 == 0), P.v1)
        cv.fill(rim(fan, 0, -1), P.v2)
        cv.v(fx, fy - 4, fy + 3, P.v0)

        def bush(cx, base, r, ramp, seed):
            m = none()
            for i in range(5):
                m |= ell(cx + (i - 2) * r * 0.55, base - r * (0.5 + 0.5 * hashf(seed, i)), r * 0.62, r * 0.6)
            m &= Y <= base
            cv.fill(m, ramp[1]); cv.fill(m & ~shift(m, -1, -2), ramp[0]); cv.fill(m & ~shift(m, 2, 2), ramp[2])
            cv.fill(m & ((X * 2 + Y * 3) % 7 == 0) & shift(m, 2, 2), ramp[0])

        bush(42, 107, 6, (P.c0, P.c1, P.c2), 1)
        bush(60, 102, 5, (P.v0, P.v1, P.v2), 2)
        bush(77, 106, 6, (P.c0, P.c1, P.c2), 3)
        bush(8, 106, 5, (P.o0, P.o1, P.o2), 4)
        # table coral on a stalk
        cv.v(37, 96, 104, P.k0); cv.v(38, 96, 104, P.k1)
        cv.fill(ell(37.5, 95, 8, 2.2), P.k1); cv.h(31, 44, 94, P.k2); cv.h(33, 42, 93, P.w5); cv.h(31, 44, 97, P.k0)
        # sea grass tufts
        for i, x in enumerate((21, 46, 57, 63, 34)):
            for b_ in range(3):
                lean = wave(t, 1, i * 0.1 + b_ * 0.05)
                for k in range(4 + b_):
                    cv.px(x + b_ * 2 - 2 + int(round(lean * k * 0.35)), 113 - k + i % 3, P.k2 if k > 2 else P.k1)
        cv.sprite([".s.", "sSs", ".s.", "s.s"], {"s": P.o1, "S": P.o2}, 58, 119)       # starfish
        # staghorn, red, centre left
        branch(cv, 30, 110, math.pi / 2 + 0.1, 8, 3, (P.c0, P.c1, P.c2, P.c3), 7, sway)
        branch(cv, 24, 108, math.pi / 2 + 0.5, 5, 2, (P.c0, P.c1, P.c2, P.c3), 13, sway)
        # brain coral, orange dome with its maze
        bx, by = 50, 110
        dome = ell(bx, by, 11, 9) & (Y <= by)
        cv.fill(dome, P.o1)
        cv.fill(dome & ~shift(dome, -2, -2), P.o0)
        cv.fill(dome & ~shift(dome, 3, 3) & ~shift(dome, 0, 1), P.o2)
        maze = dome & (((X + (Y // 2) * 3) % 5 == 0) | ((Y % 4 == 1) & ((X // 3) % 2 == 0)))
        cv.fill(maze & shift(dome, 1, 1) & shift(dome, -1, 0), P.o0)
        # anemone with a clown fish, front left
        ax, ay = 14, 118
        cv.fill(ell(ax, ay + 2, 6, 3), P.c0)
        for k in range(-5, 6, 2):
            lean = wave(t, 1, k * 0.06)
            for j in range(7 - abs(k) // 2):
                xx = ax + k + int(round((k * 0.18 + lean) * j * 0.45))
                cv.px(xx, ay - j, P.c2 if j < 5 - abs(k) // 2 else P.c3)
                cv.px(xx + 1, ay - j, P.c1)
        cx = ax + 1 + int(round(2 * wave(t, 1, 0.3)))
        cv.sprite(["oWoo.", "oWoWt", "oWoo."], {"o": P.f1, "W": P.w6, "t": P.f1}, cx - 2, ay - 9)
        # tube sponges, front right
        for i, (x, hgt) in enumerate(((66, 12), (70, 16), (74, 10))):
            cv.fill(rect(x, 122 - hgt, x + 2, 127), P.v1); cv.v(x, 122 - hgt, 127, P.v2); cv.v(x + 2, 122 - hgt + 1, 127, P.v0)
            cv.h(x, x + 2, 122 - hgt, P.v2); cv.px(x + 1, 122 - hgt, P.r0)
        # foreground rock lip
        lip = below(ridge([(0, 124), (20, 126), (40, 127), (60, 126), (79, 123)], 9, 0))
        cv.fill(lip, P.r0)
        # ---- bubbles: strings rising from the reef, wobbling, growing
        for i in range(16):
            col_ = (i % 4)
            life = (t + hashf(i, 6)) % 1.0
            x = (30, 51, 70, 12)[col_] + int(round(2 * math.sin(TAU * (life * 3 + i * 0.4)))) + hashi(3, i, 7)
            y = 104 - int(round(life * 104))
            cv.px(x, y, P.w6)
            if i % 3 == 0 and life > 0.3:
                cv.px(x + 1, y, P.w5); cv.px(x, y + 1, P.w5); cv.px(x + 1, y + 1, P.w4)
        # drifting specks
        for i in range(18):
            x = (hashi(W, i, 8) + int(round(t * W)) * (1 if i % 2 else 0) + int(round(2 * wave(t, 1, hashf(i, 9))))) % W
            y = (hashi(96, i, 10) + int(round(t * 96)) * (0 if i % 2 else 1)) % 96 + 4
            cv.px(x, y, P.w4 if y > 40 else P.w5)
        return cv.a

    return scene
