#!/usr/bin/env python3
"""Renders the vanilla-style cloaks: low resolution like a classic cape, one bold emblem on a plain field.

    python3 tools/cosmetics/scenery/make_vanilla_cloaks.py [name ...]     (all when none given)

The outside is 20 x 32 pixels (twice the vanilla cape density); the emblem itself is drawn in vanilla-size
pixels (2 x 2). Each cloak: a dark field in three dithered tones, a one-pixel frame, a trim band at the hem,
the emblem with a one-pixel drop shadow, a soft glow that breathes, and a small animation of its own.
Written to server/cosmetics-seed/capes/<name>.gif (1024 x 512, NEAREST), previews in build/cape-previews/scenery/.
"""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import pixkit  # noqa: E402

ROOT = HERE.parents[2]
OUT = ROOT / "server/cosmetics-seed/capes"
PREVIEW = ROOT / "build/cape-previews/scenery"
W, H = 20, 32
FRAMES = 96
DELAY_MS = 60
TAU = math.tau
BAY = pixkit.BAYER
YY, XX = np.mgrid[0:H, 0:W]


def hx(h):
    return np.array(pixkit.col(h), float)


def grid(rows, pal, k=2):
    """ASCII emblem -> (rgb, mask), every cell k x k pixels."""
    a = np.zeros((len(rows) * k, len(rows[0]) * k, 3))
    m = np.zeros(a.shape[:2], bool)
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            if ch != ".":
                a[y * k:(y + 1) * k, x * k:(x + 1) * k] = hx(pal[ch])
                m[y * k:(y + 1) * k, x * k:(x + 1) * k] = True
    return a, m


def field(cfg):
    bg = np.array([hx(c) for c in cfg["bg"]])
    v = np.clip(YY / (H - 1) * 2.2 + BAY[YY % 4, XX % 4] - 0.5, 0, 2).astype(int)
    return bg[v]


def glow(img, cx, cy, colour, radius, strength):
    r = np.hypot(XX - cx, (YY - cy) * 0.9)
    g = (np.clip(1 - r / radius, 0, 1) ** 1.6 * strength)[..., None]
    return img * (1 - g * 0.6) + hx(colour) * g * 0.6


def stamp(img, sym, m, x0, y0, gain=1.0, shadow=True):
    sh, sw = m.shape
    full = np.zeros((H, W), bool)
    full[y0:y0 + sh, x0:x0 + sw] = m
    if shadow:
        sm = np.zeros((H, W), bool)
        sm[y0 + 1:y0 + sh + 1, x0 + 1:x0 + sw + 1] = m[:H - y0 - 1, :W - x0 - 1]
        img[sm & ~full] *= 0.45
    reg = img[y0:y0 + sh, x0:x0 + sw]
    reg[m] = np.clip(sym[m] * gain, 0, 255)
    return full


def trim(img, cfg, t):
    """Hem band (a zigzag in two tones) and the frame."""
    b0, b1 = hx(cfg["band"][0]), hx(cfg["band"][1])
    for y in range(26, 31):
        for x in range(1, W - 1):
            zig = (x + (0, 1, 2, 1, 0)[y - 26]) % 4 < 2
            img[y, x] = b1 if (y == 26 or (zig and y < 30)) else b0
    img[25] *= 0.6
    edge = b0 * 0.55
    img[0, :] = edge; img[-1, :] = edge; img[:, 0] = edge; img[:, -1] = edge
    return img


