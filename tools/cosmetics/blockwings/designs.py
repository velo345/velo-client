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
from pix import Canvas, Mat, PROFILES, blade, feather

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
            tatter=(), veins=1, k=0.8, v=(0.12, 0.95), joint_ramp=None, canvas=(48, 62), ragged=None, hem_ramp=None, outline=None, thumb=True):
    """A skin wing on a cuboid frame. fingers: lists of design points starting at the wrist."""
    m = Model(id, name, description=description, price=2500, accent=accent, style="bat", glow="none", scale=1.0)
    outline = outline or "#%02x%02x%02x" % tuple(int(int(mem_ramp[0][i:i + 2], 16) * 0.7) for i in (1, 3, 5))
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
                   (8, 34), [12.0, 11.0, 9.0, 6.0], veins=0, v=(0.2, 0.8), k=0.85, spikes=[((9, 19), (-0.8, -0.6), 2.0)],
                   tatter=[(28, 14, 1.8, 1.4), (23, 25, 1.5, 2.4)])


# 2. shade: a hunched arm and three thin fingers, the cloth between them torn into long streamers
def shade():
    return skinned("shade", "Shade Wings", "Smoke-grey cloth on a thin dark frame, torn into streamers that hang long past the fingers.", "#6a5a9c",
                   ["#07060c", "#0f0d18", "#1a1628", "#28223c", "#3a3154", "#51446e", "#6e5e8c"], ["#08080c", "#121218", "#1e1e28", "#2e2e3a"],
                   ["#2e2e3a", "#4a4a5c", "#72728a", "#a4a4bc"],
                   H0, (8, 22), (15, 13), [[(15, 13), (29, 9), (42, 15)], [(15, 13), (27, 24), (34, 40)], [(15, 13), (17, 30), (16, 46)]],
                   (6, 44), [0, 0, 0], ragged=0.34, veins=0, k=0.7, v=(0.1, 0.9), canvas=(48, 66))


# 3. royal: a white frame with gold joints, a deep blue skin in three rounded lobes with a gold hem
def royal():
    return skinned("royal", "Royal Wings", "Sapphire skin pulled taut between three long fingers, hemmed in gold, on a white frame with a gold block at every joint.", "#f2cc5c",
                   ["#0a1240", "#101c60", "#182a84", "#243ca8", "#3654c8", "#5474e0", "#7c9af0"], ["#8f93a8", "#bfc4d6", "#e6e9f2", "#ffffff"], GOLD,
                   H0, (10, 20), (19, 11), [[(19, 11), (31, 5), (44, 2)], [(19, 11), (33, 17), (45, 26)], [(19, 11), (26, 27), (31, 44)]],
                   (9, 40), [5.0, 5.5, 5.0], veins=1, v=(0.15, 0.9), joint_ramp=GOLD, hem_ramp=GOLD, thumb=False,
                   spikes=[((19, 11), (0.1, -1), 2.2)])


PROFILES["vane"] = lambda t: (0.55 + 0.45 * min(1.0, t / 0.2)) if t < 0.78 else math.sqrt(max(0.0, 1 - ((t - 0.78) / 0.22) ** 2))
PROFILES["quill"] = lambda t: (0.5 + 0.5 * min(1.0, t / 0.2)) if t < 0.5 else max(0.0, 1 - ((t - 0.5) / 0.5) ** 1.7)


def plumage(c, arm, keys, n, frac=1.0, width=1.0, v=(0.7, 0.95), shape="vane", seed=0.0, rise=0.0, edge=-0.26, shaft=-0.07, jitter=0.05, u0=0.0, u1=1.0):
    """A row of feathers along the arm (hand tip -> shoulder), laid like roof tiles: each one covers the edge of the
    one before, no gaps. keys: (u, angle in degrees from 'out' towards 'down', length, width) along the arm; frac
    shortens the row (coverts). The only line is one darker tone on the edge that lies over the neighbour."""
    prev = None
    for i in range(n):
        u = u0 + (u1 - u0) * i / max(1, n - 1)
        j = max(k for k in range(len(keys) - 1) if keys[k][0] <= u + 1e-9)
        f = (u - keys[j][0]) / (keys[j + 1][0] - keys[j][0])
        ang, length, wd = (keys[j][q] + (keys[j + 1][q] - keys[j][q]) * f for q in (1, 2, 3))
        ang = math.radians(ang + 2.2 * math.sin(i * 1.7 + seed * 1.3))
        length *= frac * (1 + jitter * math.sin(i * 2.4 + seed))
        base = along(arm, u)
        base = (base[0], base[1] - rise)
        tip = (base[0] + math.cos(ang) * length, base[1] + math.sin(ang) * length)
        mask, t, sd = blade(c, base, tip, wd * width, shape)
        side = 1.0
        if prev is not None:
            side = 1.0 if (prev[0] - base[0]) * math.sin(ang) - (prev[1] - base[1]) * math.cos(ang) > 0 else -1.0
        c.put(mask, 0, v[0] + (v[1] - v[0]) * t + 0.05 * np.clip(sd * side, -1, 1))
        if shaft:
            c.add(c.line(base, lerp(base, tip, 0.85)) & mask, shaft)
        c.add(c.border(mask) & (sd * side > -0.15), edge)
        prev = base


