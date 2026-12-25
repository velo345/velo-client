#!/usr/bin/env python3
"""Assets for a "living" wing pair (game: cosmetics/wings/LivingWings.java): waves of energy running out through the blades.

    python3 tools/cosmetics/living_wings.py <wings.glb> <id>

The blades don't use the pair's own (Meshy) texture: that one is a jigsaw of ~2000 tiny islands, and anything animated in
it shows the seams. Instead every blade vertex gets two numbers - how far out along its blade it is, and how glossy it is
(near the blade's edge, facing the light) - and the game scrolls a clean, seamless energy texture along the blades by
moving the vertices' texture coordinates each frame (the GPU does the rest, smooth at any distance, no texture uploads).
The chrome crown at the root keeps the pair's own texture, sharp, with a glint passing over it (vertex colour).

Writes into server/cosmetics-seed/assets/textures/cosmetics/wings/living/ (then run tools/assets/remote_assets.py):

    <id>_energy.png  the energy texture: 3 identical tiles side by side (so the scroll never needs texture repeat) x the
                     gloss axis (top: the dark blade body, bottom: the bright edge); waves with a sharp front, veins inside
    <id>_crown.png   the pair's own texture at 2048 (for the crown), brightened to make room for the glint
    <id>_living.bin  per half, in the order of the game's mesh (import_wings.py): per vertex how far along its blade
                     (already shaped and in tiles), its gloss row, its glint coordinate; per triangle whether it's crown

The colours come from the pair's texture: its deepest black, its most vivid colour and its brightest highlight.
"""
import argparse
import io
import json
import struct
from pathlib import Path

import numpy as np
from PIL import Image
from scipy import ndimage

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "server/cosmetics-seed/assets/textures/cosmetics/wings/living"  # remote asset (tools/assets/remote_assets.py): published to the server, not the jar
WAVES_PER_BLADE = 2.6    # how many waves fit along a blade at once
TILE_W, TILE_H = 1024, 256
CROWN_SIZE = 2048
CROWN_FLOW = 0.42        # chrome closer to the hinge than this (of the longest reach) is the crown
RIM_RES = 1400           # wing-plane raster for the blade edges (px per unit)
RIM_WIDTH = 0.016        # how far the edge gloss reaches into a blade (wing units)


def read(path):
    data = Path(path).read_bytes()
    jl = struct.unpack_from("<I", data, 12)[0]
    gltf = json.loads(data[20:20 + jl])
    off = 20 + jl
    bl = struct.unpack_from("<I", data, off)[0]
    blob = data[off + 8:off + 8 + bl]

    def acc(i):
        a = gltf["accessors"][i]
        v = gltf["bufferViews"][a["bufferView"]]
        kind = {5126: "f4", 5125: "u4", 5123: "u2", 5121: "u1"}[a["componentType"]]
        w = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[a["type"]]
        s = v.get("byteOffset", 0) + a.get("byteOffset", 0)
        arr = np.frombuffer(blob, dtype="<" + kind, count=a["count"] * w, offset=s)
        return arr.reshape(a["count"], w) if w > 1 else arr

    def image(tex):
        im = gltf["images"][gltf["textures"][tex["index"]]["source"]]
        v = gltf["bufferViews"][im["bufferView"]]
        return Image.open(io.BytesIO(blob[v.get("byteOffset", 0):v.get("byteOffset", 0) + v["byteLength"]]))

    prim = gltf["meshes"][0]["primitives"][0]
    pos = acc(prim["attributes"]["POSITION"]).astype(np.float64)
    nrm = acc(prim["attributes"]["NORMAL"]).astype(np.float64)
    uv = acc(prim["attributes"]["TEXCOORD_0"]).astype(np.float64)
    idx = acc(prim["indices"]).astype(np.int64).reshape(-1, 3)
    mat = gltf["materials"][prim["material"]]["pbrMetallicRoughness"]
    base = image(mat["baseColorTexture"]).convert("RGB")
    metal = image(mat["metallicRoughnessTexture"]).convert("RGB") if "metallicRoughnessTexture" in mat else None
    return pos, nrm, uv, idx, base, metal


def hinges(pos, idx):
    out = {}
    centres = pos[idx].mean(axis=1)[:, 0]
    for left in (True, False):
        used = np.unique(idx[centres < 0] if left else idx[centres >= 0])
        p = pos[used]
        inner = np.abs(p[:, 0])
        near = p[inner <= np.percentile(inner, 4) + 1e-6]
        out[left] = np.array([0.0, near[:, 1].mean(), near[:, 2].mean()])
    return out


