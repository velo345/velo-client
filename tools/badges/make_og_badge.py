#!/usr/bin/env python3
"""Draws the OG badge (Velo logo in gold + "OG"): the font glyph (256 x 128, like the Velo+ one at 192 x 128) for the
game and a large copy for the launcher. Run from the repository root."""
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = "src/client/resources/assets/velo-client/"
sys.path.insert(0, "tools/brand")
import make_logo  # noqa: E402

LIT, SHADE = make_logo.GOLD


def rimmed(art):
    """`art` with a thin dark rim so it reads on any background."""
    mask = art.getchannel("A")
    dark = Image.new("RGBA", art.size, (58, 34, 4, 255))
    dark.putalpha(mask.filter(ImageFilter.MaxFilter(9)).point(lambda v: v * 200 // 255))
    dark.alpha_composite(art)
    return dark


def make(scale):
    w, h = 256 * scale, 128 * scale
    box = (round(8 * scale), round(14 * scale), round(116 * scale), round(114 * scale))
    canvas = rimmed(make_logo.draw((w, h), box, make_logo.GOLD))
    # "OG" in Sora Bold, as big as the glyph allows.
    tmask = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(tmask)
    text_x = round(122 * scale)
    room_w, room_h = w - text_x - round(6 * scale), round(96 * scale)
    size = 200 * scale
    while True:
        font = ImageFont.truetype(ROOT + "font/sora_bold.ttf", size)
        bbox = d.textbbox((0, 0), "OG", font=font)
        if bbox[2] - bbox[0] <= room_w and bbox[3] - bbox[1] <= room_h:
            break
        size -= 2
    d.text((text_x - bbox[0], (h - (bbox[3] - bbox[1])) // 2 - bbox[1]), "OG", font=font, fill=255)
    text = Image.new("RGBA", (w, h), LIT)
    text.putalpha(tmask)
    canvas.alpha_composite(rimmed(text))
    return canvas


make(1).save(ROOT + "textures/font/badge_og_glyph.png")
make(2).save("launcher/src/main/resources/net/veloclient/launcher/images/badge_og.png")
print("ok")
