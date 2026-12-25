"""Viaduct Express: a red steam train crosses a tall stone viaduct over a river valley - snow peaks behind,
clouds drifting, steam trailing, the arches mirrored in the water. Light: afternoon sun, upper left."""
from pixkit import *

P = Pal(
    sk0="#3f7fd0", sk1="#62a4e6", sk2="#93c8f2", sk3="#c9e6f7", cl="#ffffff", cl2="#d5e6f5",
    m0="#5a78b0", m1="#7f9cc8", ms="#eef6ff",
    h0="#245a4c", h1="#35805a", h2="#62ad5a", h3="#a9d66a",
    st0="#4a4458", st1="#6e667a", st2="#9a92a0", st3="#c8c0c4",
    r0="#1f4f8a", r1="#2f78b8", r2="#6fb6e0", r3="#d8f2ff",
    tr0="#7a1f2a", tr1="#b8323a", tr2="#e8584a", gold="#f2c84a", dk="#231f33", win="#ffe9a0",
)
DECK = 60
PIERS = (4, 24, 44, 64)


def make():
    bg = Canvas(P.sk0)
    bg.bands([(0, P.sk0), (18, P.sk1), (38, P.sk2), (58, P.sk3)])
    # snow peaks, hazy
    for cx, top, wl, wr, sd in ((14, 30, 18, 20, 3), (50, 22, 24, 22, 5), (76, 36, 16, 12, 7)):
        peak(bg, cx, top, wl, wr, 80, P.m1, P.m0, -1, sd, (P.ms, P.cl2, 5 + (cx == 50) * 3), None)
    hill1 = below(ridge([(0, 66), (16, 60), (34, 68), (52, 62), (70, 67), (79, 61)], 4))
    hill2 = below(ridge([(0, 84), (18, 78), (36, 86), (48, 92), (62, 84), (79, 76)], 6, 0))
    river_y = 100
    # the viaduct's stonework
    wall = rect(0, DECK, W - 1, DECK + 14)
    openings = none()
    for px in PIERS:
        cx = px + 12
        openings |= (ell(cx, DECK + 15, 7.6, 10.5) & (Y <= DECK + 15)) | rect(cx - 7, DECK + 15, cx + 7, H)
    openings |= (ell(-8 + 12, DECK + 15, 7.6, 10.5) & (Y <= DECK + 15)) | rect(-3, DECK + 15, 3, H)
    stone = (wall & ~openings)
    for px in PIERS:
        stone |= rect(px, DECK + 14, px + 4, river_y + 3)
    clouds_far = cloud(12, 30, 14, 1) | cloud(31, 24, 9, 2)
    clouds_near = cloud(22, 14, 24, 3) | cloud(62, 20, 18, 4)
    bank = below(ridge([(0, 112), (14, 110), (30, 116), (46, 122), (62, 119), (79, 113)], 8, 0))

    def scene(t, f):
        cv = bg.copy()
        m = scroll(clouds_far, t, 40)
        cv.fill(m, P.cl2); cv.fill(rim(m, 0, -1), P.cl)
        m = scroll(clouds_near, t, 80)
        cv.fill(m, P.cl); cv.fill(rim(m, 0, 1) | (m & ~shift(m, -2, -3)), P.cl2)
        for cx, top, wl, wr, sd in ((14, 30, 18, 20, 3), (50, 22, 24, 22, 5), (76, 36, 16, 12, 7)):
            peak(cv, cx, top, wl, wr, 80, P.m1, P.m0, -1, sd, (P.ms, P.cl2, 5 + (cx == 50) * 3), None)
        cv.fill(hill1, P.h0)
        cv.fill(rim(hill1, 0, -1), P.h1)
        x = 1
        while x < W:
            pine(cv, x, 62 + hashi(6, x, 1) + 3, 5 + hashi(4, x, 2), P.h0, P.h1, None, light=-1)
            x += 3 + hashi(3, x, 3)
        cv.fill(hill2, P.h1)
        cv.fill(rim(hill2, 0, -1), P.h2)
        cv.fill(hill2 & scatter(0.06, 2) & (Y > 80), P.h2)
        # river
        cv.fill(rect(0, river_y, W - 1, H - 1), P.r1)
        cv.fill(rect(0, river_y, W - 1, river_y + 1), P.r0)
        cv.fill(rect(0, river_y + 12, W - 1, H - 1), P.r0)
        cv.fill(rect(0, river_y + 10, W - 1, river_y + 12) & checker(), P.r0)
        # ---- viaduct: stone lit from the left, courses of masonry, arch rings
        cv.fill(stone, P.st1)
        cv.fill(stone & (Y % 4 == 1) & ((X + (Y // 4) * 3) % 7 != 0), P.st0 if False else P.st1)
        cv.fill(stone & (Y % 4 == 3) & ((X + (Y // 4) * 3) % 6 < 4), P.st0)
        cv.fill(rim(stone, 1, 0) & (Y > DECK + 3), P.st0)
        cv.fill(rim(stone, -1, 0) & (Y > DECK + 3), P.st3)
        ring = stone & grow(openings, 1) & (Y <= DECK + 15)
        cv.fill(ring, P.st2)
        cv.fill(ring & ((X + Y) % 3 == 0), P.st0)
        cv.fill(rect(0, DECK, W - 1, DECK + 1), P.st3); cv.fill(rect(0, DECK + 2, W - 1, DECK + 2), P.st0)
        for xx in range(1, W, 6):                              # parapet posts
            cv.px(xx, DECK - 1, P.st2)
        cv.h(0, W - 1, DECK - 1, P.st0) if False else None
        # piers standing in the water: reflections, ripples
        for px in PIERS:
            for d in range(1, 22):
                off = int(round(1.2 * math.sin(TAU * (t * 2 + d * 0.13 + px * 0.01))))
                if d % 3 != 2:
                    cv.h(px + off, px + 4 + off, river_y + 2 + d, P.r0 if d < 12 else P.dk if False else P.r0)
                    cv.px(px + off, river_y + 2 + d, P.st0 if d < 6 else P.r0)
            cv.h(px - 1, px + 5, river_y + 3, P.r3 if (f // 8 + px) % 2 else P.r2)
        glints(cv, t, f, 16, (0, river_y + 3, 79, river_y + 14), P.r2, 5)
        glints(cv, t, f, 8, (0, river_y + 4, 79, river_y + 12), P.r3, 6, (1, 3))
        # ---- the train, right to left
        span = W + 50
        tx = W + 2 - int(round(t * span))
        bob = (f // 3) % 2
        # steam: puffs left behind where the chimney was, rising and thinning
        for i in range(12):
            age = (t - i / 12) % 1.0
            if age < 0.34:
                bx = W + 2 - ((t - age) % 1.0) * span + 3
                yy = DECK - 12 - age * 46
                r = 1.5 + age * 11
                m = ell(bx + age * 14, yy, r, r * 0.75)
                if age > 0.2:
                    m &= checker(i)
                if age > 0.28:
                    m &= sparse(i)
                cv.fill(m, P.cl); cv.fill(m & ~shift(m, -1, -2), P.cl2)
        cv.sprite([
            "..kk.........",
            "..kk...GG....",
            ".kkkk.rRRRRRr",
            ".rRRRRRRRwwRr",
            "rRRRRRRRRwwRr",
            "rrrrrrrrrrrrr",
            "kgkkgkkkgkkgk",
            ".o..o...o..o.",
        ], {"k": P.dk, "r": P.tr0, "R": P.tr1, "w": P.win, "G": P.gold, "g": P.gold, "o": P.dk if bob else P.st0}, tx, DECK - 9)
        cv.px(tx - 1, DECK - 3, P.gold)
        for c in range(3):
            cx0 = tx + 14 + c * 12
            cv.sprite([
                "TTTTTTTTTTT",
                "RRRRRRRRRRR",
                "RwwRwwRwwRR",
                "RRRRRRRRRRR",
                "ggggggggggg",
                "kkkkkkkkkkk",
                ".o.o...o.o.",
            ], {"T": P.tr2, "R": P.tr1, "w": P.win, "g": P.gold, "k": P.dk, "o": P.st0 if bob else P.dk}, cx0, DECK - 8)
            cv.px(cx0 - 1, DECK - 3, P.dk)
        # ---- near bank: meadow, flowers nodding, a birch on the left
        cv.fill(bank, P.h1)
        cv.fill(rim(bank, 0, -1), P.h3)
        cv.fill(bank & (Y > 122), P.h0)
        cv.fill(bank & scatter(0.10, 9), P.h2)
        for i in range(16):
            x = hashi(W, i, 11); y = 114 + hashi(13, i, 12)
            if bank[y, x] and bank[y - 2, x]:
                sw = int(round(0.6 * wave(t, 1, i * 0.07)))
                cv.px(x, y, P.h0); cv.px(x + sw, y - 1, (P.gold, P.cl, P.tr2)[i % 3])
        cv.v(8, 86, 114, P.st3); cv.v(9, 88, 114, P.st2)
        for yy in (92, 99, 106):
            cv.px(8, yy, P.dk)
        sway = int(round(0.7 * wave(t, 1, 0.2)))
        crown = shift(ell(8, 84, 8, 7) | ell(3, 90, 5, 4) | ell(14, 90, 5, 4) | ell(9, 77, 5, 4), sway, 0)
        cv.fill(crown, P.h2); cv.fill(crown & ~shift(crown, 2, 2), P.h3); cv.fill(crown & ~shift(crown, -2, -2), P.h1)
        cv.fill(crown & scatter(0.1, 4), P.h1)
        # birds
        for i in range(3):
            x = (int(round(t * W)) + 20 + i * 7) % (W + 8) - 4
            y = 44 + i * 2 + int(round(wave(t, 2, i * 0.3)))
            up_ = (f // 4 + i) % 2
            cv.px(x - 1, y - up_, P.dk); cv.px(x, y, P.dk); cv.px(x + 1, y - up_, P.dk)
        return cv.a

    return scene
