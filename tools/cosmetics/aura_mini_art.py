"""The small textures of the block-model auras (Busy Bees, Mine Coaster, ...): faces of blocks and mobs, items, particles.

Everything that is Minecraft's own is cut out of the game's textures (the client jar in Gradle's cache), a box face at a time, the
way the game maps them; the rest is drawn here. The cells (SIZE px, STEP apart, COLUMNS to a row) lie below the aura atlas'
8 x 8 grid. The constants AuraEffects needs (shape numbers, faces of each box, side edges of the items) are written into it between
its "mini textures" marks, so after a change here run aura_pixel_art.py and then launcher-rs/gate/ui/effects-gen.sh.
"""
import io
import pathlib
import re
import zipfile

import numpy as np
from PIL import Image

import aura_anim_art
import aura_anim_more
import killfx_anim_art

ROOT = pathlib.Path(__file__).resolve().parents[2]
JAVA = ROOT / "src/client/java/net/veloclient/velo/client/cosmetics/aura/AuraEffects.java"
JAR = pathlib.Path.home() / ".gradle/caches/fabric-loom/1.21.11/minecraft-client.jar"
SIZE, STEP, COLUMNS, TOP, HEIGHT = 48, 50, 40, 2048, 2048
SHAPES, MOST = 100, 156


def c(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255, 255)


def g(v):
    b = int(round(max(0, min(1, v)) * 255))
    return (b, b, b, 255)


def art(rows, pal):
    px = np.zeros((len(rows), len(rows[0]), 4), np.uint8)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                px[y, x] = pal[ch]
    return px


def grey(px):
    """Without its colour, the brightest pixel white: the twin to tint in a chosen colour."""
    out = px.copy()
    lum = px[..., :3].max(axis=2).astype(float)
    out[..., :3] = np.clip(lum * 255 / max(1, lum.max()), 0, 255).astype(np.uint8)[..., None]
    return out


def cut(px, mask):
    """The picture without the masked pixels."""
    out = px.copy()
    out[mask] = 0
    return out


def twins(run):
    """A run of frames in grey: its darkest shade a third as bright as its brightest, so the drawing survives any tint."""
    lum = [px[..., :3] @ np.array((0.3, 0.59, 0.11)) for px in run]
    seen = np.concatenate([v[px[..., 3] > 0] for v, px in zip(lum, run)])
    low, high = seen.min(), seen.max()
    # shades that are nearly alike stay alike
    floor = low / max(1, high)
    floor = floor if floor > 0.75 else min(0.32, floor)
    out = []
    for px, v in zip(run, lum):
        px = px.copy()
        k = floor + (1 - floor) * (v - low) / (high - low) if high > low else np.ones_like(v)
        # half way to the plain grey twin: that one alone is flat, this one alone is dark
        px[..., :3] = np.clip(k * 127 + grey(px)[..., 0] * 0.5, 0, 255).astype(np.uint8)[..., None]
        out.append(px)
    return out


