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
    mats = [Mat(mem_ramp, outline, dither=0.0)] + ([Mat(hem_ramp, outline, dither=0.0)] if hem_ramp else [])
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
U = 1 / DU


def ref(hinge, x, y):
    """A point of the owner's reference models (units out / up from the wing's pivot) in design coordinates."""
    return (hinge[0] + x * U, hinge[1] - y * U)


# The owner's dragon: shoulder, elbow, wrist and its three fingers (knuckle, tip), units from the pivot.
DRAGON = dict(elbow=(3.5, 6.3), wrist=(9.1, 11.9), fingers=[[(17.5, 10.5), (26.2, 5.7)], [(16.8, 3.5), (23.0, -6.6)], [(12.6, -1.4), (14.1, -14.4)]], inner=(1.8, -8.0))
# The owner's bat: a lower wrist and four fingers.
BAT = dict(elbow=(3.3, 4.6), wrist=(6.9, 7.2), fingers=[[(12.6, 8.0), (18.7, 6.0)], [(12.2, 3.8), (17.5, -0.7)], [(10.5, 0.6), (13.8, -5.5)], [(8.0, -1.0), (8.4, -7.3)]], inner=(1.5, -8.5))


def on(skeleton, hinge, scale=1.0, fingers=None):
    f = lambda p: ref(hinge, p[0] * scale, p[1] * scale)
    wrist = f(skeleton["wrist"])
    return dict(hinge=hinge, elbow=f(skeleton["elbow"]), wrist=wrist, inner=f(skeleton["inner"]),
                fingers=[[wrist] + [f(p) for p in fg] for fg in (fingers or skeleton["fingers"])])


# 1. skeletal: the bare frame, every joint a block, fingers curling down; only scraps of skin left at the arm
def skeletal():
    return skinned("skeletal", "Skeletal Wings", "What is left of a wing: bleached bone and a few grey rags of skin.", "#d8d2c0",
                   ["#111118", "#1a1a24", "#252532", "#333342", "#444456", "#58586c", "#70708a"], BONE, ["#a89c86", "#d6ccb4", "#f6f0dc", "#ffffff"],
                   H0, (9, 19), (18, 8), [[(18, 8), (31, 6), (43, 14)], [(18, 8), (31, 18), (38, 34)], [(18, 8), (25, 26), (28, 45)], [(18, 8), (18, 26), (17, 41)]],
                   (8, 34), [12.0, 11.0, 9.0, 6.0], veins=0, v=(0.2, 0.8), k=0.85, spikes=[((9, 19), (-0.8, -0.6), 2.0)],
                   tatter=[(28, 14, 1.8, 1.4), (23, 25, 1.5, 2.4)])



# 2. shade: the bat's skeleton - low wrist, four thin fingers - with a dusk-violet skin, deep even scallops
def shade():
    g = on(BAT, (3, 22), 1.25)
    return skinned("shade", "Shade Wings", "Dusk-violet skin on four thin dark fingers, paling towards the scalloped edge.", "#8a78c8",
                   ["#120e22", "#1c1634", "#2a2048", "#3c2e62", "#52407e", "#6c589c", "#8a78ba", "#aa9cd4"], ["#0a0a10", "#15151e", "#22222e", "#333342"],
                   ["#5c5c70", "#8a8aa0", "#bcbcd0", "#e6e6f2"],
                   g["hinge"], g["elbow"], g["wrist"], g["fingers"], g["inner"], [5.0, 4.5, 4.0, 3.5], veins=1, k=0.6, v=(0.08, 1.0), canvas=(48, 44))


# 3. royal: the dragon's skeleton in ivory with gold joints and claws, a sapphire skin from navy to bright blue
def royal():
    g = on(DRAGON, (3, 26))
    return skinned("royal", "Royal Wings", "Sapphire skin, navy at the arm and bright at the edge, on an ivory frame with gold joints and claws.", "#f2cc5c",
                   ["#0a1038", "#0e1a56", "#142676", "#1c3696", "#2a4ab4", "#3e64d0", "#5c84e6", "#86a8f4"], ["#8a8478", "#b8b2a2", "#e0dccc", "#fbf8ec"], GOLD,
                   g["hinge"], g["elbow"], g["wrist"], g["fingers"], g["inner"], [4.5, 4.5, 4.0], veins=1, k=0.9, v=(0.08, 1.0), joint_ramp=GOLD, canvas=(52, 54))