def motes(img, t, colour, n, seed, down=False):
    """Soft specks drifting through the field (they fade in and out; sub-pixel, blended)."""
    rng = np.random.default_rng(seed)
    acc = np.zeros((H, W))
    for _ in range(n):
        x0, ph, sp = rng.uniform(2.5, W - 3.5), rng.random(), rng.integers(1, 3)
        u = (t * sp + ph) % 1
        py = (3.5 + u * 21) if down else (24.5 - u * 21)
        px = x0 + 1.2 * math.sin(TAU * (u + ph))
        a = math.sin(math.pi * u) ** 2 * 0.9
        ix, iy = int(px), int(py)
        fx, fy = px - ix, py - iy
        for dy, wy in ((0, 1 - fy), (1, fy)):
            for dx, wx in ((0, 1 - fx), (1, fx)):
                if 1 <= iy + dy < 25 and 1 <= ix + dx < W - 1:
                    acc[iy + dy, ix + dx] += a * wx * wy
    acc = np.clip(acc, 0, 1)[..., None]
    return img * (1 - acc) + hx(colour) * acc


# ---- the five cloaks ----

def compass(t, f):
    cfg = dict(bg=["#060a1c", "#0a1230", "#101c46"], band=["#1c2f78", "#3556c0"])
    sym, m = grid(["...y...", "...y...", "..yyo..", "yyywooo", "..yoo..", "...o...", "...o..."],
                  {"y": "#ffe27a", "o": "#d99a1e", "w": "#fff8dc"})
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 9.5, 13.5, "#ffd24a", 9 + 1.5 * pulse, 0.28 + 0.26 * pulse)
    img = motes(img, t, "#ffe9a0", 7, 3)
    x0, y0 = 3, 7
    full = stamp(img, sym, m, x0, y0, 1 + 0.08 * pulse)
    # small diagonal points between the arms (fine pixels) and a shimmer that sweeps the star once a loop
    for dx, dy in ((-3, -3), (3, -3), (-3, 3), (3, 3)):
        img[13 + dy + (dy > 0), 9 + dx + (dx > 0)] = hx("#b07a18")
    s = -6 + (t * 2 % 1) * 46
    band = full & (np.abs(XX + YY - s) < 1.6)
    img[band] = hx("#ffffff")
    return trim(img, cfg, t)


FLAMES = [
    ["..o...", "..oo..", ".ooo..", ".oyoo.", "ooyyo.", "oyywoo", "oyywyo", ".oyyo."],
    ["...o..", "..oo..", "..ooo.", ".ooyo.", ".oyyoo", "ooywyo", "oywyyo", ".oyyo."],
    ["......", "..o...", ".ooo..", ".oyo..", "ooyyo.", "oywyoo", "oyywyo", ".oyyo."],
]


