"""The block pets: small companions built Blockbench-style from a handful of clean cuboids, big heads on small
bodies, each with a hand-placed pixel face on shaded block skins (model.py). Every function returns a model.Pet; the
numbers in its meta are what anim.py and the game read (kind, gait, scale, where it follows and perches).

Faces are drawn as rows of characters: K is the dark line colour, W white; the rest is per pet."""
from model import Pet, ramp

K = "#1d1622"
W = "#ffffff"
BLUSH = "#ff8fa3"


def eyes(pet, head, frm, to, ex, ey, base, rows=("WK", "KK"), pal=None, bone="head", closed="K"):
    """Both eyes on the front of the head cuboid frm..to, the +x one ex texels in from that edge and ey down from the top;
    plus their lids (the closed eyes shown for a blink)."""
    pal = {"K": K, "W": W, **(pal or {})}
    w, h = len(rows[0]), len(rows)
    fw = int(round(to[0] - frm[0]))
    head.art("F", fw - ex - w, ey, rows, pal)
    head.art("F", ex, ey, rows, pal)
    for side, x0 in ((1, to[0] - ex - w), (-1, frm[0] + ex)):
        lid = pet.cube("lid" + ("R" if side > 0 else "L"), bone, (x0, to[1] - ey - h, to[2]), (x0 + w, to[1] - ey, to[2] + 0.15), base, grain=0)
        lid.clear("BRLUD").flat("F")
        lid.art("F", 0, h - 1, [closed * w], {"K": K, "D": -2})


def legs(pet, x, zf, zb, size, height, base, paint=None, bones=True):
    """Four legs: x = the inner edge of the +x pair, zf / zb the front edges of the front / back pair."""
    w, d = size
    for tag, z in (("F", zf), ("B", zb)):
        if bones:
            pet.bone(f"leg{tag}R", "pet", (x + w / 2, height, z - d / 2))
            pet.bone(f"leg{tag}L", "pet", (-x - w / 2, height, z - d / 2))
        pet.pair(f"leg{tag}", f"leg{tag}", (x, 0, z - d), (x + w, height, z), base, paint=paint)


# ---------------------------------------------------------------- fox

def fox():
    p = Pet("fox", "Rusty the Fox", kind="walk", gait="walk", scale=0.6, leg=3, accent="#ff8a3a", follow=[15, 0, -16], perch=[6.4, 24, -0.4],
            price=1900, description="A little block fox with a bushy white-tipped tail. Trots after you, does a spin when you stand still and naps on your shoulder.")
    O, C, S = "#e9772e", "#fff0dc", "#4b2b29"
    p.bone("body", "pet", (0, 3, 0))
    p.bone("head", "body", (0, 8, 3.5))
    p.bone("earR", "head", (2.5, 13, 6))
    p.bone("earL", "head", (-2.5, 13, 6))
    p.bone("tail", "body", (0, 7, -4.5))
    body = p.cube("body", "body", (-3, 3, -5), (3, 8, 4), O)
    body.fill("D", C).fill("F", C, 1, 2, 5, 5).fill("RL", C, None, 4, None, 5)
    head = p.cube("head", "head", (-4, 6, 3), (4, 13, 9), O)
    head.art("F", 0, 3, ["C......C", "CC....CC", "CCC..CCC", "CCCCCCCC"], {"C": ramp(C)})
    head.sides(0, 4, ["C", "CC", "CCC"], {"C": ramp(C)})
    head.fill("D", C)
    eyes(p, head, (-4, 6, 3), (4, 13, 9), 1, 2, O)
    snout = p.cube("snout", "head", (-2, 6, 9), (2, 9, 11), C, grain=0)
    snout.art("F", 1, 0, ["KK"], {"K": K}).art("U", 1, 1, ["KK"], {"K": K}).art("F", 1, 2, ["DD"], {"D": -1})

    def ear(s):
        s.art("F", 1, 1, ["I"], {"I": "#ffe3c8"})
    p.pair("ear", "ear", (1, 13, 5.5), (4, 15, 6.5), O, paint=ear, grain=0)
    p.pair("eartip", "ear", (2, 15, 5.5), (3, 16, 6.5), S, grain=0)
    legs(p, 1, 3.5, -2.5, (2, 2), 3, S)
    tail = p.cube("tail", "tail", (-2, 5, -11), (2, 9, -5), O, rot=(32, 0, 0), origin=(0, 7, -5))
    tail.fill("B", C).fill("R", C, 4, None, None, None).fill("L", C, None, None, 2, None).fill("U", C, None, None, None, 2).fill("D", C, None, 4, None, None)
    return p


# ---------------------------------------------------------------- cat

