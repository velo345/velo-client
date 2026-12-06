"""Offline pictures of block wings: reads the finished .vmesh + texture (what the game gets), poses it the way
WingAnimator does (bones, lift, sweep) and draws it with a small software rasteriser - nearest-neighbour texels,
cut-out alpha, Minecraft-like entity shading, the glow layer on top - on a player-sized mannequin."""
import math
import struct
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

ATTACH_Y, ATTACH_Z, SHOULDER_X = 0.30, 0.17, 0.05


def load(path, scale=1.0):
    b = Path(path).read_bytes()
    o = 12
    halves = []
    for _ in range(struct.unpack_from(">i", b, 8)[0]):
        hx, hy, hz, span, vc = struct.unpack_from(">ffffi", b, o); o += 20
        v = np.frombuffer(b, ">f4", vc * 8, o).reshape(vc, 8).astype(float); o += vc * 32
        ic, = struct.unpack_from(">i", b, o); o += 4
        idx = np.frombuffer(b, ">i4", ic, o).reshape(-1, 3); o += ic * 4
        p = v[:, :3] - [hx, hy, hz]
        halves.append({"side": -1 if p[:, 0].sum() < 0 else 1, "hinge": np.array([hx, hy, hz]), "span": span,
                       "g": np.c_[p[:, 0], -p[:, 1], -p[:, 2]] * scale, "n": np.c_[v[:, 3], -v[:, 4], -v[:, 5]], "uv": v[:, 6:8], "tris": idx,
                       "w": np.minimum(1, np.abs(p[:, 0]) / span)})
    mode = -1
    if b[o:o + 4] == b"VBN1":
        mode, = struct.unpack_from(">i", b, o + 4); o += 8
        for h in halves:
            n, = struct.unpack_from(">i", b, o); o += 4
            bones = []
            for _ in range(n):
                parent, px, py, pz, axis, bend, amp, hz, phase, bob = struct.unpack_from(">ifffifffff", b, o); o += 40
                piv = np.array([px, py, pz]) - h["hinge"]
                bones.append({"parent": parent, "pivot": piv * [1, -1, -1] * scale, "axis": axis, "bend": bend, "amp": amp, "hz": hz, "phase": phase, "bob": bob * scale})
            vc = len(h["g"])
            h["bones"] = bones
            h["vbone"] = np.frombuffer(b, np.uint8, vc, o); o += vc
            h["glow"] = np.frombuffer(b, np.uint8, vc, o); o += vc
    return halves, mode


def bone_matrices(h, bend, writhe, seconds):
    """Per bone a 3x4 matrix in the half's hinge space (body axes) - the same maths as WingAnimator.bones()."""
    s = h["side"]
    out = []
    for b in h["bones"]:
        wave = math.sin((b["hz"] * seconds + b["phase"]) * 2 * math.pi)
        a = bend * b["bend"] + b["amp"] * (0.5 + writhe) * wave
        c, sn = math.cos(a), math.sin(a)
        if b["axis"] == 1:      # fold: like the sweep
            yaw = -s * a
            c, sn = math.cos(yaw), math.sin(yaw)
            r = np.array([[c, 0, sn], [0, 1, 0], [-sn, 0, c]])
        elif b["axis"] == 2:    # raise: like the lift
            l = -s * a
            c, sn = math.cos(l), math.sin(l)
            r = np.array([[c, -sn, 0], [sn, c, 0], [0, 0, 1]])
        else:                   # pitch: the trailing edge swings back
            r = np.array([[1, 0, 0], [0, c, -sn], [0, sn, c]])
        p = b["pivot"]
        t = p - r @ p
        t[1] -= b["bob"] * math.cos((b["hz"] * seconds + b["phase"]) * 2 * math.pi)
        m = np.c_[r, t]
        if b["parent"] >= 0:
            pm = out[b["parent"]]
            m = np.c_[pm[:, :3] @ m[:, :3], pm[:, :3] @ m[:, 3] + pm[:, 3]]
        out.append(m)
    return out


