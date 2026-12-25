"""Orbital View: a station's observation window over a blue planet - clouds and continents turning past,
the terminator and a thin bright atmosphere, a moon, a shuttle docking, console lights blinking on the
frame. Light: the sun off to the right (lit limb, long night side)."""
from pixkit import *

P = Pal(
    sp="#07081a", sp2="#101233", st0="#4a4f86", st1="#a3a8d8", st2="#ffffff",
    o0="#0c1a4a", o1="#123a86", o2="#1c66c0", o3="#3f9ae6",
    ld0="#16402e", ld1="#2f7a3c", ld2="#7fb24a", ld3="#d9c27a",
    cl0="#3a5a9a", cl1="#a8c8ee", cl2="#ffffff",
    at="#7fe0ff", at2="#c8f6ff",
    nt="#090f2c", nt2="#0e1a44", city="#ffc24a",
    h0="#14151f", h1="#252838", h2="#3a4057", h3="#5d6885", h4="#93a2bd",
    led_r="#ff4a4a", led_g="#4aff9a", led_a="#ffb02e", mn="#8c8ca8", mn2="#c9c9dd", mn3="#55557a",
)
PC = (30, 104)      # planet centre (mostly below the window)
PR = 62


def make():
    # the planet's surface as a strip that scrolls: continents and clouds, hand-laid blobs on a 160 px loop
    LW = 56             # the stretch of surface that passes the window in one loop
    S = 160             # texture pixels across the visible hemisphere
    land = np.zeros((H, LW), bool)
    cloud_ = np.zeros((H, LW), bool)
    yy, xx = np.mgrid[0:H, 0:LW]

    def blob(arr, cx, cy, rx, ry):
        for dx in (-LW, 0, LW):
            arr |= ((xx - cx - dx) / rx) ** 2 + ((yy - cy) / ry) ** 2 <= 1

    for cx, cy, rx, ry in ((10, 60, 9, 8), (17, 71, 7, 9), (6, 70, 5, 4), (34, 57, 8, 4), (43, 68, 10, 7), (38, 74, 5, 6),
                           (29, 84, 6, 4), (51, 86, 5, 4), (24, 52, 4, 2)):
        blob(land, cx, cy, rx, ry)
    for cx, cy, rx, ry in ((6, 54, 9, 1.8), (25, 65, 8, 1.6), (41, 61, 10, 2.2), (13, 80, 9, 1.8), (49, 76, 7, 1.6), (31, 74, 4, 2.6),
                           (34, 76, 3, 2), (52, 56, 5, 1.4), (20, 90, 8, 1.6)):
        blob(cloud_, cx, cy, rx, ry)
    disc = ell(*PC, PR)
    # per-pixel longitude/latitude lookup on the sphere (so features bunch up towards the limb)
    dx = (X - PC[0]) / PR
    dy = (Y - PC[1]) / PR
    z = np.sqrt(np.clip(1 - dx * dx - dy * dy, 0, 1))
    lon = np.arctan2(dx, z) / math.pi          # -0.5 .. 0.5
    lat = np.clip(48 + (dy + 1) * 34, 0, H - 1).astype(int)
    # sunlight from the upper right
    sun = dx * 0.55 - dy * 0.62 + z * 0.56
    window = rect(8, 8, 71, 119)
    corner = none()
    for cx, cy in ((14, 14), (65, 14), (14, 113), (65, 113)):
        corner |= ell(cx, cy, 6.5)
    window = (rect(14, 8, 65, 119) | rect(8, 14, 71, 113) | corner)

    def scene(t, f):
        cv = Canvas(P.sp)
        cv.fill((Y > 30) & (X + Y > 70) & sparse(), P.sp2)
        stars(cv, f, 60, (8, 8, 71, 119), (P.st0, P.st1, P.st2), 3)
        # the moon, small, half lit
        m = ell(22, 26, 4.5)
        cv.fill(m, P.mn); cv.fill(m & ~shift(m, -2, 1), P.mn2); cv.fill(m & ~shift(m, 3, -2), P.mn3); cv.px(21, 27, P.mn3); cv.px(23, 24, P.mn3)
        # ---- planet
        off = int(round(t * LW))
        col_ = ((lon * S).astype(int) + off) % LW
        is_land = land[lat, col_] & disc
        is_cloud = cloud_[np.clip(lat - 1, 0, H - 1), (col_ + off // 1 * 0) % LW] & disc
        day = sun > 0.02
        dusk = (sun > -0.14) & ~day
        cv.fill(disc, P.nt)
        cv.fill(disc & dusk, P.o0)
        cv.fill(disc & day, P.o1)
        cv.fill(disc & (sun > 0.3), P.o2)
        cv.fill(disc & (sun > 0.3) & (sun < 0.36) & checker(), P.o1)
        cv.fill(disc & (sun > 0.62), P.o3)
        cv.fill(disc & (sun > 0.62) & (sun < 0.68) & checker(), P.o2)
        cv.fill(is_land & day, P.ld1)
        cv.fill(is_land & day & shift(is_land, 0, 2) & shift(is_land, -2, 0) & (sun > 0.25), P.ld2)
        cv.fill(is_land & day & shift(is_land, 0, 5) & shift(is_land, 0, -4) & shift(is_land, -7, 0) & shift(is_land, 6, 0) & (sun > 0.4), P.ld3)
        cv.fill(is_land & day & ~shift(is_land, 0, -1), P.ld0)
        cv.fill(is_land & dusk, P.ld0)
        cv.fill(is_land & ~day & ~dusk, P.nt2)
        # city lights on the night side
        lights = is_land & ~day & ~dusk & (((col_ * 7 + lat * 13) % 23) == 0)
        cv.fill(lights, P.city)
        cv.fill(is_cloud & day, P.cl1)
        cv.fill(is_cloud & day & (sun > 0.3) & shift(is_cloud, 0, 1), P.cl2)
        cv.fill(is_cloud & dusk, P.cl0)
        # atmosphere: a thin bright line on the lit limb
        limb = disc & ~shift(disc, 0, 1) | disc & ~shift(disc, -1, 0)
        cv.fill(limb & (sun > -0.1), P.at)
        cv.fill(grow(disc, 1) & ~disc & (dx * 0.55 - dy * 0.62 > 0.35), P.o1)
        cv.fill(limb & (dx * 0.55 - dy * 0.62 > 0.6), P.at2)
        # ---- shuttle sliding in to dock (comes in, holds, the loop restarts behind the frame)
        k = ease(min(1.0, t / 0.8))
        sx, sy = int(round(84 - 30 * k)), int(round(30 + 14 * k))
        cv.sprite([
            "......ww....",
            "bbwwwwwwwwc.",
            "bwwwwWWwwwwc",
            "bbwwwwwwwwc.",
            "......ww....",
        ], {"w": P.h4, "W": P.o3, "c": P.h3, "b": P.h2}, sx, sy, flip=True)
        if t < 0.8 and (f // 2) % 2:
            cv.px(sx + 12, sy + 2, P.led_a); cv.px(sx + 13, sy + 2, P.city)
        cv.px(sx + 5, sy, P.led_r if (f // 6) % 2 else P.h2)
        # station arm with a dish at the lower left, turning its beacon
        cv.fill(poly([(8, 96), (26, 88), (27, 90), (8, 100)]), P.h2); cv.fill(line(8, 96, 26, 88), P.h3)
        cv.fill(ell(28, 87, 4, 4) & ~ell(30, 85, 4, 4), P.h4)
        cv.px(27, 88, P.led_r if (f // 8) % 3 == 0 else P.h1)
        # ---- window frame: riveted hull, bevelled inner edge, console strip
        cv.fill(~window, P.h1)
        edge = grow(window, 1) & ~window
        cv.fill(edge, P.h0)
        edge2 = grow(window, 2) & ~grow(window, 1)
        cv.fill(edge2 & ((Y < 64) | (X < 20)), P.h3)
        cv.fill(edge2 & ~((Y < 64) | (X < 20)), P.h2)
        cv.fill(edge2 & (Y < 12) & (X < 40), P.h4)
        for i in range(0, 13):                              # rivets
            for x, y in ((3, 6 + i * 10), (76, 6 + i * 10)):
                cv.px(x, y, P.h3); cv.px(x, y + 1, P.h0)
        for i in range(0, 8):
            for x, y in ((6 + i * 10, 3), (6 + i * 10, 124)):
                cv.px(x, y, P.h3); cv.px(x, y + 1, P.h0)
        cv.fill(rect(0, 0, W - 1, 0) | rect(0, 0, 0, H - 1), P.h2)
        cv.fill(rect(0, H - 1, W - 1, H - 1) | rect(W - 1, 0, W - 1, H - 1), P.h0)
        # glass reflection: two faint diagonal bars
        gl = window & ((X + Y) % 64 < 3) & (X + Y < 80) & (X + Y > 30)
        cv.fill(gl & cv.where(P.sp), P.sp2)
        # console lights along the bottom rail, a scanning one
        for i in range(8):
            x = 22 + i * 5
            on = (f // 6 + i) % 8
            c = P.led_g if on < 5 else P.h0
            if i in (2, 6):
                c = P.led_a if (f // 12 + i) % 2 else P.h0
            if i == 7:
                c = P.led_r if (f // 4) % 2 else P.h0
            cv.px(x, 123, c); cv.px(x + 1, 123, c)
        return cv.a

    return scene
