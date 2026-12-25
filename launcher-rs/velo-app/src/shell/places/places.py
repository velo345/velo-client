"""The built-in places, one function each. See make_places.py for the coordinates."""

import math

from make_places import FILL, NO_CLOUDS, STARS, SUBMERGED, Place


def nether():
    p = Place("Crimson Forest", 7, dimension=1)
    rng = p.rng
    rock = [("netherrack", 30), ("nether_wart_block", 0.2), ("blackstone", 1), ("magma_block", 0.25)]
    nylium = "crimson_nylium"

    def shore(r):
        return 9 + p.noise(r, 0, 5) * 8 - (2 if r > 9 else 0)

    for r, f in p.columns():
        n = p.noise(r, f, 7)
        near = abs(r) < 7 and -9 < f < 8
        h = -1 if near else -1 + int((n - 0.45) * 5)
        lake = shore(r) < f < 58 and -34 < r < 36 and not (p.noise(r, f, 8, 5) > 0.72 and f > 17)
        if lake:
            p.column(r, f, -14, -3, rock)
            p.column(r, f, -2, -1, "lava")
            continue
        if f >= 58:
            h = -1 + int((f - 58) * 0.5 + n * 4)
        side = max(0, abs(r) - 15)
        h += int(side * (0.35 + 0.5 * p.noise(r, f, 9, 2)))
        p.column(r, f, -14, h - 1, rock)
        warped = p.noise(r, f, 9, 3) > 0.62 and r > 5
        if h > 9:
            p.set(r, h, f, p.pick(rock))
        else:
            p.set(r, h, f, "warped_nylium" if warped else p.pick([(nylium, 22), ("netherrack", 1.2), ("crimson_nylium", 1)]))
        # undergrowth
        roll = rng.random()
        inner = abs(r) < 4 and -8 < f < 4
        if h <= 9 and not inner:
            if roll < 0.10:
                p.set(r, h + 1, f, "warped_roots" if warped else "crimson_roots")
            elif roll < 0.13:
                p.set(r, h + 1, f, "warped_fungus" if warped else "crimson_fungus")
            elif roll < 0.15 and warped:
                p.set(r, h + 1, f, "nether_sprouts")

    # the roof, with hanging rock, glowstone and vines
    for r, f in p.columns():
        roof = 17 + int(p.noise(r, f, 11, 9) * 11) - int(max(0, abs(r) - 18) * 0.4)
        if f < 16:
            roof = max(roof, 22)
        p.column(r, f, roof, roof + 3, rock)
        if p.noise(r, f, 4, 11) > 0.83 and rng.random() < 0.5:
            p.column(r, f, roof - int(rng.random() * 5), roof - 1, rock)
    for _ in range(46):
        r, f = rng.randint(-26, 28), rng.randint(8, 60)
        u = next((u for u in range(4, 40) if p.get(r, u, f) != "air"), None)
        if u:
            p.blob(r, u - 1, f, 1.6, 1.8, 1.6, "glowstone", 0.5)

    def fungus(r, f, height, wart, stem, wide, vines=True, ground=None):
        g = p.top(r, f, 10) if ground is None else ground
        g = -1 if g is None else g
        for u in range(g + 1, g + height + 1):
            p.set(r, u, f, stem + "[axis=y]")
        cap = g + height
        for dr in range(-wide, wide + 1):
            for df in range(-wide, wide + 1):
                d = math.hypot(dr, df)
                if d > wide + 0.35:
                    continue
                u = cap + 1 - (1 if d > wide * 0.62 else 0)
                p.set(r + dr, u, f + df, p.pick([(wart, 12), ("shroomlight", 1.1)]))
                if d > wide * 0.62:
                    for k in range(1, 1 + rng.randint(0, 2)):
                        p.set(r + dr, u - k, f + df, wart)
                elif vines and rng.random() < 0.22 and (dr or df):
                    length = rng.randint(2, 5)
                    for k in range(1, length):
                        p.put(r + dr, u - k, f + df, "weeping_vines_plant")
                    p.put(r + dr, u - length, f + df, "weeping_vines[age=25]")
        p.blob(r, cap + 2, f, wide * 0.55, 1, wide * 0.55, wart, 0.3)

    # framing: a big crimson one left, a warped one right
    fungus(-9, 6, 8, "nether_wart_block", "crimson_stem", 4, ground=-1)
    for u in range(0, 8):
        p.set(-8, u, 6, "crimson_stem[axis=y]") if u < 3 else None
    fungus(10, 9, 6, "warped_wart_block", "warped_stem", 3, vines=False, ground=-1)
    fungus(-15, 1, 11, "nether_wart_block", "crimson_stem", 4)
    fungus(15, 0, 9, "warped_wart_block", "warped_stem", 3, vines=False)
    fungus(-19, 11, 9, "nether_wart_block", "crimson_stem", 4)
    fungus(-9, -13, 8, "nether_wart_block", "crimson_stem", 3)
    fungus(9, -12, 7, "warped_wart_block", "warped_stem", 3, vines=False)
    for r, f in ((-7, 9), (7, 11), (-3, 10), (12, 4), (-12, 8)):
        p.set(r, -1, f, "shroomlight")
    for r, f in ((-5, 4), (6, 6)):
        for u in (0, 1):
            p.set(r, u, f, "polished_blackstone_wall[up=true,north=none,south=none,east=none,west=none,waterlogged=false]")
        p.set(r, 2, f, "lantern[hanging=false,waterlogged=false]")
        p.set(r, -1, f, "gilded_blackstone")
    # a worn path under the figures
    for r, f in p.columns():
        if -12 < f < 9 and abs(r - 0.25 * f) + p.noise(r, f, 2, 4) * 3 < 4.3 and rng.random() < 0.85:
            p.set(r, -1, f, p.pick([("blackstone", 2), ("polished_blackstone_bricks", 3), ("cracked_polished_blackstone_bricks", 3), ("gilded_blackstone", 0.5), ("netherrack", 2)]))
    for _ in range(70):
        r, f = rng.randint(-9, 9), rng.randint(-5, 9)
        if abs(r) > 2 and p.get(r, -1, f) == "crimson_nylium":
            p.put(r, 0, f, p.pick([("crimson_roots", 6), ("crimson_fungus", 1)]))

    # the bastion across the lava
    brick = [("polished_blackstone_bricks", 10), ("cracked_polished_blackstone_bricks", 3), ("blackstone", 2), ("gilded_blackstone", 0.5)]

    def tower(r, f, half, height):
        for u in range(-6, height):
            for dr in range(-half, half + 1):
                for df in range(-half, half + 1):
                    if max(abs(dr), abs(df)) == half:
                        p.set(r + dr, u, f + df, p.pick(brick))
        p.box(r - half, r + half, height - 1, height - 1, f - half, f + half, brick)
        for dr in range(-half - 1, half + 2):
            for df in range(-half - 1, half + 2):
                if max(abs(dr), abs(df)) == half + 1:
                    p.set(r + dr, height, f + df, "polished_blackstone_bricks")
                    if (dr + df) % 2 == 0:
                        p.set(r + dr, height + 1, f + df, p.pick(brick))
        for u in range(3, height - 2, 5):
            for dr in (-half + 2, half - 2):
                p.box(r + dr, r + dr, u, u + 1, f - half, f - half, "shroomlight")
        p.set(r, height, f, "gold_block")
        for dr in range(-half, half + 1):
            p.set(r + dr, height - 4, f - half, "gilded_blackstone")
            p.set(r + dr, 1, f - half - 1, "polished_blackstone_bricks")
            if dr % 2 == 0:
                p.set(r + dr, 2, f - half - 1, "lantern[hanging=false,waterlogged=false]")

    tower(8, 37, 3, 12)
    tower(23, 40, 4, 17)
    p.box(11, 19, -6, 7, 39, 41, brick)
    p.box(13, 17, 0, 4, 39, 41, "air")
    p.box(14, 16, 5, 5, 39, 41, "air")
    p.box(13, 17, -1, -1, 36, 42, brick)
    p.box(13, 17, 0, 4, 42, 42, [("shroomlight", 2), ("gold_block", 3)])
    for r in range(11, 20, 2):
        p.set(r, 8, 39, "polished_blackstone_bricks")
    for r in (12, 18):
        p.box(r, r, 4, 6, 38, 38, "polished_blackstone_wall[up=true,north=none,south=none,east=none,west=none,waterlogged=false]")
        p.set(r, 3, 38, "glowstone")

    # a fortress bridge far behind
    for r in range(-40, 34):
        p.box(r, r, 6, 7, 52, 55, "nether_bricks")
        for f in (52, 55):
            p.set(r, 8, f, "nether_brick_fence[north=false,south=false,east=true,west=true,waterlogged=false]")
        if r % 12 < 3:
            p.box(r, r, -8, 5, 52, 55, "nether_bricks")
        elif r % 12 in (3, 11):
            p.box(r, r, 4, 5, 52, 55, "nether_bricks")

    # lava falling from the roof
    for r, f in ((-13, 34), (-22, 46), (3, 56)):
        for u in range(-4, 34):
            p.set(r, u, f, "lava")
            p.set(r + 1, u, f, "lava") if r == -13 else None

    p.sky_fill = 0
    p.look = dict(
        flags=NO_CLOUDS | FILL, sun=(-0.55, 0.65, -0.5), sun_colour=0xFF9C78, sun_power=2.8,
        sky_top=0x2A0806, sky_low=0x5C1A10, sky_below=0x5C1A10,
        ambient=0xE8A890, ambient_power=4.2, ground=0xB08070,
        fog=0x5C1A10, fog_near=30.0, fog_far=115.0,
        glow=0xFFB070, glow_power=1.7, shaft=0, shaft_power=0.0,
    )
    return p