# The dragons' heads: 1-4 their hide (tinted), G g d the trim (tinted in a second colour), the rest keeps its colour.
HIDE = {"1": 1.0, "2": 0.84, "3": 0.66, "4": 0.4}
TRIM = {"G": 1.0, "g": 0.78, "d": 0.5}
OWN = {"W": 0xFFF8E4, "w": 0xD8C6A2, "k": 0x150C12, "m": 0x4A0E18, "t": 0xF0566E}
# side pictures look to the left; top pictures have the nose at the bottom
DRAGON = {
    "SKULL": {
        "side": ["222121212133", "211212121213", "111121212133", "111112121213", "111111111GG3", "1111111GGgg3", "311111Ggg333", "W3111111GGG3", "mW3111Ggggg3", "mm33111133GG",
                 "33332222gg33", "444433333444"],
        "front": ["22221GGGG12222", "2221GGddGG1222", "22121GGGG12122", "222121GG121222", "22212gGGg21222", "22221gGGg12222", "3222gGGGGg2223", "33222222222233",
                  "mm3333333333mm", "mmmmmmmmmmmmmm", "33333333333333", "44444444444444"],
        "top": ["33332GGGG23333", "32323gGGg32323", "23232GGGG23232", "32323gGGg32323", "23232GGGG23232", "32323gGGg32323", "22222GGGG22222", "21212gGGg21212",
                "12121GGGG12121", "21212gGGg21212", "11111GGGG11111", "11111gGGg11111"],
    },
    "SNOUT": {
        "side": ["11112323232", "1kk11212121", "11k11121212", "GGGGGGGGGGG", "gWWgWggWgWg", "mWWmWmmWmWm"],
        "front": ["1122222211", "1111GG1111", "1kk1GG1kk1", "GGGGGGGGGG", "gWWgWWgWWg", "mWWmmmmWWm"],
        "top": ["32gGGGGg23", "2322222232", "32gGGGGg23", "2322222232", "21gGGGGg12", "1211111121", "11gGGGGg11", "1111111111", "111GGGG111", "1111GG1111", "2111111112"],
    },
    "JAW": {
        "side": ["mWmmWmWmWmm", "11W11111111", "22222233333", "ggggggggggg"],
        "front": ["mWmmmmmWm", "1W11111W1", "222222222", "ggggggggg"],
        "top": ["mmmmmmmmm", "Wmmtttmmm", "mmmtttmmW", "Wmmtttmmm", "mmmtttmmW", "Wmmtttmmm", "mmmtttmmW", "Wmmtttmmm", "mmmtttmmW", "WWmtttmWW", "mWWmmmWWm"],
    },
    "EYE": {
        "side": ["dddddd", "dddWWd", "WWkkWd", "WWkkWd", "wWkkwd", "dwwwdd"],
        "front": ["dddddd", "ddddWW", "dWkkWW", "dWkkWW", "dwkkWw", "ddwwwd"],
        "top": ["GG", "GG"],
    },
}


