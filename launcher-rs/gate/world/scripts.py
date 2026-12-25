"""The input scripts of the determinism gate (see GameGate.java for the commands)."""
import json
import random
from pathlib import Path

KEYS_WORLD = ["A", "D", "W", "S", "SPACE", "LEFT", "RIGHT"]


def smoke():
    return ["size 960 540", "seed 42", "start", "tick 90", "key D down", "tick 60", "key W down", "tick 4", "key W up", "tick 60",
            "key D up", "mouse pressed 520 330 primary", "tick 60", "mouse released 520 330 primary", "tick 20", "save", "reload", "tick 30"]



W, H = 960, 540


def head(seed, w=W, h=H):
    return [f"size {w} {h}", f"seed {seed}", "start", "tick 45"]


def fuzz(r, steps, w=W, h=H, keys=KEYS_WORLD, mouse=True, ticks=(1, 14)):
    """Random held keys and clicks; keeps the arcade awake."""
    out, held, down = [], set(), None
    for _ in range(steps):
        p = r.random()
        if p < 0.40:
            k = r.choice(keys)
            if k in held:
                out.append(f"key {k} up")
                held.discard(k)
            else:
                out.append(f"key {k} down")
                held.add(k)
        elif mouse and p < 0.70:
            x, y = w / 2 + r.uniform(-170, 170), h / 2 + r.uniform(-120, 150)
            if down:
                if r.random() < 0.5:
                    out.append(f"mouse released {x:.1f} {y:.1f} {down}")
                    down = None
                else:
                    out.append(f"mouse dragged {x:.1f} {y:.1f} {down}")
            else:
                down = r.choice(["primary", "primary", "secondary"])
                out.append(f"mouse pressed {x:.1f} {y:.1f} {down}")
        elif mouse and p < 0.74:
            out.append(f"scroll {r.choice([40, -40])}")
        elif mouse and p < 0.78:
            out.append(f"key DIGIT{r.randint(1, 9)} down")
        elif mouse and p < 0.80:
            out.append("key Q down" + (" ctrl" if r.random() < 0.3 else ""))
        out.append(f"tick {r.randint(*ticks)}")
    for k in held:
        out.append(f"key {k} up")
    if down:
        out.append(f"mouse released 10 10 {down}")
    return out


def stock():
    """A full kit: picks, swords, bows, blocks, potions."""
    ids = [(99, 1), (113, 1), (117, 1), (73, 60), (11, 40), (6, 60), (80, 6), (81, 3), (82, 3), (83, 3), (84, 1), (121, 1), (3, 40), (39, 1), (10, 1)]
    return [f"give {i} {n}" for i, n in ids]


def world_fuzz():
    r = random.Random(1)
    out = []
    for seed in [42, 7, -123456789, 987654321012]:
        out += head(seed) + ["health 30"] + stock() + fuzz(r, 140)
        out += ["save", "reload", "tick 20"]
    return out


def world_places():
    """Caves, the three biomes, a village, an outpost - long enough for spawns, traders and bandits."""
    r = random.Random(2)
    out = head(11) + ["health 30"]
    for scene in ["cave", "ash", "frost", "village", "outpost", "world"]:
        out += [f"tour {scene}", "health 30", "armor 124"] + stock() + ["give 98 1"] + fuzz(r, 50) + ["mobhit 7", "tick 40"] + fuzz(r, 30)
    out += ["cleared 0", "cleared 1", "cleared 2"]
    for scene in ["cave", "world", "ash"]:
        out += [f"tour {scene}", "health 30", "armor 124", "key S down"]
        for _ in range(14):
            out += ["key D down", "skip 40", "key D up", "tick 8", "mobhit 3", "health 30"]
        out += ["key S up"]
    out += ["save"]
    return out


