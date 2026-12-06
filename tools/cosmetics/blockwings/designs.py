"""The ten block wings - ten different kinds of wing, each with its own outline, frame and surface. Construction, the way hand-made Blockbench wings are built:
  - the FRAME is real geometry: upper arm, forearm, bent fingers, joint knobs, horns and claws are cuboids with
    thickness (angled segments, textured on every face, lit top / shaded underside)
  - only the SURFACE between the frame - membrane or feathers - is a flat double-sided plane with a cut-out
    pixel texture, sitting in the middle of the frame's depth
Canvas: x = out from the shoulder, y = down, 2 texels per model unit. The wing folds at the elbow and the wrist."""
import math

import numpy as np

from model import Model, skin, TPU
from pix import Canvas, Mat, blade, feather

OUT = "#0b0910"
SCALE = 0.64      # on the player: about 0.8 blocks a side, like Velo's other wings
ZC = 2.0          # the frame's middle, units behind the hinge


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


def scallop(a, b, depth, n=8):
    """Points from a to b sagging towards the wing's inside (a concave membrane edge)."""
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    l = math.hypot(dx, dy)
    nx, ny = -dy / l, dx / l
    return [(ax + dx * t + nx * depth * math.sin(math.pi * t), ay + dy * t + ny * depth * math.sin(math.pi * t)) for t in (i / n for i in range(n + 1))]


def bar_skin(length, t, d, mat, tipward=0.0):
    """A frame bar lying along its length: lit top edge and top face, shaded underside. tipward: gets lighter (>0)
    or darker (<0) towards its far end (horns, claws)."""
    def face(f, tw, th):
        c = Canvas(tw, th)
        full = c.rect(0, 0, tw, th)
        if f in ("north", "south"):
            v = np.where(c.Y == 0, 0.85, np.where(c.Y >= th - 1, 0.25, 0.55)) if th > 1 else 0.6
            c.put(full, 0, v + tipward * (c.X / max(1, tw - 1) - 0.5))
        elif f == "up":
            c.put(full, 0, 0.9 + tipward * (c.X / max(1, tw - 1) - 0.5))
        elif f == "down":
            c.put(full, 0, 0.15)
        else:
            c.put(full, 0, 0.45)
        return c.render([mat], outline=False)
    return skin(length, t, d, face)


