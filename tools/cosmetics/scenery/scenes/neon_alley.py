"""Neon Alley: a narrow street between towers in the rain - stacked neon signs, a noodle stall glowing under
its awning, wet asphalt throwing every light back, a figure with an umbrella. Light: the signs."""
from pixkit import *

P = Pal(
    d0="#0a0a18", d1="#12122a", d2="#1c1b3d", d3="#2a2856", d4="#3d3a78",
    sk="#1a1440", sk2="#2b1d5c", sk3="#472a7a",
    pk0="#7a1e6a", pk1="#d6308f", pk2="#ff6ac1", pk3="#ffd0ee",
    cy0="#0f5f7a", cy1="#18b6c8", cy2="#7df2f0", cy3="#e6ffff",
    yl0="#a8641e", yl1="#ffb02e", yl2="#ffe98a",
    rn="#5a62a8", rn2="#9aa6e0",
)
VP = (40, 62)       # vanishing point of the street


def make():
    bg = Canvas(P.sk)
    bg.bands([(0, P.sk), (28, P.sk2), (48, P.sk3)])
    # far towers at the end of the street, windows lit
    for x0, x1, top, c in ((30, 36, 30, P.d3), (37, 44, 18, P.d2), (45, 50, 36, P.d3), (33, 41, 44, P.d2)):
        bg.fill(rect(x0, top, x1, 80), c)
    for y in range(22, 70, 3):
        for x in range(31, 50, 2):
            if hashf(x, y, 3) < 0.3 and not (bg.a[y, x] == np.array(P.sk)).all() and bg.a[y, x, 2] < 100:
                bg.px(x, y, P.yl1 if hashf(x, y) < 0.5 else P.cy1)
    bg.px(40, 16, P.pk1); bg.px(40, 17, P.d2); bg.v(40, 12, 15, P.d2)
    # the two walls: big dark slabs whose edges run to the vanishing point
    left = poly([(0, 0), (26, 0), (32, 62), (32, 90), (0, 128)]) | rect(0, 0, 22, 127) & (X < 24)
    left = poly([(0, 0), (25, 0), (31, VP[1]), (31, 88), (12, 128), (0, 128)])
    right = poly([(79, 0), (57, 0), (49, VP[1]), (49, 88), (68, 128), (79, 128)])
    bg.fill(left, P.d1); bg.fill(right, P.d1)
    bg.fill(rim(left, 1, 0), P.d3); bg.fill(rim(right, -1, 0), P.d3)
    # storeys: rows of windows that shrink towards the vanishing point, a ledge under each row
    for wall, sgn, xedge in ((left, -1, 31), (right, 1, 49)):
        for k in range(-2, 12):
            for j in range(0, 7):
                u = (j + 0.5) / 7.0
                x = int(round(xedge + sgn * (2 + u * u * 30 + u * 4)))
                yc = VP[1] - (k * 7 + 4) * (0.55 + u * 1.5)
                hgt = 2 + int(u * 4)
                wdt = 1 + int(u * 3.2)
                y = int(round(yc))
                if y + hgt >= 86 or y < -4:
                    continue
                r = hashf(k, j, sgn, 1)
                c = P.d2 if r < 0.62 else ((P.yl0, P.cy0, P.d3, P.pk0)[hashi(4, k, j, sgn, 2)])
                m = rect(min(x, x + sgn * wdt), y, max(x, x + sgn * wdt), y + hgt) & wall
                bg.fill(m, c)
                if r >= 0.62 and wdt >= 2:
                    bg.fill(m & (Y == y), (P.yl1, P.cy1, P.d4, P.pk1)[hashi(4, k, j, sgn, 2)])
                bg.fill(rect(min(x, x + sgn * wdt) - 1, y + hgt + 1, max(x, x + sgn * wdt) + 1, y + hgt + 1) & wall, P.d0)
        # drain pipe and the lit inner edge
        bg.fill(shift(rim(wall, -sgn, 0), sgn * 2, 0) & wall & (Y % 9 != 0), P.d0)
    # haze where the street runs out
    bg.fill(rect(32, 78, 48, 87), P.d3); bg.fill(rect(32, 74, 48, 77) & checker(), P.d3)
    bg.fill(rect(32, 84, 48, 87) & checker(), P.pk0); bg.fill(rect(32, 86, 48, 87), P.pk0)
    # street
    street = poly([(31, 88), (49, 88), (68, 128), (12, 128)])
    bg.fill(rect(0, 88, W - 1, H - 1), P.d0)
    bg.fill(street, P.d2)
    # cables across the alley
    for (x0, y0, x1, y1, sag) in ((26, 10, 56, 14, 5), (28, 34, 53, 30, 4), (30, 52, 50, 55, 2)):
        for x in range(x0, x1 + 1):
            u = (x - x0) / (x1 - x0)
            bg.px(x, int(round(y0 + (y1 - y0) * u + sag * 4 * u * (1 - u))), P.d0)

    signs = [  # x, y, w, h, ramp, kind, flicker seed
        (8, 14, 7, 26, "pk", 0, 1), (60, 8, 6, 20, "cy", 1, 2), (64, 36, 9, 8, "yl", 2, 3),
        (17, 46, 8, 7, "cy", 2, 4), (52, 50, 5, 14, "pk", 0, 5), (2, 50, 9, 9, "yl", 3, 6),
    ]
    ramps = {"pk": (P.pk0, P.pk1, P.pk2, P.pk3), "cy": (P.cy0, P.cy1, P.cy2, P.cy3), "yl": (P.yl0, P.yl1, P.yl2, P.yl2)}
    glyphs = [["x.x", ".x.", "xxx", ".x.", "x.x"], ["xxx", "x..", "xxx", "..x", "xxx"], ["x.x", "xxx", "x.x", "x.x", "xxx"],
              ["xxx", ".x.", ".x.", "xxx", "x.x"]]

    def scene(t, f):
        cv = bg.copy()
        lit = {}
        for (x, y, w, h, rk, kind, sd) in signs:
            r = ramps[rk]
            on = 1
            if sd == 2:                                           # one tube stutters
                on = flick(f, [1, 1, 1, 1, 1, 1, 0, 1, 0, 0, 1, 1] + [1] * 12)
            if sd == 5:
                on = flick(f, [1] * 30 + [0, 1, 0, 1, 1, 1] + [1] * 12)
            cv.fill(rect(x - 1, y - 1, x + w, y + h), P.d0)
            cv.fill(rect(x, y, x + w - 1, y + h - 1), r[0] if on else P.d1)
            lit[sd] = on
            if not on:
                continue
            frame = rect(x, y, x + w - 1, y + h - 1) & ~rect(x + 1, y + 1, x + w - 2, y + h - 2)
            cv.fill(frame, r[1])
            if kind in (0, 1):                                    # vertical sign: made-up glyphs, one lit brighter in turn
                n = (h - 2) // 6
                for k in range(n):
                    hot = (f // 8) % n == k
                    cv.sprite(glyphs[(k + sd) % 4], {"x": r[3] if hot else r[2]}, x + (w - 3) // 2, y + 2 + k * 6)
            elif kind == 2:                                       # bowl with steam
                cv.sprite(["..s.s..", ".s.s...", "xxxxxxx", ".xxxxx.", "..xxx.."] if (f // 6) % 2 else ["...s.s.", "..s.s..", "xxxxxxx", ".xxxxx.", "..xxx.."],
                          {"x": r[2], "s": r[3]}, x + (w - 7) // 2, y + 1)
            else:                                                 # ring
                m = ell(x + w / 2 - 0.5, y + h / 2 - 0.5, 3.2) & ~ell(x + w / 2 - 0.5, y + h / 2 - 0.5, 1.6)
                cv.fill(m, r[2] if (f // 12) % 2 else r[3])
            # glow on the wall around the sign
            halo = grow(rect(x - 1, y - 1, x + w, y + h), 2) & ~rect(x - 1, y - 1, x + w, y + h) & (left | right)
            cv.fill(halo & cv.where(P.d1), P.d2)
            cv.fill(grow(rect(x - 1, y - 1, x + w, y + h), 1) & ~rect(x - 1, y - 1, x + w, y + h) & (left | right) & checker(), r[0])
        # ---- noodle stall on the right: awning, counter, lamp
        cv.fill(poly([(52, 72), (70, 68), (70, 72), (52, 76)]), P.pk1)
        for x in range(52, 71, 4):
            cv.fill(poly([(x, 72 - (x - 52) // 5), (x + 1, 72 - (x - 52) // 5), (x + 1, 76 - (x - 52) // 5), (x, 76 - (x - 52) // 5)]), P.pk3)
        cv.fill(rect(54, 77, 68, 88), P.yl0); cv.fill(rect(55, 77, 67, 84), P.yl1); cv.fill(rect(57, 78, 61, 82), P.yl2)
        cv.fill(rect(53, 85, 69, 87), P.d3); cv.h(53, 69, 85, P.d4)
        cv.sprite([".hh.", "hhhh", ".bb.", "bbbb", "bbbb"], {"h": P.d0, "b": P.d1}, 62, 80)       # the cook
        cv.px(56, 76, P.yl2); cv.px(66, 75, P.yl2)
        for i in range(3):                                         # steam from the pot
            life = (t * 2 + i / 3) % 1.0
            cv.px(58 + int(round(wave(life, 1, i * 0.3))), 79 - int(life * 6), P.yl2 if life < 0.5 else P.yl1)
        # a door light on the left
        cv.fill(rect(22, 74, 27, 88), P.cy0); cv.fill(rect(23, 75, 26, 88), P.cy1); cv.v(24, 76, 88, P.cy2)
        cv.h(21, 28, 73, P.d4)
        # ---- wet street: every light smeared straight down, wobbling
        for x in range(12, 68):
            for y in range(89, H):
                if not street[y, x]:
                    continue
                d = y - 88
                srcx = x + int(round(1.2 * math.sin(TAU * (t * 2 + y * 0.21))))
                srcy = 88 - d
                c = None
                if 0 <= srcx < W:
                    pc = tuple(int(v) for v in cv.a[max(0, srcy), srcx])
                    if pc in (P.pk1, P.pk2, P.pk3):
                        c = P.pk0 if (d > 12 or (x + y) % 2) else P.pk1
                    elif pc in (P.cy1, P.cy2, P.cy3):
                        c = P.cy0 if (d > 12 or (x + y) % 2) else P.cy1
                    elif pc in (P.yl1, P.yl2):
                        c = P.yl0 if (d > 10 or (x + y) % 2) else P.yl1
                if c is not None and (y % 3 != 2):
                    cv.px(x, y, c)
        # pools of light under the brightest lamps: columns that break up and shimmer
        for (x, c0, c1, c2, ln, wd) in ((24, P.cy0, P.cy1, P.cy2, 30, 3), (60, P.yl0, P.yl1, P.yl2, 34, 5), (55, P.pk0, P.pk1, P.pk2, 24, 2),
                                         (34, P.pk0, P.pk1, P.pk1, 30, 1), (46, P.cy0, P.cy1, P.cy1, 26, 1)):
            for d in range(ln):
                y = 89 + d
                base = x + int(round((x - 40) * d / 38))
                wob = int(round(1.0 * math.sin(TAU * (t * 2 + d * 0.19 + x * 0.1))))
                gap = (d + f // 4 + x) % 5 == 4 or (d > ln * 0.6 and (d + x) % 2)
                if gap:
                    continue
                half = max(0, wd // 2 - (d * wd) // (ln * 2))
                cv.h(base + wob - half - 1, base + wob + half + 1, y, c0)
                if d < ln * 0.55:
                    cv.h(base + wob - half, base + wob + half, y, c1)
                if d < 5 and wd > 2:
                    cv.px(base + wob, y, c2)
        cv.h(31, 49, 88, P.d4)
        # kerbs
        cv.fill(line(31, 88, 12, 128) | line(49, 88, 68, 128), P.d3)
        # ---- figure with an umbrella, walking away
        fx, fy = 39, 100
        step = (f // 6) % 2
        cv.sprite([
            "...ppppp...",
            ".ppPPPPPpp.",
            "pPPPPPPPPPp",
            "p....k....p",
            "....hk.....",
            "...ccck....",
            "...cccc....",
            "...cccc....",
            "...cccc....",
            "...c..c....",
            "...c..c...." if step else "...c...c...",
        ], {"p": P.pk1, "P": P.pk2, "k": P.d4, "h": P.d0, "c": P.d0}, fx - 5, fy - 10)
        for d in range(1, 9):                                      # and their reflection
            if d % 2:
                cv.h(fx - 2 + int(round(wave(t, 2, d * 0.2))), fx + 1 + int(round(wave(t, 2, d * 0.2))), fy + d, P.d0)
        # hover traffic high between the towers
        for i, (yy, sp, c) in enumerate(((24, 1, P.yl2), (40, -1, P.pk3))):
            x = int(round(t * 40 * sp)) % 40 + 26 if sp > 0 else 62 - int(round(t * 40)) % 40
            if 31 <= x <= 49:
                cv.px(x, yy, c); cv.px(x - sp, yy, P.d4)
        # ---- rain: two layers of slanted streaks, splashes on the street
        for i in range(46):
            near = i % 3 == 0
            sp = 3 if near else 2
            ln = 5 if near else 3
            x0 = hashi(W + 12, i, 1)
            y0 = (hashi(H, i, 2) + int(round(t * H * sp))) % H
            for k in range(ln):
                cv.px(x0 - (k + 1) // 3, y0 + k, P.rn2 if near and k >= ln - 2 else P.rn)
        for i in range(8):
            life = (t * 3 + hashf(i, 7)) % 1.0
            if life < 0.25:
                x, y = 16 + hashi(48, i, 8), 96 + hashi(30, i, 9)
                if street[y, x]:
                    cv.px(x - 1, y, P.rn2); cv.px(x + 1, y, P.rn2)
                    if life > 0.12:
                        cv.px(x - 2, y - 1, P.rn); cv.px(x + 2, y - 1, P.rn)
        return cv.a

    return scene
