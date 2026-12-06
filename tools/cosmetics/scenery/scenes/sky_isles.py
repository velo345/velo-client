"""Sky Isles: floating islands in a bright afternoon sky - a windmill cottage on the big one, waterfalls
pouring off the rims into cloud, a small airship crossing. Light: the sun, high on the left."""
from pixkit import *

P = Pal(
    b0="#2f6fd0", b1="#4a8fe6", b2="#72b4f4", b3="#a6d8fb", b4="#d6f0ff",
    c0="#8fb2e0", c1="#c4dcf6", c2="#ffffff",
    g0="#1f6a4a", g1="#35964f", g2="#6cc24a", g3="#b6e35a",
    e0="#3b2a4a", e1="#5c3d52", e2="#8a5a55", e3="#b9825e",
    w0="#3a86d8", w1="#8fd0ff", w2="#eaf8ff",
    rf="#c8433f", rf2="#8e2a3f", wl="#f3e3c0", wl2="#c9a988", dk="#2a2140",
)


def island(cv, cx, top, hw, depth, seed):
    """Grass cap with an overhanging lip, earth tapering to a ragged root underneath."""
    for x in range(cx - hw, cx + hw + 1):
        u = (x - cx) / hw
        d = int(depth * (1 - abs(u) ** 1.6) * (0.7 + 0.5 * hashf(seed, x // 3))) + 2
        lit = x < cx - hw * 0.25
        for k in range(d):
            y = top + 3 + k
            c = P.e2 if lit else P.e1
            if k > d * 0.55:
                c = P.e1 if lit else P.e0
            if hashf(seed, x // 2, k // 3) < 0.22:
                c = P.e3 if lit and k < d * 0.5 else P.e0
            cv.px(x, y, c)
    cap = ell(cx, top + 2, hw + 1.5, 3.2) & (Y >= top) | rect(cx - hw, top + 1, cx + hw, top + 3)
    cv.fill(cap, P.g1)
    cv.fill(rim(cap, 0, -1), P.g2)
    cv.fill(rim(cap, 0, -1) & (X < cx), P.g3)
    cv.fill(rim(cap, 0, 1), P.g0)
    for x in range(cx - hw, cx + hw + 1, 3):                # grass hanging over the lip
        if hashf(seed, x, 7) < 0.6:
            cv.px(x, top + 4, P.g0); cv.px(x, top + 5, P.g0 if hashf(seed, x, 8) < 0.5 else P.e1)


def fall(cv, x, y0, y1, wdt, t, seed):
    """A waterfall: columns of light and dark dashes running down, spreading into mist at the foot."""
    for i in range(wdt):
        for y in range(y0, y1):
            u = (y - int(round(t * 24)) * 1 + hashi(12, seed, i)) % 12
            c = P.w2 if u < 3 else (P.w1 if u < 8 else P.w0)
            if i == wdt - 1 and wdt > 2 and u >= 3:
                c = P.w0
            if y - y0 < 2:
                c = P.w2
            if y > y1 - 6 and (x + i + y) % 2:
                continue
            cv.px(x + i, y, c)
    for k in range(5):
        life = (t * 2 + k / 5) % 1.0
        r = 1 + life * 3
        m = ell(x + wdt / 2 + (k - 2) * 1.5, y1 + life * 2, r + 0.5, r * 0.6 + 0.3)
        cv.fill(m & (checker(k) if life > 0.5 else True), P.c2 if life < 0.6 else P.c1)


def make():
    sky = Canvas(P.b0)
    sky.bands([(0, P.b0), (24, P.b1), (58, P.b2), (96, P.b3)])
    far_clouds = none()
    for cx, cy, w in ((10, 40, 16), (30, 34, 10)):
        far_clouds |= cloud(cx, cy, w, cx)
    mid_clouds = none()
    for cx, cy, w in ((18, 72, 26), (62, 64, 20)):
        mid_clouds |= cloud(cx, cy, w, cx + 3)
    floor = none()
    for cx, cy, w in ((8, 124, 26), (30, 120, 24), (52, 125, 30), (72, 121, 22)):
        floor |= cloud(cx, cy, w, cx + 9)
    floor |= rect(0, 124, W - 1, H - 1)

    def clouds(cv, m, shade=True):
        cv.fill(m, P.c2)
        if shade:
            sh = m & ~shift(m, -1, -2)
            cv.fill(m & shift(m, 0, -3) & ~shift(m, 2, 3) | rim(m, 0, 1), P.c1)
            cv.fill(rim(m, 0, 1) & (X % 2 == 0), P.c0)
            cv.fill(m & (Y > 125), P.c1); cv.fill(m & (Y > 126) & checker(), P.c0)

    def scene(t, f):
        cv = sky.copy()
        # sun glare top left
        for r, lo, hi in ((26, P.b0, P.b1), (17, P.b1, P.b2), (17, P.b0, P.b2), (10, P.b2, P.b4)):
            cv.fill(ell(6, 6, r) & cv.where(lo), hi)
        cv.fill(ell(6, 6, 5), P.c2)
        m = scroll(far_clouds, t, 40)
        cv.fill(m, P.b3); cv.fill(rim(m, 0, -1), P.b4)
        # far islets, hazy, each with a thread of water
        for cx, top, hw, ph in ((64, 30, 5, 0.3), (40, 50, 3, 0.7)):
            yb = top + int(round(wave(t, 1, ph)))
            cv.fill(poly([(cx - hw, yb), (cx + hw, yb), (cx + 1, yb + hw + 3), (cx - 1, yb + hw + 3)]), P.c0)
            cv.h(cx - hw, cx + hw, yb, P.g1); cv.h(cx - hw + 1, cx + hw - 1, yb - 1, P.g2)
            for y in range(yb + 1, yb + 14):
                if (y - int(round(t * 24))) % 4 != 0:
                    cv.px(cx + hw - 1, y, P.b4)
        clouds(cv, scroll(mid_clouds, t, 80))
        # ---- right, smaller island with a tree
        bob2 = int(round(wave(t, 1, 0.4)))
        ix, iy = 62, 86 + bob2
        fall(cv, ix - 7, iy + 4, 120, 3, t, 5)
        island(cv, ix, iy, 10, 16, 9)
        cv.v(ix + 3, iy - 7, iy, P.e1); cv.v(ix + 4, iy - 5, iy, P.e0)
        crown = ell(ix + 3, iy - 11, 6, 5) | ell(ix - 1, iy - 8, 3.5, 3) | ell(ix + 8, iy - 8, 3, 2.6)
        sway = int(round(0.6 * wave(t, 1, 0.2)))
        crown = shift(crown, sway, 0)
        cv.fill(crown, P.g1); cv.fill(crown & ~shift(crown, 2, 2), P.g2); cv.fill(crown & ~shift(crown, 3, 4) & ~shift(crown, -1, 0), P.g3)
        cv.fill(crown & ~shift(crown, -2, -2), P.g0)
        # ---- the main island
        bob = int(round(wave(t, 1, 0.0)))
        ix, iy = 30, 58 + bob
        fall(cv, ix + 11, iy + 4, 118, 4, t, 1)
        fall(cv, ix - 18, iy + 4, 100, 3, t, 2)
        island(cv, ix, iy, 21, 30, 4)
        # pond feeding the falls
        cv.h(ix + 6, ix + 14, iy + 1, P.w1); cv.h(ix + 8, ix + 13, iy + 2, P.w0); cv.px(ix + 9 + f // 6 % 3, iy + 1, P.w2)
        # cottage
        cv.sprite([
            "....RRRRRRR....",
            "...RrRrRrRrR...",
            "..RrRrRrRrRrR..",
            ".RRRRRRRRRRRRR.",
            "..WWWWWwwwwww..",
            "..WWYYWwwDDww..",
            "..WWYYWwwDDww..",
            "..WWWWWwwDDww..",
        ], {"R": P.rf, "r": P.rf2, "W": P.wl, "w": P.wl2, "Y": P.w1, "D": P.e0}, ix - 18, iy - 7)
        # windmill: tower and four sails turning
        tx, ty = ix + 1, iy - 12
        cv.fill(poly([(tx - 2, iy), (tx + 3, iy), (tx + 2, ty - 2), (tx - 1, ty - 2)]), P.wl)
        cv.fill(poly([(tx + 1, iy), (tx + 3, iy), (tx + 2, ty - 2), (tx + 1, ty - 2)]), P.wl2)
        cv.h(tx - 1, tx + 2, ty - 3, P.rf); cv.h(tx, tx + 1, ty - 4, P.rf); cv.px(tx, iy - 1, P.e0); cv.px(tx, iy - 2, P.e0)
        ang = TAU * t / 4 * 1 + TAU / 8                    # a quarter turn per loop looks like a full one
        for k in range(4):
            a = ang + k * TAU / 4
            for r in range(1, 10):
                x = tx + 0.5 + math.cos(a) * r; y = ty + math.sin(a) * r
                cv.px(int(round(x)), int(round(y)), P.dk)
                if r > 3:
                    cv.px(int(round(x - math.sin(a) * 1.2)), int(round(y + math.cos(a) * 1.2)), P.c2)
                    cv.px(int(round(x - math.sin(a) * 2.2)), int(round(y + math.cos(a) * 2.2)), P.c1)
        cv.px(tx, ty, P.rf); cv.px(tx + 1, ty, P.rf)
        # two firs on the left end
        pine(cv, ix + 16, iy + 1, 11, P.g0, P.g1, P.g3, light=-1)
        pine(cv, ix + 19, iy + 2, 7, P.g0, P.g1, P.g3, light=-1)
        # airship crossing behind the mill
        ax = int(round(t * (W + 30))) - 15
        ay = 16 + int(round(1.2 * wave(t, 2)))
        cv.sprite([
            "..aaaaaaaa...",
            ".aAAAAAAAAa..",
            "aAAaAAaAAaAaf",
            ".abbbbbbbba.f",
            "..abbbbbba...",
            "....l..l.....",
            "....gggg.....",
        ], {"a": P.rf2, "A": P.rf, "b": P.rf2, "l": P.dk, "g": P.e2, "f": P.wl}, ax - 6, ay)
        # birds
        for i in range(3):
            x = (int(round(t * W)) + 50 + i * 6) % (W + 8) - 4
            y = 46 + i * 3 + int(round(wave(t, 2, i * 0.3)))
            up_ = (f // 3 + i) % 2
            cv.px(x - 1, y - up_, P.dk); cv.px(x, y, P.dk); cv.px(x + 1, y - up_, P.dk)
        # the cloud sea underneath
        m = scroll(floor, t, 80, 1, -1)
        clouds(cv, m)
        return cv.a

    return scene
