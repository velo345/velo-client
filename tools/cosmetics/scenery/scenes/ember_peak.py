"""Ember Peak: a volcano at night - the crater glows and pulses, lava runs down the cone into a lake of
fire, smoke climbs, embers fly. Light: the lava itself, from below (red rims on black rock)."""
from pixkit import *

P = Pal(
    n0="#0d0a1a", n1="#170f26", n2="#251331", n3="#3a1734",
    r0="#120c16", r1="#1e121f", r2="#31182a", r3="#4f1f2e",
    sm0="#2a1a30", sm1="#40243a", sm2="#663346",
    l0="#8c1c26", l1="#d43a1e", l2="#ff7a1a", l3="#ffc23a", l4="#fff3a8",
    st="#6a5a8a", st2="#c9b8e8",
)
CR = (40, 44)   # crater mouth


def make():
    sky = Canvas(P.n0)
    sky.bands([(0, P.n0), (30, P.n1), (52, P.n2), (70, P.n3)])
    cone_l = ridge([(0, 92), (10, 84), (22, 68), (30, 52), (34, 45)], 3)
    cone = poly([(34, 45), (46, 45), (52, 54), (60, 68), (72, 84), (79, 90), (79, 100), (0, 100), (0, 92), (10, 84), (22, 68), (29, 54)])
    cone |= below(ridge([(0, 92), (10, 85), (22, 69), (30, 53), (34, 46), (46, 46), (52, 55), (60, 69), (72, 85), (79, 91)], 3)) & (Y < 100)
    far = below(ridge([(0, 80), (8, 74), (16, 79), (60, 82), (68, 75), (79, 78)], 9)) & (Y < 100)
    shore = below(ridge([(0, 96), (20, 98), (40, 97), (60, 99), (79, 96)], 4, 0))
    # lava channels: hand-laid paths from the crater down the cone
    flows = [
        [(40, 46), (41, 52), (39, 58), (42, 66), (40, 74), (44, 84), (42, 97)],
        [(37, 46), (33, 54), (30, 62), (26, 72), (27, 80), (20, 90), (18, 97)],
        [(44, 46), (49, 55), (53, 62), (52, 70), (58, 78), (62, 88), (64, 97)],
    ]
    paths = []
    for fl in flows:
        pts = []
        for (x0, y0), (x1, y1) in zip(fl, fl[1:]):
            for y in range(y0, y1):
                pts.append((int(round(x0 + (x1 - x0) * (y - y0) / (y1 - y0))), y))
        paths.append(pts)
    rocks = below(ridge([(0, 110), (7, 107), (14, 114), (22, 121), (32, 126), (48, 128), (58, 125), (66, 119), (73, 113), (79, 109)], 12))

    def scene(t, f):
        cv = sky.copy()
        stars(cv, f, 30, (0, 0, 79, 50), (P.st, P.st, P.st2), 21)
        pulse = 0.5 + 0.5 * wave(t, 2)
        # glow in the sky over the crater, stepping with the pulse
        for r, lo, hi in ((30, P.n1, P.n2), (30, P.n0, P.n1), (20 + int(3 * pulse), P.n2, P.n3), (20 + int(3 * pulse), P.n1, P.n2), (11 + int(2 * pulse), P.n3, P.sm1), (11 + int(2 * pulse), P.n2, P.n3)):
            cv.fill(ell(CR[0], CR[1] - 4, r, r * 1.2) & cv.where(lo), hi)
        # smoke column: stacked puffs that rise and lean right, lit red underneath
        for i in range(9):
            life = (t + i / 9) % 1.0
            y = CR[1] - 3 - int(round(life * 46))
            x = CR[0] + int(round(life * life * 16 + 2.5 * math.sin(TAU * (life + i * 0.37))))
            r = 3 + life * 7
            m = ell(x, y, r, r * 0.8)
            cv.fill(m, P.sm0 if life > 0.5 else P.sm1)
            cv.fill(m & ~shift(m, 2, -2), P.sm1 if life > 0.5 else P.sm2)
            if life < 0.3:
                cv.fill(rim(m, 0, 1), P.l0)
        # distant ridges, the cone
        cv.fill(far, P.r1)
        cv.fill(rim(far, 0, -1), P.r2)
        cv.fill(cone, P.r1)
        cv.fill(cone & (X < CR[0] - 2 - (Y - 44) // 6), P.r0)
        # strata: broken ledges across the cone
        for y in range(52, 98, 5):
            for x in range(0, W, 1):
                if cone[y, x] and hashf(y, x // 4) < 0.55 and (x // 4 + y) % 3:
                    cv.px(x, y + hashi(2, x // 4, y), P.r2)
        cv.fill(rim(cone, 0, -1) & (Y < 60), P.r3)
        # crater mouth
        cv.h(35, 45, 45, P.l2); cv.h(36, 44, 44, P.l3 if pulse > 0.4 else P.l2); cv.h(38, 42, 43, P.l4 if pulse > 0.7 else P.l3)
        cv.px(34, 45, P.l1); cv.px(46, 45, P.l1)
        # lava: a bright core, cooler banks, hot pulses travelling downhill
        for k, pts in enumerate(paths):
            n = len(pts)
            for j, (x, y) in enumerate(pts):
                wdt = 1 if j < n * 0.5 else 2
                cv.h(x - 1, x + wdt, y, P.l0)
                cv.h(x, x + wdt - 1, y, P.l1)
                u = (j / 14.0 - t * 2 + k * 0.31) % 1.0
                c = P.l4 if u < 0.12 else (P.l3 if u < 0.35 else (P.l2 if u < 0.7 else P.l1))
                cv.px(x, y, c)
                if j % 5 == 2:
                    cv.px(x - 2, y, P.r3); cv.px(x + wdt + 1, y + 1, P.r3)
        # lake of fire: crusted plates drifting on bright lava
        cv.fill(rect(0, 97, W - 1, H - 1), P.l1)
        for y in range(99, H):                               # slow currents: bright and dark streaks
            d = y - 97
            dirn = 1 if hashf(y, 40) < 0.5 else -1
            for i in range(3):
                x0 = hashi(40, y, i) + dirn * int(round(t * 40))
                ln = 2 + hashi(4 + d // 5, y, i, 2)
                c = (P.l2, P.l0, P.l3)[(i + y) % 3]
                for x in range(ln):
                    xx = (x0 + x) % 40
                    cv.px(xx, y, c); cv.px(xx + 40, y, c if (y + i) % 2 else P.l2)
        for i, (px_, py_, rx, ry) in enumerate(((14, 103, 6, 1.6), (52, 101, 4, 1.2), (70, 105, 7, 1.8), (33, 108, 9, 2.4),
                                               (58, 113, 8, 2.6), (20, 115, 6, 2.2), (42, 120, 10, 3.0), (5, 110, 4, 1.6))):
            dx = int(round(1.5 * wave(t, 1, i * 0.17)))       # crust plates riding the lava
            m = ell(px_ + dx, py_, rx, ry)
            cv.fill(grow(m) & ~m, P.l3 if (i + f // 8) % 3 else P.l4)
            cv.fill(m, P.r1)
            cv.fill(rim(m, 0, -1), P.r3)
            cv.fill(m & ((X + i) % 5 == 0) & (Y == py_), P.l1)
        for i in range(10):                                   # bubbles of bright lava
            life = (t * 2 + hashf(i, 1)) % 1.0
            x, y = hashi(W, i, 2), 100 + hashi(26, i, 3)
            if life < 0.3:
                cv.h(x, x + 1, y, P.l4 if life < 0.15 else P.l3)
        cv.h(0, W - 1, 97, P.l3); cv.fill((Y == 96) & cone & (X % 3 != 0), P.l0)
        # foreground rocks, rim-lit from the lake
        cv.fill(rocks, P.r0)
        cv.fill(rim(rocks, 0, -1), P.l1 if pulse > 0.5 else P.l0)
        cv.fill(shift(rim(rocks, 0, -1), 0, 1) & rocks & sparse(), P.r3)
        for x, y, hgt in ((5, 108, 10), (74, 112, 13)):     # dead trees
            cv.v(x, y - hgt, y, P.r0)
            cv.px(x - 1, y - hgt + 2, P.r0); cv.px(x - 2, y - hgt + 1, P.r0)
            cv.px(x + 1, y - hgt + 4, P.r0); cv.px(x + 2, y - hgt + 3, P.r0); cv.px(x + 3, y - hgt + 2, P.r0)
        # embers: thrown from the crater on arcs, and rising off the lake
        for i in range(14):
            life = (t + hashf(i, 5)) % 1.0
            vx = (hashf(i, 6) - 0.5) * 44
            x = CR[0] + int(round(vx * life))
            y = CR[1] - 2 - int(round(34 * life - 46 * life * life))
            if y < CR[1] + 30:
                cv.px(x, y, P.l4 if life < 0.25 else (P.l3 if life < 0.5 else (P.l2 if life < 0.75 else P.l1)))
        for i in range(12):
            life = (t + hashf(i, 8)) % 1.0
            x = hashi(W, i, 9) + int(round(2 * math.sin(TAU * (life * 2 + i * 0.1))))
            y = 118 - int(round(life * 40))
            if life < 0.8:
                cv.px(x, y, P.l3 if life < 0.4 else P.l1)
        return cv.a

    return scene
