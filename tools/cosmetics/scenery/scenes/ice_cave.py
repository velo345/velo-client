"""Ice Cave: inside a glacier, looking out - icicles drip, the frozen lake mirrors the cave mouth and the
peaks beyond, crystals wink, snow sifts through a shaft of daylight, an explorer stands with a lamp.
Light: daylight from the mouth (cold) and one small lamp (warm)."""
from pixkit import *

P = Pal(
    sk0="#6fb2f0", sk1="#a6d4fa", sk2="#dff2ff", wh="#ffffff",
    m0="#5a80c0", m1="#86a8dc",
    i0="#07122e", i1="#0e2250", i2="#17387a", i3="#2458a6", i4="#3f86d0", i5="#7fc0ee", i6="#c8ecff",
    lk0="#102a5e", lk1="#1c4a8e", lk2="#3a78c0",
    wm0="#ff8a2a", wm1="#ffd060", dk="#050a1c",
)
LAKE = 92


def make():
    # the mouth of the cave: an irregular opening, upper middle
    mouth = ell(42, 52, 22, 27) | ell(30, 60, 14, 18) | ell(54, 62, 12, 16)
    mouth &= Y < LAKE
    edge_noise = np.array([[hashi(3, x // 3, y // 3) - 1 for x in range(W)] for y in range(H)])
    mouth = (mouth & shift(mouth, 1, 0)) | (mouth & (edge_noise > -1))
    out = Canvas(P.sk0)
    out.bands([(20, P.sk0), (44, P.sk1), (64, P.sk2)], y1=LAKE)
    for cx, top, wl, wr, sd in ((30, 50, 14, 16, 2), (50, 42, 16, 18, 4), (66, 58, 12, 10, 6)):
        peak(out, cx, top, wl, wr, LAKE, P.m1, P.m0, -1, sd, (P.wh, P.sk2, 6), None)
    snow = below(ridge([(18, 84), (30, 80), (44, 83), (58, 79), (70, 84)], 3, 0))
    out.fill(snow, P.wh); out.fill(rim(snow, 0, -1), P.sk2)
    for x, h in ((26, 7), (31, 5), (56, 8), (61, 5)):
        pine(out, x, 84, h, P.m0, P.m0, None)
    # icicles hanging from the mouth's upper lip and the ceiling
    icicles = [(22, 30, 9), (27, 27, 14), (33, 26, 7), (38, 25, 17), (44, 25, 10), (50, 26, 13), (56, 28, 8), (61, 31, 12),
               (8, 0, 20), (14, 0, 12), (68, 0, 24), (74, 0, 14), (3, 0, 9)]
    crystals = [(6, 96, 9, 1), (12, 100, 6, -1), (70, 97, 10, -1), (76, 102, 7, 1), (64, 104, 5, 1), (18, 106, 5, 1)]

    def scene(t, f):
        cv = Canvas(P.i1)
        # cave walls: ribbed blue ice, lighter where the daylight reaches
        dist = np.hypot((X - 42) / 1.0, (Y - 54) / 1.25)
        cv.fill(dist < 60, P.i1)
        cv.fill(dist >= 44, P.i0)
        cv.fill((dist < 44) & (dist >= 34), P.i1)
        cv.fill((dist < 37) & ((X + Y // 2) % 2 == 0) & (dist >= 33), P.i2)
        cv.fill(dist < 34, P.i2)
        cv.fill((dist < 30) & ((X + Y) % 2 == 0), P.i3)
        cv.fill(dist < 27.5, P.i3)
        ribs = (np.sin(np.arctan2(Y - 54, X - 42) * 9 + dist * 0.25) > 0.55) & (dist > 24) & (dist < 52)
        cv.fill(ribs & cv.where(P.i3), P.i4); cv.fill(ribs & cv.where(P.i2), P.i3); cv.fill(ribs & cv.where(P.i1), P.i2)
        # outside, seen through the mouth; drifting cloud
        cv.a[mouth] = out.a[mouth]
        cl = scroll(cloud(14, 44, 14, 2) | cloud(34, 38, 9, 5), t, 40) & mouth & (Y < 52)
        cv.fill(cl, P.wh); cv.fill(rim(cl, 0, 1), P.sk2)
        lip = grow(mouth, 1) & ~mouth
        cv.fill(lip, P.i5); cv.fill(lip & (Y > 56), P.i6)
        cv.fill(grow(mouth, 2) & ~grow(mouth, 1) & (Y < LAKE), P.i4)
        # ---- frozen lake: the mouth mirrored, squashed, wobbling a little; cracks; a polished sheen
        cv.fill(rect(0, LAKE, W - 1, H - 1), P.lk0)
        for d in range(0, H - LAKE):
            src = LAKE - 1 - int(d * 1.9)
            if src < 22:
                break
            off = int(round(0.8 * math.sin(TAU * (t + d * 0.09))))
            row = np.roll(cv.a[src], off, axis=0)
            m = np.roll(mouth[src], off)
            for x in range(W):
                if m[x]:
                    c = tuple(int(v) for v in row[x])
                    cv.px(x, LAKE + d, P.lk2 if c in (P.wh, P.sk2, P.sk1) else P.lk1)
                    if c in (P.wh,) and (x + d) % 2 == 0:
                        cv.px(x, LAKE + d, P.i5)
        cv.h(0, W - 1, LAKE, P.i5); cv.h(0, W - 1, LAKE + 1, P.i3)
        for (x0, y0, x1, y1) in ((10, 110, 30, 100), (30, 100, 38, 104), (30, 100, 34, 95), (50, 118, 66, 106), (66, 106, 76, 108), (40, 124, 52, 117)):
            cv.fill(line(x0, y0, x1, y1), P.i4)
        glints(cv, t, f, 10, (4, LAKE + 4, 75, H - 4), P.i6, 4, (1, 3))
        # ---- icicles: tapered, lit on one side; drops fall from three of them and ring the meltwater
        for i, (x, y0, ln) in enumerate(icicles):
            for k in range(ln):
                wd = 2 if k < ln * 0.4 else (1 if k < ln * 0.8 else 0)
                cv.h(x - wd, x + wd, y0 + k, P.i4)
                cv.px(x - wd, y0 + k, P.i6)
                if wd:
                    cv.px(x + wd, y0 + k, P.i3)
            cv.px(x, y0 + ln, P.i6)
        for i, (x, y0, ln, floor) in enumerate(((38, 25, 17, LAKE + 6), (68, 0, 24, LAKE + 12), (8, 0, 20, LAKE + 16))):
            ph = (t * (2 if i == 0 else 1) + i * 0.37) % 1.0
            top = y0 + ln + 1
            if ph < 0.25:
                cv.px(x, top, P.i6)                                    # swelling
            elif ph < 0.6:
                u = (ph - 0.25) / 0.35
                cv.px(x, int(top + (floor - top) * u * u), P.i6)
            else:
                u = (ph - 0.6) / 0.4
                r = 1 + int(u * 5)
                if u < 0.8:
                    cv.h(x - r, x - r + 1, floor, P.i5); cv.h(x + r - 1, x + r, floor, P.i5)
                    if r > 2:
                        cv.h(x - r + 2, x + r - 2, floor - 1, P.i4 if u > 0.4 else P.i5)
        # ---- crystals on the floor: faceted spikes that catch the light in turn
        for i, (x, y, hgt, lean) in enumerate(crystals):
            for k in range(hgt):
                wd = max(0, 2 - k * 3 // hgt)
                xx = x + (k * lean) // 3
                cv.h(xx - wd, xx + wd, y - k, P.i4)
                cv.px(xx - wd, y - k, P.i6 if lean > 0 else P.i3)
                cv.px(xx + wd, y - k, P.i3 if lean > 0 else P.i6)
            beat = (f + i * 16) % 96
            if beat < 8:
                tx, ty = x + (hgt * lean) // 3, y - hgt
                cv.px(tx, ty, P.wh)
                if 2 <= beat < 6:
                    for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        cv.px(tx + dx, ty + dy, P.i6)
        # ---- the explorer with a lamp, small against the mouth; warm light on the ice, a reflection
        ex, ey = 46, LAKE
        fl = flick(f, [1, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1, 1])
        cv.sprite([".hh.", ".hh.", "cccc", "cccL", "cccc", ".cc.", ".cc.", ".c.c"], {"h": P.dk, "c": P.dk, "L": P.wm1 if fl else P.wm0}, ex - 1, ey - 8)
        cv.px(ex + 3, ey - 5, P.wm0)
        for d in range(1, 6):
            cv.h(ex - 1 + (d % 2), ex + 1, ey + 1 + d, P.lk0)
        cv.px(ex + 2, ey + 4, P.wm0 if fl else P.lk1); cv.px(ex + 3, ey + 2, P.wm0)
        # ---- snow sifting through the daylight in the mouth, breath of mist at the lake edge
        for i in range(22):
            x = 24 + hashi(38, i, 7) + int(round(2 * wave(t, 1, hashf(i, 8))))
            y = 26 + (hashi(66, i, 9) + int(round(t * 66 * (1 + i % 2)))) % 66
            if mouth[y, x]:
                cv.px(x, y, P.wh if i % 3 else P.sk2)
        for i in range(5):
            x = (i * 19 + int(round(t * 40)) * (1 if i % 2 else -1)) % (W + 16) - 8
            cv.fill(rect(x, LAKE - 2 - i % 2, x + 8 + i % 3 * 2, LAKE - 2 - i % 2) & mouth, P.sk2)
        # dark rock framing the bottom corners
        fr = below(ridge([(0, 114), (8, 118), (16, 126), (20, 128)], 3, 0)) & (X < 21) | below(ridge([(60, 128), (66, 124), (74, 117), (79, 112)], 4, 0)) & (X > 58)
        cv.fill(fr, P.dk); cv.fill(rim(fr, 0, -1), P.i2)
        return cv.a

    return scene
