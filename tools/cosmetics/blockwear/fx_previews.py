#!/usr/bin/env python3
"""The Store / Locker pictures of the hand and foot effects (wear_fx_*): a Python copy of LimbEffects.draw (the game's
code-drawn voxel effects) rendered with the offline rasteriser on a grey arm or leg pair, see-through background.

    python3 tools/cosmetics/blockwear/fx_previews.py [--seed]

Writes server/cosmetics-seed/wear/fx_<id>_preview.png (384 x 288) and, with --seed, bumps the seed entries' rev + hash.
Keep it in step with LimbEffects.java: same boxes, colours and lighting; the moment of the animation is picked by hand
(TIMES) so every effect shows what it does."""
import hashlib
import json
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import make_blockwear as mb  # noqa: E402
import wearrender as wr  # noqa: E402

OUT = mb.OUT
TAU = math.tau
DEFAULTS = {"shards": (0x7FE3FF, 0xF2FBFF), "sparks": (0xFFE85C, 0xFFFFFF), "runes": (0xB06BFF, 0xFF7AD9), "dust": (0xD8CDB8, 0xA89880),
            "anklet": (0x5CFF9A, 0xE8FFF1), "heelwings": (0xFFFFFF, 0xBFE3FF)}
HANDS, FEET = ("shards", "sparks", "runes"), ("dust", "anklet", "heelwings")
# the moment shown (seconds) and the walk state for the foot ones: (time, swing, amount)
TIMES = {"shards": (1.3, 0, 0), "sparks": (2.55, 0, 0), "runes": (0.9, 0, 0), "dust": (1.0, 3.3, 1.0), "anklet": (0.8, 0.0, 0.0), "heelwings": (0.6, 0.0, 0.2)}


def mix(a, b, t):
    ch = lambda s: (a >> s & 255) * (1 - t) + (b >> s & 255) * t
    return round(ch(16)) << 16 | round(ch(8)) << 8 | round(ch(0))


def frac(x):
    return x - math.floor(x)


def hash_(i, salt):
    """LimbEffects.hash with Java's 32-bit int arithmetic."""
    h = (i * 0x27d4eb2d + salt * 0x165667b1) & 0xFFFFFFFF
    h ^= h >> 15
    h = (h * 0x85ebca6b) & 0xFFFFFFFF
    h ^= h >> 13
    return (h & 0xFFFFFF) / float(0x1000000)


def ease(f):
    return 1 - (1 - f) * (1 - f)


class Cubes:
    def __init__(self):
        self.items = []

    def cube(self, x, y, z, hx, hy, hz, yaw, tilt, rgb, alpha=1.0):
        if alpha <= 0.3 or hx <= 0.01 or hy <= 0.01 or hz <= 0.01:
            return
        self.items.append((x, y, z, hx, hy, hz, yaw, tilt, rgb))


