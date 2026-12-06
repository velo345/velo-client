#!/usr/bin/env python3
"""Five HD pattern cloaks (no logo, no pixel art): one animated pattern each on a dark base, seamless loops.

    python3 tools/cosmetics/scenery/make_hd_cloaks.py [name ...]      (all + contact sheet when none given)

The outside face is 160 x 256 texels of a 1024 x 512 cloak texture (vanilla 64 x 32 layout, 16 texels per
cloak pixel), drawn at twice that and scaled down once. 96 frames, 60 ms. Every motion is a whole number of
cycles of the loop phase, so the last frame runs straight into the first.

Writes server/cosmetics-seed/capes/<name>.gif, a preview GIF per cloak and contact_sheet_hd.png in
build/cape-previews/scenery/.
"""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "server/cosmetics-seed/capes"
PREVIEW = ROOT / "build/cape-previews/scenery"
FW, FH = 160, 256              # the outside face in texels
SS = 2                         # supersampling
W, H = FW * SS, FH * SS
SCALE = 16                     # texels per cloak pixel
FRAMES = 96
DELAY_MS = 60
TAU = 2 * math.pi

Y, X = np.mgrid[0:H, 0:W]
U = (X + 0.5) / H              # 0 .. 0.625, same unit as V
V = (Y + 0.5) / H              # 0 .. 1


# ---- helpers ----

def make_noise(seed, cells=4, octaves=4, n=256):
    """Tileable fractal noise texture in 0..1 (period 1 in both directions)."""
    r = np.random.default_rng(seed)
    out = np.zeros((n, n))
    amp, total = 1.0, 0.0
    t = np.linspace(0, 1, n, endpoint=False)
    for o in range(octaves):
        c = cells * 2 ** o
        g = r.random((c, c))
        p = t * c
        i0 = np.floor(p).astype(int)
        f = p - i0
        f = f * f * (3 - 2 * f)
        i1 = (i0 + 1) % c
        top = g[i0][:, i0] * (1 - f)[None, :] + g[i0][:, i1] * f[None, :]
        bot = g[i1][:, i0] * (1 - f)[None, :] + g[i1][:, i1] * f[None, :]
        out += amp * (top * (1 - f)[:, None] + bot * f[:, None])
        total += amp
        amp *= 0.5
    out /= total
    return (out - out.min()) / (out.max() - out.min())


def sample(tex, u, v):
    """Bilinear, wrapping lookup of a noise texture at (u, v) in tile units."""
    n = tex.shape[0]
    x, y = (u % 1) * n, (v % 1) * n
    x0, y0 = np.floor(x).astype(int) % n, np.floor(y).astype(int) % n
    fx, fy = x - np.floor(x), y - np.floor(y)
    x1, y1 = (x0 + 1) % n, (y0 + 1) % n
    return (tex[y0, x0] * (1 - fx) + tex[y0, x1] * fx) * (1 - fy) + (tex[y1, x0] * (1 - fx) + tex[y1, x1] * fx) * fy


def orbit(phase, radius, turns=1, offset=0.0):
    """A point going round a circle: moving a noise lookup along it morphs the pattern and loops."""
    a = TAU * (phase * turns + offset)
    return radius * math.cos(a), radius * math.sin(a)


