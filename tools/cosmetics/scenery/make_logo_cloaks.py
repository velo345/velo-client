#!/usr/bin/env python3
"""Renders the Velo logo cloaks with pixel-art backgrounds.

    python3 tools/cosmetics/scenery/make_logo_cloaks.py [name ...]     (all when none given)

The background is pixel art (80 x 128 art pixels on the outside, 2 x 2 texels each, like the scenery
cloaks). The logo is the real art (Logo.png) at texture resolution - never pixelated or redrawn - but
recoloured per cloak: its own light and shade are kept and mapped onto a ramp taken from that background's
palette, with a matching glow and contact shadow. Each background is built around the logo (a ring that
orbits it, curtains above and below, a floor that mirrors it), and some elements pass in front of it.
Written to server/cosmetics-seed/capes/<name>.gif (1024 x 512), previews in build/cape-previews/scenery/.
"""
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from pixkit import *  # noqa: E402,F401
import pixkit  # noqa: E402

ROOT = HERE.parents[2]
OUT = ROOT / "server/cosmetics-seed/capes"
PREVIEW = ROOT / "build/cape-previews/scenery"
FRAMES = 96
DELAY_MS = 60
TS = pixkit.UNIT * pixkit.TEX_SCALE      # texels per cloak pixel (16)
FACE_W, FACE_H = 10 * TS, 16 * TS        # the outside in texels (160 x 256)
LOGO_W = 92


# ---- backgrounds (pixel art, calm) ----

