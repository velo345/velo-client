#!/usr/bin/env python3
"""Blockbench dances -> emote frames.

    python3 tools/cosmetics/emotes/import_bbmodel.py [clip ...]     contact sheets -> work/pv/bb_<clip>.png

Reads work/bb/emotes.bbmodel: the player rig with a second segment per limb (root > body > head, arms > forearms;
root > legs > shins) and one baked animation per dance ("animation.<clip>", a key per bone every 1/20 s, the last frame
equal to the first). Blockbench is y up with the right arm at +x; the game's model is y down with it at -x - a half turn
about z, so x and y angles change sign and z angles stay. Every frame becomes the six parts plus the four bend rows
(build_emotes.py: src ("bb", "<clip>")); the straight stand-in limbs point from shoulder to hand / hip to foot.
"""
import json
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import move_kit as mk  # noqa: E402

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "work/bb/emotes.bbmodel"
BONES = ["root", "body", "head", "rightArm", "rightForearm", "leftArm", "leftForearm", "rightLeg", "rightShin", "leftLeg", "leftShin"]
PARENT = {"body": "root", "head": "body", "rightArm": "body", "leftArm": "body", "rightForearm": "rightArm", "leftForearm": "leftArm",
          "rightLeg": "root", "leftLeg": "root", "rightShin": "rightLeg", "leftShin": "leftLeg"}
# where each game part hangs (model px) and the rig bone that carries it
PARTS = [("head", [0.0, 0.0, 0.0]), ("body", [0.0, 0.0, 0.0]), ("rightArm", [-5.0, 2.0, 0.0]), ("leftArm", [5.0, 2.0, 0.0]),
         ("rightLeg", [-1.9, 12.0, 0.0]), ("leftLeg", [1.9, 12.0, 0.0])]
LOWER = ["rightForearm", "leftForearm", "rightShin", "leftShin"]
_cache = {}


def to_model(p):
    return np.array([-p[0], 24.0 - p[1], p[2]])


def load():
    if "data" not in _cache:
        data = json.loads(SOURCE.read_text())
        pivots = {}

        def walk(nodes):
            for n in nodes:
                if isinstance(n, dict):
                    pivots[n["name"]] = to_model(n["origin"])
                    walk(n.get("children", []))
        walk(data["outliner"])
        _cache["data"] = ({a["name"].split(".", 1)[1]: a for a in data["animations"]}, pivots)
    return _cache["data"]


def clips():
    return list(load()[0])


def tracks(anim):
    """bone -> (rotation [n, 3] radians in model space, position [n, 3] model px)."""
    out = {}
    for animator in anim["animators"].values():
        chans = {"rotation": [], "position": []}
        for k in animator["keyframes"]:
            if k["channel"] in chans:
                chans[k["channel"]].append((k["time"], [float(k["data_points"][0][c]) for c in "xyz"]))
        r = np.array([v for _, v in sorted(chans["rotation"])])
        p = np.array([v for _, v in sorted(chans["position"])])
        out[animator["name"]] = (np.radians(r) * [-1.0, -1.0, 1.0], p * [-1.0, -1.0, 1.0])
    return out


def frames(clip, euler):
    anims, pivots = load()
    anim = anims[clip]
    tr = tracks(anim)
    n = len(tr["root"][0])
    out = []
    for k in range(n):
        world = {}
        for bone in BONES:   # parents first
            r = mk.rot(tr[bone][0][k])
            t = pivots[bone] - r @ pivots[bone] + tr[bone][1][k]
            if bone in PARENT:
                pr, pt = world[PARENT[bone]]
                r, t = pr @ r, pr @ t + pt
            world[bone] = (r, t)
        row = []
        bends = []
        for i, (bone, rest) in enumerate(PARTS):
            r, t = world[bone]
            pivot = r @ np.array(rest) + t
            if i >= 2:
                lower = mk.rot(tr[LOWER[i - 2]][0][k])
                bx = float(np.arctan2(lower[2, 1], lower[1, 1]))   # the fold about x (the rig only bends there)
                bends.append((bx, r))
                lengths = mk.ARM if i < 4 else mk.LEG
                r = r @ mk.rx(np.sign(bx) * mk.reach_angle(abs(bx), lengths))
            e = euler(r, out[-1][i][3:] if out else None)
            row.append([round(float(c), 2) for c in pivot] + [round(float(a), 3) for a in e])
        for j, (bx, u) in enumerate(bends):
            e = euler(u, out[-1][6 + j][3:] if out else None)
            row.append([round(bx, 3), 0.0, 0.0] + [round(float(a), 3) for a in e])
        out.append(row)
    return out, float(anim["length"])


def main():
    import import_emotes as ie
    import move_preview as mp
    args = sys.argv[1:]
    n = int(args[args.index("--n") + 1]) if "--n" in args else 12
    ids = [a for i, a in enumerate(args) if not a.startswith("--") and (i == 0 or args[i - 1] != "--n")] or clips()
    (HERE / "work/pv").mkdir(parents=True, exist_ok=True)
    for clip in ids:
        fr, length = frames(clip, ie.euler_continuous)
        path = HERE / f"work/pv/bb_{clip}.png"
        mp.sheet(fr, n).save(path)
        sink, (depth, where, k) = mp.report(fr)
        pts = [mk.body_points(*mp.frame_boxes(row, False))[:, 1].max() for row in fr]
        print(f"{clip:14s} {length:5.2f}s {len(fr):4d} frames  lowest {min(pts):5.1f}..{max(pts):5.1f}  clip {depth:4.1f} {where} @{k / 20:.2f}s -> {path}")


if __name__ == "__main__":
    main()