class Wing:
    """One wing half being built from canvas points (texels)."""

    def __init__(self, m, hinge, elbow, wrist):
        self.m, self.hinge, self.elbow, self.wrist = m, hinge, elbow, wrist
        m.bone("fore", "root", self.u3(elbow), axis="y", bend=1.6)
        m.bone("hand", "fore", self.u3(wrist), axis="y", bend=2.4, amp=0.03, hz=0.5)
        self.n = 0

    def u(self, p):
        return ((p[0] - self.hinge[0]) / TPU, (self.hinge[1] - p[1]) / TPU)

    def u3(self, p):
        x, y = self.u(p)
        return (x, y, ZC)

    def bar(self, bone, a, b, t, d, mat, tipward=0.0, over=0.0):
        """A cuboid bar from a to b (texels), t thick in the wing's plane, d deep. over: how far it runs past b."""
        ax, ay = self.u(a)
        bx, by = self.u(b)
        length = math.hypot(bx - ax, by - ay) + over
        ang = math.degrees(math.atan2(by - ay, bx - ax))
        self.n += 1
        self.m.box(bone, (ax, ay - t / 2, ZC - d / 2), (ax + length, ay + t / 2, ZC + d / 2), bar_skin(length, t, d, mat, tipward),
                   rot=(0, 0, ang), origin=(ax, ay, ZC), name=f"{bone}_bar{self.n}")

    def knob(self, bone, p, size, mat, turn=45.0):
        x, y = self.u(p)
        self.n += 1
        self.m.box(bone, (x - size / 2, y - size / 2, ZC - size / 2), (x + size / 2, y + size / 2, ZC + size / 2), bar_skin(size, size, size, mat),
                   rot=(0, 0, turn), origin=(x, y, ZC), name=f"{bone}_knob{self.n}")

    def horn(self, bone, p, direction, length, t, mat):
        """A two-step tapering spike from p along direction (texel vector)."""
        l = math.hypot(*direction)
        dx, dy = direction[0] / l, direction[1] / l
        mid = (p[0] + dx * length * TPU * 0.55, p[1] + dy * length * TPU * 0.55)
        end = (p[0] + dx * length * TPU, p[1] + dy * length * TPU)
        self.bar(bone, p, mid, t, t, mat, tipward=0.2)
        self.bar(bone, mid, end, t * 0.55, t * 0.55, mat, tipward=0.3)

    def arm(self, mat, t=1.8, d=1.8, knobs=True, knob_mat=None):
        self.bar("root", self.hinge, self.elbow, t, d, mat, over=0.3)
        self.bar("fore", self.elbow, self.wrist, t * 0.9, d * 0.9, mat, over=0.3)
        if knobs:
            self.knob("fore", self.elbow, t * 1.25, knob_mat or mat)
            self.knob("hand", self.wrist, t * 1.3, knob_mat or mat)
        # the block that sits on the back
        self.m.box("root", (-0.9, -1.7, 0.0), (1.5, 1.7, ZC + 0.9), bar_skin(2.4, 3.4, ZC + 0.9, mat), name="hub")

    def finger(self, pts, mat, t=1.1, d=1.2, claw=None, claw_len=1.4):
        """A finger through pts (wrist, knuckle, tip): two bars, the outer one thinner; a claw past the tip."""
        for i, (a, b) in enumerate(zip(pts, pts[1:])):
            k = 1.0 - 0.3 * i / max(1, len(pts) - 2)
            self.bar("hand", a, b, t * k, d * k, mat, over=0.2)
        if claw is not None:
            a, b = pts[-2], pts[-1]
            l = math.hypot(b[0] - a[0], b[1] - a[1])
            end = (b[0] + (b[0] - a[0]) / l * claw_len * TPU, b[1] + (b[1] - a[1]) / l * claw_len * TPU)
            self.bar("hand", b, end, t * 0.5, d * 0.5, claw, tipward=0.3)

    def surface(self, layers, mats):
        """The flat part: canvases cut at the elbow and the wrist so it folds with the frame."""
        W = layers[0][0].w
        cuts = [(0, int(self.elbow[0]), "root"), (int(self.elbow[0]), int(self.wrist[0]), "fore"), (int(self.wrist[0]), W, "hand")]
        for c, dz in layers:
            img, emi = c.render(mats)
            self.m.strips(img, emi, self.hinge, ZC - 0.15 + dz, cuts, thick=0.3)


def membrane(c, hinge, elbow, wrist, fingers, inner, depths, mat=0, v_arm=0.3, v_edge=0.85, veins=2, tatter=(), ragged=0.0):
    """Paints a membrane between the arm and the fingers: a soft gradient from the arm out to the scalloped edge,
    a shadow where it meets each finger, a darker hem and a few fine veins. -> its mask."""
    tips = [f[-1] for f in fingers]
    edge = [wrist] + list(fingers[0][1:])
    for i, (a, b) in enumerate(zip(tips, tips[1:])):
        edge += scallop(a, b, depths[i])[1:]
    edge += scallop(tips[-1], inner, depths[-1])[1:] + [hinge, elbow]
    mem = c.poly(edge)
    spars = [(a, b) for f in fingers for a, b in zip(f, f[1:])] + [(hinge, elbow), (elbow, wrist)]
    d = np.minimum.reduce([c.dist_line(a, b) for a, b in spars])
    reach = np.minimum(c.dist_line(hinge, elbow), c.dist_line(elbow, wrist))
    far = max(math.hypot(t[0] - wrist[0], t[1] - wrist[1]) for t in tips)
    c.put(mem, mat, v_arm + (v_edge - v_arm) * np.clip(reach / (far * 0.85), 0, 1) - 0.16 * np.clip(1 - d / 2.5, 0, 1))
    # veins: fine lines leaving each finger towards the edge, always the same way
    for f in fingers[:-1] if veins else ():
        a, b = f[0], f[-1]
        l = math.hypot(b[0] - a[0], b[1] - a[1])
        nx, ny = -(b[1] - a[1]) / l, (b[0] - a[0]) / l
        for k in ((0.45, 0.75) if veins > 1 else (0.6,)):
            p = lerp(a, b, k)
            q = (p[0] + nx * 5 + (b[0] - a[0]) / l * 3, p[1] + ny * 5 + (b[1] - a[1]) / l * 3)
            c.add(c.line(p, q) & c.erode(mem), -0.14)
    c.add(c.border(c.erode(mem)), -0.12)
    holes = np.zeros_like(mem)
    for hx, hy, rx, ry in tatter:
        holes |= c.ellipse(hx, hy, rx, ry)
    if holes.any():
        c.add(c.dilate(holes) & mem, -0.2)
        c.erase(holes)
    return mem


