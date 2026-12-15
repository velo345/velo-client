#!/usr/bin/env python3
"""Builds the Velo Christmas resource pack from the vanilla textures.

usage: gen.py <new-assets-dir> <old-assets-dir> <out-pack-dir>
  new = extracted 26.x client jar (assets/minecraft/...), old = 1.21.1 (armor + chest paths of older versions)

One palette for everything so blocks, items, armor, paintings and chests belong together:
snow white, ice blue, pine green, berry red, gold, gingerbread brown.
"""
import json, os, random, re, sys
from PIL import Image

NEW, OLD, OUT = sys.argv[1], sys.argv[2], sys.argv[3]
SNOW = (246, 250, 255)
ICE = (176, 218, 240)
PINE = (24, 104, 62)
DPINE = (14, 66, 44)
RED = (196, 32, 48)
DRED = (126, 20, 34)
GOLD = (244, 196, 62)
GING = (150, 92, 48)
CREAM = (250, 238, 214)
BULBS = [(255, 70, 70), (255, 214, 70), (90, 220, 120), (90, 170, 255)]
MC = "assets/minecraft/"


def load(base, rel):
    return Image.open(os.path.join(base, MC, rel)).convert("RGBA")


def save(img, rel):
    p = os.path.join(OUT, MC, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    img.save(p)


def copy_meta(rel):
    src = os.path.join(NEW, MC, rel + ".mcmeta")
    if os.path.exists(src):
        p = os.path.join(OUT, MC, rel + ".mcmeta")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        open(p, "w").write(open(src).read())


def lum(c):
    return (0.3 * c[0] + 0.59 * c[1] + 0.11 * c[2]) / 255.0


def mix(a, b, t):
    return tuple(int(a[i] * (1 - t) + b[i] * t) for i in range(3))


def ramp(c, dark, mid, light):
    """map brightness onto a 3-stop colour ramp"""
    l = min(1.0, lum(c) * 1.15)
    return mix(dark, mid, l * 2) if l < 0.5 else mix(mid, light, (l - 0.5) * 2)


def per_pixel(img, fn):
    out = img.copy()
    px = out.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            res = fn(x, y, (r, g, b), a)
            if res is not None:
                px[x, y] = (*res, a)
    return out


def rng(*k):
    return random.Random(hash(k) & 0xFFFFFFFF)


def snowy(img, amount, seed, top_bias=0.0):
    """snow speckle clumps on top of an image"""
    r = random.Random(seed)

    def f(x, y, c, a):
        bias = top_bias * (1 - y / max(1, img.height - 1))
        if r.random() < amount + bias:
            return mix(SNOW, ICE, r.random() * 0.25)
        return None
    return per_pixel(img, f)


# ------------------------------------------------------------------ terrain
def grass_top(img):
    r = random.Random(7)

    def f(x, y, c, a):
        l = lum(c)
        base = mix((176, 214, 196), SNOW, l)           # frosted mint
        if r.random() < 0.18:
            base = mix(base, (92, 150, 120), 0.6)      # a few needles of grass poking out
        return base
    return per_pixel(img, f)


def dirt(img):
    def f(x, y, c, a):
        return ramp(c, (58, 40, 34), (104, 72, 56), (150, 110, 88))   # cold, dark soil
    out = per_pixel(img, f)
    return snowy(out, 0.05, 11)


def grass_side(side_img, dirt_img):
    out = dirt_img.copy()
    px = out.load()
    r = random.Random(3)
    for x in range(16):
        depth = 3 + (1 if r.random() < 0.5 else 0) + (1 if r.random() < 0.2 else 0)
        for y in range(depth):
            px[x, y] = (*mix(SNOW, ICE, 0.12 + 0.15 * (y / depth) + r.random() * 0.06), 255)
        if r.random() < 0.45:
            px[x, depth] = (*mix(SNOW, ICE, 0.3), 255)
    return out


def grass_overlay(img):
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    px = out.load()
    r = random.Random(3)
    for x in range(img.width):
        depth = 3 + (1 if r.random() < 0.5 else 0) + (1 if r.random() < 0.2 else 0)
        for y in range(depth):
            px[x, y] = (*mix(SNOW, ICE, 0.12 + 0.15 * (y / depth) + r.random() * 0.06), 255)
        if r.random() < 0.45:
            px[x, depth] = (*mix(SNOW, ICE, 0.3), 255)
    return out


def leaves(img, seed, berries=None):
    """snow-laden leaves: mostly white, needles of pine green and a touch of ice, alpha shape kept"""
    r = random.Random(seed)

    def f(x, y, c, a):
        l = lum(c)
        v = r.random()
        if v < 0.55:
            return mix(SNOW, ICE, 0.1 + 0.35 * (1 - l))
        if v < 0.9:
            return mix(PINE, (70, 150, 110), l)
        return mix(DPINE, PINE, l)
    out = per_pixel(img, f)
    if berries:
        px = out.load()
        for _ in range(3):
            x, y = r.randrange(16), r.randrange(img.height)
            if px[x, y][3]:
                px[x, y] = (*berries, px[x, y][3])
    return out


def plant(img, seed):
    r = random.Random(seed)

    def f(x, y, c, a):
        l = lum(c)
        base = mix(DPINE, (150, 205, 180), min(1, l * 1.4))
        if y < img.height * 0.4 and r.random() < 0.55:
            base = mix(SNOW, ICE, r.random() * 0.3)
        return base
    return per_pixel(img, f)


def flower(img, seed):
    """keep the flower recognisable: richer colours, frost on the petals"""
    r = random.Random(seed)

    def f(x, y, c, a):
        g = c[1] > c[0] and c[1] > c[2] and c[1] > 60
        if g:
            return mix(DPINE, (110, 180, 140), lum(c))
        if y < img.height * 0.55 and r.random() < 0.18:
            return mix(SNOW, ICE, r.random() * 0.2)
        return None
    return per_pixel(img, f)


def frosted_stone(img, seed):
    return snowy(img, 0.06, seed, top_bias=0.55)


def water(img):
    def f(x, y, c, a):
        l = lum(c)
        return mix((200, 232, 255), SNOW, min(1, l * 1.1))     # the biome blue multiplies this: a pale, cold blue
    out = per_pixel(img, f)
    r = random.Random(5)
    px = out.load()
    for _ in range(img.width * img.height // 48):
        x, y = r.randrange(img.width), r.randrange(img.height)
        px[x, y] = (255, 255, 255, px[x, y][3])
    return out


def colormap(c_top, c_bot):
    img = Image.new("RGBA", (256, 256))
    px = img.load()
    for y in range(256):
        for x in range(256):
            t = (x + y) / 510.0
            px[x, y] = (*mix(c_top, c_bot, t), 255)
    return img


# ------------------------------------------------------------------ blocks of the season
def bricks(img):
    def f(x, y, c, a):
        l = lum(c)
        if l > 0.62:                                  # the mortar becomes icing
            return mix(SNOW, CREAM, 0.3)
        return ramp(c, (92, 54, 30), GING, (196, 128, 70))
    return per_pixel(img, f)


def glowstone(img):
    """warm amber crystal, a few four-point sparkles - no coloured squares"""
    out = per_pixel(img, lambda x, y, c, a: ramp(c, (150, 86, 22), (232, 160, 52), (255, 238, 170)))
    px = out.load()
    for (x, y) in ((3, 3), (11, 5), (6, 11), (13, 13), (1, 9)):
        px[x, y] = (255, 252, 232, 255)
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if 0 <= nx < 16 and 0 <= ny < 16:
                px[nx, ny] = (*mix(px[nx, ny][:3], (255, 244, 200), 0.6), 255)
    return out


def mace(img):
    """a red bauble head with gold glints on a candy-cane handle"""
    out = img.copy()
    px = out.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            l = lum((r, g, b))
            if y >= 9 and x <= 7:                       # handle
                col = RED if ((x + y) // 2) % 2 == 0 else SNOW
                px[x, y] = (*mix(mix(col, (0, 0, 0), 0.22), col, min(1, l * 1.8)), a)
            else:                                       # head
                col = ramp((int(l * 255),) * 3, (88, 12, 26), (196, 32, 48), (255, 170, 170))
                if l > 0.45 and (x * 3 + y * 5) % 7 == 0:
                    col = GOLD
                px[x, y] = (*col, a)
    return out


def wind_charge(img):
    out = per_pixel(img, lambda x, y, c, a: ramp(c, (112, 160, 214), (190, 226, 250), (255, 255, 255)))
    px = out.load()
    for (x, y) in ((8, 6), (8, 9), (7, 8), (10, 8)):
        if px[x, y][3]:
            px[x, y] = (255, 255, 255, 255)
    for (x, y) in ((8, 8),):
        px[x, y] = (150, 200, 245, 255)
    return out


def ender_pearl(img):
    """a deep green bauble: gold cap on top, a white glint"""
    out = per_pixel(img, lambda x, y, c, a: ramp(c, (8, 52, 40), (20, 110, 70), (120, 220, 170)))
    px = out.load()
    ys = [y for y in range(img.height) for x in range(img.width) if px[x, y][3]]
    top = min(ys)
    for x in range(img.width):
        for y in range(top, top + 2):
            if px[x, y][3] and abs(x - 7.5) <= 2:
                px[x, y] = (*GOLD, 255)
    px[7, max(0, top - 1)] = (*GOLD, 255) if px[7, max(0, top - 1)][3] else px[7, max(0, top - 1)]
    px[5, top + 4] = (255, 255, 255, 255)
    return out


def present_side(img, body, ribbon):
    out = Image.new("RGBA", img.size, (*body, 255))
    px = out.load()
    n = img.width
    for y in range(n):
        for x in range(n):
            if abs(x - n // 2 + 0.5) < n / 8 or (abs(y - n * 0.45) < n / 8):
                px[x, y] = (*ribbon, 255)
            if x in (0, n - 1) or y in (0, n - 1):
                px[x, y] = (*mix(body, (0, 0, 0), 0.25), 255)
    return out


def tnt_present(img, body, ribbon):
    return present_side(img, body, ribbon)


def cake(img, top):
    def f(x, y, c, a):
        l = lum(c)
        if top:
            return mix(RED, SNOW, l) if (x + y) % 5 else GOLD
        if y < 5:
            return mix(SNOW, CREAM, 0.2)
        return ramp(c, (110, 62, 38), GING, (190, 130, 80))
    return per_pixel(img, f)


# ------------------------------------------------------------------ items
def candy(img, seed=0, a=RED):
    """candy-cane stripes along the diagonal of a silhouette"""
    def f(x, y, c, al):
        l = lum(c)
        col = a if ((x + y) // 2) % 2 == 0 else SNOW
        return mix(mix(col, (0, 0, 0), 0.25), col, min(1, l * 1.6))
    return per_pixel(img, f)


def garland(img, seed):
    """a string of fairy lights wound around any tool / weapon"""
    out = img.copy()
    px = out.load()
    pts = []
    for y in range(img.height):
        for x in range(img.width):
            if px[x, y][3] > 200 and (x + y) % 6 == 3:
                pts.append((x, y))
    for i, (x, y) in enumerate(pts):
        col = BULBS[(i + seed) % 4]
        px[x, y] = (*col, 255)
        # the wire: a darker green pixel next to it
        for dx, dy in ((1, 0), (0, 1)):
            if x + dx < img.width and y + dy < img.height and px[x + dx, y + dy][3] > 200 and (x + dx + y + dy) % 6 != 3:
                px[x + dx, y + dy] = (*DPINE, 255)
                break
    return out


def ornament(img):
    """golden apple -> a hanging ornament"""
    def f(x, y, c, a):
        if c[1] > c[0] and c[1] > c[2] and y < 6:            # the leaf becomes the cap
            return GOLD
        l = lum(c)
        return ramp(c, DRED, RED, (255, 150, 150))
    out = per_pixel(img, f)
    px = out.load()
    for x in range(6, 10):
        if px[x, 2][3]:
            px[x, 2] = (*GOLD, 255)
    return out


def candy_apple(img):
    def f(x, y, c, a):
        l = lum(c)
        if c[1] > c[0] and c[1] > c[2]:
            return mix(DPINE, PINE, l)
        return ramp(c, DRED, (214, 28, 52), (255, 120, 130))
    return per_pixel(img, f)


def gingerbread(img):
    def f(x, y, c, a):
        l = lum(c)
        if l > 0.78:
            return mix(SNOW, CREAM, 0.2)                    # icing
        return ramp(c, (86, 50, 26), GING, (200, 134, 76))
    return per_pixel(img, f)


def stollen(img):
    r = random.Random(12)

    def f(x, y, c, a):
        l = lum(c)
        base = ramp(c, (110, 70, 36), (190, 140, 80), (232, 196, 130))
        if r.random() < 0.45:
            return mix(base, SNOW, 0.8)
        return base
    return per_pixel(img, f)


def cocoa(img):
    def f(x, y, c, a):
        l = lum(c)
        if c[0] > 150 and c[1] > 120 and y < img.height * 0.55:
            return SNOW if (x + y) % 3 == 0 else CREAM
        return ramp(c, (60, 36, 24), (116, 70, 44), (176, 118, 76))
    return per_pixel(img, f)


def holly_berry(img):
    def f(x, y, c, a):
        l = lum(c)
        if c[0] > c[2] and c[0] > 100:
            return ramp(c, DRED, RED, (255, 120, 120))
        return ramp(c, DPINE, PINE, (80, 160, 110))
    return per_pixel(img, f)


def snowball(img):
    out = per_pixel(img, lambda x, y, c, a: mix(ICE, SNOW, lum(c)))
    px = out.load()
    for (x, y) in ((5, 5), (9, 7), (7, 10)):
        if px[x, y][3]:
            px[x, y] = (255, 255, 255, 255)
    return out


def sugar(img):
    return per_pixel(img, lambda x, y, c, a: mix(SNOW, GOLD, (1 - lum(c)) * 0.5) if (x + y) % 4 else (255, 255, 255))


def striped_armor(img, accent):
    """white fur-like diagonal bands with bulb dots: the armour is still its material, but festive"""
    def f(x, y, c, a):
        k = (x + y) % 12
        if k < 2:
            return mix(c, SNOW, 0.6)
        if k == 6 and x % 2 == 0:
            return BULBS[((x + y) // 12) % 4]
        return mix(c, accent, 0.12)
    return per_pixel(img, f)


def painting(img, seed):
    """every painting through the same palette: deep pine shadows, berry mids, gold lights, with a snow drift on top"""
    def f(x, y, c, a):
        l = lum(c)
        return ramp(c, (14, 40, 34), (176, 40, 52), (250, 220, 150))
    out = per_pixel(img, f)
    px = out.load()
    r = random.Random(seed)
    for x in range(out.width):
        d = 1 + (1 if r.random() < 0.5 else 0) + (out.height // 40)
        for y in range(d):
            px[x, y] = (*mix(SNOW, ICE, 0.15), 255)
    for _ in range(out.width * out.height // 90):
        x, y = r.randrange(out.width), r.randrange(out.height)
        px[x, y] = (*SNOW, 255)
    return out


# ------------------------------------------------------------------ chests: wrapped presents (the model's real UV layout)
def box_faces(u, v, w, h, d):
    return {
        "top": (u + d, v, w, d),
        "bottom": (u + d + w, v, w, d),
        "left": (u, v + d, d, h),
        "front": (u + d, v + d, w, h),
        "right": (u + d + w, v + d, d, h),
        "back": (u + 2 * d + w, v + d, w, h),
    }


def paint_face(px, rect, kind, body, ribbon, dots):
    """one face of a wrapped box: plain paper with a regular dot grid, a 2-pixel ribbon through the middle of every side,
    and a cross on top and bottom - the bands meet on every edge, and lid and base share the same columns"""
    x0, y0, rw, rh = rect
    cx, cy = (rw - 1) / 2, (rh - 1) / 2
    for yy in range(rh):
        for xx in range(rw):
            col = body
            if xx % 4 == 1 and yy % 4 == 1:
                col = mix(body, SNOW, 0.85 if dots else 0.18)
            band = abs(xx - cx) <= 0.6
            if kind in ("top", "bottom"):
                band = band or abs(yy - cy) <= 0.6
            if band:
                col = ribbon if (xx + yy) % 5 else mix(ribbon, (255, 255, 255), 0.25)
            px[x0 + xx, y0 + yy] = (*col, 255)
    if kind == "top":                      # the knot of the bow
        for dy in (-2, -1, 0, 1, 2):
            for dx in (-2, -1, 0, 1, 2):
                if abs(dx) + abs(dy) <= 2 and abs(dx) != 0 or abs(dx) + abs(dy) <= 1:
                    px[x0 + int(cx + 0.5) + dx, y0 + int(cy + 0.5) + dy] = (*mix(ribbon, (0, 0, 0), 0.18 if (dx + dy) % 2 else 0.0), 255)


def chest_present(img, body, ribbon, double_side=None, dots=False):
    """paint paper and ribbon on each face of lid / base / lock of a chest texture"""
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    px = out.load()
    w = 14 if double_side is None else 15

    def paint(rect, kind):
        paint_face(px, rect, kind, body, ribbon, dots)

    for nm, rect in box_faces(0, 0, w, 5, 14).items():
        paint(rect, nm)
    for nm, rect in box_faces(0, 19, w, 10, 14).items():
        paint(rect, nm)
    for nm, (x0, y0, rw, rh) in box_faces(0, 0, 2, 4, 1).items():
        for yy in range(rh):
            for xx in range(rw):
                px[x0 + xx, y0 + yy] = (*GOLD, 255)
    return out


def shulker_present(img, body, ribbon):
    """a shulker box as a present in its dye colour: diagonal ribbon bands and a bow-coloured head"""
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    px = out.load()

    def paint(rect, kind):
        paint_face(px, rect, kind, body, ribbon, False)

    for nm, rect in box_faces(0, 0, 16, 12, 16).items():
        paint(rect, nm)
    for nm, rect in box_faces(0, 28, 16, 8, 16).items():
        paint(rect, nm)
    for nm, (x0, y0, rw, rh) in box_faces(0, 52, 6, 6, 6).items():
        for yy in range(rh):
            for xx in range(rw):
                px[x0 + xx, y0 + yy] = (*ribbon, 255)
    return out


SHULKER = {
    "white": ((236, 240, 246), RED), "orange": ((232, 128, 32), PINE), "magenta": ((196, 70, 190), GOLD),
    "light_blue": ((86, 170, 226), SNOW), "yellow": ((240, 206, 56), RED), "lime": ((120, 200, 40), RED),
    "pink": ((240, 140, 176), SNOW), "gray": ((84, 90, 98), GOLD), "light_gray": ((160, 164, 168), RED),
    "cyan": ((24, 150, 164), GOLD), "purple": ((128, 60, 190), GOLD), "blue": ((52, 70, 190), SNOW),
    "brown": ((120, 76, 44), GOLD), "green": (PINE, RED), "red": (RED, SNOW), "black": ((40, 42, 50), GOLD),
}


def main():
    # ---- colour maps and fixed-tint models: leaves, grass and the grass blocks are painted, not tinted
    save(colormap((226, 240, 244), (176, 214, 200)), "textures/colormap/foliage.png")
    save(colormap((214, 236, 226), (168, 208, 190)), "textures/colormap/grass.png")
    for rel in ("models/block/leaves.json", "models/block/tinted_cross.json", "models/block/grass_block.json"):
        s = open(os.path.join(NEW, MC, rel)).read()
        s = re.sub(r',\s*"tintindex"\s*:\s*\d+', "", s)
        s = re.sub(r'"tintindex"\s*:\s*\d+\s*,?', "", s)
        p = os.path.join(OUT, MC, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        open(p, "w").write(s)

    B = "textures/block/"
    save(grass_top(load(NEW, B + "grass_block_top.png")), B + "grass_block_top.png")
    d = dirt(load(NEW, B + "dirt.png"))
    save(d, B + "dirt.png")
    save(dirt(load(NEW, B + "coarse_dirt.png")), B + "coarse_dirt.png")
    save(grass_side(None, d), B + "grass_block_side.png")
    save(grass_overlay(load(NEW, B + "grass_block_side_overlay.png")), B + "grass_block_side_overlay.png")
    for i, n in enumerate(["oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "azalea", "flowering_azalea", "pale_oak"]):
        rel = B + n + "_leaves.png"
        if os.path.exists(os.path.join(NEW, MC, rel)):
            ber = {"spruce": RED, "flowering_azalea": (255, 140, 190), "cherry": (255, 170, 205)}.get(n)
            save(leaves(load(NEW, rel), 100 + i, ber), rel)
            copy_meta(rel)
    for i, n in enumerate(["short_grass", "fern", "tall_grass_bottom", "tall_grass_top", "large_fern_bottom", "large_fern_top"]):
        rel = B + n + ".png"
        if os.path.exists(os.path.join(NEW, MC, rel)):
            save(plant(load(NEW, rel), 200 + i), rel)
    for i, n in enumerate(["poppy", "dandelion", "cornflower", "red_tulip", "orange_tulip", "pink_tulip", "white_tulip", "azure_bluet",
                           "oxeye_daisy", "allium", "blue_orchid", "lily_of_the_valley", "torchflower", "sunflower_front", "sunflower_back", "lilac_top", "lilac_bottom",
                           "rose_bush_top", "rose_bush_bottom", "peony_top", "peony_bottom", "wildflowers", "pink_petals", "golden_dandelion"]):
        rel = B + n + ".png"
        if os.path.exists(os.path.join(NEW, MC, rel)):
            save(flower(load(NEW, rel), 300 + i), rel)
            copy_meta(rel)
    for n in ("water_still", "water_flow"):
        rel = B + n + ".png"
        save(water(load(NEW, rel)), rel)
        copy_meta(rel)
    save(bricks(load(NEW, B + "bricks.png")), B + "bricks.png")
    save(glowstone(load(NEW, B + "glowstone.png")), B + "glowstone.png")
    for part in ("side", "top", "bottom"):
        rel = B + "tnt_%s.png" % part
        base = load(NEW, rel)
        save(tnt_present(base, RED, GOLD) if part != "bottom" else base, rel)
    for part in ("top", "side", "bottom", "inner"):
        rel = B + "cake_%s.png" % part
        if os.path.exists(os.path.join(NEW, MC, rel)):
            save(cake(load(NEW, rel), part == "top"), rel)
    for n, body, rib in (("red_wool", RED, GOLD), ("green_wool", PINE, RED)):
        pass

    # ---- items
    I = "textures/item/"
    for n in ("cookie",):
        save(gingerbread(load(NEW, I + n + ".png")), I + n + ".png")
    save(candy_apple(load(NEW, I + "apple.png")), I + "apple.png")
    save(ornament(load(NEW, I + "golden_apple.png")), I + "golden_apple.png")
    save(stollen(load(NEW, I + "bread.png")), I + "bread.png")
    for n in ("mushroom_stew", "beetroot_soup", "rabbit_stew", "suspicious_stew"):
        if os.path.exists(os.path.join(NEW, MC, I + n + ".png")):
            save(cocoa(load(NEW, I + n + ".png")), I + n + ".png")
    for n in ("sweet_berries", "glow_berries"):
        save(holly_berry(load(NEW, I + n + ".png")), I + n + ".png")
    save(snowball(load(NEW, I + "snowball.png")), I + "snowball.png")
    save(sugar(load(NEW, I + "sugar.png")), I + "sugar.png")
    save(mace(load(NEW, I + "mace.png")), I + "mace.png")
    save(wind_charge(load(NEW, I + "wind_charge.png")), I + "wind_charge.png")
    save(ender_pearl(load(NEW, I + "ender_pearl.png")), I + "ender_pearl.png")
    save(candy(load(NEW, I + "carrot.png")), I + "carrot.png")
    save(candy(load(NEW, I + "stick.png")), I + "stick.png")
    save(per_pixel(load(NEW, I + "pumpkin_pie.png"), lambda x, y, c, a: ramp(c, (90, 50, 30), (190, 100, 50), SNOW) if (x + y) % 3 else GOLD), I + "pumpkin_pie.png")
    save(per_pixel(load(NEW, I + "cake.png"), lambda x, y, c, a: ramp(c, DRED, RED, SNOW)), I + "cake.png")
    seed = 0
    for tier in ("wooden", "stone", "iron", "golden", "diamond", "netherite", "copper"):
        for tool in ("sword", "axe", "pickaxe", "shovel", "hoe", "spear"):
            rel = I + "%s_%s.png" % (tier, tool)
            if os.path.exists(os.path.join(NEW, MC, rel)):
                seed += 1
                save(garland(load(NEW, rel), seed), rel)
    for n in ("bow", "bow_pulling_0", "bow_pulling_1", "bow_pulling_2", "crossbow_standby", "trident", "fishing_rod", "shears", "flint_and_steel"):
        rel = I + n + ".png"
        if os.path.exists(os.path.join(NEW, MC, rel)):
            seed += 1
            save(garland(load(NEW, rel), seed), rel)
    for mat, accent in (("iron", ICE), ("golden", GOLD), ("diamond", ICE), ("netherite", (90, 60, 70)), ("chainmail", SNOW), ("copper", GOLD), ("turtle", PINE)):
        for piece in ("helmet", "chestplate", "leggings", "boots"):
            rel = I + "%s_%s.png" % (mat, piece)
            if os.path.exists(os.path.join(NEW, MC, rel)):
                save(striped_armor(load(NEW, rel), accent), rel)
    # worn armour: new layout (humanoid / humanoid_leggings) and the old one
    for mat, accent in (("iron", ICE), ("gold", GOLD), ("diamond", ICE), ("netherite", (90, 60, 70)), ("chainmail", SNOW), ("copper", GOLD), ("turtle_scute", PINE)):
        for sub in ("humanoid", "humanoid_leggings"):
            rel = "textures/entity/equipment/%s/%s.png" % (sub, mat)
            if os.path.exists(os.path.join(NEW, MC, rel)):
                save(striped_armor(load(NEW, rel), accent), rel)
        for layer in (1, 2):
            m2 = "gold" if mat == "gold" else ("turtle" if mat == "turtle_scute" else mat)
            rel = "textures/models/armor/%s_layer_%d.png" % (m2, layer)
            if os.path.exists(os.path.join(OLD, MC, rel)):
                save(striped_armor(load(OLD, rel), accent), rel)

    # ---- chests as presents (single, double halves, trapped): the model itself looks wrapped, no cover needed
    for base_dir, names in ((NEW, ("normal", "normal_left", "normal_right", "trapped", "trapped_left", "trapped_right", "christmas", "christmas_left", "christmas_right")),):
        for n in names:
            rel = "textures/entity/chest/%s.png" % n
            if not os.path.exists(os.path.join(base_dir, MC, rel)):
                rel2 = rel
                if not os.path.exists(os.path.join(OLD, MC, rel)):
                    continue
                src = load(OLD, rel)
            else:
                src = load(base_dir, rel)
            body, rib = (PINE, RED) if n.startswith("trapped") else (RED, GOLD)
            if n.startswith("christmas"):
                body, rib = (PINE, GOLD)
            side = None if n in ("normal", "trapped", "christmas") else "double"
            if n.startswith("trapped"):
                body, rib = (18, 84, 70), (250, 244, 232)          # deep teal paper with snowflake dots, cream ribbon
            save(chest_present(src, body, rib, side, dots=n.startswith("trapped")), rel)
    for color, (body, rib) in SHULKER.items():
        for rel in ("textures/entity/shulker/shulker_%s.png" % color,):
            if os.path.exists(os.path.join(NEW, MC, rel)):
                save(shulker_present(load(NEW, rel), body, rib), rel)
    if os.path.exists(os.path.join(NEW, MC, "textures/entity/shulker/shulker.png")):
        save(shulker_present(load(NEW, "textures/entity/shulker/shulker.png"), (160, 120, 190), GOLD), "textures/entity/shulker/shulker.png")

    # ---- paintings
    pdir = os.path.join(NEW, MC, "textures/painting")
    for i, f in enumerate(sorted(os.listdir(pdir))):
        if f.endswith(".png"):
            save(painting(load(NEW, "textures/painting/" + f), 500 + i), "textures/painting/" + f)

    # 1.21.9+ formats: min_format / max_format; build.gradle.kts rewrites these two lines for the older versions
    open(os.path.join(OUT, "pack.mcmeta"), "w").write(
        '{\n\t"pack": {\n\t\t"description": "Velo Christmas - snowy terrain, present chests, candy and lights on tools, festive armor and paintings. Switched by the Christmas Mode module",\n'
        '\t\t"min_format": 69,\n\t\t"max_format": 999\n\t}\n}\n')

main()
