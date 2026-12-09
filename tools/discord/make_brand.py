"""Discord brand art for the Velo Client server, all in Velo red.

Run from the repo root:  python3 tools/discord/make_brand.py [banner] [icon] [welcome]   (all when none given)

    assets/discord/banner.png            server banner, 1920 x 1080 (Discord's 16:9 slot; the middle stays clear of crops)
    assets/discord/icon-animated.gif     animated server icon, 1024 x 1024, on black, loops (needs boost level 1 on Discord)
    assets/discord/icon-animated.webp    the same with soft edges
    assets/discord/icon.png              the same icon, still
    bot/src/main/resources/welcome/background.png   the welcome card the bot writes each new member's name and avatar on
"""
import math
import os
import random
import sys

import numpy as np
from scipy import ndimage
from PIL import Image, ImageDraw, ImageFilter, ImageFont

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
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


class Mark:
    """The mark placed in an S x S square, ready to be drawn solid, as an inner outline of any weight, or part of one."""

    def __init__(self, S, supersample):
        self.big = S * supersample
        k = S * 0.50 / 486                               # half the square: well inside the circle Discord cuts out
        place = lambda x, y: (S / 2 + (x - 250) * k, S / 2 + (y - 236) * k)     # optical centre: a V carries its weight high
        shape, light = make_logo.masks((S, S), place, supersample)[2:]
        self.light = light.resize((S, S), Image.LANCZOS)
        self.unit = k * supersample                      # one master unit in big pixels
        self.pieces = []
        for polygon in make_logo.mark():
            pts = [tuple(v * supersample for v in place(*p)) for p in polygon]
            mask = Image.new("L", (self.big, self.big), 0)
            ImageDraw.Draw(mask).polygon(pts, fill=255)
            inside = np.asarray(mask) > 127
            depth = ndimage.distance_transform_edt(inside)   # how far each pixel is from the piece's edge
            self.pieces.append((pts + pts[:1], inside, depth))

    def draw(self, S, weight, start=0.0, length=1.0):
        """The mark as a stroke inside its own edge, `weight` master units wide (a big weight is the solid mark). With
        length < 1 only that much of every piece's way round is there, beginning at `start`."""
        out = np.zeros((self.big, self.big), dtype=bool)
        for pts, inside, depth in self.pieces:
            ring = inside & (depth <= weight * self.unit)
            if length < 0.999:
                ring = ring & self.arc(pts, start % 1.0, length, weight)
            out |= ring
        return Image.fromarray(out.astype(np.uint8) * 255, "L").resize((S, S), Image.LANCZOS)

    def arc(self, pts, start, length, weight):
        """The area along a part of one outline: a broad line over exactly that stretch."""
        sides = [math.dist(a, b) for a, b in zip(pts, pts[1:])]
        total = sum(sides)
        mask = Image.new("L", (self.big, self.big), 0)
        d = ImageDraw.Draw(mask)
        width = round(2.2 * weight * self.unit)
        for lo, hi in ((start, min(1.0, start + length)), (0.0, start + length - 1.0)):
            run = 0.0
            for (a, b), side in zip(zip(pts, pts[1:]), sides):
                s0, s1 = max(lo * total, run), min(hi * total, run + side)
                if s1 > s0:
                    p, q = (tuple(a[c] + (b[c] - a[c]) * (v - run) / side for c in (0, 1)) for v in (s0, s1))
                    d.line([p, q], fill=255, width=width)
                    for c in (p, q):
                        d.ellipse([c[0] - width / 2, c[1] - width / 2, c[0] + width / 2, c[1] + width / 2], fill=255)
                run += side
        return np.asarray(mask) > 127


SOLID, LINE = 40.0, 10.0         # stroke weights in master units: 40 fills a piece completely
BACK = (0, 0, 0)                 # the icon sits on black
FAR, NEAR = (34, 4, 11), (60, 8, 19)         # the dark red of the shapes behind it
STEP = 40                        # milliseconds a frame

# The shapes behind the mark: the logo's own arrow (one barb), streaming up its 60 degree grid. One lane is
# (x where it crosses the middle, shaft width, length, where in its lane it starts), in 1024ths of the square.
LAYERS = [
    # colour, distance from one arrow to the next in a lane (one loop of the animation), lanes
    (FAR, 520, [(-40, 20, 190, 0.15), (150, 14, 120, 0.70), (330, 24, 230, 0.40), (505, 16, 150, 0.95), (690, 22, 200, 0.22),
                (865, 14, 130, 0.60), (1050, 24, 220, 0.85)]),
    (NEAR, 880, [(55, 40, 330, 0.55), (255, 30, 240, 0.05), (790, 34, 270, 0.42), (975, 46, 360, 0.90)]),
]


