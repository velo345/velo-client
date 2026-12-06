#!/usr/bin/env python3
"""Renders every picture of a pet the Store and the Locker show, from its real model (server/cosmetics-seed/assets/pets/
<id>.json.gz): the node tree is posed from the idle clip exactly like the game's PetRenderer, lit in a small studio and
rendered on the GPU (headless EGL), supersampled, with the emissive parts blooming. Pixel-art pets (the block pets of
tools/cosmetics/blockpets, "pixel": true) are sampled texel-exact - no filtering, so every texel keeps hard edges.

    PYTHONPATH=$HOME/.cache/velo-cape3d-deps python3 tools/cosmetics/render_pet_previews.py [pet ids...] [--out DIR]

Every picture frames the pet the same way: tight, standing on the same floor line, the same three-quarter view. Per pet:
    DIR/<id>_preview.jpg     1024 x 1024 still (Store tiles and item page, website)             DIR = server/cosmetics-seed/pets
    DIR/<id>_sheet.jpg       8 x 6 frames of 176 px: the idle loop while the pet turns once (Store tiles on hover, old clients)
    DIR/<id>_sheet_hd.jpg    the same turntable at 352 px a frame, for the big views (item page, Locker stage)
    assets/textures/pets/thumb/<id>.png   512 x 512, the Locker tile in game
    launcher/.../pets/<id>.jpg            800 x 800, the Locker picture bundled with the launcher
"""
import argparse
import gzip
import json
import math
import sys
from pathlib import Path

import moderngl
import numpy as np
from PIL import Image
from scipy import ndimage

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "server/cosmetics-seed/assets"  # pets are remote assets (tools/assets/remote_assets.py)
LAUNCHER = ROOT / "launcher/src/main/resources/net/veloclient/launcher/pets"  # the launcher's bundled Locker pictures
SS = 3
FRAMES = 48
PREVIEW, FRAME, FRAME_HD, THUMB, LOCKER = 1024, 176, 352, 512, 800

VERT = """
#version 330
uniform mat4 mvp;
in vec3 in_pos; in vec2 in_uv; in vec3 in_n;
out vec3 v_pos; out vec2 v_uv; out vec3 v_n;
void main() { v_pos = in_pos; v_uv = in_uv; v_n = in_n; gl_Position = mvp * vec4(in_pos, 1.0); }
"""

FRAG = """
#version 330
uniform sampler2D diffuse;
uniform sampler2D glow;
uniform vec3 eye;
uniform vec3 accent;
uniform float hasDiffuse;
uniform float hasGlow;
uniform float glowStrength;
uniform vec3 glowTint;
uniform float opacity;
uniform vec3 baseColor;
uniform float pixelArt;
in vec3 v_pos; in vec2 v_uv; in vec3 v_n;
layout(location = 0) out vec4 beauty;
layout(location = 1) out vec4 emissive;
vec3 lin(vec3 c) { return pow(c, vec3(2.2)); }
void main() {
	vec3 n = normalize(v_n);
	vec3 v = normalize(eye - v_pos);
	if (dot(n, v) < 0.0) n = -n;
	vec4 d = hasDiffuse > 0.5 ? texture(diffuse, v_uv) : vec4(baseColor, 1.0);
	if (d.a < (pixelArt > 0.5 ? 0.5 : 0.04)) discard;
	vec3 albedo = lin(d.rgb);
	vec3 key = normalize(vec3(-0.55, 0.8, 0.55));
	vec3 fill = normalize(vec3(0.8, 0.25, 0.35));
	vec3 rim = normalize(vec3(0.1, 0.35, -0.9));
	float hemi = 0.5 + 0.5 * n.y;
	vec3 amb = mix(vec3(0.07, 0.06, 0.08), vec3(0.2, 0.22, 0.3), hemi);
	vec3 light = amb
		+ vec3(1.15, 1.02, 0.9) * max(dot(n, key), 0.0)
		+ vec3(0.28, 0.34, 0.5) * max(dot(n, fill), 0.0)
		+ vec3(0.9, 0.9, 1.0) * 0.55 * pow(max(dot(n, rim), 0.0), 1.5);
	// more light from all round than the old moody studio: the pet's own colours read at every size
	light += mix(vec3(0.10, 0.10, 0.12), vec3(0.16, 0.17, 0.20), hemi);
	if (pixelArt > 0.5) {
		// block pets carry their shading in the texture: light them like the game does (flat per face, soft contrast)
		light = vec3(0.50) + vec3(0.62, 0.60, 0.56) * max(dot(n, key), 0.0) + vec3(0.16, 0.18, 0.24) * max(dot(n, fill), 0.0)
			+ vec3(0.20) * max(n.y, 0.0) + vec3(0.5, 0.5, 0.6) * 0.3 * pow(max(dot(n, rim), 0.0), 1.5);
	}
	vec3 col = albedo * light;
	vec3 h = normalize(key + v);
	col += vec3(0.5) * pow(max(dot(n, h), 0.0), 40.0) * 0.18 * (1.0 - pixelArt);
	col += accent * pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.22 * (1.0 - pixelArt);
	vec3 e = vec3(0.0);
	if (hasGlow > 0.5) {
		vec4 g = texture(glow, v_uv);
		e = lin(g.rgb) * g.a * glowStrength * glowTint;
	}
	col += e;
	beauty = vec4(col, opacity * d.a);
	emissive = vec4(e, 1.0);
}
"""