def cat():
    p = Pet("cat", "Miso the Cat", kind="walk", gait="walk", scale=0.6, leg=3, wag=11, accent="#9be05a", follow=[15, 0, -16], perch=[6.3, 24, -0.4],
            price=1900, description="A tuxedo block cat with white socks and a tail held high. Pads along beside you and loafs on your shoulder.")
    G, C, P, I = "#3d3c50", "#f6f3ee", "#f291a6", "#9be05a"
    p.bone("body", "pet", (0, 3, 0))
    p.bone("head", "body", (0, 8, 3))
    p.bone("earR", "head", (2.5, 13, 5.5))
    p.bone("earL", "head", (-2.5, 13, 5.5))
    p.bone("tail", "body", (0, 7.5, -4))
    p.bone("tail2", "tail", (0, 12.5, -5))
    body = p.cube("body", "body", (-2.5, 3, -4), (2.5, 8, 3), G)
    body.fill("F", C, 1, 1, 4, None).fill("D", C, 1, None, 4, 4)
    head = p.cube("head", "head", (-3.5, 7, 2), (3.5, 13, 8), G)
    head.art("F", 2, 3, ["CCC", "CCC", "CCC"], {"C": ramp(C)})
    head.art("F", 3, 3, ["P"], {"P": P}).art("F", 2, 4, ["D.D"], {"D": -1})
    head.art("F", 0, 4, ["D", "."], {"D": 1}).art("F", 6, 4, ["D", "."], {"D": 1})   # whisker flecks
    eyes(p, head, (-3.5, 7, 2), (3.5, 13, 8), 1, 2, G, rows=("IK", "IK"), pal={"I": I})

    def ear(s):
        s.art("F", 1, 1, ["P"], {"P": P})
    p.pair("ear", "ear", (1.5, 13, 5), (3.5, 14, 6), G, grain=0)
    p.pair("eartip", "ear", (2.5, 14, 5), (3.5, 15.5, 6), G, grain=0)

    def sock(s):
        s.fill("FBRL", C, None, 2, None, None).fill("D", C)
    legs(p, 0.5, 3, -2, (2, 2), 3, G, paint=sock)
    p.cube("tail", "tail", (-1, 7, -6), (1, 13, -4), G, grain=0)
    tip = p.cube("tail2", "tail2", (-1, 12, -8), (1, 14, -6), G, grain=0)
    tip.fill("B", C).fill("R", C, 1, None, None, None).fill("L", C, None, None, 1, None).fill("UD", C, None, 0, None, 1)
    tip.fill("D", C)
    return p


# ---------------------------------------------------------------- bunny

def bunny():
    p = Pet("bunny", "Clover the Bunny", kind="walk", gait="hop", scale=0.6, leg=2, hop=3.4, accent="#ffb6c8", follow=[15, 0, -16], perch=[6.4, 24, -0.4],
            price=1900, description="A soft block bunny with one floppy ear and a cotton tail. Hops along behind you and curls up on your shoulder.")
    C, B, P = "#f3e9da", "#b98a62", "#f5a9b8"
    p.bone("body", "pet", (0, 2, 0))
    p.bone("head", "body", (0, 8, 2))
    p.bone("earR", "head", (2, 14, 4.5))
    p.bone("earL", "head", (-2, 14, 4.5))
    p.bone("tail", "body", (0, 5, -4))
    body = p.cube("body", "body", (-3, 2, -4), (3, 8, 3), C)
    body.art("U", 3, 1, ["BBB", "BB."], {"B": ramp(B)}).art("R", 4, 0, ["BB", "B."], {"B": ramp(B)})
    head = p.cube("head", "head", (-4, 7, 1), (4, 14, 7), C)
    head.art("F", 5, 0, ["BBB", "BBB", "BBB", ".BB"], {"B": ramp(B)}).art("U", 5, 3, ["BBB", "BBB", "BBB"], {"B": ramp(B)})
    head.art("R", 0, 0, ["BB", "BB", "B."], {"B": ramp(B)})
    head.art("F", 3, 4, ["PP"], {"P": P}).art("F", 3, 5, ["KK"], {"K": -2})
    head.art("F", 0, 4, ["H"], {"H": BLUSH}).art("F", 7, 4, ["H"], {"H": BLUSH})
    eyes(p, head, (-4, 7, 1), (4, 14, 7), 1, 2, C)

    def ear(s):
        s.art("F", 0, 1, ["P", "P", "P", "P"], {"P": P}) if s.dim["F"][0] == 1 else s.art("F", 0, 1, ["P.", "P.", "P.", "P."], {"P": P})
    p.cube("earR", "earR", (1, 14, 4), (3, 20, 5), ramp(B), grain=0).art("F", 1, 1, ["P", "P", "P", "P"], {"P": P})
    # the other ear flops: bent half way up
    p.cube("earL", "earL", (-3, 14, 4), (-1, 17, 5), C, grain=0).art("F", 0, 1, ["P", "P"], {"P": P})
    p.cube("earLtip", "earL", (-3, 17, 4), (-1, 20, 5), C, rot=(0, 0, 62), origin=(-3, 17, 4.5), grain=0).art("F", 0, 0, ["P", "P"], {"P": P})
    p.bone("legFR", "pet", (2, 2, 2))
    p.bone("legFL", "pet", (-2, 2, 2))
    p.bone("legBR", "pet", (2.5, 2, -2))
    p.bone("legBL", "pet", (-2.5, 2, -2))
    p.pair("legF", "legF", (1, 0, 1), (3, 2, 3), C, grain=0)
    p.pair("legB", "legB", (1.5, 0, -4), (3.5, 2, 0), C, grain=0)
    p.cube("tail", "tail", (-1.5, 3.5, -6), (1.5, 6.5, -4), "#ffffff", grain=0)
    return p


