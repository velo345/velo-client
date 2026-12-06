"""The block bodywear: seven things for the head, six for the back, five masks and two pairs of shoes, built the way the owner builds his own
(Fast Client set): plain stepped cuboids, no flat cards, chunky pixels in a few flat colours, a detail or two.
Diagonal things (sword, guitar) and curved ones (antlers) are pixel sprites turned into one
cuboid per row, like his katana.

Sizes are skin pixels around the neck: x = the wearer's right, y up, z back (head: y 0..8, body: y -12..0).
Hats start 4.5 or more out (clear of the skin's hat layer) and are closed above y = 8.05, so over a helmet -
where the game stretches them from the head onto the helmet - they cover it. Thin things on the back sit at
z = 3.1, just behind a chestplate, on a strap; thick ones start right at the back."""
import math

import numpy as np

from wearmodel import WearModel
from pix import Mat

SIDES = ("north", "south", "east", "west")

# ---- materials (dark to light, hue drifting from cool shadows to warm lights)
GOLD = ["#8a4f1c", "#b8771f", "#dc9f26", "#f2c23c", "#fbdc6a", "#fff3b0"]
STEEL = ["#3a4156", "#55607a", "#7a87a0", "#a3afc4", "#c9d2df", "#eef2f7"]
IRON = ["#17181f", "#24262f", "#32353f", "#454956", "#5d6272", "#7b8194"]
LEATHER = ["#3f231b", "#5c3322", "#7c482a", "#9c6236", "#bb8147", "#d6a465"]
WOOD = ["#4a2c1c", "#654026", "#835731", "#a17240", "#bd9155", "#d6b274"]
RED = ["#5c1124", "#8a1829", "#b5222d", "#d83a34", "#ee6448", "#fb9a70"]
NAVY = ["#1d1a44", "#2a2766", "#3a3890", "#4f52b4", "#6c76d2", "#96a4ea"]
GREEN = ["#17402e", "#215e38", "#357f3f", "#57a147", "#86c255", "#b9df7c"]
BONE = ["#7a6654", "#a08a6e", "#c4b08c", "#ddcda8", "#f0e6cb", "#fcf8ea"]
STRAW = ["#8a6224", "#b08630", "#cfa742", "#e4c45c", "#f2dc82", "#fcf0b4"]
BLACK = ["#121218", "#1c1c24", "#282831", "#363742", "#4a4c5a", "#666a7c"]
WHITE = ["#8f95a8", "#b4b9c8", "#d2d6e0", "#e8eaf0", "#f6f7fa", "#ffffff"]
YELLOW = ["#9a6a12", "#c8921a", "#eab722", "#f8d43a", "#fde872", "#fff6b8"]
PINK = ["#8a2a58", "#b83f74", "#dd5f92", "#f287ae", "#fab0c8", "#ffd6e2"]
AMBER = ["#5e2414", "#8f3c18", "#bb5c1e", "#dc832c", "#f0aa48", "#fad07c"]
SHELL = ["#1f4a30", "#2c6a3a", "#3f8a44", "#62a84e", "#8cc45e", "#b8dc84"]
GLASS = ["#0c1a14", "#12281e", "#1a3a2a", "#27563c", "#3c7a54", "#62a67a"]
TAN = ["#6b4320", "#8f5c2a", "#b47a38", "#d1994c", "#e6b96a", "#f5d894"]
SKY = ["#1f4a8a", "#2c68b4", "#3f8ad6", "#62aaea", "#94c8f6", "#c8e4ff"]


def mats(*ramps):
    return [Mat(r, None, 0) for r in ramps]


def R(c, x0, y0, x1, y1):
    """A rectangle in chunks; negative numbers (and 0 as the far edge) count from the right / the bottom."""
    x0 = x0 if x0 >= 0 else c.w + x0
    y0 = y0 if y0 >= 0 else c.h + y0
    x1 = x1 if x1 > 0 else c.w + x1
    y1 = y1 if y1 > 0 else c.h + y1
    return c.rect(x0, y0, x1, y1)


def F(mat, v=0.5, top=0.1, bottom=-0.14, side=-0.04, every=None, sides=None, **faces):
    """A cuboid in one flat colour: the top face a step lighter, the underside darker, left and right a touch
    darker than front and back. Then the details: every(c, face) on all faces, sides(c, face) on the upright
    ones, north= / south= / east= / west= / up= / down= (c) on one."""
    def paint(c, f, tw, th):
        c.put(c.rect(0, 0, tw, th), mat, v + (top if f == "up" else bottom if f == "down" else side if f in ("east", "west") else 0))
        if every:
            every(c, f)
        if sides and f in SIDES:
            sides(c, f)
        if faces.get(f):
            faces[f](c)
    return paint


def stripe(mat, y0, y1, v=0.5):
    """Rows y0..y1 of an upright face in another material."""
    return lambda c, f=None: c.put(R(c, 0, y0, 0, y1), mat, v)


def voxel(m, art, palette, x0, y_top, z0, z1, px=1.0, bone="root", depth=None, mirror=False, name="px"):
    """A pixel sprite (seen from behind: left = the wearer's left) as cuboids, one per run of pixels in a row.
    palette: character -> (material, shade); depth: character -> (z0, z1) for parts that are thicker or thinner."""
    depth = depth or {}
    zs = lambda ch: depth.get(ch, (z0, z1))
    rows = [r.replace(".", " ").ljust(max(len(a) for a in art)) for r in art]

    def covered(r, c0, c1, z):
        return 0 <= r < len(rows) and all(rows[r][k] != " " and zs(rows[r][k]) == z for k in range(c0, c1))

    for r, row in enumerate(rows):
        c = 0
        while c < len(row):
            if row[c] == " ":
                c += 1
                continue
            c0, z = c, zs(row[c])
            while c < len(row) and row[c] != " " and zs(row[c]) == z:
                c += 1
            cells = row[c0:c]

            def paint(cv, f, tw, th, cells=cells):
                for k, ch in enumerate(cells):
                    mat, v = palette[ch]
                    if f == "south":
                        cv.put(cv.rect(k, 0, k + 1, th), mat, v)
                    elif f == "north":
                        cv.put(cv.rect(tw - 1 - k, 0, tw - k, th), mat, v - 0.1)
                    elif f in ("up", "down"):
                        cv.put(cv.rect(k, 0, k + 1, th), mat, v + (0.08 if f == "up" else -0.12))
                edge = palette[cells[-1] if f == "east" else cells[0]]
                if f in ("east", "west"):
                    cv.put(cv.rect(0, 0, tw, th), edge[0], edge[1] - 0.06)
            skip = [f for f, rr in (("up", r - 1), ("down", r + 1)) if covered(rr, c0, c, z)]
            m.cube((x0 + c0 * px, y_top - (r + 1) * px, z[0]), (x0 + c * px, y_top - r * px, z[1]), paint, bone, skip=skip,
                   name=f"{name}_{r}_{c0}", mirror=mirror, chunk=px)


# ============================================================ head