def feathered(id, name, description, accent, ramp, outline, frame_ramp, joint_ramp, hinge, elbow, wrist, hand, keys, canvas, counts=(15, 13, 12, 11),
              v=(0.62, 0.92), cv=((0.72, 0.96), (0.8, 1.0), (0.86, 1.0)), shape="vane", jitter=0.05, k=0.7, extra=None, claw=None):
    """A feathered wing: long primaries fanning from the hand, medium secondaries along the forearm, short ones at
    the shoulder; three rows of coverts, each on its own plane a little in front of the last and tucked under the
    one above; the slim cuboid arm runs along the leading edge."""
    m = Model(id, name, description=description, price=2500, accent=accent, style="feathered", glow="none", scale=1.0)
    mats = [Mat(ramp, outline, dither=0.0)]
    FR = Mat(frame_ramp, None, dither=0.0)
    JO = Mat(joint_ramp, None, dither=0.0)
    w = Wing(m, hinge, elbow, wrist)
    arm = [hand, wrist, elbow, hinge]
    t1, t2, t3 = Sheet(*canvas), Sheet(*canvas), Sheet(*canvas)
    if extra:
        extra(t1)
    plumage(t1, arm, keys, counts[0], 1.0, 1.0, v, shape, 0.0, 0.0, jitter=jitter)
    plumage(t2, arm, keys, counts[1], 0.44, 0.92, cv[0], shape, 1.0, 0.6, jitter=jitter)
    plumage(t3, arm, keys, counts[2], 0.25, 0.85, cv[1], "covert", 2.0, 1.2, shaft=0, jitter=jitter)
    plumage(t3, arm, keys, counts[3], 0.13, 0.8, cv[2], "covert", 3.0, 1.6, shaft=0, jitter=jitter, u0=0.04)
    t2.add(Canvas.shift(t3.opaque(), 0, 2) | Canvas.shift(t3.opaque(), 0, 1), -0.16)
    t1.add(Canvas.shift(t2.opaque(), 0, 2) | Canvas.shift(t2.opaque(), 0, 1), -0.16)
    w.surface([(t1, 0.0), (t2, 0.35), (t3, 0.7)], mats)
    w.arm(FR, JO, k)
    w.taper(wrist, hand, (1.8 * k, 1.4 * k), FR)
    w.block(hand, 1.9 * k, JO)
    if claw:
        w.spike(hand, claw, 1.6, 1.0 * k, JO)
    return m


# 4. angel: wide and swept - the arm up and back, long primaries fanning out, the trailing edge one flowing curve
def seraph():
    return feathered("seraph", "Seraph Wings", "White flight feathers laid like roof tiles under three rows of coverts, a gold block on every joint.", "#f2d27a",
                     ["#6878b4", "#8f9fd2", "#b4c1ea", "#d6dff6", "#eef2fc", "#ffffff"], "#5a6aa6", ["#8f93a8", "#bfc4d6", "#e6e9f2", "#ffffff"], GOLD,
                     (3, 30), (10, 20), (20, 9), (31, 5),
                     [(0.0, 24, 25, 5.4), (0.18, 48, 26, 5.6), (0.36, 74, 24, 5.6), (0.55, 88, 19, 5.4), (0.74, 95, 15, 5.2), (1.0, 102, 9, 4.4)],
                     canvas=(58, 42))