# ---------------------------------------------------------------- frog

def frog():
    p = Pet("frog", "Puddle the Frog", kind="walk", gait="hop", scale=0.62, leg=1, hop=4.2, hops=2, nod=8, accent="#7ddc4a", follow=[15, 0, -16],
            perch=[6.6, 24, -0.4], price=1900,
            description="A wide-mouthed block frog with eyes on top of its head. Leaps after you in big hops and sits on your shoulder like a paperweight.")
    G, Y, D, E = "#62c443", "#eef0a8", "#3f9a3a", "#ffd94a"
    p.bone("body", "pet", (0, 1, 0))
    p.bone("head", "body", (0, 6, 2))   # the eyes ride on this
    body = p.cube("body", "body", (-4.5, 1, -4), (4.5, 7, 4), G)
    body.fill("D", Y).fill("F", Y, None, 4, None, None).fill("RL", Y, None, 5, None, None)
    body.art("F", 1, 3, ["K.......K"[0:7]], {"K": K})
    body.art("F", 0, 3, [".KKKKKKK."], {"K": "#2c6e30"}).art("F", 0, 2, ["K.......K"], {"K": "#2c6e30"})
    body.art("F", 0, 4, ["H.......H"], {"H": BLUSH})
    body.art("U", 1, 1, ["DD.....", "D...DD.", ".....D.", ".D.....", ".DD..D."], {"D": ramp(D)})
    body.sides(4, 1, ["DD", ".D"], {"D": ramp(D)})

    def eye(s):
        s.art("F", 0, 0, ["YYY", "YKK", "YKK"], {"Y": E, "K": K}).art("F", 1, 1, ["W"], {"W": W})
        s.art("R", 0, 1, ["Y"], {"Y": E})
    p.pair("eye", "head", (1.5, 6, 1.5), (4.5, 9, 4.5), G, paint=eye, grain=0)
    for side, x0 in ((1, 1.5), (-1, -4.5)):
        lid = p.cube("lid" + ("R" if side > 0 else "L"), "head", (x0, 6, 4.5), (x0 + 3, 9, 4.65), G, grain=0)
        lid.clear("BRLUD").flat("F").art("F", 0, 2, ["KKK"], {"K": "#2c6e30"})
    p.bone("throat", "body", (0, 1.2, 3.2))   # the croak: swells out of the chin
    p.cube("throat", "throat", (-2.5, 1.2, 1.9), (2.5, 3.2, 3.9), Y, grain=0)
    p.bone("legFR", "pet", (3.5, 1.5, 3))
    p.bone("legFL", "pet", (-3.5, 1.5, 3))
    p.bone("legBR", "pet", (4.5, 3, -2))
    p.bone("legBL", "pet", (-4.5, 3, -2))
    p.pair("legF", "legF", (3, 0, 3), (5, 2, 5.5), G, grain=0).fill("D", Y)
    p.pair("legB", "legB", (4.5, 1, -4.5), (6.5, 4, -0.5), G, grain=0)
    p.pair("footB", "legB", (4.5, 0, -2.5), (7, 1, 1.5), ramp(D), grain=0)
    return p


# ---------------------------------------------------------------- turtle

def turtle():
    p = Pet("turtle", "Moss the Turtle", kind="walk", gait="waddle", scale=0.62, leg=2, stride=24, steps=2, wag=8, nod=12, accent="#6fcf6a",
            follow=[15, 0, -16], perch=[6.6, 24, -0.4], price=1900,
            description="A cheerful block turtle under a mossy domed shell. Waddles after you at its own pace and dozes on your shoulder.")
    S, L, T, G = "#3d8f5a", "#74c66a", "#d9bd82", "#a9dc6c"
    p.bone("body", "pet", (0, 2, 0))
    p.bone("head", "body", (0, 5, 4))
    p.bone("tail", "body", (0, 3, -5))
    p.cube("plastron", "body", (-4.5, 2, -5), (4.5, 3, 5), T, grain=0)
    shell = p.cube("shell", "body", (-4.5, 3, -5), (4.5, 6, 5), S)
    shell.fill("FBRL", T, None, 2, None, None)
    shell.sides(1, 0, ["L.LL.LL.L."[0:8]], {"L": ramp(L)})
    dome = p.cube("dome", "body", (-3.5, 6, -4), (3.5, 8, 4), S)
    dome.art("U", 0, 0, ["LL.LLL.", "L.....L", ".......", "L..L..L", "L.LLL.L", "L..L..L", ".......", "LL.LLL."][0:8], {"L": ramp(L)})
    dome.sides(1, 0, ["L.LL.L"], {"L": ramp(L)})
    head = p.cube("head", "head", (-3, 3, 4), (3, 9, 9), G)
    head.art("F", 2, 4, ["K..K"[1:3]], {"K": K})
    head.art("F", 1, 4, ["K..K"], {"K": "#4a8f3c"}).art("F", 2, 5, ["KK"], {"K": "#4a8f3c"})
    head.art("F", 0, 4, ["H"], {"H": BLUSH}).art("F", 5, 4, ["H"], {"H": BLUSH})
    head.fill("D", T)
    eyes(p, head, (-3, 3, 4), (3, 9, 9), 0, 1, G, rows=("WK", "KK"))

    def foot(s):
        s.fill("D", T).art("F", 0, 2, ["T.T"], {"T": ramp(T)})
    legs(p, 2.5, 4, -2, (3, 3), 3, G, paint=foot)
    p.cube("tail", "tail", (-0.5, 2.5, -7), (0.5, 3.5, -5), G, grain=0)
    return p


