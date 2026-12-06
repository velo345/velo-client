"""The ten block wings. Each function paints its sprites pixel by pixel (pix.py) on a few stacked layers, hangs
them on bones and adds the few cuboids that give it depth. Canvas: x = out from the shoulder, y = down,
2 texels per model unit. Every glowing pixel is placed on purpose (cores, veins, edges, nozzles) - both wings
are the same model mirrored, so the glow is always symmetric."""
import math

import numpy as np

from model import Model, skin, TPU
from pix import Canvas, Mat, blade, feather

OUT = "#0b0910"
SCALE = 0.74      # on the player: the widest pairs span about 1.2 blocks a side


def flat_skin(w, h, d, mat, glow_faces=(), top=0.75, side=0.5, stripes=None):
    """A cuboid in one material: bevelled edges (light top-left, dark bottom-right), outlined.
    stripes = (other material index, rows per stripe): horizontal bands on the upright faces."""
    mats = mat if isinstance(mat, list) else [mat]

    def face(f, tw, th):
        c = Canvas(tw, th)
        full = c.rect(0, 0, tw, th)
        c.put(full, 0, top if f == "up" else side * 0.6 if f == "down" else side)
        if stripes and f not in ("up", "down"):
            c.put(full & ((c.Y // stripes[1]) % 2 == 1), stripes[0], side)
        if tw > 2 and th > 2:
            c.add(c.rim(full, 0, -1) | c.rim(full, -1, 0), 0.2)
            c.add(c.rim(full, 0, 1) | c.rim(full, 1, 0), -0.22)
        if f in glow_faces:
            c.set(c.erode(full, 1), 0.08)
            core = c.erode(full, 2)
            c.put(core, len(mats) - 1, c.radial(tw / 2 - 0.5, th / 2 - 0.5, max(tw, th) / 2 + 1, 1.0, 0.4), 1.0)
        return c.render(mats, outline=tw > 2 and th > 2)
    return skin(w, h, d, face)


def limb(c, pts, mat, width=3, v=0.55, knobs=True):
    """A limb through pts: lit on top, shadowed below, knobs at the joints."""
    m = c.path(pts, width)
    if knobs:
        for x, y in pts[1:-1]:
            m |= c.ellipse(x, y, width * 0.7 + 0.6)
    c.put(m, mat, v)
    c.add(c.rim(m, 0, -1), 0.28)
    c.add(c.rim(m, 0, 1), -0.3)
    return m


def scallop(a, b, depth, n=8):
    """Points from a to b sagging towards the wing's inside (a concave membrane edge)."""
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    l = math.hypot(dx, dy)
    nx, ny = -dy / l, dx / l
    return [(ax + dx * t + nx * depth * math.sin(math.pi * t), ay + dy * t + ny * depth * math.sin(math.pi * t)) for t in (i / n for i in range(n + 1))]


def lerp(a, b, t):
    return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)


def along(pts, t):
    """The point at t (0..1) along a polyline."""
    seg = [math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(pts, pts[1:])]
    d = t * sum(seg)
    for (a, b), l in zip(zip(pts, pts[1:]), seg):
        if d <= l:
            return lerp(a, b, d / l)
        d -= l
    return pts[-1]


def shadow(c, over, dx=0, dy=2, dv=-0.22):
    """The shadow a layer in front (mask over) casts on this one."""
    c.add(Canvas.shift(over, dx, dy) | Canvas.shift(over, dx, dy - 1), dv)


def place(m, bone, c, mats, hinge, z, **kw):
    img, emi = c.render(mats)
    m.plane(bone, img, emi, -hinge[0] / TPU, hinge[1] / TPU, z, **kw)


def cut(m, layers, mats, hinge, cuts):
    for c, z in layers:
        img, emi = c.render(mats)
        m.strips(img, emi, hinge, z, cuts)


def ux(hinge, x):
    return (x - hinge[0]) / TPU


def upt(hinge, p, z=1.2):
    return ((p[0] - hinge[0]) / TPU, (hinge[1] - p[1]) / TPU, z)


def mount(m, mat, w=2.2, h=3.0, d=1.2):
    m.box("root", (-0.7, -h / 2, 0.0), (w - 0.7, h / 2, d), flat_skin(w, h, d, mat), name="mount")


# ------------------------------------------------------------------ 1. Fiend: torn demon membrane on bone fingers
def fiend():
    m = Model("fiend", "Fiend Wings", description="Torn crimson membrane stretched over charcoal bone, ember veins still burning.",
              price=2500, accent="#ff5a2a", style="bat", glow="breathe", scale=SCALE)
    MEM = Mat(["#2a0716", "#4a0b1c", "#701223", "#9a1f2a", "#c23a33", "#e0623f"], OUT, dither=0.0)
    BONE = Mat(["#17131f", "#2a2436", "#423a52", "#625a76", "#8b83a0"], OUT, dither=0.0)
    CLAW = Mat(["#8a7260", "#c4ad90", "#ecdcc0", "#fff7e4"], OUT, dither=0.0)
    EMB = Mat(["#d2380c", "#ff7a1c", "#ffc04a", "#fff0b0"], None, dither=0.0)
    mats = [MEM, BONE, CLAW, EMB]
    W, H = 52, 66
    hinge = (3, 27)
    elbow, wrist = (10, 17), (19, 5)
    tips = [(50, 9), (51, 37), (36, 60), (12, 43)]
    c = Canvas(W, H)
    edge = [wrist, tips[0]] + scallop(tips[0], tips[1], 7.5)[1:] + scallop(tips[1], tips[2], 7.0)[1:] + scallop(tips[2], tips[3], 6.0)[1:]
    edge += [(5, 34), hinge]
    mem = c.poly(edge)
    spars = [(wrist, t) for t in tips[:3]] + [(hinge, wrist), (hinge, tips[3])]
    d = np.minimum.reduce([c.dist_line(a, b) for a, b in spars])
    # each panel: shadow under the fingers, a clean lit band in its middle, darker towards the root
    c.put(mem, 0, np.clip(0.16 + d / 7.5, 0, 0.74) * c.radial(wrist[0], wrist[1], 62, 0.82, 1.08))
    # the free edge: a lit hem two pixels in, like stretched skin catching the light
    inner = c.erode(mem, 1)
    hem = inner & ~c.erode(mem, 2) & (d > 2.5)
    c.add(hem, 0.2)
    # creases between the fingers
    for a, b in zip(tips, tips[1:]):
        mid = lerp(a, b, 0.5)
        c.add(c.line(lerp(wrist, mid, 0.3), lerp(wrist, mid, 0.8)) & mem, -0.16)
    # tears: two holes and two notches, each with a dark rim
    holes = c.ellipse(37, 27, 1.5, 2.4) | c.ellipse(27, 42, 1.3, 2.0) | c.poly([(40, 44), (44, 41), (43, 47)])
    c.set(c.dilate(holes) & mem, 0.05)
    c.erase(holes)
    back = c
    # ember veins on their own layer: one forked vein per panel, hottest at the finger it grows from
    v = Canvas(W, H)
    safe = c.erode(c.opaque(), 2)
    for a, b in zip(tips, tips[1:]):
        mid = lerp(a, b, 0.5)
        p, q = lerp(wrist, mid, 0.34), lerp(wrist, mid, 0.72)
        f1 = lerp(q, a, 0.3)
        f2 = lerp(q, b, 0.3)
        vm = (v.path([p, q, f1]) | v.path([q, f2])) & safe
        v.put(vm, 3, np.clip(1.0 - np.hypot(v.X - q[0], v.Y - q[1]) / 12, 0.1, 1), 1.0)
    # bones in front
    b = Canvas(W, H)
    for t in tips[:3]:
        fm = b.path([wrist, t], 2)
        b.put(fm, 1, b.lin(wrist[0], wrist[1], t[0], t[1], 0.75, 0.4))
        b.add(b.rim(fm, 0, -1), 0.2)
    fm = b.path([hinge, (5, 34), tips[3]], 2)
    b.put(fm, 1, 0.45)
    limb(b, [hinge, elbow, wrist], 1, 4, 0.55)
    for (tx, ty), (dx, dy) in zip(tips[:3], ((3, -1), (2, 3), (1, 3))):
        b.put(b.path([(tx, ty), (tx + dx, ty + dy)], 2), 2, 0.75)
    hook = b.poly([(17, 5), (21, 4), (24, -2), (20, 0)]) | b.path([(19, 4), (22, -1)], 2)
    b.put(hook, 2, b.lin(19, 5, 23, -1, 0.2, 1.0))
    b.put(b.ellipse(wrist[0], wrist[1], 3.0), 1, b.radial(wrist[0] - 1, wrist[1] - 1, 4, 0.9, 0.4))
    b.put(b.ellipse(wrist[0], wrist[1], 1.3), 3, b.radial(wrist[0], wrist[1], 2, 1.0, 0.5), 1.0)
    b.put(b.ellipse(elbow[0], elbow[1], 0.8), 3, 0.7, 1.0)
    shadow(back, b.opaque(), 0, 1, -0.2)
    cuts = [(0, 19, "root"), (19, 36, "mid"), (36, W, "tip")]
    m.bone("mid", "root", (ux(hinge, 19), 0, 1.2), axis="y", bend=2.0)
    m.bone("tip", "mid", (ux(hinge, 36), 0, 1.2), axis="y", bend=2.6, amp=0.03, hz=0.6)
    cut(m, [(back, 1.0), (v, 1.45), (b, 1.9)], mats, hinge, cuts)
    mount(m, BONE)
    return m


# ------------------------------------------------------------------ 2. Seraph: three rows of feathers under a gold band
def seraph():
    m = Model("seraph", "Seraph Wings", description="Long flight feathers swept back under three rows of coverts, the leading edge bound in gold.",
              price=2500, accent="#ffd66b", style="feathered", glow="breathe", scale=SCALE)
    WH = Mat(["#4f5f9c", "#7f90c8", "#aebce6", "#d6dff6", "#f1f4fd", "#ffffff"], "#2c3764", dither=0.0)
    GOLD = Mat(["#7a4212", "#b8741f", "#e8ae3c", "#ffdc78", "#fff6cc"], "#4a2808", dither=0.0)
    mats = [WH, GOLD]
    W, H = 58, 72
    hinge = (3, 27)
    arm = [hinge, (11, 17), (22, 6), (33, 6), (41, 11)]
    # flight feathers, outermost first: five long pointed primaries trailing out and down, then the secondaries
    # getting shorter towards the body - every tip at its own length
    flight = [((40, 11), (54, 37), 5.4), ((38, 10), (53, 51), 5.6), ((36, 9), (48, 62), 5.8), ((33, 9), (42, 68), 5.8), ((30, 9), (37, 62), 5.8),
              ((27, 9), (32, 59), 6.6), ((24, 10), (27, 52), 6.6), ((21, 11), (23, 49), 6.6), ((17, 14), (18, 43), 6.6),
              ((13, 18), (13, 41), 6.4), ((9, 22), (9, 36), 6.0), ((6, 25), (5, 34), 5.0)]
    n = len(flight)

    def at(k):
        """Base and tip of the flight row at k (0 = wing tip .. 1 = body)."""
        f = k * (n - 1)
        i = min(n - 2, int(f))
        return lerp(flight[i][0], flight[i + 1][0], f - i), lerp(flight[i][1], flight[i + 1][1], f - i)

    t1, t2, t3 = Canvas(W, H), Canvas(W, H), Canvas(W, H)
    for i, (base, tip, w) in enumerate(flight):
        feather(t1, base, tip, w, 0, 0.8, 0.42, shape="primary" if i < 5 else "feather", lit=0.12)
    # greater coverts: a row of their own count, so their edges never line up with the feathers under them
    for j in range(14):
        k = j / 13
        base, tip = at(k)
        feather(t2, (base[0], base[1] - 1), lerp(base, tip, 0.44 - 0.06 * math.sin(j * 2.1)), 5.6, 0, 0.92, 0.62, shaft=-0.08, shape="covert")
    # median coverts: short and round, then two rows of small scales over the arm itself
    for j in range(17):
        k = j / 16
        base, tip = at(k)
        feather(t3, (base[0], base[1] - 2), lerp(base, tip, 0.2 + 0.02 * math.sin(j * 1.7)), 4.8, 0, 1.0, 0.78, shaft=0, shape="covert", line=0.3)
    for row, back in ((0, 5.5), (1, 2.5)):
        for j in range(20, -1, -1):
            p = along(arm, 0.04 + 0.96 * j / 20)
            q, tip = at(1 - j / 20)
            dx, dy = tip[0] - q[0], tip[1] - q[1]
            l = math.hypot(dx, dy)
            c0 = (p[0] + dx / l * (back - 2.5) + (row * 0.7), p[1] + dy / l * (back - 2.5))
            sc = t3.ellipse(c0[0] + dx / l * 2, c0[1] + dy / l * 2, 2.3)
            t3.put(sc, 0, 0.95 - 0.1 * row)
            t3.set(t3.rim(sc, int(round(dx / l)), int(round(dy / l))), 0.62)
    # gold: one spar bound along the leading edge, a gem where the wing meets the back - nothing else
    spar = t3.path(arm, 2)
    t3.put(spar, 1, 0.5)
    t3.add(t3.rim(spar, 0, -1), 0.3)
    t3.add(t3.rim(spar, 0, 1), -0.2)
    t3.put(t3.poly([(40, 9), (45, 13), (40, 13)]), 1, 0.65)
    for k in (0.33, 0.62, 0.86):
        p = along(arm, k)
        t3.put(t3.rect(int(p[0]) - 1, int(p[1]) - 2, int(p[0]) + 2, int(p[1]) + 2), 1, 0.85)
    g = (6, 23)
    gem = t3.poly([(g[0], g[1] - 5), (g[0] + 4, g[1]), (g[0], g[1] + 5), (g[0] - 4, g[1])])
    t3.put(gem, 1, 0.4)
    core = t3.poly([(g[0], g[1] - 2), (g[0] + 1, g[1]), (g[0], g[1] + 2), (g[0] - 1, g[1])])
    t3.put(core, 1, 1.0, 0.85)
    shadow(t2, t3.opaque(), 0, 2, -0.2)
    shadow(t1, t2.opaque(), 0, 2, -0.2)
    cuts = [(0, 16, "root"), (16, 32, "mid"), (32, W, "tip")]
    m.bone("mid", "root", (ux(hinge, 16), 0, 1.2), axis="y", bend=1.8)
    m.bone("tip", "mid", (ux(hinge, 32), 0, 1.2), axis="y", bend=2.6, amp=0.035, hz=0.5)
    cut(m, [(t1, 1.0), (t2, 1.5), (t3, 2.0)], mats, hinge, cuts)
    mount(m, GOLD)
    return m


# ------------------------------------------------------------------ 3. Afterburner: armour plates on a thruster hub
def afterburner():
    m = Model("afterburner", "Afterburner Wings", description="White armour plates fanning off a thruster hub, cyan burn in every seam.",
              price=2500, accent="#4fe3ff", style="crystal", glow="chase", scale=SCALE)
    ST = Mat(["#1c2333", "#333f57", "#5a6a88", "#8fa0bd", "#c6d2e6", "#f4f8ff"], "#0d111c", dither=0.0)
    OR = Mat(["#8f2c06", "#d8520f", "#ff8a2a", "#ffc070"], "#0d111c", dither=0.0)
    CY = Mat(["#0f8fb8", "#35d2f5", "#a5f3ff", "#ffffff"], None, dither=0.0)
    mats = [ST, OR, CY]
    W, H = 60, 70
    hinge = (4, 30)
    hub = (15, 22)
    tips = [(58, 6), (56, 28), (44, 44), (30, 51)]
    widths = [10, 9, 8, 7]
    m.bone("fan", "root", upt(hinge, hub), axis="y", bend=1.6)
    for i, (tip, w) in enumerate(zip(tips, widths)):
        c = Canvas(W, H)
        base = lerp(hub, tip, 0.12)
        mk, t, s = blade(c, base, tip, w, "plate")
        c.put(mk, 0, 0.78 - 0.1 * t)
        # panel build-up: dark leading half, a seam, a stripe of orange, a chamfered dark tip
        c.set(mk & (s < -0.25), 0.62)
        c.set(mk & (s > -0.3) & (s < -0.18), 0.22)
        c.put(mk & (t > 0.56) & (t < 0.66) & (s > -0.18), 1, 0.6)
        c.put(mk & (t > 0.69) & (t < 0.72) & (s > -0.18), 1, 0.6)
        c.set(mk & (t > 0.86), 0.3)
        c.set(mk & (t > 0.84) & (t < 0.86), 0.12)
        c.add(c.rim(mk, 0, -1), 0.2)
        c.add(c.rim(mk, 0, 1), -0.2)
        # rivets and a vent
        for k in (0.2, 0.34, 0.48):
            p = lerp(base, tip, k)
            nx, ny = (tip[1] - base[1]), -(tip[0] - base[0])
            l = math.hypot(nx, ny)
            c.set(c.rect(int(p[0] - nx / l * w * 0.3), int(p[1] - ny / l * w * 0.3), int(p[0] - nx / l * w * 0.3) + 1, int(p[1] - ny / l * w * 0.3) + 1) & mk, 0.15)
        # the burn: one clean line down the seam, brightest at the hub
        seam = mk & (s > -0.2) & (s < -0.02) & (t > 0.08) & (t < 0.52)
        c.put(seam & c.erode(mk), 2, 1.0 - t * 1.2, 1.0)
        c.put(mk & (t > 0.9) & (np.abs(s) < 0.22) & c.erode(mk), 2, 0.8, 1.0)
        bone = m.bone(f"plate{i}", "fan", upt(hinge, hub), axis="z", bend=(i - 1.2) * 1.3, amp=0.012, hz=0.45, phase=i * 0.2)
        place(m, bone, c, mats, hinge, 1.0 + 0.35 * (3 - i), name=f"plate{i}")
    # cowl over the hub and the arm to the shoulder
    c = Canvas(W, H)
    arm = c.poly([(2, 27), (12, 17), (20, 15), (22, 21), (14, 28), (5, 33)])
    c.put(arm, 0, c.lin(4, 16, 16, 32, 0.6, 0.3))
    c.add(c.rim(arm, 0, -1) | c.rim(arm, -1, 0), 0.2)
    c.put(c.poly([(6, 26), (9, 23), (11, 25), (8, 28)]), 1, 0.6)
    disc = c.ellipse(hub[0], hub[1], 5.6)
    c.put(disc, 0, c.radial(hub[0] - 2, hub[1] - 2, 8, 0.9, 0.35))
    c.put(c.ellipse(hub[0], hub[1], 3.6), 0, 0.12)
    c.put(c.ellipse(hub[0], hub[1], 2.6), 2, c.radial(hub[0], hub[1], 3, 1.0, 0.2), 1.0)
    place(m, "root", c, mats, hinge, 2.5, name="cowl")
    # thruster: a block on the shoulder, the nozzle burning backwards
    m.box("root", (0.0, -3.4, 0.0), (4.0, 0.6, 3.4), flat_skin(4.0, 4.0, 3.4, [ST, CY], glow_faces=("south",)), name="thruster")
    return m


# ------------------------------------------------------------------ 4. Prism: crystal shards around a core
def prism():
    m = Model("prism", "Prism Wings", description="Cut crystal fanned out from a single core, light running along every ridge.",
              price=2500, accent="#9f7bff", style="crystal", glow="chase", scale=SCALE)
    VI = Mat(["#1c1050", "#3b1f96", "#6a3fdc", "#9d7cff", "#cdbcff", "#ffffff"], "#0e0830", dither=0.0)
    CY = Mat(["#0b2760", "#1458b0", "#2a9ae6", "#6fdcff", "#c9f6ff", "#ffffff"], "#08153a", dither=0.0)
    PK = Mat(["#470f5c", "#8a1fa6", "#cf4fd6", "#ff97ee", "#ffd9fa", "#ffffff"], "#2a0838", dither=0.0)
    LT = Mat(["#bfe9ff", "#ffffff"], None, dither=0.0)
    mats = [VI, CY, PK, LT]
    W, H = 60, 74
    hinge = (4, 36)
    hub = (13, 28)
    shards = [((24, 6), 7, 0), ((46, 2), 9, 2), ((58, 17), 10, 1), ((54, 40), 9, 0), ((40, 54), 7, 2), ((25, 55), 6, 1)]
    m.bone("fan", "root", upt(hinge, hub), axis="y", bend=1.6)

    def shard(c, base, tip, w, mat, glow=True):
        mk, t, s = blade(c, base, tip, w, "shard")
        # two facets split by the ridge: one catching the light, one in shade; a third facet caps the tip
        c.put(mk, mat, np.where(s < 0, 0.66 - 0.18 * t, 0.3 + 0.12 * t))
        cap = mk & (t > 0.66)
        c.set(cap & (s < 0), 0.82)
        c.set(cap & (s >= 0), 0.5)
        c.set(mk & (t < 0.16) & (s < 0), 0.48)
        c.set(mk & (t < 0.16) & (s >= 0), 0.18)
        ridge = c.line(lerp(base, tip, 0.06), lerp(base, tip, 0.95)) & c.erode(mk)
        c.put(ridge, 3, 1.0, 1.0 if glow else 0.0)
        # a glint: two white pixels on the lit facet
        g = lerp(base, tip, 0.4)
        nx, ny = (tip[1] - base[1]), -(tip[0] - base[0])
        l = math.hypot(nx, ny)
        gx, gy = int(g[0] + nx / l * w * 0.24), int(g[1] + ny / l * w * 0.24)
        c.set(c.rect(gx, gy, gx + 1, gy + 2) & mk, 1.0)
        return mk

    for i, (tip, w, mat) in enumerate(shards):
        c = Canvas(W, H)
        shard(c, lerp(hub, tip, 0.16), tip, w, mat)
        bone = m.bone(f"shard{i}", "fan", upt(hinge, hub), axis="z", bend=(i - 2.5) * 0.7, amp=0.02, hz=0.3, phase=i * 0.17, bob=0.012)
        place(m, bone, c, mats, hinge, 1.0 + 0.3 * (i % 3), name=f"shard{i}")
    # the core cluster on the shoulder: short crystals around a bright heart
    c = Canvas(W, H)
    for tip, w, mat in (((4, 22), 5, 1), ((22, 36), 5, 2), ((8, 40), 5, 0), ((20, 18), 5, 1)):
        shard(c, lerp(hub, tip, -0.25), tip, w, mat, glow=False)
    heart = c.poly([(hub[0], hub[1] - 5), (hub[0] + 5, hub[1]), (hub[0], hub[1] + 5), (hub[0] - 5, hub[1])])
    c.put(heart, 0, c.lin(hub[0] - 4, hub[1] - 4, hub[0] + 4, hub[1] + 4, 0.9, 0.4))
    c.put(c.erode(heart, 2), 3, 1.0, 1.0)
    place(m, "root", c, mats, hinge, 2.1, name="core")
    mount(m, VI, 2.0, 2.4, 1.2)
    return m


# ------------------------------------------------------------------ 5. Wyvern: scaled arm, horned spars, amber sail
def wyvern():
    m = Model("wyvern", "Wyvern Wings", description="An amber sail on emerald scale, a horn at the end of every spar.",
              price=2500, accent="#f0b040", style="bat", glow="breathe", scale=SCALE)
    SAIL = Mat(["#4a1c0a", "#7c3410", "#ad5a16", "#d98a24", "#f2bb48", "#ffe38a"], "#1c0a06", dither=0.0)
    SC = Mat(["#0a2420", "#11443a", "#1c6a52", "#2e9468", "#62c486", "#b4eeb0"], "#061512", dither=0.0)
    HORN = Mat(["#6e5a48", "#a8947a", "#dccdae", "#fff6dc"], "#1c120c", dither=0.0)
    RUNE = Mat(["#39c96a", "#9dff8a", "#eaffd0"], None, dither=0.0)
    mats = [SAIL, SC, HORN, RUNE]
    W, H = 60, 74
    hinge = (4, 33)
    elbow, wrist = (13, 21), (25, 8)
    tips = [(56, 3), (58, 31), (47, 54), (27, 60), (10, 49)]
    c = Canvas(W, H)
    edge = [wrist, tips[0]] + scallop(tips[0], tips[1], 6.0)[1:] + scallop(tips[1], tips[2], 5.5)[1:] + scallop(tips[2], tips[3], 5.0)[1:] + scallop(tips[3], tips[4], 4.0)[1:]
    edge += [(6, 41), hinge]
    sail = c.poly(edge)
    spars = [(wrist, t) for t in tips[:4]] + [(hinge, wrist), (hinge, tips[4])]
    d = np.minimum.reduce([c.dist_line(a, b) for a, b in spars])
    r = np.hypot(c.X - wrist[0], c.Y - wrist[1])
    c.put(sail, 0, np.clip(0.2 + d / 9.0, 0, 0.6) + np.clip(r / 60, 0, 1) * 0.3)
    # growth rings: two clean dark arcs around the wrist, and a lit hem
    for rad in (24, 38):
        c.add(sail & (np.abs(r - rad) < 0.8) & (d > 1.5), -0.2)
    c.add(c.erode(sail, 1) & ~c.erode(sail, 2) & (d > 2.5), 0.18)
    b = Canvas(W, H)
    for t in tips[:4]:
        fm = b.path([wrist, t], 2)
        b.put(fm, 1, b.lin(wrist[0], wrist[1], t[0], t[1], 0.7, 0.35))
        b.add(b.rim(fm, 0, -1), 0.2)
        # the horn at the end of the spar
        l = math.hypot(t[0] - wrist[0], t[1] - wrist[1])
        e = (t[0] + (t[0] - wrist[0]) / l * 5, t[1] + (t[1] - wrist[1]) / l * 5)
        hm = b.path([lerp(wrist, t, 0.93), e], 2)
        b.put(hm, 2, b.lin(t[0], t[1], e[0], e[1], 0.3, 1.0))
    fm = b.path([hinge, (6, 41), tips[4]], 2)
    b.put(fm, 1, 0.4)
    # the arm: thick, each scale a lit arc over a dark one
    arm = b.path([hinge, elbow, wrist], 6) | b.ellipse(elbow[0], elbow[1], 4.2) | b.ellipse(wrist[0], wrist[1], 4.2)
    k = (b.X * 0.8 + b.Y * 0.6)
    b.put(arm, 1, 0.5)
    b.set(arm & ((np.floor(k) % 4) == 0), 0.2)
    b.set(arm & ((np.floor(k) % 4) == 1), 0.78)
    b.add(b.rim(arm, 0, 1) | b.rim(arm, 1, 0), -0.25)
    # dorsal horns along the arm, the big one on the wrist
    for p, (dx, dy), ln in ((lerp(hinge, elbow, 0.5), (-2, -5), 1), (elbow, (-3, -6), 1), (lerp(elbow, wrist, 0.5), (-3, -6), 1)):
        hm = b.poly([(p[0] - 2, p[1] - 1), (p[0] + 2, p[1] - 2), (p[0] + dx, p[1] + dy)])
        b.put(hm, 2, b.lin(p[0], p[1], p[0] + dx, p[1] + dy, 0.2, 1.0))
    hm = b.poly([(wrist[0] - 3, wrist[1] - 2), (wrist[0] + 2, wrist[1] - 3), (wrist[0] + 3, wrist[1] - 9), (wrist[0] - 1, wrist[1] - 6)])
    b.put(hm, 2, b.lin(wrist[0], wrist[1] - 2, wrist[0] + 3, wrist[1] - 9, 0.2, 1.0))
    # runes: one diamond on each joint
    for p in (elbow, wrist, lerp(hinge, elbow, 0.2)):
        b.put(b.poly([(p[0], p[1] - 2), (p[0] + 2, p[1]), (p[0], p[1] + 2), (p[0] - 2, p[1])]), 3, b.radial(p[0], p[1], 3, 1.0, 0.0), 1.0)
    shadow(c, b.opaque(), 0, 1, -0.2)
    cuts = [(0, 25, "root"), (25, 41, "mid"), (41, W, "tip")]
    m.bone("mid", "root", (ux(hinge, 25), 0, 1.2), axis="y", bend=1.8)
    m.bone("tip", "mid", (ux(hinge, 41), 0, 1.2), axis="y", bend=2.6, amp=0.025, hz=0.45)
    cut(m, [(c, 1.0), (b, 1.7)], mats, hinge, cuts)
    mount(m, SC)
    return m


# ------------------------------------------------------------------ 6. Glimmer: fae wings, veined glass panels
def glimmer():
    m = Model("glimmer", "Glimmer Wings", description="Fae glass in a dark frame - violet at the root, mint at the rim, a row of lights on the edge.",
              price=2500, accent="#7ff0d8", style="feathered", glow="breathe", scale=SCALE)
    GL = Mat(["#3a1a8c", "#6a26c0", "#a83adf", "#e060d8", "#7cc4f6", "#84f0dc", "#eafff6"], None, dither=0.0)
    FR = Mat(["#140a30", "#22124c", "#3a2174", "#5a3aa6"], OUT, dither=0.0)
    LT = Mat(["#bffff0", "#ffffff"], None, dither=0.0)
    mats = [GL, FR, LT]
    W, H = 60, 80
    hinge = (4, 38)

    def panel(outline, root, rays, spots, window):
        frame, glass, lights = Canvas(W, H), Canvas(W, H), Canvas(W, H)
        shape = frame.poly(outline)
        r = np.hypot(frame.X - root[0], frame.Y - root[1])
        rmax = max(math.hypot(x - root[0], y - root[1]) for x, y in outline)
        veins = shape & ~frame.erode(shape, 2)
        for ray in rays:
            veins |= frame.line(root, ray) & shape
        # one cross vein, an arc two thirds out
        veins |= shape & (np.abs(r - rmax * 0.58) < 0.7)
        frame.put(veins, 1, np.clip(0.75 - r / rmax * 0.6, 0, 1))
        frame.set(frame.border(shape), 0.0)
        cells = shape & ~veins
        glass.put(cells, 0, np.clip(r / rmax * 1.02, 0, 1), 0.3)
        # the rim band stays dark with a row of lights; the cells next to the root are open (every other pixel)
        band = cells & ~frame.erode(shape, 5)
        glass.put(band, 1, 0.35)
        for sx, sy in spots:
            lights.put(lights.rect(sx, sy, sx + 2, sy + 2) & shape, 2, 0.0, 1.0)
            lights.put(lights.rect(sx, sy, sx + 1, sy + 1) & shape, 2, 1.0, 1.0)
        return glass, frame, lights

    fore = [(4, 37), (8, 23), (20, 10), (38, 3), (52, 2), (59, 5), (55, 16), (51, 27), (40, 36), (22, 40)]
    hind = [(4, 41), (22, 43), (37, 44), (45, 51), (47, 62), (43, 71), (40, 79), (37, 70), (29, 69), (18, 64), (9, 53)]
    m.bone("fore", "root", (1.5, 0, 1.2), axis="y", bend=2.2, amp=0.03, hz=0.7)
    m.bone("hind", "root", (1.5, 0, 1.0), axis="y", bend=3.4, amp=0.05, hz=0.7, phase=0.2)
    for name, bone, outline, root, rays, spots, z in (
            ("fore", "fore", fore, (4, 37), [(20, 10), (38, 3), (57, 5), (53, 22), (46, 31), (32, 38)],
             [(46, 5), (53, 6), (52, 14), (49, 23), (43, 30)], 1.3),
            ("hind", "hind", hind, (4, 41), [(37, 44), (46, 56), (40, 78), (29, 69), (18, 64)],
             [(42, 53), (43, 61), (39, 68), (30, 65), (21, 61)], 0.9)):
        glass, frame, lights = panel(outline, root, rays, spots, True)
        place(m, bone, glass, mats, hinge, z, name=name + "_glass")
        place(m, bone, frame, mats, hinge, z + 0.45, name=name + "_frame")
        place(m, bone, lights, mats, hinge, z + 0.8, name=name + "_lights")
    mount(m, FR, 2.0, 3.6, 1.0)
    return m


# ------------------------------------------------------------------ 7. Fracture: void slabs that don't touch
def fracture():
    m = Model("fracture", "Fracture Wings", description="A wing that broke and never fell: void shards adrift in the shape it had, light bleeding through the cracks.",
              price=2500, accent="#c04bff", style="crystal", glow="breathe", scale=SCALE)
    VO = Mat(["#08060f", "#141024", "#221b3e", "#34295c", "#4e3f86", "#7a68b8"], "#030208", dither=0.0)
    RF = Mat(["#6a1fd0", "#b548ff", "#e9a8ff", "#ffffff"], None, dither=0.0)
    mats = [VO, RF]
    W, H = 60, 76
    hinge = (4, 36)
    rift = (9, 33)
    # (base, tip, width): three blocks of the broken leading edge climbing up and out, then the shards that were its
    # feathers - long at the wing tip, short at the body, none touching another
    slabs = [((11, 27), (20, 15), 9), ((22, 12), (35, 5), 9), ((38, 5), (51, 9), 8),
             ((53, 14), (58, 37), 7), ((46, 16), (52, 50), 8), ((39, 17), (43, 59), 8), ((31, 20), (33, 53), 8),
             ((23, 26), (23, 49), 7), ((15, 34), (14, 47), 6), ((48, 56), (47, 66), 4), ((36, 60), (36, 69), 4)]
    m.bone("inner", "root", (ux(hinge, 12), 0, 1.2), axis="y", bend=1.4)
    m.bone("outer", "inner", (ux(hinge, 36), 0, 1.2), axis="y", bend=2.4)
    for i, (base, tip, w) in enumerate(slabs):
        c = Canvas(W, H)
        mk, t, s = blade(c, base, tip, w, "slab")
        cx, cy = lerp(base, tip, 0.5)
        # cut stone: one face lit, one in shade, split along its length; bevelled; the cut end towards the rift edged in light
        c.put(mk, 0, np.where(s < 0.1, 0.66, 0.34) - 0.12 * t)
        c.add(c.rim(mk, 0, -1) | c.rim(mk, -1, 0), 0.2)
        c.add(c.rim(mk, 0, 1) | c.rim(mk, 1, 0), -0.22)
        inner = c.erode(mk)
        c.put(inner & (t < 0.09), 1, 0.4, 0.9)
        # the crack: one line down the split, forking once, brightest at the root
        q = lerp(base, tip, 0.5)
        f = (lerp(base, tip, 0.72)[0] + (tip[1] - base[1]) / math.hypot(tip[0] - base[0], tip[1] - base[1]) * w * 0.3,
             lerp(base, tip, 0.72)[1] - (tip[0] - base[0]) / math.hypot(tip[0] - base[0], tip[1] - base[1]) * w * 0.3)
        cm = (c.path([lerp(base, tip, 0.08), q, lerp(base, tip, 0.8)]) | (c.path([q, f]) if w >= 6 else np.zeros_like(mk))) & inner
        c.put(cm, 1, np.clip(1.0 - t * 0.9, 0.25, 1), 1.0)
        parent = "inner" if cx < 36 else "outer"
        bone = m.bone(f"slab{i}", parent, upt(hinge, base), axis="z", bend=0.5, amp=0.035 + 0.012 * (i % 3), hz=0.22 + 0.05 * (i % 4), phase=i * 0.29, bob=0.014 + 0.006 * (i % 3))
        place(m, bone, c, mats, hinge, 0.9 + 0.5 * (i % 3), thick=0.8, name=f"slab{i}")
    c = Canvas(W, H)
    ring = c.poly([(rift[0], rift[1] - 8), (rift[0] + 4, rift[1]), (rift[0], rift[1] + 8), (rift[0] - 4, rift[1])])
    c.put(ring, 0, 0.3)
    lens = c.poly([(rift[0], rift[1] - 6), (rift[0] + 2, rift[1]), (rift[0], rift[1] + 6), (rift[0] - 2, rift[1])])
    c.put(lens, 1, np.clip(1.0 - np.abs(c.Y - rift[1]) / 7, 0, 1), 1.0)
    place(m, "root", c, mats, hinge, 1.6, name="rift")
    mount(m, VO, 2.0, 2.6, 1.2)
    return m


# ------------------------------------------------------------------ 8. Inferno: drawn tongues of fire on a charred arm
def inferno():
    m = Model("inferno", "Inferno Wings", description="A charred arm and nothing on it but fire - every tongue burning from white heart to red edge.",
              price=2500, accent="#ff8a1a", style="feathered", glow="flicker", scale=SCALE)
    FL = Mat(["#7a0c08", "#c21e08", "#f2500c", "#ff961c", "#ffd040", "#fff6b8"], "#3c0406", dither=0.0)
    CH = Mat(["#120c0e", "#231619", "#3a2226", "#573238"], OUT, dither=0.0)
    mats = [FL, CH]
    W, H = 58, 78
    hinge = (4, 40)
    arm = [hinge, (13, 27), (27, 19), (45, 22)]
    m.bone("mid", "root", (ux(hinge, 20), 0, 1.2), axis="y", bend=1.8)
    m.bone("tip", "mid", (ux(hinge, 35), 0, 1.2), axis="y", bend=2.4)

    def tongue(c, base, tip, w, wob, ph):
        mk, t, s = blade(c, base, tip, w, "flame", wobble=wob, waves=1.0, phase=ph)
        # heat: hottest in the heart near the root, cooling to the edge and the tip - hard bands, no noise
        heat = np.clip(1 - np.abs(s), 0, 1) ** 0.8 * (1.0 - 0.72 * t)
        c.put(mk, 0, np.clip(heat * 1.25 - 0.05, 0, 1))
        c.emi[mk] = np.where(heat[mk] > 0.2, 1.0, 0.0)
        return mk

    hang = [((56, 42), 10, 0.3, 1.6, 0.0, "tip"), ((53, 60), 11, 0.46, 1.8, 0.9, "tip"), ((44, 73), 12, 0.62, 2.0, 1.8, "tip"),
            ((31, 68), 11, 0.76, 1.8, 2.7, "mid"), ((20, 59), 10, 0.88, 1.5, 3.6, "root"), ((10, 52), 8, 0.98, 1.0, 4.5, "root")]
    for i, (tip, w, k, wob, ph, parent) in enumerate(hang):
        c = Canvas(W, H)
        base = along(arm, 1 - k * 0.92)
        tongue(c, (base[0], base[1] - 1), tip, w, wob, ph)
        bone = m.bone(f"flame{i}", parent, upt(hinge, base), axis="z", amp=0.07, hz=1.1 + 0.17 * (i % 3), phase=i * 0.21, bend=1.2)
        place(m, bone, c, mats, hinge, 0.9 + 0.3 * (i % 2), name=f"flame{i}")
    # the licks rising off the arm share one layer per segment
    licks = Canvas(W, H)
    for (tip, w, k, ph) in (((49, 9), 6, 0.08, 0.5), ((36, 5), 7, 0.36, 1.4), ((23, 7), 6, 0.6, 2.3), ((11, 15), 5, 0.82, 3.2)):
        base = along(arm, 1 - k)
        tongue(licks, (base[0], base[1] + 1), tip, w, 0.8, ph)
    # the arm in front: charred, a seam of fire along it, a white-hot knot on each joint
    a = Canvas(W, H)
    limb(a, arm, 1, 4, 0.5)
    a.put(a.poly([(44, 20), (50, 22), (44, 25)]), 1, 0.4)
    seam = a.path([lerp(arm[0], arm[1], 0.35), arm[1], arm[2], lerp(arm[2], arm[3], 0.8)], 1)
    a.put(seam, 0, 0.75, 1.0)
    for p in arm[1:3]:
        a.put(a.ellipse(p[0], p[1], 1.5), 0, 1.0, 1.0)
    cuts = [(0, 20, "root"), (20, 35, "mid"), (35, W, "tip")]
    cut(m, [(licks, 1.3), (a, 1.9)], mats, hinge, cuts)
    mount(m, CH)
    return m


# ------------------------------------------------------------------ 9. Bumble: veined panes on a striped pack
def bumble():
    m = Model("bumble", "Bumble Wings", description="Two glassy panes a side on a fuzzy striped pack. They never stop buzzing.",
              price=2250, accent="#ffc928", style="feathered", glow="none", scale=SCALE)
    PANE = Mat(["#7fb4dc", "#a9d3ee", "#d2ecfa", "#f2fbff", "#ffffff"], None, dither=0.0)
    VEIN = Mat(["#2c1a0c", "#4e3014", "#7a4f1c", "#a87a2c"], "#1c1008", dither=0.0)
    YEL = Mat(["#a85f06", "#e09a14", "#ffc928", "#ffe46a", "#fff6b8"], "#3a2206", dither=0.3)
    BLK = Mat(["#140e0a", "#261a12", "#3a2a1c", "#54402c"], "#0a0604", dither=0.3)
    mats = [PANE, VEIN, YEL]
    W, H = 46, 56
    hinge = (4, 30)

    def pane(base, tip, w, skew, ribs):
        glass, veins = Canvas(W, H), Canvas(W, H)
        mk, t, s = blade(glass, base, tip, w, "petal", skew=skew)
        glass.put(mk, 0, np.clip(0.35 + 0.5 * t - 0.2 * s, 0, 1))
        # a clean glint: two parallel strokes across the pane
        for off in (0.36, 0.44):
            glass.set(mk & (np.abs(t - off - s * 0.1) < 0.02) & (np.abs(s) < 0.6), 1.0)
        lead = mk & (s < -0.72)
        v = veins.border(mk) | lead
        for a, b in ribs:
            v |= veins.line(lerp(base, tip, a), (lerp(base, tip, b)[0] + (tip[1] - base[1]) * 0.16, lerp(base, tip, b)[1] - (tip[0] - base[0]) * 0.16 + w * 0.4)) & mk
        v |= veins.line(base, lerp(base, tip, 0.9)) & mk
        veins.put(v, 1, np.clip(0.9 - t * 0.7, 0, 1))
        # pollen lights: the three vein ends on the rim
        return glass, veins

    m.bone("fore", "root", (0.6, 0, 1.2), axis="y", amp=0.3, hz=9.0, bend=1.0)
    m.bone("hind", "root", (0.6, 0, 1.0), axis="y", amp=0.26, hz=9.0, phase=0.18, bend=1.4)
    for name, base, tip, w, skew, z, ribs in (("fore", (5, 28), (43, 9), 17, 0.08, 1.3, [(0.2, 0.5), (0.4, 0.7), (0.6, 0.85)]),
                                              ("hind", (5, 31), (35, 45), 13, -0.06, 0.9, [(0.25, 0.55), (0.5, 0.8)])):
        glass, veins = pane(base, tip, w, skew, ribs)
        place(m, name, glass, mats, hinge, z, name=name + "_glass")
        place(m, name, veins, mats, hinge, z + 0.45, name=name + "_veins")
    # the pack: fuzzy yellow and black bands, a glowing honey cell on its back
    sk = flat_skin(3.2, 6.0, 2.2, [YEL, BLK, Mat(["#ffb400", "#ffe46a", "#fff8c8"], None, 0.0)], stripes=(1, 3))
    m.box("root", (-0.8, -3.6, 0.0), (2.4, 2.4, 2.2), sk, name="pack")
    return m


# ------------------------------------------------------------------ 10. Shogun: a war fan, pleat by pleat
def shogun():
    m = Model("shogun", "Shogun Wings", description="A lacquered war fan a side, opening and closing with every beat, the rising sun in gold across its pleats.",
              price=2500, accent="#e8b23c", style="crystal", glow="breathe", scale=SCALE)
    PA = Mat(["#4a0814", "#7a0e1c", "#a81824", "#cf2c2c", "#ea5a40"], "#22040a", dither=0.0)
    LA = Mat(["#0c0a10", "#1c1820", "#2e2832", "#463e4a"], OUT, dither=0.0)
    GO = Mat(["#7a4a10", "#b8801e", "#e8b23c", "#ffe07a", "#fff6c8"], "#3a2006", dither=0.0)
    mats = [PA, LA, GO]
    W, H = 58, 70
    P = (6, 56)
    hinge = (6, 50)
    R0, R1, RP = 7, 44, 15
    a0, a1, n = -98.0, 4.0, 7
    sun = (P[0] + 33 * math.cos(math.radians(-47)), P[1] + 29 * math.sin(math.radians(-47)))

    def d(a, r):
        return (P[0] + r * math.cos(math.radians(a)), P[1] + r * math.sin(math.radians(a)))

    radii = [33, 38, 42, 45, 46, 43, 38]
    for i in range(n):
        R1 = radii[i]
        c = Canvas(W, H)
        lo = a0 + (a1 - a0) * i / n
        hi = a0 + (a1 - a0) * (i + 1) / n
        mid = (lo + hi) / 2
        ang = np.degrees(np.arctan2(c.Y - P[1], c.X - P[0]))
        r = np.hypot(c.X - P[0], c.Y - P[1])
        leaf = c.poly([d(lo - 4, RP), d(lo - 4, R1 - 1), d(mid, R1 + 1.5), d(hi, R1 - 1), d(hi, RP)])
        # a pleat: one half in light, one in shade, a hard fold between
        c.put(leaf, 0, np.where(ang < mid, 0.72, 0.36) - np.clip((r - RP) / (R1 - RP), 0, 1) * 0.08)
        # the sun and its rays, drawn across all pleats in gold
        sd = np.hypot(c.X - sun[0], c.Y - sun[1])
        sa = np.degrees(np.arctan2(c.Y - sun[1], c.X - sun[0]))
        disc = leaf & (sd < 7.5)
        rays = leaf & (sd > 9.5) & (sd < 30) & ((np.floor((sa + 360) / 15) % 2) == 0) & (r < R1 - 5.5)
        c.put(rays, 2, np.where(ang < mid, 0.5, 0.25))
        c.put(disc, 2, np.where(ang < mid, 0.85, 0.6), 0.55)
        # gold hem along the top, dark line under it
        hem = leaf & (r > R1 - 4.5)
        c.put(hem, 2, np.where(ang < mid, 0.7, 0.4))
        c.put(leaf & (r > R1 - 5.5) & (r <= R1 - 4.5), 1, 0.2)
        # the rib: lacquer from the rivet to the hem, a gold cap; the two guards are broad
        guard = i in (0, n - 1)
        ga = lo if i < n - 1 else hi - 1
        rib = c.line(d(lo if not guard else ga, R0), d(lo if not guard else ga, R1 - 1), 3 if guard else 1)
        c.put(rib, 1, 0.7 if guard else 0.45)
        if guard:
            c.add(c.rim(rib, -1, 0) | c.rim(rib, 0, -1), 0.25)
            for rr in (18, 25, 32):
                c.put(rib & (np.abs(r - rr) < 1.2), 2, 0.7)
        cap = d(lo if not guard else ga, R1 - 1)
        c.put(c.ellipse(cap[0], cap[1], 1.2), 2, 0.9, 1.0)
        bone = m.bone(f"slat{i}", "root", upt(hinge, P), axis="z", bend=(3 - i) * 0.4)
        place(m, bone, c, mats, hinge, 0.9 + 0.16 * i, name=f"slat{i}")
    # rivet and tassel
    c = Canvas(W, H)
    c.put(c.ellipse(P[0], P[1], 3.4), 2, c.radial(P[0] - 1, P[1] - 1, 4.5, 1.0, 0.3))
    c.put(c.ellipse(P[0], P[1], 1.2), 2, 1.0, 1.0)
    place(m, "root", c, mats, hinge, 2.3, name="rivet")
    c = Canvas(W, H)
    cord = c.path([(P[0], P[1] + 2), (P[0] + 1, P[1] + 7)], 1)
    c.put(cord, 0, 0.8)
    c.put(c.ellipse(P[0] + 1, P[1] + 8, 1.6), 2, 0.8)
    fr = c.rect(P[0] - 1, P[1] + 10, P[0] + 4, P[1] + 14)
    c.put(fr, 0, np.where((c.X % 2) == 0, 0.9, 0.5))
    m.bone("tassel", "root", upt(hinge, (P[0], P[1] + 2)), axis="z", bend=3.0, amp=0.12, hz=0.55)
    place(m, "tassel", c, mats, hinge, 2.3, name="tassel")
    return m


ALL = [fiend, seraph, afterburner, prism, wyvern, glimmer, fracture, inferno, bumble, shogun]
