"""Discord brand art for the Velo Client server, all in Velo red.

Run from the repo root:  python3 tools/discord/make_brand.py [banner] [icon] [welcome]   (all when none given)

    assets/discord/banner.png            server banner, 1920 x 1080 (Discord's 16:9 slot; the middle stays clear of crops)
    assets/discord/icon-animated.gif     animated server icon, 1024 x 1024, transparent, loops (needs boost level 1 on Discord)
    assets/discord/icon-animated.webp    the same with soft edges
    assets/discord/icon.png              the same icon, still
    bot/src/main/resources/welcome/background.png   the welcome card the bot writes each new member's name and avatar on
"""
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
FONTS = os.path.join(ROOT, "launcher/src/main/resources/net/veloclient/launcher/fonts")
OUT = os.path.join(ROOT, "assets/discord")
WELCOME_OUT = os.path.join(ROOT, "bot/src/main/resources/welcome")

RED = np.array([255, 52, 64]) / 255
DEEP = np.array([120, 8, 18]) / 255
HOT = np.array([255, 170, 160]) / 255


def font(name, size):
    return ImageFont.truetype(os.path.join(FONTS, name), size)


def logo(size):
    """The Velo logo from the 1024 px icon set (sharper than Logo.png when large)."""
    try:
        im = Image.open(os.path.join(ROOT, "Logo.icns"))
        im.size = (1024, 1024)
        im.load()
        im = im.convert("RGBA")
    except Exception:
        im = Image.open(os.path.join(ROOT, "Logo.png")).convert("RGBA")
    bbox = im.getchannel("A").getbbox()
    im = im.crop(bbox)
    scale = size / max(im.size)
    return im.resize((round(im.width * scale), round(im.height * scale)), Image.LANCZOS)


def noise(h, w, cells, seed, octaves=5):
    """Fractal value noise in [0, 1]."""
    r = np.random.default_rng(seed)
    out = np.zeros((h, w))
    amp, total = 1.0, 0.0
    for o in range(octaves):
        ch, cw = cells * 2 ** o, max(2, int(cells * w / h)) * 2 ** o
        grid = r.random((ch + 1, cw + 1))
        ys = np.linspace(0, ch, h, endpoint=False)
        xs = np.linspace(0, cw, w, endpoint=False)
        y0, x0 = ys.astype(int), xs.astype(int)
        fy, fx = ys - y0, xs - x0
        fy, fx = fy * fy * (3 - 2 * fy), fx * fx * (3 - 2 * fx)
        a, b = grid[y0][:, x0], grid[y0][:, x0 + 1]
        c, d = grid[y0 + 1][:, x0], grid[y0 + 1][:, x0 + 1]
        top = a + (b - a) * fx[None, :]
        bot = c + (d - c) * fx[None, :]
        out += amp * (top + (bot - top) * fy[:, None])
        total += amp
        amp *= 0.5
    return out / total


def tonemap(img, exposure=1.0):
    return 1 - np.exp(-np.clip(img, 0, None) * exposure * 1.15)


def to_image(arr):
    return Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8))


def blur_arr(arr, radius):
    return np.asarray(to_image(arr).filter(ImageFilter.GaussianBlur(radius)), dtype=float) / 255


def alpha_of(im):
    return np.asarray(im.getchannel("A"), dtype=float) / 255


def place(mask_small, size, x, y):
    """A small mask placed into a (h, w) canvas at (x, y); parts outside the canvas are cut off."""
    h, w = size
    out = np.zeros((h, w))
    mh, mw = mask_small.shape
    y0, x0 = max(0, y), max(0, x)
    y1, x1 = min(h, y + mh), min(w, x + mw)
    if y1 > y0 and x1 > x0:
        out[y0:y1, x0:x1] = mask_small[y0 - y:y1 - y, x0 - x:x1 - x]
    return out


def text_mask(size, xy, s, f, anchor="mm", tracking=0):
    """A text mask (0..1) of {s} drawn with extra letter spacing."""
    w, h = size
    im = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(im)
    if tracking == 0:
        d.text(xy, s, font=f, fill=255, anchor=anchor)
    else:
        widths = [d.textlength(ch, font=f) for ch in s]
        total = sum(widths) + tracking * (len(s) - 1)
        x = xy[0] - total / 2 if anchor[0] == "m" else xy[0]
        for ch, cw in zip(s, widths):
            d.text((x, xy[1]), ch, font=f, fill=255, anchor="l" + anchor[1])
            x += cw + tracking
    return np.asarray(im, dtype=float) / 255


def cube_poly(cx, cy, s):
    """An isometric cube's three faces (top, left, right) around (cx, cy) with edge {s}."""
    h = s * 0.5
    top = [(cx, cy - s), (cx + s * 0.87, cy - h), (cx, cy), (cx - s * 0.87, cy - h)]
    left = [(cx - s * 0.87, cy - h), (cx, cy), (cx, cy + s), (cx - s * 0.87, cy + h)]
    right = [(cx + s * 0.87, cy - h), (cx, cy), (cx, cy + s), (cx + s * 0.87, cy + h)]
    return top, left, right


