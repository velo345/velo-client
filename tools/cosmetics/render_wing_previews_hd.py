#!/usr/bin/env python3
"""Proper Store pictures of the server-only wings: the real mesh with its texture sampled per pixel, lit by a small studio
(key, fill and rim light, a soft specular), rendered on the GPU (headless EGL) supersampled to a transparent 768 x 576 PNG with
a faint glow behind it. Replaces the old flat-triangle pictures of render_wing_previews.py (which still serves the pairs
bundled with the client).

    PYTHONPATH=$HOME/.cache/velo-cape3d-deps python3 tools/cosmetics/render_wing_previews_hd.py [pair ids...] [--out DIR]

Writes <id>_preview.png next to each pair's texture in server/cosmetics-seed (or into DIR).
"""
import argparse
import json
import math
import sys
from pathlib import Path

import moderngl
import numpy as np
from PIL import Image
from scipy import ndimage

sys.path.insert(0, str(Path(__file__).resolve().parent))
from render_wing_previews import load, SEED  # noqa: E402

W, H, SS = 768, 576, 2

VERT = """
#version 330
uniform mat4 mvp;
in vec3 in_pos; in vec2 in_uv; in vec3 in_n;
out vec3 v_pos; out vec2 v_uv; out vec3 v_n;
void main() { v_pos = in_pos; v_uv = in_uv; v_n = in_n; gl_Position = mvp * vec4(in_pos, 1.0); }
"""
FRAG = """
#version 330
uniform sampler2D tex;
uniform vec3 eye;
uniform float glowAmount;
in vec3 v_pos; in vec2 v_uv; in vec3 v_n;
layout(location = 0) out vec4 beauty;
layout(location = 1) out vec4 glow;
void main() {
	vec4 t = texture(tex, v_uv);
	if (t.a < 0.08) discard;
	vec3 albedo = pow(t.rgb, vec3(2.2));
	vec3 n = normalize(v_n);
	vec3 v = normalize(eye - v_pos);
	if (dot(n, v) < 0.0) n = -n;
	vec3 key = normalize(vec3(-0.5, 0.75, 0.6));
	vec3 fill = normalize(vec3(0.85, 0.2, 0.4));
	vec3 rim = normalize(vec3(0.0, 0.4, -0.9));
	float hemi = 0.5 + 0.5 * n.y;
	vec3 light = mix(vec3(0.34, 0.32, 0.36), vec3(0.62, 0.64, 0.72), hemi)
		+ vec3(0.95, 0.9, 0.85) * max(dot(n, key), 0.0)
		+ vec3(0.22, 0.28, 0.42) * max(dot(n, fill), 0.0)
		+ vec3(0.55) * pow(max(dot(n, rim), 0.0), 1.5);
	vec3 col = albedo * light;
	col += vec3(0.45) * pow(max(dot(n, normalize(key + v)), 0.0), 32.0) * 0.14;
	float lum = dot(albedo, vec3(0.3, 0.55, 0.15));
	vec3 e = albedo * smoothstep(0.38, 0.9, lum) * glowAmount;
	col += e * 0.6;
	beauty = vec4(col, 1.0);
	glow = vec4(e, 1.0);
}
"""


def look_at(eye, target, up=(0, 1, 0)):
    f = np.array(target, float) - eye
    f /= np.linalg.norm(f)
    s = np.cross(f, up); s /= np.linalg.norm(s)
    u = np.cross(s, f)
    m = np.eye(4)
    m[0, :3], m[1, :3], m[2, :3] = s, u, -f
    m[:3, 3] = -m[:3, :3] @ eye
    return m


def perspective(fov, aspect, near, far):
    f = 1 / math.tan(fov / 2)
    return np.array([[f / aspect, 0, 0, 0], [0, f, 0, 0], [0, 0, (far + near) / (near - far), 2 * far * near / (near - far)], [0, 0, -1, 0]])