def blade_rims(pos, idx, px, py):
    """How close points (px = |x|, py) are to the edge of their blade (1 on the edge, fading inwards), and the same for
    the blade's lower edge only. The blades are drawn front-on (right half, front-most surface wins); an edge is where
    the blade ends or where another blade in front of / behind it starts."""
    right = pos[idx].mean(axis=1)[:, 0] > 0
    lo = pos[:, 1].min()
    W = int((pos[:, 0].max() + 0.02) * RIM_RES)
    H = int((pos[:, 1].max() - lo + 0.02) * RIM_RES)
    depth = np.full((H, W), -1e9)
    for tri in idx[right]:
        t = np.c_[pos[tri, 0] * RIM_RES, (pos[tri, 1] - lo) * RIM_RES]
        x0, y0 = np.floor(t.min(axis=0)).astype(int)
        x1, y1 = np.ceil(t.max(axis=0)).astype(int)
        x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, W - 1), min(y1, H - 1)
        if x1 < x0 or y1 < y0:
            continue
        ys, xs = np.mgrid[y0:y1 + 1, x0:x1 + 1]
        (ax, ay), (bx, by), (cx, cy) = t
        den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if abs(den) < 1e-12:
            continue
        w0 = ((by - cy) * (xs + 0.5 - cx) + (cx - bx) * (ys + 0.5 - cy)) / den
        w1 = ((cy - ay) * (xs + 0.5 - cx) + (ax - cx) * (ys + 0.5 - cy)) / den
        w2 = 1 - w0 - w1
        ins = (w0 >= 0) & (w1 >= 0) & (w2 >= 0)
        z = w0 * pos[tri[0], 2] + w1 * pos[tri[1], 2] + w2 * pos[tri[2], 2]
        yy, xx, zz = ys[ins], xs[ins], z[ins]
        ok = zz > depth[yy, xx]
        depth[yy[ok], xx[ok]] = zz[ok]
    covered = depth > -1e9
    jump = np.zeros_like(covered)
    for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        nb = np.roll(np.roll(depth, dy, 0), dx, 1)
        jump |= (np.abs(nb - depth) > 0.012) | (nb <= -1e9)
    edge = covered & jump
    dist, ind = ndimage.distance_transform_edt(~edge, return_indices=True)
    rim = np.exp(-(dist / (RIM_WIDTH * RIM_RES)) ** 1.6) * covered
    low = rim * ((ind[0] - np.arange(H)[:, None]) < 0)
    gx = np.clip((px * RIM_RES).astype(int), 0, W - 1)
    gy = np.clip(((py - lo) * RIM_RES).astype(int), 0, H - 1)
    return rim[gy, gx], low[gy, gx]


def periodic_noise(w, h, cells, seed, octaves=5):
    """Value noise that tiles horizontally (not vertically), 0..1."""
    rng = np.random.default_rng(seed)
    out = np.zeros((h, w))
    amp, total = 1.0, 0.0
    ys, xs = np.mgrid[0:h, 0:w]
    for o in range(octaves):
        cx, cy = cells[0] << o, cells[1] << o
        grid = rng.random((cy + 1, cx))
        gx, gy = xs * cx / w, ys * cy / h
        x0, y0 = gx.astype(int), gy.astype(int)
        fx, fy = gx - x0, gy - y0
        fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
        y1 = np.minimum(y0 + 1, cy)
        a, b = grid[y0, x0 % cx], grid[y0, (x0 + 1) % cx]
        c, d = grid[y1, x0 % cx], grid[y1, (x0 + 1) % cx]
        out += amp * (a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy)
        total += amp
        amp *= 0.5
    out /= total
    return (out - out.min()) / (out.max() - out.min())


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def palette(colours):
    """The blades' colours dark to light (256 steps): deepest black, most vivid colour, brightest highlight."""
    lum = colours @ np.array([0.3, 0.55, 0.15])
    sat = colours.max(axis=1) - colours.min(axis=1)
    dark = np.median(colours[lum <= np.percentile(lum, 8)], axis=0)
    vivid = np.median(colours[sat >= np.percentile(sat, 92)], axis=0)
    light = np.median(colours[lum >= np.percentile(lum, 99.3)], axis=0)
    keys = [(0.0, dark * 0.6), (0.38, dark), (0.62, vivid * 0.45), (0.82, vivid), (0.93, (vivid + light) / 2), (1.0, light)]
    xs = np.linspace(0, 1, 256)
    return np.stack([np.interp(xs, [k for k, _ in keys], [c[ch] for _, c in keys]) for ch in range(3)], axis=1)


