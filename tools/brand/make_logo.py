#!/usr/bin/env python3
"""The Velo logo (2026-12-09): one flat mark on a 30/60 degree grid, and every logo file of the project drawn from it.

    python3 tools/brand/make_logo.py        (from anywhere; rewrites the files in place)

Each file keeps its size, its background and the spot its logo sits in; only the mark changes. Every stroke is split
down its middle, one half to the light and one in shade (owner's pick). Colours: red for the product, blue for the
Tester, gold for Velo+. design/brand/velo-logo.svg is the vector master."""
import math
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
# (lit half, shaded half)
RED, BLUE, GOLD = ("#ee243e", "#c60f2a"), ("#4692ff", "#1e60dc"), ("#ffc846", "#e2a018")

s = math.tan(math.radians(30))
COS, SIN = math.cos(math.radians(30)), 0.5
GAP = 31 * COS                                           # the one gap between all strokes
down = lambda x0, y: x0 + s * (y - 250)                  # a "\" stroke edge through x0 at y=250
up = lambda x0, y: x0 - s * (y - 250)                    # a "/" stroke edge


def meet(a, b):
    y = 250 + (b - a) / (2 * s)
    return (down(a, y), y)


def mark():
    """The mark's three pieces, in a 500 x 500 square: the top stroke, the short stroke and the arrow."""
    top, bar, bottom = 58, 120, 442
    hook = [(down(118, top), top), (down(287, top), top), meet(287, 188), meet(221, 188), (down(221, bar), bar), (down(118, bar), bar)]
    slat = [(down(118, bar + GAP), bar + GAP), (down(184, bar + GAP), bar + GAP), meet(184, 188), meet(118, 188)]
    # the arrow: one barb, its right side runs straight to the point
    tip = (up(285, top), top)
    barb = (tip[0] - 156 * COS, top + 156 * SIN)
    k = (219 - s * (barb[1] - 250) - barb[0]) / (COS + s * SIN)
    back = (barb[0] + COS * k, barb[1] + SIN * k)
    arrow = [back, barb, tip, meet(184, 285), meet(184, 316), (up(316, top), top), (up(382, top), top), (up(382, bottom), bottom),
             (down(118, bottom), bottom), meet(118, 219)]
    return [hook, slat, arrow]


PIECES = mark()
LEFT = min(x for p in PIECES for x, _ in p)
RIGHT = max(x for p in PIECES for x, _ in p)
TOP = min(y for p in PIECES for _, y in p)
BOTTOM = max(y for p in PIECES for _, y in p)


def segments():
    """The mark cut into its straight runs, each with the half-plane that is its lit side."""
    hook, slat, arrow = PIECES
    corner = (down(221, 120), 120)
    bar = [hook[0], hook[1], corner, hook[5]]
    slope = [hook[1], hook[2], hook[3], corner]
    shaft = [arrow[0], arrow[1], arrow[2], meet(184, 285), meet(118, 219)]
    arm = [meet(184, 316), (up(316, 58), 58), (up(382, 58), 58), (up(382, 442), 442)]
    foot = [meet(118, 219), meet(184, 285), meet(184, 316), (up(382, 442), 442), (down(118, 442), 442)]

    def right_of(x0):                                     # of a "\" line
        return [(down(x0, -20), -20), (down(x0, 520), 520), (560, 520), (560, -20)]

    def left_of(x0, edge):
        return [(edge(x0, -20), -20), (edge(x0, 520), 520), (-60, 520), (-60, -20)]

    return [(bar, [(-20, -20), (520, -20), (520, 89), (-20, 89)]), (slope, right_of(254)), (slat, right_of(151)),
            (shaft, left_of(252, up)), (arm, left_of(349, up)), (foot, left_of(151, down))]


def svg(scheme):
    lit, shade = scheme
    points = lambda p: " ".join("%.2f,%.2f" % q for q in p)
    clips = "".join('<clipPath id="s%d"><polygon points="%s"/></clipPath>' % (n, points(seg)) for n, (seg, _) in enumerate(segments()))
    base = "".join('<polygon points="%s" fill="%s"/>' % (points(p), shade) for p in PIECES)
    light = "".join('<polygon points="%s" fill="%s" clip-path="url(#s%d)"/>' % (points(half), lit, n) for n, (_, half) in enumerate(segments()))
    return ('<?xml version="1.0" encoding="UTF-8"?>\n<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 500 500">'
            "<defs>%s</defs>%s%s</svg>\n" % (clips, base, light))


def masks(size, place, scale):
    """The mark's shape and its lit parts as two alpha pictures; place(x, y) puts a master point into the picture."""
    big = (size[0] * scale, size[1] * scale)

    def poly(points):
        m = Image.new("L", big, 0)
        ImageDraw.Draw(m).polygon([(x * scale, y * scale) for x, y in (place(*p) for p in points)], fill=255)
        return m

    shape = Image.new("L", big, 0)
    for piece in PIECES:
        shape = ImageChops.lighter(shape, poly(piece))
    light = Image.new("L", big, 0)
    for segment, half in segments():
        light = ImageChops.lighter(light, ImageChops.multiply(poly(segment), poly(half)))
    return shape.resize(size, Image.LANCZOS), light.resize(size, Image.LANCZOS), shape, light