FLOOR_VERT = """
#version 330
uniform mat4 mvp;
in vec3 in_pos;
out vec3 v_pos;
void main() { v_pos = in_pos; gl_Position = mvp * vec4(in_pos, 1.0); }
"""
FLOOR_FRAG = """
#version 330
uniform vec2 centre;
uniform float radius;
uniform vec3 accent;
uniform float mode;   // 0 shadow, 1 glow
in vec3 v_pos;
layout(location = 0) out vec4 beauty;
layout(location = 1) out vec4 emissive;
void main() {
	float r = length((v_pos.xz - centre) / radius);
	if (mode < 0.5) {
		float a = 0.62 * exp(-r * r * 3.2);
		beauty = vec4(0.0, 0.0, 0.0, a);
	} else {
		float a = 0.55 * exp(-r * r * 1.1) * (1.0 - smoothstep(0.7, 1.0, r));
		beauty = vec4(accent * 0.5 * a, 1.0) * vec4(1.0, 1.0, 1.0, 0.0);
		beauty.a = 0.0;
		beauty.rgb = accent * 0.35 * a;
	}
	emissive = vec4(0.0);
}
"""


def hex_rgb(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)], dtype="f4")


class Pet:
    def __init__(self, pet_id, clip="idle"):
        self.id = pet_id
        self.d = json.load(gzip.open(ASSETS / "pets" / f"{pet_id}.json.gz"))
        self.nodes = self.d["nodes"]
        self.materials = self.d["materials"]
        self.textures = self.d["textures"]
        self.accent = hex_rgb(self.d.get("accent", "#ffffff"))
        self.pixel = bool(self.d.get("pixel"))
        self.clip = self.d["clips"][clip]
        self.loop = clip in ("idle", "move")
        self.frames = self.clip["frames"]
        if self.pixel and self.loop:
            self.frames -= self.d["fps"] // 2   # block pets loop after the clip minus the game's half-second seam
        for n in self.nodes:
            if n["type"] == "skin":
                n["_inv"] = np.array(n["boneInverses"], dtype="f8").reshape(-1, 4, 4).transpose(0, 2, 1)  # column-major -> row-major
                n["_idx"] = np.array(n["skinIndex"], dtype=int).reshape(-1, 4)
                n["_w"] = np.array(n["skinWeight"], dtype="f8").reshape(-1, 4)
                n["_tri"] = np.array(n["index"], dtype=int).reshape(-1, 3)
            if n["type"] != "bone":
                n["_pos"] = np.array(n["pos"], dtype="f8").reshape(-1, 3)
                n["_uv"] = np.array(n["uv"], dtype="f8").reshape(-1, 2)

    @staticmethod
    def _chan(arr, width, a, b, w):
        arr = np.asarray(arr, dtype="f8")
        if arr.size == width:
            return arr
        arr = arr.reshape(-1, width)
        return arr[a] * (1 - w) + arr[b] * w

    @staticmethod
    def _quat_matrix(q):
        x, y, z, w = q / max(np.linalg.norm(q), 1e-9)
        return np.array([
            [1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0],
            [2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0],
            [2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0],
            [0, 0, 0, 1]])

    def _trs(self, p, q, s):
        m = self._quat_matrix(q)
        m[:3, :3] = m[:3, :3] * np.asarray(s)[None, :]
        m[:3, 3] = p
        return m

    def pose(self, f):
        """Triangles of the pet at (looping) clip frame f: per material a list of (pos, uv, normal) arrays."""
        c = self.clip
        a = int(math.floor(f)) % self.frames
        b = (a + 1) % self.frames
        w = f - math.floor(f)
        root = self._trs(self._chan(c["root"]["p"], 3, a, b, w), self._chan(c["root"]["q"], 4, a, b, w), self._chan(c["root"]["s"], 3, a, b, w))
        chain, shown = [], []
        for i, n in enumerate(self.nodes):
            ch = c["nodes"][i]
            local = self._trs(self._chan(ch["p"], 3, a, b, w), self._chan(ch["q"], 4, a, b, w), self._chan(ch["s"], 3, a, b, w))
            v = ch.get("v", [1])
            vis = (v[0] if len(v) == 1 else (v[a] if w < .5 else v[b])) > .5
            if n["parent"] >= 0:
                local = chain[n["parent"]] @ local
                vis = vis and shown[n["parent"]]
            chain.append(local)
            shown.append(vis)
        out = {}
        for i, n in enumerate(self.nodes):
            if n["type"] == "bone" or not shown[i]:
                continue
            m = n["material"]
            if n["type"] == "box":
                world = root @ chain[i]
                p = n["_pos"]
                pw = (p @ world[:3, :3].T) + world[:3, 3]
                tris_p, tris_uv = [], []
                for face in range(6):
                    base = face * 4
                    corner = [base, base + 2, base + 3, base + 1]
                    for tri in ((0, 1, 2), (0, 2, 3)):
                        for k in tri:
                            tris_p.append(pw[corner[k]])
                            tris_uv.append(n["_uv"][corner[k]])
                P = np.array(tris_p).reshape(-1, 3, 3)
                U = np.array(tris_uv).reshape(-1, 3, 2)
            else:
                mats = np.array([root @ chain[bi] @ n["_inv"][j] for j, bi in enumerate(n["bones"])])
                p = n["_pos"]
                h = np.c_[p, np.ones(len(p))]
                posed = np.zeros((len(p), 3))
                for k in range(4):
                    mk = mats[n["_idx"][:, k]]
                    posed += n["_w"][:, k:k + 1] * np.einsum("vij,vj->vi", mk, h)[:, :3]
                P = posed[n["_tri"]]
                U = n["_uv"][n["_tri"]]
            nrm = np.cross(P[:, 1] - P[:, 0], P[:, 2] - P[:, 0])
            ln = np.linalg.norm(nrm, axis=1, keepdims=True)
            nrm = np.where(ln > 1e-12, nrm / np.maximum(ln, 1e-12), [0, 1, 0])
            out.setdefault(m, []).append((P, U, nrm))
        # material animation (emissive multiplier, opacity, colour)
        mat = []
        for i, md in enumerate(self.materials):
            cm = c["materials"][i]
            def one(arr, width=1):
                arr = np.asarray(arr, dtype="f8")
                if arr.size == width:
                    return arr
                arr = arr.reshape(-1, width)
                return arr[a] * (1 - w) + arr[b] * w
            mat.append((float(one(cm["e"])[0]), float(one(cm["o"])[0]), one(cm["c"], 3) if "c" in cm else np.ones(3)))
        return out, mat