# ---------------------------------------------------------------- bee

def bee():
    p = Pet("bee", "Bizzy the Bee", kind="fly", gait="fly", buzz=True, flap=26, fold=-20, scale=0.56, leg=1, lean=12, accent="#ffcc33",
            follow=[16, 25, -17], perch=[6.6, 24, -0.4], price=1900,
            description="A round block bee with tiny wings that never stop. Buzzes along at your shoulder and settles down there when you rest.")
    Y, D, WG = "#ffc92e", "#3b2b2e", "#dff3ff"
    p.bone("body", "pet", (0, 1.5, 0))
    p.bone("wingR", "body", (1.5, 8.5, 0))
    p.bone("wingL", "body", (-1.5, 8.5, 0))
    p.bone("antR", "body", (1.5, 8.5, 3.5))
    p.bone("antL", "body", (-1.5, 8.5, 3.5))
    body = p.cube("body", "body", (-3.5, 1.5, -4.5), (3.5, 8.5, 4.5), Y)
    for x0 in (2, 5):   # stripes round the middle (R face: left is the front)
        body.fill("R", D, x0, None, x0 + 2, None).fill("L", D, 9 - x0 - 2, None, 9 - x0, None)
        body.fill("U", D, None, 9 - x0 - 2, None, 9 - x0).fill("D", D, None, x0, None, x0 + 2)
    body.fill("B", D)
    body.art("F", 2, 4, ["K.K"], {"K": K}).art("F", 2, 5, [".K."], {"K": K})
    body.art("F", 0, 4, ["H"], {"H": BLUSH}).art("F", 6, 4, ["H"], {"H": BLUSH})
    eyes(p, body, (-3.5, 1.5, -4.5), (3.5, 8.5, 4.5), 1, 1, Y, rows=("WK", "KK", "KK"), bone="body")
    p.cube("stinger", "body", (-0.5, 4, -6), (0.5, 5, -4.5), D, grain=0)

    def wing(s):
        s.art("U", 0, 0, ["WWWW.", "WSWWW", "WWSWW", ".WWWW"], {"W": WG, "S": "#b9dcf2"})
        s.art("D", 0, 0, [".WWWW", "WWSWW", "WSWWW", "WWWW."], {"W": WG, "S": "#b9dcf2"})
    p.pair("wing", "wing", (1.5, 8.5, -2), (6.5, 9, 2), WG, paint=wing, grain=0)

    def ant(s):
        pass
    p.pair("ant", "ant", (1, 8.5, 3), (2, 10.5, 4), D, paint=ant, grain=0)
    p.pair("antball", "ant", (0.75, 10.5, 2.75), (2.25, 12, 4.25), D, grain=0)
    legs(p, 1, 2.5, -1, (1, 1), 1.5, D)
    return p


# ---------------------------------------------------------------- dragon