# 5. fallen: a low shoulder, the hand drooping, slim dark quills hanging down in uneven lengths
def fallen():
    return feathered("fallen", "Fallen Wings", "Slim dark quills hanging heavy from a low shoulder, no two the same length.", "#5a5f78",
                     ["#0e0e16", "#191b28", "#262a3c", "#383e56", "#505a78", "#7480a0"], "#07070c", ["#14141c", "#24242e", "#383844", "#52525e"],
                     ["#24242e", "#3c3c4a", "#5c5c6e", "#84849a"],
                     (3, 15), (10, 8), (19, 8), (27, 15),
                     [(0.0, 66, 29, 4.8), (0.3, 79, 38, 5.0), (0.5, 87, 42, 5.0), (0.75, 92, 37, 5.0), (1.0, 97, 24, 4.4)],
                     canvas=(44, 58), counts=(14, 12, 11, 10), v=(0.75, 0.3), cv=((0.85, 0.5), (0.95, 0.62), (1.0, 0.7)), shape="quill", jitter=0.13)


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
    blades = [((44, 10), (56, 28), 5.5), ((39, 12), (49, 41), 6.0), ((33, 14), (40, 50), 6.2), ((27, 16), (30, 53), 6.2), ((21, 18), (21, 49), 6.0), ((14, 20), (11, 41), 5.5)]
    for i, (base, tip, wd) in enumerate(blades):
        def paint(c, tw, th):
            mk, t, sd = blade(c, (0, th / 2), (tw, th / 2), th, "plate")
            c.put(mk, 0, 0.78 - 0.16 * t)
            c.set(mk & (sd > 0.2), 0.5)
            c.set(mk & (sd > 0.06) & (sd <= 0.2), 0.18)
            c.put(mk & (t > 0.62) & (t < 0.72), 1, 0.6)
            c.set(mk & (t > 0.88), 0.3)
            c.add(c.border(mk), -0.2)
            for q in (0.12, 0.3, 0.48):
                c.set(c.rect(int(tw * q), 2, int(tw * q) + 2, 4) & mk, 0.12)
            return [PL, OR]
        w.slat(base, tip, wd * DU, 0.6, -0.6 + 0.24 * i, paint, ST)
    w.arm(ST, DK, 0.8)
    w.bar(wrist, end, 1.6, 1.8, ST, over=0.5)
    w.block(end, 2.1, DK)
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
        w.taper(wrist, lerp(wrist, sp, 1.08), (1.4, 1.2, 1.0, 0.8), FR)
    w.arm(FR, None, 0.8)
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
        w.taper(a, b, (1.2, 0.9), BR)
    w.arm(BR, None, 0.8)
    return m


# 10. flame-feather: swept up high, the primaries pointing up and out, every feather yellow at the root and red at
# the tip, two long tail plumes trailing
def firebird():
    def tails(c):
        for base, tip, wob, ph in (((7, 36), (15, 59), 1.6, 2.0), ((4, 38), (6, 54), 1.2, 3.4)):
            mk, t, sd = blade(c, base, tip, 4.2, "flame", wobble=wob, waves=0.8, phase=ph)
            c.put(mk, 0, np.clip(0.9 - 0.65 * t - 0.12 * np.abs(np.clip(sd, -1, 1)), 0.1, 1))
    return feathered("firebird", "Firebird Wings", "Feathers that run from yellow at the root to red at the tip, swept up high with two long plumes trailing.", "#ff8a1a",
                     ["#7e1008", "#b01c08", "#dc3c0a", "#f66e12", "#fda624", "#ffd04a", "#fff0a0"], "#5c0a06", ["#4a0c08", "#7a1608", "#b02a0a", "#dc5410"],
                     ["#b06a10", "#e09a20", "#ffc63a", "#fff0a0"],
                     (3, 40), (8, 32), (15, 24), (24, 13),
                     [(0.0, -38, 20, 5.0), (0.2, -8, 23, 5.2), (0.4, 28, 24, 5.2), (0.6, 58, 21, 5.2), (0.8, 80, 18, 5.0), (1.0, 96, 13, 4.4)],
                     canvas=(48, 60), counts=(15, 12, 11, 10), v=(0.95, 0.22), cv=((1.0, 0.45), (1.0, 0.62), (1.0, 0.75)), shape="quill", jitter=0.08,
                     extra=tails, claw=(1, -0.8))


ALL = [seraph, fallen, skeletal, shade, royal, ironclad, pixie, rime, grove, firebird]