def drake(id, name, description, accent, mem_ramp, frame_ramp, claw_ramp, hinge, elbow, wrist, fingers, inner, depths,
          horns=(), tatter=(), veins=2, t=1.8, v=(0.3, 0.85), glow_veins=None, style="bat", knob_ramp=None, canvas=(46, 60)):
    """A membrane wing on a cuboid frame. fingers: lists of texel points starting at the wrist. horns: (bone, point,
    direction, length). glow_veins: a ramp - the only glow these wings may have, a faint tint along the veins."""
    m = Model(id, name, description=description, price=2500, accent=accent, style=style, glow="breathe" if glow_veins else "none", scale=SCALE)
    MEM = Mat(mem_ramp, OUT, dither=0.0)
    FR = Mat(frame_ramp, None, dither=0.0)
    CL = Mat(claw_ramp, None, dither=0.0)
    KN = Mat(knob_ramp, None, dither=0.0) if knob_ramp else FR
    mats = [MEM] + ([Mat(glow_veins, None, dither=0.0)] if glow_veins else [])
    w = Wing(m, hinge, elbow, wrist)
    c = Canvas(*canvas)
    mem = membrane(c, hinge, elbow, wrist, fingers, inner, depths, 0, v[0], v[1], veins, tatter)
    if glow_veins:
        # the same vein lines, tinted and faintly lit
        safe = c.erode(mem, 2)
        for f in fingers[:-1]:
            a, b = f[0], f[-1]
            l = math.hypot(b[0] - a[0], b[1] - a[1])
            nx, ny = -(b[1] - a[1]) / l, (b[0] - a[0]) / l
            for k in (0.45, 0.75):
                p = lerp(a, b, k)
                q = (p[0] + nx * 5 + (b[0] - a[0]) / l * 3, p[1] + ny * 5 + (b[1] - a[1]) / l * 3)
                vm = c.line(p, q) & safe
                c.put(vm, 1, np.clip(1 - np.hypot(c.X - p[0], c.Y - p[1]) / 7, 0, 1) * 0.6, 0.3)
    w.surface([(c, 0.0)], mats)
    w.arm(FR, t, t, knob_mat=KN)
    for f in fingers:
        w.finger(f, FR, t * 0.6, t * 0.65, CL)
    for bone, p, direction, length in horns:
        w.horn(bone, p, direction, length, t * 0.6, CL)
    return m


H0 = (3, 26)
BONE = ["#6e6456", "#a89c86", "#d6ccb4", "#f6f0dc"]
GOLD = ["#9a6614", "#d49a2a", "#f6cc54", "#fff2b0"]


