#!/usr/bin/env python3
"""Contact sheets of the hand-keyed emotes (author_moves.py), elbows and knees drawn as the game bends them:

    python3 tools/cosmetics/emotes/move_preview.py [id ...] [--straight] [--n 12]

Front and three-quarter views over the whole emote -> work/pv/move_<id>.png. The player's right arm and leg are the
lighter ones, the face has a nose, a line marks the floor. --straight draws the stand-in rows instead (what the launcher
and versions without bendy limbs show). Also prints how far anything sinks into the floor and whether a forearm or shin
runs through the head or the body.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import import_emotes as ie  # noqa: E402
import move_kit as mk  # noqa: E402

HERE = Path(__file__).resolve().parent
COLOURS = {"head": (232, 190, 150), "body": (60, 170, 200), "rarm": (240, 185, 150), "larm": (165, 115, 90),
           "rleg": (120, 110, 235), "lleg": (65, 55, 145)}
CELL_W, CELL_H = 150, 170
SCALE = 3.7
TOP = 46


def view_matrix(name):
    a = {"front": 0.0, "side": np.pi / 2, "three": 0.6}[name]
    return np.array([[np.cos(a), 0, np.sin(a)], [0, 1, 0], [-np.sin(a), 0, np.cos(a)]])


def frame_boxes(row, straight):
    parts = [(np.array(r[:3]), mk.rot(r[3:])) for r in row[:6]]
    if straight or len(row) < 10:
        bends = [(0.0, parts[2 + i][1]) for i in range(4)]
    else:
        bends = [(row[6 + i][0], mk.rot(row[6 + i][3:])) for i in range(4)]
    return parts, bends


def draw(row, view, straight=False):
    img = Image.new("RGB", (CELL_W, CELL_H), (28, 28, 36))
    dr = ImageDraw.Draw(img)
    v = view_matrix(view)
    parts, bends = frame_boxes(row, straight)
    quads = []
    for box in mk.limb_boxes(parts, bends):
        name = box[0]
        colour = COLOURS[name.rstrip("2")]
        if name.endswith("2"):
            colour = tuple(int(c * 0.86) for c in colour)
        pts = [v @ p for p in mk.corners(box)]
        for fi, face in enumerate(((0, 1, 3, 2), (4, 5, 7, 6), (0, 1, 5, 4), (2, 3, 7, 6), (0, 2, 6, 4), (1, 3, 7, 5))):
            q = [pts[k] for k in face]
            shade = 1.0 - 0.1 * (fi // 2)
            col = tuple(int(ch * shade) for ch in colour)
            if name == "head" and fi == 4:   # the face (model -z)
                col = (250, 222, 190)
            quads.append((np.mean([p[2] for p in q]), q, col))
        if name == "head":
            _, origin, r, lo, hi = box
            nose = v @ (origin + r @ np.array([0.0, -3.0, -4.6]))
            quads.append((nose[2] - 0.5, [nose + np.array([-1.3, -1, 0]), nose + np.array([1.3, -1, 0]), nose + np.array([0, 1.6, 0])],
                          (150, 90, 70)))
    for depth, q, col in sorted(quads, key=lambda e: -e[0]):
        dr.polygon([(CELL_W / 2 + p[0] * SCALE, TOP + p[1] * SCALE) for p in q], fill=col, outline=(12, 12, 18))
    floor = TOP + 24 * SCALE
    dr.line([(4, floor), (CELL_W - 4, floor)], fill=(95, 95, 115), width=1)
    return img


def sheet(frames, n=12, straight=False, views=("front", "three")):
    picks = np.linspace(0, len(frames) - 1, n).astype(int)
    out = Image.new("RGB", (n * CELL_W, len(views) * CELL_H), (20, 20, 26))
    for col, fi in enumerate(picks):
        for r, view in enumerate(views):
            out.paste(draw(frames[fi], view, straight), (col * CELL_W, r * CELL_H))
    return out


def report(frames):
    sink = 0.0
    worst = (0.0, "", 0)
    for k, row in enumerate(frames):
        parts, bends = frame_boxes(row, False)
        sink = max(sink, mk.body_points(parts, bends)[:, 1].max() - mk.FLOOR)
        depth, where = mk.clip_report(parts, bends)
        if depth > worst[0]:
            worst = (depth, where, k)
    return sink, worst


def main():
    import author_moves
    args = sys.argv[1:]
    n = int(args[args.index("--n") + 1]) if "--n" in args else 12
    straight = "--straight" in args
    views = ("front", "side") if "--side" in args else ("front", "three")
    ids = [a for i, a in enumerate(args) if not a.startswith("--") and (i == 0 or args[i - 1] != "--n")] or list(author_moves.MOVES)
    out_dir = HERE / "work/pv"
    out_dir.mkdir(parents=True, exist_ok=True)
    for i in ids:
        move = author_moves.MOVES[i](0.5)
        frames = move.render(20, ie.euler_continuous)
        path = out_dir / f"move_{i}{'_straight' if straight else ''}.png"
        sheet(frames, n, straight, views).save(path)
        sink, (depth, where, k) = report(frames)
        print(f"{i:14s} {move.length:5.2f}s {len(frames):4d} frames  sink {sink:4.1f}  clip {depth:4.1f} {where} @{k / 20:.2f}s  -> {path}")


if __name__ == "__main__":
    main()
