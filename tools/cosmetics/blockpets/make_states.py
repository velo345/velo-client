#!/usr/bin/env python3
"""Every clip of a block pet side by side, to check its acting: preview/<id>_states.gif - eight labelled panels (idle,
follow, trick, celebrate, you were hit, onto the shoulder, sleep, wake) playing together for six seconds; the loops
loop, the scenes play once and hold their last frame. Effects (Zs, hearts, notes, smoke, stars, bubbles) are drawn in.

    PYTHONPATH=$HOME/.cache/velo-cape3d-deps python3 tools/cosmetics/blockpets/make_states.py [ids...] [--strip DIR]

--strip DIR   also <id>_strip.png there: ten frames of every clip in a row, for a frame-by-frame look
--no-gif      only that

Rendered from the game's pet files with the Store renderer. The camera stays put in each panel, framed on everything
the pet does in that clip; for the way onto the shoulder it travels along with the pet so the hop itself can be seen."""
import argparse
import base64
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(HERE.parent))
import designs  # noqa: E402
import render_pet_previews as rpp  # noqa: E402

CELL, FPS, SECONDS, SS = 240, 15, 6.0, 3
PANELS = [("idle", "IDLE"), ("move", "FOLLOW"), ("special", "TRICK"), ("kill", "CELEBRATE"),
          ("hit", "YOU WERE HIT"), ("perch", "ONTO SHOULDER"), ("sleep", "SLEEP"), ("wake", "WAKE")]
DARK = np.array([0.0105, 0.0105, 0.0135], dtype="f4")
FX = rpp.ROOT / "src/client/resources/assets/velo-client/textures/pets"
AZ = math.radians(-32)


