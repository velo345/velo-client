"""The input scripts of the determinism gate (see GameGate.java for the commands)."""
import random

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


SCENARIOS = {f.__name__: f for f in [smoke, world_fuzz, world_places, world_mining, world_liquids, dungeons, bosses, items_shop, snake, blocks, shell, frames]}