def pose(halves, sweep=0.45, lift=0.05, bend=0.0, writhe=0.45, seconds=0.0, legacy=False):
    """-> per half (positions, normals) in body space (x = wearer's left, y down, z back; blocks)."""
    out = []
    for h in halves:
        g, n, s = h["g"], h["n"], h["side"]
        if "bones" in h and not legacy:
            ms = bone_matrices(h, bend, writhe, seconds)
            g2, n2 = np.empty_like(g), np.empty_like(n)
            for i, m in enumerate(ms):
                sel = h["vbone"] == i
                g2[sel] = g[sel] @ m[:, :3].T + m[:, 3]
                n2[sel] = n[sel] @ m[:, :3].T
            g, n = g2, n2
            yaw = np.full(len(g), -s * sweep)
        else:
            band = np.round(h["w"] * 8) / 8
            yaw = -s * (sweep + bend * band * band)
        l = -s * lift
        cl, sl = math.cos(l), math.sin(l)
        x = g[:, 0] * cl - g[:, 1] * sl
        y = g[:, 0] * sl + g[:, 1] * cl
        z = g[:, 2]
        nx = n[:, 0] * cl - n[:, 1] * sl
        ny = n[:, 0] * sl + n[:, 1] * cl
        nz = n[:, 2]
        cy, sy = np.cos(yaw), np.sin(yaw)
        out.append((np.c_[x * cy + z * sy + s * SHOULDER_X, y + ATTACH_Y, -x * sy + z * cy + ATTACH_Z],
                    np.c_[nx * cy + nz * sy, ny, -nx * sy + nz * cy]))
    return out


def glow_alpha(mode, key, seconds):
    """How strong the glow layer is at a vertex (0..1) - the same as WingsFeatureRenderer.blockGlow()."""
    reach = (key - 1) / 254.0
    if mode == 1:
        return 0.72 + 0.28 * math.sin(seconds * 2.2 - reach * 2.0)
    if mode == 2:
        return 0.62 + 0.38 * math.sin(seconds * 11.0 + reach * 23.0) * math.sin(seconds * 6.3 + reach * 9.0)
    if mode == 3:
        d = (reach * 1.3 - seconds * 0.7) % 1.0
        return 0.45 + 0.55 * max(0.0, 1 - 3.0 * min(d, 1 - d))
    return 1.0


# ---- mannequin (body space, blocks): a quiet grey figure so the size reads
def _box(lo, hi, color):
    lo, hi = np.array(lo, float), np.array(hi, float)
    faces = []
    c = [np.array([hi[0] if i & 1 else lo[0], hi[1] if i & 2 else lo[1], hi[2] if i & 4 else lo[2]]) for i in range(8)]
    for quad, nrm in (((0, 1, 3, 2), (0, 0, -1)), ((4, 6, 7, 5), (0, 0, 1)), ((0, 2, 6, 4), (-1, 0, 0)), ((1, 5, 7, 3), (1, 0, 0)),
                      ((0, 4, 5, 1), (0, -1, 0)), ((2, 3, 7, 6), (0, 1, 0))):
        faces.append(([c[i] for i in quad], np.array(nrm, float), color))
    return faces


def mannequin():
    px = 1 / 16
    parts = []
    parts += _box((-4 * px, -8 * px, -4 * px), (4 * px, 0, 4 * px), (86, 92, 108))          # head
    parts += _box((-4 * px, 0, -2 * px), (4 * px, 12 * px, 2 * px), (58, 63, 77))           # body
    parts += _box((-8 * px, 0, -2 * px), (-4 * px, 12 * px, 2 * px), (70, 76, 92))          # arms
    parts += _box((4 * px, 0, -2 * px), (8 * px, 12 * px, 2 * px), (70, 76, 92))
    parts += _box((-4 * px, 12 * px, -2 * px), (0, 24 * px, 2 * px), (48, 52, 64))          # legs
    parts += _box((0, 12 * px, -2 * px), (4 * px, 24 * px, 2 * px), (44, 48, 60))
    return parts


L0 = np.array([0.2, -1.0, 0.7]); L0 /= np.linalg.norm(L0)     # body space: y down, z back (towards the camera behind)
L1 = np.array([-0.2, -1.0, -0.7]); L1 /= np.linalg.norm(L1)


def shade(n):
    return np.minimum(1.0, 0.42 + 0.6 * (np.maximum(0, n @ L0) + np.maximum(0, n @ L1)))


