"""Offline pictures and the fit check for block bodywear: reads the finished .vprop + texture (what the game
gets) and draws it on a player wearing a real skin with a small software rasteriser - nearest-neighbour texels,
flat light - bare or in full armor (the vanilla armor boxes: 1 px around head, body and arms).

Space: the game's model space in skin pixels around the neck - x = the wearer's left, y down, z back."""
import math
import struct
from pathlib import Path

import numpy as np
from PIL import Image

# ---- the wearer's boxes (lo, hi)
HEAD = ((-4, -8, -4), (4, 0, 4))
HAT_LAYER = ((-4.5, -8.5, -4.5), (4.5, 0.5, 4.5))
BODY = ((-4, 0, -2), (4, 12, 2))
JACKET = ((-4.25, -0.25, -2.25), (4.25, 12.25, 2.25))
ARMS = (((-8, 0, -2), (-4, 12, 2)), ((4, 0, -2), (8, 12, 2)))
LEGS = (((-4, 12, -2), (0, 24, 2)), ((0, 12, -2), (4, 24, 2)))
HELMET = ((-5, -9, -5), (5, 1, 5))
CHEST = ((-5, -1, -3), (5, 13, 3))
ARM_ARMOR = (((-9, -1, -3), (-3, 8, 3)), ((3, -1, -3), (9, 8, 3)))
HELMET_GAP = 0.15


def load(path):
    b = Path(path).read_bytes()
    n, = struct.unpack_from(">i", b, 8)
    v = np.frombuffer(b, ">f4", n * 8, 12).reshape(n, 8).astype(float)
    c, = struct.unpack_from(">i", b, 12 + n * 32)
    return v, np.frombuffer(b, ">i4", c, 16 + n * 32).reshape(-1, 3)


def helmet_fit(verts, slot):
    """What HelmetFit does to head items over an armor helmet: hats stretched onto it, ears lifted onto its top."""
    v = verts.copy()
    hx, top, bottom = 5 + HELMET_GAP, -9 - HELMET_GAP, 1.0
    if slot == "ears":
        v[:, 1] += top + 8
    else:
        v[:, 0] *= hx / 4
        v[:, 2] *= hx / 4
        v[:, 1] = bottom + v[:, 1] * (bottom - top) / 8
    return v


def _quads(lo, hi):
    """A box's faces: (name, 4 corners top-left / top-right / bottom-right / bottom-left as seen from outside, normal)."""
    (x0, y0, z0), (x1, y1, z1) = lo, hi
    return [("front", [(x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0)], (0, 0, -1)),
            ("back", [(x1, y0, z1), (x0, y0, z1), (x0, y1, z1), (x1, y1, z1)], (0, 0, 1)),
            ("right", [(x0, y0, z1), (x0, y0, z0), (x0, y1, z0), (x0, y1, z1)], (-1, 0, 0)),
            ("left", [(x1, y0, z0), (x1, y0, z1), (x1, y1, z1), (x1, y1, z0)], (1, 0, 0)),
            ("top", [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)], (0, -1, 0)),
            ("bottom", [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)], (0, 1, 0))]


class Mesh:
    """Triangles with one texture (RGBA; see-through texels are cut out)."""

    def __init__(self, texture):
        self.tex = np.asarray(texture, float)
        self.v, self.t = [], []

    def quad(self, pts, normal, uv):
        base = len(self.v)
        for p, (u, v) in zip(pts, uv):
            self.v.append((*p, *normal, u, v))
        self.t += [(base, base + 1, base + 2), (base, base + 2, base + 3)]

    def box(self, lo, hi, rects):
        """rects: face name -> (u0, v0, u1, v1) in 0..1, or one rect for all."""
        for name, pts, n in _quads(lo, hi):
            r = rects.get(name) if isinstance(rects, dict) else rects
            if r is not None:
                u0, v0, u1, v1 = r
                self.quad(pts, n, [(u0, v0), (u1, v0), (u1, v1), (u0, v1)])

    def arrays(self):
        return np.array(self.v, float).reshape(-1, 8), np.array(self.t, int).reshape(-1, 3), self.tex