class Sheet:
    """Collects the cells (equal pictures once) and the Java constants pointing at them."""

    def __init__(self):
        self.cells, self.known, self.java, self.dyed = [], {}, [], {}
        self.jar = zipfile.ZipFile(JAR)

    def tex(self, name):
        return np.array(Image.open(io.BytesIO(self.jar.read("assets/minecraft/textures/" + name + ".png"))).convert("RGBA"))

    def add(self, px, fresh=False):
        key = (px.shape, px.tobytes())
        if fresh or key not in self.known:
            self.known[key] = SHAPES + len(self.cells)
            self.cells.append(px)
        return self.known[key]

    def run(self, name, *pictures):
        """Cells one after another, the first one's number a constant."""
        first = [self.add(px, True) for px in pictures][0]
        self.java.append(f"private static final int {name} = {first};")

    def ints(self, name, values):
        self.java.append(f"private static final int[] {name} = {{{', '.join(str(v) if v < 4096 else '0x%06X' % v for v in values)}}};")

    def dye(self, shapes, keep=lambda r, g, b: False, bleach=False, deep=1.5):
        """In a chosen colour these pictures are only dyed where keep(r, g, b) says no; bleach takes the colour out of the rest,
        deep over 1 darkens the middle shades."""
        shapes = sorted({n for n in shapes if n >= 0})
        run = [self.cells[n - SHAPES] for n in shapes]
        masks = [np.array([[bool(q[3]) and bool(keep(*map(int, q[:3]))) for q in row] for row in px]) for px in run]
        rest = [cut(px, m) for px, m in zip(run, masks)]
        full = [k for k, px in enumerate(rest) if px[..., 3].any()]
        grey_ones = dict(zip(full, twins([rest[k] for k in full]))) if full else {}
        for px in grey_ones.values():
            px[..., :3] = np.round((px[..., :3] / 255.0) ** deep * 255).astype(np.uint8)
        for k, (n, px, m) in enumerate(zip(shapes, run, masks)):
            own = px if k not in grey_ones and not bleach else cut(px, ~m)
            self.dyed[n] = grey_ones.get(k), (grey(own) if bleach else own) if m.any() else None

    def box(self, px, u, v, dx, dy, dz, only="frlbtu", mirror=False):
        """The faces of a model box as the game unwraps them: front, right (low x), left, back, top, underside; -1 for none."""
        spots = {"f": (u + dz, v + dz, dx, dy), "r": (u, v + dz, dz, dy), "l": (u + dz + dx, v + dz, dz, dy), "b": (u + 2 * dz + dx, v + dz, dx, dy),
                 "t": (u + dz, v, dx, dz), "u": (u + dz + dx, v, dx, dz)}
        if mirror:
            spots["r"], spots["l"] = spots["l"], spots["r"]
        cuts = {}
        for side in "frlbtu":
            x, y, w, h = spots[side]
            if side in only and w and h:
                cut = px.take(range(y, y + h), 0, mode="wrap").take(range(x, x + w), 1, mode="wrap")
                cut = cut[::-1] if side == "u" else cut
                cuts[side] = cut[:, ::-1] if mirror else cut
        if 0 in (dx, dy, dz):
            # a flat one: where one side has nothing the other shows through
            one, two = [k for k in "frtblu" if k in cuts]
            turn = (lambda p: p[::-1]) if one == "t" else (lambda p: p[:, ::-1])
            cuts[one], cuts[two] = over(turn(cuts[two]), cuts[one]), over(turn(cuts[one]), cuts[two])
        return [self.add(cuts[k].copy()) if k in cuts and cuts[k][..., 3].any() else -1 for k in "frlbtu"]

    def item(self, px):
        """The edges of an item's flat picture given thickness, as (where, colour) pairs: side << 15 | line << 10 | start << 5 | length."""
        solid = np.pad(px[..., 3] > 0, 1)
        out = []
        for side, (dy, dx) in enumerate(((-1, 0), (1, 0), (0, -1), (0, 1))):
            for line in range(16):
                last = None
                for k in range(16):
                    y, x = (line, k) if side < 2 else (k, line)
                    if not solid[y + 1, x + 1] or solid[y + 1 + dy, x + 1 + dx]:
                        last = None
                        continue
                    rgb = int(px[y, x, 0]) << 16 | int(px[y, x, 1]) << 8 | int(px[y, x, 2])
                    if last == rgb:
                        out[-2] += 1
                    else:
                        out += [side << 15 | line << 10 | k << 5 | 1, rgb]
                    last = rgb
        return out


def times(px, h):
    out = px.astype(float)
    out[..., :3] *= np.array(c(h)[:3]) / 255
    return out.round().astype(np.uint8)


def over(a, b):
    """b on top of a (both either clear or solid)."""
    out = a.copy()
    out[b[..., 3] > 0] = b[b[..., 3] > 0]
    return out