# 1. demon bat: tall, three long fingers, deep torn scallops, a claw hook on the wrist
def hellbat():
    return drake("hellbat", "Hellbat Wings", "Three long fingers of black bone, blood-red skin torn deep between them.", "#c22a2a",
                 ["#2a0610", "#4c0a18", "#741220", "#9c1e28", "#bf3330", "#d9503c"], ["#0d0b12", "#1b1822", "#2c2836", "#443e52"], BONE,
                 H0, (8, 15), (15, 3), [[(15, 3), (29, 3), (43, 9)], [(15, 3), (27, 20), (36, 38)], [(15, 3), (17, 26), (17, 52)]],
                 (7, 36), [9.0, 8.5, 6.0], veins=1, t=1.6,
                 tatter=[(29, 13, 1.0, 1.6), (20, 31, 0.9, 1.5)],
                 horns=[("hand", (15, 3), (0.7, -1), 2.6)])


# 2. dragon: wide and low, a thick arm with a row of horns, four short fingers, one broad sail
def drake_wings():
    return drake("drake", "Drake Wings", "A broad amber sail on a thick scaled arm, horns all along it.", "#e8a23a",
                 ["#4a1c0a", "#7c3410", "#ad5a16", "#d98a24", "#f2bb48", "#ffe38a"], ["#0a2420", "#11443a", "#1c6a52", "#2e9468"], BONE,
                 (3, 24), (13, 19), (25, 11), [[(25, 11), (35, 8), (44, 9)], [(25, 11), (36, 16), (44, 23)], [(25, 11), (33, 24), (38, 35)], [(25, 11), (27, 26), (27, 39)]],
                 (7, 39), [2.5, 3.0, 3.0, 4.5], veins=2, t=2.6, v=(0.3, 0.9),
                 horns=[("root", (7, 22), (-0.2, -1), 1.6), ("fore", (13, 19), (0, -1), 2.0), ("fore", (19, 15), (0.1, -1), 1.8), ("hand", (25, 11), (0.3, -1), 2.4)])


# 5. skeletal: the bare frame, fingers curling down, only scraps of skin left near the arm
def skeletal():
    return drake("skeletal", "Skeletal Wings", "What is left of a wing: bleached bone and a few grey rags of skin.", "#d8d2c0",
                 ["#15151c", "#22222c", "#32323e", "#474754", "#5e5e6c", "#787888"], BONE, ["#a89c86", "#d6ccb4", "#f6f0dc", "#ffffff"],
                 H0, (9, 17), (18, 9), [[(18, 9), (30, 10), (39, 20)], [(18, 9), (29, 20), (34, 35)], [(18, 9), (24, 26), (26, 44)], [(18, 9), (18, 26), (17, 40)]],
                 (8, 32), [11.0, 10.0, 8.5, 5.5], veins=0, v=(0.3, 0.75),
                 tatter=[(27, 17, 1.8, 1.4), (23, 26, 1.5, 2.4), (13, 26, 1.4, 2.0)],
                 horns=[("fore", (9, 17), (-0.7, -0.7), 1.4)])


def feathered(id, name, description, accent, ramp, outline, frame_ramp, knob_ramp, hinge, elbow, wrist, hand, flight, canvas=(46, 62),
              coverts=(11, 14), shade=(0.8, 0.45), covert_shade=((0.95, 0.66), (1.0, 0.8)), second=None, hand_tip=None):
    """A feathered wing: flight feathers on one plane, two rows of coverts on a second, a cuboid arm under them.
    flight: (base, tip, width, shape); second: a second ramp index for the coverts."""
    m = Model(id, name, description=description, price=2500, accent=accent, style="feathered", glow="none", scale=SCALE)
    mats = [Mat(ramp, outline, dither=0.0)] + ([Mat(second, outline, dither=0.0)] if second else [])
    FR = Mat(frame_ramp, None, dither=0.0)
    KN = Mat(knob_ramp, None, dither=0.0)
    w = Wing(m, hinge, elbow, wrist)
    n = len(flight)

    def at(k):
        f = k * (n - 1)
        i = min(n - 2, int(f))
        return lerp(flight[i][0], flight[i + 1][0], f - i), lerp(flight[i][1], flight[i + 1][1], f - i)

    t1, t2 = Canvas(*canvas), Canvas(*canvas)
    for base, tip, wd, shape in flight:
        feather(t1, base, tip, wd, 0, shade[0], shade[1], shape=shape, lit=0.12)
    cm = 1 if second else 0
    for j in range(coverts[0]):
        base, tip = at(j / (coverts[0] - 1))
        feather(t2, (base[0], base[1] - 1), lerp(base, tip, 0.44 - 0.05 * math.sin(j * 2.1)), 5.4, cm, covert_shade[0][0], covert_shade[0][1], shaft=-0.08, shape="covert")
    for j in range(coverts[1]):
        base, tip = at(j / (coverts[1] - 1))
        feather(t2, (base[0], base[1] - 2), lerp(base, tip, 0.2), 4.6, cm, covert_shade[1][0], covert_shade[1][1], shaft=0, shape="covert", line=0.35)
    t1.add(Canvas.shift(t2.opaque(), 0, 2) | Canvas.shift(t2.opaque(), 0, 1), -0.2)
    w.surface([(t1, 0.0), (t2, 0.5)], mats)
    w.arm(FR, 1.8, 1.8, knob_mat=KN)
    w.bar("hand", wrist, hand, 1.4, 1.5, FR, over=0.2)
    if hand_tip:
        w.bar("hand", hand, hand_tip, 0.8, 0.9, KN, tipward=0.3)
    return m


