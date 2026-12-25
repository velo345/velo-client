"""Turns block states into textured quads by resolving the blockstate and model files of a Minecraft jar."""
import json
import math
from io import BytesIO
from zipfile import ZipFile
import numpy as np
from PIL import Image

AXES = {'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1), 'west': (0, 0), 'east': (0, 1)}
LIGHT = {'glowstone': 15, 'lantern': 15, 'soul_lantern': 10, 'torch': 14, 'wall_torch': 14, 'soul_torch': 10, 'soul_wall_torch': 10, 'sea_lantern': 15, 'shroomlight': 15, 'lava': 15, 'fire': 15,
         'soul_fire': 10, 'jack_o_lantern': 15, 'end_rod': 14, 'beacon': 15, 'magma_block': 4, 'glow_lichen': 5, 'ochre_froglight': 15, 'verdant_froglight': 15, 'pearlescent_froglight': 15,
         'copper_lantern': 15, 'copper_torch': 14, 'copper_wall_torch': 14, 'crying_obsidian': 8, 'conduit': 15, 'redstone_block': 0, 'amethyst_cluster': 5, 'sea_pickle': 9}
NATURAL = ('grass_block', 'dirt', 'stone', 'sand', 'gravel', 'water', 'short_grass', 'tall_grass', 'coarse_dirt', 'podzol', 'andesite', 'diorite', 'granite', 'snow', 'fern', 'deepslate', 'ice', 'packed_ice', 'bush', 'leaf_litter', 'seagrass')
WATER_LIKE = ('water', 'bubble_column', 'seagrass', 'tall_seagrass', 'kelp', 'kelp_plant')
INVISIBLE = ('air', 'cave_air', 'void_air', 'barrier', 'light', 'structure_void', 'moving_piston')


def parse(s):
    n, _, p = s.partition('[')
    return n, dict(kv.split('=') for kv in p[:-1].split(',')) if p else {}


def rot(p, axis, deg):
    """Rotates around the block centre."""
    a = math.radians(deg)
    c, s = math.cos(a), math.sin(a)
    x, y, z = p[..., 0] - .5, p[..., 1] - .5, p[..., 2] - .5
    if axis == 'x':
        y, z = y * c - z * s, y * s + z * c
    elif axis == 'y':
        x, z = x * c + z * s, -x * s + z * c
    else:
        x, y = x * c - y * s, x * s + y * c
    return np.stack([x + .5, y + .5, z + .5], -1)


class Baker:
    def __init__(self, jar, grass=(124, 189, 78), foliage=(96, 168, 52)):
        self.z = ZipFile(jar)
        self.tex, self.texid, self.grass, self.foliage = [], {}, grass, foliage
        self.quads, self.states, self.missing = [], [], set()

    def json(self, kind, name):
        return json.loads(self.z.read(f'assets/minecraft/{kind}/{name.removeprefix("minecraft:")}.json'))

    def texture(self, name, box=None):
        key = (name, box)
        if key not in self.texid:
            try:
                im = Image.open(BytesIO(self.z.read(f'assets/minecraft/textures/{name.removeprefix("minecraft:")}.png'))).convert('RGBA')
                w = im.width
                im = im.crop(box) if box else im.crop((0, 0, w, w))
                if im.size != (16, 16):
                    im = im.resize((16, 16), Image.Resampling.BOX if im.width > 16 else Image.Resampling.NEAREST)
            except KeyError:
                self.missing.add(name)
                im = Image.new('RGBA', (16, 16), (120, 120, 120, 255))
            self.texid[key] = len(self.tex)
            self.tex.append(np.asarray(im))
        return self.texid[key]

    def model(self, name):
        tex, elements = {}, None
        while name:
            m = self.json('models', name)
            tex = {**m.get('textures', {}), **tex}
            if elements is None:
                elements = m.get('elements')
            name = m.get('parent')
            if name and name.startswith('builtin'):
                break
        return tex, elements or []

    def variants(self, name, props):
        try:
            b = self.json('blockstates', name)
        except KeyError:
            return []

        def ok(cond):
            if 'OR' in cond:
                return any(ok(c) for c in cond['OR'])
            if 'AND' in cond:
                return all(ok(c) for c in cond['AND'])
            return all(props.get(k) in str(v).lower().split('|') for k, v in cond.items())
        first = lambda a: a[0] if isinstance(a, list) else a
        if 'multipart' in b:
            return [first(p['apply']) for p in b['multipart'] if ok(p.get('when', {}))]
        for key, a in b['variants'].items():
            if all(props.get(k) == v for k, v in (kv.split('=') for kv in key.split(',') if kv)):
                return [first(a)]
        return []

    def tint(self, name):
        if name in ('grass_block', 'short_grass', 'tall_grass', 'fern', 'large_fern', 'potted_fern', 'sugar_cane', 'bush'):
            return self.grass
        if name == 'spruce_leaves':
            return (97, 153, 97)
        if name == 'birch_leaves':
            return (128, 167, 85)
        if name == 'redstone_wire':
            return (200, 20, 10)
        if name == 'lily_pad':
            return (32, 128, 48)
        if name in ('cherry_leaves', 'azalea_leaves', 'flowering_azalea_leaves', 'pale_oak_leaves'):
            return (255, 255, 255)
        return self.foliage

    def quad(self, corners, uvs, tex, tint, normal, face=-1):
        """corners/uvs: TL, TR, BR, BL"""
        o, u, v = corners[0], corners[1] - corners[0], corners[3] - corners[0]
        self.quads.append([*o, *u, *v, *normal, *uvs[0], *(uvs[1] - uvs[0]), *(uvs[3] - uvs[0]), float(tex), *[(c / 255) ** 2.2 for c in tint], float(face)])

    def add(self, state):
        name, props = parse(state)
        start = len(self.quads)
        light = LIGHT.get(name, 0)
        if props.get('lit') == 'false':
            light = 0
        elif props.get('lit') == 'true':
            light = {'campfire': 15, 'soul_campfire': 10, 'redstone_lamp': 15, 'furnace': 13, 'blast_furnace': 13, 'smoker': 13, 'redstone_ore': 9, 'deepslate_redstone_ore': 9}.get(name, 15 if 'copper_bulb' in name else 3 * int(props.get('candles', 0)) if 'candle' in name else 7 if 'torch' in name else light)
        kind = 1
        if name in INVISIBLE:
            kind = 0
        elif name in WATER_LIKE:
            kind = 2
        elif name in ('chest', 'trapped_chest', 'ender_chest') or name.endswith('copper_chest'):
            self.chest(name, props)
        else:
            for v in self.variants(name, props):
                self.elements(name, v)
        if kind == 1 and len(self.quads) == start:
            kind = 0
        faces = [int(q[-1]) for q in self.quads[start:]]
        opaque = kind == 1 and sorted(set(faces)) == [0, 1, 2, 3, 4, 5]
        solid = opaque and all((self.tex[int(q[18])][..., 3] > 250).all() for q in self.quads[start:start + 6])
        cloth = any(k in name for k in ('leaves', 'grass', 'fern', 'flower', 'vine', 'sapling', 'bush', 'roots', 'cherry', 'petals', 'crop', 'wheat'))
        natural = name in NATURAL or name.endswith(('_leaves', '_log', '_ore'))
        flat = float(solid and len(faces) in (6, 10))
        self.states.append([kind, light, float(opaque and len(faces) >= 6 and solid), start, len(self.quads), float(cloth and name != 'grass_block'), float(natural), flat])

    def elements(self, name, variant):
        tex, elements = self.model(variant['model'])

        def resolve(t):
            while isinstance(t, str) and t.startswith('#'):
                t = tex.get(t[1:], 'block/stone')
            return t if isinstance(t, str) else t.get('sprite', 'block/stone')
        rx, ry = variant.get('x', 0), variant.get('y', 0)
        for e in elements:
            f, t = np.array(e['from'], float) / 16, np.array(e['to'], float) / 16
            for face, d in e.get('faces', {}).items():
                (x0, y0, z0), (x1, y1, z1) = f, t
                P = {'up': [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)], 'down': [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
                     'north': [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)], 'south': [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
                     'west': [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)], 'east': [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)]}[face]
                P = np.array(P, float)
                auto = {'up': (x0, z0, x1, z1), 'down': (x0, 1 - z1, x1, 1 - z0), 'north': (1 - x1, 1 - y1, 1 - x0, 1 - y0), 'south': (x0, 1 - y1, x1, 1 - y0),
                        'west': (z0, 1 - y1, z1, 1 - y0), 'east': (1 - z1, 1 - y1, 1 - z0, 1 - y0)}[face]
                a, b, c, g = np.array(d['uv'], float) / 16 if 'uv' in d else auto
                uv = np.array([(a, b), (c, b), (c, g), (a, g)])
                uv = np.roll(uv, d.get('rotation', 0) // 90, 0)
                axis, side = AXES[face]
                n = np.zeros(3)
                n[axis] = side * 2 - 1
                r = e.get('rotation')
                if r and 'angle' in r:
                    org = np.array(r['origin'], float) / 16
                    P = rot(P - org + .5, r['axis'], r['angle']) - .5 + org
                    n = rot(n + .5, r['axis'], r['angle']) - .5
                    if r.get('rescale'):
                        k = 1 / math.cos(math.radians(r['angle']))
                        s = np.array([1. if 'xyz'[i] == r['axis'] else k for i in range(3)])
                        P = (P - org) * s + org
                for ax, deg in (('x', -rx), ('y', -ry)):
                    if deg:
                        P, n = rot(P, ax, deg), rot(n + .5, ax, deg) - .5
                n = np.round(n, 5)
                i = int(np.abs(n).argmax())
                if variant.get('uvlock') and abs(n[i]) > .99:
                    x, y, z = P[:, 0], P[:, 1], P[:, 2]
                    uv = np.stack([(x, z) if n[1] > 0 else (x, 1 - z) if n[1] < 0 else (1 - x, 1 - y) if n[2] < 0 else (x, 1 - y) if n[2] > 0 else (z, 1 - y) if n[0] < 0 else (1 - z, 1 - y)][0], -1)
                full = abs(n[i]) > .99 and np.ptp(P, 0).sum() > 1.999 and abs(P[0, i] - (1 if n[i] > 0 else 0)) < 1e-3
                self.quad(P, uv, self.texture(resolve(d['texture'])), self.tint(name) if 'tintindex' in d else (255, 255, 255), n, i * 2 + (n[i] > 0) if full else -1)

    def chest(self, name, props):
        t = 'entity/chest/' + {'chest': 'normal', 'trapped_chest': 'trapped', 'ender_chest': 'ender'}.get(name, 'copper')
        deg = {'south': 0, 'west': 90, 'north': 180, 'east': 270}[props.get('facing', 'north')]
        lo, hi, h = 1 / 16, 15 / 16, 14 / 16
        F = {'up': (14, 0, 28, 14), 'front': (14, 14, 28, 19), 'side': (0, 14, 14, 19), 'lf': (14, 33, 28, 43), 'ls': (0, 33, 14, 43)}
        white, full = (255, 255, 255), np.array([(0, 0), (1, 0), (1, 1), (0, 1)], float)
        for q in range(4):
            for y0, y1, a in ((9 / 16, h, 'front' if q == 0 else 'side'), (0, 10 / 16, 'lf' if q == 0 else 'ls')):
                P = np.array([(lo, y1, hi), (hi, y1, hi), (hi, y0, hi), (lo, y0, hi)])
                r = deg + q * 90
                self.quad(rot(P, 'y', -r), full[[3, 2, 1, 0]] , self.texture(t, F[a]), white, np.round(rot(np.array([.5, .5, 1.5]), 'y', -r) - .5, 4))
        self.quad(np.array([(lo, h, lo), (hi, h, lo), (hi, h, hi), (lo, h, hi)]), full, self.texture(t, F['up']), white, (0, 1, 0))

    def dump(self, path):
        with open(path, 'wb') as f:
            np.array([len(self.states), len(self.quads), len(self.tex)], '<u4').tofile(f)
            np.array(self.states, '<f4').tofile(f)
            np.array(self.quads, '<f4').tofile(f)
            np.stack(self.tex).astype('u1').tofile(f)
