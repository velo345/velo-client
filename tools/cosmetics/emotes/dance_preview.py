#!/usr/bin/env python3
"""Contact sheets of a dance: front, side and three-quarter views over the whole loop (work/pv/dance_<id>.png).

    python3 tools/cosmetics/emotes/dance_preview.py floss [dab ...]   (no ids: every dance)

The player's right arm / leg are drawn lighter than the left ones and the face has a nose, so left/right and front/back
can be read off the sheet. A line marks the floor.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import dance_kit  # noqa: E402
import import_emotes as ie  # noqa: E402

HERE = Path(__file__).resolve().parent
SIZES = [(8, 8, 8), (8, 12, 4), (4, 12, 4), (4, 12, 4), (4, 12, 4), (4, 12, 4)]
OFFSETS = [(-4, -8, -4), (-4, 0, -2), (-3, -2, -2), (-1, -2, -2), (-2, 0, -2), (-2, 0, -2)]
COLOURS = [(232, 190, 150), (60, 170, 200), (235, 175, 140), (170, 120, 95), (110, 100, 220), (70, 60, 150)]
CELL = 190
SCALE = 4.6


def rot(xr, yr, zr):
    rx = np.array([[1, 0, 0], [0, np.cos(xr), -np.sin(xr)], [0, np.sin(xr), np.cos(xr)]])
    ry = np.array([[np.cos(yr), 0, np.sin(yr)], [0, 1, 0], [-np.sin(yr), 0, np.cos(yr)]])
    rz = np.array([[np.cos(zr), -np.sin(zr), 0], [np.sin(zr), np.cos(zr), 0], [0, 0, 1]])
    return rz @ ry @ rx


def view_matrix(name):
    if name == "front":
        return np.eye(3)
    if name == "side":
        a = np.pi / 2
        return np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])
    a = 0.55
    return np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])


def draw(frame, view):
    img = Image.new("RGB", (CELL, CELL + 30), (28, 28, 36))
    dr = ImageDraw.Draw(img)
    v = view_matrix(view)
    quads = []
    for i, ((px, py, pz, xr, yr, zr), size, off, c) in enumerate(zip(frame, SIZES, OFFSETS, COLOURS)):
        r = rot(xr, yr, zr)
        o = np.array(off, dtype=float)
        s = np.array(size, dtype=float)
        corners = [o + s * np.array([a, b, k]) for a in (0, 1) for b in (0, 1) for k in (0, 1)]
        pts = [v @ (r @ p + np.array([px, py, pz])) for p in corners]
        for fi, face in enumerate(((0, 1, 3, 2), (4, 5, 7, 6), (0, 1, 5, 4), (2, 3, 7, 6), (0, 2, 6, 4), (1, 3, 7, 5))):
            q = [pts[k] for k in face]
            shade = 1.0 - 0.12 * (fi % 3)
            col = tuple(int(ch * shade) for ch in c)
            if i == 0 and fi == 0:   # the face (model -z): skin a bit lighter plus a nose below
                col = (245, 215, 180)
            quads.append((np.mean([p[2] for p in q]), q, col, i, fi))
        if i == 0:
            nose = v @ (r @ (o + s * np.array([0.5, 0.62, 0.0]) - np.array([0, 0, 1.5])) + np.array([px, py, pz]))
            quads.append((nose[2] - 100, [nose + np.array([-1.2, -1, 0]), nose + np.array([1.2, -1, 0]), nose + np.array([0, 1.5, 0])],
                          (150, 90, 70), 99, 0))
    for depth, q, col, i, fi in sorted(quads, key=lambda e: -e[0]):
        proj = [(CELL / 2 + p[0] * SCALE, 50 + p[1] * SCALE) for p in q]
        dr.polygon(proj, fill=col, outline=(12, 12, 18))
    floor = 50 + 24 * SCALE
    dr.line([(8, floor), (CELL - 8, floor)], fill=(90, 90, 110), width=1)
    return img


def sheet(name, frames, n=12):
    picks = np.linspace(0, len(frames) - 1, n + 1).astype(int)[:-1]
    out = Image.new("RGB", (n * CELL, 3 * (CELL + 30)), (20, 20, 26))
    for col, fi in enumerate(picks):
        for row, view in enumerate(("front", "side", "three")):
            out.paste(draw(frames[fi], view), (col * CELL, row * (CELL + 30)))
    return out


def main():
    import author_dances
    ids = [a for a in sys.argv[1:] if not a.startswith("--")] or list(author_dances.DANCES)
    out_dir = HERE / "work/pv"
    out_dir.mkdir(parents=True, exist_ok=True)
    for i in ids:
        dance = author_dances.DANCES[i]()
        frames = dance_kit.render(dance, 20, ie.euler_continuous)
        img = sheet(i, frames, 10)
        img.save(out_dir / f"dance_{i}.png")
        print(i, f"{dance.duration():.2f}s {len(frames)} frames ->", out_dir / f"dance_{i}.png")


if __name__ == "__main__":
    main()