def dragon():
    p = Pet("dragon", "Sprout the Dragonling", kind="fly", gait="fly", flap=30, fold=-62, scale=0.56, leg=3, lean=14, accent="#4fd6a0",
            follow=[16, 24, -18], perch=[6.6, 24, -0.4], price=2400,
            description="A baby block dragon, all head and horns, on wings a size too small. Flaps along behind you and curls its tail on your shoulder.")
    G, C, H, M = "#3fb98c", "#f6e7a6", "#f7efdc", "#f28c3a"
    p.bone("body", "pet", (0, 3, 0))
    p.bone("head", "body", (0, 9, 2.5))
    p.bone("wingR", "body", (2, 8.5, -1))
    p.bone("wingL", "body", (-2, 8.5, -1))
    p.bone("tail", "body", (0, 5, -3.5))
    p.bone("tail2", "tail", (0, 5, -7.5))
    body = p.cube("body", "body", (-3, 3, -4), (3, 9, 3), G)
    body.fill("F", C, 1, 1, 5, None).fill("D", C)
    body.art("F", 1, 2, ["DDDD"], {"D": -1}).art("F", 1, 4, ["DDDD"], {"D": -1})
    head = p.cube("head", "head", (-4, 8, 1), (4, 15, 8), G)
    head.art("F", 0, 5, ["H......H"], {"H": BLUSH})
    eyes(p, head, (-4, 8, 1), (4, 15, 8), 1, 2, G, rows=("WK", "AK", "AK"), pal={"A": "#ffb52e"})
    snout = p.cube("snout", "head", (-2.5, 8, 8), (2.5, 11, 10.5), G, grain=0)
    snout.art("U", 1, 2, ["K.K"], {"K": "#1f6a55"}).art("F", 0, 2, ["DDDDD"], {"D": -1}).fill("D", C)
    snout.art("F", 0, 1, ["W...W"], {"W": W})   # two little fangs
    p.pair("horn", "head", (2, 15, 2), (3, 17, 3), H, rot=(-20, 0, 0), origin=(2.5, 15, 2.5), grain=0)
    for i, (z, hgt) in enumerate(((0.5, 2), (-2.5, 2))):
        p.cube(f"spike{i}", "body", (-0.5, 9, z - 1.5), (0.5, 9 + hgt - 1, z), M, grain=0)
    p.cube("crestspike", "head", (-0.5, 15, 3.5), (0.5, 16.5, 6), M, grain=0)

    def wing(s):
        s.fill("FB", M, 1, 1, None, None)
        s.art("F", 0, 0, ["GGGGGGG", "GMMDMMD", "GMMDMMD", "GMMDMM.", "GMMDM..", ".MM...."], {"G": ramp(G), "M": ramp(M), "D": ramp("#d76a2a")})
        s.art("B", 0, 0, ["GGGGGGG", "DMMDMMG", "DMMDMMG", ".MMDMMG", "..MDMMG", "....MM."], {"G": ramp(G), "M": ramp(M), "D": ramp("#d76a2a")})
        s.art("F", 0, 3, ["......N", ".....NN", "N..NNNN"], {"N": None}).art("B", 0, 3, ["N......", "NN.....", "NNNN..N"], {"N": None})
        s.clear("D")
    p.pair("wing", "wing", (2, 4, -1.5), (9, 10, -1), G, rot=(0, 0, 0), paint=wing, grain=0)
    legs(p, 1, 2.5, -1.5, (2, 2), 3, G, paint=lambda s: s.art("F", 0, 2, ["HH"], {"H": H}))
    p.cube("tail", "tail", (-1.5, 3.5, -8), (1.5, 6.5, -4), G, grain=0).fill("D", C)
    t2 = p.cube("tail2", "tail2", (-1, 4, -11), (1, 6, -8), G, grain=0)
    t2.fill("D", C)
    p.cube("tailtip", "tail2", (-1.5, 4.5, -13), (1.5, 5.5, -11), M, grain=0)
    return p


# ---------------------------------------------------------------- capybara

def capybara():
    p = Pet("capybara", "Yuzu the Capybara", kind="walk", gait="walk", scale=0.6, leg=2, stride=26, nod=14, accent="#f5a03a",
            follow=[15, 0, -16], perch=[6.6, 24, -0.4], price=1900,
            description="The calmest block capybara there is, with a tangerine balanced on its head. Ambles after you without a care and dozes on your shoulder.")
    B, D, N, O, G = "#a87445", "#7d5232", "#33201a", "#ff9a2e", "#5fbf4a"
    p.bone("body", "pet", (0, 2, 0))
    p.bone("head", "body", (0, 7, 2.5))
    p.bone("earR", "head", (2.5, 12, 4))
    p.bone("earL", "head", (-2.5, 12, 4))
    body = p.cube("body", "body", (-3.5, 2, -5), (3.5, 8, 3), B)
    body.fill("D", D).shade("B", -1)
    head = p.cube("head", "head", (-3.5, 6, 2), (3.5, 12, 9), B)
    head.fill("F", D, 1, 3, 6, None)                       # the big square muzzle
    head.art("F", 2, 3, ["K.K"], {"K": N}).art("F", 3, 5, ["K"], {"K": N})
    head.art("F", 0, 4, ["H"], {"H": BLUSH}).art("F", 6, 4, ["H"], {"H": BLUSH})
    head.sides(0, 3, ["DD", "DD", "DD"], {"D": ramp(D)})
    eyes(p, head, (-3.5, 6, 2), (3.5, 12, 9), 1, 1, B, rows=("K", "K"))
    p.pair("ear", "ear", (2, 12, 3.5), (3, 13, 4.5), D, grain=0)
    p.bone("fruit", "head", (0, 12, 5.5))
    fruit = p.cube("tangerine", "fruit", (-1.5, 12, 4), (1.5, 14, 7), O, grain=0)
    fruit.art("U", 1, 1, ["D"], {"D": -1})
    p.cube("leaf", "fruit", (-0.5, 14, 5), (1.5, 14.5, 6), G, grain=0)
    legs(p, 1.5, 2.5, -2.5, (2, 2), 2, D)
    return p


# ---------------------------------------------------------------- drone