def smooth(e0, e1, v):
    t = np.clip((v - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)


def ramp(value, stops):
    """value 0..1 through colour stops [(pos, '#rrggbb'), ...] -> (..., 3) in 0..1."""
    value = np.clip(value, 0, 1)
    pos = np.array([p for p, _ in stops])
    cols = np.array([[int(c[i:i + 2], 16) / 255 for i in (1, 3, 5)] for _, c in stops])
    return np.stack([np.interp(value, pos, cols[:, k]) for k in range(3)], axis=-1)


def blur(arr, radius):
    if arr.ndim == 3:
        return np.stack([blur(arr[..., k], radius) for k in range(3)], axis=-1)
    img = Image.fromarray(np.clip(arr * 255, 0, 255).astype(np.uint8))
    return np.asarray(img.filter(ImageFilter.GaussianBlur(radius)), dtype=float) / 255


def rgb(hex_colour):
    return np.array([int(hex_colour[i:i + 2], 16) / 255 for i in (1, 3, 5)])


def finish(img, accent, vignette=0.55):
    """The house finish: corners fall off into the dark, a hairline frame in the cloak's own colour."""
    cx, cy = (U - 0.3125) / 0.3125, (V - 0.5) / 0.5
    img = img * (1 - vignette * smooth(0.55, 1.5, np.sqrt(cx * cx * 0.8 + cy * cy))[..., None])
    edge = np.minimum(np.minimum(X, W - 1 - X), np.minimum(Y, H - 1 - Y))
    frame = ((edge >= 2 * SS) & (edge < 3 * SS)).astype(float)
    img = img * (1 - 0.6 * (edge < 2 * SS))[..., None]
    return np.clip(img + frame[..., None] * rgb(accent) * 0.34, 0, 1)


# ---- 1. Malachite: liquid green marble, the bands folding slowly into each other ----

N_A, N_B, N_C, N_D = make_noise(11, 3), make_noise(12, 3), make_noise(13, 5), make_noise(14, 2, 3)


def malachite(p):
    ax, ay = orbit(p, 0.04)
    bx, by = orbit(p, 0.035, 1, 0.37)
    w1 = sample(N_A, U * 0.9 + ax, V * 0.9 + ay)
    w2 = sample(N_B, U * 0.9 - bx + 0.4, V * 0.9 + by + 0.2)
    cx, cy = orbit(p, 0.018, -1, 0.6)
    f = sample(N_D, U * 0.8 + (w1 - 0.5) * 0.55 + cx, V * 0.8 + (w2 - 0.5) * 0.55 + cy)
    f = f + 0.10 * sample(N_C, U * 1.6 + (w2 - 0.5) * 0.3, V * 1.6 + (w1 - 0.5) * 0.3)
    bands = (f * 9.0) % 1.0                                             # agate bands
    tone = 0.5 - 0.5 * np.cos(TAU * bands)
    tone = tone * (0.55 + 0.45 * np.sin(TAU * (f * 2.0 + 0.1)) ** 2)    # every few bands a darker belt
    img = ramp(tone, [(0, "#020806"), (0.3, "#052a1f"), (0.6, "#0c6a48"), (0.85, "#2fbf86"), (1, "#a9f5cf")]) * 0.92
    # Fine pale veins on the band edges, and a few gold ones where the stone was pressed hardest.
    gy, gx = np.gradient(f * 9.0)
    grad = np.sqrt(gx * gx + gy * gy) + 1e-4
    dist = np.abs(bands - 0.5) / grad                                   # px to the brightest line of a band
    vein = smooth(1.6, 0.2, dist) * smooth(0.02, 0.10, grad)
    img += vein[..., None] * rgb("#d8ffe9") * 0.22
    gold = smooth(1.9, 0.3, np.abs(((f * 3.0) % 1.0) - 0.5) / (grad / 3.0)) * smooth(0.52, 0.66, w1)
    img = img * (1 - 0.8 * gold[..., None]) + gold[..., None] * rgb("#f1cf7a")
    img += blur(gold, 5)[..., None] * rgb("#c79a3a") * 0.5
    # A polish highlight crossing the stone once per loop.
    sheen = np.exp(-(((U * 0.8 + V * 0.6) - (p * 2.6 - 0.8)) ** 2) * 28)
    img += sheen[..., None] * (0.10 + 0.5 * tone[..., None]) * rgb("#c8ffe6") * 0.55
    return finish(img, "#3fd49a")


# ---- 2. Serpent Scale: overlapping scales, thin-film colours rolling over them in a wave ----

def serpent_scale(p):
    sw = W / 5.5                       # scale width
    rh = sw * 0.52                     # row distance
    r = sw * 0.60                      # scale radius
    best = np.zeros((H, W, 5))         # d (0 centre .. 1 rim), dx, dy, cx, cy of the scale on top
    done = np.zeros((H, W), bool)
    row = np.floor(Y / rh).astype(int)
    for k in (-2, -1, 0):              # upper rows lie over lower rows: the first hit from above wins
        j = row + k
        off = np.where(j % 2 == 0, 0.0, 0.5)
        cx = (np.floor(X / sw - off + 0.5) + off) * sw
        cy = j * rh
        dx, dy = X - cx, Y - cy
        d = np.sqrt(dx * dx + dy * dy) / r
        hit = (d < 1) & ~done
        for i, val in enumerate((d, dx / r, dy / r, cx, cy)):
            best[..., i][hit] = val[hit]
        done |= hit
    d, dx, dy, cx, cy = (best[..., i] for i in range(5))
    su, sv = cx / H, cy / H
    rnd = (np.sin(cx * 12.9898 + cy * 78.233) * 43758.5453) % 1
    # The wave: runs up the cloak along a slightly bent front, twice per loop.
    front = sv * 1.6 + 0.35 * np.sin(TAU * (su * 1.3 + 0.15)) + p * 2
    lift = 0.5 + 0.5 * np.cos(TAU * front)
    lift = lift ** 3
    hue = (sv * 0.9 + su * 0.7 + rnd * 0.10 + dy * 0.10 - dx * 0.04 + p) % 1
    film = ramp(hue, [(0, "#3a1fd0"), (0.2, "#8a3cff"), (0.4, "#e23cc8"), (0.55, "#7a4cff"), (0.75, "#1fb8d8"),
                      (0.88, "#35e6c0"), (1, "#3a1fd0")])                              # indigo - violet - magenta - teal
    # Each scale: dark where it slips under the row above, a bright curved band near the tip, a centre ridge.
    body = smooth(-0.9, 0.9, dy) * (0.30 + 0.70 * smooth(0.0, 0.95, d))
    tip = np.exp(-((d - 0.80) ** 2) * 60) * smooth(0.0, 0.6, dy)
    ridge = np.exp(-(dx * dx) * 70) * smooth(-0.2, 0.7, dy) * 0.5
    rim = smooth(0.90, 1.0, d)
    lum = (0.10 + 0.34 * body) * (0.55 + 0.75 * lift) + (tip * (0.30 + 0.95 * lift)) + ridge * (0.10 + 0.35 * lift)
    img = film * lum[..., None]
    img += (tip * lift)[..., None] ** 2 * 0.55                           # white-hot edge on the lit scales
    img *= (1 - 0.85 * rim)[..., None]
    img = img * done[..., None] + 0.01
    img += blur(img, 7) * 0.45                                           # soft bloom
    return finish(img, "#a070ff")


# ---- 3. Isolines: a slowly shifting terrain drawn as contour lines travelling outwards ----

N_E, N_F = make_noise(31, 2, 3), make_noise(32, 3, 3)


def isolines(p):
    ax, ay = orbit(p, 0.03)
    bx, by = orbit(p, 0.025, -1, 0.3)
    hgt = 0.65 * sample(N_E, U * 0.95 + ax + 0.1, V * 0.95 + ay) + 0.35 * sample(N_F, U * 1.3 + bx, V * 1.3 + by + 0.5)
    level = hgt * 22.0 + p * 2                                           # the lines walk two steps per loop
    gy, gx = np.gradient(level)
    grad = np.sqrt(gx * gx + gy * gy) + 1e-4
    minor = np.abs((level % 1.0) - 0.5) / grad
    major = np.abs(((level / 2.0) % 1.0) - 0.5) / (grad / 2.0)
    line_minor = smooth(SS * 0.9, SS * 0.25, minor)
    line_major = smooth(SS * 1.5, SS * 0.5, major)
    img = ramp(hgt, [(0.15, "#02050c"), (0.5, "#06122a"), (0.85, "#0b2a4d")])
    step = np.floor(hgt * 22.0 / 2.0) % 2                                # faint terraces between major lines
    img *= (0.88 + 0.16 * step)[..., None]
    tint = ramp(hgt, [(0.2, "#2a6cff"), (0.5, "#28c6ff"), (0.8, "#b6fff4")])
    img += line_minor[..., None] * tint * 0.42
    img += line_major[..., None] * (tint * 0.75 + 0.25)
    img += blur(line_major, 5)[..., None] * tint * 0.55
    # A survey sweep: a soft bar of light crossing the map, brightening the lines under it.
    bar = np.exp(-(((V + U * 0.25) - (p * 1.5 - 0.2)) % 1.5 - 0.1) ** 2 * 90)
    img += (bar * (0.04 + 0.9 * line_minor + 0.6 * line_major))[..., None] * rgb("#d6fbff") * 0.6
    # Peak markers: small crosses on the summits, blinking in turn.
    for k, (mu, mv) in enumerate(((0.16, 0.22), (0.47, 0.44), (0.24, 0.71), (0.50, 0.88))):
        px, py = (U - mu) * H, (V - mv) * H
        cross = (np.exp(-px ** 2 / 1.5) * (np.abs(py) < 7) + np.exp(-py ** 2 / 1.5) * (np.abs(px) < 7))
        img += cross[..., None] * rgb("#eaffff") * (0.35 + 0.65 * max(0.0, math.sin(TAU * (p * 2 + k / 4))) ** 4)
    return finish(img, "#2aa8ff")


# ---- 4. Wine Silk: watered silk in deep red, folds wandering, the moire marks swimming ----

N_G, N_H, N_I = make_noise(41, 2, 3), make_noise(42, 2, 3), make_noise(43, 6, 3)


def wine_silk(p):
    ax, ay = orbit(p, 0.08)
    bx, by = orbit(p, 0.08, 1, 0.5)
    fa = sample(N_G, U * 0.7 + ax, V * 0.5 + ay)
    fb = sample(N_H, U * 0.7 + bx + 0.3, V * 0.5 + by + 0.6)
    # Folds: long soft ridges running down the cloak, leaning with the cloth.
    fold = U * 4.2 + V * 0.8 + (fa - 0.5) * 2.2 + p
    s = np.sin(TAU * fold)
    diffuse = 0.5 + 0.5 * s
    spec = (0.5 + 0.5 * np.sin(TAU * fold + 0.9)) ** 10
    # Watermarks: two thread layers a hair apart beat against each other.
    beat = np.cos(TAU * 7.0 * (fa - fb) + TAU * (V * 2.0 + p))
    water = smooth(-0.2, 0.9, beat)
    threads = 0.5 + 0.5 * np.sin(TAU * (V * FH / 2.0 + sample(N_I, U * 2, V * 2) * 0.8))
    tone = 0.10 + 0.50 * diffuse ** 1.6 + 0.22 * water * (0.35 + 0.65 * diffuse)
    tone *= 0.93 + 0.07 * threads
    img = ramp(tone, [(0, "#0a0104"), (0.25, "#3a0612"), (0.55, "#8e1126"), (0.8, "#d8324a"), (1, "#ff8f98")])
    img += (spec * (0.55 + 0.45 * water))[..., None] * rgb("#ffd5d0") * 0.5
    img += blur(spec, 6)[..., None] * rgb("#ff4a5e") * 0.22
    return finish(img, "#e2364e")


# ---- 5. Facets: a wall of triangles lighting up in waves ----

def facets(p):
    side = W / 7.0
    th = side * math.sqrt(3) / 2
    v = Y / th
    u = X / side - v * 0.5
    iu, iv = np.floor(u), np.floor(v)
    fu, fv = u - iu, v - iv
    up = (fu + fv) > 1.0
    # Barycentric distance to the nearest edge, and each triangle's centre.
    e = np.where(up, np.minimum(np.minimum(1 - fu, 1 - fv), fu + fv - 1), np.minimum(np.minimum(fu, fv), 1 - fu - fv))
    cu = iu + np.where(up, 2 / 3, 1 / 3)
    cv = iv + np.where(up, 2 / 3, 1 / 3)
    cx, cy = (cu + cv * 0.5) * side / H, cv * th / H
    rnd = (np.sin(iu * 127.1 + iv * 311.7 + up * 74.7) * 43758.5453) % 1
    rnd2 = (np.sin(iu * 269.5 + iv * 183.3 + up * 12.3) * 24634.6345) % 1
    # Two wave fronts: rings from a point low on the cloak, and a slower diagonal sweep the other way.
    ring = np.sqrt((cx - 0.31) ** 2 + (cy - 0.78) ** 2)
    w1 = (0.5 + 0.5 * np.cos(TAU * (ring * 2.6 - p * 2 + rnd * 0.12))) ** 5
    w2 = (0.5 + 0.5 * np.cos(TAU * (cx * 1.4 - cy * 1.1 + p + rnd2 * 0.15))) ** 8
    spark = np.maximum(0, np.sin(TAU * (p * (1 + np.floor(rnd2 * 3)) + rnd))) ** 24 * (rnd > 0.72)
    light = np.clip(0.85 * w1 + 0.45 * w2 + spark, 0, 1.3)
    # Each facet: its own dull shade, a gradient across it, a bevel towards the edges.
    lx, ly = fu - np.where(up, 2 / 3, 1 / 3), fv - np.where(up, 2 / 3, 1 / 3)
    slope = 0.5 + (lx * np.cos(TAU * rnd) + ly * np.sin(TAU * rnd)) * 0.9
    base = 0.05 + 0.09 * rnd + 0.05 * slope
    tone = base + light * (0.55 + 0.45 * slope)
    img = ramp(tone, [(0, "#060302"), (0.12, "#1d0d05"), (0.35, "#7a2c06"), (0.6, "#f07a12"), (0.85, "#ffc94a"), (1.1, "#fff3c4")])
    gap = smooth(0.035, 0.012, e)                                        # the dark joints
    bevel = smooth(0.11, 0.04, e) * (1 - gap)
    img = img * (1 - 0.45 * bevel[..., None]) + (bevel * light)[..., None] * rgb("#ffb347") * 0.35
    img *= (1 - 0.92 * gap)[..., None]
    img += blur(img * np.clip(light, 0, 1)[..., None], 8) * 0.55          # glow of the lit ones spills over the joints
    return finish(img, "#ff9a2e")


CLOAKS = {"malachite": malachite, "serpent_scale": serpent_scale, "isolines": isolines, "wine_silk": wine_silk,
          "facets": facets}


# ---- output ----

def face(fn, i):
    art = np.clip(fn(i / FRAMES), 0, 1)
    return Image.fromarray((art * 255 + 0.5).astype(np.uint8)).resize((FW, FH), Image.LANCZOS)


def to_texture(img):
    """The outside face -> 1024 x 512 cloak texture: outside, a dimmer mirrored inside, edges in its mean colour."""
    s = SCALE
    tex = Image.new("RGB", (64 * s, 32 * s), (0, 0, 0))
    edge = tuple(int(c) for c in np.asarray(img).reshape(-1, 3).mean(0) * 0.6)
    tex.paste(img, (1 * s, 1 * s))
    inside = Image.fromarray((np.asarray(img.transpose(Image.FLIP_LEFT_RIGHT), dtype=float) * 0.45).astype(np.uint8))
    tex.paste(inside, (12 * s, 1 * s))
    for box in ((1 * s, 0, 11 * s, 1 * s), (11 * s, 0, 21 * s, 1 * s), (0, 1 * s, 1 * s, 17 * s), (11 * s, 1 * s, 12 * s, 17 * s)):
        tex.paste(edge, box)
    return tex


def quantise(img):
    try:
        return img.quantize(colors=256, method=Image.Quantize.LIBIMAGEQUANT, dither=Image.Dither.FLOYDSTEINBERG)
    except (ValueError, OSError):
        return img.quantize(colors=256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.FLOYDSTEINBERG)


def render(name):
    faces = [face(CLOAKS[name], i) for i in range(FRAMES)]
    a, b, c = (np.asarray(faces[k], dtype=float) for k in (0, 1, FRAMES - 1))
    seam, step = np.abs(a - c).mean(), np.abs(a - b).mean()
    frames = [quantise(to_texture(f)) for f in faces]
    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{name}.gif"
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    big = [quantise(f.resize((FW * 2, FH * 2), Image.LANCZOS)) for f in faces]
    big[0].save(PREVIEW / f"{name}.gif", save_all=True, append_images=big[1:], duration=DELAY_MS, loop=0, disposal=1)
    print(f"{name}: {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KB, seam {seam:.2f} / step {step:.2f})")
    return faces


def contact_sheet(all_faces):
    gap, strip = 12, 8
    sw, sh = FW // 2, FH // 2
    cell_w = max(FW * 2, strip * (sw + 4) - 4)
    sheet = Image.new("RGB", (gap + len(all_faces) * (cell_w + gap), gap + FH * 2 + gap + sh + gap), (18, 18, 22))
    for k, faces in enumerate(all_faces.values()):
        x = gap + k * (cell_w + gap)
        sheet.paste(faces[0].resize((FW * 2, FH * 2), Image.LANCZOS), (x + (cell_w - FW * 2) // 2, gap))
        for i in range(strip):
            sheet.paste(faces[i * FRAMES // strip].resize((sw, sh), Image.LANCZOS), (x + i * (sw + 4), gap + FH * 2 + gap))
    sheet.save(PREVIEW / "contact_sheet_hd.png")
    print(f"contact sheet: {PREVIEW / 'contact_sheet_hd.png'}")


if __name__ == "__main__":
    args = sys.argv[1:]
    if args and args[0] == "--look":                                     # quick look: three frames side by side
        for name in args[1:]:
            out = Image.new("RGB", (3 * (FW * 2 + 8) + 8, FH * 2 + 16), (18, 18, 22))
            for k, i in enumerate((0, FRAMES // 3, 2 * FRAMES // 3)):
                out.paste(face(CLOAKS[name], i).resize((FW * 2, FH * 2), Image.LANCZOS), (8 + k * (FW * 2 + 8), 8))
            PREVIEW.mkdir(parents=True, exist_ok=True)
            out.save(PREVIEW / f"look_{name}.png")
    else:
        done = {name: render(name) for name in (args or CLOAKS)}
        if not args:
            contact_sheet(done)