def ember(t, f):
    cfg = dict(bg=["#120606", "#200a08", "#32100a"], band=["#6a1e0c", "#c2481a"])
    k = (f // 6) % 4
    sym, m = grid(FLAMES[(0, 1, 0, 2)[k]], {"o": "#f0541e", "y": "#ffb02e", "w": "#fff2a8"})
    pulse = 0.5 + 0.5 * math.sin(TAU * t * 4) * 0.6 + 0.2 * ((0, 1, 0, 1)[k])
    img = glow(field(cfg), 9.5, 15, "#ff7a1e", 9.5 + 1.2 * pulse, 0.3 + 0.24 * pulse)
    img = motes(img, t, "#ffc24a", 10, 8)
    stamp(img, sym, m, 4, 6, 1 + 0.06 * pulse)
    return trim(img, cfg, t)


def tide(t, f):
    cfg = dict(bg=["#04121c", "#06202e", "#0a3040"], band=["#0e4a6a", "#1c8ab0"])
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 13.5, 6.5, "#bff4ff", 7 + pulse, 0.22 + 0.2 * pulse)
    # a low sun/moon disc over the water
    disc, dm = grid([".ww.", "wwww", "wwwl", ".ll."], {"w": "#f2fdff", "l": "#a8dcee"})
    stamp(img, disc, dm, 10, 3, 1.0)
    # the swell: one wave profile, eight cells long, rolling one cell at a time
    prof = [0, 1, 2, 3, 3, 1, 0, 0]
    shift_ = (f * 8) // FRAMES
    cols = {"w": hx("#f2fdff"), "l": hx("#6fd0e6"), "m": hx("#2496b8"), "d": hx("#0f5f80")}
    for cx in range(-1, 10):
        hgt = prof[(cx + shift_) % 8]
        hgt2 = prof[(cx + shift_ + 3) % 8]
        for k in range(hgt + 3):
            y0 = 24 - (k + 1) * 2
            c = cols["w"] if k == hgt + 2 else (cols["l"] if k == hgt + 1 else (cols["m"] if k >= 2 else cols["d"]))
            x0 = 1 + cx * 2
            img[y0:y0 + 2, max(1, x0):max(1, min(W - 1, x0 + 2))] = c
        if hgt2 >= 3:                                     # a second, nearer crest
            x0 = 1 + cx * 2
            img[22:24, max(1, x0):max(1, min(W - 1, x0 + 2))] = cols["l"]
    img[24] = cols["d"]
    # glints on the water (fine pixels)
    for i in range(5):
        if (f // 8 + i * 3) % 5 < 2:
            img[20 + i % 3 * 2 - 1, 3 + i * 3] = hx("#f2fdff")
    return trim(img, cfg, t)


def crescent(t, f):
    cfg = dict(bg=["#0a0618", "#140c2c", "#201446"], band=["#3a2478", "#6a4ac8"])
    sym, m = grid(["..yyy..", ".yyy...", "yyy....", "yyl....", "yyl....", "yyyl...", ".yyyll.", "..yyy.."],
                  {"y": "#fff3c8", "l": "#d8c08a"})
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 9, 13.5, "#c8b4ff", 10 + 1.5 * pulse, 0.3 + 0.28 * pulse)
    img = motes(img, t, "#d8ccff", 6, 12, down=True)
    stamp(img, sym, m, 3, 6, 1 + 0.06 * pulse)
    # stars: each one swells to a small cross on its own beat
    for i, (x, y) in enumerate(((14, 8), (15, 15), (12, 19), (5, 23), (16, 4))):
        u = (t * 2 + i * 0.23) % 1
        b = math.sin(math.pi * min(1.0, u / 0.35)) if u < 0.35 else 0.0
        img[y, x] = hx("#fff8e0") * (0.55 + 0.45 * b) + img[y, x] * (0.45 - 0.45 * b)
        if b > 0.5 and i != 3:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                img[y + dy, x + dx] = img[y + dy, x + dx] * 0.45 + hx("#c8b4ff") * 0.55
    return trim(img, cfg, t)


def summit(t, f):
    cfg = dict(bg=["#04100f", "#081c1a", "#0d2a26"], band=["#1f5a4a", "#3aa07a"])
    sym, m = grid(["...ww...", "...ww...", "..wwww..", "..wgdw..", ".wggddd.", ".ggggdd.", "ggggdddd", "gggggddd"],
                  {"w": "#f4fbff", "g": "#9fb4c0", "d": "#5a6e7c"})
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 9.5, 12, "#bfeee0", 9.5 + 1.5 * pulse, 0.24 + 0.24 * pulse)
    img = motes(img, t, "#eafff8", 9, 17, down=True)                 # snow drifting down
    x0, y0 = 2, 6
    full = stamp(img, sym, m, x0, y0, 1 + 0.05 * pulse)
    # fine-pixel touches: snow tongues running down, scree on the shaded face
    for x, y in ((6, 14), (9, 14), (13, 14), (8, 15)):
        img[y, x] = hx("#f4fbff")
    for x, y in ((12, 17), (14, 19), (13, 21), (16, 20)):
        img[y, x] = hx("#46586a")
    for x, y in ((5, 18), (4, 20), (7, 20)):
        img[y, x] = hx("#c9d8e0")
    # a glint runs down the snow cap once a loop
    s = 6 + ((t * 2) % 1) * 30
    img[full & (YY < 13) & (np.abs(XX * 0.6 + YY - s) < 1.0)] = hx("#ffffff")
    # two thin cloud bars slide across in front of the mountain and wrap
    for i, (yc, ln, sp) in enumerate(((16, 5, 1), (19, 4, 2))):
        xh = (int(round(t * 26 * sp)) + i * 11) % 26 - 4
        for x in range(xh, xh + ln):
            if 1 <= x < W - 1:
                img[yc, x] = img[yc, x] * 0.25 + hx("#eaf6ff") * 0.75
                if xh < x < xh + ln - 1:
                    img[yc - 1, x] = img[yc - 1, x] * 0.55 + hx("#eaf6ff") * 0.45
    return trim(img, cfg, t)