def world_mining():
    """Digging: tunnels, crates, platforms, thorns, trees, falling, water and lava let loose."""
    out = head(3) + ["health 30"] + stock()
    r = random.Random(3)
    for sx in [8, -60, 130, 400, -700]:
        out += [f"tp {sx}.5 30", "health 30", "tick 90"]
        for i in range(46):
            tx, ty = W / 2 + r.choice([-45, -20, 0, 20, 45]), H / 2 + r.choice([20, 52, 84, -10, -40])
            out += [f"select {r.choice([0, 0, 0, 1, 5])}", f"mouse pressed {tx:.0f} {ty:.0f} primary", f"tick {r.randint(10, 45)}",
                    f"mouse released {tx:.0f} {ty:.0f} primary", "health 30"]
            if i % 9 == 4:
                out += [f"select 5", f"mouse pressed {tx + 40:.0f} {ty - 30:.0f} secondary", "tick 6", f"mouse released {tx + 40:.0f} {ty - 30:.0f} secondary"]
    return out


def world_liquids():
    out = head(5) + ["health 30"]
    # pools of water and lava poured over the start area, and a basin that drains
    for x in range(-6, 7):
        out += [f"tile {x} 34 52"]
    for x in range(8, 13):
        out += [f"tile {x} 33 21"]
    out += ["tp 0.5 30", "tick 400", "tile 0 45 0", "tile 0 46 0", "tile 0 47 0", "tile 1 47 0", "tick 300", "health 30", "tp 10.5 40", "tick 120",
            "key W down", "tick 60", "key W up", "tick 200", "save", "reload", "tick 60"]
    return out


def dungeons():
    r = random.Random(4)
    out = head(12345)
    for seed in [12345, 1, 2, 3, 4, 77]:
        out += [f"seed {seed}", "start"]
        for i in range(3):
            out += [f"tour riddle{i}", "health 30", "armor 124"] + stock() + ["tick 30"] + fuzz(r, 40)
            out += ["puzzle 0 -1.5", "tick 20", "mouse pressed 520 285 primary", "tick 40", "mouse released 520 285 primary", "mouse pressed 520 285 secondary",
                    "tick 20", "mouse released 520 285 secondary", "puzzle 1 0.5", "tick 20", "mouse pressed 480 290 primary", "tick 30", "mouse released 480 290 primary",
                    "health 30", "solve", "tick 60"]
        for scene in ["dungeon", "foundry", "spire"]:
            out += [f"tour {scene}", "health 30", "armor 124"] + stock() + fuzz(r, 60)
            for _ in range(8):
                out += ["key D down", "key SPACE down", "skip 25", "key SPACE up", "tick 6", "key D up", "health 30"]
        out += ["save", "reload", "tick 30"]
    return out


def bosses():
    r = random.Random(5)
    out = head(12345)
    for seed in [12345, 99, -5]:
        out += [f"seed {seed}", "start"]
        for scene in ["boss", "boss1", "boss2"]:
            out += [f"tour {scene}", "health 30", "armor 124"] + stock()
            for i in range(50):
                out += ["health 30", "arena " + str(r.choice([-4, -1.5, 2, 6, 10])), f"tick {r.randint(5, 40)}"]
                if i % 4 == 0:
                    out += ["select 2", "mouse pressed 520 240 primary", "tick 30", "mouse released 520 240 primary"]
                if i % 5 == 0:
                    out += ["select 1", "mouse pressed 530 280 primary", "tick 25", "mouse released 530 280 primary"]
                if i % 7 == 6:
                    out += ["bosshit 9 3", "tick 10"]
            out += fuzz(r, 30) + ["health 30", "bosshit 60 3", "tick 60", "bosshit 90 8", "tick 200", "save"]
    return out


