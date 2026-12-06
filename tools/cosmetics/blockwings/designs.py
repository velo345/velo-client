"""The ten block wings, built the way the owner's own Blockbench wings are (Fast Client: dragon_ember, bat_black):
  - one group per wing, pivot on the shoulder; the whole wing swings on it
  - the FRAME is chunky cuboids all centred on one plane: a square shoulder block, upper arm and forearm in two
    tapering pieces each, square elbow and wrist blocks, fingers in tapering pieces with a knuckle block, pale claws
  - the SURFACE is a flat plane in the middle of the frame (membrane, feathers, leaves), about 2.85 texels a unit,
    a smooth pixel gradient from dark at the arm to bright at the edge; big feathers and plates are thin boxes
  - posed up and out, the wrist above the head, about 26 units (1.6 blocks) a side
Design coordinates: x = out from the shoulder, y = down; one coordinate is DU model units."""
import math

import numpy as np

import model
from model import Model, skin
from pix import Canvas, Mat, blade, feather

K = 5 / 3            # texels per design coordinate
DU = 0.585           # model units per design coordinate
model.TPU = K / DU   # 2.85 texels a unit, like the reference
TPU = model.TPU
OUT = "#0b0910"
ZC = 2.0             # the wing's plane, units behind the hinge
LIFT = 2.5           # the reference's shoulder sits this much higher than Velo's hinge


def Sheet(w, h):
    return Canvas(w, h, K)


def lerp(a, b, t):
    return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)


def along(pts, t):
    seg = [math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(pts, pts[1:])]
    d = t * sum(seg)
    for (a, b), l in zip(zip(pts, pts[1:]), seg):
        if d <= l:
            return lerp(a, b, d / l)
        d -= l
    return pts[-1]


def scallop(a, b, depth, n=10):
    """Points from a to b sagging towards the wing's inside (depth > 0) or bulging out (depth < 0)."""
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    l = math.hypot(dx, dy)
    nx, ny = -dy / l, dx / l
    return [(ax + dx * t + nx * depth * math.sin(math.pi * t), ay + dy * t + ny * depth * math.sin(math.pi * t)) for t in (i / n for i in range(n + 1))]


def rags(a, b, depth, towards, teeth=4):
    """A torn edge from a to b: long streamers with deep cuts between them (cut towards the point `towards`)."""
    pts = [a]
    for i in range(teeth):
        t0, t1 = (i + 0.5) / teeth, (i + 1) / teeth
        cut = lerp(lerp(a, b, t0), towards, depth * (0.7 + 0.3 * math.sin(i * 2.3 + 1)))
        tip = lerp(lerp(a, b, t1), towards, -0.07 * (1 + math.sin(i * 1.7)))
        pts += [cut, tip if i < teeth - 1 else b]
    return pts


def bar_skin(length, t, d, mat, tipward=0.0):
    """A frame block: lit top, shaded underside, a dark line at each end like the reference's bone pieces."""
    def face(f, tw, th):
        c = Canvas(tw, th)
        full = c.rect(0, 0, tw, th)
        grad = tipward * (c.X / max(1, tw - 1) - 0.5)
        if f in ("north", "south"):
            v = np.where(c.Y == 0, 0.85, np.where(c.Y >= th - 1, 0.3, 0.58)) if th > 1 else 0.6
            c.put(full, 0, v + grad)
            if tw > 3:
                c.set(full & ((c.X == 0) | (c.X == tw - 1)), 0.0)
        elif f == "up":
            c.put(full, 0, 0.92 + grad)
        elif f == "down":
            c.put(full, 0, 0.18)
        else:
            c.put(full, 0, 0.42)
        return c.render([mat], outline=False)
    return skin(length, t, d, face)