def end():
    p = Place("The End", 11, dimension=2)
    rng = p.rng
    stone = [("end_stone", 1)]
    purpur = [("purpur_block", 1)]

    # the island under the figures, ragged at its rim
    def island(cr, cf, rr, rf, top, depth, rough=1.0):
        for r, f in p.columns():
            d = math.hypot((r - cr) / rr, (f - cf) / rf) + (p.noise(r, f, 5) - 0.5) * 0.45 * rough
            if d < 1:
                under = int((1 - d) ** 0.7 * depth * (0.6 + 0.8 * p.noise(r, f, 3, 1)))
                p.column(r, f, top - 1 - under, top, stone)

    island(0, -2, 15, 13, -1, 14, 0.8)
    # far islands the city stands on
    island(11, 48, 15, 10, -3, 14)
    island(-30, 50, 13, 12, 2, 10)
    island(36, 26, 10, 9, -6, 9)
    island(-24, 22, 5, 5, 6, 7)
    island(17, 20, 3.5, 3.5, -5, 5)
    island(-6, 58, 8, 6, -8, 8)
    for r, f in p.columns():
        if abs(r) < 7 and -9 < f < 8:
            continue
        if p.get(r, -1, f) != "air" and p.noise(r, f, 6, 2) > 0.66 and abs(r) > 8:
            p.set(r, 0, f, "end_stone")

    def rod(r, u, f, facing="up"):
        p.set(r, u, f, "end_rod[facing=" + facing + "]")

    def tower(r, f, base, height, half):
        for u in range(base, base + height):
            for dr in range(-half, half + 1):
                for df in range(-half, half + 1):
                    edge = max(abs(dr), abs(df)) == half
                    corner = abs(dr) == half and abs(df) == half
                    if corner:
                        p.set(r + dr, u, f + df, "purpur_pillar[axis=y]")
                    elif edge:
                        p.set(r + dr, u, f + df, "purpur_block" if (u - base) % 6 else "end_stone_bricks")
                        if (u - base) % 6 in (3, 4) and (dr == 0 or df == 0):
                            p.set(r + dr, u, f + df, "magenta_stained_glass")
        for u in range(base + 6, base + height, 6):
            for dr in range(-half - 1, half + 2):
                for df in range(-half - 1, half + 2):
                    if max(abs(dr), abs(df)) == half + 1:
                        p.set(r + dr, u, f + df, "end_stone_bricks")

    def roof(r, f, u, half):
        for k in range(half + 2):
            w = half + 1 - k
            p.box(r - w, r + w, u + k, u + k, f - w, f + w, "purpur_block")
        for dr in (-half - 1, half + 1):
            for df in (-half - 1, half + 1):
                rod(r + dr, u + 1, f + df)
        p.set(r, u + half + 2, f, "purpur_pillar[axis=y]")
        rod(r, u + half + 3, f)

    # the city: a tall tower, a smaller one and the bridge between them
    tower(9, 47, -3, 14, 3)
    p.box(4, 14, 11, 11, 42, 52, "end_stone_bricks")
    tower(9, 47, 11, 5, 4)
    roof(9, 47, 16, 4)
    tower(23, 50, -3, 10, 2)
    roof(23, 50, 7, 2)
    for r in range(13, 22):
        p.box(r, r, 4, 4, 47, 49, "purpur_block")
        for f in (47, 49):
            p.set(r, 5, f, "end_stone_brick_wall[up=true,north=none,south=none,east=low,west=low,waterlogged=false]")
    for r in (8, 9, 10):
        p.box(r, r, -2, 1, 44, 44, "air")
    for r in (7, 11):
        rod(r, 0, 43)
        rod(r, 1, 43)

    # an end ship hanging left of the city
    for f in range(34, 53):
        k = (f - 34) / 18
        half = int(1 + 3 * math.sin(math.pi * min(1, k * 0.85 + 0.08)))
        u = 11 + (2 if k > 0.75 or k < 0.08 else 0)
        for dr in range(-half, half + 1):
            p.set(-18 + dr, u - 2, f, "purpur_block") if abs(dr) < half else None
            p.set(-18 + dr, u - 1, f, "end_stone_bricks" if abs(dr) == half else "purpur_block")
        for dr in (-half, half):
            p.set(-18 + dr, u, f, "purpur_block")
            p.set(-18 + dr, u + 1, f, "end_stone_brick_wall[up=true,north=low,south=low,east=none,west=none,waterlogged=false]") if f % 2 else None
        if f % 3 == 0:
            p.set(-18, u - 3, f, "purpur_pillar[axis=z]")
    for u in range(11, 23):
        p.set(-18, u, 43, "purpur_pillar[axis=y]")
    p.box(-22, -14, 21, 21, 43, 43, "purpur_pillar[axis=x]")
    p.box(-21, -15, 16, 20, 43, 43, "black_wool")
    rod(-18, 24, 43)
    for f in (34, 35):
        rod(-18, 14, f)

    # obsidian spikes with a light on top
    def spike(r, f, height, half):
        for u in range(-4, height):
            for dr in range(-half, half + 1):
                for df in range(-half, half + 1):
                    if dr * dr + df * df <= half * half + 1:
                        p.set(r + dr, u, f + df, "crying_obsidian" if rng.random() < 0.04 else "obsidian")
        p.set(r, height, f, "bedrock")
        rod(r, height + 1, f)
        rod(r, height + 2, f)

    spike(-20, 34, 15, 2)
    spike(-12, 56, 22, 2)
    spike(31, 52, 18, 2)

    # chorus plants
    def chorus(r, u, f, height, arms):
        def joint(a, b, c, up, down, **side):
            on = {"up": up, "down": down, "north": False, "south": False, "east": False, "west": False}
            on.update(side)
            p.set(a, b, c, "chorus_plant[" + ",".join(f"{k}={str(v).lower()}" for k, v in sorted(on.items())) + "]")

        for k in range(height):
            joint(r, u + k, f, True, True)
        top = u + height - 1
        p.set(r, top + 1, f, "chorus_flower[age=5]")
        # right is -x, forward +z (yaw 0)
        for dr, df, out, back in ((1, 0, "west", "east"), (-1, 0, "east", "west"), (0, 1, "south", "north"), (0, -1, "north", "south"))[:arms]:
            at = u + rng.randint(1, max(1, height - 2))
            joint(r, at, f, True, True, **{out: True})
            rise = rng.randint(1, 3)
            joint(r + dr, at, f + df, True, False, **{back: True})
            for k in range(1, rise):
                joint(r + dr, at + k, f + df, True, True)
            p.set(r + dr, at + rise, f + df, "chorus_flower[age=5]")

    chorus(-7, 0, 6, 7, 3)
    chorus(-11, 0, 10, 4, 2)
    chorus(13, 0, 8, 5, 3)
    chorus(11, 0, 1, 8, 3)
    chorus(-12, 0, 0, 5, 3)
    chorus(-24, 13, 22, 4, 2)

    # a few purpur ruins and rods around the clear spot
    for r, f, h in ((-6, 6, 1), (7, 8, 2), (-9, -6, 3), (10, -5, 2)):
        for u in range(h):
            p.set(r, u, f, "purpur_pillar[axis=y]")
        rod(r, h, f)
    for r, f in p.columns():
        if -12 < f < 12 and abs(r - 0.2 * f) + p.noise(r, f, 2, 4) * 3 < 4.6 and rng.random() < 0.9 and p.get(r, -1, f) == "end_stone":
            p.set(r, -1, f, "end_stone_bricks")

    p.sky_fill = 0
    p.look = dict(
        flags=STARS | NO_CLOUDS, sun=(-0.6, 0.7, -0.45), sun_colour=0xE8D0FF, sun_power=2.0,
        sky_top=0x05020C, sky_low=0x2A1640, sky_below=0x0A0512,
        ambient=0x9C88C8, ambient_power=2.2, ground=0x584878,
        fog=0x2A1640, fog_near=50.0, fog_far=140.0,
        glow=0xE8C8FF, glow_power=1.2, shaft=0, shaft_power=0.0,
    )
    return p


