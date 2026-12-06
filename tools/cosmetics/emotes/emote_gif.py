#!/usr/bin/env python3
"""Animated previews of built emotes, on a real skin:

    python3 tools/cosmetics/emotes/emote_gif.py --skin <skin.png> [--slim] [--size 400] [--sheet] [id ...]

Reads server/cosmetics-seed/emotes/<id>.vemote.json (frames, bends, fps) and writes work/pv/<id>.gif: the whole emote
once round, three-quarter view, dark background, the emote's name in the corner. --sheet also writes
work/pv/contact_sheet.png, one key pose per emote with its name. A small software renderer: every box face is the skin's
own pixels (overlay layers included), drawn back to front; bent limbs are two boxes.
"""
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
import move_kit as mk  # noqa: E402

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SEED = ROOT / "server/cosmetics-seed"
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
BG = (20, 20, 26)
SS = 2   # supersampling

# texture origins (u, v) of each box and of its overlay
UV = {"head": ((0, 0), (32, 0)), "body": ((16, 16), (16, 32)), "rarm": ((40, 16), (40, 32)), "larm": ((32, 48), (48, 48)),
      "rleg": ((0, 16), (0, 32)), "lleg": ((16, 48), (0, 48))}


def camera(yaw=-0.5, pitch=0.2):
    cy, sy, cp, sp = np.cos(yaw), np.sin(yaw), np.cos(pitch), np.sin(pitch)
    turn = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    tilt = np.array([[1, 0, 0], [0, cp, -sp], [0, sp, cp]])
    return tilt @ turn


def boxes(row, bends, slim):
    """[(part, origin, R, lo, hi, v0, v1, grow)]: v0..v1 = which rows of the limb's 12 the box shows."""
    parts = [(np.array(r[:3]), mk.rot(r[3:])) for r in row]
    out = []
    for grow in (0.0, 0.5):
        g = 0.25 if grow and True else 0.0
        out.append(("head", parts[0][0], parts[0][1], np.array([-4.0, -8, -4]), np.array([4.0, 0, 4]), 0, 8, grow))
        out.append(("body", parts[1][0], parts[1][1], np.array([-4.0, 0, -2]), np.array([4.0, 12, 2]), 0, 12, g))
        for i, name in enumerate(("rarm", "larm", "rleg", "lleg")):
            pivot, straight = parts[2 + i]
            if name == "rarm":
                lo, hi = (-2.0, -2.0, -2.0) if slim else (-3.0, -2.0, -2.0), (1.0, 4.0, 2.0)
            elif name == "larm":
                lo, hi = (-1.0, -2.0, -2.0), (2.0, 4.0, 2.0) if slim else (3.0, 4.0, 2.0)
            else:
                lo, hi = (-2.0, 0.0, -2.0), (2.0, 6.0, 2.0)
            lo, hi = np.array(lo), np.array(hi)
            if bends is None:
                hi2 = hi.copy()
                hi2[1] = lo[1] + 12
                out.append((name, pivot, straight, lo, hi2, 0, 12, g))
                continue
            bx, u = bends[i][0], mk.rot(bends[i][2:])
            out.append((name, pivot, u, lo, hi, 0, 6, g))
            joint = pivot + u @ np.array([0.0, hi[1], 0.0])
            out.append((name, joint, u @ mk.rx(bx), np.array([lo[0], 0.0, lo[2]]), np.array([hi[0], 6.0, hi[2]]), 6, 12, g))
    return out


def faces(box, skin):
    """[(corners P0, Pu, Pv (3D), texture crop)] for the six sides of a box."""
    part, origin, r, lo, hi, v0, v1, grow = box
    (u, v) = UV[part][1 if grow else 0]
    w, d = int(round(hi[0] - lo[0])), int(round(hi[2] - lo[2]))
    h = 8 if part == "head" else 12
    lo, hi = lo - grow, hi + grow

    def p(x, y, z):
        return origin + r @ np.array([x, y, z])
    x0, y0, z0 = lo
    x1, y1, z1 = hi
    rows = (v + d + v0, v + d + v1)
    out = [
        (p(x0, y0, z0), p(x1, y0, z0), p(x0, y1, z0), (u + d, rows[0], u + d + w, rows[1])),                  # front
        (p(x1, y0, z1), p(x0, y0, z1), p(x1, y1, z1), (u + d + w + d, rows[0], u + d + w + d + w, rows[1])),  # back
        (p(x0, y0, z1), p(x0, y0, z0), p(x0, y1, z1), (u, rows[0], u + d, rows[1])),                          # the player's right
        (p(x1, y0, z0), p(x1, y0, z1), p(x1, y1, z0), (u + d + w, rows[0], u + d + w + d, rows[1])),          # left
    ]
    if v0 == 0:
        out.append((p(x0, y0, z1), p(x1, y0, z1), p(x0, y0, z0), (u + d, v, u + d + w, v + d)))               # top
    else:   # the cut at the joint: the limb's own row there
        out.append((p(x0, y0, z1), p(x1, y0, z1), p(x0, y0, z0), (u + d, rows[0], u + d + w, rows[0] + 1)))
    if v1 == h:
        out.append((p(x0, y1, z0), p(x1, y1, z0), p(x0, y1, z1), (u + d + w, v, u + d + w + w, v + d)))       # bottom
    else:
        out.append((p(x0, y1, z0), p(x1, y1, z0), p(x0, y1, z1), (u + d, rows[1] - 1, u + d + w, rows[1])))
    return out