def drone():
    p = Pet("drone", "Bolt the Helper Drone", kind="fly", gait="hover", scale=0.56, leg=0, rps=4, rps_move=6, glow=1.6, accent="#4de8ff",
            follow=[16, 25, -17], perch=[6.8, 24, -0.4], price=2400,
            description="A pocket-sized helper drone with a pixel face on its visor. Hums along on one rotor, blinks at you and parks on your shoulder.")
    B, P, V, E, O, DK = "#e8edf3", "#9aa9bd", "#1b2233", "#4de8ff", "#ff8a2a", "#3a4252"
    p.bone("body", "pet", (0, 1, 0))
    p.bone("prop", "body", (0, 10, 0))
    p.bone("antR", "body", (2.5, 8, -2.5))
    body = p.cube("body", "body", (-4, 1, -4), (4, 8, 4), B)
    body.art("F", 1, 1, ["VVVVVV", "VVVVVV", "VVVVVV", "VVVVVV"], {"V": V})
    body.art("F", 2, 2, ["E..E", "E..E"], {"E": E}, glow=True)
    body.art("F", 3, 5, ["PP"], {"P": ramp(P)})
    body.fill("RL", P, None, 5, None, 6).sides(2, 2, ["OOO.", "...."], {"O": O})
    body.sides(6, 2, ["PP", "PP"], {"P": ramp(P)})
    body.art("B", 2, 2, ["PPPP", "P..P", "PPPP"], {"P": ramp(P)}).art("B", 3, 3, ["OO"], {"O": O}, glow=True)
    body.art("D", 3, 3, ["EE", "EE"], {"E": E}, glow=True)
    body.art("U", 2, 2, ["PPPP", "P..P", "P..P", "PPPP"], {"P": ramp(P)})
    for side, x0 in ((1, 1), (-1, -2)):
        lid = p.cube("lid" + ("R" if side > 0 else "L"), "body", (x0, 4, 4), (x0 + 1, 6, 4.15), V, grain=0)
        lid.clear("BRLUD").flat("F").art("F", 0, 0, ["V", "E"], {"V": V, "E": "#2a8fa3"})
    p.pair("pod", "body", (4, 2.5, -1.5), (5.5, 5.5, 1.5), P, grain=0).art("R", 1, 1, ["O"], {"O": O})
    p.cube("mast", "body", (-0.5, 8, -0.5), (0.5, 10, 0.5), DK, grain=0)
    blade = p.cube("blade", "prop", (-5, 10, -0.75), (5, 10.5, 0.75), DK, grain=0)
    blade.art("U", 0, 0, ["OO......OO"], {"O": O}).art("D", 0, 0, ["OO......OO"], {"O": O})
    p.cube("hub", "prop", (-1, 10, -1), (1, 11, 1), P, grain=0)
    ant = p.cube("ant", "antR", (2, 8, -3), (3, 10.5, -2), DK, grain=0)
    tip = p.cube("antlight", "antR", (2, 10.5, -3), (3, 11.5, -2), "#ff4d4d", grain=0)
    tip.glow_fill("*", 230)
    p.cube("skidR", "body", (2, 0, -3), (3, 1, 3), DK, grain=0)
    p.cube("skidL", "body", (-3, 0, -3), (-2, 1, 3), DK, grain=0)
    return p


# ---------------------------------------------------------------- salamander

def salamander():
    p = Pet("salamander", "Nixie the Salamander", kind="walk", gait="crawl", scale=0.6, leg=2, stride=30, wag=10, nod=10, accent="#ff7f92",
            follow=[15, 0, -16], perch=[6.8, 24, -0.4], price=2400,
            description="A smiling pond salamander with coral frills and a paddle tail. Wiggles along after you and drapes itself over your shoulder.")
    T, C, G, S = "#58cbc2", "#e4f7ea", "#ff7f92", "#a9f0e2"
    p.bone("body", "pet", (0, 2, 0))
    p.bone("head", "body", (0, 4, 3))
    p.bone("gillR", "head", (4.5, 6.5, 5))
    p.bone("gillL", "head", (-4.5, 6.5, 5))
    p.bone("tail", "body", (0, 4, -4))
    p.bone("tail2", "tail", (0, 4, -8))
    body = p.cube("body", "body", (-2.5, 2, -4), (2.5, 6, 3), T)
    body.fill("D", C).fill("RL", C, None, 3, None, None)
    body.art("U", 1, 1, ["S..", "..S", ".S.", "S..", "..S"], {"S": ramp(S)})
    head = p.cube("head", "head", (-4.5, 2, 3), (4.5, 8, 9), T)
    head.fill("D", C).fill("F", C, None, 4, None, None)
    head.art("F", 1, 3, ["K.....K"], {"K": "#2b7f86"}).art("F", 1, 4, [".KKKKK."], {"K": "#2b7f86"})
    head.art("F", 0, 3, ["H"], {"H": BLUSH}).art("F", 8, 3, ["H"], {"H": BLUSH})
    head.art("U", 2, 1, ["S...S", ".....", "..S.."], {"S": ramp(S)})
    eyes(p, head, (-4.5, 2, 3), (4.5, 8, 9), 1, 1, T, rows=("WK", "KK"))
    for i, (dy, ln, ang) in enumerate(((1.0, 3, 38), (-0.5, 3.5, 8), (-2.0, 3, -24))):
        def frill(s):
            s.art("F", -1, 0, ["L"], {"L": "#ffc0c8"}).art("U", -1, 0, ["L"], {"L": "#ffc0c8"})
        p.pair(f"gill{i}", "gill", (4.5, 6 + dy, 4.5), (4.5 + ln, 7 + dy, 5.5), G, rot=(0, 0, ang), origin=(4.5, 6.5 + dy, 5), paint=frill, grain=0)
    legs(p, 2.5, 2.5, -2, (2, 2), 2, T, paint=lambda s: s.fill("D", C))
    tail = p.cube("tail", "tail", (-1, 2.5, -8), (1, 6.5, -4), T, grain=0)
    tail.fill("RL", S, None, 0, None, 1)
    t2 = p.cube("tail2", "tail2", (-0.5, 2.5, -12), (0.5, 7, -8), T, grain=0)
    t2.fill("RL", S, None, 0, None, 1).fill("U", S)
    return p