# 4. wyvern: the dragon's arm with four fingers, deeper scallops, a moss-green skin, horns on elbow and wrist
def wyvern():
    g = on(DRAGON, (3, 26), fingers=[[(17.8, 11.6), (25.6, 8.2)], [(17.6, 5.6), (24.8, -1.6)], [(15.0, 0.6), (20.0, -9.6)], [(11.8, -1.8), (12.4, -14.0)]])
    return skinned("wyvern", "Wyvern Wings", "Moss-green skin on four dark fingers, a horn on the elbow and one on the wrist.", "#8fd04a",
                   ["#0c2010", "#123018", "#1a4420", "#265a26", "#38742c", "#508e32", "#70aa3a", "#98c84a"], ["#16140e", "#28241a", "#3e382a", "#5a523e"],
                   ["#a89c7a", "#d0c6a2", "#ece6c8", "#fffbe6"],
                   g["hinge"], g["elbow"], g["wrist"], g["fingers"], g["inner"], [5.5, 6.0, 6.0, 5.0], veins=1, k=0.85, v=(0.08, 1.0), canvas=(52, 54),
                   spikes=[(g["elbow"], (-0.9, -0.5), 2.6)])


PROFILES["vane"] = lambda t: (0.55 + 0.45 * min(1.0, t / 0.2)) if t < 0.78 else math.sqrt(max(0.0, 1 - ((t - 0.78) / 0.22) ** 2))
PROFILES["quill"] = lambda t: (0.5 + 0.5 * min(1.0, t / 0.2)) if t < 0.5 else max(0.0, 1 - ((t - 0.5) / 0.5) ** 1.7)


def plumage(c, arm, keys, n, frac=1.0, width=1.0, v=(0.7, 0.95), shape="vane", seed=0.0, rise=0.0, edge=-0.26, shaft=-0.07, jitter=0.05, u0=0.0, u1=1.0, bars=None):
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
        val = v[0] + (v[1] - v[0]) * t + 0.05 * np.clip(sd * side, -1, 1)
        if bars:
            val = val - bars[1] * (((t * length / bars[0]) % 1.0) > 0.58)
        c.put(mask, 0, val)
        if shaft:
            c.add(c.line(base, lerp(base, tip, 0.85)) & mask, shaft)
        c.add(c.border(mask) & (sd * side > -0.15), edge)
        prev = base


def feathered(id, name, description, accent, ramp, outline, frame_ramp, joint_ramp, hinge, elbow, wrist, hand, keys, canvas, counts=(15, 13, 12, 11),
              v=(0.62, 0.92), cv=((0.72, 0.96), (0.8, 1.0), (0.86, 1.0)), shape="vane", jitter=0.04, k=0.7, bars=None):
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
    plumage(t1, arm, keys, counts[0], 1.0, 1.0, v, shape, 0.0, 0.0, jitter=jitter, bars=bars)
    plumage(t2, arm, keys, counts[1], 0.44, 0.92, cv[0], shape, 1.0, 0.6, jitter=jitter)
    plumage(t3, arm, keys, counts[2], 0.25, 0.85, cv[1], "covert", 2.0, 1.2, shaft=0, jitter=jitter)
    plumage(t3, arm, keys, counts[3], 0.13, 0.8, cv[2], "covert", 3.0, 1.6, shaft=0, jitter=jitter, u0=0.04)
    t2.add(Canvas.shift(t3.opaque(), 0, 2) | Canvas.shift(t3.opaque(), 0, 1), -0.16)
    t1.add(Canvas.shift(t2.opaque(), 0, 2) | Canvas.shift(t2.opaque(), 0, 1), -0.16)
    w.surface([(t1, 0.0), (t2, 0.35), (t3, 0.7)], mats)
    w.arm(FR, JO, k)
    w.taper(wrist, hand, (1.8 * k, 1.4 * k), FR)
    w.block(hand, 1.9 * k, JO)
    return m



def bird(hinge, reach=1.0):
    """A natural bird's arm in the reference envelope: out and a little up to the wrist, the hand out and down."""
    return hinge, ref(hinge, 4.2 * reach, 4.6 * reach), ref(hinge, 9.0 * reach, 7.6 * reach), ref(hinge, 15.2 * reach, 4.6 * reach)