# 3. angel: wide, swept back, long clean primaries under two rows of coverts
def seraph():
    P, F = "primary", "feather"
    return feathered("seraph", "Seraph Wings", "Clean white flight feathers under two rows of coverts on a white-and-gold arm.", "#f2d27a",
                     ["#4f5f9c", "#7f90c8", "#aebce6", "#d6dff6", "#f1f4fd", "#ffffff"], "#2c3764", ["#8f93a8", "#bfc4d6", "#e6e9f2", "#ffffff"], GOLD,
                     H0, (9, 17), (18, 7), (32, 9),
                     [((31, 10), (43, 30), 5.0, P), ((29, 9), (42, 41), 5.2, P), ((27, 9), (38, 50), 5.4, P), ((25, 9), (33, 54), 5.4, P),
                      ((22, 9), (28, 50), 5.8, F), ((19, 10), (23, 46), 6.0, F), ((16, 12), (18, 41), 6.0, F), ((12, 16), (13, 37), 5.8, F),
                      ((8, 20), (9, 33), 5.2, F), ((5, 24), (5, 31), 4.4, F)], hand_tip=(36, 12))


# 4. fallen: narrow and drooping, black feathers hanging straight down with ragged, uneven tips
def fallen():
    P = "primary"
    return feathered("fallen", "Fallen Wings", "Black feathers hanging heavy from a low shoulder, the tips ragged and uneven.", "#5a5f78",
                     ["#0e0e16", "#1c1d2a", "#2e3144", "#454a62", "#636a86", "#8c94b0"], "#050508", ["#14141c", "#24242e", "#383844", "#52525e"],
                     ["#24242e", "#3c3c4a", "#5c5c6e", "#84849a"],
                     (3, 12), (9, 7), (16, 6), (25, 12),
                     [((25, 13), (31, 36), 4.4, P), ((23, 11), (28, 52), 4.6, P), ((21, 10), (25, 44), 4.4, P), ((19, 9), (21, 60), 4.8, P),
                      ((17, 9), (17, 49), 4.6, P), ((14, 9), (14, 56), 4.8, P), ((11, 10), (10, 42), 4.6, P), ((8, 11), (7, 47), 4.4, P),
                      ((5, 12), (4, 33), 4.0, P)], canvas=(36, 64), coverts=(8, 10), shade=(0.75, 0.3),
                     covert_shade=((0.85, 0.5), (0.95, 0.65)))