def skin_part(mesh, lo, w, h, d, u, v, grow=0.0):
    """One part of the player in the standard 64 x 64 skin layout (u, v = the part's top-left texel)."""
    hi = (lo[0] + w, lo[1] + h, lo[2] + d)
    r = lambda a, b, c, e: (a / 64, b / 64, (a + c) / 64, (b + e) / 64)
    mesh.box(tuple(c - grow for c in lo), tuple(c + grow for c in hi),
             {"top": r(u + d, v, w, d), "bottom": r(u + d + w, v, w, d), "right": r(u, v + d, d, h), "front": r(u + d, v + d, w, h),
              "left": r(u + d + w, v + d, d, h), "back": r(u + d + w + d, v + d, w, h)})


def player(skin, slim=True, armor=False, boots=True):
    """The wearer as meshes: the skin with its outer layer, and (armor) the vanilla armor boxes in diamond colours."""
    m = Mesh(skin)
    a = 3 if slim else 4
    for (lo, w, h, d, u, v), (ou, ov), grow in (
            (((-4, -8, -4), 8, 8, 8, 0, 0), (32, 0), 0.5), (((-4, 0, -2), 8, 12, 4, 16, 16), (16, 32), 0.25),
            (((-4 - a, 0, -2), a, 12, 4, 40, 16), (40, 32), 0.25), (((4, 0, -2), a, 12, 4, 32, 48), (48, 48), 0.25),
            (((-3.9, 12, -2), 4, 12, 4, 0, 16), (0, 32), 0.25), (((-0.1, 12, -2), 4, 12, 4, 16, 48), (0, 48), 0.25)):
        skin_part(m, lo, w, h, d, u, v)
        skin_part(m, lo, w, h, d, ou, ov, grow)
    out = [m.arrays()]
    if armor:
        pal = np.array([[(108, 226, 214, 255), (74, 190, 186, 255), (48, 150, 156, 255), (30, 34, 44, 255)]], float)
        am = Mesh(pal)
        c = lambda i: ((i + 0.5) / 4, 0.5, (i + 0.5) / 4, 0.5)
        am.box(*HELMET, c(0))
        am.box((-3, -5.2, -5.06), (3, -2.4, -4.9), c(3))
        am.box(*CHEST, c(1))
        am.box(*ARM_ARMOR[0], c(0))
        am.box(*ARM_ARMOR[1], c(0))
        am.box((-4.5, 11.5, -2.5), (4.5, 21, 2.5), c(2))
        if boots:
            am.box((-5, 19.5, -3), (5, 24.2, 3), c(1))
        out.append(am.arrays())
    return out


def stand(bone):
    """A plain grey head or torso for the Store picture."""
    m = Mesh(np.array([[(96, 100, 114, 255), (80, 84, 98, 255), (110, 114, 128, 255)]], float))
    c = lambda i: ((i + 0.5) / 3, 0.5, (i + 0.5) / 3, 0.5)
    if bone == "head":
        m.box(*HEAD, c(0))
        m.box((-4, 0, -2), (4, 3, 2), c(1))
    elif bone in BONE_AT:
        m.box((-3.9, 14, -2), (0.1, 24, 2), c(0))
        m.box((-0.1, 14, -2), (3.9, 24, 2), c(1))
    else:
        m.box(*BODY, c(0))
        m.box(*HEAD, c(2))
        m.box(*ARMS[0], c(1))
        m.box(*ARMS[1], c(1))
    return [m.arrays()]