def viking_helmet():
    STEELM, BAND, HORN = 0, 1, 2
    m = WearModel("viking_helmet", "Viking Helmet", "head", "head", mats(STEEL, LEATHER, BONE), tint=[STEELM], price=1050, accent="#a3afc4",
                  description="A riveted steel helmet with a nose guard and two big horns.")

    def rivets(c, f):
        for x in range(1, c.w, 4):
            c.put(c.rect(x, 1, x + 1, 2), STEELM, 0.85)
    m.cube((-4.75, 5.0, -4.75), (4.75, 6.5, 4.75), F(BAND, 0.4, sides=rivets))
    m.cube((-4.6, 6.5, -4.6), (4.6, 8.6, 4.6), F(STEELM, 0.5), skip=("down",))
    m.cube((-3.6, 8.6, -3.6), (3.6, 9.4, 3.6), F(STEELM, 0.58), skip=("down",))
    m.cube((-0.75, 6.5, -4.85), (0.75, 9.8, 4.85), F(STEELM, 0.74), skip=("down",))
    m.cube((-0.75, 3.2, -5.1), (0.75, 5.0, -4.6), F(STEELM, 0.6))
    m.cube((4.6, 6.0, -1.25), (6.5, 8.0, 1.25), F(BAND, 0.5), mirror=True, skip=("west",))
    m.cube((5.75, 6.5, -1.0), (7.75, 9.5, 1.0), F(HORN, 0.45), mirror=True)
    m.cube((6.75, 9.5, -0.75), (8.25, 11.5, 0.75), F(HORN, 0.6), mirror=True, skip=("down",))
    m.cube((6.5, 11.5, -0.5), (7.5, 13.0, 0.5), F(HORN, 0.76), mirror=True, skip=("down",))
    return m