def font(size):
    for name in ("DejaVuSans-Bold.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            pass
    return ImageFont.load_default()


class Panel:
    """One clip of one pet with a fixed camera."""

    def __init__(self, r, pet_id, clip):
        self.r = r
        self.pet = pet = rpp.Pet(pet_id, clip)
        c = pet.clip
        self.total = c["frames"]
        n = self.total
        root = np.asarray(c["root"]["p"], dtype="f8").reshape(-1, 3)
        self.shift = np.zeros((n, 3))
        if len(root) == n and np.linalg.norm(root[-1] - root[0]) > 3:   # it travels: go along (the hop's height stays)
            line = root[-1] - root[0]
            u = np.clip(((root - root[0])[:, [0, 2]] @ line[[0, 2]]) / max(line[[0, 2]] @ line[[0, 2]], 1e-9), 0, 1)
            self.shift = u[:, None] * line[None, :]
            c["root"]["p"] = (root - self.shift).reshape(-1).tolist()
        self.sprites = [[] for _ in range(n)]
        if "sprites" in c:
            data = np.frombuffer(base64.b64decode(c["sprites"]["data"]), dtype="<i2").reshape(-1, 9)
            at = 0
            for f, count in enumerate(c["sprites"]["counts"]):
                self.sprites[f] = data[at:at + count]
                at += count
        samples = [self.frame_at(k / 23 * (self.total - 1) / pet.d["fps"]) for k in range(24)]
        self.pts = [np.concatenate([P.reshape(-1, 3) for lst in pet.pose(f)[0].values() for P, _, _ in lst]) for f in samples]
        allp = np.concatenate(self.pts)
        self.lo, self.hi = allp.min(axis=0), allp.max(axis=0)
        self.cx, self.cz = (self.lo[0] + self.hi[0]) / 2, (self.lo[2] + self.hi[2]) / 2
        self.cy = (self.lo[1] + self.hi[1]) / 2
        self.r_xz = np.sqrt(((allp[:, 0] - self.cx) ** 2 + (allp[:, 2] - self.cz) ** 2).max())
        self.fov, self.elev = math.radians(26), math.radians(13)
        self.dist, self.dy = rpp.fit(self.pts, [AZ], self.cx, self.cz, self.cy, self.fov, self.elev, 0.8)
        self.backdrop = np.broadcast_to(DARK, (CELL * SS, CELL * SS, 3)).copy()

    def frame_at(self, seconds):
        """The clip frame shown that long into the panel: loops go round, scenes stop on their last frame."""
        f = seconds * self.pet.d["fps"]
        return f % self.pet.frames if self.pet.loop else min(f, self.total - 1.001)

    def shot(self, seconds, fx):
        pet = self.pet
        f = self.frame_at(seconds)
        tris, mat = pet.pose(f)
        tris = rpp.rotate_tris(tris, AZ, self.cx, self.cz)
        eye = np.array([self.cx, self.cy + self.dy + self.dist * math.sin(self.elev), self.cz + self.dist * math.cos(self.elev)])
        target = np.array([self.cx, self.cy + self.dy, self.cz])
        b, g = self.r.render(pet, tris, mat, eye, target, self.fov, CELL * SS, self.backdrop, self.lo[1], (self.cx, self.cz), max(self.r_xz, 0.2))
        im = rpp.finish(b, g, CELL, SS).convert("RGBA")
        fi = int(f)
        view = rpp.Renderer.look_at(eye, target)
        k = 1 / math.tan(self.fov / 2)
        c, s = math.cos(AZ), math.sin(AZ)
        for kind, x, y, z, size, opacity, cr, cg, cb in self.sprites[fi]:
            q = np.array([x, y, z], dtype="f8") / 8 - self.shift[fi]
            dx, dz = q[0] - self.cx, q[2] - self.cz
            h = view @ np.array([dx * c + dz * s + self.cx, q[1], -dx * s + dz * c + self.cz, 1.0])
            if h[2] > -0.1:
                continue
            px = int(round(size / 100 * k / -h[2] * CELL / 2))
            if px < 2:
                continue
            pic = fx[kind].resize((px, px), Image.LANCZOS)
            arr = np.asarray(pic, dtype="f4") * np.array([cr / 255, cg / 255, cb / 255, opacity / 1000], dtype="f4")
            pic = Image.fromarray(arr.clip(0, 255).astype("u1"), "RGBA")
            cxp, cyp = (h[0] * k / -h[2] + 1) / 2 * CELL, (1 - h[1] * k / -h[2]) / 2 * CELL
            layer = Image.new("RGBA", im.size)
            layer.paste(pic, (int(cxp - px / 2), int(cyp - px / 2)))
            im = Image.alpha_composite(im, layer)
        return im.convert("RGB")


def make(r, pet_id, name, out, strip_dir=None, gif=True):
    fx = [Image.open(FX / f"fx_{n}.png").convert("RGBA") for n in ("z", "smoke", "heart", "note", "star", "bubble")]
    panels = [Panel(r, pet_id, clip) for clip, _ in PANELS]
    head = 30
    label, title = font(12), font(15)
    count = int(SECONDS * FPS) if gif else 0
    frames = []
    for i in range(count):
        im = Image.new("RGB", (CELL * 4, head + CELL * 2), (24, 24, 29))
        for k, panel in enumerate(panels):
            im.paste(panel.shot(i / FPS, fx), ((k % 4) * CELL, head + (k // 4) * CELL))
        d = ImageDraw.Draw(im)
        d.text((10, 7), name, fill=(240, 240, 245), font=title)
        for k, (_, text) in enumerate(PANELS):
            d.text(((k % 4) * CELL + 9, head + (k // 4) * CELL + 7), text, fill=(170, 172, 184), font=label)
        frames.append(im)
    if gif:
        save_gif(frames, out / f"{pet_id}_states.gif", pet_id)
    if strip_dir:
        strip(panels, fx, Path(strip_dir) / f"{pet_id}_strip.png")


def save_gif(frames, path, pet_id):
    count, im = len(frames), frames[0]
    sample = Image.new("RGB", (im.width, im.height * 6))
    for k in range(6):
        sample.paste(frames[k * count // 6 + 3], (0, k * im.height))
    palette = sample.quantize(128, method=Image.MEDIANCUT, dither=Image.NONE)
    quant = [f.quantize(palette=palette, dither=Image.NONE) for f in frames]
    quant[0].save(path, save_all=True, append_images=quant[1:], duration=1000 // FPS, loop=0, optimize=False, disposal=1)
    print(f"{pet_id}: {count} frames, {path.stat().st_size // 1024} KB")


def strip(panels, fx, path, shots=10):
    sheet = Image.new("RGB", (CELL * shots, CELL * len(panels)))
    for row, panel in enumerate(panels):
        length = (panel.pet.frames if panel.pet.loop else panel.total - 1) / panel.pet.d["fps"]
        for k in range(shots):
            sheet.paste(panel.shot(k / (shots - (0 if panel.pet.loop else 1)) * length, fx), (k * CELL, row * CELL))
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("ids", nargs="*")
    ap.add_argument("--strip")
    ap.add_argument("--no-gif", action="store_true")
    args = ap.parse_args()
    names = {d().id: d().name for d in designs.ALL}
    out = HERE / "preview"
    out.mkdir(exist_ok=True)
    r = rpp.Renderer()
    for pet_id in args.ids or list(names):
        make(r, pet_id, names[pet_id], out, args.strip, not args.no_gif)


if __name__ == "__main__":
    main()
