#!/usr/bin/env python3
"""The name badges, drawn from the logo's own geometry (make_logo.py).

    python3 tools/brand/make_badges.py      (rewrites the launcher's badges and the game's creator and staff glyphs)

The game's velo, plus and OG glyphs are not touched. OG is the launcher's gold picture."""
import shutil

from PIL import Image, ImageDraw

from make_logo import RED, ROOT, draw

PINK = ("#ff5cac", "#db3089")
# the team: colour and the sign beside the mark
VIOLET, ORANGE, GREEN, BLUE = ("#b07cff", "#8a4fe8"), ("#ff8f3d", "#e56a14"), ("#43d482", "#1fa45c"), ("#4aa0ff", "#216fe0")
S = 4                                                    # supersampling for the flat shapes


def mark(size, scheme):
    """A badge `size` (width, height) with the mark in its left square."""
    k = size[1] / 500
    out = Image.new("RGBA", size, (0, 0, 0, 0))
    out.alpha_composite(draw((size[1], size[1]), (8 * k, 58 * k, 492 * k, 442 * k), scheme), (0, 0))
    return out


def beside(base, scheme, paint):
    """Adds a two-tone shape (lit above, shaded below) drawn on the glyph's 128 px grid."""
    w, h = base.size
    k = h / 128 * S
    mask = Image.new("L", (w * S, h * S), 0)
    paint(ImageDraw.Draw(mask), lambda *p: [c * k for c in p])
    two = Image.new("RGBA", mask.size, scheme[0])
    ImageDraw.Draw(two).rectangle((0, h * S // 2, w * S, h * S), fill=scheme[1])
    layer = Image.new("RGBA", mask.size, (0, 0, 0, 0))
    layer.paste(two, (0, 0), mask)
    base.alpha_composite(layer.resize(base.size, Image.LANCZOS))
    return base


def plus(d, q):
    d.rectangle(q(134, 56, 182, 72), fill=255)
    d.rectangle(q(150, 40, 166, 88), fill=255)


def camera(d, q):
    d.rounded_rectangle(q(138, 36, 216, 92), radius=q(12)[0], fill=255)
    d.polygon([tuple(q(*p)) for p in ((222, 56), (248, 40), (253, 43), (253, 85), (248, 88), (222, 72))], fill=255)
    d.ellipse(q(150, 46, 170, 66), fill=0)


def crown(d, q):
    d.polygon([tuple(q(*p)) for p in ((142, 90), (138, 42), (166, 62), (192, 30), (218, 62), (246, 42), (242, 90))], fill=255)
    d.rectangle(q(142, 96, 242, 106), fill=255)


def shield(d, q):
    d.polygon([tuple(q(*p)) for p in ((148, 36), (192, 24), (236, 36), (234, 72), (218, 92), (192, 108), (166, 92), (150, 72))], fill=255)
    d.line([tuple(q(*p)) for p in ((170, 64), (186, 80), (216, 50))], fill=0, width=round(q(11)[0]), joint="curve")


def sword(d, q):
    for points in (((244, 22), (244, 46), (188, 102), (170, 84), (220, 22)),        # blade
                   ((150, 74), (162, 62), (210, 110), (198, 122)),                 # guard
                   ((162, 92), (180, 110), (162, 122), (150, 110))):              # grip
        d.polygon([tuple(q(*p)) for p in points], fill=255)


def heart(d, q):
    d.ellipse(q(140, 30, 194, 84), fill=255)
    d.ellipse(q(186, 30, 240, 84), fill=255)
    d.polygon([tuple(q(*p)) for p in ((145, 72), (190, 40), (235, 72), (190, 108))], fill=255)


STAFF = {"owner": (VIOLET, crown), "admin": (ORANGE, shield), "mod": (GREEN, sword), "helper": (BLUE, heart)}


def main():
    images = ROOT / "launcher/src/main/resources/net/veloclient/launcher/images"
    mark((256, 256), RED).save(images / "badges/velo.png")
    beside(mark((384, 256), RED), RED, plus).save(images / "badges/plus.png")
    shutil.copyfile(images / "badge_og.png", images / "badges/og.png")
    beside(mark((512, 256), PINK), PINK, camera).save(images / "badges/creator.png")
    glyph = ROOT / "src/client/resources/assets/velo-client/textures/font/badge_creator_glyph.png"
    beside(mark((256, 128), PINK), PINK, camera).save(glyph)
    for name, (scheme, paint) in STAFF.items():
        beside(mark((512, 256), scheme), scheme, paint).save(images / f"badges/{name}.png")
        beside(mark((256, 128), scheme), scheme, paint).save(glyph.parent / f"badge_{name}_glyph.png")


if __name__ == "__main__":
    main()
