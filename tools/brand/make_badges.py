#!/usr/bin/env python3
"""The name badges, drawn from the logo's own geometry (make_logo.py).

    python3 tools/brand/make_badges.py      (rewrites the launcher's badges and the game's creator and staff glyphs)

The game's velo, plus and OG glyphs are not touched. OG is the launcher's gold picture."""
import shutil

from PIL import Image, ImageDraw

from make_logo import RED, ROOT, draw

PINK = ("#ff5cac", "#db3089")
# the team: a colour per level; one shield for all staff, the crown for the owner
DARK_RED, ORANGE, BLUE, GREEN = ("#b3152c", "#7d0b1d"), ("#ff8f3d", "#e56a14"), ("#4aa0ff", "#216fe0"), ("#43d482", "#1fa45c")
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
    """The team's crest: a shield with an inner ring."""
    outline = ((148, 36), (192, 24), (236, 36), (234, 72), (218, 92), (192, 108), (166, 92), (150, 72))
    for scale, fill in ((1.0, 255), (0.66, 0), (0.36, 255)):
        d.polygon([tuple(q(192 + (x - 192) * scale, 63 + (y - 63) * scale)) for x, y in outline], fill=fill)


def flask(d, q):
    """The tester's flask: neck, body and the liquid line with two bubbles."""
    d.rounded_rectangle(q(162, 22, 222, 34), radius=q(5)[0], fill=255)
    d.polygon([tuple(q(*p)) for p in ((172, 34), (212, 34), (212, 54), (240, 96), (232, 108), (152, 108), (144, 96), (172, 54))], fill=255)
    d.polygon([tuple(q(*p)) for p in ((182, 34), (202, 34), (202, 58), (210, 70), (174, 70), (182, 58))], fill=0)
    d.ellipse(q(174, 80, 186, 92), fill=0)
    d.ellipse(q(196, 90, 204, 98), fill=0)


TEAL = ("#2fe3d6", "#10a9b4")
STAFF = {"tester": (TEAL, flask), "owner": (DARK_RED, crown), "admin": (ORANGE, shield), "mod": (BLUE, shield), "helper": (GREEN, shield)}


# the lucky block's 16 x 16 face: o outline, y gold, l light, d shade, r rivet, w the white ?, k its shadow
LUCKY_FACE = [
    "oooooooooooooooo",
    "ollllllllllllldo",
    "olryyyyyyyyyyrdo",
    "olyyywwwwwwyyydo",
    "olyywwwwwwwwyydo",
    "olyywwkkkkwwkydo",
    "olyyykkyyywwkydo",
    "olyyyyyywwwwkydo",
    "olyyyyywwwkkkydo",
    "olyyyyywwkyyyydo",
    "olyyyyyykkyyyydo",
    "olyyyyywwyyyyydo",
    "olyyyyywwkyyyydo",
    "olryyyyykkyyyrdo",
    "oddddddddddddddo",
    "oooooooooooooooo",
]
LUCKY_COLOURS = {"o": (140, 74, 0), "y": (255, 186, 24), "l": (255, 222, 82), "d": (222, 138, 0), "r": (150, 82, 0),
                 "w": (255, 255, 255), "k": (168, 92, 0)}


LUCKY_MARK = ("#ffd23f", "#e8920a")


def lucky(size):
    """The lucky block as the game shows a block item: top, left and right face of a cube, sharp pixels."""
    face = Image.new("RGBA", (16, 16))
    face.putdata([(*LUCKY_COLOURS[c], 255) for row in LUCKY_FACE for c in row])
    n, k = 256, S
    out = Image.new("RGBA", (n * k, n * k), (0, 0, 0, 0))

    def side(corner, ux, uy, light):
        tex = face.point([min(255, round(v * light)) for v in range(256)] * 3 + list(range(256)))
        a, b, c, d = ux[0] * k / 16, uy[0] * k / 16, ux[1] * k / 16, uy[1] * k / 16
        det = a * d - b * c
        ox, oy = corner[0] * k, corner[1] * k
        inverse = (d / det, -b / det, (b * oy - d * ox) / det, -c / det, a / det, (c * ox - a * oy) / det)
        out.alpha_composite(tex.transform(out.size, Image.AFFINE, inverse, Image.NEAREST))

    side((128, 6), (116, 60), (-116, 60), 1.12)          # top
    side((12, 66), (116, 60), (0, 124), 0.94)            # left
    side((128, 126), (116, -60), (0, 124), 0.72)         # right
    # the gold mark on the left like every badge, the block on the right
    canvas = mark(size, LUCKY_MARK)
    block = round(size[1] * 0.94)
    canvas.alpha_composite(out.resize((block, block), Image.LANCZOS), (size[1] + (size[0] - size[1] - block) // 2, (size[1] - block) // 2))
    return canvas


# partners: our mark in their colour, their picture beside it. (colours, picture, crop as fractions)
PARTNERS = {
    # the dragon alone: the lettering below it is unreadable at badge size
    "mythicempire": (("#c65bff", "#8d22d6"), "mythicempire/logo.webp", (0.14, 0.08, 0.86, 0.43)),
}


def partner(size, scheme, picture, crop):
    """The mark with the partner's picture fitted into the right half of a badge `size`."""
    out = mark(size, scheme)
    art = Image.open(ROOT / "velo-site/assets/partners" / picture).convert("RGBA")
    art = art.crop(tuple(round(f * (art.width if i % 2 == 0 else art.height)) for i, f in enumerate(crop)))
    art = art.crop(art.getchannel("A").point(lambda a: 255 if a > 90 else 0).getbbox())
    w, h = size
    k = min(w / 2 * 0.98 / art.width, h * 0.84 / art.height)
    art = art.resize((round(art.width * k), round(art.height * k)), Image.LANCZOS)
    out.alpha_composite(art, (h + (w - h - art.width) // 2, (h - art.height) // 2))
    return out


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
    lucky((512, 256)).save(images / "badges/luckysmp.png")
    lucky((256, 128)).save(glyph.parent / "badge_luckysmp_glyph.png")
    for name, (scheme, picture, crop) in PARTNERS.items():
        partner((512, 256), scheme, picture, crop).save(images / f"badges/{name}.png")
        partner((256, 128), scheme, picture, crop).save(glyph.parent / f"badge_{name}_glyph.png")


if __name__ == "__main__":
    main()