def items_shop():
    r = random.Random(6)
    out = head(21) + ["health 30"]
    out += ["tour village", "health 30"] + stock()
    out += ["give 4 40", "give 64 40", "give 65 40", "give 66 40", "give 67 30", "give 68 30", "give 69 20", "give 70 20", "give 71 20", "give 72 9",
            "give 74 2", "give 75 2", "give 76 2", "tick 10", "inv", "tick 10"]
    for i in range(31):
        out += [f"recipe {i}", "tick 3"]
    out += ["tile 2 40 39", "tile -2 40 10"]
    for i in range(60):
        out += [f"slot {r.randrange(36)} {r.randrange(2)}", "tick 2"]
    out += ["inv", "tick 10", "traderoom"] + [f"buy {i}" for i in range(6)] + ["tick 10"]
    # potions, armor, heart crystals
    for sel in range(9):
        out += [f"select {sel}", "mouse pressed 700 200 secondary", "tick 16", "mouse released 700 200 secondary"]
    out += ["tour trade", "tick 20", "key ESCAPE down", "tick 5", "tour inventory", "tick 10", "key ESCAPE down", "tick 30"]
    return out


def snake():
    r = random.Random(7)
    out = head(1) + ["switch snake", "tick 80"]
    keys = ["UP", "DOWN", "LEFT", "RIGHT", "W", "A", "S", "D", "SPACE", "ENTER"]
    for game in range(14):
        out += ["start", "key SPACE down", "tick 40", "key RIGHT down"]
        for _ in range(r.randint(10, 80)):
            out += [f"key {r.choice(keys[:8])} down", f"tick {r.randint(2, 14)}"]
            if r.random() < 0.1:
                out += [f"key {r.choice(keys)} up"]
        out += ["tick 60"]
    out += ["tour snake", "tick 30", "save", "reload", "tick 10", "size 960 700", "switch world", "tick 70", "switch snake", "tick 70", "key SPACE down",
            "tick 20", "key D down", "tick 200"]
    return out


def blocks():
    r = random.Random(8)
    out = head(1) + ["switch blocks", "tick 80", "key SPACE down"]
    keys = ["LEFT", "RIGHT", "UP", "DOWN", "A", "D", "W", "S", "X", "SPACE"]
    held = set()
    for i in range(1500):
        k = r.choice(keys if i % 5 == 0 else keys[:9])
        if k in held:
            out.append(f"key {k} up")
            held.discard(k)
        else:
            out.append(f"key {k} down")
            if k != "SPACE":
                held.add(k)
        out.append(f"tick {r.randint(1, 9)}")
        if i % 90 == 89:
            out += ["start", "key SPACE up", "tick 40", "key SPACE down", "tick 5"]
    out += ["tour blocks", "start", "key SPACE down", "tick 120", "save", "reload", "tick 10"]
    # clear whole boards so the head piece and its blast show up
    out += ["tour blocks"]
    for i in range(500):
        out += [f"key {r.choice(['LEFT', 'RIGHT', 'UP'])} down", "tick 1", f"key {r.choice(['LEFT', 'RIGHT'])} up", "tick 2", "key SPACE down", "tick 22"]
    return out


