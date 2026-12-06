"""Moonlit Pagoda: a three-storey pagoda at the top of mossy stone steps, under a cherry tree in full bloom,
a big pale moon behind its spire - paper lanterns sway on a line, petals fall. Light: the moon (cool, from
the left) and the lanterns and windows (warm)."""
from pixkit import *

P = Pal(
    k0="#16203f", k1="#1f3358", k2="#2c4b72", k3="#467a8c", k4="#7fb0a2",
    mo="#fdf3d8", mo2="#e6d6b8", mo3="#bfae9c",
    hz="#33506e", hz2="#27405f",
    v0="#5a1626", v1="#9c2230", v2="#d6402f", v3="#f2784a",
    p0="#8a3566", p1="#c95a8b", p2="#f092b0", p3="#ffc9d6", p4="#fff0f0",
    tr0="#241826", tr1="#3d2530", tr2="#5e3a3c",
    st0="#232a44", st1="#39435f", st2="#5b6a82", st3="#8c9cab",
    ms="#2f5d4f", ms2="#4b8a5c",
    la="#ffb347", la2="#fff0a8",
)
MOON = (50, 32)


def make():
    sky = Canvas(P.k0)
    sky.bands([(0, P.k0), (20, P.k1), (44, P.k2), (62, P.k3)])
    for r, lo, hi in ((27, P.k0, P.k1), (27, P.k1, P.k2), (21, P.k2, P.k3)):
        sky.fill(ell(*MOON, r) & sky.where(lo), hi)
    sky.fill(ell(*MOON, 15), P.mo)
    for cx, cy, r in ((49, 25, 3), (58, 34, 4), (60, 22, 2), (50, 37, 2.2), (45, 31, 1.5)):   # maria
        sky.fill(ell(cx, cy, r, r * 0.85) & ell(*MOON, 15), P.mo2)
    sky.fill(ell(*MOON, 15) & ~ell(MOON[0] - 2, MOON[1] - 2, 15), P.mo3)
    # far hills and a pagoda in the haze
    h1 = below(ridge([(0, 60), (14, 54), (30, 62), (48, 57), (64, 63), (79, 56)], 3))
    h2 = below(ridge([(0, 70), (20, 66), (40, 72), (60, 68), (79, 72)], 4))
    # the tree: trunk leaning in from the left, boughs over the gate
    trunk = poly([(0, 96), (9, 96), (11, 80), (15, 66), (22, 54), (30, 46), (27, 44), (18, 52), (11, 62), (6, 76), (0, 84)])
    trunk |= poly([(13, 68), (24, 62), (36, 60), (36, 58), (23, 59), (14, 64)])
    trunk |= poly([(20, 55), (22, 40), (26, 30), (24, 30), (19, 42), (17, 54)])
    blobs = [(10, 34, 13, 9), (26, 24, 14, 9), (42, 30, 11, 7), (30, 40, 12, 6), (8, 50, 9, 6), (46, 44, 8, 5),
             (16, 14, 11, 7), (38, 14, 9, 6), (54, 50, 6, 3.5), (2, 22, 8, 8)]

    def canopy(sway):
        m = none()
        for i, (cx, cy, rx, ry) in enumerate(blobs):
            m |= ell(cx + (sway if i % 2 else 0), cy, rx, ry)
        return m

    steps_top, steps_bot = 92, 128

    def scene(t, f):
        cv = sky.copy()
        stars(cv, f, 22, (0, 0, 79, 40), (P.k2, P.k3, P.mo), 8, avoid=ell(*MOON, 17))
        # thin cloud bars sliding across the moon
        bars = none()
        for cx, cy, w in ((10, 26, 22), (30, 36, 16)):
            bars |= ell(cx, cy, w / 2, 1.1)
        m = scroll(bars, t, 40)
        cv.fill(m & cv.where(P.mo), P.mo2); cv.fill(m & cv.where(P.k3), P.k4); cv.fill(m & cv.where(P.k2), P.k3)
        cv.fill(h1, P.hz)
        cv.fill(rim(h1, 0, -1), P.k3)
        cv.fill(h2, P.hz2)
        # ground and the stair: treads in perspective, wider towards us
        cv.fill(rect(0, 88, W - 1, H - 1), P.st0)
        n = 9
        for k in range(n):
            y0 = steps_top + int((k / n) ** 1.25 * (steps_bot - steps_top))
            y1 = steps_top + int(((k + 1) / n) ** 1.25 * (steps_bot - steps_top))
            half = 13 + int(k * 3.4)
            cx = 46 - k // 2
            cv.fill(rect(cx - half, y0, cx + half, y1), P.st1)
            cv.h(cx - half, cx + half, y0, P.st3); cv.h(cx - half, cx + half, y0 + 1, P.st2)
            for x in range(cx - half, cx + half, 5 + k):
                cv.px(x + hashi(3, k, x), y0 + 1, P.st1)
            for x in range(cx - half, cx + half + 1):
                if hashf(k, x // 3, 5) < 0.2:
                    cv.px(x, y0, P.ms2); cv.px(x, y0 + 1, P.ms)
            cv.px(cx - half, y0, P.ms); cv.px(cx + half, y0, P.ms)
        # moss banks either side
        for sgn, x0 in ((-1, 0), (1, W - 1)):
            bank = below(ridge([(0, 90), (16, 92), (22, 106), (24, 128)] if sgn < 0 else [(66, 128), (69, 106), (73, 94), (79, 91)], 6)) & ((X < 25) if sgn < 0 else (X > 65))
            cv.fill(bank, P.ms); cv.fill(rim(bank, 0, -1), P.ms2)
            cv.fill(bank & ((X * 5 + Y * 3) % 13 == 0) & (Y > 94), P.ms2)
        # ---- pagoda: three storeys, each roof wider than the walls under it, eaves turned up
        gx = 48
        fl = flick(f, [2, 2, 2, 1, 2, 2, 2, 2, 1, 2, 2, 0, 2, 2, 2, 2])
        cv.fill(rect(gx - 13, 91, gx + 13, 93), P.st2); cv.h(gx - 13, gx + 13, 91, P.st3)
        y = 90
        for k in range(3):
            half = 9 - 2 * k
            top = y - 6
            cv.fill(rect(gx - half, top, gx + half, y), P.v1)                 # wall
            cv.fill(rect(gx - half, top, gx - half + 1, y), P.v2)             # moon-side post
            cv.v(gx + half, top, y, P.v0)
            cv.h(gx - half, gx + half, y, P.v0)
            for wx in ((-4, 3) if k < 2 else (-1,)):                           # paper windows, lit
                wx0 = gx + wx - (1 if k == 0 else 0)
                cv.fill(rect(wx0, top + 2, wx0 + 1 + (k == 0), top + 4), P.la if fl else P.v3)
                cv.px(wx0, top + 2, P.la2 if fl == 2 else P.la)
            if k == 0:
                cv.fill(rect(gx - 1, top + 2, gx + 1, y), P.tr0)               # door
            # roof: slate tiles, lit along the upper edge, tips lifted
            rh = 14 - 3 * k
            ry = top - 1
            for j in range(4):
                w2 = rh - j * 2 - (1 if j == 3 else 0)
                cv.h(gx - w2, gx + w2, ry - j, P.st2 if j else P.st0)
            cv.h(gx - rh + 6, gx + rh - 8, ry - 3, P.st3)
            cv.h(gx - rh + 2, gx - 2, ry - 2, P.st2)
            cv.px(gx - rh - 1, ry - 1, P.st1); cv.px(gx + rh + 1, ry - 1, P.st1)
            cv.px(gx - rh - 2, ry - 2, P.st2); cv.px(gx + rh + 2, ry - 2, P.st0)
            for x in range(gx - rh + 1, gx + rh, 3):
                cv.px(x, ry, P.v0)                                            # rafter ends under the eave
            y = ry - 4
        cv.v(gx, y - 8, y, P.st1); cv.px(gx, y - 9, P.la)                      # spire
        for j in (2, 4, 6):
            cv.h(gx - 1, gx + 1, y - j, P.st2)
        # ---- paper lanterns on a line from the tree to the eave, swinging a little
        pts = []
        for i in range(0, 21):
            u = i / 20
            lx_, ly_ = 13 + u * 21, 68 + u * 12 + 16 * u * (1 - u)
            cv.px(int(round(lx_)), int(round(ly_)), P.tr0)
            if i in (4, 9, 14):
                pts.append((int(round(lx_)), int(round(ly_))))
        for i, (lx_, ly_) in enumerate(pts):
            sw = int(round(0.7 * wave(t, 1, i * 0.18)))
            on = flick(f + i * 5, [1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 0, 1])
            cv.sprite([".k.", "rRr", "RYR", "rRr", ".k."], {"k": P.tr0, "r": P.v1, "R": P.v2 if on else P.v1, "Y": P.la2 if on else P.la}, lx_ - 1 + sw, ly_ + 1)
            if on:
                cv.px(lx_ - 2 + sw, ly_ + 3, P.v3); cv.px(lx_ + 2 + sw, ly_ + 3, P.v3)
        # a stone basin by the steps, the moon in its water
        cv.sprite(["sSSSSSs", "swwWwws", ".sssss.", "..sss.."], {"s": P.st2, "S": P.st3, "w": P.k2, "W": P.mo if (f // 12) % 2 else P.mo2}, 64, 96)
        # ---- cherry tree
        cv.fill(trunk, P.tr1)
        cv.fill(trunk & ~shift(trunk, -1, 0), P.tr2)
        cv.fill(trunk & ~shift(trunk, 2, 0), P.tr0)
        sway = int(round(0.7 * wave(t, 1)))
        c = canopy(sway)
        cv.fill(c, P.p1)
        cv.fill(c & ~shift(c, -2, -3), P.p0)                          # underside in shadow
        hi = none()
        for i, (cx, cy, rx, ry) in enumerate(blobs):                  # each clump lit from the moon side
            hi |= ell(cx + (sway if i % 2 else 0) + 2, cy - 2, rx * 0.72, ry * 0.62)
        cv.fill(hi & c, P.p2)
        hi2 = none()
        for i, (cx, cy, rx, ry) in enumerate(blobs):
            hi2 |= ell(cx + (sway if i % 2 else 0) + 3, cy - 3, rx * 0.4, ry * 0.32)
        cv.fill(hi2 & c, P.p3)
        cv.fill(hi2 & c & scatter(0.3, 6), P.p4)
        cv.fill(hi & ~hi2 & c & scatter(0.12, 7), P.p3)
        cv.fill(c & ~hi & scatter(0.1, 2), P.p2)             # single blossoms in the shade
        cv.fill(rim(c, 0, 1) & (X % 3 == 0), P.p0)
        # ---- petals: slow diagonal fall with a flutter
        for i in range(26):
            sp = 1 + i % 2
            ph = hashf(i, 1)
            y = (hashi(H, i, 2) + int(round(t * H * sp))) % H
            x = (hashi(W, i, 3) + int(round(t * W)) + int(round(2 * wave(t, 2, ph)))) % W
            cv.px(x, y, P.p3 if i % 3 else P.p4)
            if i % 4 == 0 and int((t * 8 + ph * 8)) % 2:
                cv.px(x + 1, y, P.p2)
        return cv.a

    return scene
