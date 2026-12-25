"""Brings every module icon to one style: same optical size (longest side), same stroke weight, centred.

    python3 tools/icons/normalize_icons.py        # rewrites textures/icon/module/*.png in place; safe to run again
"""
from pathlib import Path

import numpy as np
from PIL import Image
from scipy import ndimage

DIR = Path(__file__).resolve().parents[2] / "src/client/resources/assets/velo-client/textures/icon/module"
SIZE = 112   # the texture
BOX = 90     # longest side of the drawing
STROKE = 9.0
UP = 8       # work resolution factor


def stroke_of(mask):
    """Median line width: twice the distance to the edge along the lines' ridges."""
    dist = ndimage.distance_transform_edt(mask)
    ridge = (dist == ndimage.maximum_filter(dist, size=3)) & (dist > 1)
    return 2 * float(np.median(dist[ridge]))


def normalize(path):
    alpha = Image.open(path).convert("RGBA").getchannel("A")
    alpha = alpha.crop(alpha.point(lambda v: 255 if v > 40 else 0).getbbox())
    big = alpha.resize((alpha.width * UP, alpha.height * UP), Image.BICUBIC)
    mask = np.pad(np.array(big) > 127, 40 * UP)
    width = stroke_of(mask)
    # scale s and grow g (per side) so that s*side + 2g = BOX and s*width + 2g = STROKE
    side = max(alpha.width, alpha.height) * UP
    s = (BOX - STROKE) * UP / (side - width)
    g = (STROKE * UP - s * width) / 2
    img = Image.fromarray((mask * 255).astype(np.uint8))
    img = img.resize((round(img.width * s), round(img.height * s)), Image.BICUBIC)
    m = np.array(img) > 127
    outside = ndimage.distance_transform_edt(~m)
    inside = ndimage.distance_transform_edt(m)
    signed = inside - outside + g          # grow or shrink evenly, round joins
    out = Image.fromarray((np.clip(signed + 0.5, 0, 1) * 255).astype(np.uint8))
    out = out.crop(out.getbbox())
    canvas = Image.new("L", (SIZE * UP, SIZE * UP), 0)
    canvas.paste(out, ((canvas.width - out.width) // 2, (canvas.height - out.height) // 2))
    icon = Image.new("RGBA", (SIZE, SIZE), (255, 255, 255, 0))
    icon.putalpha(canvas.resize((SIZE, SIZE), Image.LANCZOS))
    icon.save(path)
    return width * s / UP


for f in sorted(DIR.glob("*.png")):
    normalize(f)
print("done")