def sweep(img, full, t, turns=2, slope=1.0):
    """A white glint that crosses the emblem."""
    s_ = -6 + ((t * turns) % 1) * 46
    img[full & (np.abs(XX * slope + YY - s_) < 1.3)] = hx("#ffffff")


def anchor(t, f):
    cfg = dict(bg=["#08080f", "#10101c", "#1a1a2c"], band=["#3a3f66", "#6a72a8"])
    sym, m = grid(["..ooo..", "..o.o..", "..ooo..", ".wwwww.", "...w...", "w..w..w", "ww.w.ww", ".wwwww."],
                  {"o": "#a8b8d0", "w": "#e4ecf6"})
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 9.5, 14, "#a8c0ff", 9.5 + 1.5 * pulse, 0.22 + 0.24 * pulse)
    img = motes(img, t, "#cfe0ff", 9, 41)                              # bubbles rising
    x0 = 3 + int(round(0.9 * math.sin(TAU * t)))                       # it hangs and swings one pixel either way
    full = stamp(img, sym, m, x0, 6, 1 + 0.05 * pulse)
    for dx, dy in ((0, 17), (13, 17)):                                 # darker flukes' undersides (fine pixels)
        img[dy + 6 - 6 + 0, min(W - 2, x0 + dx)] = hx("#8fa0bc")
    for y in range(1, 6):                                              # the chain it hangs from
        img[y, x0 + 6 + (y % 2)] = hx("#8fa0bc")
    sweep(img, full, t)
    return trim(img, cfg, t)


def key(t, f):
    cfg = dict(bg=["#120510", "#200a1a", "#321026"], band=["#6a1e4a", "#b03a78"])
    sym, m = grid([".ggg.", "g...g", "g...g", ".ggg.", "..g..", "..g..", "..gd.", "..g..", "..gd."],
                  {"g": "#ffc890", "d": "#c8824a"})
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 9.5, 9, "#ff9ac0", 8.5 + 1.5 * pulse, 0.26 + 0.26 * pulse)
    img = motes(img, t, "#ffd0e4", 7, 52, down=True)
    y0 = 4 + int(round(0.9 * math.sin(TAU * t * 2)))                   # floats up and down
    full = stamp(img, sym, m, 5, y0, 1 + 0.06 * pulse)
    for x, y in ((6, 1), (13, 1), (7, 6), (12, 6)):                    # fine pixels: the bow's inner shade
        img[y0 + y, x] = hx("#c8824a")
    sweep(img, full, t)
    # a sparkle at the bow that opens into a cross on its beat
    u = (t * 2 + 0.3) % 1
    if u < 0.3:
        b = math.sin(math.pi * u / 0.3)
        img[y0 + 1, 15] = hx("#ffffff")
        if b > 0.5:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                img[y0 + 1 + dy, 15 + dx] = img[y0 + 1 + dy, 15 + dx] * 0.4 + hx("#ffd0e4") * 0.6
    return trim(img, cfg, t)


