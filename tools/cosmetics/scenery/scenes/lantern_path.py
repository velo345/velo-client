"""Lantern Path: an autumn wood at dusk - a path winds between old trunks to a far clearing, one iron
lantern burns at the bend, leaves spin down, mist hangs low. Light: the lantern (warm pool on the path)
against the last light between the trees."""
from pixkit import *

P = Pal(
    s0="#3a1f3f", s1="#6a2f48", s2="#a8463f", s3="#e0763a", s4="#f7b455", s5="#ffe6a0",
    b0="#150f1e", b1="#241626", b2="#3a2030", b3="#5a2f38",
    l0="#5c1d2a", l1="#9a2f26", l2="#d4571f", l3="#f29a2a", l4="#ffd34a",
    g0="#1a1a22", g1="#2c2a2c", g2="#4a3a34", g3="#7a5a40", g4="#b08850",
    mi="#8a4a55",
    la="#ffb02e", la2="#fff3b0",
)
LAMP = (27, 84)


def make():
    bg = Canvas(P.s0)
    # the clearing at the end of the path: last light, banded
    bg.bands([(0, P.s1), (22, P.s2), (38, P.s3), (52, P.s4), (62, P.s5)], y1=80)
    for r, lo, hi in ((16, P.s4, P.s5), (24, P.s3, P.s4), (33, P.s2, P.s3)):
        bg.fill(ell(46, 66, r, r * 1.3) & bg.where(lo), hi)

    def trunk(cv, x, wdt, top, base, cols, lean=0.0, seed=0, lit=1):
        for y in range(top, base + 1):
            u = (y - top) / max(1, base - top)
            xx = x + int(round(lean * (1 - u) * 6))
            w2 = wdt + int(u * u * 2.5)
            cv.h(xx, xx + w2 - 1, y, cols[1])
            cv.px(xx if lit < 0 else xx + w2 - 1, y, cols[0])
            if w2 > 2:
                cv.px(xx + w2 - 1 if lit < 0 else xx, y, cols[2])
            if w2 > 3 and hashf(seed, y // 3) < 0.35:
                cv.px(xx + 1 + hashi(max(1, w2 - 2), seed, y // 3, 1), y, cols[0])

    def foliage(cv, blobs, ramp, sway=0):
        m = none()
        for i, (cx, cy, rx, ry) in enumerate(blobs):
            m |= ell(cx + (sway if i % 2 else 0), cy, rx, ry)
        cv.fill(m, ramp[1])
        cv.fill(m & ~shift(m, 0, -2) & ~shift(m, 2, -1), ramp[0])
        hi = none()
        for i, (cx, cy, rx, ry) in enumerate(blobs):
            hi |= ell(cx + (sway if i % 2 else 0) + 1.5, cy - ry * 0.3, rx * 0.6, ry * 0.5)
        cv.fill(hi & m, ramp[2])
        cv.fill(hi & m & scatter(0.2, 3) & ~shift(scatter(0.2, 3), 1, 0), ramp[3])
        cv.fill(m & ~hi & scatter(0.12, 4), ramp[2])
        cv.fill(hi & m & scatter(0.1, 5), ramp[1])
        return m

    # distant trunks against the glow
    for x, wdt in ((29, 1), (34, 3), (43, 1), (55, 2), (61, 1), (23, 2), (49, 1)):
        trunk(bg, x, wdt, 0, 78, (P.s1, P.s1, P.s1))
    far_leaf = [(28, 22, 9, 6), (44, 14, 10, 6), (60, 24, 9, 6), (36, 34, 6, 4), (54, 38, 6, 3.5), (46, 30, 5, 3)]
    foliage(bg, far_leaf, (P.s1, P.s2, P.s3, P.s4))
    # ground: leaf litter either side, the path narrowing to the clearing
    ground = rect(0, 76, W - 1, H - 1)
    bg.fill(ground, P.b2)
    path = none()
    for y in range(76, H):
        u = (y - 76) / (H - 76)
        cx = 46 - 14 * math.sin(u * 2.6) * (0.4 + u)
        half = 2 + u * u * 20 + u * 5
        path |= (Y == y) & (X >= cx - half) & (X <= cx + half)
    bg.fill(path, P.g2)
    bg.fill(path & ~shift(path, 2, 0), P.g1)
    bg.fill(rim(path, 1, 0), P.g3)
    for i in range(60):                                       # stones and ruts on the path
        x, y = hashi(W, i, 1), 78 + hashi(50, i, 2)
        if path[y, x] and path[y, min(W - 1, x + 2)]:
            bg.h(x, x + 1 + (y > 100), y, P.g1 if i % 3 else P.g3)
    for i in range(150):                                      # fallen leaves on the verges, denser near us
        x, y = hashi(W, i, 3), 77 + hashi(51, i, 4)
        if not path[y, x]:
            bg.px(x, y, (P.l0, P.l1, P.l2, P.b3, P.l1)[i % 5])
            if y > 104 and i % 2:
                bg.px(x + 1, y, (P.l1, P.l2, P.l3)[i % 3])
    mid_leaf_l = [(10, 30, 13, 9), (2, 46, 9, 8), (20, 44, 10, 6), (14, 16, 12, 8), (24, 58, 7, 4)]
    mid_leaf_r = [(70, 26, 12, 9), (78, 44, 8, 8), (62, 44, 9, 6), (68, 12, 11, 7), (58, 56, 6, 4)]
    top_leaf = [(8, 2, 14, 7), (30, 0, 12, 5), (52, 1, 12, 5), (74, 2, 12, 7), (40, 6, 8, 3)]

    def scene(t, f):
        cv = bg.copy()
        sway = int(round(0.7 * wave(t, 1)))
        # rays of last light through the trunks (they breathe a little)
        on = flick(f, [1] * 20 + [0] * 4)
        # middle trees
        trunk(cv, 16, 4, 0, 92, (P.b0, P.b2, P.b3), 0.3, 1)
        trunk(cv, 66, 4, 0, 90, (P.b0, P.b2, P.b3), -0.3, 2, -1)
        cv.fill(poly([(18, 40), (26, 34), (27, 35), (19, 43)]), P.b2)      # boughs
        cv.fill(poly([(66, 38), (58, 30), (57, 31), (65, 41)]), P.b2)
        foliage(cv, mid_leaf_l, (P.l0, P.l1, P.l2, P.l3), sway)
        foliage(cv, mid_leaf_r, (P.l0, P.l1, P.l2, P.l3), -sway)
        # low mist over the path, two bars sliding against each other
        for i in range(6):
            x = (i * 17 + int(round(t * 40)) * (1 if i % 2 else -1)) % (W + 20) - 10
            y = 79 + (i * 5) % 9
            cv.fill(rect(x, y, x + 9 + i % 3 * 3, y) & ~cv.where(P.b0), P.mi)
        # ---- lantern post at the bend
        lx, ly = LAMP
        fl = flick(f, [2, 2, 1, 2, 2, 2, 1, 2, 0, 2, 2, 1, 2, 2, 2, 2])
        # warm pool on the ground and up the near trunk
        r = 15 + fl
        pool = ell(lx + 6, ly + 20, r, r * 0.42) & ground
        cv.fill(pool & cv.where(P.g2), P.g3); cv.fill(pool & cv.where(P.g1), P.g2); cv.fill(pool & cv.where(P.b2), P.b3)
        pool2 = ell(lx + 4, ly + 19, r * 0.55, r * 0.22) & ground
        cv.fill(pool2 & cv.where(P.g3), P.g4)
        cv.v(lx, ly, ly + 18, P.g0); cv.v(lx + 1, ly + 2, ly + 18, P.g1)
        cv.h(lx - 1, lx + 2, ly + 18, P.g0)
        cv.h(lx, lx + 5, ly, P.g0); cv.px(lx + 5, ly + 1, P.g0)              # arm
        cv.sprite([
            ".kkk.",
            "kkkkk",
            "kLWLk",
            "kLWLk",
            "kLLLk",
            ".kkk.",
        ], {"k": P.g0, "L": P.la if fl else P.l3, "W": P.la2 if fl == 2 else P.la}, lx + 3, ly + 2)
        halo = ell(lx + 5, ly + 5, 6 + (fl == 2), 6 + (fl == 2)) & ~rect(lx + 3, ly + 2, lx + 7, ly + 7)
        cv.fill(halo & checker() & ~cv.where(P.g0), P.l3)
        cv.fill(ell(lx + 5, ly + 5, 4, 4) & ~rect(lx + 3, ly + 2, lx + 7, ly + 7) & ~cv.where(P.g0), P.la)
        # moths
        for i in range(3):
            a = TAU * (t * (2 if i else 1) + i / 3)
            cv.px(lx + 5 + int(round(6 * math.cos(a))), ly + 5 + int(round(4 * math.sin(a * 2 if i == 1 else a))), P.s5)
        # ---- near trees framing the picture
        trunk(cv, 0, 7, 0, H - 1, (P.b0, P.b1, P.b2), 0.0, 5)
        trunk(cv, 72, 8, 0, H - 1, (P.b0, P.b1, P.b2), 0.0, 6, -1)
        cv.fill(poly([(72, 60), (60, 50), (59, 52), (72, 66)]), P.b1)
        cv.fill(poly([(7, 70), (15, 63), (16, 65), (7, 75)]), P.b1)
        foliage(cv, top_leaf, (P.b3, P.l0, P.l1, P.l2), sway)
        # roots, ferns and mushrooms at the foot
        cv.fill(poly([(0, 120), (12, 118), (18, 124), (20, 128), (0, 128)]), P.b0)
        cv.fill(poly([(79, 118), (66, 116), (60, 123), (58, 128), (79, 128)]), P.b0)
        for i, x in enumerate((10, 14, 62, 67)):
            cv.sprite([".rrr.", "rRrRr", "..s..", "..s.."], {"r": P.l1, "R": P.s5, "s": P.g4}, x, 118 + i % 2 * 3)
        for i, x in enumerate((22, 26, 54, 50)):
            for b_ in (-1, 0, 1):
                lean = wave(t, 1, i * 0.1) * 0.5 + b_
                for k in range(6):
                    cv.px(x + int(round(lean * k * 0.5)), 127 - k, P.b0 if k < 4 else P.b3)
        # ---- falling leaves: each one drifts, rocks and flips between two colours
        for i in range(22):
            sp = 1 + i % 2
            ph = hashf(i, 5)
            y = (hashi(H, i, 6) + int(round(t * H * sp))) % H
            x = (hashi(W, i, 7) + int(round(3 * wave(t, 1 + i % 2, ph))) + int(round(t * W)) * (i % 3 == 0)) % W
            flip = int(t * 8 + ph * 8) % 2
            c = (P.l3, P.l2, P.l4)[i % 3]
            cv.px(x, y, c)
            if flip:
                cv.px(x + 1, y, c)
            else:
                cv.px(x, y + 1, (P.l1, P.l1, P.l3)[i % 3])
        return cv.a

    return scene
