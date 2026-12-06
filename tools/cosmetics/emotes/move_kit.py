#!/usr/bin/env python3
"""Keyframe kit for hand-made emotes with elbows and knees (author_moves.py).

A Move is a set of key tracks: every channel has its own keys, so a key only names what changes at that moment and
everything else keeps going where it was. Between keys a channel eases (smooth by default, "in" = accelerating like a
fall, "out" = arriving like a hit, "lin"), then a spring per channel follows the result - the lag, overshoot and settle
that keeps a keyed pose from looking robotic. Layers add procedural motion on top (breathing, bounce, jitter).

Channels (radians, model px; x + = the player's left, y + = down, z - = forwards):
    chest pelvis head       [x, y, z]  x leans forward, y turns to the player's right, z rolls to the player's left
    move                    [x, y, z]  hip offset
    rarm larm rleg lleg     [x, y, z]  upper arm in the chest's frame / thigh in the pelvis' frame: x < 0 lifts it forward,
                                       z > 0 swings the RIGHT limb out to its side (z < 0 the left one)
    rtwist ltwist           upper arm turned about its own length: the way the elbow folds (right arm: < 0 folds inwards
                            across the chest; left arm: > 0)
    relbow lelbow           elbow fold, >= 0 (the forearm comes forward / up)
    rknee lknee             knee fold, >= 0 (the shin goes back)
    rhand lhand + rhik lhik a hand target in model space and how much it counts (0 = the angles above, 1 = the target);
                            the elbow keeps pointing where the angles put it
    rfoot lfoot + rfik lfik the same for a foot (the sole's middle; the floor is y = 24): planted feet while the hips move
    air                     px above the floor
    root, rootpivot         the whole figure turned about a point (flips, cartwheels, spins)

Frames come out like the Mixamo emotes': six parts [x, y, z, xRot, yRot, zRot] - arms and legs there are the straight
stand-ins pointing from shoulder to hand / hip to foot - plus four bend rows [bx, 0, 0, ux, uy, uz] for the game's bendy
limbs (lower half = upper half * Rx(bx)).
"""
import math

import numpy as np

import author_emotes as ae

rot = ae.rot
HIP = ae.HIP
REST = ae.REST
FLOOR = 24.0

SIZES = {
    "chest": 3, "pelvis": 3, "move": 3, "head": 3, "rarm": 3, "larm": 3, "rleg": 3, "lleg": 3,
    "relbow": 1, "lelbow": 1, "rknee": 1, "lknee": 1, "rtwist": 1, "ltwist": 1,
    "rhand": 3, "lhand": 3, "rhik": 1, "lhik": 1, "rfoot": 3, "lfoot": 3, "rfik": 1, "lfik": 1,
    "air": 1, "root": 3, "rootpivot": 3,
}
DEFAULTS = {"rfoot": [-1.9, FLOOR, 0.0], "lfoot": [1.9, FLOOR, 0.0], "rhand": [-6.0, 12.0, 0.0], "lhand": [6.0, 12.0, 0.0],
            "rootpivot": [0.0, 12.0, 0.0]}
# (Hz, damping ratio); None = the channel follows its keys exactly
SPRINGS = {
    "chest": (5.5, 0.62), "pelvis": (6.5, 0.72), "move": (6.5, 0.8), "head": (4.0, 0.52),
    "rarm": (5.0, 0.55), "larm": (5.0, 0.55), "rleg": (7.5, 0.8), "lleg": (7.5, 0.8),
    "relbow": (6.0, 0.6), "lelbow": (6.0, 0.6), "rknee": (8.0, 0.85), "lknee": (8.0, 0.85),
    "rtwist": (6.0, 0.75), "ltwist": (6.0, 0.75),
    "rhand": (7.0, 0.8), "lhand": (7.0, 0.8), "rhik": None, "lhik": None,
    "rfoot": None, "lfoot": None, "rfik": None, "lfik": None,
    "air": None, "root": None, "rootpivot": None,
}
OFFSET = {}
_o = 0
for _name, _size in SIZES.items():
    OFFSET[_name] = _o
    _o += _size
N = _o

LIMB_BOX = {"rarm": (-3, -2, -2), "larm": (-1, -2, -2), "rleg": (-2, 0, -2), "lleg": (-2, 0, -2)}
ARM = (4.0, 6.0)   # pivot to elbow, elbow to the hand's end
LEG = (6.0, 6.0)