# 6. mechanical: one straight strut off a jointed arm, four separate plate blades hanging from it, a piston
def ironclad():
    m = Model("ironclad", "Ironclad Wings", description="Steel struts, four riveted blades and one orange stripe. Built, not grown.",
              price=2500, accent="#ff8a2a", style="crystal", glow="none", scale=SCALE)
    PL = Mat(["#1c2333", "#333f57", "#55657f", "#8494ae", "#b4c0d4", "#e2e8f2"], "#0d111c", dither=0.0)
    OR = Mat(["#8f2c06", "#d8520f", "#ff8a2a", "#ffc070"], "#0d111c", dither=0.0)
    ST = Mat(["#141a26", "#273142", "#40506a", "#647690"], None, dither=0.0)
    DK = Mat(["#0a0d14", "#141a26", "#222b3a", "#34405a"], None, dither=0.0)
    hinge, elbow, wrist, end = (3, 22), (11, 14), (20, 14), (43, 9)
    w = Wing(m, hinge, elbow, wrist)
    c = Canvas(46, 54)
    blades = [((41, 11), (45, 31), 7), ((34, 13), (37, 41), 8), ((27, 14), (28, 46), 8), ((20, 16), (19, 42), 7), ((13, 17), (11, 34), 6)]
    for i, (base, tip, wd) in enumerate(blades):
        mk, t, s = blade(c, base, tip, wd, "plate")
        c.put(mk, 0, 0.74 - 0.14 * t)
        c.set(mk & (s > 0.2), 0.52)
        c.set(mk & (s > 0.08) & (s <= 0.2), 0.2)
        c.put(mk & (t > 0.62) & (t < 0.72), 1, 0.6)
        c.set(mk & (t > 0.86), 0.3)
        for k in (0.12, 0.3, 0.48):
            p = lerp(base, tip, k)
            c.set(c.rect(int(p[0]) - 2, int(p[1]), int(p[0]) - 1, int(p[1]) + 1) & mk, 0.12)
        c.noline |= False
    w.surface([(c, 0.0)], [PL, OR])
    w.arm(ST, 1.8, 1.8, knob_mat=DK)
    w.bar("hand", wrist, end, 1.3, 1.4, ST, over=0.4)
    w.bar("fore", (6, 24), (17, 16), 0.7, 0.8, DK)
    w.bar("hand", (22, 18), (34, 12), 0.6, 0.7, DK)
    w.knob("hand", end, 1.6, DK, turn=0)
    return m


# 7. fairy: two rounded see-through lobes, each on one thin vein of a frame
def pixie():
    m = Model("pixie", "Pixie Wings", description="Two soft lobes a side, thin as breath, on a single fine vein each.",
              price=2500, accent="#b8f0e0", style="feathered", glow="none", scale=SCALE)
    LO = Mat(["#6fb8c8", "#96d6dc", "#bcecea", "#dcf8f2", "#f6fffc"], "#3a7f96", dither=0.0)
    VE = Mat(["#2f6f88", "#4c94a8", "#78bcc8", "#a8dce0"], None, dither=0.0)
    hinge, elbow, wrist = (4, 28), (6, 26), (8, 25)
    w = Wing(m, hinge, elbow, wrist)
    w.m.bones["hand"]["rig"].update(bend=2.6, amp=0.1, hz=1.6)
    c = Canvas(44, 58)
    for base, tip, wd, skew in (((6, 26), (41, 5), 19, 0.1), ((6, 29), (30, 50), 15, -0.1)):
        mk, t, s = blade(c, base, tip, wd, "petal", skew=skew)
        c.put(mk, 0, np.clip(0.25 + 0.7 * t - 0.12 * s, 0, 1))
        # three fine veins fanning from the root, one soft highlight band
        for off in (-0.45, 0.0, 0.45):
            q = (tip[0] - (tip[1] - base[1]) * off * 0.35, tip[1] + (tip[0] - base[0]) * off * 0.35)
            c.add(c.line(base, lerp(base, q, 0.82)) & c.erode(mk), -0.2)
        c.add(mk & (np.abs(t - 0.55 + s * 0.12) < 0.03) & (s < 0.5) & (s > -0.6), 0.25)
    w.surface([(c, 0.0)], [LO])
    w.bar("root", hinge, wrist, 1.2, 1.2, VE, over=0.2)
    w.bar("hand", wrist, (24, 9), 0.8, 0.8, VE)
    w.bar("hand", (24, 9), (37, 4), 0.5, 0.5, VE)
    w.bar("hand", wrist, (18, 37), 0.7, 0.7, VE)
    w.bar("hand", (18, 37), (26, 47), 0.45, 0.45, VE)
    w.m.box("root", (-0.9, -1.4, 0.0), (1.2, 1.4, ZC + 0.6), bar_skin(2.1, 2.8, ZC + 0.6, VE), name="hub")
    return m


