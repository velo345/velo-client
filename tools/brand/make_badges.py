#!/usr/bin/env python3
"""The name badges: Velo is the mark itself (make_logo.py), OG the mark in gold, Velo+ the mark with its plus
(cosmetics/make_plus_badge.py), every other badge only its own sign.

    python3 tools/brand/make_badges.py      (rewrites the launcher's badges and the game's glyphs)

The game's velo glyph is not touched."""
import sys

from PIL import Image, ImageDraw

from make_logo import GOLD, RED, ROOT, draw

sys.path.insert(0, str(ROOT / "tools/cosmetics"))
from make_plus_badge import compose  # noqa: E402

PINK = ("#ff5cac", "#db3089")
# the team: a colour per level; one shield for all staff, the crown for the owner
DARK_RED, ORANGE, BLUE, GREEN = ("#b3152c", "#7d0b1d"), ("#ff8f3d", "#e56a14"), ("#4aa0ff", "#216fe0"), ("#43d482", "#1fa45c")
S = 4                                                    # supersampling for the flat shapes


def icon(side, scheme, paint):
    """A two-tone sign (lit above, shaded below) alone in a square of `side` px; `paint` draws it on a 256 x 128 grid."""
    k = 4 * S
    mask = Image.new("L", (256 * k, 128 * k), 0)
    paint(ImageDraw.Draw(mask), lambda *p: [c * k for c in p])
    mask = mask.crop(mask.getbbox())
    two = Image.new("RGBA", mask.size, scheme[0])
    ImageDraw.Draw(two).rectangle((0, mask.height // 2, mask.width, mask.height), fill=scheme[1])
    art = Image.new("RGBA", mask.size, (0, 0, 0, 0))
    art.paste(two, (0, 0), mask)
    return centred(art, (side, side))


def centred(art, size):
    """`art` scaled to fit a clear picture of `size`."""
    k = min(size[0] * 0.96 / art.width, size[1] * 0.96 / art.height)
    art = art.resize((round(art.width * k), round(art.height * k)), Image.LANCZOS)
    out = Image.new("RGBA", size, (0, 0, 0, 0))
    out.alpha_composite(art, ((size[0] - art.width) // 2, (size[1] - art.height) // 2))
    return out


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


# partners: their own logo alone, no mark of ours; the badge is square
# (picture, crop as fractions). MythicEmpire is the dragon alone: the lettering below it is unreadable at badge size
PARTNERS = {"luckysmp": ("luckysmp/icon.png", (0, 0, 1, 1)), "mythicempire": ("mythicempire/logo.webp", (0.14, 0.08, 0.86, 0.43))}


def partner(side, picture, crop):
    """The partner's logo, trimmed and centred in a square of `side` px."""
    art = Image.open(ROOT / "velo-site/assets/partners" / picture).convert("RGBA")
    art = art.crop(tuple(round(f * (art.width if i % 2 == 0 else art.height)) for i, f in enumerate(crop)))
    art = art.crop(art.getchannel("A").point(lambda a: 255 if a > 90 else 0).getbbox())
    k = side / max(art.size)
    art = art.resize((round(art.width * k), round(art.height * k)), Image.LANCZOS)
    out = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    out.alpha_composite(art, ((side - art.width) // 2, (side - art.height) // 2))
    return out


def main():
    images = ROOT / "launcher/src/main/resources/net/veloclient/launcher/images"
    glyphs = ROOT / "src/client/resources/assets/velo-client/textures/font"
    side = 256
    box = (side * 0.016, side * 0.116, side * 0.984, side * 0.884)
    draw((side, side), box, RED).save(images / "badges/velo.png")
    gold = draw((side, side), box, GOLD)
    gold.save(images / "badges/og.png")
    gold.resize((128, 128), Image.LANCZOS).save(glyphs / "badge_og_glyph.png")
    # the wide picture of the OG dialog and account row: the same mark, centred
    centred(gold.crop(gold.getbbox()), (512, 256)).save(images / "badge_og.png")
    compose(2).save(images / "badges/plus.png")
    compose().save(glyphs / "badge_plus_glyph.png")
    signs = {"creator": (PINK, camera), **STAFF}
    for name, (scheme, paint) in signs.items():
        icon(side, scheme, paint).save(images / f"badges/{name}.png")
        icon(128, scheme, paint).save(glyphs / f"badge_{name}_glyph.png")
    for name, (picture, crop) in PARTNERS.items():
        partner(side, picture, crop).save(images / f"badges/{name}.png")
        partner(128, picture, crop).save(glyphs / f"badge_{name}_glyph.png")

if __name__ == "__main__":
    main()