def smooth(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


EASES = {
    "smooth": smooth,
    "lin": lambda x: min(1.0, max(0.0, x)),
    "in": lambda x: min(1.0, max(0.0, x)) ** 2,
    "out": lambda x: 1 - (1 - min(1.0, max(0.0, x))) ** 2,
    "snap": lambda x: smooth(smooth(x)),
}


def rx(a):
    return rot((a, 0.0, 0.0))


def ry(a):
    return rot((0.0, a, 0.0))


def mirror(pose):
    """The key with left and right swapped."""
    out = {}
    swap = {"rarm": "larm", "larm": "rarm", "rleg": "lleg", "lleg": "rleg", "relbow": "lelbow", "lelbow": "relbow",
            "rknee": "lknee", "lknee": "rknee", "rtwist": "ltwist", "ltwist": "rtwist", "rhand": "lhand", "lhand": "rhand",
            "rhik": "lhik", "lhik": "rhik", "rfoot": "lfoot", "lfoot": "rfoot", "rfik": "lfik", "lfik": "rfik"}
    for name, v in pose.items():
        if name.startswith("_"):
            out[name] = v
        elif name in ("move", "rhand", "lhand", "rfoot", "lfoot", "rootpivot"):
            out[swap.get(name, name)] = [-v[0], v[1], v[2]]
        elif name in ("chest", "pelvis", "head", "rarm", "larm", "rleg", "lleg", "root"):
            out[swap.get(name, name)] = [v[0], -v[1], -v[2]]
        elif name in ("rtwist", "ltwist"):
            out[swap[name]] = -v
        else:
            out[swap.get(name, name)] = v
    return out


class Move:
    """keys: [(time, {channel: value, "_ease": name})] in seconds (times `unit`, e.g. the music's beat); `length` in the
    same unit. loop: the tracks wrap round; otherwise every channel starts and ends at rest unless keyed there."""

    def __init__(self, keys, length, loop=False, unit=1.0, springs=None, layers=(), ground="floor", ground_parts="all"):
        self.unit = unit
        self.length = length * unit
        self.loop = loop
        self.layers = list(layers)
        self.ground = ground            # "floor": only lifted out of the floor; "touch": the lowest point rests on it
        self.ground_parts = ground_parts  # "all" or "legs"
        self.springs = dict(SPRINGS)
        if springs:
            self.springs.update(springs)
        self.tracks = {}
        for t, pose in sorted(keys, key=lambda k: k[0]):
            ease = pose.get("_ease", "smooth")
            for name, v in pose.items():
                if name.startswith("_"):
                    continue
                value = np.atleast_1d(np.array(v, dtype=float))
                if len(value) != SIZES[name]:
                    raise ValueError(f"{name}: {v}")
                self.tracks.setdefault(name, []).append((t * unit, value, ease))
        self.table = self._simulate()

    def rest(self, name):
        return np.array(DEFAULTS.get(name, [0.0] * SIZES[name]), dtype=float)

    def channel(self, name, t):
        keys = self.tracks.get(name)
        if not keys:
            return self.rest(name)
        if self.loop:
            t = t % self.length
            if t < keys[0][0]:
                a = (keys[-1][0] - self.length, keys[-1][1], keys[-1][2])
                b = keys[0]
            elif t >= keys[-1][0]:
                a = keys[-1]
                b = (keys[0][0] + self.length, keys[0][1], keys[0][2])
            else:
                a = b = None
        else:
            if t <= keys[0][0]:
                if keys[0][0] <= 1e-9:
                    return keys[0][1]
                a, b = (0.0, self.rest(name), "smooth"), keys[0]
            elif t >= keys[-1][0]:
                return keys[-1][1]
            else:
                a = b = None
        if a is None:
            for i in range(len(keys) - 1):
                if keys[i][0] <= t < keys[i + 1][0]:
                    a, b = keys[i], keys[i + 1]
                    break
        span = b[0] - a[0]
        w = EASES[b[2]]((t - a[0]) / span) if span > 1e-9 else 1.0
        return a[1] + (b[1] - a[1]) * w

    def target(self, t):
        v = np.zeros(N)
        for name, size in SIZES.items():
            v[OFFSET[name]:OFFSET[name] + size] = self.channel(name, t)
        return v

    def _simulate(self):
        dt = 1.0 / 240
        steps = int(round(self.length / dt))
        omega = np.zeros(N)
        zeta = np.zeros(N)
        exact = np.zeros(N, dtype=bool)
        for name, size in SIZES.items():
            s = slice(OFFSET[name], OFFSET[name] + size)
            if self.springs[name] is None:
                exact[s] = True
            else:
                omega[s] = 2 * math.pi * self.springs[name][0]
                zeta[s] = self.springs[name][1]
        x = self.target(0.0).copy()
        v = np.zeros(N)
        out = None
        for lap in range(3 if self.loop else 1):
            rows = []
            for k in range(steps + 1):
                tgt = self.target(k * dt)
                a = omega * omega * (tgt - x) - 2 * zeta * omega * v
                v += a * dt
                x += v * dt
                x[exact] = tgt[exact]
                rows.append(x.copy())
            out = np.array(rows)
        self.dt = dt
        return out

    def at(self, t):
        k = min(max(t, 0.0), self.length) / self.dt
        i = min(int(k), len(self.table) - 2)
        f = k - i
        v = self.table[i] * (1 - f) + self.table[i + 1] * f
        p = {name: v[OFFSET[name]:OFFSET[name] + size].copy() for name, size in SIZES.items()}
        for layer in self.layers:
            layer(t, p)
        return p

    # ------------------------------------------------------------ posing

    def render(self, fps, euler):
        frames = []
        n = int(round(self.length * fps))
        for k in range(n + 1):
            t = (k % n) / fps if self.loop else min(k / fps, self.length)
            parts, bends = solve(self.at(t))
            parts, bends = self._grounded(parts, bends, float(self.at(t)["air"][0]))
            row = []
            for i, (pivot, r) in enumerate(parts):
                e = euler(r, frames[-1][i][3:] if frames else None)
                row.append([round(float(c), 2) for c in pivot] + [round(float(a), 3) for a in e])
            for j, (bx, u) in enumerate(bends):
                e = euler(u, frames[-1][6 + j][3:] if frames else None)
                row.append([round(float(bx), 3), 0.0, 0.0] + [round(float(a), 3) for a in e])
            frames.append(row)
        return frames

    def _grounded(self, parts, bends, air):
        pts = body_points(parts, bends, self.ground_parts)
        lowest = pts[:, 1].max()
        dy = FLOOR - lowest
        if self.ground == "floor":
            dy = min(0.0, dy)
        elif self.ground == "none":
            dy = 0.0
        dy -= air
        return [(pivot + np.array([0.0, dy, 0.0]), r) for pivot, r in parts], bends


def two_bone(start, target, pole, lengths, leg):
    """Upper rotation and fold for a limb from `start` reaching `target`, its joint towards `pole`."""
    l1, l2 = lengths
    d = target - start
    dist = float(np.linalg.norm(d))
    dist = min(max(dist, abs(l1 - l2) + 0.3), l1 + l2 - 1e-3)
    dhat = d / max(np.linalg.norm(d), 1e-6)
    p = pole - dhat * float(np.dot(pole, dhat))
    if np.linalg.norm(p) < 1e-4:
        p = np.array([0.0, 0.0, -1.0 if leg else 1.0]) - dhat * (-dhat[2] if leg else dhat[2])
    p /= max(np.linalg.norm(p), 1e-6)
    cos_a = (l1 * l1 + dist * dist - l2 * l2) / (2 * l1 * dist)
    a = math.acos(min(1.0, max(-1.0, cos_a)))
    cos_c = (l1 * l1 + l2 * l2 - dist * dist) / (2 * l1 * l2)
    flex = math.pi - math.acos(min(1.0, max(-1.0, cos_c)))
    y = math.cos(a) * dhat + math.sin(a) * p
    side = p - y * float(np.dot(p, y))
    side /= max(np.linalg.norm(side), 1e-6)
    z = -side if leg else side
    x = np.cross(y, z)
    return np.column_stack([x, y, z]), flex


def reach_angle(flex, lengths):
    """Angle between the upper half and the line to the limb's end."""
    l1, l2 = lengths
    dist = math.sqrt(max(1e-6, l1 * l1 + l2 * l2 + 2 * l1 * l2 * math.cos(flex)))
    return math.acos(min(1.0, max(-1.0, (l1 * l1 + dist * dist - l2 * l2) / (2 * l1 * dist))))


def solve(p):
    """A channel dict -> the six parts [(pivot, R)] and four bends [(bx, U)]."""
    chest, pelvis = rot(p["chest"]), rot(p["pelvis"])
    move = p["move"]

    def upper(q):
        return HIP + chest @ (q - HIP) + move

    def lower(q):
        return HIP + pelvis @ (q - HIP) + move

    parts = [(upper(REST["head"]), chest @ rot(p["head"])), (upper(REST["body"]), chest)]
    bends = []
    for side, name in (("r", "rightArm"), ("l", "leftArm")):
        start = upper(REST[name])
        u = chest @ rot(p[side + "arm"]) @ ry(float(p[side + "twist"][0]))
        flex = max(0.0, float(p[side + "elbow"][0]))
        w = float(p[side + "hik"][0])
        if w > 1e-3:
            elbow = start + u @ np.array([0.0, ARM[0], 0.0])
            hand = elbow + u @ rx(-flex) @ np.array([0.0, ARM[1], 0.0])
            target = hand + (p[side + "hand"] - hand) * min(1.0, w)
            u, flex = two_bone(start, target, elbow - start, ARM, False)
        parts.append((start, u @ rx(-reach_angle(flex, ARM))))
        bends.append((-flex, u))
    for side, name in (("r", "rightLeg"), ("l", "leftLeg")):
        start = lower(REST[name])
        u = pelvis @ rot(p[side + "leg"])
        flex = max(0.0, float(p[side + "knee"][0]))
        w = float(p[side + "fik"][0])
        if w > 1e-3:
            foot = start + u @ np.array([0.0, LEG[0], 0.0]) + u @ rx(flex) @ np.array([0.0, LEG[1], 0.0])
            target = foot + (p[side + "foot"] - foot) * min(1.0, w)
            u, flex = two_bone(start, target, u @ np.array([0.0, 0.0, -1.0]), LEG, True)
        parts.append((start, u @ rx(reach_angle(flex, LEG))))
        bends.append((flex, u))
    r = rot(p["root"])
    if abs(p["root"]).max() > 1e-6:
        rp = p["rootpivot"]
        parts = [(rp + r @ (pivot - rp), r @ m) for pivot, m in parts]
        bends = [(bx, r @ u) for bx, u in bends]
    return parts, bends


def limb_boxes(parts, bends):
    """[(name, origin, R, lo, hi)] boxes of the bent figure: head, body, and each limb's upper and lower half."""
    out = [("head", parts[0][0], parts[0][1], np.array([-4.0, -8.0, -4.0]), np.array([4.0, 0.0, 4.0])),
           ("body", parts[1][0], parts[1][1], np.array([-4.0, 0.0, -2.0]), np.array([4.0, 12.0, 2.0]))]
    for i, name in enumerate(("rarm", "larm", "rleg", "lleg")):
        pivot = parts[2 + i][0]
        bx, u = bends[i]
        ox, oy, oz = LIMB_BOX[name]
        out.append((name, pivot, u, np.array([ox, oy, oz], dtype=float), np.array([ox + 4.0, oy + 6.0, oz + 4.0])))
        joint = pivot + u @ np.array([0.0, oy + 6.0, 0.0])
        out.append((name + "2", joint, u @ rx(bx), np.array([ox, 0.0, oz], dtype=float), np.array([ox + 4.0, 6.0, oz + 4.0])))
    return out


def corners(box):
    _, origin, r, lo, hi = box
    return np.array([origin + r @ np.array([x, y, z]) for x in (lo[0], hi[0]) for y in (lo[1], hi[1]) for z in (lo[2], hi[2])])


def body_points(parts, bends, which="all"):
    boxes = limb_boxes(parts, bends)
    if which == "legs":
        boxes = [b for b in boxes if b[0].startswith(("rleg", "lleg"))]
    return np.concatenate([corners(b) for b in boxes])


def clip_report(parts, bends):
    """How deep (px) a forearm's or shin's centre line runs inside the head or the body: > ~1 is a limb through the figure."""
    boxes = {b[0]: b for b in limb_boxes(parts, bends)}
    worst = 0.0
    where = ""
    for limb in ("rarm2", "larm2", "rleg2", "lleg2"):
        _, origin, r, lo, hi = boxes[limb]
        cx = (lo[0] + hi[0]) / 2
        for s in np.linspace(0.25, 1.0, 7):
            q = origin + r @ np.array([cx, 6.0 * s, 0.0])
            for target in ("head", "body"):
                _, o2, r2, lo2, hi2 = boxes[target]
                local = r2.T @ (q - o2)
                depth = float(min((local - lo2).min(), (hi2 - local).min()))
                if depth > worst:
                    worst, where = depth, f"{limb}->{target}"
    return worst, where