class Wing:
    """One wing half built from design points; everything hangs on the wing's one group."""

    def __init__(self, m, hinge, elbow, wrist):
        self.m, self.hinge, self.elbow, self.wrist = m, hinge, elbow, wrist
        self.n = 0

    def u(self, p):
        return ((p[0] - self.hinge[0]) * DU, (self.hinge[1] - p[1]) * DU + LIFT)

    def bar(self, a, b, t, d, mat, tipward=0.0, over=0.0, dz=0.0):
        ax, ay = self.u(a)
        bx, by = self.u(b)
        length = math.hypot(bx - ax, by - ay) + over
        ang = math.degrees(math.atan2(by - ay, bx - ax))
        self.n += 1
        self.m.box("root", (ax, ay - t / 2, ZC + dz - d / 2), (ax + length, ay + t / 2, ZC + dz + d / 2), bar_skin(length, t, d, mat, tipward),
                   rot=(0, 0, ang), origin=(ax, ay, ZC + dz), name=f"bar{self.n}")

    def taper(self, a, b, sizes, mat, tipward=0.0):
        """A bone from a to b in len(sizes) pieces, each thinner than the last."""
        n = len(sizes)
        for i, t in enumerate(sizes):
            self.bar(lerp(a, b, i / n), lerp(a, b, (i + 1) / n), t, t, mat, tipward, over=0.15)

    def block(self, p, size, mat, turn=0.0, dz=0.0):
        x, y = self.u(p)
        self.n += 1
        self.m.box("root", (x - size / 2, y - size / 2, ZC + dz - size / 2), (x + size / 2, y + size / 2, ZC + dz + size / 2), bar_skin(size, size, size, mat),
                   rot=(0, 0, turn), origin=(x, y, ZC + dz), name=f"block{self.n}")

    def spike(self, p, direction, length, t, mat):
        """A two-step claw or horn from p along direction (design vector), length in units."""
        l = math.hypot(*direction)
        dx, dy = direction[0] / l, direction[1] / l
        mid = (p[0] + dx * length / DU * 0.58, p[1] + dy * length / DU * 0.58)
        end = (p[0] + dx * length / DU, p[1] + dy * length / DU)
        self.bar(p, mid, t, t, mat, tipward=0.2)
        self.bar(mid, end, t * 0.58, t * 0.58, mat, tipward=0.3)

    def arm(self, mat, joint=None, k=1.0, blocks=(3.4, 2.9, 3.1)):
        """Shoulder block, upper arm, elbow block, forearm, wrist block - the reference's proportions times k."""
        joint = joint or mat
        self.taper(self.hinge, self.elbow, (2.7 * k, 2.16 * k), mat)
        self.taper(self.elbow, self.wrist, (2.16 * k, 1.8 * k), mat)
        for p, s in zip((self.hinge, self.elbow, self.wrist), blocks):
            self.block(p, s * k, joint)

    def finger(self, pts, mat, claw=None, k=1.0, knuckle=None):
        """A finger wrist -> knuckle -> tip: two pieces, a knuckle block, three thinning pieces, a pale claw."""
        self.taper(pts[0], pts[1], (1.44 * k, 1.26 * k), mat)
        if len(pts) > 2:
            self.block(pts[1], 1.62 * k, knuckle or mat)
            self.taper(pts[1], pts[2], (1.17 * k, 0.95 * k, 0.8 * k), mat)
        if claw is not None:
            a, b = pts[-2], pts[-1]
            self.spike(b, (b[0] - a[0], b[1] - a[1]), 1.9 * k, 0.75 * k, claw)

    def slat(self, base, tip, width, depth, dz, paint, edge_mat):
        """A thin box from base to tip (a big feather, a plate): paint(canvas, tw, th) draws it lying along +x."""
        ax, ay = self.u(base)
        bx, by = self.u(tip)
        length = math.hypot(bx - ax, by - ay)
        ang = math.degrees(math.atan2(by - ay, bx - ax))
        tw, th = max(2, int(round(length * TPU))), max(2, int(round(width * TPU)))
        c = Canvas(tw, th)
        mats = paint(c, tw, th)
        img, emi = c.render(mats)
        edge = bar_skin(length, width, depth, edge_mat)
        sk = {"south": (img, emi), "north": (img[:, ::-1].copy(), emi[:, ::-1].copy()), "up": edge["up"], "down": edge["down"], "east": edge["east"]}
        self.n += 1
        self.m.box("root", (ax, ay - width / 2, ZC + dz - depth / 2), (ax + length, ay + width / 2, ZC + dz + depth / 2), sk,
                   rot=(0, 0, ang), origin=(ax, ay, ZC + dz), name=f"slat{self.n}")

    def surface(self, layers, mats):
        """Flat planes in the middle of the frame, dz units in front of it."""
        for c, dz in layers:
            img, emi = c.render(mats)
            self.m.plane("root", img, emi, -self.hinge[0] * DU, self.hinge[1] * DU + LIFT, ZC - 0.1 + dz, thick=0.2, name=f"surface{len(self.m.parts)}")