# ---------------------------------------------------------------- dolphin

def dolphin():
    p = Pet("dolphin", "Echo the Dolphin", kind="fly", gait="swim", fold=-8, scale=0.58, leg=0, nod=6, accent="#5aa8e6",
            follow=[16, 25, -17], perch=[6.8, 24, -0.4], price=2400,
            description="A little block dolphin that swims through the air beside you in slow arcs, tail beating, and rests on your shoulder between dives.")
    B, C, D = "#5d9fd8", "#eef7ff", "#3f77b8"
    p.bone("body", "pet", (0, 1, 0))
    p.bone("wingR", "body", (2.5, 2.5, 1.5))
    p.bone("wingL", "body", (-2.5, 2.5, 1.5))
    p.bone("tail", "body", (0, 3.5, -4.5))
    p.bone("tail2", "tail", (0, 3.5, -8))
    body = p.cube("body", "body", (-2.5, 1, -4.5), (2.5, 6, 4.5), B)
    body.fill("D", C).fill("RL", C, None, 3, None, None).fill("F", C, None, 3, None, None).fill("B", C, None, 3, None, None)
    body.art("U", 2, 0, ["D", "D"], {"D": ramp(D)})   # the blowhole
    eyes(p, body, (-2.5, 1, -4.5), (2.5, 6, 4.5), 0, 1, B, rows=("K", "K"), bone="body")
    body.sides(1, 1, ["WK", "KK"], {"W": W, "K": K})
    beak = p.cube("beak", "body", (-1.5, 1.5, 4.5), (1.5, 3.5, 7.5), B, grain=0)
    beak.fill("D", C).fill("RL", C, None, 1, None, None).fill("F", C, None, 1, None, None)
    beak.sides(0, 1, ["KK."], {"K": ramp(D)})
    p.cube("fin", "body", (-0.5, 6, -2.5), (0.5, 8, 0.5), ramp(D), grain=0)
    p.cube("fintip", "body", (-0.5, 8, -2.5), (0.5, 9, -1), ramp(D), grain=0)
    p.pair("flipper", "wing", (2.5, 2, 0), (5.5, 3, 3), ramp(D), grain=0)
    t = p.cube("tail", "tail", (-1.5, 2, -8), (1.5, 5, -4.5), B, grain=0)
    t.fill("D", C)
    p.cube("stock", "tail2", (-1, 2.5, -10), (1, 4.5, -8), B, grain=0)
    p.cube("fluke", "tail2", (-3.5, 3, -12), (3.5, 4, -9.5), ramp(D), grain=0)
    return p


# ---------------------------------------------------------------- hamster

def hamster():
    p = Pet("hamster", "Peanut the Hamster", kind="walk", gait="walk", scale=0.6, leg=1, stride=40, steps=6, wag=6, nod=10, accent="#f2a94e",
            follow=[15, 0, -16], perch=[6.7, 24, -0.4], price=1900,
            description="A round block hamster with stuffed cheeks and tiny pink feet. Scurries after you as fast as its legs allow and naps in a ball on your shoulder.")
    O, C, P = "#f0a850", "#fff6e6", "#f7a6b6"
    p.bone("body", "pet", (0, 1, 0))
    p.bone("earR", "body", (2.5, 8, 1))
    p.bone("earL", "body", (-2.5, 8, 1))
    p.bone("tail", "body", (0, 2.5, -3.5))
    body = p.cube("body", "body", (-4, 1, -3.5), (4, 8, 3.5), O)
    body.fill("D", C).fill("F", C, 1, 3, 7, None).fill("RL", C, None, 5, None, None).fill("B", C, None, 5, None, None)
    body.art("U", 3, 2, ["CC", "CC", "CC"], {"C": ramp("#d98a3a")})
    body.art("F", 3, 4, ["PP"], {"P": P}).art("F", 3, 5, ["KK"], {"K": -2}).art("F", 3, 6, ["WW"], {"W": W})
    body.art("F", 0, 4, ["H"], {"H": BLUSH}).art("F", 7, 4, ["H"], {"H": BLUSH})
    eyes(p, body, (-4, 1, -3.5), (4, 8, 3.5), 1, 2, O, bone="body")
    p.bone("cheekR", "body", (4, 3.5, 1.5))
    p.bone("cheekL", "body", (-4, 3.5, 1.5))
    p.pair("cheek", "cheek", (4, 2, 0), (5, 5, 3), C, grain=0)
    p.pair("ear", "ear", (1.5, 8, 0.5), (3.5, 10, 1.5), O, grain=0).art("F", 0, 1, ["PP"], {"P": P})
    legs(p, 1.5, 3, -1, (2, 2), 1, P)
    p.cube("tail", "tail", (-0.5, 2, -4.5), (0.5, 3, -3.5), P, grain=0)
    return p


# ---------------------------------------------------------------- chameleon