# ---------------------------------------------------------------- banner

# the flat mark itself comes from the logo's one source
sys.path.insert(0, os.path.join(ROOT, "tools/brand"))
import make_logo  # noqa: E402

LIT, SHADE = (tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) for c in make_logo.RED)


def banner():
    """Flat and clear: the mark, the name and one line, on nothing (transparent)."""
    W, H = 1920, 1080
    out = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    size = 400
    out.alpha_composite(make_logo.draw((W, H), ((W - size) / 2, 190, (W + size) / 2, 190 + size * 0.79), make_logo.RED))
    title = text_mask((W, H), (W / 2, 640), "VELO CLIENT", font("Audiowide-Regular.ttf", 150), tracking=10)
    sub = text_mask((W, H), (W / 2, 748), "PvP  ·  Performance  ·  Cosmetics  ·  Free for everyone", font("Inter-SemiBold.ttf", 40), tracking=2)
    for mask, color, strength in ((title, (255, 255, 255), 1.0), (sub, (255, 255, 255), 0.72)):
        layer = Image.new("RGBA", (W, H), color + (0,))
        layer.putalpha(Image.fromarray((np.clip(mask, 0, 1) * 255 * strength).astype(np.uint8), "L"))
        out.alpha_composite(layer)
    os.makedirs(OUT, exist_ok=True)
    out.save(os.path.join(OUT, "banner.png"), optimize=True)
    print("wrote assets/discord/banner.png")


# ---------------------------------------------------------------- animated icon

def ease(t):
    return t * t * (3 - 2 * t)


def drawing(S, supersample, start, end, fill):
    """The mark centred in an S x S square as three alpha pictures: its outlines drawn from `start` to `end` of each piece's
    way round, its inside, and the lit halves. `fill` (0..1) is how filled it is; outlines are left out once it is solid."""
    big = (S * supersample, S * supersample)
    lines, inside = Image.new("L", big, 0), Image.new("L", big, 0)
    ld, fd = ImageDraw.Draw(lines), ImageDraw.Draw(inside)
    k = S * 0.50 / 486                                   # half the square: well inside the circle Discord cuts out
    ox, oy = S / 2 - 250 * k, S / 2 - 236 * k            # optical centre: a V carries its weight high
    width = S * 0.0098 * supersample
    for poly in make_logo.mark():
        pts = [((ox + x * k) * supersample, (oy + y * k) * supersample) for x, y in poly]
        pts.append(pts[0])
        if fill > 0:
            fd.polygon(pts, fill=255)
        if fill >= 1:
            continue
        lengths = [math.dist(a, b) for a, b in zip(pts, pts[1:])]
        total, run = sum(lengths), 0.0
        for (a, b), n in zip(zip(pts, pts[1:]), lengths):
            lo, hi = max(start * total, run), min(end * total, run + n)
            if hi > lo:
                p, q = (tuple(a[c] + (b[c] - a[c]) * (v - run) / n for c in (0, 1)) for v in (lo, hi))
                ld.line([p, q], fill=255, width=round(width))
                for c in (p, q):
                    ld.ellipse([c[0] - width / 2, c[1] - width / 2, c[0] + width / 2, c[1] + width / 2], fill=255)
            run += n
    light = make_logo.masks((S, S), lambda x, y: (ox + x * k, oy + y * k), supersample)[1]
    return lines.resize((S, S), Image.LANCZOS), inside.resize((S, S), Image.LANCZOS), light


def story():
    """(start, end, fill, milliseconds): rest, hollow out, the lines run off, run on again, fill. Loops into the rest."""
    frames = [(0, 1, 1.0, 1700)]
    frames += [(0, 1, 1 - ease(i / 6), 30) for i in range(1, 7)]
    frames += [(ease(i / 16), 1, 0, 30) for i in range(1, 16)]      # up to, not including, the empty frame
    frames += [(0, ease(i / 22), 0, 30) for i in range(1, 23)]
    frames += [(0, 1, ease(i / 8), 30) for i in range(1, 9)]
    return frames


