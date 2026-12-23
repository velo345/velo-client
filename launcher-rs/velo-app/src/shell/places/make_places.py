#!/usr/bin/env python3
"""Writes the built-in places behind Home (`*.scene` next to this file): `python3 make_places.py [name...]`.

Only block states and light: the textures come from the player's own game jar at runtime. Positions are
(right, up, forward) of the first view, measured from where the player stands; up 0 is the air at your feet.
The camera stands about 6 blocks behind and 1.2 up, so the middle is kept clear for you, three friends and a pet.
"""

import gzip
import math
import random
import struct
import sys
from collections import deque
from pathlib import Path

N = 96
SX, SY, SZ = 48, 32, 34
MAGIC = 0x56454C4F
FAR = 208
SUBMERGED, NO_CLOUDS, STARS, FILL = 1, 2, 4, 8

# block light given off
EMIT = {
    "glowstone": 15, "shroomlight": 15, "sea_lantern": 15, "lava": 15, "lantern": 15, "soul_lantern": 10,
    "ochre_froglight": 15, "pearlescent_froglight": 15, "verdant_froglight": 15, "end_rod": 14,
    "soul_fire": 10, "fire": 15, "jack_o_lantern": 15, "crying_obsidian": 10, "magma_block": 3,
    "sea_pickle": 15, "vault": 10, "trial_spawner": 8, "waxed_copper_bulb": 15, "redstone_torch": 7,
}
# light passes through (names, or endings)
CLEAR = ("air", "_leaves", "_fence", "_wall", "_slab", "_stairs", "glass", "_pane", "vines", "vines_plant", "_fungus",
         "_roots", "sprouts", "chorus_plant", "chorus_flower", "end_rod", "lantern", "candle", "_coral", "_fan",
         "seagrass", "kelp", "kelp_plant", "sea_pickle", "iron_bars", "_grate", "fire", "water", "vault",
         "trial_spawner", "pointed_dripstone", "cobweb", "snow")


def short(state):
    return state.split("[")[0].split(":")[-1]