# 5. angel: arm out and a little up, long primaries sweeping down and out from the hand, the bulk beside the shoulders
def seraph():
    return feathered("seraph", "Seraph Wings", "White flight feathers laid like roof tiles under three rows of coverts, a gold block on every joint.", "#f2d27a",
                     ["#6878b4", "#8f9fd2", "#b4c1ea", "#d6dff6", "#eef2fc", "#ffffff"], "#5a6aa6", ["#8f93a8", "#bfc4d6", "#e6e9f2", "#ffffff"], GOLD,
                     *bird((3, 17)),
                     [(0.0, 36, 26, 5.4), (0.2, 56, 27, 5.6), (0.4, 77, 26, 5.6), (0.6, 89, 23, 5.4), (0.78, 95, 20, 5.2), (1.0, 101, 15, 4.6)],
                     canvas=(54, 36))


# 6. fallen: the same arm held lower, slim pointed quills hanging long, near-black with a steel-blue sheen
def fallen():
    return feathered("fallen", "Fallen Wings", "Slim black feathers with a steel-blue sheen, hanging long from a low arm.", "#5a5f78",
                     ["#0c0c14", "#14151f", "#1d1f2c", "#282c3c", "#363c50", "#485068"], "#14151f", ["#14141c", "#24242e", "#383844", "#52525e"],
                     ["#24242e", "#3c3c4a", "#5c5c6e", "#84849a"],
                     *bird((3, 14), 0.9),
                     [(0.0, 48, 30, 5.0), (0.2, 64, 34, 5.2), (0.4, 80, 34, 5.2), (0.6, 90, 31, 5.2), (0.78, 95, 27, 5.0), (1.0, 100, 19, 4.6)],
                     canvas=(50, 46), counts=(14, 12, 11, 10), v=(0.95, 0.4), cv=((1.0, 0.55), (1.0, 0.7), (1.0, 0.8)), jitter=0.03)


# 7. falcon: broad and compact, rounded brown feathers barred with cream
def falcon():
    return feathered("falcon", "Falcon Wings", "Broad brown flight feathers barred with cream, soft tawny coverts over them.", "#c89a5a",
                     ["#2c1a10", "#44291a", "#5e3b24", "#7c5232", "#9c6e44", "#bc8e5c", "#dcb884", "#f4e2b8"], "#5e3b24", ["#3a2a1c", "#5a4430", "#7c6248", "#a08464"],
                     ["#8a7a5a", "#b8a682", "#dccfa8", "#f6eed0"],
                     *bird((3, 16), 0.95),
                     [(0.0, 30, 25, 6.2), (0.2, 50, 26, 6.4), (0.4, 74, 25, 6.4), (0.6, 88, 22, 6.2), (0.78, 95, 19, 6.0), (1.0, 101, 14, 5.0)],
                     canvas=(54, 36), counts=(13, 12, 11, 10), v=(0.5, 0.86), cv=((0.6, 0.9), (0.66, 0.94), (0.7, 0.96)), bars=(6.5, 0.15))


# 8. firebird: the same bird wing a little more open, pointed feathers yellow at the root and red at the tip
def firebird():
    return feathered("firebird", "Firebird Wings", "Pointed feathers that run from yellow at the root to deep red at the tip.", "#ff8a1a",
                     ["#7e1008", "#b01c08", "#dc3c0a", "#f66e12", "#fda624", "#ffd04a", "#fff0a0"], "#5c0a06", ["#4a0c08", "#7a1608", "#b02a0a", "#dc5410"],
                     ["#b06a10", "#e09a20", "#ffc63a", "#fff0a0"],
                     *bird((3, 19), 1.05),
                     [(0.0, 26, 25, 5.2), (0.2, 46, 28, 5.4), (0.4, 70, 28, 5.4), (0.6, 86, 25, 5.2), (0.78, 94, 21, 5.0), (1.0, 100, 16, 4.6)],
                     canvas=(56, 40), counts=(15, 12, 11, 10), v=(0.95, 0.22), cv=((1.0, 0.45), (1.0, 0.62), (1.0, 0.75)), shape="quill", jitter=0.05)


PROFILES["teardrop"] = lambda t: (0.14 + 0.86 * (t / 0.68) ** 0.9) if t < 0.68 else math.sqrt(max(0.0, 1 - ((t - 0.68) / 0.32) ** 2))


