"""Aurora Cabin: northern lights fold and sway over a snowed-in log cabin by a frozen lake - warm window,
chimney smoke, firs heavy with snow. Light: the aurora above (cold rim light) and the window (warm spill)."""
from pixkit import *

P = Pal(
    n0="#0b1026", n1="#121a3a", n2="#1b2a52", n3="#27406b",
    a0="#1f6f6b", a1="#2fb38a", a2="#7df0a8", a3="#d8ffd0", av="#6a4fb0", av2="#3c2f7a",
    s0="#2a3c6e", s1="#4c66a0", s2="#8fb0dc", s3="#dceeff",
    f0="#0d1a2c", f1="#17304a", f2="#2a5266",
    w0="#3a2430", w1="#5c3a3a", w2="#8a5a48",
    l0="#ff9a3c", l1="#ffd66b", l2="#fff4c0",
)
GROUND = 92


def make():
    sky = Canvas(P.n0)
    sky.bands([(0, P.n0), (26, P.n1), (48, P.n2), (62, P.n3)])
    hills = below(ridge([(0, 70), (12, 64), (26, 69), (40, 62), (55, 68), (68, 63), (79, 67)], 2))
    ice_y = 80
    snow = below(ridge([(0, 96), (14, 93), (30, 92), (46, 94), (60, 98), (79, 101)], 6, 0))
    front = below(ridge([(0, 112), (12, 110), (28, 114), (44, 120), (60, 123), (79, 121)], 8, 0))

    def curtain(cv, t, base, amp, ph, cols, height, seed):
        """One fold of the aurora: a wavy lower edge, rays standing up from it and fading in steps."""
        for x in range(W):
            y0 = base + amp * math.sin(TAU * (x / 53.0 + ph + 0.12 * wave(t, 1, ph))) + 2.5 * math.sin(TAU * (x / 17.0 - t + ph))
            y0 = int(round(y0))
            ray = 0.5 + 0.5 * math.sin(TAU * (x / 9.0 + hashf(seed, x // 3) + t * 2)) * 0.6 + 0.4 * hashf(seed, x // 2, 3)
            hgt = int(height * (0.55 + 0.45 * ray))
            for k in range(hgt):
                y = y0 - k
                u = k / hgt
                if u < 0.08:
                    c = cols[3]
                elif u < 0.3:
                    c = cols[2]
                elif u < 0.6:
                    c = cols[1] if (u < 0.5 or (x + y) % 2) else cols[0]
                else:
                    if u > 0.82 and (x + y) % 2:
                        continue
                    c = cols[0]
                cv.px(x, y, c)

    def scene(t, f):
        cv = sky.copy()
        stars(cv, f, 46, (0, 0, 79, 66), (P.s0, P.s1, P.s3), 12)
        curtain(cv, t, 30, 7, 0.55, (P.av2, P.av, P.a1, P.a2), 22, 5)
        curtain(cv, t, 44, 9, 0.0, (P.a0, P.a1, P.a2, P.a3), 30, 1)
        # shooting star, once a loop
        k = (t - 0.62) / 0.12
        if 0 <= k < 1:
            x, y = int(70 - 34 * k), int(4 + 14 * k)
            for i, c in enumerate((P.s3, P.s3, P.s2, P.s1, P.s0, P.s0)):
                cv.px(x + i * 2, y - i, c); cv.px(x + i * 2 + 1, y - i, c)
        # far hills with a fir line, lit green along the top by the lights
        cv.fill(hills, P.f0)
        hl = ridge([(0, 70), (12, 64), (26, 69), (40, 62), (55, 68), (68, 63), (79, 67)], 2)
        x = 0
        while x < W:
            pine(cv, x, hl[x] + 1, 4 + hashi(4, x, 5), P.f0, P.f1, None, light=-1)
            x += 3 + hashi(2, x, 6)
        # frozen lake: the aurora mirrored in bands, cracks of light
        cv.fill(rect(0, ice_y, W - 1, GROUND + 6), P.n2)
        for d in range(0, 14):
            src = cv.a[max(0, ice_y - 20 - d * 3)]
            row = np.roll(src, int(round(wave(t, 1, d * 0.2))), axis=0)
            m = np.zeros((H, W), bool); m[ice_y + d] = True
            keep = np.isin(row.view([("", row.dtype)] * 3).ravel(), np.array([P.a1, P.a2, P.a3, P.av], np.uint8).view([("", np.uint8)] * 3).ravel())
            dim = {P.a1: P.a0, P.a2: P.a0, P.a3: P.a1, P.av: P.av2}
            for xx in range(W):
                if keep[xx] and (xx + d) % 2 == 0 or (keep[xx] and d < 5):
                    cv.px(xx, ice_y + d, dim[tuple(int(v) for v in row[xx])])
        cv.h(0, W - 1, ice_y, P.f0)
        glints(cv, t, f, 6, (0, ice_y + 2, 79, ice_y + 11), P.s2, 3)
        # snow field
        cv.fill(snow, P.s2)
        cv.fill(rim(snow, 0, -1), P.s3)
        cv.fill(shift(rim(snow, 0, -1), 0, 1) & sparse(), P.s3)
        for i in range(7):                                  # soft dips in the snow
            x, y = 6 + i * 11 + hashi(5, i, 1), 100 + hashi(9, i, 2)
            cv.h(x, x + 4 + i % 3, y, P.s1)
        # cabin
        cx, cy = 34, 80
        glow = flick(f, [2, 2, 1, 2, 2, 2, 1, 2, 2, 1, 2, 2, 2, 2, 1, 2])
        cv.sprite([
            "..........cc..............",
            "..........cc..............",
            "........SSccSSSSSSSSS.....",
            "......SSSSccsssssssSSSS...",
            "....SSSssscchhhhhhhsssSSS.",
            "..SSSssshhhhhhhhhhhhhhssSS",
            ".SSsshhhhhhhhhhhhhhhhhhhsS",
            "...LlLlLlLlLlLlLlLlLlLl...",
            "...lllllllllllllllllllL...",
            "...LlLlLYYYYlLlLlLDDDLl...",
            "...llllYyWyyYlllllDddlL...",
            "...LlLlYyyWyYLlLlLDddLl...",
            "...llllYYYYYYlllllDdOlL...",
            "...LlLlLlLlLlLlLlLDddLl...",
            "..SSSSSSSSSSSSSSSSSDddSSS.",
        ], {"c": P.w0, "S": P.s3, "s": P.s2, "h": P.s1, "L": P.w1, "l": P.w2 if False else P.w1, "Y": P.w0,
            "y": P.l1 if glow == 2 else P.l0, "W": P.l2 if glow == 2 else P.l1, "D": P.w0, "d": P.w0, "O": P.l0}, cx - 13, cy)
        # log lines
        for j in (8, 10, 12):
            cv.h(cx - 10, cx + 9, cy + j, P.w2)
        cv.sprite(["YYYYYY", "YyWyyY", "YyyWyY", "YYYYYY"], {"Y": P.w0, "y": P.l1 if glow == 2 else P.l0, "W": P.l2 if glow == 2 else P.l1}, cx - 6, cy + 9)
        cv.fill(rect(cx + 5, cy + 9, cx + 8, cy + 14), P.w0); cv.px(cx + 7, cy + 12, P.l0)
        cv.v(cx - 4, cy + 10, cy + 11, P.w0); cv.h(cx - 5, cx - 2, cy + 10 + 1, P.w0) if False else None
        # window light spilled on the snow
        for j, (a, b) in enumerate(((cx - 7, cx - 1), (cx - 9, cx - 2), (cx - 10, cx - 4))):
            for x in range(a, b + 1):
                if (x + j) % 2 == 0 or j == 0:
                    cv.px(x - j, cy + 15 + j, P.l1 if (j == 0 and glow == 2) else P.l0)
        # smoke: puffs that rise, drift right and thin out
        for i in range(6):
            life = (t * 1 + i / 6) % 1.0
            x = cx - 3 + int(round(life * 9 + 1.5 * math.sin(TAU * (life * 1.5 + i * 0.3))))
            y = cy - 1 - int(round(life * 26))
            r = 1 + int(life * 3)
            m = ell(x + 0.5, y + 0.5, r + 0.5, r + 0.1) if r > 1 else rect(x, y, x + 1, y + 1)
            if life > 0.6:
                m &= checker(i)
            if life > 0.85:
                m &= sparse(i)
            cv.fill(m, P.s0 if life > 0.35 else P.s1)
        # snow-laden firs either side
        for x, base, h, li in ((8, 100, 34, 1), (19, 98, 20, 1), (62, 99, 26, -1), (73, 104, 42, -1), (54, 96, 14, -1)):
            pine(cv, x, base, h, P.f0, P.f1, P.f2, light=li)
            tiers = max(2, h // 4)
            for k in range(tiers):                       # snow lying on each tier
                y0 = base - h + int(k * (h - 2) / tiers)
                wdt = 1 + k // 2
                cv.h(x - wdt + (1 if li > 0 else 0), x + wdt - (1 if li < 0 else 0), y0 + 1 + (1 if k else 0), P.s3)
                cv.px(x + li * (wdt + 1), y0 + 2 + (1 if k else 0), P.s2)
            cv.px(x, base - h - 1, P.s3)
        # near drift
        cv.fill(front, P.s3)
        cv.fill(shift(front, 0, -1) & ~front, P.s1)
        cv.fill(front & (Y > 121) & sparse(), P.s2)
        cv.fill(front & (Y > 124) & checker(), P.s2)
        cv.sprite([                                         # a snowed-over woodpile by the path
            "..SSSSSS..",
            ".SSssssSS.",
            "SoOoOoOoOS",
            "oOoOoOoOoO",
        ], {"S": P.s3, "s": P.s2, "o": P.w0, "O": P.w2}, 10, 106)
        for k in range(14):                                 # footprints from the door down to us
            x = 42 + int(round(6 * math.sin(k * 0.5))) + k
            y = 97 + k * 2
            if k % 2 == 0 and y < H:
                cv.px(x, y, P.s1); cv.px(x + 2, y + 1, P.s1)
        # falling snow, two depths
        for i in range(34):
            near = i % 3 == 0
            sp = 2 if near else 1
            x = (hashi(W, i, 1) + int(round(3 * wave(t, 1, hashf(i, 2))))) % W
            y = (hashi(H, i, 3) + int(round(t * H * sp))) % H
            cv.px(x, y, P.s3 if near else P.s2)
            if near and i % 2:
                cv.px(x + 1, y, P.s3)
        return cv.a

    return scene