def build():
    s = Sheet()
    block = lambda n: s.tex("block/" + n)[:16]
    s.run("M_WHITE", np.full((1, 1, 4), 255, np.uint8))
    # our own: dragon scales, a butterfly's wings on one side (hinge left, front up), a dragon's wing, all tinted
    s.run("M_SCALES", art(["abababab", "bcbcbcbc", "abacabac", "cbcbcbcb", "abababab", "bcbcbcbc", "acabacab", "cbcbcbcb"], {"a": g(1.0), "b": g(0.82), "c": g(0.64)}))
    s.run("M_WING", art(["..kkkkkk", ".kaaakwk", "kaaaakak", "kbaaaakk", "kbbaakk.", "kbaaaak.", "kbaaawk.", ".kkkkk.."], {"a": g(1.0), "b": g(0.8), "k": c(0x2A1C18), "w": c(0xFFFEFE)}))
    s.run("M_BATWING", art(["kkkkkkkk", "akaakaak", "abaabaab", "abaabaa.", "aabab.a.", "aba.b...", "aa..a...", "a......."], {"a": g(0.9), "b": g(0.62), "k": g(0.5)}))
    # LuckySMP's lucky blocks, the tiers' colours from its website: yellow, white, green, blue, purple, red, black
    s.run("M_LUCKY", *[art(["WLLLLLLLLW", "LccWWWWccL", "LcWWddWWcL", "LcWWdcWWdL", "LccddWWWdL", "LcccWWdddL", "LccccddccL", "LcccWWcccL", "LccccddccL", "WLLLLLLLLW"],
              {"c": c(face), "L": c(rim), "d": c(shade), "W": c(mark)})
          for face, rim, shade, mark in ((0xF5B70F, 0xFFE062, 0x8A5E00, 0xFFFFFF), (0xD3DADC, 0xFFFFFF, 0x9AA3A8, 0x33383E), (0x4C7A1E, 0x9CC96A, 0x23400A, 0xFFFFFF),
                                         (0x2A38B0, 0x7F92F0, 0x121A5C, 0xFFFFFF), (0x7A22C0, 0xC07CF5, 0x3C0A66, 0xFFFFFF), (0xB32020, 0xF07A7A, 0x5C0A0A, 0xFFFFFF),
                                         (0x1B1B23, 0x7C7C90, 0x000000, 0xFFFFFF))])

    # ---- Minecraft's own from here on ----
    s.run("M_BOOKS", block("bookshelf"), block("oak_planks"))
    s.run("M_JUKE", block("jukebox_side"), block("jukebox_top"))
    s.run("M_RAILS", block("rail"))
    s.run("M_FLOWER", *[block(n) for n in ("poppy", "dandelion", "cornflower", "pink_tulip", "azure_bluet")])
    s.run("M_CORAL", *[block(n + "_coral") for n in ("tube", "brain", "bubble", "fire", "horn")])
    s.run("M_KELP", block("kelp_plant"), block("kelp"))
    items = [s.tex("item/" + n) for n in ("diamond", "emerald", "amethyst_shard", "music_disc_cat", "music_disc_blocks", "music_disc_chirp", "iron_sword")]
    s.run("M_ITEM", *items, *[px[:, ::-1].copy() for px in items])
    s.java.append(f"private static final int ITEMS = {len(items)};")
    air = [s.tex("gui/sprites/hud/air"), s.tex("gui/sprites/hud/air_bursting")]
    s.run("M_AIR", *air, *map(grey, air))
    heart = lambda n: s.tex("gui/sprites/hud/heart/" + n)
    bar, lit = heart("container"), heart("container_blinking")
    # full, half, empty, then the flash of a hit: still there, just lost
    hearts = [over(bar, heart("full")), over(bar, heart("half")), bar, over(lit, heart("full")), over(lit, heart("half")), lit,
              over(lit, heart("full_blinking")), over(lit, heart("half_blinking")), over(over(lit, heart("full_blinking")), heart("half"))]
    s.run("M_NOTE", s.tex("particle/note"))
    orbs = s.tex("entity/experience_orb")
    s.run("M_ORB", *[orbs[n // 4 * 16:n // 4 * 16 + 16, n % 4 * 16:n % 4 * 16 + 16] for n in (2, 4, 6)])
    s.run("M_SMOKE", *[s.tex(f"particle/generic_{n}") for n in range(8)])
    s.run("M_SGA", *[s.tex("particle/sga_" + n) for n in "abcdef"])
    s.run("M_BUBBLE", s.tex("particle/bubble"))
    s.run("M_NECTAR", s.tex("particle/drip_fall"))

    blaze = s.tex("entity/blaze")
    s.ints("BLAZE_HEAD", s.box(blaze, 0, 0, 8, 8, 8))
    s.ints("BLAZE_ROD", s.box(blaze, 0, 16, 2, 8, 2))
    bee = s.tex("entity/bee/bee")
    s.ints("BEE_BODY", s.box(bee, 0, 0, 7, 7, 10))
    s.ints("BEE_STING", s.box(bee, 26, 7, 0, 1, 2))
    # each feeler is a hollow box with one side painted, seen from both sides
    feeler = s.box(bee, 2, 0, 1, 2, 3)
    s.ints("BEE_FEELER", [-1, feeler[1], s.add(s.cells[feeler[1] - SHAPES][:, ::-1].copy()), -1, -1, -1])
    s.ints("BEE_WING_R", s.box(bee, 0, 18, 9, 0, 6))
    s.ints("BEE_WING_L", s.box(bee, 0, 18, 9, 0, 6, mirror=True))
    for n in range(3):
        s.ints(f"BEE_LEGS_{n}", s.box(bee, 26, 1 + 2 * n, 7, 2, 0))
    cart = s.tex("entity/minecart/minecart" if "assets/minecraft/textures/entity/minecart/minecart.png" in s.jar.namelist() else "entity/minecart")
    s.ints("CART_FLOOR", s.box(cart, 0, 10, 20, 16, 2))
    s.ints("CART_WALL", s.box(cart, 0, 0, 16, 8, 2))
    book = s.tex("entity/enchanting_table_book" if "assets/minecraft/textures/entity/enchanting_table_book.png" in s.jar.namelist() else "entity/enchantment/enchanting_table_book")
    s.ints("BOOK_LID_L", s.box(book, 0, 0, 6, 10, 0))
    s.ints("BOOK_LID_R", s.box(book, 16, 0, 6, 10, 0))
    s.ints("BOOK_SEAM", s.box(book, 12, 0, 2, 10, 0))
    s.ints("BOOK_PAGES_L", s.box(book, 0, 10, 5, 8, 1))
    s.ints("BOOK_PAGES_R", s.box(book, 12, 10, 5, 8, 1))
    s.ints("BOOK_FLIP", s.box(book, 24, 10, 5, 8, 0))
    # a clownfish (Kob, orange and white) and a pink and light blue Spotty
    fish_marks = []
    for n, (pattern, base, mark) in enumerate(((1, 0xF9801D, 0xF9FFFE), (6, 0xF38BAA, 0x3AB3DA))):
        marks = times(s.tex(f"entity/fish/tropical_a_pattern_{pattern}"), mark)
        fish = over(times(s.tex("entity/fish/tropical_a"), base), marks)
        own = {tuple(map(int, q[:3])) for q in marks.reshape(-1, 4) if q[3]}
        fish_marks.append(lambda r, g, b, own=own: (r, g, b) in own)
        s.ints(f"FISH_BODY_{n}", s.box(fish, 0, 0, 2, 3, 6))
        s.ints(f"FISH_TAIL_{n}", s.box(fish, 22, -6, 0, 3, 6))
        s.ints(f"FISH_FIN_R_{n}", s.box(fish, 2, 16, 2, 2, 0))
        s.ints(f"FISH_FIN_L_{n}", s.box(fish, 2, 12, 2, 2, 0))
        s.ints(f"FISH_FIN_T_{n}", s.box(fish, 10, -5, 0, 3, 6))
    # in a chosen colour: the fur, the petals, the cart, the books, the fire ... take it, everything else stays as it is
    ints = {k: [int(v) for v in vs.split(",")] for k, vs in re.findall(r"int\[\] (\w+) = \{([^}]*)\}", "\n".join(s.java))}
    starts = {k: int(v) for k, v in re.findall(r"int (\w+) = (\d+);", "\n".join(s.java))}
    of = lambda *names: [n for k, vs in ints.items() if k.startswith(names) for n in vs]
    every = lambda r, g, b: True
    some = lambda name, n, step=0: [starts[name] + step + i for i in range(n)]
    s.dye(of("BEE_BODY"), lambda r, g, b: not (r > 0x90 and r > g > b))
    s.dye(of("BEE_STING", "BEE_FEELER", "BEE_WING", "BEE_LEGS", "BOOK_PAGES", "BOOK_FLIP") + some("M_JUKE", 2) + some("M_BOOKS", 1, 1) + some("M_RAILS", 1) + some("M_KELP", 2), every)
    for n in some("M_FLOWER", 5):
        s.dye([n], lambda r, g, b: g > r and g > b and r < 0x70 or n == starts["M_FLOWER"] + 4 and b < 0x60)
    s.dye(some("M_BOOKS", 1), lambda r, g, b: max(r, g, b) - min(r, g, b) < 12 or r > g > b and (g > 0.7 * r or r < 0x80 and b < 0x20))
    s.dye(of("BOOK_LID", "BOOK_SEAM"))
    s.dye(of("CART_"))
    for n in some("M_CORAL", 5):
        s.dye([n])
    s.dye(some("M_WING", 1), lambda r, g, b: (r, g, b) in ((0x2A, 0x1C, 0x18), (255, 254, 254)), deep=1)
    s.dye(of("BLAZE_"), lambda r, g, b: (r, g, b) in ((255, 255, 255), (0x31, 0x0E, 0x0B)), deep=2.2)
    for n in (0, 1):
        s.dye([v for k, vs in ints.items() if k.startswith("FISH_") and k.endswith(f"_{n}") for v in vs], fish_marks[n], bleach=True)
    for n in range(len(items)):
        keep = (lambda r, g, b: min(r, g, b) > 200) if n < 3 else (lambda r, g, b: max(r, g, b) - min(r, g, b) < 60) if n < 6 else (lambda r, g, b: r - b > 25)
        s.dye([starts["M_ITEM"] + n, starts["M_ITEM"] + len(items) + n], keep, deep=0.55 if n == 1 else 1)
    # the items' edges once more: greys to dye with bit 24 set, the others as they are
    edges = []
    for n, px in enumerate(items):
        twin = s.dyed[starts["M_ITEM"] + n][0]
        look = {int(a[0]) << 16 | int(a[1]) << 8 | int(a[2]): 1 << 24 | int(b[0]) * 0x10101 for a, b in zip(px.reshape(-1, 4), twin.reshape(-1, 4)) if b[3]}
        edges.append([look.get(v, v) for v in s.item(px)[1::2]])
    s.java.append("private static final int[][] ITEM_DYED = {" + ", ".join("{" + ", ".join(map(str, e)) + "}" for e in edges) + "};")
    s.java.append("private static final int[][] ITEM_EDGES = {" + ", ".join("{" + ", ".join(map(str, s.item(px))) + "}" for px in items) + "};")
    assert len(s.cells) <= MOST, len(s.cells)
    # the drawn animations: numbered on their own, behind these, each picture again in grey for a chosen colour
    first, pictures, dyed = len(s.cells), [], []
    s.java.append(f"private static final int ANIM_CELLS = {first};")
    # first those dyed whole, then those dyed in part (A_PART on: what keeps its colour has a picture of its own), then those never dyed
    # a heart keeps its shine and the white rim of a hit
    shine = {int(v) for px in hearts for v in (px[..., :3] @ np.array((65536, 256, 1)))[px[..., :3].min(axis=2) > 200]}
    assert shine
    keep = {**aura_anim_more.KEEP, **killfx_anim_art.KEEP, "A_HEART": tuple(shine)}
    runs = aura_anim_art.frames() + aura_anim_more.frames() + [("A_HEART", hearts)] + killfx_anim_art.frames()
    assert keep.keys() <= {name for name, _ in runs}
    order = lambda name: 0 if name not in keep else 2 if keep[name] == aura_anim_more.ALL else 1
    kept, starts = [], {}
    for name, run in sorted(runs, key=lambda r: order(r[0])):
        starts.setdefault(order(name), len(pictures))
        s.java.append(f"public static final int {name} = {len(pictures)};")
        pictures += run
        if order(name) == 0:
            dyed += twins(run)
        elif order(name) == 1:
            masks = [np.isin(px[..., :3] @ np.array((65536, 256, 1)), keep[name]) & (px[..., 3] > 0) for px in run]
            assert any(m.any() for m in masks), name
            kept += [cut(px, ~m) for px, m in zip(run, masks)]
            dyed += twins([cut(px, m) for px, m in zip(run, masks)]) if name != "A_HEART" else [grey(cut(px, m)) for px, m in zip(run, masks)]
    s.java.append(f"private static final int A_PART = {starts[1]};")
    s.java.append(f"private static final int A_STILL = {starts[2]};")
    s.java.append(f"private static final int A_TWIN = {len(pictures)};")
    s.java.append(f"private static final int A_KEPT = {len(pictures) + len(dyed)};")
    s.cells += pictures + dyed + kept
    # the heads, each box as front, right, left, top times hide, trim, own colours (-1: nothing of it there)
    for beast, change in (("IMPERIAL", {}), ("WYRM", {"G": "2", "g": "3", "d": "4"})):
        for part, faces in DRAGON.items():
            for flip in (False, True) if part == "EYE" else (False,):
                swap = str.maketrans({**change, **({"W": "G", "w": "g", "G": "1"} if part == "EYE" else {})} if change else {})
                look = {k: [row.translate(swap) for row in rows] for k, rows in faces.items()}
                turned = [row[::-1] for row in look["side"]]
                values = []
                for rows in (look["front"] if not flip else [row[::-1] for row in look["front"]], look["side"], turned, look["top"]):
                    for pal in ({k: g(v) for k, v in HIDE.items()}, {k: g(v) for k, v in TRIM.items()}, {k: c(v) for k, v in OWN.items()}):
                        px = art([re.sub(f"[^{''.join(pal)}]", ".", row) for row in rows], pal)
                        values.append(s.add(px) - SHAPES - first if px[..., 3].any() else -1)
                s.ints(f"{beast}_{part}" + ("_L" if flip else ""), values)
    # for each small texture: its grey part to dye and the part that keeps its colours (cells; both -1: dyed as it is)
    table = []
    for k in (0, 1):
        table.append([-1] * first)
        for n, pair in s.dyed.items():
            if pair[k] is not None:
                table[k][n - SHAPES] = s.add(pair[k]) - SHAPES
    s.ints("DYED_PART", table[0])
    s.ints("KEPT_PART", table[1])
    assert -(-len(s.cells) // COLUMNS) * STEP <= HEIGHT, len(s.cells)
    return s


def scaled(px):
    """The picture filling a cell; clear pixels take their neighbours' colour, so filtering never draws a dark rim."""
    h, w = px.shape[:2]
    f = px.astype(np.float64)
    f[..., :3] *= f[..., 3:] / 255
    big = np.repeat(np.repeat(f, SIZE, 0), SIZE, 1).reshape(SIZE, h, SIZE, w, 4).mean(axis=(1, 3))
    out = np.zeros((SIZE, SIZE, 4))
    seen = big[..., 3] > 0
    out[seen, :3] = big[seen, :3] / big[seen, 3:] * 255
    out[..., 3] = big[..., 3]
    for _ in range(4):
        grown = np.pad(seen, 1)
        for dy, dx in ((0, 1), (1, 0), (0, -1), (-1, 0)):
            near = grown[1 + dy:1 + dy + SIZE, 1 + dx:1 + dx + SIZE] & ~seen
            ys, xs = np.nonzero(near)
            out[ys, xs, :3] = out[ys + dy, xs + dx, :3]
            seen = seen | near
    return np.clip(out.round(), 0, 255).astype(np.uint8)


def paint(atlas):
    """The atlas with the cells below its grid; also brings AuraEffects' constants up to date."""
    out = Image.new("RGBA", (atlas.width, TOP + HEIGHT), (0, 0, 0, 0))
    out.paste(atlas.crop((0, 0, atlas.width, TOP)), (0, 0))
    s = build()
    for n, px in enumerate(s.cells):
        big = np.pad(scaled(px), ((1, 1), (1, 1), (0, 0)), mode="edge")
        out.paste(Image.fromarray(big, "RGBA"), (n % COLUMNS * STEP, TOP + n // COLUMNS * STEP))
    text = JAVA.read_text()
    text, hits = re.subn(r"(// mini textures: written by aura_mini_art\.py\n).*?(\t// mini textures end\n)",
                         lambda m: m.group(1) + "".join("\t" + line + "\n" for line in s.java) + m.group(2), text, flags=re.S)
    assert hits == 1
    JAVA.write_text(text)
    print(len(s.cells), "small textures")
    return out
