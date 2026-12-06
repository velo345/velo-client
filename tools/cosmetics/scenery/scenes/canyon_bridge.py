"""Canyon Bridge: a rope bridge sags between two red rock walls at sunset - a traveller crossing with a
lantern, the river far below catching the sun, an eagle circling. Light: the sun low in the gap."""
from pixkit import *

P = Pal(
    sk0="#3a2358", sk1="#7a2f6a", sk2="#c2456a", sk3="#f0704e", sk4="#fba24a", sk5="#ffd47a", sun="#fff4c8",
    f0="#6a2a5e", f1="#94386a",
    r0="#2a1230", r1="#4a1a3a", r2="#7a2a3e", r3="#b0452e", r4="#e0742a", r5="#f8a84a",
    g0="#2a3a3a", g1="#4a6a44",
    w0="#3a2a66", w1="#7a4a86", w2="#f0704e", w3="#ffd47a",
    rope="#5a3424", plank="#e8a860", dk="#1a0c20", lamp="#fff0a0",
)
SUN = (37, 52)


def make():
    bg = Canvas(P.sk0)
    bg.bands([(0, P.sk0), (14, P.sk1), (28, P.sk2), (42, P.sk3), (62, P.sk4)], y1=84)
    for r, lo, hi in ((20, P.sk3, P.sk4), (12, P.sk4, P.sk5), (12, P.sk3, P.sk5)):
        bg.fill(ell(SUN[0], SUN[1], r) & bg.where(lo), hi)
    bg.fill(ell(SUN[0], SUN[1], 7), P.sun)
    # far mesas in the haze
    mesa = below(np.array([(72, 72, 70, 70, 70, 70, 71, 74, 76, 76, 76, 73, 72, 72, 72, 72, 74, 77, 78, 78)[(x // 4) % 20] for x in range(W)]))
    bg.fill(mesa & (Y < 96), P.f0)
    bg.fill(rim(mesa, 0, -1), P.f1)
    # canyon walls: stepped profiles, left and right, with the gap between
    lw = np.array([int(round(30 - 3 * math.sin(y / 9.0) - (y > 70) * (y - 70) * 0.10 + hashi(2, y // 3, 1) + (y // 12) % 2 * 2)) for y in range(H)])
    rw = np.array([int(round(51 + 3 * math.sin(y / 11.0 + 1) + (y > 70) * (y - 70) * 0.10 - hashi(2, y // 3, 2) - (y // 14) % 2 * 2)) for y in range(H)])
    left = (X <= lw[:, None]) & (Y >= 44)
    right = (X >= rw[:, None]) & (Y >= 50)
    left |= below(ridge([(0, 38), (10, 40), (22, 43), (31, 45)], 3)) & (X <= lw[:, None]) & (Y < 50)
    right |= below(ridge([(50, 50), (60, 46), (70, 44), (79, 41)], 4)) & (X >= rw[:, None]) & (Y < 56)
    strata = [P.r3, P.r4, P.r3, P.r2, P.r3, P.r2, P.r1, P.r2, P.r1, P.r1, P.r0]

    def walls(cv):
        for wall, sgn in ((left, 1), (right, -1)):
            for k, c in enumerate(strata):
                band = wall & (Y >= 40 + k * 8 + (X // 9) % 2) & (Y < 48 + k * 8 + (X // 9) % 2)
                cv.fill(band, c)
            cv.fill(wall & (Y < 40), P.r3)
            cv.fill(wall & (Y % 8 == 0) & ((X + Y) % 5 != 0), P.r1)                 # ledges between the beds
            cv.fill(wall & (Y > 44) & ((X * 3 + Y // 5 * 7) % 17 == 0) & (Y % 8 > 2), P.r1)   # cracks
            edge = rim(wall, sgn, 0)
            cv.fill(grow(edge, 1) & wall & (Y < 96), P.r5)                        # the faces that look at the sun
            cv.fill(edge & (Y >= 96), P.r4)
            cv.fill(rim(wall, 0, -1), P.r5)
            cv.fill(wall & (X < 8 if sgn > 0 else X > 71) & (Y > 60) & checker(), P.r0)

    walls(bg)
    AX, AY, BX, BY = 29, 77, 52, 79

    def scene(t, f):
        cv = bg.copy()
        # sun bands shimmer across the disc
        for y in range(SUN[1], SUN[1] + 7, 3):
            cv.fill(ell(SUN[0], SUN[1], 7) & (Y == y + (f // 8) % 3) & ~mesa, P.sk5)
        # streak clouds
        bars = ell(10, 20, 11, 1.2) | ell(30, 33, 8, 1.1) | ell(22, 10, 7, 1.0)
        m = scroll(bars, t, 40) & ~left & ~right
        cv.fill(m & (Y < 26), P.sk2); cv.fill(m & (Y >= 26), P.sk4); cv.fill(rim(m, 0, 1), P.sk5)
        # the river at the bottom of the gap
        gap = ~left & ~right & (Y >= 96)
        cv.fill(gap, P.w0)
        cv.fill(gap & (Y < 99), P.w1)
        for y in range(98, H):
            d = y - 98
            if (y + f // 6) % 2 == 0:
                half = 1 + d // 5
                xx = 39 + int(round(1.5 * wave(t, 1, y * 0.11)))
                cv.fill(rect(xx - half, y, xx + half, y) & gap, P.w3 if d < 10 else P.w2)
        for i in range(8):
            life = (t * 2 + hashf(i, 1)) % 1.0
            x, y = 32 + hashi(18, i, 2), 100 + hashi(26, i, 3)
            if life < 0.4 and gap[y, x]:
                cv.h(x, x + 1, y, P.w1)
        # eagle, wide circle
        a = TAU * t
        ex, ey = 40 + int(round(20 * math.cos(a))), 24 + int(round(6 * math.sin(a)))
        wing = (f // 8) % 2
        cv.sprite(["k...k", ".kkk.", "..k.."] if wing else [".....", "kkkkk", "..k.."], {"k": P.dk}, ex - 2, ey)
        # ---- the bridge: two hand ropes and a deck that sags and sways with every step
        sway = wave(t, 2)
        for x in range(AX, BX + 1):
            u = (x - AX) / (BX - AX)
            sag = 4 * u * (1 - u)
            yd = AY + (BY - AY) * u + sag * (3 + 0.6 * sway)
            yr = yd - 5 + sag * 1.2
            y0, y1 = int(round(yd)), int(round(yr))
            cv.px(x, y0, P.plank if x % 2 else P.rope)
            cv.px(x, y0 + 1, P.rope)
            cv.px(x, y1, P.rope)
            if x % 3 == 0:
                cv.v(x, y1, y0, P.rope)
        for px_, py_ in ((AX - 1, AY - 7), (BX + 1, BY - 7)):
            cv.v(px_, py_, py_ + 8, P.dk); cv.px(px_, py_ - 1, P.r5)
        # the traveller walks across once a loop (and steps off behind the rock)
        u = t * 1.3 - 0.15
        if 0 <= u <= 1:
            x = int(round(AX + u * (BX - AX)))
            sag = 4 * u * (1 - u)
            y = int(round(AY + (BY - AY) * u + sag * (3 + 0.6 * sway)))
            step = (f // 4) % 2
            cv.sprite([".h.", "ccc", "ccL", ".c.", "c.c" if step else ".c."], {"h": P.dk, "c": P.dk, "L": P.lamp}, x - 1, y - 5)
            cv.px(x + 2, y - 3, P.sk5)
        # ---- rim plants: a twisted juniper on the left, grass tufts
        cv.v(12, 30, 40, P.r0); cv.px(13, 33, P.r0); cv.px(14, 32, P.r0); cv.px(11, 35, P.r0); cv.px(10, 34, P.r0)
        sw = int(round(0.6 * wave(t, 1)))
        crown = shift(ell(13, 27, 6, 3.2) | ell(8, 31, 4, 2.2) | ell(17, 31, 3.5, 2), sw, 0)
        cv.fill(crown, P.g0); cv.fill(crown & ~shift(crown, -2, 1), P.g1)
        for i, x in enumerate((3, 6, 22, 60, 66, 73, 77)):
            base = 43 if x < 31 else 46
            base = int(np.argmax((left | right)[:, x])) if (left | right)[:, x].any() else base
            for b_ in (-1, 0, 1):
                cv.px(x + b_ + int(round(wave(t, 1, i * 0.1) * 0.6 + b_ * 0.5)), base - 2, P.g1)
                cv.px(x + b_, base - 1, P.g0)
        cv.sprite(["..c..", "c.c.c", "ccccc", "..c..", "..c.."], {"c": P.g0}, 66, 36)       # a cactus on the far rim
        # foreground ledge with dry brush
        ledge = below(ridge([(0, 116), (10, 114), (20, 120), (26, 128)], 5, 0)) & (X < 28) | below(ridge([(56, 128), (62, 121), (72, 116), (79, 113)], 6, 0)) & (X > 54)
        cv.fill(ledge, P.dk); cv.fill(rim(ledge, 0, -1), P.r2)
        # dust motes drifting through the light in the gap
        for i in range(12):
            x = 31 + (hashi(20, i, 5) + int(round(t * 20))) % 20
            y = 56 + (hashi(18, i, 6) + int(round(2 * wave(t, 1, hashf(i, 7))))) % 18
            if not left[y, x] and not right[y, x]:
                cv.px(x, y, P.sk5 if i % 2 else P.sk4)
        return cv.a

    return scene