def bg_stars():
    P = Pal(n0="#06081a", n1="#0a0e2a", n2="#10173d", neb="#1a1650", neb2="#2a1c5c", s0="#3a4278", s1="#8f98cc", s2="#ffffff")
    base = Canvas(P.n0)
    base.bands([(0, P.n0), (46, P.n1), (92, P.n2)])
    blob = ell(40, 64, 30, 40)

    def frame(t, f):
        cv = base.copy()
        r = int(round(1.5 * wave(t, 1)))
        cv.fill(ell(52, 40, 22 + r, 16 + r) & sparse(), P.neb)
        cv.fill(ell(26, 92, 24 - r, 14 - r) & sparse(1), P.neb)
        cv.fill(ell(54, 40, 12 + r, 8 + r) & checker(), P.neb)
        cv.fill(ell(24, 94, 12 - r, 6 - r) & checker(), P.neb2)
        stars(cv, f, 90, (0, 0, 79, 127), (P.s0, P.s1, P.s2), 5)
        front = np.zeros((H, W, 4), np.uint8)
        ocx, ocy, orx, ory = 39.5, 57.0, 33.0, 9.0                 # an orbit round the logo, tilted
        for i in range(160):
            a = TAU * i / 160
            x = int(round(ocx + orx * math.cos(a))); y = int(round(ocy + ory * math.sin(a) - 0.22 * orx * math.cos(a)))
            if (i // 2) % 2 and 0 <= x < W:
                if math.sin(a) > 0:
                    front[y, x] = (*P.s1, 255)
                else:
                    cv.px(x, y, P.s0)
        a = TAU * t
        px_, py_ = ocx + orx * math.cos(a), ocy + ory * math.sin(a) - 0.22 * orx * math.cos(a)
        moon = ell(px_, py_, 3.2)
        if math.sin(a) > 0:
            front[moon] = (*P.s1, 255); front[moon & ~shift(moon, -1, 1)] = (*P.s2, 255); front[moon & ~shift(moon, 2, -2)] = (*P.s0, 255)
        else:
            cv.fill(moon, P.s1); cv.fill(moon & ~shift(moon, -1, 1), P.s2); cv.fill(moon & ~shift(moon, 2, -2), P.s0)
        for k0, (x0, y0, dx, dy) in ((0.15, (70, 6, -26, 12)), (0.65, (6, 100, 22, 9))):
            k = (t - k0) / 0.1
            if 0 <= k < 1:
                x, y = int(x0 + dx * k), int(y0 + dy * k)
                sx = 1 if dx < 0 else -1
                for i, c in enumerate((P.s2, P.s1, P.s0, P.neb2)):
                    cv.px(x + sx * i * 2, y - i, c); cv.px(x + sx * (i * 2 + 1), y - i, c)
        return cv.a, front
    return frame, dict(ramp=["#080c2a", "#1c2a78", "#3a56c8", "#6f96f4", "#b4d2ff", "#f4faff"], glow="#6f96f4")


def bg_rain():
    P = Pal(b0="#0b0610", b1="#120816", r0="#220a1a", r1="#451027", r2="#7d1530", r3="#c51f3a", r4="#ff4658", w="#ffd0d4")
    ramp = [P.w, P.r4, P.r3, P.r2, P.r2, P.r1, P.r1, P.r0, P.r0]
    base = Canvas(P.b0)
    base.fill((Y % 4 == 3) | (X % 4 == 3), P.b1)

    def frame(t, f):
        cv = base.copy()
        rows = H // 4
        for cx in range(W // 4):
            if hashf(cx, 1) < 0.25:
                continue
            sp = 1 + hashi(2, cx, 2)
            head = (hashi(rows, cx, 3) + (f * sp * rows) // FRAMES) % rows
            for k, c in enumerate(ramp):
                r = (head - k) % rows
                if k == 0 and hashf(cx, 4) < 0.5:
                    c = P.r4
                cv.fill(rect(cx * 4, r * 4, cx * 4 + 2, r * 4 + 2), c)
        return cv.a
    return frame, dict(ramp=["#220a1a", "#5a1028", "#a81a36", "#e8303f", "#ff6a70", "#ffd0d4"], glow="#ff4658")


def bg_aurora():
    P = Pal(n0="#050a18", n1="#081226", n2="#0c1c34", a0="#0e3a44", a1="#14655e", a2="#2aa07a", a3="#7fe0a8",
            v0="#221a4a", v1="#3a2a78", v2="#5c44a8", v3="#9a84e0", s0="#33456e", s1="#8fa6d0", s2="#f0f8ff")
    base = Canvas(P.n0)
    base.bands([(0, P.n0), (50, P.n1), (96, P.n2)])

    def curtain(cv, t, y_base, amp, ph, cols, height, seed):
        for x in range(W):
            y0 = y_base + amp * math.sin(TAU * (x / 61.0 + ph + 0.1 * wave(t, 1, ph))) + 2.0 * math.sin(TAU * (x / 19.0 - t + ph))
            y0 = int(round(y0))
            ray = 0.5 + 0.3 * math.sin(TAU * (x / 9.0 + hashf(seed, x // 3) + t * 2)) + 0.4 * hashf(seed, x // 2, 3)
            hgt = int(height * (0.55 + 0.45 * ray))
            for k in range(hgt):
                u = k / hgt
                y = y0 - k
                if u < 0.07:
                    c = cols[3]
                elif u < 0.25:
                    c = cols[2]
                elif u < 0.55:
                    c = cols[1] if (u < 0.45 or (x + y) % 2) else cols[0]
                else:
                    if u > 0.8 and (x + y) % 2:
                        continue
                    c = cols[0]
                cv.px(x, y, c)

    def frame(t, f):
        cv = base.copy()
        stars(cv, f, 50, (0, 0, 79, 127), (P.s0, P.s1, P.s2), 9)
        curtain(cv, t, 34, 5, 0.4, (P.v0, P.v1, P.v2, P.v3), 28, 2)
        curtain(cv, t, 108, 6, 0.0, (P.a0, P.a1, P.a2, P.a3), 30, 1)
        return cv.a
    return frame, dict(ramp=["#06281f", "#0f5148", "#1f8a6c", "#44c890", "#9af0c0", "#f0fff6"], glow="#44c890")


def bg_embers():
    P = Pal(k0="#0a0608", k1="#140a0c", k2="#22100e", k3="#3a1610", k4="#5c2010", e0="#8a2c10", e1="#d4521a", e2="#ff9a2a", e3="#ffe07a")
    base = Canvas(P.k0)
    base.bands([(0, P.k0), (40, P.k1), (78, P.k2), (104, P.k3), (120, P.k4)])

    def frame(t, f):
        cv = base.copy()
        for x in range(W):                                  # low glow licking up at the hem
            hgt = int(round(3 + 2 * math.sin(TAU * (x / 16.0 + t)) + 2 * math.sin(TAU * (x / 7.0 - 2 * t)) + 2 * hashf(x // 2, f // 6 % 8)))
            cv.v(x, H - hgt, H - 1, P.e0)
            if hgt > 4:
                cv.v(x, H - hgt + 3, H - 1, P.e1)
        for i in range(46):
            sp = 1 + i % 2
            life = (t * sp + hashf(i, 1)) % 1.0
            x = hashi(W, i, 2) + int(round(3 * math.sin(TAU * (life * 2 + hashf(i, 3)))))
            y = H - 4 - int(round(life * (H + 4) * (0.6 + 0.4 * hashf(i, 4))))
            c = P.e3 if life < 0.2 else (P.e2 if life < 0.45 else (P.e1 if life < 0.7 else P.e0))
            cv.px(x, y, c)
            if i % 5 == 0 and life < 0.45:
                cv.px(x + 1, y, c); cv.px(x, y + 1, P.e1); cv.px(x + 1, y + 1, P.e1)
        front = np.zeros((H, W, 4), np.uint8)                 # a few near embers cross in front of the logo
        for i in range(7):
            life = (t + hashf(i, 31)) % 1.0
            x = 16 + hashi(48, i, 32) + int(round(3 * math.sin(TAU * (life * 2 + hashf(i, 33)))))
            y = H - 4 - int(round(life * (H + 4)))
            if 0 <= y < H - 1 and 0 <= x < W - 1:
                c = P.e3 if life < 0.5 else P.e2
                front[y, x] = (*c, 255); front[y, x + 1] = (*c, 255); front[y + 1, x] = (*P.e1, 255)
        return cv.a, front
    return frame, dict(ramp=["#2a0c06", "#7a2408", "#c8500e", "#ff8f1e", "#ffc94a", "#fff6c8"], glow="#ff8f1e")


def bg_grid():
    P = Pal(p0="#08061a", p1="#0e0a26", p2="#160e36", g0="#2a1048", g1="#5a1658", g2="#a81e5e", g3="#ff3b6a", h="#ffb0c0", s0="#3a3070", s1="#9088d0")
    base = Canvas(P.p0)
    base.bands([(0, P.p0), (36, P.p1), (62, P.p2)], y1=84)
    base.fill((Y < 84) & (Y % 2 == 1) & (Y > 40), P.p1)
    HZ = 84

    def frame(t, f):
        cv = base.copy()
        stars(cv, f, 30, (0, 0, 79, 76), (P.s0, P.s1, P.s1), 13)
        pulse = wave(t, 2)
        cv.fill(rect(0, HZ, W - 1, H - 1), P.p0)
        for k in range(-8, 9):                              # lines running to the vanishing point
            for y in range(HZ, H):
                u = (y - HZ) / (H - HZ)
                x = int(round(39.5 + k * (3 + u * 30)))
                if 0 <= x < W:
                    cv.px(x, y, P.g1 if u < 0.3 else P.g2)
        n = 7
        for k in range(n):                                  # cross lines rolling towards us
            u = ((k + t * 2) % n) / n
            y = HZ + int(round((u ** 2.2) * (H - HZ)))
            c = P.g1 if u < 0.35 else (P.g2 if u < 0.7 or pulse < 0 else P.g3)
            cv.h(0, W - 1, y, c)
        cv.h(0, W - 1, HZ, P.g3 if pulse > 0 else P.g2)
        cv.h(0, W - 1, HZ - 1, P.g1); cv.fill((Y == HZ - 2) & checker(), P.g0)
        cv.h(24, 55, HZ, P.h if pulse > 0.5 else P.g3)
        return cv.a
    return frame, dict(ramp=["#1c0830", "#5a1658", "#a81e6e", "#ff3b8a", "#ff8ab8", "#ffe0ee"], glow="#ff3b8a", cy=120, reflect=168)


CLOAKS = {
    "velo_starfield": bg_stars, "velo_pixel_rain": bg_rain, "velo_aurora": bg_aurora,
    "velo_embers": bg_embers, "velo_grid": bg_grid,
}


# ---- logo ----

def logo_layers(cfg):
    """The logo at texture resolution on the outside face, recoloured: its own light and shade (luminance)
    mapped onto the cloak's ramp (outline, shade, side, mid, light, highlight)."""
    logo = Image.open(ROOT / "Logo.png").convert("RGBA")
    logo = logo.crop(logo.getbbox())
    h = round(LOGO_W * logo.height / logo.width)
    a = np.asarray(logo.resize((LOGO_W * 3, h * 3), Image.LANCZOS)).astype(np.float32) / 255
    lum = (a[..., :3] * [0.3, 0.55, 0.15]).sum(-1)
    m = a[..., 3] > 0.5
    lo, hi = np.percentile(lum[m], 1), np.percentile(lum[m], 99)
    # the mark has two tones (lit and shaded halves): they take the ramp's mid and light, not its two ends
    v = 0.5 + 0.34 * np.clip((lum - lo) / max(hi - lo, 1e-6), 0, 1)
    ramp = np.array([pixkit.col(c) for c in cfg["ramp"]], np.float32) / 255
    idx = v * (len(ramp) - 1)
    i0 = np.clip(np.floor(idx).astype(int), 0, len(ramp) - 2)
    fr = (idx - i0)[..., None]
    a[..., :3] = ramp[i0] * (1 - fr) + ramp[i0 + 1] * fr
    logo = Image.fromarray((a * 255).astype(np.uint8), "RGBA").resize((LOGO_W, h), Image.LANCZOS)
    face = Image.new("RGBA", (FACE_W, FACE_H), (0, 0, 0, 0))
    face.paste(logo, ((FACE_W - LOGO_W) // 2, cfg.get("cy", 112) - h // 2))
    a = np.asarray(face, np.float32) / 255
    alpha = face.getchannel("A")
    blur = lambda r: np.asarray(alpha.filter(ImageFilter.GaussianBlur(r)), np.float32) / 255
    seat = np.roll(np.roll(blur(3.5), 5, axis=0), 4, axis=1)          # contact shadow, down and to the right
    rim = np.clip(blur(1.6) * 1.6, 0, 1)                              # a dark keyline in the ramp's darkest tone
    return dict(rgb=a[..., :3], alpha=a[..., 3], seat=seat, rim=rim, near=blur(6), far=blur(16),
                glow=np.array(pixkit.col(cfg["glow"]), np.float32) / 255, dark=ramp[0], reflect=cfg.get("reflect"))


def compose(tex, L, t, front=None):
    """Lays the logo into the outside face of a 1024 x 512 texture (float 0..1)."""
    y0 = x0 = TS
    face = tex[y0:y0 + FACE_H, x0:x0 + FACE_W]
    pulse = 0.5 + 0.5 * math.sin(math.tau * t)
    if L["reflect"]:                                                   # mirrored in the floor: squashed, rippling
        wy = L["reflect"]
        for y in range(wy + 2, FACE_H):
            sy = wy - (y - wy) * 2
            if sy < 0:
                break
            off = int(round(3 * math.sin(y / 5.0 + math.tau * t * 2))) * 2
            ra = np.roll(L["alpha"][sy], off) * 0.34 * (1 if (y // 2) % 2 else 0.6)
            face[y] = face[y] * (1 - ra[:, None]) + np.roll(L["rgb"][sy], off, axis=0) * ra[:, None]
    face *= (1 - 0.6 * L["seat"])[..., None]
    face += (L["near"][..., None] * (0.16 + 0.12 * pulse) + L["far"][..., None] * (0.18 + 0.12 * pulse)) * L["glow"]
    face[:] = face * (1 - L["rim"][..., None] * 0.85) + L["dark"] * L["rim"][..., None] * 0.85
    lit = L["rgb"] * (1.0 + 0.07 * pulse)
    face[:] = face * (1 - L["alpha"][..., None]) + np.clip(lit, 0, 1) * L["alpha"][..., None]
    if front is not None:
        big = np.repeat(np.repeat(front, pixkit.TEX_SCALE, axis=0), pixkit.TEX_SCALE, axis=1).astype(np.float32) / 255
        face[:] = face * (1 - big[..., 3:]) + big[..., :3] * big[..., 3:]
    return tex


def quantise(frames, exact):
    """One palette for the whole loop: the background's own colours stay exact, the rest goes to the logo
    and its glow. No dither, so the pixel art stays flat."""
    sample = np.concatenate([frames[i][TS:TS + FACE_H, TS:TS + FACE_W].reshape(-1, 3) for i in (0, len(frames) // 4, len(frames) // 2, 3 * len(frames) // 4)])
    exact = np.unique(np.concatenate(exact), axis=0)
    room = 256 - len(exact)
    try:
        q = Image.fromarray(sample.reshape(-1, FACE_W, 3)).quantize(colors=room, method=Image.Quantize.LIBIMAGEQUANT, dither=Image.Dither.NONE)
    except Exception:
        q = Image.fromarray(sample.reshape(-1, FACE_W, 3)).quantize(colors=room, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
    pal = np.array(q.getpalette()[:room * 3], np.uint8).reshape(-1, 3)
    pal = np.concatenate([exact, pal])[:256]
    holder = Image.new("P", (1, 1))
    holder.putpalette(np.concatenate([pal, np.zeros((256 - len(pal), 3), np.uint8)]).tobytes())
    return [Image.fromarray(fr).quantize(palette=holder, dither=Image.Dither.NONE) for fr in frames]


def render(name):
    bg, cfg = CLOAKS[name]()
    layers = logo_layers(cfg)
    frames, exact = [], []
    for f in range(FRAMES):
        t = f / FRAMES
        art = bg(t, f)
        art, front = art if isinstance(art, tuple) else (art, None)
        tex = pixkit.to_texture(art)
        exact.append(np.unique(tex.reshape(-1, 3), axis=0))
        if front is not None and front[..., 3].any():
            exact.append(np.unique(front[front[..., 3] > 0][:, :3], axis=0))
        big = np.repeat(np.repeat(tex, pixkit.TEX_SCALE, axis=0), pixkit.TEX_SCALE, axis=1).astype(np.float32) / 255
        out = compose(big, layers, t, front)
        frames.append((np.clip(out, 0, 1) * 255 + 0.5).astype(np.uint8))
    ims = quantise(frames, exact)
    OUT.mkdir(parents=True, exist_ok=True)
    PREVIEW.mkdir(parents=True, exist_ok=True)
    path = OUT / f"{name}.gif"
    ims[0].save(path, save_all=True, append_images=ims[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    faces = [im.crop((TS, TS, TS + FACE_W, TS + FACE_H)).resize((FACE_W * 2, FACE_H * 2), Image.NEAREST) for im in ims]
    faces[0].save(PREVIEW / f"{name}.gif", save_all=True, append_images=faces[1:], duration=DELAY_MS, loop=0, disposal=1, optimize=False)
    print(f"{name}: {path.relative_to(ROOT)} ({path.stat().st_size // 1024} KB)")
    return [np.asarray(fc.convert("RGB")) for fc in faces]


def contact(done):
    pad = 10
    names = list(done)
    fw, fh = FACE_W * 2, FACE_H * 2
    sw, sh = FACE_W, FACE_H
    width = max(len(names) * (fw + pad) + pad, 10 * (sw + 6) + 2 * pad)
    sheet = np.full((fh + 2 * pad + len(names) * (sh + pad) + pad, width, 3), 22, np.uint8)
    for i, n in enumerate(names):
        sheet[pad:pad + fh, pad + i * (fw + pad):pad + i * (fw + pad) + fw] = done[n][0]
    for i, n in enumerate(names):
        y = fh + 2 * pad + i * (sh + pad)
        for j in range(10):
            fr = done[n][j * FRAMES // 10][::2, ::2]
            sheet[y:y + sh, pad + j * (sw + 6):pad + j * (sw + 6) + sw] = fr
    path = PREVIEW / "contact_sheet_logo.png"
    Image.fromarray(sheet).save(path)
    print("contact sheet:", path)


if __name__ == "__main__":
    args = sys.argv[1:]
    done = {n: render(n) for n in (args or CLOAKS)}
    if not args:
        contact(done)
