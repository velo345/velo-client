"""Alpine Dawn: the sun comes up between two snow peaks over a still lake - firs, a jetty with a rowing
boat, reeds in the foreground. Light: the sun, low and behind the range (faces towards it glow rose)."""
from pixkit import *

P = Pal(
    sk0="#231b4d", sk1="#3b2868", sk2="#63387d", sk3="#9c497e", sk4="#d4646d", sk5="#f0935f", sk6="#fac57a",
    sun="#fff2c2",
    far="#7d5591", m_sh="#33295c", m_md="#4d3d7c", m_lt="#b86689", m_hi="#e58a86",
    sn_lt="#ffd9c0", sn_sh="#8d7ab6",
    t0="#12162e", t1="#1f2b49", t2="#35505f", t3="#6f8a6a",
    wood="#6b4a4f", deep="#2a2a60",
)
SUN = (46, 55)
WATER = 76


def make():
    bg = Canvas(P.sk0)
    bg.bands([(0, P.sk0), (10, P.sk1), (20, P.sk2), (30, P.sk3), (38, P.sk4), (45, P.sk5), (51, P.sk6)])
    # the sun's glow steps the sky up one band at a time
    for r, lo, hi in ((24, P.sk3, P.sk4), (18, P.sk4, P.sk5), (13, P.sk5, P.sk6)):
        bg.fill(ell(SUN[0], SUN[1], r, r * 0.8) & bg.where(lo), hi)
    bg.fill(ell(SUN[0], SUN[1], 8), P.sun)
    sky = bg.copy()

    def land(cv):
        # far range, flat and hazy
        far = below(ridge([(0, 52), (9, 46), (17, 53), (30, 49), (38, 56), (52, 58), (60, 50), (70, 54), (79, 47)], 3))
        cv.fill(far & (Y < 70), P.far)
        cv.fill(rim(far, 0, -1) & (np.abs(X - SUN[0]) < 22), P.m_lt)
        # the two peaks that frame the sun, and a shoulder between the left one and the edge
        peak(cv, 2, 40, 10, 16, 70, P.m_md, P.m_sh, 1, 5, (P.sn_lt, P.sn_sh, 3), (P.m_sh, P.m_md))
        pk1 = peak(cv, 21, 22, 20, 21, 72, P.m_lt, P.m_sh, 1, 11, (P.sn_lt, P.sn_sh, 9), (P.m_md, P.m_md), lean=0.1)
        pk2 = peak(cv, 69, 33, 22, 16, 72, P.m_lt, P.m_sh, -1, 23, (P.sn_lt, P.sn_sh, 6), (P.m_md, P.m_md), lean=0.1)
        # hot rim where the lit faces look straight at the sun
        for m, sgn in ((pk1, 1), (pk2, -1)):
            cv.fill(rim(m, sgn, 0) & (Y < 62) & (Y > 26), P.m_hi)
        # wooded far shore: rows of small firs, the ones near the sun rim-lit
        tops = ridge([(0, 69), (14, 70), (30, 72), (46, 74), (60, 72), (79, 69)], 31, 0)
        cv.fill(below(tops) & (Y < WATER), P.t1)
        x = -1
        while x < W:
            h = 4 + hashi(4, x, 1)
            near = abs(x - SUN[0])
            pine(cv, x, tops[min(W - 1, max(0, x))] + 1, h, P.t1, P.t2 if near < 26 else P.t1, P.t3 if near < 12 else None,
                 light=1 if x < SUN[0] else -1)
            x += 3 + hashi(2, x, 2)
        cv.fill(rect(0, WATER - 2, W - 1, WATER - 1), P.t0)

    land(bg)
    table = water_table([c for c in P.values()], P.deep, 0.42,
                        [P.sk0, P.sk1, P.sk2, P.sk3, P.sk4, P.sk5, P.m_sh, P.m_md, P.t0, P.t1, P.deep, P.far, P.sn_sh, P.m_lt])
    table[P.sun] = P.sk6
    table[P.sk6] = P.sk5
    table[P.sn_lt] = P.m_hi

    # clouds: thin bars lit from underneath
    hi_cloud = none()
    for cx, cy, w in ((12, 14, 20), (31, 8, 10), (33, 24, 13)):
        hi_cloud |= ell(cx, cy, w / 2, 1.2) | ell(cx + 2, cy + 1, w / 3, 1.3) | ell(cx - 3, cy - 1, w / 4, 1.0)
    lo_cloud = none()
    for cx, cy, w in ((6, 36, 9), (15, 41, 6)):
        lo_cloud |= ell(cx, cy, w / 2, 1.1)

    # foreground: the near bank with two big firs, the jetty and the boat
    bank = below(ridge([(0, 103), (10, 104), (22, 108), (34, 115), (44, 122), (52, 128), (79, 128)], 41))
    jetty_y = 110

    def scene(t, f):
        cv = sky.copy()
        stars(cv, f, 16, (0, 0, 79, 17), (P.sk2, P.sn_sh, P.sn_lt), 4)
        # clouds
        m = scroll(hi_cloud, t, 40)
        cv.fill(m & (Y < 12), P.sk2).fill(m & (Y >= 12), P.sk3)
        cv.fill(rim(m, 0, 1) & (Y < 18), P.sk3).fill(rim(m, 0, 1) & (Y >= 18), P.sk5)
        m = scroll(lo_cloud, t, 20)
        cv.fill(m, P.sk3).fill(rim(m, 0, 1), P.sk6)
        # birds, far and small
        for i, (bx, by) in enumerate(((0, 0), (5, 3), (9, -1))):
            x = int(round(t * (W + 16))) - 8 + bx
            y = 27 + by + int(round(1.5 * wave(t, 2, i * 0.2)))
            if (f // 4 + i) % 2:
                cv.px(x - 1, y - 1, P.t0); cv.px(x, y, P.t0); cv.px(x + 1, y - 1, P.t0)
            else:
                cv.px(x - 1, y, P.t0); cv.px(x, y, P.t0); cv.px(x + 1, y, P.t0)
        land(cv)
        # mist lying on the far shore
        for i in range(5):
            x = (i * 19 + int(round(t * 20))) % (W + 12) - 6
            cv.h(x, x + 6 + i % 3 * 2, WATER - 2 - i % 2, P.far)
        # ---- the lake
        reflect(cv, WATER, H - WATER, t, table, amp=1.5, squash=1.9)
        cv.h(0, W - 1, WATER, P.t0)
        # the sun's path on the water: broken bars that widen towards us and shuffle
        for y in range(WATER + 2, WATER + 30):
            d = y - WATER
            if (y + f // 6) % 2:
                continue
            half = min(7, 2 + d // 5) + hashi(3, y, (f // 6 + y) % 8)
            x = SUN[0] + int(round(1.2 * wave(t, 1, y * 0.13))) + hashi(3, y, 77) - 1
            c = P.sun if d < 9 else (P.sk6 if d < 22 else P.sk5)
            cv.h(x - half, x + half, y, c)
            if d > 6:
                cv.px(x - half - 2, y, c); cv.px(x + half + 2 + d % 2, y, c)
        glints(cv, t, f, 14, (0, WATER + 3, 79, WATER + 30), P.sk3, 7)
        glints(cv, t, f, 8, (26, WATER + 3, 66, WATER + 26), P.sk5, 9)
        # ---- foreground
        bob = int(round(0.6 * wave(t, 1, 0.1)))
        # jetty: deck, posts, their dark reflections
        cv.h(50, 79, jetty_y, P.wood); cv.h(50, 79, jetty_y + 1, P.t0)
        for x in (52, 62, 72):
            cv.v(x, jetty_y - 2, jetty_y + 6, P.t0)
            cv.px(x, jetty_y - 2, P.wood)
            for k in range(3):
                cv.px(x + int(round(wave(t, 1, k * 0.3))), jetty_y + 8 + k * 2, P.t0)
        cv.px(51, jetty_y, P.m_hi); cv.px(61, jetty_y, P.m_hi)
        # lantern on the end post
        glow = flick(f, [1, 1, 0, 1, 1, 1, 0, 1, 1, 0, 1, 1])
        cv.v(52, jetty_y - 6, jetty_y - 3, P.t0)
        cv.px(52, jetty_y - 5, P.sun if glow else P.sk6); cv.px(52, jetty_y - 4, P.sk6 if glow else P.sk5)
        # rowing boat, tied up
        by = jetty_y + 4 + bob
        cv.sprite(["a.........a",
                   "bwwwwwwwwwb",
                   ".bbbbbbbbb."], {"a": P.wood, "w": P.m_hi, "b": P.t0}, 36, by - 1)
        cv.h(37, 45, by + 2, P.t1)
        cv.px(47, by - 1, P.t0); cv.px(48, by - 2, P.t0); cv.px(49, by - 2, P.t0); cv.px(50, jetty_y - 1, P.t0)
        # the bank
        cv.fill(bank, P.t0)
        cv.fill(rim(bank, 0, -1) & (X % 3 != 1), P.t1)
        for x, base, h in ((27, 110, 22), (4, 106, 44), (16, 108, 58)):
            pine(cv, x, base, h, P.t0, P.t1, P.t2, light=1)
        # reeds, swaying from the root
        for i, x in enumerate((57, 60, 64, 67, 71, 75, 78)):
            hgt = 9 + hashi(8, i, 3)
            lean = wave(t, 1, 0.07 * i)
            for k in range(hgt):
                xx = x + int(round(lean * (k / hgt) ** 2 * 2.2))
                cv.px(xx, H - 1 - k, P.t0)
            if i % 2 == 0:
                xx = x + int(round(lean * 2.2))
                cv.v(xx, H - hgt - 3, H - hgt, P.wood)
        return cv.a

    return scene