class Renderer:
    def __init__(self):
        self.ctx = moderngl.create_standalone_context(backend="egl")
        self.prog = self.ctx.program(vertex_shader=VERT, fragment_shader=FRAG)
        self.floor = self.ctx.program(vertex_shader=FLOOR_VERT, fragment_shader=FLOOR_FRAG)
        self.tex_cache = {}

    def texture(self, rel, pixel=False):
        if rel in self.tex_cache:
            return self.tex_cache[rel]
        im = Image.open(ASSETS / rel).convert("RGBA")
        t = self.ctx.texture(im.size, 4, im.tobytes())
        if pixel:
            # pixel art: every texel a hard-edged square (the supersampling smooths the square's outline, not its colour)
            t.filter = (moderngl.NEAREST, moderngl.NEAREST)
        else:
            t.build_mipmaps()
            t.filter = (moderngl.LINEAR_MIPMAP_LINEAR, moderngl.LINEAR)
            t.anisotropy = 16.0
        self.tex_cache[rel] = t
        return t

    @staticmethod
    def look_at(eye, target, up=(0, 1, 0)):
        f = np.array(target, float) - eye
        f /= np.linalg.norm(f)
        s = np.cross(f, up); s /= np.linalg.norm(s)
        u = np.cross(s, f)
        m = np.eye(4)
        m[0, :3], m[1, :3], m[2, :3] = s, u, -f
        m[:3, 3] = -m[:3, :3] @ eye
        return m

    @staticmethod
    def perspective(fov, aspect, near, far):
        f = 1 / math.tan(fov / 2)
        return np.array([[f / aspect, 0, 0, 0], [0, f, 0, 0], [0, 0, (far + near) / (near - far), 2 * far * near / (near - far)], [0, 0, -1, 0]])

    def render(self, pet, tris, mat, eye, target, fov, size, backdrop, floor_y, floor_centre, floor_radius):
        """One frame: {beauty HDR (h,w,3), alpha, glow (h,w,3)} at size x size."""
        ctx = self.ctx
        W = H = size
        color = [ctx.texture((W, H), 4, dtype="f4"), ctx.texture((W, H), 4, dtype="f4")]
        depth = ctx.depth_renderbuffer((W, H))
        fbo = ctx.framebuffer(color_attachments=color, depth_attachment=depth)
        fbo.use()
        ctx.viewport = (0, 0, W, H)
        fbo.clear(0.0, 0.0, 0.0, 0.0)
        view = self.look_at(np.array(eye, float), target)
        proj = self.perspective(fov, 1.0, 0.1, 400.0)
        mvp = (proj @ view).T.astype("f4").tobytes()
        # backdrop as a full-screen picture behind everything
        bt = ctx.texture((W, H), 3, backdrop.astype("f4").tobytes(), dtype="f4")
        bt.filter = (moderngl.LINEAR, moderngl.LINEAR)
        bp = ctx.program(vertex_shader="#version 330\nin vec2 p; out vec2 uv; void main(){ uv=p*0.5+0.5; gl_Position=vec4(p,0.999,1.0);} ",
                         fragment_shader="#version 330\nuniform sampler2D t; in vec2 uv; layout(location=0) out vec4 a; layout(location=1) out vec4 b; void main(){ a=vec4(texture(t,uv).rgb,1.0); b=vec4(0.0);} ")
        quad = ctx.buffer(np.array([-1, -1, 1, -1, -1, 1, 1, 1], dtype="f4"))
        vao_bg = ctx.vertex_array(bp, [(quad, "2f", "p")])
        bt.use(5); bp["t"].value = 5
        ctx.disable(moderngl.DEPTH_TEST)
        vao_bg.render(moderngl.TRIANGLE_STRIP)
        ctx.enable(moderngl.DEPTH_TEST)
        # floor shadow + glow
        fl = np.array([[-1, 0, -1], [1, 0, -1], [-1, 0, 1], [1, 0, 1]], dtype="f4") * floor_radius * 1.6
        fl[:, 0] += floor_centre[0]; fl[:, 2] += floor_centre[1]; fl[:, 1] = floor_y
        vfl = ctx.vertex_array(self.floor, [(ctx.buffer(fl.astype("f4")), "3f", "in_pos")])
        self.floor["mvp"].write(mvp)
        self.floor["centre"].value = tuple(floor_centre)
        self.floor["radius"].value = floor_radius
        self.floor["accent"].value = tuple(pet.accent)
        ctx.enable(moderngl.BLEND)
        ctx.blend_func = moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA
        ctx.depth_mask = False
        self.floor["mode"].value = 1.0
        ctx.blend_func = moderngl.ONE, moderngl.ONE
        vfl.render(moderngl.TRIANGLE_STRIP)
        ctx.blend_func = moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA
        self.floor["mode"].value = 0.0
        vfl.render(moderngl.TRIANGLE_STRIP)
        ctx.depth_mask = True
        ctx.disable(moderngl.BLEND)
        # the pet: opaque materials first, then transparent ones
        prog = self.prog
        prog["mvp"].write(mvp)
        prog["eye"].value = tuple(eye)
        prog["accent"].value = tuple(pet.accent * 0.9 + 0.1)
        order = sorted(tris.keys(), key=lambda m: (pet.materials[m].get("transparent", False) or mat[m][1] < 0.99))
        ctx.disable(moderngl.CULL_FACE)
        for m in order:
            md = pet.materials[m]
            e_mul, o_mul, e_col = mat[m]
            P = np.concatenate([t[0].reshape(-1, 3) for t in tris[m]])
            U = np.concatenate([t[1].reshape(-1, 2) for t in tris[m]])
            N = np.concatenate([np.repeat(t[2], 3, axis=0) for t in tris[m]])
            # uv: (u, 1 - v) like the game (texture rows run down)
            data = np.c_[P, U[:, 0], 1 - U[:, 1], N].astype("f4")
            vbo = ctx.buffer(data.tobytes())
            vao = ctx.vertex_array(prog, [(vbo, "3f 2f 3f", "in_pos", "in_uv", "in_n")])
            ci, ei = md.get("color", -1), md.get("emissive", -1)
            prog["hasDiffuse"].value = 1.0 if ci is not None and ci >= 0 else 0.0
            prog["hasGlow"].value = 1.0 if ei is not None and ei >= 0 else 0.0
            if ci is not None and ci >= 0:
                self.texture(pet.textures[ci], pet.pixel).use(0); prog["diffuse"].value = 0
            if ei is not None and ei >= 0:
                self.texture(pet.textures[ei], pet.pixel).use(1); prog["glow"].value = 1
            prog["glowStrength"].value = float(md.get("emissiveIntensity", 1.0)) * max(e_mul, 0.0)
            prog["glowTint"].value = tuple(float(x) for x in e_col)
            prog["baseColor"].value = (0.8, 0.8, 0.8)
            prog["pixelArt"].value = 1.0 if pet.pixel else 0.0
            transparent = md.get("transparent", False) or o_mul * md.get("opacity", 1.0) < 0.99
            prog["opacity"].value = float(o_mul * md.get("opacity", 1.0))
            if transparent:
                ctx.enable(moderngl.BLEND)
                ctx.blend_func = moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA
                ctx.depth_mask = False
            vao.render(moderngl.TRIANGLES)
            ctx.depth_mask = True
            ctx.disable(moderngl.BLEND)
        beauty = np.frombuffer(color[0].read(), dtype="f4").reshape(H, W, 4)[::-1, :, :3].copy()
        glow = np.frombuffer(color[1].read(), dtype="f4").reshape(H, W, 4)[::-1, :, :3].copy()
        for t in color:
            t.release()
        depth.release(); fbo.release(); bt.release()
        return beauty, glow