def membrane(c, hinge, elbow, wrist, fingers, inner, depths, mat=0, v=(0.12, 0.95), veins=1, tatter=(), ragged=None, hem=None):
    """A membrane like the reference's: a smooth gradient from dark at the arm to bright at the edge, a shadow along
    each finger, fine veins, a dark hem line. ragged: tear the edge into streamers. hem: (material, width) band."""
    tips = [f[-1] for f in fingers]
    edge = [wrist] + list(fingers[0][1:])
    ends = tips + [inner]
    for i, (a, b) in enumerate(zip(ends, ends[1:])):
        edge += (rags(a, b, ragged, wrist) if ragged else scallop(a, b, depths[i]))[1:]
    edge += [hinge, elbow]
    mem = c.poly(edge)
    spars = [(a, b) for f in fingers for a, b in zip(f, f[1:])] + [(hinge, elbow), (elbow, wrist)]
    d = np.minimum.reduce([c.dist_line(a, b) for a, b in spars])
    reach = np.minimum(c.dist_line(hinge, elbow), c.dist_line(elbow, wrist))
    far = max(max(math.hypot(t[0] - wrist[0], t[1] - wrist[1]), math.hypot(t[0] - hinge[0], t[1] - hinge[1])) for t in tips)
    c.put(mem, mat, v[0] + (v[1] - v[0]) * np.clip(reach / (far * 0.8), 0, 1) ** 0.9 - 0.1 * np.clip(1 - d / 2.0, 0, 1))
    for f in fingers[:-1] if veins else ():
        a, b = f[0], f[-1]
        l = math.hypot(b[0] - a[0], b[1] - a[1])
        nx, ny = -(b[1] - a[1]) / l, (b[0] - a[0]) / l
        for k in ((0.45, 0.75) if veins > 1 else (0.6,)):
            p = lerp(a, b, k)
            q = (p[0] + nx * 5 + (b[0] - a[0]) / l * 3, p[1] + ny * 5 + (b[1] - a[1]) / l * 3)
            c.add(c.line(p, q) & c.erode(mem), -0.1)
    if hem:
        band = mem & ~c.erode(mem, hem[1]) & (d > 1.5)
        c.put(band, hem[0], 0.45 + 0.4 * np.clip(reach / far, 0, 1))
    holes = np.zeros_like(mem)
    for hx, hy, rx, ry in tatter:
        holes |= c.ellipse(hx, hy, rx, ry)
    if holes.any():
        c.erase(holes)
    return mem


def skinned(id, name, description, accent, mem_ramp, frame_ramp, claw_ramp, hinge, elbow, wrist, fingers, inner, depths, spikes=(),
            tatter=(), veins=1, k=1.0, v=(0.12, 0.95), joint_ramp=None, canvas=(48, 62), ragged=None, hem_ramp=None, outline=OUT, thumb=True):
    """A skin wing on a cuboid frame. fingers: lists of design points starting at the wrist."""
    m = Model(id, name, description=description, price=2500, accent=accent, style="bat", glow="none", scale=1.0)
    mats = [Mat(mem_ramp, outline, dither=0.3)] + ([Mat(hem_ramp, outline, dither=0.0)] if hem_ramp else [])
    FR = Mat(frame_ramp, None, dither=0.0)
    CL = Mat(claw_ramp, None, dither=0.0)
    JO = Mat(joint_ramp, None, dither=0.0) if joint_ramp else FR
    w = Wing(m, hinge, elbow, wrist)
    c = Sheet(*canvas)
    membrane(c, hinge, elbow, wrist, fingers, inner, depths, 0, v, veins, tatter, ragged, (1, 2) if hem_ramp else None)
    w.surface([(c, 0.0)], mats)
    for f in fingers:
        w.finger(f, FR, CL, k, JO)
    w.arm(FR, JO, k)
    if thumb:
        w.spike(wrist, (0.3, -1), 2.6 * k, 0.9 * k, CL)
    for p, direction, length in spikes:
        w.spike(p, direction, length, 0.9 * k, CL)
    return m


H0 = (3, 30)
BONE = ["#6e6456", "#a89c86", "#d6ccb4", "#f6f0dc"]
GOLD = ["#9a6614", "#d49a2a", "#f6cc54", "#fff2b0"]