def draw(meshes, size=(360, 360), yaw=0.0, pitch=8.0, zoom=11.0, centre=(0.0, 4.0, 0.0), ss=3, background=(24, 24, 30)):
    """One picture of meshes [(vertices, triangles, texture)]. yaw 0 = from the front, 180 = from behind; pitch = how
    far the camera looks down; zoom = picture pixels per skin pixel. Flat light from the upper left, like the owner's
    own previews. -> (RGB image, coverage)."""
    W, H = size[0] * ss, size[1] * ss
    color = np.zeros((H, W, 3)); color[:] = background
    alpha = np.zeros((H, W))
    zbuf = np.full((H, W), 1e9)
    ya, pa = math.radians(yaw), math.radians(pitch)
    cx, cy, cz = centre
    light = np.array([-0.5 * math.cos(ya) + 0.45 * math.sin(ya), -1.0, -0.5 * math.sin(ya) - 0.45 * math.cos(ya)])
    light /= np.linalg.norm(light)

    def project(p):
        x0, y0, z0 = p[:, 0] - cx, p[:, 1] - cy, p[:, 2] - cz
        x = x0 * math.cos(ya) + z0 * math.sin(ya)
        z = -x0 * math.sin(ya) + z0 * math.cos(ya)
        return np.c_[W / 2 + x * zoom * ss, H / 2 + (y0 * math.cos(pa) - z * math.sin(pa)) * zoom * ss, z * math.cos(pa) + y0 * math.sin(pa)]

    for verts, tris, tex in meshes:
        th, tw = tex.shape[:2]
        P = project(verts[:, :3])
        nrm = verts[:, 3:6] / np.maximum(1e-9, np.linalg.norm(verts[:, 3:6], axis=1))[:, None]
        lv = 0.6 + 0.4 * np.maximum(0, nrm @ light)
        for t in tris:
            p = P[t]
            x0, x1 = int(max(0, math.floor(p[:, 0].min()))), int(min(W - 1, math.ceil(p[:, 0].max())))
            y0, y1 = int(max(0, math.floor(p[:, 1].min()))), int(min(H - 1, math.ceil(p[:, 1].max())))
            if x1 < x0 or y1 < y0:
                continue
            d = (p[1, 1] - p[2, 1]) * (p[0, 0] - p[2, 0]) + (p[2, 0] - p[1, 0]) * (p[0, 1] - p[2, 1])
            if abs(d) < 1e-9:
                continue
            X, Y = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            a = ((p[1, 1] - p[2, 1]) * (X - p[2, 0]) + (p[2, 0] - p[1, 0]) * (Y - p[2, 1])) / d
            b = ((p[2, 1] - p[0, 1]) * (X - p[2, 0]) + (p[0, 0] - p[2, 0]) * (Y - p[2, 1])) / d
            c = 1 - a - b
            z = a * p[0, 2] + b * p[1, 2] + c * p[2, 2]
            uv = verts[t, 6:8]
            u = a * uv[0, 0] + b * uv[1, 0] + c * uv[2, 0]
            v = a * uv[0, 1] + b * uv[1, 1] + c * uv[2, 1]
            texel = tex[np.clip((v * th).astype(int), 0, th - 1), np.clip((u * tw).astype(int), 0, tw - 1)]
            zs = zbuf[y0:y1 + 1, x0:x1 + 1]
            ok = (a >= -1e-6) & (b >= -1e-6) & (c >= -1e-6) & (z < zs) & (texel[:, :, 3] > 127)
            color[y0:y1 + 1, x0:x1 + 1][ok] = texel[:, :, :3][ok] * float(lv[t[0]])
            alpha[y0:y1 + 1, x0:x1 + 1][ok] = 1
            zs[ok] = z[ok]
    img = Image.fromarray(np.clip(color, 0, 255).astype(np.uint8), "RGB").resize(size, Image.BOX)
    return img, Image.fromarray((alpha * 255).astype(np.uint8), "L").resize(size, Image.BOX)


# where a bone's own space starts in the wearer's (the legs' pivots; head and body start at the neck)
BONE_AT = {"rightLeg": (-1.9, 12.0, 0.0), "leftLeg": (1.9, 12.0, 0.0)}


def placed(verts, bone):
    v = verts.copy()
    v[:, :3] += BONE_AT.get(bone, (0.0, 0.0, 0.0))
    return v


def item(folder, id, fitted_slot=None, bone=None, left=False):
    """The finished item as a mesh in the wearer's space (fitted_slot: as it sits over a helmet; left: the mirrored
    file of a pair of shoes)."""
    verts, tris = load(Path(folder) / (f"{id}_l.vprop" if left else f"{id}.vprop"))
    if fitted_slot:
        verts = helmet_fit(verts, fitted_slot)
    tex = np.array(Image.open(Path(folder) / f"{id}.png").convert("RGBA"), float)
    return placed(verts, bone), tris, tex


def worn(folder, id, meta, fitted=False):
    """Everything the game draws for the item: one mesh, or the right and the left shoe."""
    out = [item(folder, id, meta["slot"] if fitted and meta["slot"] in ("head", "ears") else None, meta["bone"])]
    if meta.get("mirror"):
        out.append(item(folder, id, None, meta["mirror"], left=True))
    return out


# ---- fit check
def samples(verts, tris, n=6):
    """Points spread over every triangle (never on its edges)."""
    w = [((i + 0.5) / n, (j + 0.5) / n) for i in range(n) for j in range(n - i)]
    w = np.array([(a, b, 1 - a - b) for a, b in w if 1 - a - b > 0.02])
    p = verts[tris][:, :, :3]
    return np.einsum("sk,tkc->tsc", w, p).reshape(-1, 3)