def reef():
    p = Place("Coral Reef", 23)
    rng = p.rng
    sand = [("sand", 1)]
    kinds = ("tube", "brain", "bubble", "fire", "horn")

    # the seabed: flat where the figures stand, dunes and a trench farther out
    for r, f in p.columns():
        n = p.noise(r, f, 8)
        near = abs(r) < 7 and -9 < f < 8
        h = -1 if near else -1 + int((n - 0.5) * 5)
        side = max(0, abs(r) - 17)
        h += int(side * 0.3 * p.noise(r, f, 6, 2))
        p.column(r, f, -10, h - 3, "stone")
        p.column(r, f, h - 2, h, sand)
        if not near and p.noise(r, f, 3, 3) > 0.7:
            p.set(r, h, f, "gravel")

    def ground(r, f):
        u = p.top(r, f, 3)
        return -1 if u is None else u

    def wet(r, u, f, name, props=""):
        props = (props + "," if props else "") + "waterlogged=true"
        p.put(r, u, f, name + "[" + props + "]")

    # corals growing on rock mounds
    def mound(r, f, rr, height, kind):
        g = ground(r, f)
        p.blob(r, g, f, rr, height, rr, [("stone", 2), (kind + "_coral_block", 3)], 0.5)
        other = kinds[(kinds.index(kind) + 2) % 5]
        p.blob(r + 1, g + height * 0.6, f, rr * 0.6, height * 0.6, rr * 0.6, kind + "_coral_block", 0.6)
        for dr in range(-int(rr) - 2, int(rr) + 3):
            for df in range(-int(rr) - 2, int(rr) + 3):
                u = p.top(r + dr, f + df, 12)
                if u is None or "coral_block" not in p.get(r + dr, u, f + df) or rng.random() > 0.75:
                    continue
                pick = kind if rng.random() < 0.7 else other
                roll = rng.random()
                if roll < 0.45:
                    wet(r + dr, u + 1, f + df, pick + "_coral")
                elif roll < 0.85:
                    wet(r + dr, u + 1, f + df, pick + "_coral_fan")
                else:
                    wet(r + dr, u + 1, f + df, "sea_pickle", "pickles=" + str(rng.randint(2, 4)))

    mound(-7, 7, 2.6, 3, "fire")
    mound(8, 8, 3.0, 4, "bubble")
    mound(-10, 2, 2.2, 5, "tube")
    mound(10, 1, 2.0, 2, "horn")
    mound(-5, 13, 2.0, 1, "horn")
    mound(5, 16, 2.5, 2, "brain")
    mound(-13, 14, 3.0, 4, "brain")
    mound(16, 17, 3.5, 6, "fire")
    mound(-20, 26, 4.0, 7, "bubble")
    mound(22, 28, 3.0, 4, "tube")
    mound(-8, -12, 3.0, 3, "tube")
    mound(9, -12, 3.0, 4, "brain")
    mound(-5, 4, 1.0, 1, "brain")
    mound(6, 4, 1.2, 1, "tube")

    def kelp(r, f, height):
        g = ground(r, f)
        if p.get(r, g + 1, f) != "air":
            return
        for k in range(1, height):
            p.put(r, g + k, f, "kelp_plant")
        p.put(r, g + height, f, "kelp[age=25]")

    for cr, cf, count, high in ((-12, 9, 9, 13), (13, 11, 10, 12), (-19, 17, 14, 15), (20, 6, 10, 11), (-6, 24, 7, 9), (26, 36, 20, 16), (-24, 38, 20, 16), (-16, -6, 10, 10), (16, -8, 10, 10)):
        for _ in range(count):
            kelp(cr + rng.randint(-3, 3), cf + rng.randint(-3, 3), rng.randint(high // 2, high))

    for _ in range(900):
        r, f = rng.randint(-24, 24), rng.randint(-10, 34)
        if abs(r) < 3 and -8 < f < 4:
            continue
        g = ground(r, f)
        if p.get(r, g, f) != "sand":
            continue
        roll = rng.random()
        if roll < 0.55:
            p.put(r, g + 1, f, "seagrass")
        elif roll < 0.62 and p.get(r, g + 2, f) == "air" and abs(r) > 5:
            p.put(r, g + 1, f, "tall_seagrass[half=lower]")
            p.put(r, g + 2, f, "tall_seagrass[half=upper]")
        elif roll < 0.66:
            wet(r, g + 1, f, "sea_pickle", "pickles=" + str(rng.randint(1, 3)))
        elif roll < 0.72:
            wet(r, g + 1, f, rng.choice(kinds) + "_coral_fan")

    # the ocean monument in the blue distance
    wall = [("prismarine_bricks", 6), ("prismarine", 3)]

    def hall(r0, r1, u0, u1, f0, f1):
        p.box(r0, r1, u0, u1, f0, f1, wall)
        p.box(r0, r1, u1, u1, f0, f1, "dark_prismarine")
        p.box(r0 - 1, r1 + 1, u1 + 1, u1 + 1, f0 - 1, f1 + 1, "prismarine_bricks")
        for r in range(r0 + 1, r1, 4):
            p.box(r, r, u0, u1, f0 - 1, f0 - 1, "prismarine_bricks")
            p.set(r, u1 + 2, f0 - 1, "sea_lantern")
        for r in range(r0 + 3, r1 - 1, 4):
            p.box(r, r, u0 + 2, u1 - 2, f0, f0, "dark_prismarine")

    hall(-2, 26, -5, 3, 40, 52)
    hall(4, 20, 4, 9, 43, 52)
    hall(8, 16, 10, 14, 45, 50)
    p.box(9, 15, -2, 4, 38, 40, "air")
    p.box(9, 15, -2, 4, 41, 41, [("sea_lantern", 1), ("dark_prismarine", 3)])
    for r in (8, 16):
        p.box(r, r, -3, 6, 38, 39, "dark_prismarine")
        p.set(r, 7, 38, "sea_lantern")
    for r, f in ((-2, 39), (26, 39), (4, 42), (20, 42), (8, 44), (16, 44)):
        u = p.top(r, f + 1, 20)
        if u is not None:
            p.box(r, r, u + 1, u + 3, f + 1, f + 1, "prismarine_bricks")
            p.set(r, u + 4, f + 1, "sea_lantern")

    # a sunken wreck, broken open and heeled over
    for k in range(17):
        r, f = -23 + k, 29 - k // 3
        half = 1 if k in (0, 16) else 2 if k in (1, 15) else 3
        lift = 1 if k > 13 or k < 2 else 0
        for df in range(-half, half + 1):
            edge = abs(df) == half
            u = -1 + lift + max(0, df)  # heeled
            p.set(r, u - 1, f + df, "spruce_planks")
            if edge and not 7 <= k <= 9:
                p.set(r, u, f + df, "dark_oak_planks")
                p.set(r, u + 1, f + df, "stripped_spruce_log[axis=x]")
    for u in range(-1, 10):
        p.set(-18 + (u > 6), u, 27, "stripped_spruce_log[axis=y]")
    p.box(-20, -14, 7, 7, 27, 27, "spruce_log[axis=x]")
    for u in range(-1, 4):
        p.set(-11, u, 25, "spruce_log[axis=y]")

    # the surface, far overhead
    p.box(-48, 47, 19, 19, -34, 61, "water[level=0]")

    p.tints = [0x3FA878, 0x3FA878, 0xA0A060, 0x2E9AC8]
    p.sky_fill = 13
    p.look = dict(
        flags=SUBMERGED, sun=(-0.35, 0.85, -0.4), sun_colour=0xBFF4FF, sun_power=0.8,
        sky_top=0x6CC8E0, sky_low=0x10627F, sky_below=0x062A44,
        ambient=0x80C8E8, ambient_power=1.45, ground=0x3A7080,
        fog=0x10627F, fog_near=12.0, fog_far=70.0,
        glow=0xD0F8FF, glow_power=1.1, shaft=0x9FE8FF, shaft_power=0.55,
    )
    return p


def trial():
    p = Place("Trial Chamber", 31)
    rng = p.rng
    stone = [("tuff_bricks", 12), ("polished_tuff", 2), ("tuff", 1)]
    copper = "waxed_copper_block"
    cut = "waxed_cut_copper"
    bulb = "waxed_copper_bulb[lit=true,powered=false]"
    W, FAR, BACK, H = 13, 24, -12, 11

    def candle(r, u, f, count, colour=""):
        name = (colour + "_" if colour else "") + "candle"
        p.put(r, u, f, f"{name}[candles={count},lit=true,waterlogged=false]")

    def vault(r, u, f, ominous=False):
        p.set(r, u, f, f"vault[facing=north,ominous={str(ominous).lower()},vault_state=active]")

    # floor: a tuff hall with a copper walk up the middle
    for r, f in p.columns():
        if abs(r) > W + 1 or not BACK - 1 <= f <= FAR + 1:
            continue
        p.column(r, f, -5, -2, stone)
        if abs(r) == 5:
            state = cut
        elif abs(r) < 5:
            state = "waxed_oxidized_cut_copper" if (r % 4 == 0 and f % 4 == 0) else p.pick([("polished_tuff", 9), ("chiseled_tuff", 1 if (r + f) % 2 else 0)])
        elif abs(r) % 4 == 0 or f % 6 == 0:
            state = "polished_tuff"
        else:
            state = p.pick(stone)
        p.set(r, -1, f, state)
        # ceiling with copper beams
        p.column(r, f, H, H + 3, stone)
        if f % 8 == 4:
            p.set(r, H - 1, f, cut)
            if abs(r) in (4, 10):
                p.set(r, H - 1, f, bulb)

    # side walls with pillars and lamps
    for f in range(BACK, FAR + 1):
        for side in (-1, 1):
            r = side * W
            p.column(r, f, -1, H, stone)
            p.column(r + side, f, -1, H, stone)
            p.set(r, 3, f, "chiseled_tuff_bricks")
            p.set(r, 7, f, "waxed_oxidized_cut_copper")
            if f % 8 in (3, 5):
                p.box(r, r, 1, 2, f, f, "waxed_oxidized_copper_grate[waterlogged=false]")
                p.box(r, r, 4, 6, f, f, "waxed_oxidized_copper_grate[waterlogged=false]")
            if f % 8 == 4:
                p.box(r, r, 4, 6, f, f, "air")
                p.set(r + side, 4, f, bulb)
                candle(r, 4, f, 3)
            if f % 8 == 0:
                inner = r - side
                p.column(inner, f, 0, H - 1, "tuff_bricks")
                p.set(inner, 0, f, copper)
                p.set(inner, 1, f, "chiseled_tuff")
                p.set(inner, 5, f, bulb)
                p.set(inner, H - 1, f, "chiseled_tuff_bricks")
                p.set(inner - side, H - 1, f, "tuff_brick_stairs[facing=" + ("west" if side < 0 else "east") + ",half=top,shape=straight,waterlogged=false]")

    # the far wall: an arched doorway into a corridor that leads deeper in
    for f in (FAR, FAR + 1):
        p.box(-W, W, -1, H, f, f, stone)
    END = FAR + 22
    for f in range(FAR, END + 1):
        rib = (f - FAR) % 6 == 0
        p.box(-6, 6, -4, -1, f, f, stone)
        p.box(-6, 6, 9, H, f, f, stone)
        for side in (-1, 1):
            p.box(side * 5, side * 6, 0, 8, f, f, "tuff_bricks")
            p.set(side * 5, 3, f, "waxed_oxidized_cut_copper")
        for x in range(-4, 5):
            p.set(x, -1, f, "waxed_oxidized_cut_copper" if x == 0 else "polished_tuff")
        for x in range(-4, 5):
            top = 8 - max(0, abs(x) - 2)
            p.box(x, x, 0, top - 1, f, f, "air")
            p.box(x, x, top, 8, f, f, cut if rib else "tuff_bricks")
        if rib:
            for side in (-1, 1):
                p.box(side * 4, side * 4, 0, 5, f, f, cut)
                p.set(side * 4, 4, f, bulb)
            p.set(0, 7, f, bulb)
    p.box(-6, 6, -1, H, END + 1, END + 2, [("waxed_oxidized_copper", 3), ("waxed_weathered_copper", 1)])
    for k in range(3):
        p.box(-3 + k, 3 - k, k, k, END - 4 + k * 2, END, "polished_tuff")
    vault(0, 3, END - 1, True)
    for x in (-2, 2):
        p.set(x, 5, END + 1, bulb)
        candle(x, 2, END - 1, 4)
    # the door frame
    for x in range(-5, 6):
        top = 8 - max(0, abs(x) - 2)
        p.set(x, top, FAR - 1, cut)
    for x in (-5, 5):
        p.box(x, x, 0, 4, FAR - 1, FAR - 1, copper)
        p.box(x, x, 1, 1, FAR - 1, FAR - 1, "chiseled_tuff")
        p.set(x, 5, FAR - 1, bulb)
        candle(x, 6, FAR - 1, 3)
    for x in (-9, 9):
        p.box(x - 1, x + 1, 0, 0, FAR - 2, FAR - 1, "tuff_bricks")
        p.set(x, 1, FAR - 2, "decorated_pot[facing=north,cracked=false,waterlogged=false]")
        p.box(x, x, 4, 7, FAR - 1, FAR - 1, "waxed_copper_grate[waterlogged=false]")

    # a vault and a trial spawner on plinths beside the party, and a second pair deeper in
    for r, f, kind, ominous in ((-6, 6, "vault", False), (6, 6, "spawner", False), (-8, 16, "spawner", True), (8, 16, "vault", True)):
        p.box(r - 1, r + 1, 0, 0, f - 1, f + 1, "tuff_brick_slab[type=bottom,waterlogged=false]")
        p.set(r, 0, f, "chiseled_tuff")
        if kind == "vault":
            vault(r, 1, f, ominous)
        else:
            p.set(r, 1, f, f"trial_spawner[ominous={str(ominous).lower()},trial_spawner_state=active]")
        for dr, df, n in ((-1, -1, 3), (1, -1, 2), (1, 1, 4)):
            p.set(r + dr, 0, f + df, "polished_tuff")
            candle(r + dr, 1, f + df, n)

    # chandeliers
    for r, f in ((-6, 13), (6, 13)):
        p.box(r, r, 8, H - 1, f, f, "tuff_brick_wall[up=true,north=none,south=none,east=none,west=none,waterlogged=false]")
        p.box(r - 1, r + 1, 7, 7, f, f, cut)
        p.box(r, r, 7, 7, f - 1, f + 1, cut)
        p.set(r, 6, f, bulb)
        for dr, df in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            candle(r + dr, 8, f + df, 3)

    # copper pillars and candle steps framing the room
    for side in (-1, 1):
        for x, f, h, n in ((8, 3, 1, 4), (8, 2, 0, 2), (7, 2, 0, 3), (8, 9, 0, 4), (7, 11, 0, 2)):
            x *= side
            for u in range(h):
                p.set(x, u, f, "tuff_bricks")
            p.set(x, h, f, "chiseled_tuff" if h else "tuff_brick_slab[type=bottom,waterlogged=false]")
            candle(x, h + 1, f, n, "orange" if (n % 2) else "")
        for u in range(0, H):
            p.set(side * 9, u, 5, copper if u in (0, H - 1) else "waxed_cut_copper" if u % 3 else "chiseled_tuff")
        p.set(side * 9, 3, 4, bulb)
    p.set(-7, 0, -3, "decorated_pot[facing=north,cracked=false,waterlogged=false]")
    p.set(8, 0, -2, "barrel[facing=up,open=false]")

    # the wall behind the camera, for the orbit
    p.box(-W, W, -1, H, BACK - 1, BACK - 1, stone)

    p.sky_fill = 9
    p.look = dict(
        flags=NO_CLOUDS | FILL, sun=(-0.3, 0.8, -0.55), sun_colour=0xFFE0B8, sun_power=1.4,
        sky_top=0x0C0E10, sky_low=0x141A1A, sky_below=0x0C0E10,
        ambient=0xC0D0C8, ambient_power=3.3, ground=0x807060,
        fog=0x1C2826, fog_near=22.0, fog_far=75.0,
        glow=0xFFB060, glow_power=1.6, shaft=0, shaft_power=0.0,
    )
    return p


def snow():
    p = Place("Snowy Cabin", 5)
    rng = p.rng
    rock = [("stone", 8), ("andesite", 2), ("cobblestone", 1)]

    def clearing(r, f):
        return abs(r) < 7 and -9 < f < 8

    def lake(r, f):
        return math.hypot((r + 13) / 9.5, (f - 17) / 11) + (p.noise(r, f, 4, 3) - 0.5) * 0.5 < 1

    def mountain(r, f):
        if -18 <= f < 36:
            return -1
        # peaks ahead, a lower ridge behind you (the Locker looks that way)
        rise = min(1.0, (f - 36) / 18) if f >= 36 else min(0.5, (-18 - f) / 24)
        ridge = p.noise(r, f, 13, 5) * 0.75 + p.noise(r, f, 5, 6) * 0.25
        return int(rise * (2 + ridge ** 1.6 * 25)) - 1

    for r, f in p.columns():
        h = mountain(r, f)
        if h < 0:
            n = p.noise(r, f, 7)
            h = -1 if clearing(r, f) or abs(r) < 17 and f < 24 else -1 + int(max(0, n - 0.5) * 6)
            h += int(max(0, abs(r) - 20) * 0.3 * p.noise(r, f, 8, 2))
        if f < 34 and lake(r, f):
            p.column(r, f, -5, -2, rock)
            p.set(r, -1, f, p.pick([("ice", 10), ("packed_ice", 3 if p.noise(r, f, 3, 4) > 0.55 else 0), ("blue_ice", 2 if p.noise(r, f, 2, 8) > 0.7 else 0)]))
            continue
        p.column(r, f, -5, h - 2, rock)
        steep = h > 5 and p.noise(r, f, 2, 7) > 0.66 and h < 17
        p.column(r, f, h - 1, h, rock if steep else "snow_block")
        if not clearing(r, f) and not steep and h < 6 and p.noise(r, f, 3, 9) > 0.56:
            p.set(r, h + 1, f, "snow[layers=%d]" % (2 if p.noise(r, f, 2, 10) > 0.62 else 1))

    def spruce(r, f, height, wide=3):
        g = p.top(r, f, 30)
        g = -1 if g is None else g
        if p.get(r, g, f) == "snow":
            g -= 1
        for u in range(g + 1, g + height):
            p.set(r, u, f, "spruce_log[axis=y]")
        cap = g + height
        radius = 1
        for i, u in enumerate(range(cap - 1, g + 2, -1)):
            reach = min(wide, radius) if i % 2 else min(wide, radius + 1) - 1
            radius += i % 2
            reach = max(1, reach)
            for dr in range(-reach, reach + 1):
                for df in range(-reach, reach + 1):
                    if abs(dr) + abs(df) <= reach + (reach > 1):
                        p.put(r + dr, u, f + df, "spruce_leaves[distance=1,persistent=true,waterlogged=false]")
                        if p.get(r + dr, u + 1, f + df) == "air" and rng.random() < 0.6:
                            p.set(r + dr, u + 1, f + df, "snow[layers=1]")
        p.set(r, cap, f, "spruce_leaves[distance=1,persistent=true,waterlogged=false]")
        p.set(r, cap + 1, f, "spruce_leaves[distance=1,persistent=true,waterlogged=false]")
        p.set(r, cap + 2, f, "snow[layers=1]")

    # ---- the cabin on the right, gable towards you ----
    r0, r1, f0, f1 = 8, 16, 16, 23
    mid = (r0 + r1) // 2
    p.box(r0, r1, -1, -1, f0, f1, "spruce_planks")
    p.box(r0, r1, 0, 8, f0, f1, "air")
    for u in range(0, 4):
        for r in range(r0, r1 + 1):
            for f in range(f0, f1 + 1):
                if r in (r0, r1) or f in (f0, f1):
                    corner = r in (r0, r1) and f in (f0, f1)
                    p.set(r, u, f, "spruce_log[axis=y]" if corner else "spruce_planks")
    for k in range(0, 5):
        for f in (f0, f1):
            p.box(r0 + k, r1 - k, 4 + k, 4 + k, f, f, "stripped_spruce_log[axis=x]" if k == 0 else "spruce_planks")
    # windows with the fire behind them
    for r in (r0 + 1, r0 + 2, r1 - 2, r1 - 1):
        for u in (1, 2):
            p.set(r, u, f0, "orange_stained_glass")
            p.set(r, u, f0 + 1, "glowstone")
    p.set(mid, 5, f0, "orange_stained_glass")
    p.set(mid, 5, f0 + 1, "glowstone")
    for f in (f0 + 2, f0 + 5):
        for df in (0, 1):
            p.set(r0, 2, f + df, "orange_stained_glass")
            p.set(r0 + 1, 2, f + df, "glowstone")
    p.set(mid, 0, f0, "spruce_door[facing=south,half=lower,hinge=left,open=false,powered=false]")
    p.set(mid, 1, f0, "spruce_door[facing=south,half=upper,hinge=left,open=false,powered=false]")
    # roof
    for k in range(0, 6):
        u = 4 + k
        for f in range(f0 - 1, f1 + 2):
            if k < 5:
                p.set(r0 - 1 + k, u, f, "dark_oak_stairs[facing=west,half=bottom,shape=straight,waterlogged=false]")
                p.set(r1 + 1 - k, u, f, "dark_oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]")
                p.put(r0 - 1 + k, u + 1, f, "snow[layers=2]")
                p.put(r1 + 1 - k, u + 1, f, "snow[layers=2]")
            else:
                p.set(mid, u - 1, f, "dark_oak_planks")
                p.set(mid, u, f, "snow[layers=3]")
    for u in range(5, 12):
        p.set(r1 - 2, u, f1 - 2, "cobblestone")
    for r, f in ((mid - 2, f0 - 1), (mid + 2, f0 - 1)):
        p.set(r, 2, f, "lantern[hanging=true,waterlogged=false]")
        p.set(r, 3, f, "spruce_planks")
    p.set(r1, 0, f0 - 1, "barrel[facing=up,open=false]")
    p.set(r1, 1, f0 - 1, "lantern[hanging=false,waterlogged=false]")

    def lamp(r, f):
        p.set(r, 0, f, "spruce_fence")
        p.set(r, 1, f, "spruce_fence")
        p.set(r, 2, f, "lantern[hanging=false,waterlogged=false]")

    lamp(7, 9)
    lamp(-7, 5)
    lamp(-5, 27)
    # the path to the door
    for f in range(4, f0):
        r = 5 + (f - 4) * (mid - 5) // (f0 - 4)
        for dr in (0, 1):
            p.set(r + dr, -1, f, p.pick([("coarse_dirt", 3), ("gravel", 1)]))
            p.set(r + dr, 0, f, "air")

    # a snow golem by the shore
    p.set(-8, 0, 9, "snow_block")
    p.set(-8, 1, 9, "snow_block")
    p.set(-8, 2, 9, "carved_pumpkin[facing=north]")

    for r, f, h, w in ((-11, 2, 10, 3), (-16, -2, 13, 3), (-14, 8, 8, 2), (13, 4, 9, 3), (20, 10, 13, 3),
                       (21, 24, 11, 3), (16, 30, 9, 3), (-24, 27, 12, 3),
                       (-22, 9, 10, 3), (25, 16, 12, 3)):
        spruce(r, f, h, w)
    for _ in range(150):
        r, f = rng.randint(-40, 40), rng.randint(24, 46)
        if abs(r) < 15 + p.noise(f, 0, 6) * 6 or lake(r, f):
            continue
        spruce(r, f, rng.randint(6, 11), 2)

    for _ in range(90):
        r, f = rng.randint(-34, 34), rng.randint(-30, -11)
        if abs(r) > 6 or f < -20:
            spruce(r, f, rng.randint(6, 11), 2)

    p.tints = [0x80B497, 0x5C8A6A, 0xA0A060, 0x3D57D6]
    p.look = dict(
        flags=STARS | NO_CLOUDS | FILL, sun=(-0.45, 0.6, -0.65), sun_colour=0xC8DCFF, sun_power=0.9,
        sky_top=0x0A1230, sky_low=0x5A63A8, sky_below=0x202848,
        ambient=0x8FA6E0, ambient_power=1.35, ground=0x6070A0,
        fog=0x4A5590, fog_near=30.0, fog_far=100.0,
        glow=0xFFB060, glow_power=1.5, shaft=0, shaft_power=0.0,
    )
    return p


ALL = {"nether": nether, "end": end, "reef": reef, "trial": trial, "snow": snow}