def aces(x):
    return np.clip((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0, 1)


def backdrop(size, accent):
    yy, xx = np.mgrid[0:size, 0:size]
    u = (xx + 0.5) / size * 2 - 1
    v = (yy + 0.5) / size * 2 - 1
    r = np.sqrt(u * u + (v * 0.9) ** 2)
    base = np.array([0.012, 0.012, 0.016])
    glow = accent * 0.20 + 0.012
    t = np.clip(1 - r, 0, 1) ** 1.6
    img = base[None, None, :] + glow[None, None, :] * t[..., None]
    img += accent[None, None, :] * 0.05 * np.clip(v[..., None] * 0.5 + 0.5, 0, 1) ** 3
    return img


def finish(beauty, glow, size_out, ss=SS):
    """HDR supersampled frame -> display picture at size_out."""
    h = beauty.shape[0] // ss * ss
    beauty = beauty[:h, :h]; glow = glow[:h, :h]
    n = h // ss
    b = beauty.reshape(n, ss, n, ss, 3).mean(axis=(1, 3))
    g = glow.reshape(n, ss, n, ss, 3).mean(axis=(1, 3))
    bloom = np.zeros_like(g)
    for radius, wt in ((1.5, 0.35), (5, 0.4), (14, 0.3), (34, 0.2)):
        bloom += wt * ndimage.gaussian_filter(np.clip(g - 0.5, 0, None), (radius * n / 704, radius * n / 704, 0))
    img = aces(np.nan_to_num(b + bloom * 0.9)) ** (1 / 2.2)
    im = Image.fromarray((img * 255 + 0.5).astype(np.uint8))
    if size_out != n:
        im = im.resize((size_out, size_out), Image.LANCZOS)
    return im


def pose_bounds(pet, frames, az):
    pts = []
    c, s = math.cos(az), math.sin(az)
    for k in range(frames):
        tris, _ = pet.pose(k / frames * pet.frames)
        for lst in tris.values():
            for P, _, _ in lst:
                p = P.reshape(-1, 3)
                pts.append(np.c_[p[:, 0] * c + p[:, 2] * s, p[:, 1], -p[:, 0] * s + p[:, 2] * c])
    return np.concatenate(pts)


def rotate_tris(tris, az, cx, cz):
    """The pet turned by az about the vertical axis through (cx, cz)."""
    c, s = math.cos(az), math.sin(az)

    def rot(a):
        x, z = a[..., 0] - cx, a[..., 2] - cz
        return np.stack([x * c + z * s + cx, a[..., 1], -x * s + z * c + cz], axis=-1)

    return {m: [(rot(P), U, _rot_n(N, c, s)) for P, U, N in lst] for m, lst in tris.items()}


def _rot_n(N, c, s):
    return np.stack([N[:, 0] * c + N[:, 2] * s, N[:, 1], -N[:, 0] * s + N[:, 2] * c], axis=-1)


def fit(pet_pts, azimuths, cx, cz, cy, fov, elev, margin):
    """Distance and height of the camera so the pet's projected outline, over the given frames and turns, fits the picture
    with {margin} (0..1) of it used: the outline is centred, then the camera backs off or comes closer."""
    dist, dy = 6.0, 0.0
    for _ in range(8):
        ndc = []
        for pts in pet_pts:
            for az in azimuths:
                c, s = math.cos(az), math.sin(az)
                x, z = pts[:, 0] - cx, pts[:, 2] - cz
                p = np.c_[x * c + z * s + cx, pts[:, 1], -x * s + z * c + cz]
                eye = np.array([cx, cy + dy + dist * math.sin(elev), cz + dist * math.cos(elev)])
                view = Renderer.look_at(eye, np.array([cx, cy + dy, cz]))
                h = np.c_[p, np.ones(len(p))] @ view.T
                f = 1 / math.tan(fov / 2)
                ndc.append(np.c_[h[:, 0] * f / -h[:, 2], h[:, 1] * f / -h[:, 2]])
        ndc = np.concatenate(ndc)
        lo, hi = ndc.min(axis=0), ndc.max(axis=0)
        # sideways the camera stays on the pet's middle, so the wider side decides (a spread wing was cut off at the edge)
        half = max(max(abs(lo[0]), abs(hi[0])), (hi[1] - lo[1]) / 2)
        dy += (lo[1] + hi[1]) / 2 * dist * math.tan(fov / 2) * 0.9
        dist *= max(half / margin, 0.2) ** 0.9
    return dist, dy


class Studio:
    """One pet in the studio: measured once, then shot from any side at any size with the same framing."""

    def __init__(self, r, pet_id, clip="idle"):
        self.r = r
        self.pet = pet = Pet(pet_id, clip)
        self.skin = any(m.get("skin") for m in pet.materials)
        self.pts = []
        for k in range(8):
            tris, _ = pet.pose(k / 8 * pet.frames)
            self.pts.append(np.concatenate([P.reshape(-1, 3) for lst in tris.values() for P, _, _ in lst]))
        allp = np.concatenate(self.pts)
        self.lo, self.hi = allp.min(axis=0), allp.max(axis=0)
        self.cx, self.cz = (self.lo[0] + self.hi[0]) / 2, (self.lo[2] + self.hi[2]) / 2
        self.r_xz = np.sqrt(((allp[:, 0] - self.cx) ** 2 + (allp[:, 2] - self.cz) ** 2).max())
        self.cy = (self.lo[1] + self.hi[1]) / 2
        self.fov = math.radians(26)
        self.elev = math.radians(13)
        self.still_az = math.radians(-32)
        self.still = fit(self.pts[:1], [self.still_az], self.cx, self.cz, self.cy, self.fov, self.elev, 0.86)
        self.turn = fit(self.pts, [self.still_az + k * math.pi / 4 for k in range(8)], self.cx, self.cz, self.cy, self.fov, self.elev, 0.9)
        self.backdrops = {}

    def shot(self, f, az, size, framing=None, ss=None):
        """Clip frame f seen from az (radians round the pet), size x size."""
        pet = self.pet
        ss = ss or (4 if pet.pixel and size <= 512 else SS)
        dist, dy = framing or self.still
        key = size * ss
        if key not in self.backdrops:
            self.backdrops[key] = backdrop(key, pet.accent)
        tris, mat = pet.pose(f)
        tris = rotate_tris(tris, az, self.cx, self.cz)
        eye = np.array([self.cx, self.cy + dy + dist * math.sin(self.elev), self.cz + dist * math.cos(self.elev)])
        target = np.array([self.cx, self.cy + dy, self.cz])
        b, g = self.r.render(pet, tris, mat, eye, target, self.fov, key, self.backdrops[key], self.lo[1], (self.cx, self.cz), max(self.r_xz, 0.2))
        return finish(b, g, size, ss)


def render_pet(r, pet_id, out_dir, only=None):
    st = Studio(r, pet_id)
    if st.skin:
        print(f"{pet_id}: wears the player's skin - kept as it is")
        return False
    want = lambda what: only is None or what in only
    if want("preview"):
        st.shot(0.0, st.still_az, PREVIEW).save(out_dir / f"{pet_id}_preview.jpg", quality=94, subsampling=0)
    if want("thumb"):
        thumbs = ASSETS / "textures/pets/thumb"
        thumbs.mkdir(parents=True, exist_ok=True)
        st.shot(0.0, st.still_az, THUMB).save(thumbs / f"{pet_id}.png", optimize=True)
    if want("locker") and LAUNCHER.is_dir():
        st.shot(0.0, st.still_az, LOCKER).save(LAUNCHER / f"{pet_id}.jpg", quality=93, subsampling=0)
    if want("sheet"):
        hd = Image.new("RGB", (FRAME_HD * 8, FRAME_HD * 6))
        small = Image.new("RGB", (FRAME * 8, FRAME * 6))
        for k in range(FRAMES):
            az = st.still_az + 2 * math.pi * k / FRAMES
            frame = st.shot(k / FRAMES * st.pet.frames, az, FRAME_HD, st.turn)
            hd.paste(frame, ((k % 8) * FRAME_HD, (k // 8) * FRAME_HD))
            small.paste(frame.resize((FRAME, FRAME), Image.LANCZOS), ((k % 8) * FRAME, (k // 8) * FRAME))
        hd.save(out_dir / f"{pet_id}_sheet_hd.jpg", quality=90, subsampling=0)
        small.save(out_dir / f"{pet_id}_sheet.jpg", quality=92, subsampling=0)
    print(f"{pet_id}: still, thumb, Locker picture + {FRAMES}-frame turntable (176 and 352 px)")
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pets", nargs="*")
    ap.add_argument("--out", default=str(ROOT / "server/cosmetics-seed/pets"))
    ap.add_argument("--only", help="comma list of preview,thumb,locker,sheet")
    args = ap.parse_args()
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    ids = args.pets or sorted(p.name.replace(".json.gz", "") for p in (ASSETS / "pets").glob("*.json.gz"))
    r = Renderer()
    for pid in ids:
        render_pet(r, pid, out, set(args.only.split(",")) if args.only else None)


if __name__ == "__main__":
    main()