def inside(p, box, grow=0.0):
    lo, hi = np.array(box[0], float) - grow, np.array(box[1], float) + grow
    return ((p > lo + 1e-4) & (p < hi - 1e-4)).all(axis=1)


def coplanar(verts, tris, box, tol=0.03):
    """Triangles lying flat on one of the box's faces (they would flicker against it)."""
    lo, hi = np.array(box[0], float), np.array(box[1], float)
    p = verts[tris][:, :, :3]
    hits = 0
    for axis in range(3):
        for plane in (lo[axis], hi[axis]):
            flat = (np.abs(p[:, :, axis] - plane) < tol).all(axis=1)
            others = [k for k in range(3) if k != axis]
            centre = p.mean(axis=1)
            over = np.ones(len(p), bool)
            for k in others:
                over &= (centre[:, k] > lo[k]) & (centre[:, k] < hi[k])
            hits += int((flat & over).sum())
    return hits


def rotate_head(box_pts, yaw, pitch):
    ya, pa = math.radians(yaw), math.radians(pitch)
    ry = np.array([[math.cos(ya), 0, math.sin(ya)], [0, 1, 0], [-math.sin(ya), 0, math.cos(ya)]])
    rx = np.array([[1, 0, 0], [0, math.cos(pa), -math.sin(pa)], [0, math.sin(pa), math.cos(pa)]])
    return box_pts @ (ry @ rx).T


