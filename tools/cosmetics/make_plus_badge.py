#!/usr/bin/env python3
"""Draws the Velo+ badge: the Velo logo with a red plus behind it, 192 x 128 (the logo cell plus a
64 px plus cell) -> textures/font/badge_plus_glyph.png (a chat / nametag font glyph, and drawn directly in
the tab list)."""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "src/client/resources/assets/velo-client/textures/font/badge_plus_glyph.png"


def compose(scale=1):
    """The mark with the plus behind it, one picture of (192 x 128) * scale."""
    w, h, k = 192 * scale, 128 * scale, 4 * scale
    logo = Image.open(ROOT / "Logo.png").convert("RGBA").resize((h, h), Image.LANCZOS)
    big = Image.new("RGBA", (192 * k, 128 * k), (0, 0, 0, 0))
    d = ImageDraw.Draw(big)
    cx, cy, arm, thick = 160 * k, 64 * k, 24 * k, 15 * k
    # flat, like the mark: every bar split down its middle, one half lit and one shaded
    d.rectangle([cx - arm, cy - thick / 2, cx + arm, cy + thick / 2], fill=(198, 15, 42, 255))
    d.rectangle([cx - thick / 2, cy - arm, cx + thick / 2, cy + arm], fill=(198, 15, 42, 255))
    d.rectangle([cx - arm, cy - thick / 2, cx + arm, cy], fill=(238, 36, 62, 255))
    d.rectangle([cx - thick / 2, cy - arm, cx, cy + arm], fill=(238, 36, 62, 255))
    out = big.resize((w, h), Image.LANCZOS)
    out.alpha_composite(logo, (0, 0))
    return out


def main():
    out = compose()
    OUT.parent.mkdir(parents=True, exist_ok=True)
    out.save(OUT, optimize=True)
    out.save(ROOT / "launcher/src/main/resources/net/veloclient/launcher/images/velo-plus-badge.png", optimize=True)
    out.resize((48, 32), Image.LANCZOS).save(ROOT / "legacy/src/main/resources/assets/velo-client/textures/gui/badge_plus.png", optimize=True)
    print("wrote", OUT.relative_to(ROOT), "and the launcher and 1.8.9 copies")


if __name__ == "__main__":
    main()