def icon():
    """The mark on a transparent square; its outlines run off and draw themselves again, then it fills."""
    S, shades = 1024, 8
    dim = (92, 22, 34)
    os.makedirs(OUT, exist_ok=True)
    gif, soft, times = [], [], []
    solid = lambda m: m.point(lambda a: 255 if a >= 128 else 0)
    ramp = lambda to: [tuple(round(d + (r - d) * n / shades) for d, r in zip(dim, to)) for n in range(shades + 1)]
    palette = [c for rgb in [(0, 0, 0)] + ramp(LIT) + ramp(SHADE) for c in rgb]
    palette += [0] * (768 - len(palette))
    for start, end, fill, ms in story():
        lines, inside, light = drawing(S, 3, start, end, fill)
        # GIF knows only "there" or "not there" per pixel, so the filling runs from a dark red to the two reds
        g = Image.new("P", (S, S), 0)
        g.putpalette(palette)
        if fill > 0:
            step = round(fill * shades)
            g.paste(1 + shades + 1 + step, mask=solid(inside))
            g.paste(1 + step, mask=ImageChops.multiply(solid(inside), solid(light)))
        g.paste(1 + shades, mask=solid(lines))
        gif.append(g)
        # WebP has real transparency: soft edges, and the inside fades
        colour = Image.composite(Image.new("RGB", (S, S), LIT), Image.new("RGB", (S, S), SHADE), ImageChops.lighter(light, lines))
        f = colour.convert("RGBA")
        f.putalpha(ImageChops.lighter(lines, inside.point(lambda a: round(a * fill))))
        soft.append(f.resize((512, 512), Image.LANCZOS))
        times.append(ms)
    path = os.path.join(OUT, "icon-animated.gif")
    gif[0].save(path, save_all=True, append_images=gif[1:], duration=times, loop=0, transparency=0, disposal=2, optimize=False)
    soft[0].save(os.path.join(OUT, "icon-animated.webp"), save_all=True, append_images=soft[1:], duration=times, loop=0, lossless=True)
    _, inside, light = drawing(S, 3, 0, 1, 1)
    still = Image.composite(Image.new("RGB", (S, S), LIT), Image.new("RGB", (S, S), SHADE), light).convert("RGBA")
    still.putalpha(inside)
    still.save(os.path.join(OUT, "icon.png"), optimize=True)
    print("wrote assets/discord/icon-animated.gif (%d KB), .webp and icon.png" % (os.path.getsize(path) // 1024))


# ---------------------------------------------------------------- welcome card background

def welcome():
    """1100 x 360. The bot draws the avatar into the ring at (180, 180), r = 112, and the text right of it (x >= 340)."""
    W, H = 1100, 360
    SS = 2
    w, h = W * SS, H * SS
    y, x = np.mgrid[0:h, 0:w]
    u, v = x / w, y / h
    # Dark, like the banner: near-black, a faint warm haze behind the avatar and the logo.
    img = np.zeros((h, w, 3)) + np.array([0.026, 0.02, 0.024])
    img += (np.clip((noise(h, w, 3, 41) - 0.45) * 2, 0, 1) ** 2)[..., None] * np.array([0.05, 0.012, 0.018])
    img += np.exp(-(((u - 0.9) * 1.6) ** 2 + ((v - 0.3) * 1.3) ** 2) * 4)[..., None] * np.array([0.14, 0.02, 0.03])
    img += np.exp(-(((u - 0.16) * 2.4) ** 2 + ((v - 0.5) * 1.6) ** 2) * 5)[..., None] * np.array([0.12, 0.018, 0.026])
    # Big logo watermark on the right.
    lg = logo(int(h * 1.15))
    lm = place(alpha_of(lg), (h, w), int(w * 0.70), int(-h * 0.08))
    img += lm[..., None] * np.array([0.06, 0.012, 0.018])
    # The avatar ring: dark well, red neon ring with a glow.
    cx, cy, r = 180 * SS, 180 * SS, 112 * SS
    d = np.hypot(x - cx, y - cy)
    img *= np.where(d < r + 6 * SS, 0.55, 1)[..., None]
    ring = np.exp(-((d - (r + 7 * SS)) / (2.6 * SS)) ** 2)
    img += ring[..., None] * RED * 1.1 + blur_arr(ring, 10 * SS)[..., None] * RED * 0.9
    # A thin red accent bar under where the name goes.
    bar = (np.abs(y - 222 * SS) < 2 * SS) & (x > 360 * SS) & (x < 420 * SS)
    img += bar[..., None] * RED * 1.6
    out = to_image(tonemap(img)).convert("RGBA")
    sp = Image.new("RGBA", out.size, (0, 0, 0, 0))
    dr = ImageDraw.Draw(sp)
    rnd = random.Random(42)
    for _ in range(40):
        sx, sy = rnd.uniform(330 * SS, w), rnd.uniform(0, h)
        rad = rnd.choice([1, 1.5, 2, 3]) * SS
        dr.ellipse([sx - rad, sy - rad, sx + rad, sy + rad], fill=(255, rnd.choice([220, 150, 110]), rnd.choice([210, 150, 120]), rnd.randint(50, 190)))
    out.alpha_composite(sp)
    out = out.resize((W, H), Image.LANCZOS)
    # Rounded corners for the embed.
    mask = Image.new("L", (W * 3, H * 3), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, W * 3 - 1, H * 3 - 1], radius=26 * 3, fill=255)
    out.putalpha(mask.resize((W, H), Image.LANCZOS))
    os.makedirs(WELCOME_OUT, exist_ok=True)
    out.save(os.path.join(WELCOME_OUT, "background.png"), optimize=True)
    print("wrote bot/src/main/resources/welcome/background.png")


if __name__ == "__main__":
    jobs = {"banner": banner, "icon": icon, "welcome": welcome}
    for name in sys.argv[1:] or jobs:
        jobs[name]()