# 8. crystal: a straight, angular frame and flat panes of ice with cut edges - no curve anywhere
def rime():
    m = Model("rime", "Rime Wings", description="Straight spars of frost and panes of cut ice between them. Not one curve.",
              price=2500, accent="#8fd8ff", style="crystal", glow="none", scale=SCALE)
    ICE = Mat(["#1c4a86", "#2f73b8", "#4f9fdc", "#7cc4f0", "#aee0fa", "#e2f6ff"], "#12305c", dither=0.0)
    FR = Mat(["#5d7fa8", "#8fb0d2", "#c4dcf0", "#f4fbff"], None, dither=0.0)
    hinge, elbow, wrist = (3, 30), (10, 22), (17, 14)
    spars = [(27, 1), (44, 12), (38, 34), (22, 46)]
    w = Wing(m, hinge, elbow, wrist)
    c = Canvas(46, 58)
    for i, (a, b) in enumerate(zip(spars, spars[1:])):
        mid = lerp(a, b, 0.5)
        pane = c.poly([wrist, a, lerp(a, b, 0.3), lerp(lerp(a, b, 0.42), wrist, 0.22), lerp(a, b, 0.6), lerp(lerp(a, b, 0.78), wrist, 0.12), b])
        # a pane: one flat tone per facet, split by a straight cut from the wrist; a bright bevel inside its edge
        left = ((c.X - wrist[0]) * (mid[1] - wrist[1]) - (c.Y - wrist[1]) * (mid[0] - wrist[0])) > 0
        c.put(pane, 0, np.where(left, 0.72, 0.5) - 0.1 * i)
        c.add(c.border(c.erode(pane)), 0.2)
        g = lerp(wrist, lerp(a, b, 0.25), 0.62)
        c.set(c.line(g, (g[0] + 3, g[1] - 3)) & c.erode(pane, 2), 1.0)
    pane = c.poly([wrist, spars[-1], (10, 44), (8, 36), hinge, elbow])
    c.put(pane, 0, c.lin(6, 20, 16, 46, 0.4, 0.7))
    c.add(c.border(c.erode(pane)), 0.2)
    w.surface([(c, 0.0)], [ICE])
    w.arm(FR, 1.7, 1.7)
    for sp in spars:
        w.bar("hand", wrist, sp, 1.0, 1.1, FR, over=1.6)
    return m