class Renderer:
    def __init__(self, skin, slim, size):
        self.skin = Image.open(skin).convert("RGBA")
        self.slim = slim
        self.size = size
        self.cam = camera()
        self.scale = size * SS / 50.0
        self.crops = {}

    def crop(self, rect):
        if rect not in self.crops:
            tex = self.skin.crop(rect)
            self.crops[rect] = tex if tex.getextrema()[3][1] > 0 else None
        return self.crops[rect]

    def project(self, p):
        q = self.cam @ (p - np.array([0.0, 12.0, 0.0]))
        s = self.size * SS
        return np.array([s / 2 + q[0] * self.scale, s * 0.6 + q[1] * self.scale]), q[2]

    def frame(self, row, bends, label=None):
        s = self.size * SS
        img = Image.new("RGBA", (s, s), BG + (255,))
        # the floor's spot
        c, _ = self.project(np.array([0.0, 24.0, 0.0]))
        rx_, ry_ = 13.5 * self.scale, 13.5 * self.scale * abs(self.cam[1, 2]) + 2
        ImageDraw.Draw(img).ellipse([c[0] - rx_, c[1] - ry_, c[0] + rx_, c[1] + ry_], fill=(40, 40, 50, 255))
        todo = []
        for box in boxes(row, bends, self.slim):
            for p0, pu, pv, rect in faces(box, self.skin):
                tex = self.crop(rect)
                if tex is None:
                    continue
                (a, za), (b, zb), (c2, zc) = self.project(p0), self.project(pu), self.project(pv)
                eu, ev = b - a, c2 - a
                det = eu[0] * ev[1] - eu[1] * ev[0]
                if box[7] == 0 and det <= 1e-6:   # facing away (overlays show both sides: they have holes)
                    continue
                if abs(det) < 1e-6:
                    continue
                todo.append(((za + zb + zc) / 3 + (zb + zc - 2 * za) / 6 - (0.02 if box[7] else 0.0), a, eu, ev, det, tex))
        for depth, a, eu, ev, det, tex in sorted(todo, key=lambda t: -t[0]):
            d = a + eu + ev
            xs = [a[0], a[0] + eu[0], a[0] + ev[0], d[0]]
            ys = [a[1], a[1] + eu[1], a[1] + ev[1], d[1]]
            x0, y0 = int(np.floor(min(xs))), int(np.floor(min(ys)))
            x1, y1 = int(np.ceil(max(xs))) + 1, int(np.ceil(max(ys))) + 1
            if x1 <= 0 or y1 <= 0 or x0 >= s or y0 >= s:
                continue
            tw, th = tex.size
            # screen -> texture
            m = np.array([[ev[1], -ev[0]], [-eu[1], eu[0]]]) / det
            m[0] *= tw
            m[1] *= th
            off = m @ (np.array([x0 + 0.5, y0 + 0.5]) - a)
            big = Image.new("RGBA", (tw + 2, th + 2), (0, 0, 0, 0))
            big.paste(tex, (1, 1))
            patch = big.transform((x1 - x0, y1 - y0), Image.AFFINE, (m[0, 0], m[0, 1], off[0] + 1, m[1, 0], m[1, 1], off[1] + 1),
                                  resample=Image.NEAREST)
            shade = 0.78 + 0.22 * min(1.0, abs(det) / (np.linalg.norm(eu) * np.linalg.norm(ev) + 1e-6))
            if shade < 0.995:
                r, g, b, al = patch.split()
                patch = Image.merge("RGBA", tuple(ch.point(lambda v, k=shade: int(v * k)) for ch in (r, g, b)) + (al,))
            img.alpha_composite(patch, (max(x0, 0), max(y0, 0)), (max(-x0, 0), max(-y0, 0)))
        out = img.convert("RGB").resize((self.size, self.size), Image.LANCZOS)
        if label:
            ImageDraw.Draw(out).text((12, 10), label, fill=(255, 170, 70), font=ImageFont.truetype(FONT, max(11, self.size // 26)))
        return out


def load(emote_id):
    data = json.loads((SEED / "emotes" / f"{emote_id}.vemote.json").read_text())
    return data


# key poses the rule below cannot find: seconds into the emote, or "air" = the highest point of a jump
KEY = {"handstand": 1.75, "hero_jump": "air"}


def key_frame(data):
    """The frame furthest from standing still."""
    f = np.array(data["frames"])
    fixed = KEY.get(data["id"])
    if fixed == "air":
        return int(np.argmin(f[:, 4:6, 1].min(axis=1)))
    if fixed is not None:
        return min(len(f) - 1, int(round(fixed * data["fps"])))
    rest = np.array([[0, 0, 0], [0, 0, 0], [-5, 2, 0], [5, 2, 0], [-1.9, 12, 0], [1.9, 12, 0]], dtype=float)
    turn = np.abs(np.sin(f[:, :, 3:] / 2)).sum(axis=(1, 2))
    shift = np.abs(f[:, :, :3] - rest).sum(axis=(1, 2)) / 12
    # only where he faces the camera, and upright poses a little ahead of floor work seen from above
    facing = np.array([mk.rot(row[1][3:])[2, 2] for row in f])
    return int(np.argmax((turn + shift) * (facing > 0.8)))


def main():
    args = sys.argv[1:]

    def opt(name, default=None):
        return args[args.index(name) + 1] if name in args else default
    skin = opt("--skin")
    size = int(opt("--size", 400))
    skip = {i + 1 for i, a in enumerate(args) if a in ("--skin", "--size")}
    ids = [a for i, a in enumerate(args) if not a.startswith("--") and i not in skip]
    out_dir = HERE / "work/pv"
    out_dir.mkdir(parents=True, exist_ok=True)
    renderer = Renderer(skin, "--slim" in args, size)
    cells = []
    for emote_id in ids:
        data = load(emote_id)
        frames, bends = data["frames"], data.get("bends")
        if "--sheet" in args:
            k = key_frame(data)
            small = Renderer(skin, "--slim" in args, 240)
            cell = small.frame(frames[k], [b[i * 5:i * 5 + 5] for i in range(4)] if (b := bends[k] if bends else None) else None)
            ImageDraw.Draw(cell).text((10, 8), data["name"], fill=(255, 170, 70), font=ImageFont.truetype(FONT, 15))
            cells.append(cell)
        if "--no-gif" in args:
            continue
        n = len(frames) - (1 if data["loop"] else 0)
        images = []
        for k in range(n):
            b = [bends[k][i * 5:i * 5 + 5] for i in range(4)] if bends else None
            images.append(renderer.frame(frames[k], b, data["name"].upper()))
        # one palette for the whole clip, so nothing shimmers and frames store only what moved
        strip = Image.new("RGB", (size * min(8, n), size))
        for i, k in enumerate(np.linspace(0, n - 1, min(8, n)).astype(int)):
            strip.paste(images[k], (i * size, 0))
        palette = strip.quantize(96, method=Image.MEDIANCUT, dither=Image.NONE)
        frames_p = [im.quantize(palette=palette, dither=Image.NONE) for im in images]
        ms = round(1000 / data["fps"] / 10) * 10
        durations = [ms] * n
        if not data["loop"]:
            durations[-1] = 700
        path = out_dir / f"{emote_id}.gif"
        frames_p[0].save(path, save_all=True, append_images=frames_p[1:], duration=durations, loop=0, optimize=False, disposal=1)
        print(f"{emote_id:14s} {n:4d} frames {ms} ms  {path.stat().st_size // 1024:5d} KB  {path}", flush=True)
    if cells:
        cols = 5
        rows = (len(cells) + cols - 1) // cols
        sheet = Image.new("RGB", (cols * 240, rows * 240), BG)
        for i, cell in enumerate(cells):
            sheet.paste(cell, ((i % cols) * 240, (i // cols) * 240))
        sheet.save(out_dir / "contact_sheet.png")
        print(out_dir / "contact_sheet.png")


if __name__ == "__main__":
    main()