def energy_tile(ramp):
    """One tile: a wave with a sharp front (towards the tips) and a glowing tail, veins inside, over the gloss axis."""
    W, H = TILE_W, TILE_H
    cloud = periodic_noise(W, H, (7, 2), 11)
    warp = periodic_noise(W, H, (3, 1), 12, 4)
    vein = periodic_noise(W, H, (8, 2), 13, 6)
    ys, xs = np.mgrid[0:H, 0:W]
    wx = (xs + (warp - 0.5) * 110) % W
    wy = np.clip(ys + (periodic_noise(W, H, (3, 1), 14, 4) - 0.5) * 40, 0, H - 1)
    veins = ndimage.map_coordinates(vein, [wy, wx], order=1, mode="grid-wrap")
    ridge = smooth(0.84, 0.975, 1 - np.abs(2 * veins - 1))
    g = ys / (H - 1)
    edge = (periodic_noise(W, H, (4, 1), 21, 4) - 0.5) * 0.035
    # u falls towards the tips, so the leading (outer) edge of the wave is at dx < 0: sharp there, the tail at dx > 0
    dx = ((xs / W + edge) % 1.0) - 0.62
    crest = np.where(dx < 0, np.exp(-(dx / 0.03) ** 2), np.exp(-(dx / 0.12) ** 2))
    line = np.exp(-((dx + 0.012) / 0.010) ** 2)
    tail = np.where(dx < 0, 0, np.exp(-(dx / 0.24) ** 2))
    inner = smooth(0.35, 0.8, cloud)
    level = (0.30 + 0.16 * g + 0.50 * smooth(0.62, 0.97, g) + 0.40 * crest * (0.8 + 0.2 * inner)
             + 0.22 * line * (0.6 + 0.4 * g) + 0.16 * tail + 0.22 * ridge * crest)
    return ramp[np.clip((np.clip(level, 0, 1) * 255).astype(int), 0, 255)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("glb")
    ap.add_argument("id")
    a = ap.parse_args()
    pos, nrm, uv, idx, base, metal = read(a.glb)
    hg = hinges(pos, idx)

    # per vertex: distance from its half's hinge, direction in the fan, how far along its own blade
    left = pos[:, 0] < 0
    d = pos - np.where(left[:, None], hg[True], hg[False])
    dist = np.linalg.norm(d[:, :2], axis=1)
    ang = np.arctan2(d[:, 1], np.abs(d[:, 0]))
    a_lo, a_hi = np.percentile(ang, 1), np.percentile(ang, 99)
    fan = np.clip((ang - a_lo) / (a_hi - a_lo), 0, 1)
    bins = 48
    b = np.minimum((fan * bins).astype(int), bins - 1)
    reach = np.zeros(bins)
    np.maximum.at(reach, b, dist)
    for _ in range(3):
        reach = np.maximum(reach, 0.5 * (np.roll(reach, 1) + np.roll(reach, -1)))
    reach = np.where(reach > 0, reach, reach.max())
    along = np.clip(dist / reach[b], 0, 1)
    flow = dist / np.percentile(dist, 99.5)

    # the crown: chrome near the root (glTF metallic is the blue channel)
    S = CROWN_SIZE
    atlas = np.asarray(base.resize((S, S), Image.LANCZOS)).astype(np.float64) / 255
    mt = (np.asarray(metal.resize((S, S), Image.BILINEAR)).astype(np.float64)[..., 2] / 255 if metal is not None
          else np.clip(1 - (atlas.max(axis=2) - atlas.min(axis=2)) * 3, 0, 1))
    # chrome = metallic and colourless (any pair colour: red, green, blue... the coloured parts are the blades)
    saturation = atlas.max(axis=2) - atlas.min(axis=2)
    colourless = 1 - np.clip(saturation * 2.5, 0, 1)
    crown_flow = CROWN_FLOW
    if np.percentile(mt, 90) > 0.4:
        chrome = np.clip(mt * colourless, 0, 1)
    else:
        # no usable metallic map (Meshy leaves it nearly empty on some pairs): only the colourless spikes right at the root
        # - on a black-and-white pair (Eclipse) "colourless" is the whole wing, and the old texture stayed on half of it
        chrome = colourless
        crown_flow = CROWN_FLOW * 0.5

    def at(img, p):
        return img[np.clip((p[:, 1] * S).astype(int), 0, S - 1), np.clip((p[:, 0] * S).astype(int), 0, S - 1)]
    cu = uv[idx].mean(axis=1)
    tri_chrome = np.mean([at(chrome, uv[idx[:, k]] * 0.6 + cu * 0.4) for k in range(3)] + [at(chrome, cu)], axis=0)
    crown = (tri_chrome > 0.45) & (flow[idx].mean(axis=1) < crown_flow)

    # gloss: near the blade edge (the lower one strongest) + facing the light
    rim, low = blade_rims(pos, idx, np.abs(pos[:, 0]), pos[:, 1])
    n = nrm / np.maximum(np.linalg.norm(nrm, axis=1, keepdims=True), 1e-9)
    n[:, 0] *= np.where(left, -1, 1)
    light = np.array([0.35, 0.75, 0.55]) / np.linalg.norm([0.35, 0.75, 0.55])
    spec = np.clip(np.abs(n @ light), 0, 1) ** 6
    gloss = np.clip(0.10 + 0.90 * np.clip(0.45 * low + 0.85 * rim ** 1.5 + 0.35 * spec, 0, 1), 0, 1)

    OUT.mkdir(parents=True, exist_ok=True)
    # the palette from the whole texture (its brightest highlight is the chrome's: the edges and wave fronts go whitish)
    colours = atlas[::4, ::4].reshape(-1, 3)
    ramp = palette(colours[colours.max(axis=1) > 0.02])
    tile = energy_tile(ramp)
    Image.fromarray((np.tile(tile, (1, 3, 1)) * 255).astype(np.uint8), "RGB").save(OUT / f"{a.id}_energy.png", optimize=True)
    # The crown restyled to match the blades: Meshy's chrome is a busy, noisy grey; here it becomes dark polished metal
    # (from the pair's own black up to its highlight), its light parts tinted with the pair's colour, the grain smoothed.
    vivid = ramp[int(0.82 * 255)]
    lum = ndimage.gaussian_filter(atlas.max(axis=2), 1.2)
    lum = np.clip((lum - np.percentile(lum, 3)) / (np.percentile(lum, 99.5) - np.percentile(lum, 3)), 0, 1)
    silver = np.array([0.80, 0.82, 0.86])
    keys = [(0.0, ramp[0]), (0.35, ramp[0] * 0.5 + 0.05), (0.62, silver * 0.45 + vivid * 0.25), (0.85, silver * 0.75 + vivid * 0.25),
            (1.0, np.minimum(1, silver * 0.6 + ramp[255] * 0.5))]
    styled = np.stack([np.interp(lum, [k for k, _ in keys], [c[ch] for _, c in keys]) for ch in range(3)], axis=-1)
    mix = ndimage.gaussian_filter(chrome, 2)[..., None] * 0.9
    crown_img = atlas * (1 - mix) + styled * mix
    # only the crown's triangles use this texture: everything else black, so the file stays small
    from PIL import ImageDraw
    used = Image.new("L", (S, S), 0)
    draw = ImageDraw.Draw(used)
    for tri in idx[crown]:
        draw.polygon([(float(uv[k, 0] * S), float(uv[k, 1] * S)) for k in tri], fill=255)
    used = ndimage.binary_dilation(np.asarray(used) > 0, iterations=4)
    crown_img = crown_img * used[..., None]
    # brighter than that: the game draws the crown at 85 % and the passing glint at 100 % (vertex colour)
    Image.fromarray((np.clip(crown_img / 0.85, 0, 1) * 255).astype(np.uint8), "RGB").save(OUT / f"{a.id}_crown.png", optimize=True)

    # per half, in the game mesh's order (import_wings.split_half: left = -x first; vertices = the sorted used indices)
    shaped = along ** 0.8 * WAVES_PER_BLADE
    row = 0.03 + 0.94 * gloss
    glint = flow * 0.9 + fan * 0.65
    centres = pos[idx].mean(axis=1)[:, 0]
    out = io.BytesIO()
    out.write(struct.pack(">4si", b"VLW5", 2))
    for is_left in (True, False):
        sel = centres < 0 if is_left else centres >= 0
        tris = idx[sel]
        used = np.unique(tris)
        out.write(struct.pack(">ii", len(used), len(tris)))
        out.write(shaped[used].astype(">f4").tobytes())
        out.write(row[used].astype(">f4").tobytes())
        out.write(glint[used].astype(">f4").tobytes())
        out.write(crown[sel].astype(np.uint8).tobytes())
    (OUT / f"{a.id}_living.bin").write_bytes(out.getvalue())
    print(f"crown triangles {crown.sum()}, blade triangles {(~crown).sum()}, gloss mean {gloss.mean():.2f}")
    print("wrote", ", ".join(f"{a.id}_{k}" for k in ("energy.png", "crown.png", "living.bin")), "in", OUT.relative_to(ROOT))


if __name__ == "__main__":
    main()