def draw(size, box, scheme):
    """The mark on a clear picture of `size`, fitted into `box` (left, top, right, bottom)."""
    scale = 8 if max(size) <= 256 else 4
    w, h = box[2] - box[0], box[3] - box[1]
    k = min(w / (RIGHT - LEFT), h / (BOTTOM - TOP))
    ox = box[0] + (w - (RIGHT - LEFT) * k) / 2
    oy = box[1] + (h - (BOTTOM - TOP) * k) / 2
    _, _, shape, light = masks(size, lambda x, y: (ox + (x - LEFT) * k, oy + (y - TOP) * k), scale)
    colored = Image.composite(Image.new("RGB", shape.size, scheme[0]), Image.new("RGB", shape.size, scheme[1]), light)
    out = colored.convert("RGBA")
    out.putalpha(shape)
    # shrink colour and shape together: no dark fringe at the edges
    return out.resize(size, Image.LANCZOS)


def standard(size, color):
    """A square picture with the mark where the 500 px master has it."""
    k = size / 500
    return draw((size, size), (LEFT * k, TOP * k, RIGHT * k, BOTTOM * k), color)


def replace(path, color):
    """Draws the new mark where the old one sits in `path`, over the same background."""
    old = Image.open(path)
    mode = old.mode
    rgba = old.convert("RGBA")
    alpha = rgba.getchannel("A")
    if alpha.getextrema()[0] < 250:                       # transparent background
        box = alpha.point(lambda a: 255 if a > 40 else 0).getbbox()
        new = draw(rgba.size, box, color)
    else:                                                 # a plain background colour
        bg = rgba.getpixel((1, 1))
        diff = ImageChops.difference(rgba.convert("RGB"), Image.new("RGB", rgba.size, bg[:3])).convert("L")
        box = diff.point(lambda v: 255 if v > 40 else 0).getbbox()
        new = Image.new("RGBA", rgba.size, bg)
        new.alpha_composite(draw(rgba.size, box, color))
    if mode == "RGB":
        new = new.convert("RGB")
    extra = {"lossless": True} if path.suffix == ".webp" else {}
    new.save(path, **extra)


RED_FILES = [
    "Logo.png",
    "launcher/src/main/resources/net/veloclient/launcher/images/logo.png",
    "src/client/resources/assets/velo-client/textures/icon/logo.png",
    "src/main/resources/assets/velo-client/icon.png",
    "legacy/src/main/resources/assets/velo-client/icon.png",
    "velo-site/assets/logo.png", "velo-site/assets/logo-112.webp", "velo-site/assets/logo-72.webp",
    "velo-site/assets/favicon.png", "velo-site/assets/favicon-32.png", "velo-site/assets/apple-touch-icon.png",
    "velo-site/assets/icon-192.png", "velo-site/assets/icon-512.png",
    "panel/src/main/resources/web/icon-maskable.png", "staff-site/icon-maskable.png",
    "src/client/resources/assets/velo-client/textures/font/badge_glyph.png",
    "legacy/src/main/resources/assets/velo-client/textures/gui/badge.png",
    "dev-site/logo.png", "dev-site/logo-72.webp", "dev-site/favicon.png",
    "panel/src/main/resources/web/logo.png", "panel/src/main/resources/web/favicon.png",
    "panel/src/main/resources/web/apple-touch-icon.png", "panel/src/main/resources/web/icon-192.png",
    "panel/src/main/resources/web/icon-512.png",
    "staff-site/logo.png", "staff-site/favicon.png", "staff-site/apple-touch-icon.png", "staff-site/icon-192.png",
    "staff-site/icon-512.png",
]
BLUE_FILES = ["Logo-dev.png", "launcher/src/main/resources/net/veloclient/launcher/images/logo-dev.png"]
GOLD_FILES = ["src/client/resources/assets/velo-client/textures/icon/logo_gold.png"]
ICO_SIZES = [16, 24, 32, 48, 64, 128, 256]


def main():
    (ROOT / "design/brand/velo-logo.svg").write_text(svg(RED))
    for files, color in ((RED_FILES, RED), (BLUE_FILES, BLUE), (GOLD_FILES, GOLD)):
        for name in files:
            replace(ROOT / name, color)
            print(name)
    for name, color in (("Logo", RED), ("Logo-dev", BLUE)):
        frames = [standard(n, color) for n in ICO_SIZES]
        frames[-1].save(ROOT / (name + ".ico"), sizes=[(n, n) for n in ICO_SIZES], append_images=frames[:-1])
        standard(1024, color).save(ROOT / (name + ".icns"))
        print(name + ".ico / .icns")
    (ROOT / "velo-site/assets/icon-maskable.png").write_bytes((ROOT / "staff-site/icon-maskable.png").read_bytes())
    favicon = [standard(n, RED) for n in (16, 32, 48)]
    favicon[-1].save(ROOT / "velo-site/assets/favicon.ico", sizes=[(16, 16), (32, 32), (48, 48)], append_images=favicon[:-1])
    print("velo-site/assets/favicon.ico")


if __name__ == "__main__":
    main()