class Place:
    def __init__(self, name, seed, dimension=0, time=6000):
        self.name, self.dimension, self.time = name, dimension, time
        self.rng = random.Random(seed)
        self.seed = seed
        self.palette = ["minecraft:air"]
        self.ids = {"minecraft:air": 0}
        self.blocks = [0] * (N * N * N)
        self.tints = [0x91BD59, 0x77AB2F, 0xA0A060, 0x3F76E4]
        self.sky_fill = 0
        self.min_block = 0
        self.look = None

    # ---- placing ----
    def id(self, state):
        if ":" not in state.split("[")[0]:
            state = "minecraft:" + state
        if state not in self.ids:
            self.ids[state] = len(self.palette)
            self.palette.append(state)
        return self.ids[state]

    def at(self, r, u, f):
        x, y, z = SX - int(r), SY + int(u), SZ + int(f)
        if 0 <= x < N and 0 <= y < N and 0 <= z < N:
            return (y * N + z) * N + x
        return None

    def set(self, r, u, f, state):
        i = self.at(r, u, f)
        if i is not None:
            self.blocks[i] = self.id(state)

    def get(self, r, u, f):
        i = self.at(r, u, f)
        return "air" if i is None else short(self.palette[self.blocks[i]])

    def put(self, r, u, f, state):
        """Only into air."""
        if self.get(r, u, f) == "air":
            self.set(r, u, f, state)

    def pick(self, mix):
        """A block out of [(state, weight), ...]."""
        if isinstance(mix, str):
            return mix
        roll = self.rng.random() * sum(w for _, w in mix)
        for state, w in mix:
            roll -= w
            if roll <= 0:
                return state
        return mix[-1][0]

    def box(self, r0, r1, u0, u1, f0, f1, mix):
        for u in range(int(u0), int(u1) + 1):
            for f in range(int(f0), int(f1) + 1):
                for r in range(int(r0), int(r1) + 1):
                    self.set(r, u, f, self.pick(mix))

    def blob(self, r, u, f, rx, ry, rz, mix, ragged=0.25, only_air=True):
        for du in range(-int(ry) - 1, int(ry) + 2):
            for df in range(-int(rz) - 1, int(rz) + 2):
                for dr in range(-int(rx) - 1, int(rx) + 2):
                    d = (dr / max(rx, 0.5)) ** 2 + (du / max(ry, 0.5)) ** 2 + (df / max(rz, 0.5)) ** 2
                    if d + self.rng.uniform(-ragged, ragged) <= 1.0:
                        (self.put if only_air else self.set)(r + dr, u + du, f + df, self.pick(mix))

    def column(self, r, f, u0, u1, mix):
        for u in range(int(u0), int(u1) + 1):
            self.set(r, u, f, self.pick(mix))

    def noise(self, r, f, scale, salt=0):
        """Smooth value noise, 0..1."""
        def corner(a, b):
            return random.Random((a * 73856093) ^ (b * 19349663) ^ (self.seed * 83492791) ^ salt).random()
        x, y = r / scale, f / scale
        a, b = math.floor(x), math.floor(y)
        tx, ty = x - a, y - b
        tx, ty = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
        top = corner(a, b) * (1 - tx) + corner(a + 1, b) * tx
        low = corner(a, b + 1) * (1 - tx) + corner(a + 1, b + 1) * tx
        return top * (1 - ty) + low * ty

    def columns(self):
        for f in range(-SZ, N - SZ):
            for r in range(SX - N + 1, SX + 1):
                yield r, f

    def top(self, r, f, hi=20):
        """The highest block at or below `hi`, or None."""
        for u in range(hi, -SY - 1, -1):
            if self.get(r, u, f) not in ("air", "water"):
                return u
        return None

    # ---- light ----
    def lights(self):
        names = [short(s) for s in self.palette]
        clear = [any(n == c or n.endswith(c) for c in CLEAR) for n in names]
        emit = []
        for state, n in zip(self.palette, names):
            level = EMIT.get(n, 0)
            if "lit=false" in state:
                level = 0
            if n.endswith("candle"):
                level = 12 if "lit=true" in state else 0
            emit.append(level)
        steps = (1, -1, N, -N, N * N, -N * N)

        def spread(light, queue):
            while queue:
                i = queue.popleft()
                level = light[i] - 1
                if level <= 0:
                    continue
                x, z, y = i % N, i // N % N, i // (N * N)
                for s, ok in zip(steps, (x < N - 1, x > 0, z < N - 1, z > 0, y < N - 1, y > 0)):
                    j = i + s
                    if ok and light[j] < level and clear[self.blocks[j]]:
                        light[j] = level
                        queue.append(j)

        block = [emit[b] for b in self.blocks]
        spread(block, deque(i for i, v in enumerate(block) if v))
        sky = [0] * (N * N * N)
        for z in range(N):
            for x in range(N):
                for y in range(N - 1, -1, -1):
                    i = (y * N + z) * N + x
                    if not clear[self.blocks[i]]:
                        break
                    sky[i] = 15
        spread(sky, deque(i for i, v in enumerate(sky) if v))
        return bytes(max(s, self.sky_fill) for s in sky), bytes(max(b, self.min_block) for b in block)

    # ---- the file ----
    def write(self, path):
        sky, block = self.lights()
        light = bytes(min(s, 15) | (min(b, 15) << 4) for s, b in zip(sky, block))
        out = bytearray()

        def i32(v):
            out.extend(struct.pack(">I", v & 0xFFFFFFFF))

        def f32(v):
            out.extend(struct.pack(">f", v))

        def utf(s):
            data = s.encode()
            out.extend(struct.pack(">H", len(data)) + data)

        i32(MAGIC)
        i32(1)
        utf(self.name)
        out.append(0)
        out.extend(struct.pack(">q", 0))
        i32(0)
        i32(self.dimension)
        i32(self.time)
        i32(0)
        for v in (SX + 0.5, float(SY), SZ + 0.5, 0.0):
            f32(v)
        i32(len(self.palette))
        for state in self.palette:
            utf(state)
        out.extend(bytes(b >> 8 for b in self.blocks))
        out.extend(bytes(b & 255 for b in self.blocks))
        out.extend(light)
        for tint in self.tints:
            out.extend(struct.pack(">I", 0xFF000000 | tint) * (48 * 48))
        out.extend(struct.pack(">h", -32768) * (FAR * FAR))
        out.extend(bytes(2 * FAR * FAR))
        out.extend(bytes(4 * FAR * FAR))
        i32(MAGIC)
        if self.look:
            k = self.look
            i32(0x4C4F4F4B)
            i32(k["flags"])
            for v in k["sun"]:
                f32(v)
            i32(k["sun_colour"])
            f32(k["sun_power"])
            for key in ("sky_top", "sky_low", "sky_below", "ambient"):
                i32(k[key])
            f32(k["ambient_power"])
            i32(k["ground"])
            i32(k["fog"])
            f32(k["fog_near"])
            f32(k["fog_far"])
            i32(k["glow"])
            f32(k["glow_power"])
            i32(k["shaft"])
            f32(k["shaft_power"])
        path.write_bytes(gzip.compress(bytes(out), 9, mtime=0))


def main():
    import places
    here = Path(__file__).resolve().parent
    for name in sys.argv[1:] or list(places.ALL):
        place = places.ALL[name]()
        place.write(here / f"{name}.scene")
        print(name, (here / f"{name}.scene").stat().st_size, "bytes,", len(place.palette), "states")


if __name__ == "__main__":
    sys.dont_write_bytecode = True
    sys.modules["make_places"] = sys.modules[__name__]
    main()