def effect(id, left, time, swing, amount, rgb=-1):
    out = Cubes()
    own = DEFAULTS[id]
    a = own[0] if rgb < 0 else rgb
    b = own[1] if rgb < 0 else mix(rgb, 0xFFFFFF, 0.55)
    side = -1 if left else 1
    move = max(0, min(1, amount))
    sin, cos = math.sin, math.cos
    cube = out.cube
    if id == "shards":
        for i in range(10):
            ring = i % 2
            ang = side * (1 if ring == 0 else -1) * time * 1.5 + i * TAU / 10
            r = 3.3 + 0.25 * sin(time * 2.1 + i * 1.7)
            y = (6.3 if ring == 0 else 8.1) + 0.3 * sin(time * 1.7 + i * 2.3)
            cube(r * cos(ang), y, r * sin(ang), 0.42, 0.95, 0.42, -ang, 0.35 * sin(time * 1.3 + i), mix(a, b, hash_(i, 1)))
    elif id == "sparks":
        for arc in range(4):
            frame = math.floor(time * 9 + arc * 0.37)
            if hash_(frame, 10 + arc) < 0.3:
                continue
            ang = hash_(frame, 20 + arc) * TAU
            y = 7.0 + 3.2 * hash_(frame, 30 + arc)
            for k in range(6):
                ang += 0.3 + 0.25 * hash_(frame * 7 + k, 40 + arc)
                y += (hash_(frame * 7 + k, 50 + arc) - 0.5) * 1.5
                r = 2.95 + 0.6 * hash_(frame * 7 + k, 60 + arc)
                cube(r * cos(ang), max(5.5, min(10.8, y)), r * sin(ang), 0.38, 0.38, 0.38, -ang, 0, b if k % 2 == 0 else a)
        for i in range(4):
            f = frac(time * 1.9 + i * 0.31)
            n = math.floor(time * 1.9 + i * 0.31)
            ang = hash_(n, 70 + i) * TAU
            r = 2.8 + 3.2 * f
            s = 0.22 * (1 - f)
            cube(r * cos(ang), 8.6 + (hash_(n, 80 + i) - 0.5) * 3 + 2.5 * f * f, r * sin(ang), s, s, s, time * 6 + i, time * 5, a, 1 - f)
    elif id == "runes":
        for i in range(6):
            ang = side * time * 0.9 + i * TAU / 6
            lit = max(0, sin(time * 3 - i * TAU / 6))
            cube(3.25 * cos(ang), 8.2, 3.25 * sin(ang), 0.14, 0.72, 0.72, -ang, 0, mix(mix(a, 0, 0.45), b, lit))
            cube(3.42 * cos(ang), 8.2, 3.42 * sin(ang), 0.05, 0.3, 0.3, -ang, 0, mix(a, 0xFFFFFF, 0.4 + 0.6 * lit))
        for i in range(4):
            ang = -side * time * 1.4 + i * TAU / 4
            cube(2.95 * cos(ang), 5.9 + 0.2 * sin(time * 2 + i), 2.95 * sin(ang), 0.1, 0.4, 0.4, -ang, 0, mix(a, b, 0.5))
    elif id == "dust":
        phase = swing * 0.6662 / TAU + (0.5 if left else 0)
        for puff in range(2):
            f = frac(phase + puff * 0.5)
            n = math.floor(phase + puff * 0.5)
            for k in range(6):
                ang = (hash_(n * 9 + k, 3 + puff) - 0.5) * 2.4
                o = (1.2 + 2.8 * hash_(n * 9 + k, 4)) * ease(f)
                h = (0.4 + 0.6 * hash_(n * 9 + k, 5)) * 0.8 * (1 - f) * move
                up = (1.5 + 3.5 * hash_(n * 9 + k, 6)) * f * (1.6 - f)
                cube(sin(ang) * (1.2 + o), 11.6 - up, 1.6 + cos(ang) * o, h, h, h, f * 5 + k, f * 4, mix(a, b, hash_(k, 7)), move * (1 - f * f))
        for i in range(3):
            f = frac(time * 0.45 + i / 3)
            ang = i * 2.1 + time * 0.6
            h = 0.26 * sin(f * math.pi) * (1 - move)
            cube(2.9 * cos(ang), 11.4 - 2.6 * f, 2.9 * sin(ang), h, h, h, time + i, time * 0.7, mix(a, b, i / 2), 1 - move)
    elif id == "anklet":
        for i in range(8):
            ang = side * (time * 1.3 + swing * 0.35) + i * TAU / 8
            y = 10.1 + 0.45 * sin(time * 2.2 + i * TAU / 4)
            cube(3.2 * cos(ang), y, 3.2 * sin(ang), 0.36, 0.62 if i % 2 == 0 else 0.4, 0.36, -ang + TAU / 8, 0, mix(a, b, i % 2))
    else:
        beat = 0.35 * sin(time * (3.5 + 5 * move)) + 0.15
        for k in range(3):
            length = 2.3 - 0.45 * k
            lift = 0.45 + 0.42 * k + beat * (0.6 + 0.3 * k)
            cz = 1.1 + cos(lift) * length
            cy = 10.2 + 0.25 * k - sin(lift) * length
            cube(side * -(2.5 + 0.3 * k), cy, cz, 0.2, 0.42 - 0.05 * k, length, side * -(0.25 + 0.12 * k), lift, mix(a, b, k / 2))
    return out.items