def flower_crown():
    LEAF, PETAL, PALE, HEART = 0, 1, 2, 3
    m = WearModel("flower_crown", "Flower Crown", "head", "head", mats(GREEN, PINK, WHITE, YELLOW), tint=[PETAL], price=750, accent="#f287ae",
                  description="A woven ring of leaves with pink and white blossoms all the way round.")

    def weave(c, f):
        for x in range(c.w):
            if (x // 2) % 2:
                c.put(c.rect(x, 0, x + 1, c.h), LEAF, 0.38)
        c.put(R(c, 0, 0, 0, 1), LEAF, 0.62)
    m.cube((-5.25, 5.8, -5.25), (5.25, 6.8, -4.6), F(LEAF, 0.5, sides=weave), name="ring_front")
    m.cube((-5.25, 5.8, 4.6), (5.25, 6.8, 5.25), F(LEAF, 0.5, sides=weave), name="ring_back")
    m.cube((4.6, 5.8, -4.6), (5.25, 6.8, 4.6), F(LEAF, 0.5, sides=weave), mirror=True, skip=("north", "south"), name="ring_side")

    def bloom(mat):
        def face(c, f):
            if c.w == 3 and c.h == 3:
                c.put(c.rect(0, 0, 3, 3), mat, 0.62)
                for x, y in ((0, 0), (2, 0), (0, 2), (2, 2)):
                    c.put(c.rect(x, y, x + 1, y + 1), mat, 0.4)
                c.put(c.rect(1, 1, 2, 2), HEART, 0.6)
        return F(mat, 0.5, every=face)
    spots = [(-3.0, PETAL), (0.0, PALE), (3.0, PETAL)]
    for x, mat in spots:        # front and back rows
        m.cube((x - 0.75, 5.55, -6.0), (x + 0.75, 7.05, -5.25), bloom(mat), skip=("south",), name="bloom_f")
        m.cube((x - 0.75, 5.55, 5.25), (x + 0.75, 7.05, 6.0), bloom(PALE if mat == PETAL else PETAL), skip=("north",), name="bloom_b")
    for z, mat in ((-2.25, PALE), (0.75, PETAL), (3.25, PALE)):
        m.cube((5.25, 5.55, z - 0.75), (6.0, 7.05, z + 0.75), bloom(mat), mirror=True, skip=("west",), name="bloom_s")
    for x in (-1.5, 1.5):       # leaves standing up between the blossoms
        m.cube((x - 0.5, 6.8, -5.25), (x + 0.5, 7.55, -4.6), F(LEAF, 0.66), skip=("down",), name="leaf_f")
        m.cube((x - 0.5, 6.8, 4.6), (x + 0.5, 7.55, 5.25), F(LEAF, 0.66), skip=("down",), name="leaf_b")
    for z in (-0.75, 2.0):
        m.cube((4.6, 6.8, z - 0.5), (5.25, 7.55, z + 0.5), F(LEAF, 0.66), mirror=True, skip=("down",), name="leaf_s")
    return m


def pirate_hat():
    FELT, TRIM, SKULL = 0, 1, 2
    m = WearModel("pirate_hat", "Pirate Hat", "head", "head", mats(BLACK, GOLD, WHITE), tint=[FELT], price=1000, accent="#f2c23c",
                  description="A captain's hat, brim turned up front and back, gold trim and a skull on the front.")
    m.cube((-4.6, 6.0, -4.6), (4.6, 8.7, 4.6), F(FELT, 0.62), skip=("down",))
    m.cube((-3.75, 8.7, -3.75), (3.75, 9.3, 3.75), F(FELT, 0.7), skip=("down",))
    m.cube((-6.5, 5.6, -5.25), (6.5, 6.2, 5.25), F(FELT, 0.5))

    def edge(n):
        """Gold along the top of a step, where the next step leaves it showing (n chunks at each end; 0 = all of it)."""
        def fn(c, f):
            if f in ("north", "south"):
                c.put(R(c, 0, 0, 0, 1) if not n else R(c, 0, 0, n, 1) | R(c, -n, 0, 0, 1), TRIM, 0.6)
            else:
                c.put(R(c, 0, 0, 0, 1), TRIM, 0.5)
        return fn

    def skull(c):
        c.put(c.rect(0, 0, c.w, c.h), FELT, 0.66)
        for row, line in enumerate((".#####.", "#######", "#oo#oo#", "#oo#oo#", "###o###", ".#####.", ".#.#.#.")):
            for col, ch in enumerate(line):
                if ch != ".":
                    c.put(c.rect(col, row, col + 1, row + 1), SKULL if ch == "#" else FELT, 0.8 if ch == "#" else 0.1)
    for z0, z1, front in ((-6.0, -5.25, True), (5.25, 6.0, False)):
        hide = "south" if front else "north"
        m.cube((-6.5, 6.2, z0), (6.5, 7.7, z1), F(FELT, 0.6, sides=edge(3)), skip=("down", hide), name="flap_lo")
        m.cube((-5.0, 7.7, z0), (5.0, 9.2, z1), F(FELT, 0.64, sides=edge(4)), skip=("down",), name="flap_mid")
        m.cube((-3.0, 9.2, z0), (3.0, 10.7 if front else 10.0, z1), F(FELT, 0.68, sides=edge(0)), skip=("down",), name="flap_hi")
    m.cube((-1.75, 6.7, -6.3), (1.75, 10.2, -6.0), F(FELT, 0.66, north=skull), skip=("south",), name="skull")
    return m


def straw_hat():
    STRAWM, CORD = 0, 1
    m = WearModel("straw_hat", "Straw Hat", "head", "head", mats(STRAW, RED), tint=[CORD], price=800, accent="#e4c45c",
                  description="A wide woven straw hat with a red band - shade wherever you go.")

    def rings(c, f):
        if f == "up":
            ring = np.maximum(np.abs(c.X - (c.w - 1) / 2), np.abs(c.Y - (c.h - 1) / 2)).astype(int)
            c.add(ring % 2 == 0, -0.1)
        elif f in SIDES:
            c.add((c.X.astype(int) % 2) == 0, -0.08)
    m.cube((-7.0, 5.6, -7.0), (7.0, 6.2, 7.0), F(STRAWM, 0.5, every=rings))
    m.cube((-5.75, 6.2, -5.75), (5.75, 7.0, 5.75), F(STRAWM, 0.54, every=rings), skip=("down",))
    m.cube((-4.6, 7.0, -4.6), (4.6, 8.6, 4.6), F(STRAWM, 0.58, every=rings, sides=lambda c, f: c.put(R(c, 0, -2, 0, 0), CORD, 0.5)), skip=("down",))
    m.cube((-3.25, 8.6, -3.25), (3.25, 9.5, 3.25), F(STRAWM, 0.62, every=rings), skip=("down",))
    m.cube((-2.0, 9.5, -2.0), (2.0, 10.3, 2.0), F(STRAWM, 0.66, every=rings), skip=("down",))
    m.cube((-0.75, 10.3, -0.75), (0.75, 10.8, 0.75), F(STRAWM, 0.72), skip=("down",))
    return m


def propeller_cap():
    A, B, C, METAL = 0, 1, 2, 3
    m = WearModel("propeller_cap", "Propeller Cap", "head", "head", mats(RED, SKY, YELLOW, STEEL), tint=[A], price=800, accent="#d83a34",
                  description="A red and blue panel cap with a yellow bill and a propeller on top.")

    def halves(c, f):
        c.put(R(c, c.w // 2, 0, 0, 0), B, 0.5)
        c.put(R(c, 0, -1, 0, 0), C, 0.55)

    def wedges(c):
        ang = np.arctan2(c.Y - (c.h - 1) / 2, c.X - (c.w - 1) / 2)
        c.put((np.floor(ang / (math.pi / 4)).astype(int) % 2) != 0, B, 0.6)
    m.cube((-4.6, 5.6, -4.6), (4.6, 8.6, 4.6), F(A, 0.5, sides=halves))
    m.cube((-3.75, 8.6, -3.75), (3.75, 9.3, 3.75), F(A, 0.5, sides=lambda c, f: c.put(R(c, c.w // 2, 0, 0, 0), B, 0.5), up=wedges), skip=("down",))
    m.cube((-3.5, 5.6, -7.25), (3.5, 6.2, -4.6), F(C, 0.55), skip=("south",))
    m.cube((-2.5, 5.6, -8.0), (2.5, 6.2, -7.25), F(C, 0.55), skip=("south",))
    m.cube((-0.5, 9.3, -0.5), (0.5, 10.6, 0.5), F(METAL, 0.5), skip=("down",))
    tip = lambda c, f: c.put(R(c, -2, 0, 0, 0) if f in ("up", "down", "south") else R(c, 0, 0, 2, 0) if f == "north" else c.rect(0, 0, c.w, c.h), A, 0.55)
    m.cube((0.5, 10.2, -1.0), (4.5, 10.7, 1.0), F(C, 0.6, every=tip), mirror=True, name="blade")
    m.cube((-0.75, 10.1, -0.75), (0.75, 11.1, 0.75), F(C, 0.72))
    return m


def antlers():
    HORN, FUR = 0, 1
    m = WearModel("antlers", "Stag Antlers", "ears", "head", mats(BONE, LEATHER), tint=[HORN], price=850, accent="#ddcda8",
                  description="A pair of branching stag antlers.")
    art = ["......c.",
           "c..c..b.",
           "b..b.bb.",
           "bb.bbb..",
           ".bbbb...",
           "..aab...",
           ".aa.....",
           ".ff....."]
    pal = {"a": (HORN, 0.4), "b": (HORN, 0.56), "c": (HORN, 0.78), "f": (FUR, 0.4)}
    for flip in (False, True):
        g = m.group("antler_l" if flip else "antler_r", "root", (0, 0, 0), (0, 0, 0))
        rows = [r[::-1] for r in art] if flip else art
        voxel(m, rows, pal, -8.45 if flip else 1.25, 15.1, -0.6, 0.6, 0.9, g, name="antler")
    return m


def miner_helmet():
    SHELLM, DARK, LAMP = 0, 1, 2
    m = WearModel("miner_helmet", "Miner Helmet", "head", "head", mats(YELLOW, IRON, WHITE), tint=[SHELLM], price=850, accent="#f8d43a",
                  description="A yellow hard hat with a head lamp - ready for the deep mines.")
    m.cube((-5.0, 5.6, -5.0), (5.0, 6.2, 5.0), F(SHELLM, 0.4))
    m.cube((-4.0, 5.6, -6.25), (4.0, 6.2, -5.0), F(SHELLM, 0.4), skip=("south",))
    m.cube((-4.6, 6.2, -4.6), (4.6, 8.6, 4.6), F(SHELLM, 0.5, sides=lambda c, f: c.put(R(c, 0, -2, 0, -1), DARK, 0.4)), skip=("down",))
    m.cube((-3.75, 8.6, -3.75), (3.75, 9.3, 3.75), F(SHELLM, 0.56), skip=("down",))
    m.cube((-0.75, 8.6, -4.25), (0.75, 9.7, 4.25), F(SHELLM, 0.66), skip=("down",))
    m.cube((-1.25, 6.6, -5.5), (1.25, 8.6, -4.6), F(DARK, 0.5), skip=("south",))

    def lens(c):
        c.put(c.rect(0, 0, c.w, c.h), LAMP, 0.95)
        c.put(c.rect(0, 0, 1, 1), SHELLM, 0.85)
    m.cube((-0.75, 7.1, -5.75), (0.75, 8.1, -5.5), F(DARK, 0.7, north=lens), skip=("south",))
    return m


# ============================================================ back

def diagonal(n, shape, flip=False):
    """A square pixel sprite of something lying on the diagonal: shape(u, w) -> character or None, u = how far along
    (0 at the bottom corner), w = how far off the diagonal. Seen from behind; top right unless flip (top left)."""
    rows = []
    for r in range(n):
        line = ""
        for c in range(n):
            cc = n - 1 - c if flip else c
            line += shape(cc + (n - 1 - r), cc - (n - 1 - r)) or " "
        rows.append(line)
    return rows


def greatsword():
    BLADE, TRIM, GRIP = 0, 1, 2
    m = WearModel("greatsword", "Greatsword", "back", "body", mats(STEEL, GOLD, LEATHER), tint=[GRIP], price=1250, accent="#a3afc4",
                  description="A broad two-handed sword slung across your back.")

    def shape(u, w):
        a = abs(w)
        if u <= 21:
            if a > min(3, u + 1):
                return None
            return "f" if a == 0 else "e" if a == 3 else "b"
        if u <= 23:
            return "G" if a <= (6 if u == 22 else 5) else None
        if u <= 30:
            return ("h" if (u // 2) % 2 else "H") if a <= 1 else None
        if u <= 33:
            return ("G" if u < 33 else "g") if a <= (2 if u < 33 else 1) else None
        return None
    pal = {"f": (BLADE, 0.42), "b": (BLADE, 0.64), "e": (BLADE, 0.9), "G": (TRIM, 0.62), "g": (TRIM, 0.42), "h": (GRIP, 0.3), "H": (GRIP, 0.55)}
    voxel(m, diagonal(18, shape), pal, -8.0, 1.0, 3.1, 4.1, 1.0, name="sword")
    m.cube((1.75, -7.25, 2.3), (4.0, -5.0, 3.1), F(GRIP, 0.25), skip=("north", "south"), name="mount")
    return m


def guitar():
    BODY, NECK, PALE, DARK = 0, 1, 2, 3
    m = WearModel("guitar", "Acoustic Guitar", "back", "body", mats(AMBER, WOOD, BONE, BLACK), tint=[BODY], price=1150, accent="#dc832c",
                  description="A sunburst acoustic guitar on your back, neck over the shoulder.")
    n = 20

    def shape(u, w):
        col, row = (u + w) / 2, (u - w) / 2      # the sprite's own axes, before the flip
        d_lo = math.hypot(col - 5.0, row - 5.0)
        d_hi = math.hypot(col - 9.3, row - 9.3)
        a = abs(w)
        if d_lo <= 5.3 or d_hi <= 4.2:
            if math.hypot(col - 8.6, row - 8.6) <= 1.3:
                return "o"
            if 8 <= u <= 9 and a <= 3:
                return "d"
            if a == 0 and u >= 9:
                return "s"
            edge = d_lo > 4.2 and d_hi > 3.1
            return "r" if edge else "B"
        if 26 <= u <= 31:
            return "s" if a == 0 else "N" if a <= 1 else None
        if u < 26 and u > 16:
            return ("s" if a == 0 else "n") if a <= 1 else None
        if 32 <= u <= 37:
            return ("p" if a == 2 and u % 2 else "k") if a <= 2 else None
        return None
    art = diagonal(n, shape, flip=True)
    pal = {"B": (BODY, 0.62), "r": (BODY, 0.3), "o": (DARK, 0.15), "d": (DARK, 0.3), "s": (PALE, 0.7), "n": (NECK, 0.3), "N": (NECK, 0.3), "k": (NECK, 0.2), "p": (PALE, 0.85)}
    thin = (3.4, 4.3)
    voxel(m, art, pal, -11.9, 3.4, 3.1, 4.9, 0.8, depth={"n": thin, "N": thin, "k": thin, "p": thin, "s": (3.1, 4.9)}, name="guitar")
    return m


def knight_shield():
    RIM, FIELD, TRIM, STRAP = 0, 1, 2, 3
    m = WearModel("knight_shield", "Knight's Shield", "back", "body", mats(STEEL, NAVY, GOLD, LEATHER), tint=[FIELD], price=1050, accent="#4f52b4",
                  description="A steel-rimmed heater shield with a golden cross, strapped to your back.")

    def field(rim_bottom=False, top=False, cross_row=None):
        def fn(c):
            c.put(c.rect(1, 1 if top else 0, c.w - 1, c.h - (1 if rim_bottom else 0)), FIELD, 0.5)
            c.put(c.rect(c.w // 2 - 1, 1 if top else 0, c.w // 2 + 1, c.h - (1 if rim_bottom else 0)), TRIM, 0.6)
            if cross_row is not None:
                c.put(c.rect(1, cross_row, c.w - 1, cross_row + 2), TRIM, 0.6)
            if top:
                for x in (1, c.w - 2):
                    c.put(c.rect(x, 1, x + 1, 2), RIM, 0.8)
        return fn
    wood = lambda c: c.put(c.rect(0, 0, c.w, c.h), STRAP, 0.3)
    m.cube((-4.5, -9.0, 3.1), (4.5, -1.4, 4.1), F(RIM, 0.55, south=field(top=True, cross_row=6), north=wood), name="plate")
    m.cube((-3.5, -10.5, 3.1), (3.5, -9.0, 4.1), F(RIM, 0.5, south=field(), north=wood), skip=("up",), name="taper1")
    m.cube((-2.5, -11.75, 3.1), (2.5, -10.5, 4.1), F(RIM, 0.46, south=field(), north=wood), skip=("up",), name="taper2")
    m.cube((-1.25, -12.75, 3.1), (1.25, -11.75, 4.1), F(RIM, 0.42, north=wood), skip=("up",), name="tip")
    m.cube((-1.5, -7.0, 4.1), (1.5, -4.0, 4.6), F(TRIM, 0.62, south=lambda c: c.put(R(c, 1, 1, -1, -1), TRIM, 0.8)), skip=("north",), name="boss")
    m.cube((-0.75, -6.25, 4.6), (0.75, -4.75, 5.0), F(RIM, 0.8), skip=("north",), name="stud")
    m.cube((-3.0, -8.0, 2.3), (3.0, -3.0, 3.1), F(STRAP, 0.36), skip=("north", "south"), name="mount")
    return m


def hunters_quiver():
    HIDE, TRIM, SHAFT, FLETCH, PALE = 0, 1, 2, 3, 4
    m = WearModel("hunters_quiver", "Hunter's Quiver", "back", "body", mats(LEATHER, GOLD, WOOD, RED, WHITE), tint=[FLETCH], price=800, accent="#9c6236",
                  description="A leather quiver full of red-feathered arrows.")
    g = m.group("quiver", "root", (3.4, -6.5, 4.0), (0, 0, -35))
    B = lambda x0, y0, z0, x1, y1, z1: ((3.4 + x0, -6.5 + y0, z0 + 0.8), (3.4 + x1, -6.5 + y1, z1 + 0.8))
    stitch = lambda c, f: [c.put(c.rect(c.w // 2, y, c.w // 2 + 1, y + 1), HIDE, 0.75) for y in range(1, c.h, 2)] if f == "south" else None
    m.cube(*B(-1.75, -4.75, 2.3, 1.75, 3.5, 5.3), F(HIDE, 0.48, sides=stitch), g, name="tube")
    m.cube(*B(-2.0, 3.5, 2.3, 2.0, 4.5, 5.55), F(HIDE, 0.34, sides=lambda c, f: c.put(R(c, 0, 0, 0, 1), TRIM, 0.6), up=lambda c: c.put(R(c, 1, 1, -1, -1), HIDE, 0.12)), g, name="lip")
    m.cube(*B(-2.0, -5.5, 2.3, 2.0, -4.75, 5.55), F(HIDE, 0.34), g, name="foot")
    m.cube(*B(-2.0, -0.5, 2.3, 2.0, 0.5, 5.55), F(HIDE, 0.34, south=lambda c: c.put(c.rect(c.w // 2 - 1, 0, c.w // 2 + 1, c.h), TRIM, 0.6)), g, name="belt")

    m.cube((0.5, -8.5, 2.3), (3.5, -4.5, 3.1), F(HIDE, 0.28), skip=("north", "south"), name="mount")

    def feather(c, f):
        c.put(R(c, 0, 0, 0, 1), PALE, 0.8)
        c.put(R(c, 0, -1, 0, 0), FLETCH, 0.3)
    for k, (x, top) in enumerate(((-0.6, 7.2), (0.4, 8.0), (1.2, 6.8))):
        z = 3.0 + 0.6 * k
        m.cube(*B(x - 0.25, 4.5, z + 0.25, x + 0.25, top - 1.5, z + 0.75), F(SHAFT, 0.6), g, skip=("down",), name="shaft")
        m.cube(*B(x - 0.5, top - 1.5, z, x + 0.5, top, z + 1.0), F(FLETCH, 0.55, sides=feather), g, name="fletching")
    return m


def turtle_shell():
    PLATE, RIMM = 0, 1
    m = WearModel("turtle_shell", "Turtle Shell", "back", "body", mats(SHELL, STRAW), tint=[PLATE], price=950, accent="#3f8a44",
                  description="A chunky green turtle shell on your back.")

    def scutes(c):
        c.put(c.rect(0, 0, c.w, c.h), PLATE, 0.62)
        for y in range(0, c.h, 4):
            c.put(c.rect(0, y, c.w, y + 1), PLATE, 0.3)
        for row, y in enumerate(range(0, c.h, 4)):
            for x in range((2 if row % 2 else 0), c.w, 5):
                c.put(c.rect(x, y, x + 1, min(c.h, y + 4)), PLATE, 0.3)
    edge = lambda c, f: c.put(R(c, 0, 0, 0, 0), PLATE, 0.42)
    m.cube((-4.5, -10.8, 2.3), (4.5, -1.3, 3.5), F(RIMM, 0.5, south=lambda c: c.put(R(c, 1, 1, -1, -1), PLATE, 0.3)), skip=("north",), name="rim")
    m.cube((-3.75, -10.05, 3.5), (3.75, -2.05, 5.0), F(PLATE, 0.42, south=lambda c: c.put(c.rect(0, 0, c.w, c.h), PLATE, 0.3)), skip=("north",), name="shell")
    m.cube((-2.75, -9.05, 5.0), (2.75, -3.05, 6.0), F(PLATE, 0.5, south=scutes), skip=("north",), name="dome")
    return m


# ============================================================ masks
# Masks stay on the face under a helmet (the game only moves hats and ears onto it): the face of a mask is 0.6 or
# more thick and starts at z = -4.6, so it reads in front of a helmet's 5 px too; straps stay inside it (4.95).

def strap(m, mat, y0, y1, v=0.4, front=-4.6, name="strap"):
    """A band round the sides and the back of the head, from the mask to behind."""
    m.cube((4.6, y0, front), (4.95, y1, 4.6), F(mat, v), mirror=True, skip=("west",), name=name + "_side")
    m.cube((-4.95, y0, 4.6), (4.95, y1, 4.95), F(mat, v), skip=("north",), name=name + "_back")


def cell(c, x, y, mat, v):
    """One painted chunk, ignored outside the face."""
    if 0 <= x < c.w and 0 <= y < c.h:
        c.put(c.rect(x, y, x + 1, y + 1), mat, v)


def bandana():
    CLOTH, MOTIF, HEM = 0, 1, 2
    m = WearModel("bandana", "Bandana", "mask", "head", mats(BLACK, BLACK, BLACK), tint=[CLOTH, MOTIF, HEM], price=700, accent="#4a4c5a",
                  description="A black bandana pulled over nose and mouth, a fine diamond print, stitched hem, knotted at the back.")

    def pattern(cx, cy):
        """The print in global chunk coordinates (half skin pixels): a lattice of small diamonds."""
        px, py = cx % 4, cy % 4
        if (px, py) == (1, 1) or (px, py) == (3, 3):
            return MOTIF, 0.92
        if (px, py) in ((0, 1), (2, 1), (1, 0), (1, 2), (2, 3), (4 % 4, 3), (3, 2), (3, 0)):
            return MOTIF, 0.58
        return CLOTH, 0.2

    def band(xa, xb, ya, yb, hem_top=False, hem_bottom=False, fold=0.0):
        """A front cloth row: the print continues from one row to the next."""
        def north(c):
            for j in range(c.h):
                for i in range(c.w):
                    cx, cy = int(round((xa + i * 0.5) * 2)), int(round((yb - (j + 1) * 0.5) * 2))
                    mat, v = pattern(cx, cy)
                    c.put(c.rect(i, j, i + 1, j + 1), mat, v + fold)
            if hem_top:                                 # a stitched hem along the top edge
                for i in range(c.w):
                    c.put(c.rect(i, 0, i + 1, 1), HEM, 0.8 if i % 2 == 0 else 0.5)
            if hem_bottom:
                for i in range(c.w):
                    c.put(c.rect(i, c.h - 1, i + 1, c.h), CLOTH, 0.16)
        return north

    rows = [(-4.95, 4.95, 2.0, 2.5, True), (-4.95, 4.95, 1.5, 2.0, False), (-3.95, 3.95, 1.0, 1.5, False),
            (-2.7, 2.7, 0.5, 1.0, False), (-1.25, 1.25, 0.0, 0.5, False)]
    for k, (xa, xb, ya, yb, hem) in enumerate(rows):
        m.cube((xa, ya, -5.2), (xb, yb, -4.6), F(CLOTH, 0.3, top=0.12, bottom=-0.1, side=-0.06, north=band(xa, xb, ya, yb, hem, k == len(rows) - 1)),
               skip=("up",) if k else (), name=f"front{k}")
    m.cube((-1.25, 2.5, -5.2), (1.25, 3.0, -4.6), F(CLOTH, 0.3, top=0.12, side=-0.06, north=band(-1.25, 1.25, 2.5, 3.0, True)), skip=("down",), name="bridge")

    def strap_art(c, f):
        for i in range(c.w):
            c.put(c.rect(i, 0, i + 1, 1), HEM, 0.5 if i % 2 == 0 else 0.34)
    m.cube((4.6, 1.5, -4.6), (4.95, 2.5, 4.6), F(CLOTH, 0.28, side=-0.06, sides=strap_art), mirror=True, skip=("west",), name="band_side")
    m.cube((-4.95, 1.5, 4.6), (4.95, 2.5, 4.95), F(CLOTH, 0.28, side=-0.06, sides=strap_art), skip=("north",), name="band_back")
    # the knot and two tails
    m.cube((-1.0, 1.5, 4.95), (1.0, 2.5, 5.7), F(CLOTH, 0.4, top=0.12, side=-0.08, south=lambda c: [c.put(c.rect(x, 0, x + 1, c.h), CLOTH, 0.22) for x in (c.w // 2 - 1, c.w // 2)]),
           skip=("north",), name="knot")
    for sgn, (xa, xb, ya) in ((-1, (-2.25, -0.75, 0.0)), (1, (0.75, 2.25, 0.5))):
        lo, hi = (xa, xb) if sgn < 0 else (xa, xb)
        m.cube((lo, ya + 0.5, 4.95), (hi, 1.5, 5.45), F(CLOTH, 0.34, side=-0.08, south=lambda c: [cell(c, i, j, MOTIF, 0.5) for i in range(c.w) for j in range(c.h) if (i + j) % 3 == 0]),
               skip=("north", "up"), name=f"tail{sgn}_a")
        m.cube((lo + 0.25, ya, 4.95), (hi - 0.25, ya + 0.5, 5.45), F(CLOTH, 0.3, side=-0.08, south=lambda c: [cell(c, i, 0, HEM, 0.5) for i in range(0, c.w, 2)]),
               skip=("north", "up"), name=f"tail{sgn}_b")
    return m


def hockey_mask():
    PLATE, MARK, HOLE, BAND = 0, 1, 2, 3
    m = WearModel("hockey_mask", "Hockey Mask", "mask", "head", mats(WHITE, RED, IRON, BLACK), tint=[PLATE], price=900, accent="#e8eaf0",
                  description="A hard white goalie mask with red marks, air holes and open eyes.")

    def brow(c):
        for k in range(3):                          # a red wedge pointing down between the eyes
            c.put(c.rect(c.w // 2 - 3 + k, k * 2, c.w // 2 + 3 - k, k * 2 + 2), MARK, 0.5)
        for x in (3, c.w - 4):
            c.put(c.rect(x, 2, x + 1, 3), HOLE, 0.2)

    def lower(c):
        for x in (1, 2):                            # one red slash on each cheek
            c.put(c.rect(x, 0, x + 2, 1), MARK, 0.5), c.put(c.rect(c.w - x - 2, 0, c.w - x, 1), MARK, 0.5)
        c.put(c.rect(2, 1, 5, 2), MARK, 0.5), c.put(c.rect(c.w - 5, 1, c.w - 2, 2), MARK, 0.5)
        for y in (2, 4):
            for x in range(5 + (y // 2 % 2), c.w - 5, 2):
                c.put(c.rect(x, y, x + 1, y + 1), HOLE, 0.2)
    m.cube((-3.0, 7.0, -5.3), (3.0, 7.9, -4.6), F(PLATE, 0.6), skip=("down",), name="crown")
    m.cube((-4.0, 4.5, -5.3), (4.0, 7.0, -4.6), F(PLATE, 0.66, north=brow), name="brow")
    m.cube((-1.0, 3.0, -5.3), (1.0, 4.5, -4.6), F(PLATE, 0.66), skip=("up", "down"), name="bridge")
    m.cube((3.0, 3.0, -5.3), (4.0, 4.5, -4.6), F(PLATE, 0.62), mirror=True, skip=("up", "down"), name="temple")
    m.cube((-4.0, 0.75, -5.3), (4.0, 3.0, -4.6), F(PLATE, 0.66, north=lower), name="lower")
    m.cube((-2.5, 0.1, -5.3), (2.5, 0.75, -4.6), F(PLATE, 0.56), skip=("up",), name="chin")
    m.cube((-0.75, 1.75, -5.8), (0.75, 3.5, -5.3), F(PLATE, 0.74), skip=("south",), name="nose")
    m.cube((4.0, 4.5, -4.95), (4.6, 6.0, -4.6), F(BAND, 0.4), mirror=True, skip=("west",), name="clip")
    strap(m, BAND, 4.5, 6.0)
    return m


def plague_doctor():
    HIDE, BRASS, GLASSM, DARK = 0, 1, 2, 3
    m = WearModel("plague_doctor", "Plague Doctor", "mask", "head", mats(LEATHER, GOLD, SKY, BLACK), tint=[HIDE], price=1200, accent="#7c482a",
                  description="A leather beak mask with round brass goggles.")

    def stitched(c):
        for y in range(1, c.h - 1, 2):
            c.put(c.rect(c.w // 2 - 1, y, c.w // 2 + 1, y + 1), HIDE, 0.62)
        c.put(R(c, 0, 0, 0, 1), HIDE, 0.2), c.put(R(c, 0, -1, 0, 0), HIDE, 0.2)

    def lens(c):
        c.put(c.rect(0, 0, c.w, c.h), BRASS, 0.5)
        c.put(c.rect(1, 1, c.w - 1, c.h - 1), GLASSM, 0.12)
        c.put(c.rect(1, 1, 3, 2), GLASSM, 0.7), c.put(c.rect(1, 2, 2, 3), GLASSM, 0.7)
    m.cube((-4.0, 0.5, -5.2), (4.0, 7.75, -4.6), F(HIDE, 0.3, north=stitched), name="face")
    m.cube((1.0, 3.75, -5.9), (3.5, 6.25, -5.2), F(BRASS, 0.42, north=lens), mirror=True, skip=("south",), name="goggle")
    seam = lambda c, f: c.put(R(c, 0, -1, 0, 0), HIDE, 0.26)
    m.cube((-1.5, 0.75, -6.75), (1.5, 3.75, -5.2), F(HIDE, 0.5, sides=seam), skip=("south",), name="beak_1")
    m.cube((-1.25, 0.5, -8.25), (1.25, 3.0, -6.75), F(HIDE, 0.56, sides=seam,
           east=lambda c: c.put(c.rect(1, 1, 2, 2), DARK, 0.2), west=lambda c: c.put(c.rect(c.w - 2, 1, c.w - 1, 2), DARK, 0.2)), skip=("south",), name="beak_2")
    m.cube((-1.0, 0.25, -9.5), (1.0, 2.25, -8.25), F(HIDE, 0.62, sides=seam), skip=("south",), name="beak_3")
    m.cube((-0.5, 0.0, -10.5), (0.5, 1.25, -9.5), F(HIDE, 0.7), skip=("south",), name="beak_tip")
    m.cube((4.0, 4.25, -4.95), (4.6, 5.75, -4.6), F(DARK, 0.4), mirror=True, skip=("west",), name="clip")
    strap(m, DARK, 4.25, 5.75)
    return m


def skull_mask():
    BONEM, DARK = 0, 1
    m = WearModel("skull_mask", "Skull Mask", "mask", "head", mats(BONE, BLACK), tint=[BONEM], price=950, accent="#ddcda8",
                  description="A bone half-mask: bared teeth, cheekbones and a hollow nose.")

    def jaw(c):
        c.put(R(c, 0, -1, 0, 0), BONEM, 0.4)
        mid = c.w // 2
        c.put(c.rect(mid - 1, 0, mid + 1, 2), DARK, 0.15)             # the nose hollow
        c.put(c.rect(mid - 2, 1, mid + 2, 2), DARK, 0.15)
        for x in (1, c.w - 4):                                        # cracks
            c.put(c.rect(x, 1, x + 3, 2), BONEM, 0.36)

    def teeth(c):
        c.put(c.rect(0, 0, c.w, c.h), BONEM, 0.86)
        c.put(R(c, 0, c.h // 2 - 0, 0, c.h // 2 + 1), DARK, 0.15) if c.h > 2 else None
        for x in range(1, c.w, 2):
            c.put(c.rect(x, 0, x + 1, c.h), DARK, 0.2)
    m.cube((-4.95, 0.25, -5.3), (4.95, 3.75, -4.6), F(BONEM, 0.56, north=jaw), name="jaw")
    m.cube((-3.25, 0.5, -5.8), (3.25, 2.0, -5.3), F(BONEM, 0.7, north=teeth), skip=("south",), name="teeth")
    m.cube((2.25, 2.5, -5.8), (4.95, 3.75, -5.3), F(BONEM, 0.74), mirror=True, skip=("south",), name="cheekbone")
    m.cube((4.6, 0.25, -4.6), (4.95, 3.0, -1.5), F(BONEM, 0.5), mirror=True, skip=("west", "north"), name="hinge")
    strap(m, DARK, 2.0, 3.0, front=-1.5)
    return m


def welding_mask():
    SHELLM, FRAME, GLASSM, BAND = 0, 1, 2, 3
    m = WearModel("welding_mask", "Welding Mask", "mask", "head", mats(IRON, STEEL, GLASS, BLACK), tint=[SHELLM], price=1000, accent="#454956",
                  description="A flip-down welding shield with a dark glass window.")

    def window(c):
        c.put(c.rect(0, 0, c.w, c.h), FRAME, 0.55)
        c.put(c.rect(1, 1, c.w - 1, c.h - 1), GLASSM, 0.2)
        c.put(c.rect(2, 1, 5, 2), GLASSM, 0.75), c.put(c.rect(2, 2, 3, 3), GLASSM, 0.75)

    def shield(c):
        c.put(R(c, 0, 0, 0, 1), SHELLM, 0.78), c.put(R(c, 0, -1, 0, 0), SHELLM, 0.3)
        for x in (1, c.w - 2):
            c.put(c.rect(x, 2, x + 1, 3), FRAME, 0.7), c.put(c.rect(x, c.h - 3, x + 1, c.h - 2), FRAME, 0.7)

    def bolt(c):
        c.put(c.rect(c.w // 2 - 1, c.h // 2 - 2, c.w // 2 + 1, c.h // 2), FRAME, 0.75)
    m.cube((-4.25, 0.75, -5.6), (4.25, 8.0, -4.8), F(SHELLM, 0.56, north=shield), name="shield")
    m.cube((-3.0, 0.1, -5.6), (3.0, 0.75, -4.8), F(SHELLM, 0.48), skip=("up",), name="chin")
    m.cube((-2.75, 3.25, -6.1), (2.75, 5.75, -5.6), F(FRAME, 0.45, north=window), skip=("south",), name="window")
    m.cube((4.25, 0.75, -5.6), (4.95, 7.5, -2.0), F(SHELLM, 0.5, east=bolt, west=bolt), mirror=True, skip=("west",), name="wing")
    strap(m, BAND, 5.0, 6.25, front=-2.0)
    return m


# ============================================================ feet
# Shoes are built on the right leg (x -0.1..3.9, the foot's sole at y = -24) and mirrored for the left one. They
# reach 2.6 px out from the leg's middle (over the pants layer and leggings), 2.3 on the inside; armor boots hide them.
FOOT, LEG_X = -24.0, 1.9


def fx(c, f, x):
    """x counted from the toe on a side face (the east face runs back to front, the west face front to back)."""
    return x if f == "west" else c.w - 1 - x


def court_sneakers():
    UPPER, TAB, LINE = 0, 1, 2
    m = WearModel("court_sneakers", "Court Sneakers", "feet", "rightLeg", mats(WHITE, RED, IRON), tint=[TAB], price=800, accent="#d83a34",
                  mirror="leftLeg", description="Clean white court low-tops: a thick gum sole, a toe cap, laces and a coloured side stripe and heel tab.")
    x0, x1 = LEG_X - 2.3, LEG_X + 2.6
    ux0, ux1 = x0, x1 - 0.1

    def sole(c, f):                                 # white midsole above, grey outsole below, a dark line under it
        if f in SIDES:
            c.put(R(c, 0, 0, 0, 1), UPPER, 0.78)
            c.put(R(c, 0, 1, 0, 0), LINE, 0.55)
            c.put(R(c, 0, -1, 0, 0), LINE, 0.3)
        if f == "down":
            c.put(R(c, 0, 0, 0, 0), LINE, 0.42)
            for y in range(1, c.h - 1, 2):
                c.put(R(c, 1, y, -1, y + 1), LINE, 0.3)

    def quarter(c, f):                              # heel and ankle: a rising stripe, padded collar
        if f in ("east", "west"):
            c.put(R(c, 0, 0, 0, 1), LINE, 0.5)
            c.put(R(c, 0, 1, 0, 2), UPPER, 0.62)
            for k in range(4):
                x = fx(c, f, 1 + k)
                c.put(c.rect(x, 4 - k, x + 1, 6 - k), TAB, 0.5)
            c.put(R(c, 0, -1, 0, 0), UPPER, 0.5)
        if f == "south":
            c.put(R(c, 0, 0, 0, 1), LINE, 0.5)
            c.put(c.rect(c.w // 2 - 2, 2, c.w // 2 + 2, c.h - 1), TAB, 0.5)
            c.put(c.rect(c.w // 2 - 2, c.h - 1, c.w // 2 + 2, c.h), TAB, 0.36)

    def vamp(c, f):
        if f in ("east", "west"):
            c.put(R(c, 0, -1, 0, 0), UPPER, 0.5)
            c.put(c.rect(fx(c, f, 0), 0, fx(c, f, 0) + 1, c.h), LINE, 0.55)       # seam between the vamp and the toe cap
        if f == "up":
            for y in range(0, c.h, 2):
                c.put(R(c, 2, y, -2, y + 1), UPPER, 1.0)
                c.put(R(c, 2, y + 1, -2, y + 2), LINE, 0.55) if y + 1 < c.h else None
            c.put(c.rect(0, 0, 2, c.h), UPPER, 0.8), c.put(c.rect(c.w - 2, 0, c.w, c.h), UPPER, 0.8)

    def toe(c, f):
        if f == "north":
            c.put(R(c, 0, 0, 0, 1), UPPER, 0.9)
            c.put(R(c, 0, -1, 0, 0), UPPER, 0.5)
        if f in ("east", "west"):
            c.put(R(c, 0, -1, 0, 0), UPPER, 0.5)
        if f == "up":
            c.put(c.rect(0, c.h - 1, c.w, c.h), LINE, 0.55)

    def tongue(c, f):
        if f in SIDES:
            c.put(R(c, 0, 0, 0, 1), TAB, 0.5)
        if f == "up":
            c.put(R(c, 0, 0, 0, 1), TAB, 0.5)

    m.cube((x0, FOOT - 0.5, -4.5), (x1, FOOT - 0.5 + 1.0, 2.5), F(UPPER, 0.74, bottom=-0.3, sides=sole, down=lambda c: sole(c, "down")), name="sole")
    m.cube((ux0, FOOT - 0.5 + 1.0, -1.0), (ux1, FOOT - 0.5 + 4.0, 2.5), F(UPPER, 0.74, sides=quarter), skip=("down",), name="quarter")
    m.cube((ux0, FOOT - 0.5 + 1.0, -3.0), (ux1, FOOT - 0.5 + 3.0, -1.0), F(UPPER, 0.7, sides=vamp, up=lambda c: vamp(c, "up")), skip=("down", "south"), name="vamp")
    m.cube((ux0 + 0.25, FOOT - 0.5 + 1.0, -4.25), (ux1 - 0.25, FOOT - 0.5 + 2.0, -3.0), F(UPPER, 0.86, sides=toe, up=lambda c: toe(c, "up")), skip=("down", "south"), name="toe")
    m.cube((LEG_X - 1.0, FOOT - 0.5 + 3.0, -2.6), (LEG_X + 1.4, FOOT - 0.5 + 4.0, -2.0), F(UPPER, 0.62, sides=tongue, up=lambda c: tongue(c, "up")), skip=("down", "south"), name="tongue")
    return m


def work_boots():
    HIDE, DARK, LACE, SOLE = 0, 1, 2, 3
    m = WearModel("work_boots", "Work Boots", "feet", "rightLeg", mats(TAN, LEATHER, STRAW, BLACK), tint=[HIDE], price=900, accent="#d1994c",
                  mirror="leftLeg", description="Sturdy tan work boots: a lugged black sole, a heel block, a stitched toe cap, laces up the front and a dark padded collar.")
    x0, x1 = LEG_X - 2.3, LEG_X + 2.55
    ux0, ux1 = x0, x1 - 0.1

    def sole(c, f):
        if f in SIDES:
            c.put(R(c, 0, 0, 0, 1), DARK, 0.2)                  # the welt, a thin dark leather line
            for x in range(0, c.w, 2):
                c.put(c.rect(x, c.h - 1, x + 1, c.h), SOLE, 0.1)    # lugs
        if f == "down":
            c.put(R(c, 0, 0, 0, 0), SOLE, 0.05)
            for y in range(1, c.h - 1, 2):
                c.put(R(c, 1, y, -1, y + 1), SOLE, 0.22)

    def shaft(c, f):
        if f in ("east", "west"):
            c.put(R(c, 0, 0, 0, 1), DARK, 0.62)                 # collar
            c.put(R(c, 0, 1, 0, 2), DARK, 0.4)
            for k in range(0, c.w, 2):                          # stitching along the welt
                c.put(c.rect(k, c.h - 1, k + 1, c.h), LACE, 0.55)
        if f == "south":
            c.put(R(c, 0, 0, 0, 2), DARK, 0.55)
            c.put(c.rect(c.w // 2 - 1, 2, c.w // 2 + 1, c.h - 1), DARK, 0.5)     # pull tab
            for k in range(0, c.w, 2):
                c.put(c.rect(k, c.h - 1, k + 1, c.h), LACE, 0.55)

    def front(c):                                          # the lace panel
        c.put(R(c, 0, 0, 0, 2), DARK, 0.6)
        c.put(R(c, 0, 2, 0, 3), DARK, 0.4)
        mid = c.w // 2
        c.put(c.rect(mid - 2, 2, mid + 2, c.h), DARK, 0.35)
        for y in range(3, c.h - 1, 2):
            c.put(c.rect(mid - 2, y, mid + 2, y + 1), LACE, 0.8)

    def laceup(c):
        mid = c.w // 2
        c.put(c.rect(mid - 2, 0, mid + 2, c.h), DARK, 0.35)
        for y in range(0, c.h, 2):
            c.put(c.rect(mid - 2, y, mid + 2, y + 1), LACE, 0.8)

    def toecap(c, f):
        if f in ("east", "west"):
            c.put(R(c, 0, -1, 0, 0), HIDE, 0.34)
            c.put(c.rect(fx(c, f, 3), 0, fx(c, f, 3) + 1, c.h - 1), DARK, 0.45)   # stitched seam behind the cap
        if f == "north":
            c.put(R(c, 0, 0, 0, 1), HIDE, 0.7)
        if f == "up":
            c.put(c.rect(0, c.h - 1, c.w, c.h), DARK, 0.45)

    m.cube((x0, FOOT - 0.5, -4.5), (x1, FOOT - 0.5 + 1.0, 2.7), F(SOLE, 0.3, bottom=-0.1, sides=sole, down=lambda c: sole(c, "down")), name="sole")
    m.cube((ux0, FOOT - 0.5 + 1.0, 1.0), (ux1 + 0.0, FOOT - 0.5 + 1.6, 2.7), F(DARK, 0.3, side=-0.04), skip=("up", "down"), name="heel")
    m.cube((ux0, FOOT - 0.5 + 1.0, -2.45), (ux1, FOOT - 0.5 + 5.0, 2.6), F(HIDE, 0.5, sides=shaft, north=front), skip=("down",), name="shaft")
    m.cube((ux0, FOOT - 0.5 + 1.0, -4.25), (ux1, FOOT - 0.5 + 2.5, -2.45), F(HIDE, 0.58, sides=toecap, up=laceup), skip=("down", "south"), name="toe")
    m.cube((ux0, FOOT - 0.5 + 5.0, -2.6), (ux1 + 0.1, FOOT - 0.5 + 5.5, 2.7), F(DARK, 0.45), skip=("down",), name="collar")
    return m


# ============================================================ the Velo backpack
# The logo as a pixel patch (from Logo.png, 18 x 14): two strokes on the left, the arrow, the right stroke.
VELO_LOGO = ["######.......#.###",
             ".######...####.###",
             ".....###.#####.##.",
             "..##..##..###.###.",
             "...##.##.###.##...",
             "...###.#.##.###...",
             "....##..###.##....",
             "....##.###.###....",
             ".....#.##.###.....",
             "......###.###.....",
             "......######......",
             ".......####.......",
             ".......####.......",
             "........##........"]


def velo_backpack():
    BODYM, TRIM, PATCH, BASE = 0, 1, 2, 3
    m = WearModel("velo_backpack", "Velo Backpack", "back", "body", mats(BLACK, RED, IRON, IRON), tint=[BODYM], price=1100, accent="#d83a34",
                  description="A sturdy backpack with the Velo logo on a dark stitched patch - recolour the bag, the logo stays.")

    def logo(c):
        c.put(c.rect(0, 0, c.w, c.h), PATCH, 0.12)                              # a dark patch sewn on, no light slab
        for x in range(1, c.w - 1):                                              # red running stitches round it
            if x % 2:
                c.put(c.rect(x, 1, x + 1, 2), TRIM, 0.55), c.put(c.rect(x, c.h - 2, x + 1, c.h - 1), TRIM, 0.55)
        for y in range(1, c.h - 1):
            if y % 2:
                c.put(c.rect(1, y, 2, y + 1), TRIM, 0.55), c.put(c.rect(c.w - 2, y, c.w - 1, y + 1), TRIM, 0.55)
        ox, oy = (c.w - 18) // 2, (c.h - 14) // 2
        for y, row in enumerate(VELO_LOGO):
            for x, ch in enumerate(row):
                if ch == "#":
                    c.put(c.rect(ox + x, oy + y, ox + x + 1, oy + y + 1), TRIM, 0.72 - 0.02 * y)

    def piping(c, f):
        c.put(R(c, 0, -1, 0, 0), TRIM, 0.5)

    def zip_(c):
        c.put(R(c, 0, -1, 0, 0), TRIM, 0.5)
        c.put(R(c, 2, -3, -2, -2), BASE, 0.2)
        c.put(R(c, -4, -3, -3, -1), TRIM, 0.7)
    m.cube((-4.0, -11.0, 2.3), (4.0, -2.3, 6.0), F(BODYM, 0.5), skip=("north", "up", "down"), name="main")
    m.cube((-4.25, -11.75, 2.3), (4.25, -10.25, 6.35), F(BASE, 0.3, sides=lambda c, f: c.put(R(c, 0, 0, 0, 1), BASE, 0.6)), skip=("north",), name="base")
    m.cube((-4.25, -4.25, 2.3), (4.25, -1.9, 6.5), F(BODYM, 0.6, sides=piping, south=zip_), skip=("north",), name="lid")
    m.cube((-2.75, -9.25, 6.0), (2.75, -4.75, 6.5), F(PATCH, 0.2, south=logo), skip=("north",), name="logo", chunk=0.25)
    m.cube((4.0, -10.25, 3.1), (5.2, -6.0, 5.5), F(BODYM, 0.42, sides=lambda c, f: c.put(R(c, 0, 0, 0, 1), TRIM, 0.5)), mirror=True, skip=("west",), name="pocket")
    m.cube((-1.75, -1.9, 3.75), (-1.25, -1.45, 4.5), F(BASE, 0.4), mirror=True, skip=("down",), name="handle_post")
    m.cube((-1.75, -1.45, 3.75), (1.75, -1.05, 4.5), F(BASE, 0.5), name="handle")
    return m


ALL = [viking_helmet, flower_crown, pirate_hat, straw_hat, propeller_cap, antlers, miner_helmet,
       greatsword, guitar, knight_shield, hunters_quiver, turtle_shell,
       bandana, hockey_mask, plague_doctor, skull_mask, welding_mask, court_sneakers, work_boots, velo_backpack]