def shard(x, y, width, length):
    """The arrow as a flat shape: its point at (x, y), the right side straight, one barb to the left, cut level below."""
    cos, sin = make_logo.COS, make_logo.SIN
    tan = sin / cos
    flat = width / cos                                   # the shaft's width measured level
    barb = (x - 2.4 * width * cos, y + 2.4 * width * sin)
    k = (x + tan * y - flat - barb[0] - tan * barb[1]) / (cos + tan * sin)
    back = (barb[0] + cos * k, barb[1] + sin * k)
    low = (x - length * sin, y + length * cos)
    return [(x, y), low, (low[0] - flat, low[1]), back, barb]


class Backdrop:
    """Black with the arrows drifting up behind the mark, and a clear black margin round the mark itself."""

    def __init__(self, S, supersample, mark):
        self.S, self.big = S, S * supersample
        self.unit = S / 1024 * supersample
        solid = np.zeros((mark.big, mark.big), dtype=bool)
        for _, inside, _ in mark.pieces:
            solid |= inside
        clear = ndimage.distance_transform_edt(~solid) <= 26 * mark.unit
        self.clear = Image.fromarray(clear.astype(np.uint8) * 255, "L")

    def frame(self, phase):
        """The picture at `phase` (0..1 of one loop; 0 and 1 are the same picture)."""
        f = Image.new("RGB", (self.big, self.big), BACK)
        d = ImageDraw.Draw(f)
        slope = make_logo.SIN / make_logo.COS
        for colour, period, lanes in LAYERS:
            for middle, width, length, start in lanes:
                travel = (start - phase) % 1.0 * period
                for n in range(-2, 4):
                    y = travel + n * period
                    if y > 1024 or y + length < 0:
                        continue
                    x = middle - (y - 512) * slope
                    d.polygon([(px * self.unit, py * self.unit) for px, py in shard(x, y, width, length)], fill=colour)
        f.paste(BACK, mask=self.clear)
        return f.resize((self.S, self.S), Image.LANCZOS)


def story():
    """(weight, start, length) for every frame: rest solid, thin down to the outline, a gap runs once round the lines,
    thicken back to solid. The logo never fades and is never gone."""
    frames = [(SOLID, 0.0, 1.0)] * 45
    for i in range(1, 12):                                       # thin down
        frames.append((SOLID + (LINE - SOLID) * ease(i / 11), 0.0, 1.0))
    for i in range(1, 28):                                       # the lines run: once round, drawing short and long again
        t = ease(i / 27)
        frames.append((LINE, t, 1.0 - 0.45 * math.sin(math.pi * t) ** 2))
    for i in range(1, 11):                                       # and fill again
        frames.append((LINE + (SOLID - LINE) * ease(i / 11), 0.0, 1.0))
    return frames


def ramps():
    """A GIF palette for soft edges: both reds fading into black and into each other, and the dark reds behind."""
    colours = [BACK]
    for a, b, n in ((BACK, LIT, 64), (BACK, SHADE, 64), (SHADE, LIT, 40), (BACK, NEAR, 48), (NEAR, LIT, 24)):
        colours += [tuple(round(a[c] + (b[c] - a[c]) * i / n) for c in range(3)) for i in range(1, n + 1)]
    colours += [FAR]
    flat = [v for colour in colours for v in colour]
    image = Image.new("P", (1, 1))
    image.putpalette(flat + [0] * (768 - len(flat)))
    return image


def icon():
    """The mark on black with its arrows drifting behind it; it thins to its outline, the lines run once round, it fills."""
    S = 1024
    os.makedirs(OUT, exist_ok=True)
    mark = Mark(S, 2)
    backdrop = Backdrop(S, 2, mark)
    bright = Image.new("RGB", (S, S), LIT)
    two = Image.composite(bright, Image.new("RGB", (S, S), SHADE), mark.light)
    palette = ramps()
    gif, soft, still, pens = [], [], None, {}
    frames = story()
    for n, key in enumerate(frames):
        weight, start, length = key
        if key not in pens:
            pens[key] = mark.draw(S, weight, start, length)
        # a thin line in two reds would look broken: the outline is the bright red and turns two-tone as it fills
        colour = Image.blend(bright, two, ease((weight - LINE) / 14.0))
        f = Image.composite(colour, backdrop.frame(n / len(frames)), pens[key])
        still = still or f
        gif.append(f.quantize(palette=palette, dither=Image.Dither.NONE))
        soft.append(f.resize((512, 512), Image.LANCZOS))
    path = os.path.join(OUT, "icon-animated.gif")
    gif[0].save(path, save_all=True, append_images=gif[1:], duration=STEP, loop=0, optimize=False)
    soft[0].save(os.path.join(OUT, "icon-animated.webp"), save_all=True, append_images=soft[1:], duration=STEP, loop=0, lossless=True)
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