def faces(x, y, z, hx, hy, hz, yaw, tilt, rgb):
    """LimbEffects.cube: six shaded quads (corners, colour). Limb space: y down."""
    cy, sy, ct, st = math.cos(yaw), math.sin(yaw), math.cos(tilt), math.sin(tilt)
    A = np.array([cy * hx, 0, -sy * hx])
    B = np.array([sy * st * hy, ct * hy, cy * st * hy])
    C = np.array([sy * ct * hz, -st * hz, cy * ct * hz])
    out = []
    for n, u, v in ((C, A, B), (A, -C, B), (-C, -A, B), (-A, C, B), (B, A, -C), (-B, A, C)):
        ln = np.linalg.norm(n)
        light = max(0.45, min(1.0, 0.72 - 0.28 * n[1] / ln + 0.12 * n[0] / ln))
        c = np.array([x, y, z]) + n
        col = tuple(int(((rgb >> s) & 255) * light) for s in (16, 8, 0))
        out.append(([c - u + v, c - u - v, c + u - v, c + u + v], col))
    return out


def render(id, hand):
    cols, quads = [], []
    for left in (False, True):
        t, sw, am = TIMES[id]
        t += 0.35 * left                                   # the second limb a little out of step
        for cube in effect(id, left, t, sw if not left else sw + 2.0, am):
            for pts, col in faces(*cube):
                quads.append((pts, left, col))
    palette = np.array([[(*c, 255) for _, _, c in quads]], float)
    m = wr.Mesh(palette)
    cx = lambda left: 3.2 if left else -3.2                # the two limbs side by side in the wearer's space (x = the wearer's left)
    for k, (pts, left, col) in enumerate(quads):
        P = [np.array([cx(left) + p[0], p[1], p[2]]) for p in pts]
        m.quad(P, (0, 0, 0), [((k + 0.5) / len(quads), 0.5)] * 4)
    grey = wr.Mesh(np.array([[(96, 100, 114, 255), (80, 84, 98, 255), (110, 114, 128, 255)]], float))
    c = lambda i: ((i + 0.5) / 3, 0.5, (i + 0.5) / 3, 0.5)
    lo, hi = (-2, 3.0 if hand else 5.0, -2), (2, 10.0 if hand else 12.0, 2)
    for left in (False, True):
        grey.box((cx(left) + lo[0], lo[1], lo[2]), (cx(left) + hi[0], hi[1], hi[2]), c(1 if left else 0))
    centre = (0, 7.0 if hand else 9.0, 0)
    img, a = wr.draw([grey.arrays(), m.arrays()], size=(384, 288), yaw=-25 if hand else 150, pitch=16, zoom=23.0, centre=centre, background=(0, 0, 0), ss=3)
    arr = np.asarray(img, float) / 0.6
    al = np.asarray(a, float) / 255
    rgb = np.clip(arr / np.maximum(al[:, :, None], 1e-3), 0, 255)
    return Image.fromarray(np.dstack([rgb, al * 255]).astype(np.uint8), "RGBA")


def main():
    ids = [i for i in HANDS + FEET if f"fx_{i}" in " ".join(sys.argv[1:]) or len(sys.argv) < 2 or sys.argv[1:] == ["--seed"]]
    for id in ids:
        render(id, id in HANDS).save(OUT / f"fx_{id}_preview.png", optimize=True)
        print("wrote", f"fx_{id}_preview.png")
    if "--seed" in sys.argv:
        path = OUT.parent / "seed.json"
        text = path.read_text()
        seed = json.loads(text)
        for item in seed["items"]:
            if item["id"].startswith("wear_fx_"):
                f = item["files"]
                digest = hashlib.sha256(b"".join((OUT.parent / p).read_bytes() for p in f.values())).hexdigest()[:16]
                if item.get("hash") != digest:
                    item["rev"] = item.get("rev", 1) + 1
                    item["hash"] = digest
        path.write_text(mb.seed_text(text, seed))


if __name__ == "__main__":
    main()
