#!/usr/bin/env python3
"""A small choreography kit for the hand-made dances (author_dances.py).

A dance is a list of KEY POSES on a beat grid. Between keys the motion eases in and out, then a per-part spring
(stiffness and damping differ for hips, chest, arms, head) follows the result - that is what gives the lag, the
overshoot and the settle after a hit that stiff keyframe tweens never have. Every frame is then GROUNDED: the body is
moved so the lowest foot touches the floor (a dance that stays on the floor never floats or sinks), unless the pose
asks for air.

Pose channels (radians; model px for move/air):
    chest, pelvis, head   [x, y, z]  x leans forward, y turns (+ = to the player's right), z rolls (+ = to the player's left)
    rarm, larm            [x, y, z]  x < 0 lifts forward (-pi/2 = ahead), z > 0 swings the RIGHT arm out (left arm in)
    rleg, lleg            [x, y, z]  like the arms: x < 0 kicks forward
    move                  [x, y, z]  body offset, x + = player's left, z - = forward
    air                   px above the floor (hops)
A key is written as a dict with only the channels that matter - the rest stays at the neutral pose.
"""
import math

import numpy as np

import author_emotes as ae

CHANNELS = ["chest", "pelvis", "move", "head", "rarm", "larm", "rleg", "lleg"]
N = len(CHANNELS) * 3 + 1  # + air

# spring per channel group: (frequency in Hz, damping ratio). Lower damping = more overshoot.
SPRINGS = {
    "chest": (6.5, 0.62), "pelvis": (7.5, 0.7), "move": (7.5, 0.75), "head": (4.2, 0.5),
    "rarm": (5.2, 0.5), "larm": (5.2, 0.5), "rleg": (8.0, 0.75), "lleg": (8.0, 0.75), "air": (9.0, 0.8),
}


def vec(pose):
    v = np.zeros(N)
    for i, name in enumerate(CHANNELS):
        if name in pose:
            v[i * 3:i * 3 + 3] = pose[name]
    v[-1] = pose.get("air", 0.0)
    return v


def mirror(pose):
    """The pose with left and right swapped (what the dance does on its other side)."""
    out = {}
    for name, v in pose.items():
        if name == "move":
            out["move"] = [-v[0], v[1], v[2]]
        elif name in ("chest", "pelvis", "head"):
            out[name] = [v[0], -v[1], -v[2]]
        elif name in ("rarm", "larm", "rleg", "lleg"):
            other = {"rarm": "larm", "larm": "rarm", "rleg": "lleg", "lleg": "rleg"}[name]
            out[other] = [v[0], -v[1], -v[2]]
        else:
            out[name] = v
    return out


def smooth(x):
    x = min(1.0, max(0.0, x))
    return x * x * (3 - 2 * x)


class Dance:
    """keys: [(beat, pose dict)] over `beats` beats (the loop); `ease` 0 = linear travel, 1 = full ease in/out."""

    def __init__(self, keys, beats, bpm, ease=0.65, springs=None):
        self.keys = sorted(((b, vec(p)) for b, p in keys), key=lambda k: k[0])
        self.beats = beats
        self.beat = 60.0 / bpm
        self.ease = ease
        self.springs = dict(SPRINGS)
        if springs:
            self.springs.update(springs)
        self.table = self._simulate()

    def duration(self):
        return self.beats * self.beat

    def target(self, b):
        b = b % self.beats
        ks = self.keys
        for i, (kb, kv) in enumerate(ks):
            nb, nv = ks[(i + 1) % len(ks)]
            if i + 1 == len(ks):
                nb += self.beats
            if kb <= b < nb or (i + 1 == len(ks) and b >= kb):
                span = nb - kb
                x = (b - kb) / span if span > 0 else 1.0
                w = self.ease * smooth(x) + (1 - self.ease) * x
                return kv + (nv - kv) * w
        return ks[0][1]

    def _simulate(self):
        dt = 1.0 / 240
        loop = self.duration()
        steps = int(round(loop / dt))
        x = self.target(0.0).copy()
        v = np.zeros(N)
        # per element spring constants
        omega = np.zeros(N)
        zeta = np.zeros(N)
        for i, name in enumerate(CHANNELS):
            f, z = self.springs[name]
            omega[i * 3:i * 3 + 3] = 2 * math.pi * f
            zeta[i * 3:i * 3 + 3] = z
        omega[-1], zeta[-1] = 2 * math.pi * self.springs["air"][0], self.springs["air"][1]
        out = None
        for lap in range(4):  # settle into the steady cycle, keep the last lap
            rows = []
            for k in range(steps):
                tgt = self.target(k * dt / self.beat)
                a = omega * omega * (tgt - x) - 2 * zeta * omega * v
                v += a * dt
                x += v * dt
                rows.append(x.copy())
            out = np.array(rows)
        self.dt = dt
        return out

    def at(self, t):
        k = (t / self.dt) % len(self.table)
        i = int(k)
        f = k - i
        return self.table[i] * (1 - f) + self.table[(i + 1) % len(self.table)] * f

    def pose(self, t):
        v = self.at(t)
        p = ae.Pose()
        p.chest = list(v[0:3])
        p.pelvis = list(v[3:6])
        p.move = list(v[6:9])
        p.head = list(v[9:12])
        p.rarm = list(v[12:15])
        p.larm = list(v[15:18])
        p.rleg = list(v[18:21])
        p.lleg = list(v[21:24])
        p.air = float(v[24])
        return p


FOOT_CORNERS = [np.array([sx * 2.0, 12.0, sz * 2.0]) for sx in (-1, 1) for sz in (-1, 1)]


def ground_shift(parts, air=0.0):
    """How far to move the body down so the lowest foot corner sits on the floor (y = 24), then up by the hop height."""
    lowest = -1e9
    for pivot, r in parts[4:6]:
        for c in FOOT_CORNERS:
            lowest = max(lowest, (pivot + r @ c)[1])
    return (24.0 - lowest) - air


def render(dance, fps, euler):
    """Frames for the .vemote (same layout as author_emotes.render) with the feet on the floor."""
    frames = []
    n = int(round(dance.duration() * fps))
    for k in range(n + 1):
        t = (k % n) / fps  # the last frame is the first again: a seamless loop
        p = dance.pose(t)
        parts = ae.compose(p, euler)
        dy = ground_shift(parts, getattr(p, "air", 0.0))
        row = []
        for i, (pivot, r) in enumerate(parts):
            x, y, z = euler(r, frames[-1][i][3:] if frames else None)
            row.append([round(float(pivot[0]), 2), round(float(pivot[1] + dy), 2), round(float(pivot[2]), 2),
                        round(float(x), 3), round(float(y), 3), round(float(z), 3)])
        frames.append(row)
    return frames