# 9. leaf: a knotted branch for an arm, twigs for fingers, a separate leaf on every twig
def grove():
    m = Model("grove", "Grove Wings", description="A bent branch, a handful of twigs and a leaf on every one.",
              price=2500, accent="#6fcf5a", style="feathered", glow="none", scale=SCALE)
    LF = Mat(["#12401c", "#1e5e24", "#2f8230", "#4aa63c", "#78c850", "#b4e87a"], "#0a2610", dither=0.0)
    BR = Mat(["#2c1a0e", "#4a2e18", "#6e4826", "#946a3c"], None, dither=0.0)
    hinge, elbow, wrist = (3, 28), (10, 18), (19, 12)
    twigs = [((19, 12), (29, 5)), ((19, 12), (31, 13)), ((19, 12), (27, 21)), ((19, 12), (20, 23)), ((10, 18), (11, 27)), ((14, 15), (14, 7))]
    leaves = [((29, 5), (43, 1), 11), ((31, 13), (45, 19), 12), ((27, 21), (38, 37), 12), ((20, 23), (24, 43), 11), ((11, 27), (9, 43), 10), ((14, 7), (19, 0), 6)]
    w = Wing(m, hinge, elbow, wrist)
    c = Canvas(48, 48)
    for base, tip, wd in leaves[::-1]:
        mk, t, s = blade(c, base, tip, wd, "petal")
        # one half of the leaf in light, the other in shade, a midrib and four side veins
        c.put(mk, 0, np.where(s < 0, 0.72, 0.48) + 0.14 * t - 0.08)
        c.add(c.line(base, lerp(base, tip, 0.92)) & mk, -0.3)
        l = math.hypot(tip[0] - base[0], tip[1] - base[1])
        nx, ny = -(tip[1] - base[1]) / l, (tip[0] - base[0]) / l
        for k in (0.3, 0.52):
            p = lerp(base, tip, k)
            for sgn in (-1, 1):
                q = (p[0] + nx * sgn * wd * 0.3 + (tip[0] - base[0]) / l * 3, p[1] + ny * sgn * wd * 0.3 + (tip[1] - base[1]) / l * 3)
                c.add(c.line(p, q) & c.erode(mk), -0.16)
    w.surface([(c, 0.0)], [LF])
    w.arm(BR, 2.0, 2.0)
    for i, (a, b) in enumerate(twigs):
        w.bar("hand" if a == wrist else "fore", a, b, 0.9, 0.9, BR, over=0.4)
    return m


# 10. flame-feather: upswept, long curling feathers in a fire ramp, two trailing tail plumes
def firebird():
    m = Model("firebird", "Firebird Wings", description="Feathers the colour of a fire from heart to edge, swept up high with two long plumes trailing.",
              price=2500, accent="#ff8a1a", style="feathered", glow="none", scale=SCALE)
    FL = Mat(["#6e0c08", "#b01c08", "#e4460c", "#fb8a18", "#ffc63a", "#fff0a0"], "#3c0406", dither=0.0)
    FR = Mat(["#4a0c08", "#7a1608", "#b02a0a", "#dc5410"], None, dither=0.0)
    hinge, elbow, wrist, hand = (3, 36), (9, 27), (17, 20), (28, 9)
    w = Wing(m, hinge, elbow, wrist)
    t1, t2 = Canvas(46, 64), Canvas(46, 64)

    def plume(c, base, tip, wd, wob, ph):
        mk, t, s = blade(c, base, tip, wd, "flame", wobble=wob, waves=0.9, phase=ph)
        # a feather of fire: yellow along the shaft, orange vane, a red rim - hard bands, shaft drawn in
        c.put(mk, 0, np.clip((1 - np.abs(np.clip(s, -1, 1))) * 0.75 + 0.25 - 0.3 * t, 0.12, 1))
        c.set(c.border(mk), 0.0)
        return mk

    for base, tip, wd, wob, ph in (((28, 9), (44, 1), 7, 1.0, 0.0), ((26, 11), (45, 13), 7, 1.2, 0.8), ((24, 13), (42, 26), 8, 1.4, 1.6),
                                   ((21, 16), (36, 38), 8, 1.4, 2.4), ((18, 19), (33, 62), 6, 2.2, 3.2), ((14, 23), (22, 44), 8, 1.2, 4.0),
                                   ((10, 27), (14, 60), 5, 2.0, 4.8), ((6, 31), (7, 42), 6, 0.8, 5.6)):
        plume(t1, base, tip, wd, wob, ph)
    for j in range(9):
        base = along([hand, wrist, elbow, hinge], j / 8)
        tip = (base[0] + 6 - j * 0.3, base[1] + 8)
        plume(t2, (base[0], base[1] - 1), tip, 5, 0.5, j * 0.7)
    t1.add(Canvas.shift(t2.opaque(), 0, 1), -0.2)
    w.surface([(t1, 0.0), (t2, 0.5)], [FL])
    w.arm(FR, 1.7, 1.7)
    w.bar("hand", wrist, hand, 1.3, 1.4, FR, over=0.2)
    return m


ALL = [hellbat, drake_wings, seraph, fallen, skeletal, ironclad, pixie, rime, grove, firebird]
