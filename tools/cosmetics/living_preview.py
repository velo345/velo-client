#!/usr/bin/env python3
"""Offline look at a living wing pair, drawn the way the game draws it (LivingWings.java): the pair's mesh, the blades with
the scrolling energy texture, the crown with its glint - front view, 2x supersampled, smooth texture filtering.

    python3 tools/cosmetics/living_preview.py <id> [<id> ...] [--t 0,0.4,0.8] [--video out.mp4 --seconds 4] [--size 520]

Writes work/living/<ids>.png (one row per pair, one column per moment) or the video.
"""
import argparse
import struct
import subprocess
import tempfile
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
SEED = ROOT / "server/cosmetics-seed/wings"
LIVING = ROOT / "src/client/resources/assets/velo-client/textures/cosmetics/wings/living"
OUT = ROOT / "tools/cosmetics/work/living"


def read_vmesh(path):
    m = path.read_bytes()
    _, halves = struct.unpack(">ii", m[4:12])
    o = 12
    out = []
    for _ in range(halves):
        hx, hy, hz, span, vc = struct.unpack(">ffffi", m[o:o + 20])
        o += 20
        v = np.frombuffer(m, ">f4", vc * 8, o).reshape(vc, 8).astype(np.float64)
        o += vc * 32
        ic = struct.unpack(">i", m[o:o + 4])[0]
        o += 4
        tris = np.frombuffer(m, ">i4", ic, o).reshape(-1, 3)
        o += ic * 4
        out.append((v[:, :3], v[:, 6:8], tris))
    return out


def read_living(path):
    b = path.read_bytes()
    _, halves = struct.unpack(">4si", b[:8])
    o = 8
    out = []
    for _ in range(halves):
        vc, tc = struct.unpack(">ii", b[o:o + 8])
        o += 8
        along = np.frombuffer(b, ">f4", vc, o).astype(np.float64); o += vc * 4
        row = np.frombuffer(b, ">f4", vc, o).astype(np.float64); o += vc * 4
        glint = np.frombuffer(b, ">f4", vc, o).astype(np.float64); o += vc * 4
        crown = np.frombuffer(b, np.uint8, tc, o).astype(bool); o += tc
        out.append((along, row, glint, crown))
    return out


def image(path):
    return np.asarray(Image.open(path).convert("RGB")).astype(np.float32) / 255


def bilinear(img, u, v):
    h, w = img.shape[:2]
    x = np.clip(u * w - 0.5, 0, w - 1.001)
    y = np.clip(v * h - 0.5, 0, h - 1.001)
    x0 = x.astype(int); y0 = y.astype(int)
    fx = (x - x0)[:, None]; fy = (y - y0)[:, None]
    return ((img[y0, x0] * (1 - fx) + img[y0, x0 + 1] * fx) * (1 - fy)
            + (img[y0 + 1, x0] * (1 - fx) + img[y0 + 1, x0 + 1] * fx) * fy)


def phase(t):
    return 1.6 * t + 0.35 * np.sin(1.1 * t) + 0.12 * np.sin(2.3 * t)


class Pair:
    def __init__(self, pid):
        self.halves = read_vmesh(SEED / f"{pid}.vmesh")
        self.living = read_living(LIVING / f"{pid}_living.bin")
        self.energy = image(LIVING / f"{pid}_energy.png")
        self.crown = image(LIVING / f"{pid}_crown.png")
        self.pid = pid

    def render(self, t, size, ss=2):
        W = size * ss
        allp = np.concatenate([h[0] for h in self.halves])
        lo, hi = allp[:, :2].min(0), allp[:, :2].max(0)
        sc = (W * 0.92) / max(hi - lo)
        off = (W - (hi - lo) * sc) / 2
        out = np.zeros((W, W, 3), np.float32) + 0.06
        zb = np.full((W, W), -1e9)
        ph = phase(t)
        for (pos, uv, tris), (along, row, glint, crown) in zip(self.halves, self.living):
            P = (pos[:, :2] - lo) * sc + off
            P[:, 1] = W - P[:, 1]
            s = (glint - t * 0.35) % 1.0 - 0.5
            shine = 0.85 + 0.15 * np.exp(-s * s * 60)
            for k, tri in enumerate(tris):
                q = P[tri]
                x0, y0 = np.floor(q.min(0)).astype(int)
                x1, y1 = np.ceil(q.max(0)).astype(int)
                x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, W - 1), min(y1, W - 1)
                if x1 < x0 or y1 < y0:
                    continue
                ys, xs = np.mgrid[y0:y1 + 1, x0:x1 + 1]
                (ax, ay), (bx, by), (cx, cy) = q
                den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
                if abs(den) < 1e-9:
                    continue
                w0 = ((by - cy) * (xs + .5 - cx) + (cx - bx) * (ys + .5 - cy)) / den
                w1 = ((cy - ay) * (xs + .5 - cx) + (ax - cx) * (ys + .5 - cy)) / den
                w2 = 1 - w0 - w1
                ins = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
                if not ins.any():
                    continue
                w = np.c_[w0[ins], w1[ins], w2[ins]]
                yy, xx = ys[ins], xs[ins]
                z = w @ pos[tri, 2]
                ok = z > zb[yy, xx]
                if not ok.any():
                    continue
                w, yy, xx, z = w[ok], yy[ok], xx[ok], z[ok]
                zb[yy, xx] = z
                if crown[k]:
                    c = bilinear(self.crown, w @ uv[tri, 0], w @ uv[tri, 1]) * (w @ shine[tri])[:, None]
                else:
                    u = ph - along[tri]
                    u = u - np.floor(u.min())
                    c = bilinear(self.energy, (w @ u) / 3.0, w @ row[tri])
                out[yy, xx] = c
        im = Image.fromarray((np.clip(out, 0, 1) * 255).astype(np.uint8))
        return im.resize((size, size), Image.LANCZOS)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ids", nargs="+")
    ap.add_argument("--t", default="0,0.45,0.9")
    ap.add_argument("--size", type=int, default=520)
    ap.add_argument("--video")
    ap.add_argument("--seconds", type=float, default=4)
    a = ap.parse_args()
    pairs = [Pair(i) for i in a.ids]
    OUT.mkdir(parents=True, exist_ok=True)
    if a.video:
        with tempfile.TemporaryDirectory() as tmp:
            n = int(a.seconds * 25)
            for k in range(n):
                row = [p.render(k / 25, a.size) for p in pairs]
                sheet = Image.new("RGB", (a.size * len(row), a.size))
                for i, im in enumerate(row):
                    sheet.paste(im, (i * a.size, 0))
                sheet.save(f"{tmp}/{k:04d}.png")
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-framerate", "25", "-i", f"{tmp}/%04d.png",
                            "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-crf", "14", a.video], check=True)
        print("wrote", a.video)
        return
    times = [float(x) for x in a.t.split(",")]
    sheet = Image.new("RGB", (a.size * len(times), a.size * len(pairs)))
    for r, p in enumerate(pairs):
        for c, t in enumerate(times):
            sheet.paste(p.render(t, a.size), (c * a.size, r * a.size))
    path = OUT / ("_".join(a.ids) + ".png")
    sheet.save(path)
    print("wrote", path.relative_to(ROOT))


if __name__ == "__main__":
    main()