def fit(verts, tris, slot, bone):
    """-> dict of findings (percent of the item's surface); 'bad' lists what must be fixed.

    Head items: nothing may lie flat on the head / the hat layer / a helmet (flicker), and looking left and right
    nothing may reach into the shoulders, bare or armored (looking far up or down is reported only: the bare head
    itself dips into the shoulders there). Over a helmet the game stretches hats onto it - what ends up inside the
    helmet is simply hidden, a hat that is mostly hidden is wrong.
    Masks stay where they are under a helmet: their face must still show in front of it, the bare head must turn
    freely and nod straight up and down without the mask reaching the body (what its chin does to shoulder armor
    when turned is reported only - a helmet's own box sits in it too).
    Shoes (right leg's space): around the foot they cover the pants layer, they stay off the other shoe and the ground.
    Back items: nothing inside the body or the arms, nothing visible that a chestplate or arm armor would cut
    through, and the head - bare or in a helmet - must turn freely; what the head sweeps when looking far up or
    down is reported only."""
    out, bad = {}, []
    p = samples(verts, tris)
    lo, hi = verts[:, :3].min(0), verts[:, :3].max(0)
    out["size"] = [round(float(v), 1) for v in (hi - lo)]
    pc = lambda m: round(float(m.mean()) * 100, 1)
    if slot == "feet":
        # bone space of the right leg: the leg is x -2..2 (its inside at +2), y 0..12, z -2..2; the other leg starts at x = 1.8
        leg, pants, leggings = ((-2, 0, -2), (2, 12, 2)), ((-2.25, -0.25, -2.25), (2.25, 12.25, 2.25)), ((-2.5, -0.5, -2.5), (2.5, 9.0, 2.5))
        out["in_leg"] = pc(inside(p, leg))
        out["past_the_other_leg"] = round(float(hi[0] - 1.9), 2)
        out["under_the_ground"] = round(float(hi[1] - 12), 2)
        out["flicker"] = coplanar(verts, tris, leg) + coplanar(verts, tris, pants) + coplanar(verts, tris, leggings)
        # what sticks out of the pants layer must cover it: the shoe's outline around the foot
        foot = verts[verts[:, 1] > 11.0]
        out["covers_pants"] = bool(foot[:, 0].min() <= -2.3 and foot[:, 2].min() <= -2.3 and foot[:, 2].max() >= 2.3)
        if not out["covers_pants"]:
            bad.append("the pants layer shows through")
        if out["past_the_other_leg"] > 0.45:
            bad.append("reaches into the other shoe")
        if out["under_the_ground"] > 0.6:
            bad.append("too far under the ground")
    elif slot == "mask":
        # masks stay where they are under a helmet (HelmetFit moves hats and ears only): the face must still read
        out["hidden_in_head"] = pc(inside(p, HEAD))
        front = p[p[:, 2] < -4.0]
        out["in_front_of_helmet"] = pc(~inside(front, HELMET)) if len(front) else 0.0
        out["hidden_in_helmet"] = pc(inside(p, HELMET))
        out["flicker"] = coplanar(verts, tris, HEAD) + coplanar(verts, tris, HAT_LAYER) + coplanar(verts, tris, HELMET)
        # what a helmet's own box does to the shoulders is the game's business: only what reaches beyond it counts
        beyond = p[~inside(p, HELMET)]
        turn = armored = nod = 0.0
        share = lambda q, boxes: float(np.any([inside(q, b) for b in boxes], axis=0).sum()) * 100 / len(p)
        for yaw in (0, 30, 60, 90):
            q = rotate_head(beyond, yaw, 0)
            turn = max(turn, share(q, (BODY, *ARMS)))
            armored = max(armored, share(q, (CHEST, *ARM_ARMOR)))
        for pitch in (-60, -35, 35, 60):     # straight up and down only: turned and nodding the bare head is in the shoulder itself
            nod = max(nod, share(rotate_head(beyond, 0, pitch), (BODY, *ARMS)))
        out["in_shoulders_turning"], out["in_shoulder_armor_turning"], out["in_body_nodding"] = round(turn, 1), round(armored, 1), round(nod, 1)
        if out["in_front_of_helmet"] < 35:
            bad.append("a helmet hides the face of it")
        if turn > 0.3:
            bad.append("reaches into the shoulders")
        if nod > 0.3:
            bad.append("dips into the body when nodding")
    elif bone == "head":
        out["hidden_in_head"] = pc(inside(p, HEAD))
        fitted = helmet_fit(verts, slot)
        ph = samples(fitted, tris)
        out["hidden_in_helmet"] = pc(inside(ph, HELMET))
        out["flicker"] = coplanar(verts, tris, HEAD) + coplanar(verts, tris, HAT_LAYER) + coplanar(fitted, tris, HELMET)
        turn, nod = 0.0, 0.0
        for q0 in (p, ph):
            for yaw in (0, 30, 60, 90):
                for pitch in (-35, 0, 35):
                    q = rotate_head(q0, yaw, pitch)
                    hit = float((inside(q, CHEST) | inside(q, ARM_ARMOR[0]) | inside(q, ARM_ARMOR[1])).mean()) * 100
                    if pitch == 0:
                        turn = max(turn, hit)
                    else:
                        nod = max(nod, hit)
        out["in_shoulders_turning"], out["in_shoulders_nodding"] = round(turn, 1), round(nod, 1)
        if out["hidden_in_helmet"] > 20:
            bad.append("mostly inside a helmet")
        if turn > 0.3:
            bad.append("reaches into the shoulders")
    else:
        out["in_body"] = pc(inside(p, BODY) | inside(p, ARMS[0]) | inside(p, ARMS[1]))
        under = inside(p, CHEST)
        out["under_chestplate"] = pc(under)
        out["in_arm_armor"] = pc((inside(p, ARM_ARMOR[0]) | inside(p, ARM_ARMOR[1])) & ~under)
        out["flicker"] = coplanar(verts, tris, BODY) + coplanar(verts, tris, JACKET) + coplanar(verts, tris, CHEST)
        turn_bare = turn_helmet = nod = 0.0
        for yaw in (-90, -60, -30, 0, 30, 60, 90):
            for pitch in (-40, 0, 40):
                q = rotate_head(p, -yaw, -pitch)
                if pitch == 0:
                    turn_bare = max(turn_bare, float(inside(q, HEAD).mean()) * 100)
                    turn_helmet = max(turn_helmet, float(inside(q, HELMET).mean()) * 100)
                else:
                    nod = max(nod, float(inside(q, HELMET).mean()) * 100)
        out["in_head_turning"], out["in_helmet_turning"], out["in_helmet_nodding"] = round(turn_bare, 1), round(turn_helmet, 1), round(nod, 1)
        out["below_waist"] = round(float(hi[1] - 12), 1)
        if out["in_body"] > 0.3:
            bad.append("inside the body")
        if turn_bare > 0.3:
            bad.append("touches the head")
        if turn_helmet > 0.3:
            bad.append("touches a helmet")
        if out["in_arm_armor"] > 0.3:
            bad.append("inside the arm armor")
    if out["flicker"]:
        bad.append("faces flat on the wearer (flicker)")
    out["bad"] = bad
    return out