def insect(id, name, description, accent, ramp, outline, vein_ramp, lobes, canvas, marks=None, flutter=(0.14, 2.6)):
    """Wings in the layout of the owner's butterfly: a large upper wing up and out, a smaller lower wing down and
    out, both from one point on the upper back; one flat plane, a fine cuboid vein along each wing."""
    m = Model(id, name, description=description, price=2500, accent=accent, style="feathered", glow="none", scale=1.0)
    LO = Mat(ramp, outline, dither=0.0)
    VE = Mat(vein_ramp, None, dither=0.0)
    hinge = lobes[0][0]
    w = Wing(m, hinge, hinge, hinge)
    m.bones["root"]["rig"].update(axis="y", amp=flutter[0], hz=flutter[1])
    c = Sheet(*canvas)
    for n, (base, tip, wd, shape, skew) in reversed(list(enumerate(lobes))):
        mk, t, s = blade(c, base, tip, wd, shape, skew=skew)
        c.put(mk, 0, np.clip(0.1 + 0.9 * t ** 0.8, 0, 1))
        for off in (-0.5, -0.18, 0.18, 0.5):
            q = (tip[0] - (tip[1] - base[1]) * off * 0.42, tip[1] + (tip[0] - base[0]) * off * 0.42)
            c.add(c.line(base, lerp(base, q, 0.78)) & c.erode(mk), -0.16)
        if marks:
            marks(c, n, mk, t, s, base, tip)
    w.surface([(c, 0.0)], [LO] + ([Mat(marks.ramp, outline, dither=0.0)] if marks else []))
    for base, tip, wd, shape, skew in lobes:
        w.taper(base, lerp(base, tip, 0.34), (1.0, 0.8), VE)
        w.taper(lerp(base, tip, 0.34), lerp(base, tip, 0.66), (0.65, 0.5), VE)
    w.block(hinge, 2.0, VE)
    return m


# 9. pixie: a teardrop upper wing and a small round lower one, clear glass-teal with fine veins
def pixie():
    h = (3, 30)
    return insect("pixie", "Pixie Wings", "A clear teardrop wing above, a small round one below, fine veins running out to the rim.", "#b8f0e0",
                  ["#3e8ea8", "#5aa6bc", "#78bece", "#98d4de", "#b8e6ea", "#d6f4f2", "#f2fffc"], "#2f6f88", ["#2f6f88", "#4c94a8", "#78bcc8", "#a8dce0"],
                  [(h, ref(h, 19.5, 12.5), 17.0, "teardrop", 0.06), ((h[0] + 1, h[1] + 1), ref(h, 11.5, -10.5), 14.0, "petal", -0.04)], canvas=(44, 54), flutter=(0.16, 3.2))


# 10. luna: a moth - broad pale-green upper wing with a plum leading edge and an eye spot, a rounder lower wing
def luna():
    h = (3, 28)

    def marks(c, n, mk, t, s, base, tip):
        if n == 0:
            c.put(mk & (s > 0.5) & (t > 0.08), 1, 0.3 + 0.3 * t)
        e = lerp(base, tip, 0.56 if n == 0 else 0.42)
        c.put(c.ellipse(e[0], e[1], 3.2) & c.erode(mk, 2), 1, 0.3)
        c.put(c.ellipse(e[0], e[1], 2.2) & c.erode(mk, 2), 1, 0.95)
        c.put(c.ellipse(e[0], e[1], 1.0) & mk, 1, 0.0)
    marks.ramp = ["#2a0e26", "#5e2050", "#96407c", "#c878a8", "#f0c8d8", "#fff4e0"]
    return insect("luna", "Luna Wings", "A moon moth: broad pale-green wings with a plum leading edge and one eye spot each.", "#b4f0a0",
                  ["#3c7a4c", "#56985c", "#74b470", "#94cc88", "#b4e0a2", "#d2f0c0", "#effce0"], "#2c5a3a", ["#2c5a3a", "#3c7a4c", "#56985c", "#74b470"],
                  [(h, ref(h, 22.0, 10.0), 20.0, "teardrop", 0.1), ((h[0] + 1, h[1] + 1), ref(h, 13.0, -12.0), 17.0, "teardrop", -0.06)], canvas=(46, 54), marks=marks, flutter=(0.12, 1.6))


ALL = [seraph, fallen, falcon, firebird, skeletal, shade, royal, wyvern, pixie, luna]
