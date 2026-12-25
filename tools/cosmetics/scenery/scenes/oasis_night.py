"""Oasis Night: dunes under the Milky Way, a crescent moon, palms leaning over a still pool, a tent with a
campfire, a camel resting. Light: the moon (silver rims on the dunes) and the fire (warm circle)."""
from pixkit import *

P = Pal(
    n0="#0c1030", n1="#141a48", n2="#1f2a66", n3="#33407f", n4="#565a9c",
    mw="#3a3478", mw2="#6a5aa6", st="#8f93c9", st2="#e9ecff",
    mo="#fff6d8", mo2="#d9cfae",
    d0="#1a1636", d1="#2b2148", d2="#4a3157", d3="#7a4a5e", d4="#b97a66", d5="#e6b384",
    p0="#0d1a26", p1="#1b5246", p2="#4a9a5a",
    wa0="#122454", wa1="#1f4a86", wa2="#4f8fc4",
    f0="#c8401e", f1="#ff8a1e", f2="#ffd34a", f3="#fff5b8",
    tn="#8a3a3a", tn2="#c96a4a", tn3="#f0c090",
)
MOON = (60, 20)


def palm(cv, x, base, hgt, lean, t, ph, cols):
    """Curved trunk with ring marks, a crown of drooping fronds that lift and settle in the breeze."""
    top = None
    for k in range(hgt):
        u = k / hgt
        xx = x + int(round(lean * u * u))
        y = base - k
        cv.px(xx, y, cols[0]); cv.px(xx + 1, y, cols[1] if k % 3 else cols[0])
        top = (xx, y)
    tx, ty = top
    sw = wave(t, 1, ph)
    for i, (ang, ln) in enumerate(((-2.7, 13), (-2.15, 14), (-1.3, 10), (-0.95, 14), (-0.4, 13), (-3.25, 9), (0.15, 9))):
        droop = 7.5 + 1.3 * sw * (1 if i % 2 else -1)
        for k in range(ln):
            u = k / ln
            xx = int(round(tx + math.cos(ang) * k))
            yy = int(round(ty + math.sin(ang) * k + u * u * droop))
            cv.px(xx, yy, cols[2] if i < 5 else cols[1])
            cv.px(xx, yy + 1, cols[1])
            if k > 2 and k % 2 == 0:                       # leaflets hanging from the rib
                cv.px(xx, yy + 2, cols[0]); cv.px(xx, yy + 3, cols[0])
    cv.px(tx, ty + 1, cols[0]); cv.px(tx + 1, ty + 2, P.d3); cv.px(tx - 1, ty + 2, P.d3)