def leaf(t, f):
    cfg = dict(bg=["#0a0a04", "#141408", "#20200c"], band=["#4a3a14", "#8a6e24"])
    lean = (0, 1, 0, -1)[(f // 12) % 4]
    sym, m = grid(["....llll", "..llLLLl", ".lLLLLsl", ".lLLLsLl", "lLLLsLLl", "lLLsLLl.", "lLsLll..", "ssll...."],
                  {"l": "#3f9a34", "L": "#a8f070", "s": "#2f7a2c"})
    pulse = 0.5 - 0.5 * math.cos(TAU * t)
    img = glow(field(cfg), 9.5, 13, "#c8ff8a", 9.5 + 1.5 * pulse, 0.24 + 0.24 * pulse)
    img = motes(img, t, "#e8ffb0", 9, 63)
    x0, y0 = 2, 5
    x0 += lean                                                         # the whole leaf rocks one pixel either way
    full = stamp(img, sym, m, x0, y0, 1 + 0.06 * pulse)
    for k in range(3):                                                 # side veins, fine pixels
        img[y0 + 4 + k * 3, x0 + 9 - k * 2] = hx("#3f9a34")
        img[y0 + 8 + k * 2, x0 + 13 - k * 3] = hx("#3f9a34")
    # a dew drop runs down the midrib and falls from the stalk
    u = (t * 2) % 1
    if u < 0.6:
        k = u / 0.6
        img[int(round(y0 + 5 + k * 9)), int(round(x0 + 12 - k * 9))] = hx("#ffffff")
    elif u < 0.9:
        img[min(24, y0 + 16 + int((u - 0.6) / 0.3 * 7)), x0 + 1] = hx("#d8fff0")
    return trim(img, cfg, t)


CLOAKS = {"classic_compass": compass, "classic_ember": ember, "classic_tide": tide, "classic_crescent": crescent, "classic_summit": summit,
          "classic_anchor": anchor, "classic_key": key, "classic_leaf": leaf}


def render(name):
    fn = CLOAKS[name]
    faces = [np.clip(fn(f / FRAMES, f), 0, 255).astype(np.uint8) for f in range(FRAMES)]
    tex = [pixkit.to_texture(a, 2) for a in faces]                        # 128 x 64
    strip = Image.fromarray(np.concatenate(tex, axis=0))
    try:
        q = strip.quantize(colors=256, method=Image.Quantize.LIBIMAGEQUANT, dither=Image.Dither.NONE)
    except Exception:
        q = strip.quantize(colors=256, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
    th = tex[0].shape[0]
    ims = [q.crop((0, i * th, q.width, (i + 1) * th)).resize((1024, 512), Image.NEAREST) for i in range(FRAMES)]
    OUT.mkdir(parents=True, exist_ok=True)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{name}.gif"
    ims[0].save(path, save_all=True, append_images=ims[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    prev = [im.crop((16, 16, 176, 272)).resize((240, 384), Image.NEAREST) for im in ims]
    prev[0].save(PREVIEW / f"{name}.gif", save_all=True, append_images=prev[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    seam = np.abs(faces[0].astype(int) - faces[-1].astype(int)).mean()
    print(f"{name}: {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KB, seam {seam:.2f})")
    return [np.asarray(p.convert("RGB")) for p in prev]


def contact(done):
    pad = 10
    names = list(done)
    fw, fh = 240, 384
    sw, sh = 120, 192
    width = max(len(names) * (fw + pad) + pad, 10 * (sw + 6) + 2 * pad)
    sheet = np.full((fh + 2 * pad + len(names) * (sh + pad) + pad, width, 3), 22, np.uint8)
    for i, n in enumerate(names):
        sheet[pad:pad + fh, pad + i * (fw + pad):pad + i * (fw + pad) + fw] = done[n][0]
    for i, n in enumerate(names):
        y = fh + 2 * pad + i * (sh + pad)
        for j in range(10):
            sheet[y:y + sh, pad + j * (sw + 6):pad + j * (sw + 6) + sw] = done[n][j * FRAMES // 10][::2, ::2]
    path = PREVIEW / "contact_sheet_vanilla.png"
    Image.fromarray(sheet).save(path)
    print("contact sheet:", path)


if __name__ == "__main__":
    args = sys.argv[1:]
    done = {n: render(n) for n in (args or CLOAKS)}
    if not args:
        contact(done)