# 1. skeletal: the bare frame, every joint a block, fingers curling down; only scraps of skin left at the arm
def skeletal():
    return skinned("skeletal", "Skeletal Wings", "What is left of a wing: bleached bone and a few grey rags of skin.", "#d8d2c0",
                   ["#111118", "#1a1a24", "#252532", "#333342", "#444456", "#58586c", "#70708a"], BONE, ["#a89c86", "#d6ccb4", "#f6f0dc", "#ffffff"],
                   H0, (9, 19), (18, 8), [[(18, 8), (31, 6), (43, 14)], [(18, 8), (31, 18), (38, 34)], [(18, 8), (25, 26), (28, 45)], [(18, 8), (18, 26), (17, 41)]],
                   (8, 34), [12.0, 11.0, 9.0, 6.0], veins=0, v=(0.2, 0.8), spikes=[((9, 19), (-0.8, -0.6), 2.0)],
                   tatter=[(28, 14, 1.8, 1.4), (23, 25, 1.5, 2.4)])


# 2. shade: a hunched arm and three thin fingers, the cloth between them torn into long streamers
def shade():
    return skinned("shade", "Shade Wings", "Smoke-grey cloth on a thin dark frame, torn into streamers that hang long past the fingers.", "#6a5a9c",
                   ["#07060c", "#0f0d18", "#1a1628", "#28223c", "#3a3154", "#51446e", "#6e5e8c"], ["#08080c", "#121218", "#1e1e28", "#2e2e3a"],
                   ["#2e2e3a", "#4a4a5c", "#72728a", "#a4a4bc"],
                   H0, (8, 22), (15, 13), [[(15, 13), (29, 9), (42, 15)], [(15, 13), (27, 24), (34, 40)], [(15, 13), (17, 30), (16, 46)]],
                   (6, 44), [0, 0, 0], ragged=0.34, veins=0, k=0.85, v=(0.1, 0.9), canvas=(48, 66))


# 3. royal: a white frame with gold joints, a deep blue skin in three rounded lobes with a gold hem
def royal():
    return skinned("royal", "Royal Wings", "Sapphire skin in three full lobes, hemmed in gold, on a white frame with a gold block at every joint.", "#f2cc5c",
                   ["#0a1240", "#101c60", "#182a84", "#243ca8", "#3654c8", "#5474e0", "#7c9af0"], ["#8f93a8", "#bfc4d6", "#e6e9f2", "#ffffff"], GOLD,
                   H0, (10, 18), (20, 7), [[(20, 7), (33, 4), (44, 8)], [(20, 7), (33, 17), (41, 30)], [(20, 7), (24, 24), (25, 42)]],
                   (8, 44), [-3.0, -3.5, -3.5], veins=0, v=(0.15, 0.9), joint_ramp=GOLD, hem_ramp=GOLD, outline="#060a24", thumb=False,
                   spikes=[((20, 7), (0.1, -1), 2.4)])


