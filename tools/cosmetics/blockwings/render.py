"""Offline pictures of block wings: reads the finished .vmesh + texture (what the game gets), poses it the way
WingAnimator does (bones, lift, sweep) and draws it with a small software rasteriser - nearest-neighbour texels,
cut-out alpha, Minecraft-like entity shading, the glow layer on top - on the player model with a real skin."""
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
            yaw = -s * (sweep + bend * h["w"] * h["w"])      # smooth per vertex, as WingAnimator.deform (nine rounded bands tore the surface)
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


# ---- the player (body space, blocks): the real model with a skin, both layers, slim or classic arms
def player(slim):
    """-> [(4 corners, normal, 4 uv corners (texels), overlay?)] for a 64x64 skin."""
    aw = 3 if slim else 4
    parts = [(-4, -8, -4, 8, 8, 8, 0, 0, 32, 0, 0.5), (-4, 0, -2, 8, 12, 4, 16, 16, 16, 32, 0.25),
             (-4 - aw, 0, -2, aw, 12, 4, 40, 16, 40, 32, 0.25), (4, 0, -2, aw, 12, 4, 32, 48, 48, 48, 0.25),
             (-4, 12, -2, 4, 12, 4, 0, 16, 0, 32, 0.25), (0, 12, -2, 4, 12, 4, 16, 48, 0, 48, 0.25)]
    quads = []
    for x0, y0, z0, w, h, d, bu, bv, ou, ov, inf in parts:
        for u0, v0, e, over in ((bu, bv, 0.0, False), (ou, ov, inf, True)):
            a, b, c = x0 - e, y0 - e, z0 - e
            A, B, C = x0 + w + e, y0 + h + e, z0 + d + e
            faces = [
                ([(A, b, C), (a, b, C), (a, B, C), (A, B, C)], (0, 0, 1), (u0 + 2 * d + w, v0 + d, w, h)),      # back
                ([(a, b, c), (A, b, c), (A, B, c), (a, B, c)], (0, 0, -1), (u0 + d, v0 + d, w, h)),             # front
                ([(a, b, C), (a, b, c), (a, B, c), (a, B, C)], (-1, 0, 0), (u0, v0 + d, d, h)),                 # the wearer's right
                ([(A, b, c), (A, b, C), (A, B, C), (A, B, c)], (1, 0, 0), (u0 + d + w, v0 + d, d, h)),          # left
                ([(a, b, C), (A, b, C), (A, b, c), (a, b, c)], (0, -1, 0), (u0 + d, v0, w, d)),                 # top
                ([(a, B, C), (A, B, C), (A, B, c), (a, B, c)], (0, 1, 0), (u0 + d + w, v0, w, d)),              # bottom
            ]
            for pts, nrm, (u, v, uw, vh) in faces:
                quads.append((np.array(pts, float) / 16.0, np.array(nrm, float), np.array([(u, v), (u + uw, v), (u + uw, v + vh), (u, v + vh)], float), over))
    return quads


L0 = np.array([0.2, -1.0, 0.7]); L0 /= np.linalg.norm(L0)     # body space: y down, z back (towards the camera behind)
L1 = np.array([-0.2, -1.0, -0.7]); L1 /= np.linalg.norm(L1)


def shade(n):
    return np.minimum(1.0, 0.42 + 0.6 * (np.maximum(0, n @ L0) + np.maximum(0, n @ L1)))


def draw(halves, mode, texture, size=(520, 560), yaw=0.0, pitch=8.0, zoom=190, centre=(0.0, 0.55), seconds=0.0, ss=2,
         background=(17, 18, 24), figure=True, glow_boost=True, skin=None, slim=False, **pose_args):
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

    def tri(P, shade_rgb=None, uv=None, lightv=1.0, galpha=None, T=None):
        tex_, th_, tw_ = (tex, th, tw) if T is None else (T, T.shape[0], T.shape[1])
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
        tx = np.clip((u * tw_).astype(int), 0, tw_ - 1)
        ty = np.clip((v * th_).astype(int), 0, th_ - 1)
        t = tex_[ty, tx]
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

    if figure and skin is not None:
        base = skin.astype(float).copy()
        base[:, :, 3] = 255
        over = skin.astype(float)
        for pts, nrm, uv, is_over in player(slim):
            P = project(pts)
            lv = float(shade(nrm[None, :])[0])
            uvn = uv / 64.0
            T = over if is_over else base
            tri(P[[0, 1, 2]], None, uvn[[0, 1, 2]], lv, None, T)
            tri(P[[0, 2, 3]], None, uvn[[0, 2, 3]], lv, None, T)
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