def chameleon():
    p = Pet("chameleon", "Kiwi the Chameleon", kind="walk", gait="crawl", scale=0.6, leg=2, stride=22, steps=2, wag=5, nod=8, accent="#7fdc4e",
            follow=[15, 0, -16], perch=[6.6, 24, -0.4], price=1900,
            description="A slow, careful block chameleon with swivel eyes, a tall crest and a curled-up tail. Creeps along after you and clings to your shoulder.")
    G, Y, T, E = "#74d24c", "#e9ef9a", "#2fb5a0", "#ffb03a"
    p.bone("body", "pet", (0, 2, 0))
    p.bone("head", "body", (0, 5, 3))
    p.bone("tail", "body", (0, 5, -4))
    body = p.cube("body", "body", (-2, 2, -4), (2, 7, 3), G)
    body.fill("D", Y).fill("RL", Y, None, 4, None, None)
    for x0 in (1, 4):
        body.fill("RL", T, x0, 0, x0 + 1, 4).fill("U", T, None, 6 - x0, None, 7 - x0)
    head = p.cube("head", "head", (-2.5, 3, 3), (2.5, 8, 8), G)
    head.fill("D", Y).fill("F", Y, None, 4, None, None)
    head.art("F", 1, 3, ["KKK"], {"K": "#3c8f33"}).art("F", 1, 2, ["K.K"], {"K": "#3c8f33"})
    p.cube("crest", "head", (-1, 8, 3), (1, 10, 6), G, grain=0).fill("RL", T, None, 0, None, 1).fill("U", T)

    def eye(s):
        s.art("R", 0, 0, ["EE", "EK"], {"E": E, "K": K}).art("F", 0, 0, ["E"], {"E": E, "K": K})
        s.fill("FBUD", E)
    p.bone("eyeR", "head", (2.5, 6, 6))
    p.bone("eyeL", "head", (-2.5, 6, 6))
    p.pair("eye", "eye", (2.5, 5, 5), (3.5, 7, 7), E, paint=eye, grain=0)
    p.bone("tongue", "head", (0, 4, 6.9))   # hidden in the mouth; the animation stretches it out
    p.bone("tip", "head", (0, 4, 7.4))
    p.cube("tongue", "tongue", (-0.5, 3.6, 6.9), (0.5, 4.4, 7.4), "#f0708a", grain=0)
    p.cube("tonguetip", "tip", (-1, 3.4, 6.9), (1, 4.6, 7.9), "#f0708a", grain=0)
    legs(p, 1.5, 2.5, -2, (2, 2), 2, G, paint=lambda s: s.fill("D", Y))
    p.cube("tail", "tail", (-1, 4, -7), (1, 6, -4), G, grain=0)
    p.cube("tailcurl1", "tail", (-1, 1, -8), (1, 6, -7), G, grain=0)
    p.cube("tailcurl2", "tail", (-1, 1, -7), (1, 2.5, -5.5), G, grain=0)
    p.cube("tailcurl3", "tail", (-1, 2.5, -6.5), (1, 3.5, -5.5), ramp(T), grain=0)
    return p


# ---------------------------------------------------------------- seal

def seal():
    p = Pet("seal", "Mochi the Seal Pup", kind="walk", gait="hop", hop=1.4, hops=3, scale=0.6, leg=1, wag=14, nod=14, accent="#bfe3ff",
            follow=[15, 0, -16], perch=[6.7, 24, -0.4], price=1900,
            description="A fluffy white block seal pup with big dark eyes. Flops along behind you on its flippers and curls up on your shoulder.")
    S, G, N = "#f3f6fb", "#b9c6d8", "#2a2630"
    p.bone("body", "pet", (0, 0, 0))
    p.bone("head", "body", (0, 4, 2.5))
    p.bone("tail", "body", (0, 2, -5))
    body = p.cube("body", "body", (-3, 0, -5), (3, 5, 3), S)
    body.art("U", 2, 2, ["GG", "G."], {"G": ramp(G)}).art("R", 5, 1, ["G"], {"G": ramp(G)})
    head = p.cube("head", "head", (-3.5, 2, 2), (3.5, 8, 8), S)
    head.art("F", 3, 3, ["N"], {"N": N}).art("F", 2, 4, ["D.D"], {"D": -1}).art("F", 1, 4, ["G...G"], {"G": ramp(G)})
    head.art("F", 0, 3, ["H"], {"H": BLUSH}).art("F", 6, 3, ["H"], {"H": BLUSH})
    eyes(p, head, (-3.5, 2, 2), (3.5, 8, 8), 1, 1, S)
    p.bone("legFR", "pet", (3, 1, 1.5))
    p.bone("legFL", "pet", (-3, 1, 1.5))
    p.pair("legF", "legF", (3, 0, 0), (6, 1, 3), ramp(G), grain=0)
    p.pair("fluke", "tail", (0.25, 0, -8), (2.75, 1, -5), ramp(G), rot=(0, -18, 0), origin=(1.5, 0.5, -5), grain=0)
    return p



ALL = [dragon, fox, cat, bunny, frog, turtle, bee, capybara, drone, salamander, dolphin, hamster, chameleon, seal]