def feathered(id, name, description, accent, ramp, outline, frame_ramp, joint_ramp, hinge, elbow, wrist, hand, flight, canvas=(48, 66),
              coverts=(11, 14), shade=(0.85, 0.4), covert_shade=((0.95, 0.62), (1.0, 0.78)), hand_tip=None, boxes=4, k=1.0):
    """A feathered wing: the big primaries are thin boxes stepped in depth, the secondaries one plane, two rows of
    coverts on planes in front of it, the cuboid arm over all of them. flight: (base, tip, width, shape)."""
    m = Model(id, name, description=description, price=2500, accent=accent, style="feathered", glow="none", scale=1.0)
    mats = [Mat(ramp, outline, dither=0.0)]
    FR = Mat(frame_ramp, None, dither=0.0)
    JO = Mat(joint_ramp, None, dither=0.0)
    FE = Mat(ramp[1:5], None, dither=0.0)
    w = Wing(m, hinge, elbow, wrist)
    n = len(flight)

    def at(t):
        f = t * (n - 1)
        i = min(n - 2, int(f))
        return lerp(flight[i][0], flight[i + 1][0], f - i), lerp(flight[i][1], flight[i + 1][1], f - i)

    t1, t2, t3 = Sheet(*canvas), Sheet(*canvas), Sheet(*canvas)
    for i, (base, tip, wd, shape) in enumerate(flight):
        if i < boxes:
            def paint(c, tw, th, shape=shape):
                mk, t, sd = blade(c, (0, th / 2), (tw, th / 2), th, shape)
                c.put(mk, 0, shade[0] + (shade[1] - shade[0]) * t - 0.1 * np.clip(sd, -1, 1))
                c.add(c.rect(0, th // 2, int(tw * 0.85), th // 2 + 1) & mk, -0.16)
                c.set(c.border(mk), 0.05)
                return mats
            w.slat(base, tip, wd * DU, 0.5, -0.9 + 0.35 * i, paint, FE)
        else:
            feather(t1, base, tip, wd, 0, shade[0], shade[1], shape=shape, lit=0.12)
    for j in range(coverts[0]):
        base, tip = at(j / (coverts[0] - 1))
        feather(t2, (base[0], base[1] - 1), lerp(base, tip, 0.44 - 0.05 * math.sin(j * 2.1)), 5.4, 0, covert_shade[0][0], covert_shade[0][1], shaft=-0.08, shape="covert")
    for j in range(coverts[1]):
        base, tip = at(j / (coverts[1] - 1))
        feather(t3, (base[0], base[1] - 2), lerp(base, tip, 0.2), 4.6, 0, covert_shade[1][0], covert_shade[1][1], shaft=0, shape="covert", line=0.35)
    t2.add(Canvas.shift(t3.opaque(), 0, 3) | Canvas.shift(t3.opaque(), 0, 1), -0.2)
    t1.add(Canvas.shift(t2.opaque(), 0, 3) | Canvas.shift(t2.opaque(), 0, 1), -0.2)
    w.surface([(t1, 0.0), (t2, 0.6), (t3, 1.2)], mats)
    w.arm(FR, JO, k)
    w.taper(wrist, hand, (1.8 * k, 1.5 * k), FR)
    if hand_tip:
        w.spike(hand, (hand_tip[0] - hand[0], hand_tip[1] - hand[1]), 2.6, 1.2, JO)
    return m


# 4. angel: wide and swept, long clean primaries, two rows of coverts, white arm with gold joint blocks
def seraph():
    P, F = "primary", "feather"
    return feathered("seraph", "Seraph Wings", "Clean white flight feathers under two rows of coverts, a gold block on every joint.", "#f2d27a",
                     ["#4f5f9c", "#7f90c8", "#aebce6", "#d6dff6", "#f1f4fd", "#ffffff"], "#2c3764", ["#8f93a8", "#bfc4d6", "#e6e9f2", "#ffffff"], GOLD,
                     H0, (9, 20), (18, 9), (34, 6),
                     [((33, 7), (56, 20), 5.0, P), ((31, 8), (55, 33), 5.2, P), ((29, 9), (50, 45), 5.4, P), ((26, 9), (43, 53), 5.4, P),
                      ((23, 10), (35, 55), 5.8, F), ((20, 11), (28, 51), 6.0, F), ((16, 14), (21, 46), 6.0, F), ((12, 18), (15, 41), 5.8, F),
                      ((8, 23), (10, 37), 5.2, F), ((5, 28), (5, 35), 4.4, F)], canvas=(58, 60), hand_tip=(39, 7))


# 5. fallen: a low shoulder, the hand drooping, dark feathers hanging straight down with ragged uneven tips
def fallen():
    P = "primary"
    return feathered("fallen", "Fallen Wings", "Dark feathers hanging heavy from a low shoulder, the tips ragged and uneven.", "#5a5f78",
                     ["#0e0e16", "#1c1d2a", "#2e3144", "#454a62", "#636a86", "#8c94b0"], "#050508", ["#14141c", "#24242e", "#383844", "#52525e"],
                     ["#24242e", "#3c3c4a", "#5c5c6e", "#84849a"],
                     (3, 16), (10, 9), (19, 8), (29, 15),
                     [((29, 16), (37, 40), 4.6, P), ((27, 14), (33, 58), 4.8, P), ((25, 12), (29, 48), 4.6, P), ((22, 11), (25, 64), 5.0, P),
                      ((19, 10), (20, 52), 4.8, P), ((16, 10), (16, 60), 5.0, P), ((12, 11), (11, 44), 4.8, P), ((9, 13), (8, 50), 4.6, P),
                      ((5, 15), (4, 36), 4.2, P)], canvas=(42, 68), coverts=(8, 10), shade=(0.8, 0.3),
                     covert_shade=((0.88, 0.5), (0.96, 0.66)), boxes=6)


# 6. mechanical: a jointed steel arm, one straight strut, five riveted plate blades hanging from it, two pistons
def ironclad():
    m = Model("ironclad", "Ironclad Wings", description="Steel struts, five riveted blades and one orange stripe. Built, not grown.",
              price=2500, accent="#ff8a2a", style="crystal", glow="none", scale=1.0)
    PL = Mat(["#1c2333", "#333f57", "#55657f", "#8494ae", "#b4c0d4", "#e2e8f2"], "#0d111c", dither=0.0)
    OR = Mat(["#8f2c06", "#d8520f", "#ff8a2a", "#ffc070"], "#0d111c", dither=0.0)
    ST = Mat(["#141a26", "#273142", "#40506a", "#647690"], None, dither=0.0)
    DK = Mat(["#0a0d14", "#141a26", "#222b3a", "#34405a"], None, dither=0.0)
    hinge, elbow, wrist, end = (3, 28), (11, 18), (21, 16), (45, 9)
    w = Wing(m, hinge, elbow, wrist)
    blades = [((43, 11), (47, 36), 7.5), ((36, 13), (39, 48), 8.5), ((29, 15), (30, 54), 8.5), ((22, 18), (21, 50), 7.5), ((14, 20), (12, 42), 6.5)]
    for i, (base, tip, wd) in enumerate(blades):
        def paint(c, tw, th):
            mk, t, sd = blade(c, (0, th / 2), (tw, th / 2), th, "plate")
            c.put(mk, 0, 0.78 - 0.16 * t)
            c.set(mk & (sd > 0.2), 0.5)
            c.set(mk & (sd > 0.06) & (sd <= 0.2), 0.18)
            c.put(mk & (t > 0.62) & (t < 0.72), 1, 0.6)
            c.set(mk & (t > 0.88), 0.3)
            c.set(c.border(mk), 0.05)
            for q in (0.12, 0.3, 0.48):
                c.set(c.rect(int(tw * q), 2, int(tw * q) + 2, 4) & mk, 0.12)
            return [PL, OR]
        w.slat(base, tip, wd * DU, 0.7, -0.6 + 0.3 * i, paint, ST)
    w.arm(ST, DK)
    w.bar(wrist, end, 2.0, 2.2, ST, over=0.5)
    w.block(end, 2.6, DK)
    w.bar((6, 31), (17, 20), 1.1, 1.1, DK, dz=1.2)
    w.bar((23, 21), (37, 14), 1.0, 1.0, DK, dz=1.2)
    return m


# 7. fairy: two long narrow see-through lobes a side, each on one fine vein
def pixie():
    m = Model("pixie", "Pixie Wings", description="Two long glassy lobes a side, each on a single fine vein. They never quite hold still.",
              price=2500, accent="#b8f0e0", style="feathered", glow="none", scale=1.0)
    LO = Mat(["#5aa6c0", "#7cc2d4", "#9cd8e2", "#bceaee", "#dcf8f6", "#f6fffd"], "#2f6f88", dither=0.3)
    VE = Mat(["#2f6f88", "#4c94a8", "#78bcc8", "#a8dce0"], None, dither=0.0)
    hinge, wrist = (4, 30), (8, 27)
    w = Wing(m, hinge, hinge, wrist)
    m.bones["root"]["rig"].update(axis="y", amp=0.16, hz=3.2)
    c = Sheet(48, 62)
    for base, tip, wd, sk in (((7, 27), (45, 4), 15, 0.1), ((7, 31), (34, 56), 12, -0.1)):
        mk, t, s = blade(c, base, tip, wd, "petal", skew=sk)
        c.put(mk, 0, np.clip(0.15 + 0.85 * t - 0.1 * s, 0, 1))
        for off in (-0.45, 0.0, 0.45):
            q = (tip[0] - (tip[1] - base[1]) * off * 0.3, tip[1] + (tip[0] - base[0]) * off * 0.3)
            c.add(c.line(base, lerp(base, q, 0.82)) & c.erode(mk), -0.22)
        c.add(mk & (np.abs(t - 0.55 + s * 0.12) < 0.025) & (s < 0.5) & (s > -0.6), 0.25)
    w.surface([(c, 0.0)], [LO])
    w.taper(wrist, (26, 11), (1.6, 1.3), VE)
    w.taper((26, 11), (41, 5), (1.1, 0.9), VE)
    w.taper(wrist, (20, 42), (1.4, 1.1), VE)
    w.taper((20, 42), (30, 53), (0.9, 0.8), VE)
    w.bar(hinge, wrist, 2.0, 2.0, VE, over=0.2)
    w.block(hinge, 3.2, VE)
    w.block(wrist, 2.4, VE)
    return m


# 8. crystal: straight spars, square blocks, flat panes of ice with cut edges - not one curve
def rime():
    m = Model("rime", "Rime Wings", description="Straight spars of frost and panes of cut ice between them. Not one curve.",
              price=2500, accent="#8fd8ff", style="crystal", glow="none", scale=1.0)
    ICE = Mat(["#143c78", "#2260a8", "#3a88d0", "#5cace8", "#88ccf4", "#b8e4fb", "#e6f7ff"], "#0c2450", dither=0.0)
    FR = Mat(["#5d7fa8", "#8fb0d2", "#c4dcf0", "#f4fbff"], None, dither=0.0)
    hinge, elbow, wrist = (3, 34), (10, 25), (17, 16)
    spars = [(28, 1), (46, 13), (40, 37), (23, 50)]
    w = Wing(m, hinge, elbow, wrist)
    c = Sheet(48, 62)
    for i, (a, b) in enumerate(zip(spars, spars[1:])):
        mid = lerp(a, b, 0.5)
        pane = c.poly([wrist, a, lerp(a, b, 0.3), lerp(lerp(a, b, 0.42), wrist, 0.22), lerp(a, b, 0.6), lerp(lerp(a, b, 0.78), wrist, 0.12), b])
        r = np.hypot(c.X - wrist[0], c.Y - wrist[1]) / math.hypot(mid[0] - wrist[0], mid[1] - wrist[1])
        left = ((c.X - wrist[0]) * (mid[1] - wrist[1]) - (c.Y - wrist[1]) * (mid[0] - wrist[0])) > 0
        # each pane two facets, each facet stepping brighter towards the cut edge
        c.put(pane, 0, np.where(left, 0.3, 0.12) + 0.6 * np.floor(np.clip(r, 0, 1) * 4) / 4)
        c.add(c.border(c.erode(pane)), 0.16)
        g = lerp(wrist, lerp(a, b, 0.25), 0.62)
        c.set(c.line(g, (g[0] + 3, g[1] - 3)) & c.erode(pane, 2), 1.0)
    pane = c.poly([wrist, spars[-1], (10, 47), (8, 40), hinge, elbow])
    c.put(pane, 0, c.lin(6, 24, 16, 50, 0.15, 0.75))
    c.add(c.border(c.erode(pane)), 0.16)
    w.surface([(c, 0.0)], [ICE])
    for sp in spars:
        w.taper(wrist, lerp(wrist, sp, 1.08), (1.6, 1.4, 1.2, 1.0), FR)
    w.arm(FR)
    return m


# 9. leaf: a knotted branch for an arm, twigs for fingers, a separate leaf on every twig
def grove():
    m = Model("grove", "Grove Wings", description="A bent branch, a handful of twigs and a leaf on every one.",
              price=2500, accent="#6fcf5a", style="feathered", glow="none", scale=1.0)
    LF = Mat(["#0e3418", "#17501e", "#236e26", "#358e30", "#52ae40", "#7ccc56", "#b4e87a"], "#082010", dither=0.0)
    BR = Mat(["#2c1a0e", "#4a2e18", "#6e4826", "#946a3c"], None, dither=0.0)
    hinge, elbow, wrist = (3, 32), (10, 21), (20, 13)
    twigs = [((20, 13), (30, 6)), ((20, 13), (32, 15)), ((20, 13), (28, 23)), ((20, 13), (21, 25)), ((10, 21), (11, 30)), ((15, 17), (15, 8))]
    leaves = [((30, 6), (46, 1), 12), ((32, 15), (47, 22), 13), ((28, 23), (40, 41), 13), ((21, 25), (25, 48), 12), ((11, 30), (9, 48), 11), ((15, 8), (21, 0), 7)]
    w = Wing(m, hinge, elbow, wrist)
    back, front = Sheet(50, 52), Sheet(50, 52)
    for i, (base, tip, wd) in enumerate(leaves[::-1]):
        c = back if i % 2 else front
        mk, t, s = blade(c, base, tip, wd, "petal")
        c.put(mk, 0, np.where(s < 0, 0.62, 0.38) + 0.34 * t - 0.1)
        c.add(c.line(base, lerp(base, tip, 0.92)) & mk, -0.3)
        l = math.hypot(tip[0] - base[0], tip[1] - base[1])
        nx, ny = -(tip[1] - base[1]) / l, (tip[0] - base[0]) / l
        for q in (0.25, 0.42, 0.6):
            p = lerp(base, tip, q)
            for sgn in (-1, 1):
                e = (p[0] + nx * sgn * wd * 0.3 + (tip[0] - base[0]) / l * 3, p[1] + ny * sgn * wd * 0.3 + (tip[1] - base[1]) / l * 3)
                c.add(c.line(p, e) & c.erode(mk), -0.14)
    w.surface([(back, -0.5), (front, 0.5)], [LF])
    for a, b in twigs:
        w.taper(a, b, (1.4, 1.1), BR)
    w.arm(BR)
    return m


# 10. flame-feather: swept up high, feathers in a fire ramp from the yellow shaft to the red rim, two long plumes
def firebird():
    m = Model("firebird", "Firebird Wings", description="Feathers the colour of a fire from shaft to rim, swept up high with two long plumes trailing.",
              price=2500, accent="#ff8a1a", style="feathered", glow="none", scale=1.0)
    FL = Mat(["#6e0c08", "#b01c08", "#e4460c", "#fb8a18", "#ffc63a", "#fff0a0"], "#3c0406", dither=0.0)
    FR = Mat(["#4a0c08", "#7a1608", "#b02a0a", "#dc5410"], None, dither=0.0)
    hinge, elbow, wrist, hand = (3, 40), (9, 30), (17, 22), (29, 10)
    w = Wing(m, hinge, elbow, wrist)
    t1, t2 = Sheet(48, 68), Sheet(48, 68)

    def plume(c, base, tip, wd, wob, ph):
        mk, t, s = blade(c, base, tip, wd, "flame", wobble=wob, waves=0.9, phase=ph)
        c.put(mk, 0, np.clip((1 - np.abs(np.clip(s, -1, 1))) * 0.75 + 0.25 - 0.3 * t, 0.12, 1))
        c.set(c.border(mk), 0.0)

    for base, tip, wd, wob, ph in (((21, 18), (37, 42), 8, 1.4, 2.4), ((18, 21), (34, 66), 6, 2.2, 3.2), ((14, 25), (22, 48), 8, 1.2, 4.0),
                                   ((10, 30), (14, 64), 5, 2.0, 4.8), ((6, 35), (7, 46), 6, 0.8, 5.6)):
        plume(t1, base, tip, wd, wob, ph)
    for j in range(9):
        base = along([hand, wrist, elbow, hinge], j / 8)
        plume(t2, (base[0], base[1] - 1), (base[0] + 6 - j * 0.3, base[1] + 9), 5, 0.5, j * 0.7)
    t1.add(Canvas.shift(t2.opaque(), 0, 2), -0.2)
    for i, (base, tip, wd) in enumerate((((28, 9), (46, 3), 5.6), ((26, 13), (46, 20), 6.0), ((23, 16), (41, 35), 6.0))):
        def paint(c, tw, th):
            mk, t, sd = blade(c, (0, th / 2), (tw, th / 2), th, "primary")
            c.put(mk, 0, np.clip((1 - np.abs(np.clip(sd, -1, 1))) * 0.75 + 0.25 - 0.3 * t, 0.12, 1))
            c.set(c.border(mk), 0.0)
            return [FL]
        w.slat(base, tip, wd * DU, 0.5, -0.8 + 0.4 * i, paint, FR)
    w.surface([(t1, 0.0), (t2, 0.8)], [FL])
    w.arm(FR)
    w.taper(wrist, hand, (1.8, 1.5), FR)
    w.spike(hand, (1, -0.6), 2.4, 1.1, FR)
    return m


ALL = [seraph, fallen, skeletal, shade, royal, ironclad, pixie, rime, grove, firebird]