def make():
    sky = Canvas(P.n0)
    sky.bands([(0, P.n0), (24, P.n1), (46, P.n2), (62, P.n3)])
    # Milky Way: a diagonal band built from two dither steps, with a dark lane through it
    band = np.abs((X - 8) * 0.62 + (Y - 30) * 0.78 - 14) 
    core = (np.abs((X * 0.75 + Y * 0.66) - 46) < 9) & (Y < 66)
    wide = (np.abs((X * 0.75 + Y * 0.66) - 46) < 15) & (Y < 66)
    lane = np.abs((X * 0.75 + Y * 0.66) - 44 - 2 * np.sin(X / 6.0)) < 2
    sky.fill(wide & sparse(), P.mw)
    sky.fill(core & checker(), P.mw)
    for y in range(66):
        for x in range(W):
            if core[y, x] and not lane[y, x] and hashf(x, y, 77) < 0.16:
                sky.px(x, y, P.mw2)
    sky.fill(lane & core, P.n1)
    far = below(ridge([(0, 70), (16, 64), (34, 70), (52, 63), (66, 68), (79, 62)], 4, 0))
    dune1 = below(np.array([int(round(78 - 9 * math.exp(-((x - 14) / 16.0) ** 2) - 4 * math.exp(-((x - 62) / 12.0) ** 2))) for x in range(W)]))
    dune2 = below(np.array([int(round(92 - 0.12 * x + 4 * math.sin(x / 13.0))) for x in range(W)]))
    front = below(np.array([int(round(121 + 4 * math.sin(x / 15.0 + 1) - 0.04 * x)) for x in range(W)]))
    pool = ell(46, 97, 21, 5.5)

    def scene(t, f):
        cv = sky.copy()
        stars(cv, f, 70, (0, 0, 79, 66), (P.n4, P.st, P.st2), 31, avoid=ell(*MOON, 9))
        # crescent moon with a halo
        for r, lo, hi in ((13, P.n0, P.n1), (13, P.n1, P.n2)):
            cv.fill(ell(*MOON, r) & cv.where(lo), hi)
        moon = ell(*MOON, 7) & ~ell(MOON[0] + 4, MOON[1] - 2, 6.5)
        cv.fill(moon, P.mo); cv.fill(moon & ~shift(moon, -1, 1), P.mo2)
        # shooting star
        k = (t - 0.3) / 0.1
        if 0 <= k < 1:
            x, y = int(8 + 30 * k), int(6 + 12 * k)
            for i, c in enumerate((P.st2, P.st2, P.st, P.n4, P.n3)):
                cv.px(x - i * 2, y - i, c); cv.px(x - i * 2 - 1, y - i, c)
        # ---- dunes, back to front: lit crest on the moon side, wind ripples on the lee
        cv.fill(far, P.d1); cv.fill(rim(far, 0, -1), P.d2)
        cv.fill(dune1, P.d2)
        cv.fill(rim(dune1, 0, -1), P.d4)
        cv.fill(shift(rim(dune1, 0, -1), 0, 1) & dune1 & (X > 12), P.d3)
        cv.fill(dune1 & (X < 14 - (Y - 69) * 1.2), P.d1)                     # the shadowed face
        cv.fill(dune2, P.d3)
        cv.fill(rim(dune2, 0, -1), P.d5)
        cv.fill(shift(rim(dune2, 0, -1), 0, 1) & dune2 & checker(), P.d4)
        for y in range(94, 116, 3):
            for x in range(W):
                if dune2[y, x] and (x + y * 2) % 11 < 6 and hashf(y, x // 11) < 0.7:
                    cv.px(x, y + int(round(math.sin(x / 5.0))), P.d2)
        # ---- the pool: the sky, the moon and the palms upside down
        cv.fill(grow(pool, 1), P.p1)
        cv.fill(pool, P.wa0)
        cv.fill(pool & (Y < 96), P.wa1)
        for i in range(9):
            x, y = 30 + hashi(34, i, 1), 94 + hashi(7, i, 2)
            if pool[y, x]:
                cv.px(x, y, P.st if (f + i * 5) % 24 > 4 else P.st2)
        mx = 57 + int(round(wave(t, 1)))
        for d in range(4):
            cv.h(mx - 1 + int(round(wave(t, 2, d * 0.25))), mx + 1 + int(round(wave(t, 2, d * 0.25))), 95 + d, P.mo if d % 2 == 0 else P.mo2)
        glints(cv, t, f, 6, (28, 94, 64, 100), P.wa2, 11, (2, 3))
        cv.fill(rim(pool, 0, 1) & pool, P.n0)
        # reeds and grass on the bank
        for i, x in enumerate(range(26, 68, 3)):
            yb = 97 + int(5.5 * math.sqrt(max(0, 1 - ((x - 46) / 21.0) ** 2)))
            hgt = 2 + hashi(4, i, 3)
            for k in range(hgt):
                cv.px(x + int(round(wave(t, 1, i * 0.07) * k / 3)), yb + 1 - k, P.p2 if k == hgt - 1 else P.p1)
        # ---- palms
        palm(cv, 22, 98, 40, 9, t, 0.0, (P.p0, P.p1, P.p2))
        palm(cv, 30, 96, 28, -5, t, 0.2, (P.p0, P.p1, P.p2))
        palm(cv, 70, 96, 24, -6, t, 0.45, (P.p0, P.p1, P.p2))
        # ---- camp: tent, fire, camel
        cv.sprite([
            "......T......",
            ".....TtT.....",
            "....TtttT....",
            "...TttdttT...",
            "..TtttdtttT..",
            ".TttttdttttT.",
            "TtttttdtttttT",
        ], {"T": P.tn2, "t": P.tn, "d": P.d0}, 4, 105)
        cv.px(10, 104, P.tn3)
        cv.sprite([
            "..........hh.",
            ".........hhhe",
            "...bb.bb.hh..",
            "..bbbbbbbbh..",
            ".bbbbbbbbbb..",
            ".bbbbbbbbbb..",
            ".ll.l..ll.l..",
        ], {"b": P.d1, "h": P.d1, "e": P.d0, "l": P.d0}, 58, 105)
        cv.h(60, 68, 112, P.d2)
        fx, fy = 30, 112
        fl = flick(f, [0, 1, 2, 1, 0, 2, 1, 2, 0, 1, 2, 0])
        # the fire's circle of light on the sand
        ring = ell(fx, fy + 1, 13 + (fl == 2), 4) & dune2
        cv.fill(ring & cv.where(P.d3), P.d4)
        cv.fill(ell(fx, fy + 1, 7, 2.2) & dune2, P.d5)
        cv.h(fx - 3, fx + 3, fy + 1, P.d0); cv.px(fx - 4, fy, P.d1); cv.px(fx + 4, fy, P.d1)
        flames = (["..y..", ".yY..", ".oYy.", "oyYyo", ".ooo."], [".y...", ".Yy..", ".yYo.", "oYYyo", ".ooo."], ["...y.", "..yY.", ".oYy.", "oyYYo", ".ooo."])[fl]
        cv.sprite(flames, {"o": P.f0, "y": P.f1, "Y": P.f2}, fx - 2, fy - 4)
        cv.px(fx, fy - 1, P.f3)
        cv.px(11, 110, P.f1 if fl else P.f0)            # light catching the tent flap
        for i in range(5):                                # sparks
            life = (t * 2 + i / 5) % 1.0
            cv.px(fx + int(round(3 * math.sin(TAU * (life + i * 0.3)))), fy - 5 - int(life * 14), P.f2 if life < 0.4 else (P.f1 if life < 0.75 else P.f0))
        # ---- near dune crest in shadow with dry grass
        cv.fill(front, P.d0)
        cv.fill(rim(front, 0, -1), P.d2)
        for i, x in enumerate((5, 9, 52, 58, 61, 74)):
            base = 121 + int(round(4 * math.sin(x / 15.0 + 1) - 0.04 * x))
            for b_ in (-1, 0, 1):
                for k in range(5 + (i + b_) % 3):
                    cv.px(x + b_ + int(round((b_ * 0.5 + wave(t, 1, i * 0.1) * 0.6) * k * 0.5)), base - k, P.d0 if k < 4 else P.d2)
        return cv.a

    return scene