def test_skin(w, h, seed):
    """A made-up skin with a different colour per texel block (and see-through holes in the outer layers), so every
    face, mirror and overlay of the rig shows up in a picture."""
    import struct
    import zlib
    r = random.Random(seed)
    blocks = [[(r.randint(20, 255), r.randint(20, 255), r.randint(20, 255)) for _ in range(w // 2)] for _ in range(h // 2)]
    rows = b""
    for y in range(h):
        rows += b"\0"
        for x in range(w):
            c = blocks[y // 2][x // 2]
            outer = x >= 32 and y < 16 or 16 <= y % 32 and y >= 32 or y >= 48 and (x < 16 or x >= 48)
            alpha = 0 if outer and (x // 2 + y // 2) % 3 == 0 else 255
            rows += bytes(((c[0] + x * 3) % 256, c[1], (c[2] + y * 5) % 256, alpha))

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")
    path = Path.home() / f".cache/velo-rs-gate/world/skin-{w}x{h}-{seed}.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)
    return path


def skins():
    """The player drawn with a modern, a slim and a legacy 64x32 skin: side on, facing you, with armour and items."""
    out = ["size 960 540", "seed 42", "start", "tick 45", "health 30"] + stock()
    for name, (w, h, seed), slim in [("classic", (64, 64, 1), "false"), ("slim", (64, 64, 2), "true"), ("legacy", (64, 32, 3), "false"), ("none", (0, 0, 0), "false")]:
        out += [f"skin {test_skin(w, h, seed) if w else '-'} {slim}", "tour world", "health 30", "armor 0", "tick 20", f"frame {name}_run", "key D up",
                "tick 20", f"frame {name}_stand", "key A down", "tick 7", f"frame {name}_left", "key A up", "armor 124", "select 1", "mouse pressed 560 270 primary",
                "tick 6", f"frame {name}_swing", "mouse released 560 270 primary", "select 2", "mouse pressed 620 230 primary", "tick 20", f"frame {name}_bow",
                "mouse released 620 230 primary", "rest", "tick 100", f"frame {name}_rest", "start", "tick 60"]
    return out


def menus():
    """The controls over the game: HUD buttons, pause menu (card and fullscreen, each game), inventory with crafting, trade."""
    out = head(42) + ["health 30"]
    shot = lambda name: ["tick 30", f"shot {name}"]
    out += ["tour world"] + shot("hud")
    out += ["tour menu"] + shot("menu") + ["menu", "tick 5"]
    out += stock() + ["give 4 40", "give 64 12", "tour inventory"] + shot("inventory_craft") + ["inv", "tick 5"]
    out += ["tour inventory", "recipe 0", "recipe 1", "slot 0 0"] + shot("inventory_held") + ["slot 12 0", "inv", "tick 5"]
    out += ["tour trade"] + shot("trade") + ["key ESCAPE down", "tick 5"]
    out += ["traderoom"] + shot("trade2") + ["key ESCAPE down", "tick 5"]
    out += ["switch snake", "tick 90", "menu"] + shot("menu_snake") + ["menu", "switch blocks", "tick 90", "menu"] + shot("menu_blocks") + ["menu"]
    out += ["switch world", "tick 90", "size 1920 1080", "tick 5", "tour fullscreen", "menu"] + shot("menu_full") + ["menu", "tour inventory"] + shot("inventory_full")
    out += ["inv", "size 560 300", "tick 5", "tour menu"] + shot("menu_small") + ["menu", "tour inventory"] + shot("inventory_small")
    out += ["inv", "tour trade"] + shot("trade_small")
    return out


def clicks():
    """Real pointer events on the controls, at 960x540: pause menu (tiles, buttons, sliders), inventory (slots, splitting,
    dropping, recipes, scrolling) and the trader. JavaFX picks the nodes on its side."""
    def move(x, y):
        return [f"pointer moved {x} {y} none", "tick 2"]

    def click(x, y, button="primary"):
        return move(x, y) + [f"pointer pressed {x} {y} {button}", "tick 2", f"pointer released {x} {y} {button}", "tick 20"]

    def drag(x0, y0, x1, y1):
        out = move(x0, y0) + [f"pointer pressed {x0} {y0} primary", "tick 2"]
        for i in range(1, 7):
            out += [f"pointer dragged {x0 + (x1 - x0) * i / 6:.1f} {y0 + (y1 - y0) * i / 6:.1f} primary", "tick 2"]
        return out + [f"pointer released {x1} {y1} primary", "tick 10"]

    r = random.Random(12)
    out = head(42) + ["health 30", "tour world", "tick 30", "shot start"]
    # HUD pause button, then resume
    out += click(931, 29) + ["shot menu_open"] + click(389, 314) + ["shot resumed"]
    # volume sliders: click and drag
    out += ["menu", "tick 20"] + click(300, 402) + click(405, 402) + drag(320, 402, 380, 402) + click(600, 402) + drag(590, 402, 700, 402) + ["shot volumes"]
    # reset world asks twice
    # (the new world's seed is the clock: pin it again before the first tick that shows it)
    out += click(296, 359) + ["shot reset_asks"] + click(296, 359)[:-1] + ["seed 99", "tick 40", "shot reset_done"]
    # fullscreen button, settings, back to the launcher
    out += ["start", "menu", "tick 20"] + click(663, 314) + click(480, 359) + ["start", "menu", "tick 20"] + click(663, 359) + ["tick 90", "start", "tick 90"]
    # game tiles
    out += ["menu", "tick 20"] + click(479, 218) + ["tick 90", "shot snake_menu_pick", "menu", "tick 20"] + click(639, 218) + ["tick 90", "menu", "tick 20"] + click(320, 218)
    out += ["tick 90"]
    # inventory: pick up, put down, split with the right button, drop outside
    out += stock() + ["give 4 40", "give 64 12", "key E down", "tick 20", "shot inv_open"]
    slots = [(136 + i * 49, 150 + j * 49) for j in range(4) for i in range(9)]
    out += click(*slots[3]) + click(*slots[20]) + click(*slots[20], "secondary") + click(*slots[21]) + click(*slots[4], "secondary") + click(*slots[5], "secondary")
    out += ["shot inv_split"]
    for _ in range(60):
        out += click(*r.choice(slots[:22]), r.choice(["primary", "primary", "secondary"]))
    out += click(30, 500) + click(30, 500, "secondary") + ["shot inv_dropped"]
    # recipes and their scroll bar
    for y in [180, 233, 288, 342, 396]:
        out += click(706, y) + click(706, y)
    out += ["shot inv_crafted"] + drag(840, 175, 840, 300) + ["shot inv_scrolled"] + click(840, 390) + click(706, 233) + click(706, 342) + click(840, 165)
    out += ["scroll -40", "tick 5", "shot inv_end", "key ESCAPE down", "tick 20"]
    # click outside with something in hand drops it, with an empty hand closes
    out += ["key E down", "tick 20"] + click(*slots[0]) + click(480, 500) + ["shot inv_scrim_drop"] + click(480, 500) + ["shot inv_scrim_closed"]
    # trader: buy and leave
    out += ["tour trade", "give 4 30", "give 64 30", "give 3 30", "tick 20", "shot trade_open"]
    for y in [120, 175, 285, 340, 395, 285, 120]:
        out += click(640, y)
    out += ["shot trade_bought"] + click(480, 450) + ["shot trade_left", "tick 30"]
    # the trader's scrim closes the window too, and so does the pause menu's
    out += ["tour trade", "tick 20"] + click(60, 300) + ["shot trade_scrim"] + ["menu", "tick 20"] + click(60, 300) + ["shot menu_scrim", "tick 20", "save"]
    return out


def shell():
    """Opening, resting after six idle seconds, switching, menus, gates, dying, big window."""
    out = head(42) + ["tick 500", "start", "tick 60", "menu", "tick 40", "menu", "tick 10", "key ESCAPE down", "tick 10", "key ESCAPE down", "key F down",
                      "tick 10", "key E down", "tick 20", "key E down", "suspend", "tick 10", "start", "tick 120", "rest", "tick 20", "start", "tick 150"]
    out += ["switch blocks", "tick 90", "switch snake", "tick 90", "switch world", "tick 90"]
    for i in range(3):
        out += [f"gate {i}", "tick 30", "mouse pressed 415 300 secondary", "tick 4", "mouse released 415 300 secondary", "tick 90", "key D down", "tick 30",
                "key D up", "tick 10"]
    out += ["size 1920 1080", "tick 40", "key D down", "tick 120", "key D up", "tile 3 40 20", "tp 2.5 20", "tick 200", "tp 0.5 -40", "tick 300", "save", "reload",
            "tick 60"]
    # die and respawn
    out += ["health 6"]
    for x in range(-3, 4):
        out += [f"tile {x} 43 20"]
    out += ["tp 0.5 40", "tick 600"]
    return out


def frames():
    """Pictures for the pixel comparison: every scene of the tour, a few in motion, menus, Snake and Blockfall.
    Each `frame <name>` writes <name>.java.argb / <name>.rust.argb next to the state dump (pixdiff.py compares them)."""
    r = random.Random(9)
    out = head(42) + ["health 30", "frame start"]
    scenes = ["world", "cave", "ash", "frost", "village", "outpost", "dungeon", "foundry", "spire", "riddle0", "riddle1", "riddle2", "boss", "boss1", "boss2",
              "trade", "inventory", "menu", "snake", "blocks", "transition", "switch", "fullscreen", "rest"]
    for scene in scenes:
        out += [f"tour {scene}", "tick 30", f"frame {scene}_a", "tick 25", f"frame {scene}_b"]
    # in motion: running, jumping, mining, fighting
    out += ["tour world", "health 30", "armor 124"] + stock() + ["key D down", "tick 60", "key W down", "tick 5", "frame run_jump", "tick 30", "key W up", "key D up",
            "select 0", "mouse pressed 560 300 primary", "tick 12", "frame mine", "tick 20", "mouse released 560 300 primary"]
    for sel in [1, 2, 3]:
        out += [f"select {sel}", "mouse pressed 600 260 primary", "tick 10", f"frame use{sel}", "mouse released 600 260 primary", "tick 20"]
    for scene in ["cave", "ash", "frost", "boss", "boss1", "boss2"]:
        out += [f"tour {scene}", "health 30", "armor 124", "key A down", "skip 60", "key A up", "key D down", "tick 40", "frame fight_" + scene + "_a", "tick 90",
                "frame fight_" + scene + "_b", "key D up", "select 1", "mouse pressed 560 280 primary", "tick 30", "frame fight_" + scene + "_c", "mouse released 560 280 primary"]
    for size in [(1920, 1080), (640, 400), (1240, 700)]:
        out += [f"size {size[0]} {size[1]}", "tour world", "tick 60", f"frame size{size[0]}"]
    out += ["size 960 540"]
    # snake and blocks in play
    out += ["tour snake", "key SPACE down", "tick 30", "key RIGHT down", "tick 30", "frame snake_play", "key DOWN down", "tick 40", "frame snake_play2"]
    out += ["tour blocks", "key SPACE down", "tick 40", "frame blocks_play"]
    for i in range(30):
        out += [f"key {r.choice(['LEFT', 'RIGHT', 'UP'])} down", "tick 2", "key SPACE down", "tick 20"]
    out += ["frame blocks_play2"]
    return out


ME, GUEST, THIRD = "11111111-1111-4111-8111-111111111111", "22222222222242228222222222222222", "33333333-3333-4333-8333-333333333333"


def me_msg(r, x, y, level="world", held=113, name=None, dead=0, swing=None):
    return json.dumps({"t": "me", "l": level, "x": round(x, 3), "y": round(y, 3), "f": r.choice([1, -1]), "w": round(r.uniform(0, 9), 3),
                       "s": round(r.uniform(0, 1), 3) if swing is None else swing, "h": held, "a": r.choice([0, 121, 122]), "d": dead,
                       "fr": round(r.uniform(0, 1), 3), **({"name": name} if name else {})}, separators=(",", ":"))


def coop_host():
    """This launcher hosts: friends join, walk around, dig, build, shoot, fight a boss with us and leave."""
    r = random.Random(10)
    members = f"{ME},{GUEST},{THIRD}"
    out = ["size 960 540", "seed 42", f"social {ME} {ME} Hosty {members}", "start", "coop host", "tick 45", "health 30"] + stock()
    out += [f"peer {GUEST} Guesty", "tick 3", f"recv {GUEST} {{\"t\":\"hello\"}}", "tick 3", "frame joined"]
    x, y = 1.5, 40.0

    def friends(n, level="world", dx=3.0, third=False):
        lines = []
        nonlocal x, y
        for i in range(n):
            x += r.uniform(-0.8, 0.8)
            y = 40.0 + r.uniform(-3, 2)
            lines.append(f"recv {GUEST} {me_msg(r, x + dx, y, level)}")
            if third:
                lines.append(f"recv {THIRD} {me_msg(r, x - dx, y, level, held=117)}")
            lines.append(f"tick {r.randint(1, 8)}")
        return lines

    out += friends(25) + ["frame friend"]
    for i in range(40):
        p = r.random()
        bx, by = r.randint(-8, 8), r.randint(36, 46)
        if p < 0.25:
            out.append(f"recv {GUEST} {{\"t\":\"set\",\"l\":\"world\",\"x\":{bx},\"y\":{by},\"id\":{r.choice([0, 3, 6, 11, 21, 52])}}}")
        elif p < 0.40:
            out.append(f"recv {GUEST} {{\"t\":\"hit\",\"l\":\"world\",\"id\":{r.randint(1, 12)},\"dmg\":{r.randint(1, 9)},\"dir\":{r.choice([1.0, -1.0, 0.0])}}}")
        elif p < 0.52:
            out.append(f"recv {GUEST} {{\"t\":\"shoot\",\"l\":\"world\",\"p\":[{x + 3:.3f},{y - 1:.3f},{r.uniform(-18, 18):.3f},{r.uniform(-9, 3):.3f},6]}}")
        elif p < 0.62:
            out.append(f"recv {GUEST} {{\"t\":\"drop\",\"pid\":{r.randint(1, 10 ** 12)},\"l\":\"world\",\"id\":{r.choice([3, 6, 73, 250])},\"n\":{r.randint(1, 9)},\"x\":{r.uniform(-5, 5):.3f},\"y\":39.0,\"vx\":1.5,\"vy\":-4.0}}")
        elif p < 0.68:
            out.append(f"recv {GUEST} {{\"t\":\"pvp\",\"to\":\"{r.choice([ME, THIRD])}\",\"dmg\":3,\"x\":{x + 3:.3f}}}")
        elif p < 0.74:
            out.append(f"ff {r.randint(0, 1)}")
        elif p < 0.82:
            out += ["key Q down", "tick 3"]
        elif p < 0.90:
            out += ["select 0", "mouse pressed 520 330 primary", "tick 30", "mouse released 520 330 primary", "select 5", "mouse pressed 560 240 secondary",
                    "tick 5", "mouse released 560 240 secondary"]
        else:
            out += ["recv " + GUEST + " {\"t\":\"unknown\"}", f"recv {GUEST} {{\"t\":\"set\"}}", f"recv {GUEST} {{\"x\":1}}"]
        out += friends(2) + ["health 30"]
    out += [f"peer {THIRD} Third", "tick 3"] + friends(20, third=True)
    # walking while the others watch, then a fight in a dungeon with both of them there
    out += ["key D down"] + friends(15, third=True) + ["key D up"]
    for scene in ["dungeon", "boss"]:
        out += [f"tour {scene}", "health 30", "armor 124"] + stock() + ["tick 5"]
        out += friends(10, "dungeon0", third=True)
        for i in range(25):
            out += ["health 30", "arena " + str(r.choice([-4, -1.5, 2, 6])), f"recv {GUEST} {{\"t\":\"hit\",\"l\":\"dungeon0\",\"id\":{r.randint(1, 60)},\"dmg\":9,\"dir\":1.0}}"]
            out += friends(3, "dungeon0", third=True)
    out += ["bosshit 60 3", "tick 20"] + friends(5, "dungeon0", third=True) + ["bosshit 90 12", "tick 30"] + friends(20, "dungeon0", third=True)
    # a friend deals the killing blows (loot goes to them, boss_dead to everyone); phases make bosses untouchable for a while
    for round_ in range(5):
        out += [f"recv {GUEST} {{\"t\":\"hit\",\"l\":\"dungeon0\",\"id\":{i},\"dmg\":900,\"dir\":{(-1) ** i}.0}}" for i in range(1, 80)]
        out += friends(12, "dungeon0", third=True) + ["health 30"]
    out += ["ff 1", f"recv {GUEST} {{\"t\":\"pvp\",\"to\":\"{THIRD}\",\"dmg\":4,\"x\":1.0}}", f"recv {GUEST} {{\"t\":\"pvp\",\"to\":\"{ME}\",\"dmg\":4,\"x\":1.0}}", "tick 3",
            "select 1", "mouse pressed 520 280 primary", "tick 30", "mouse released 520 280 primary"]
    out += ["save", f"left {THIRD}", "tick 5"] + friends(5)
    # someone leaves the party: the host drops them too
    out += [f"social {ME} {ME} Hosty {ME},{THIRD}", "tick 5", f"social {ME} {ME} Hosty {members}", f"peer {GUEST} Guesty", "tick 3"] + friends(5)
    # the party ends
    out += ["social -", "noconnect", "tick 30", "save"]
    return out


def coop_guest():
    """This launcher joins: it gets exactly what the Java host of coop_host sent to the first guest."""
    host = Path.home() / ".cache/velo-rs-gate/world/run/coop_host/java.txt"
    members = f"{ME},{GUEST}"
    r = random.Random(11)
    out = ["size 960 540", "seed 7", f"social {GUEST} {ME} Guesty {members}", "start", "coop guest", "tick 20"] + stock()
    batch, batches, welcomes = [], [], 0
    with open(host, errors="replace") as f:
        for line in f:
            if line.startswith("A ") and batch:
                batches.append(batch)
                batch = []
            if line.startswith(f"N {GUEST} "):
                batch.append(line.split(" ", 2)[2].rstrip("\n"))
    batches.append(batch)
    # every message in order (a snapshot every few ticks is enough), with this player's own input in between
    n = 0
    for b in batches:
        for message in b:
            kind = json.loads(message).get("t")
            n += 1
            if kind in ("players", "sim") and n % 3:
                continue
            if kind == "welcome":
                welcomes += 1
                if welcomes > 2:
                    continue
            out.append(f"recv host {message}")
        out.append("tick 2")
        if n % 40 == 7:
            k = r.choice(["A", "D", "W", "SPACE"])
            out += [f"key {k} down", "tick 8", f"key {k} up", "health 30"]
        if n % 90 == 11:
            out += ["select 0", "mouse pressed 520 330 primary", "tick 25", "mouse released 520 330 primary", "select 5", "mouse pressed 560 240 secondary", "tick 5",
                    "mouse released 560 240 secondary", "select 2", "mouse pressed 560 240 primary", "tick 20", "mouse released 560 240 primary", "select 1",
                    "mouse pressed 500 280 primary", "tick 12", "mouse released 500 280 primary", "key Q down", "tick 4", "frame guest" + str(len(out))]
    out += ["recv host {\"t\":\"loot\",\"items\":[6,3,113,1]}", "recv host {\"t\":\"say\",\"text\":\"hi there\"}", "recv host {\"t\":\"boss_dead\",\"d\":1}",
            "tick 20", "save", "left host", "tick 10", "noconnect", "tick 60", "save"]
    return out


SCENARIOS = {f.__name__: f for f in [smoke, world_fuzz, world_places, world_mining, world_liquids, dungeons, bosses, items_shop, snake, blocks, shell, frames, skins, menus, clicks, coop_host, coop_guest]}