def draw(halves, mode, texture, size=(520, 560), yaw=0.0, pitch=8.0, zoom=190, centre=(0.0, 0.55), seconds=0.0, ss=2,
         background=(17, 18, 24), figure=True, glow_boost=True, **pose_args):
    """One picture: camera behind the wearer, turned yaw degrees around them, looking down by pitch."""
    W, H = size[0] * ss, size[1] * ss
    tex = texture.astype(float)
    th, tw = tex.shape[:2]
    half_h = th // 2
    color = np.zeros((H, W, 3))
    color[:] = background
    alpha = np.zeros((H, W))
    zbuf = np.full((H, W), -1e9)
    glow = np.zeros((H, W, 3))
    ya, pa = math.radians(yaw), math.radians(pitch)

    def project(p):
        x = p[:, 0] * math.cos(ya) + p[:, 2] * math.sin(ya)
        z = -p[:, 0] * math.sin(ya) + p[:, 2] * math.cos(ya)
        y = p[:, 1] * math.cos(pa) + z * math.sin(pa)
        d = -p[:, 1] * math.sin(pa) + z * math.cos(pa)
        # the camera stands behind: the wearer's left (+x) is on the left of the picture
        return np.c_[W / 2 - (x - centre[0]) * zoom * ss, H / 2 + (y - centre[1]) * zoom * ss, d]

    def tri(P, shade_rgb=None, uv=None, lightv=1.0, galpha=None):
        x0, x1 = int(max(0, math.floor(P[:, 0].min()))), int(min(W - 1, math.ceil(P[:, 0].max())))
        y0, y1 = int(max(0, math.floor(P[:, 1].min()))), int(min(H - 1, math.ceil(P[:, 1].max())))
        if x1 < x0 or y1 < y0:
            return
        X, Y = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        d = (P[1, 1] - P[2, 1]) * (P[0, 0] - P[2, 0]) + (P[2, 0] - P[1, 0]) * (P[0, 1] - P[2, 1])
        if abs(d) < 1e-9:
            return
        a = ((P[1, 1] - P[2, 1]) * (X - P[2, 0]) + (P[2, 0] - P[1, 0]) * (Y - P[2, 1])) / d
        b = ((P[2, 1] - P[0, 1]) * (X - P[2, 0]) + (P[0, 0] - P[2, 0]) * (Y - P[2, 1])) / d
        c = 1 - a - b
        inside = (a >= -1e-6) & (b >= -1e-6) & (c >= -1e-6)
        z = a * P[0, 2] + b * P[1, 2] + c * P[2, 2]
        zs = zbuf[y0:y1 + 1, x0:x1 + 1]
        cs = color[y0:y1 + 1, x0:x1 + 1]
        if uv is None:
            ok = inside & (z > zs)
            cs[ok] = np.array(shade_rgb) * lightv
            zs[ok] = z[ok]
            alpha[y0:y1 + 1, x0:x1 + 1][ok] = 1
            return
        u = a * uv[0, 0] + b * uv[1, 0] + c * uv[2, 0]
        v = a * uv[0, 1] + b * uv[1, 1] + c * uv[2, 1]
        tx = np.clip((u * tw).astype(int), 0, tw - 1)
        ty = np.clip((v * th).astype(int), 0, th - 1)
        t = tex[ty, tx]
        ok = inside & (z > zs) & (t[:, :, 3] > 25)
        rgbv = t[:, :, :3] * lightv
        if galpha is not None:
            e = tex[np.clip(ty + half_h, 0, th - 1), tx]
            ga = (a * galpha[0] + b * galpha[1] + c * galpha[2]) * e[:, :, 3] / 255.0
            rgbv = rgbv * (1 - ga[:, :, None]) + e[:, :, :3] * ga[:, :, None]
            gs = glow[y0:y1 + 1, x0:x1 + 1]
            gs[ok] = (e[:, :, :3] * ga[:, :, None])[ok]
        elif glow_boost:
            glow[y0:y1 + 1, x0:x1 + 1][ok] = 0
        cs[ok] = rgbv[ok]
        zs[ok] = z[ok]
        alpha[y0:y1 + 1, x0:x1 + 1][ok] = 1

    if figure:
        for pts, nrm, col in mannequin():
            P = project(np.array(pts))
            lv = float(shade(nrm[None, :])[0])
            tri(P[[0, 1, 2]], col, None, lv)
            tri(P[[0, 2, 3]], col, None, lv)
    posed = pose(halves, seconds=seconds, **pose_args)
    for h, (g, n) in zip(halves, posed):
        P = project(g)
        lv = shade(n)
        for t3 in h["tris"]:
            ga = None
            if mode >= 0 and "glow" in h and h["glow"][t3[0]] > 0:
                ga = [glow_alpha(mode, int(h["glow"][i]), seconds) for i in t3]
            tri(P[t3], None, h["uv"][t3], float(lv[t3[0]]), ga)
    img = Image.fromarray(np.clip(color, 0, 255).astype(np.uint8), "RGB")
    if glow_boost and glow.any():
        gl = Image.fromarray(np.clip(glow, 0, 255).astype(np.uint8), "RGB")
        bloom = np.array(gl.filter(ImageFilter.GaussianBlur(5 * ss)), float) * 0.9 + np.array(gl.filter(ImageFilter.GaussianBlur(14 * ss)), float) * 0.7
        img = Image.fromarray(np.clip(np.array(img, float) + bloom, 0, 255).astype(np.uint8), "RGB")
    a = Image.fromarray((alpha * 255).astype(np.uint8), "L")
    if ss > 1:
        img = img.resize(size, Image.BOX)
        a = a.resize(size, Image.BOX)
    return img, a