def aces(x):
    return np.clip((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0, 1)


class Renderer:
    def __init__(self):
        self.ctx = moderngl.create_standalone_context(backend="egl")
        self.prog = self.ctx.program(vertex_shader=VERT, fragment_shader=FRAG)

    def render(self, mesh_path, texture_path, scale, glow_amount, flip_x=1, flip_z=1, yaw_deg=-28, pitch_deg=12, cam_z=-1):
        halves = load(mesh_path, scale)
        # body space (y down, z backwards) -> a y-up world seen from behind with the wearer's right on the screen's right
        P, U, N = [], [], []
        for g, n, uv, idx in halves:
            for t in idx:
                for k in t:
                    P.append((flip_x * g[k, 0], -g[k, 1], flip_z * g[k, 2])); N.append((flip_x * n[k, 0], -n[k, 1], flip_z * n[k, 2])); U.append(uv[k])
        P, N, U = np.array(P), np.array(N), np.array(U)
        yaw, pitch = math.radians(yaw_deg), math.radians(pitch_deg)
        centre = (P.min(axis=0) + P.max(axis=0)) / 2
        # fit: distance so the projected outline fills 88 % of the picture
        fov = math.radians(24)
        eye_dir = np.array([math.sin(yaw) * math.cos(pitch), math.sin(pitch), cam_z * math.cos(yaw) * math.cos(pitch)])
        dist, dy, dx = 6.0, 0.0, 0.0
        for _ in range(8):
            eye = centre + eye_dir * dist
            view = look_at(eye, centre)
            h = np.c_[P, np.ones(len(P))] @ view.T
            f = 1 / math.tan(fov / 2)
            ndc = np.c_[h[:, 0] * f / (W / H) / -h[:, 2], h[:, 1] * f / -h[:, 2]]
            lo, hi = ndc.min(axis=0), ndc.max(axis=0)
            cxn, cyn = (lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2
            right = view[0, :3]; up = view[1, :3]
            tan = math.tan(fov / 2)
            centre = centre + right * cxn * dist * tan * (W / H) + up * cyn * dist * tan
            half = max((hi[0] - lo[0]) / 2, (hi[1] - lo[1]) / 2)
            dist *= (half / 0.9) ** 0.9
        eye = centre + eye_dir * dist
        view = look_at(eye, centre)
        proj = perspective(fov, W / H, 0.05, 200.0)
        mvp = (proj @ view).T.astype("f4").tobytes()
        ctx = self.ctx
        w, h_ = W * SS, H * SS
        colors = [ctx.texture((w, h_), 4, dtype="f4"), ctx.texture((w, h_), 4, dtype="f4")]
        depth = ctx.depth_renderbuffer((w, h_))
        fbo = ctx.framebuffer(color_attachments=colors, depth_attachment=depth)
        fbo.use(); ctx.viewport = (0, 0, w, h_)
        fbo.clear(0.0, 0.0, 0.0, 0.0)
        ctx.enable(moderngl.DEPTH_TEST); ctx.disable(moderngl.CULL_FACE)
        im = Image.open(texture_path).convert("RGBA")
        tex = ctx.texture(im.size, 4, im.tobytes())
        tex.build_mipmaps(); tex.filter = (moderngl.LINEAR_MIPMAP_LINEAR, moderngl.LINEAR); tex.anisotropy = 8.0
        tex.use(0)
        self.prog["tex"].value = 0
        self.prog["mvp"].write(mvp)
        self.prog["eye"].value = tuple(eye)
        self.prog["glowAmount"].value = glow_amount
        data = np.c_[P, U[:, 0], U[:, 1], N].astype("f4")
        vao = ctx.vertex_array(self.prog, [(ctx.buffer(data.tobytes()), "3f 2f 3f", "in_pos", "in_uv", "in_n")])
        vao.render(moderngl.TRIANGLES)
        beauty = np.frombuffer(colors[0].read(), dtype="f4").reshape(h_, w, 4)[::-1].copy()
        glow = np.frombuffer(colors[1].read(), dtype="f4").reshape(h_, w, 4)[::-1].copy()
        for t in colors:
            t.release()
        depth.release(); fbo.release(); tex.release()
        return beauty, glow


def finish(beauty, glow):
    n_h, n_w = H, W
    b = beauty.reshape(n_h, SS, n_w, SS, 4).mean(axis=(1, 3))
    g = glow[..., :3].reshape(n_h, SS, n_w, SS, 3).mean(axis=(1, 3))
    alpha = b[..., 3]
    rgb = np.where(alpha[..., None] > 1e-4, b[..., :3] / np.maximum(alpha[..., None], 1e-4), 0)
    rgb = aces(np.nan_to_num(rgb)) ** (1 / 2.2)
    # glow of the bright parts: a soft halo that adds light and a little opacity around them
    halo = np.zeros_like(g)
    for radius, wt in ((2, 0.4), (8, 0.35), (22, 0.25)):
        halo += wt * ndimage.gaussian_filter(g, (radius, radius, 0))
    halo_a = np.clip(halo.max(axis=2) * 0.9, 0, 0.7)
    out_rgb = rgb * alpha[..., None] + np.clip(aces(halo * 1.4) ** (1 / 2.2), 0, 1) * (1 - alpha[..., None]) * halo_a[..., None] / np.maximum(halo_a[..., None], 1e-4)
    out_a = np.clip(alpha + (1 - alpha) * halo_a, 0, 1)
    # a soft drop shadow so it sits on any card
    shadow = ndimage.gaussian_filter(alpha, 7) * 0.4
    shadow = np.roll(np.roll(shadow, 7, axis=0), 3, axis=1)
    color = np.where(out_a[..., None] > 1e-4, out_rgb / np.maximum(out_a[..., None], 1e-4), 0)
    color = np.clip(color, 0, 1)
    fin_a = np.clip(out_a + (1 - out_a) * shadow, 0, 1)
    fin_rgb = (color * out_a[..., None]) / np.maximum(fin_a[..., None], 1e-4)
    img = np.dstack([np.clip(fin_rgb, 0, 1), fin_a])
    return Image.fromarray((img * 255 + 0.5).astype(np.uint8), "RGBA")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("pairs", nargs="*")
    ap.add_argument("--out")
    args = ap.parse_args()
    items = [i for i in json.loads((SEED / "seed.json").read_text())["items"] if i["type"] == "wings" and not i["files"]["mesh"].startswith("client/")]
    r = Renderer()
    for item in items:
        wid = item["id"].replace("wings_", "")
        if args.pairs and wid not in args.pairs:
            continue
        files = item["files"]
        beauty, glow = r.render(SEED / files["mesh"], SEED / files["texture"], item.get("scale", 0.9), 0.9 if item.get("glow") else 0.5)
        out = Path(args.out) / f"{wid}_preview.png" if args.out else SEED / files["preview"]
        out.parent.mkdir(parents=True, exist_ok=True)
        finish(beauty, glow).save(out, optimize=True)
        print("wrote", out)


if __name__ == "__main__":
    main()
