#!/usr/bin/env python3
"""A made-up look for the fixture account, as a folder to lay over the throwaway home (VELO_GATE_SEED): a skin in the
skin cache, wings + aura + a cloak equipped, bodywear (crown, backpack, cat ears, boots) from the repository's cosmetics
seed worn, and the Store catalog cache that knows those bodywear items. The wallet owns the bodywear through
`-Dvelo.tourOwned` (VELO_GATE_FLAGS, printed at the end).   usage: look-seed.py <folder> [wings-id] [aura-id]"""
import hashlib, io, json, struct, sys, zipfile, zlib
from pathlib import Path

out = Path(sys.argv[1])
wings = sys.argv[2] if len(sys.argv) > 2 else 'phoenix'
aura = sys.argv[3] if len(sys.argv) > 3 else 'orbit'
assert ".cache/velo-rs-gate/app" in str(out), "only inside the gate folder"
repo = Path(__file__).resolve().parents[3]
seed = repo / 'server' / 'cosmetics-seed' / 'wear'
uuid = '00000000000040008000000000000001'
root = out / '.velo-client-dev'
config = root / 'config' / 'accounts' / uuid
files = root / 'cache' / 'cosmetics' / 'files'
for d in (config, files, root / 'cache' / 'skins', root / 'capes'):
    d.mkdir(parents=True, exist_ok=True)


def png(width, height, pixel):
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
    raw = b''.join(b'\0' + b''.join(bytes(pixel(x, y)) for x in range(width)) for y in range(height))
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)) \
        + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b'')


def skin(x, y):
    if y >= 32 and not (x >= 16 and y >= 48 and x < 48):
        return (0, 0, 0, 0)
    if x >= 32 and y < 16:
        return (0, 0, 0, 0)
    if y < 16:
        return (214, 160, 120, 255) if y >= 8 else (92, 58, 38, 255)
    return (215, 38, 45, 255) if x < 40 else (60, 60, 72, 255)


(root / 'cache' / 'skins' / f'{uuid}.png').write_bytes(png(64, 64, skin))


def put(path):
    data = Path(path).read_bytes()
    sha = hashlib.sha256(data).hexdigest()
    (files / sha).write_bytes(data)
    return sha


items, owned = [], []
for name in ('crown', 'backpack', 'cat_ears', 'combat_boots'):
    meta = json.loads((seed / f'{name}.json').read_text())
    entry = {'type': 'wear', 'id': f'wear_{name}', 'name': meta['name'], 'slot': meta['slot'], 'price': meta['price'],
             'accent': meta['accent'], 'description': meta['description'], 'inStore': True,
             'model': {'bone': meta['bone'], 'mirror': meta['mirror']},
             'files': {'texture': put(seed / f'{name}.png'), 'mesh': put(seed / f'{name}.vprop'),
                       'mask': put(seed / f'{name}_mask.png')}}
    if (seed / f'{name}_l.vprop').exists():
        entry['files']['mesh_l'] = put(seed / f'{name}_l.vprop')
    items.append(entry)
    owned.append(f'wear_{name}')
(root / 'cache' / 'cosmetics' / 'launcher-catalog.json').write_text(json.dumps({'items': items}))

slots = {i['slot']: i['id'].removeprefix('wear_') for i in items}
(config / 'cosmetics-wear.json').write_text(json.dumps({'slots': slots, 'colors': {}, 'offsets': {}, 'depths': {}}))
(config / 'cosmetics-wings.json').write_text(json.dumps({'wingsId': wings}))
(config / 'cosmetics-aura.json').write_text(json.dumps({'auraId': aura}))

# a cloak: a plain 128x64 picture in a bundle of the shared library
cape = png(128, 64, lambda x, y: (200, 40, 60, 255) if (x // 8 + y // 8) % 2 else (240, 200, 70, 255))
meta = {'id': 'seedcape', 'name': 'Seed cloak', 'custom': False}
with zipfile.ZipFile(root / 'capes' / 'Seed-cloak-seedcape.velocape', 'w') as z:
    z.writestr('texture.png', cape)
    z.writestr('physics.json', json.dumps({'stiffness': 0.6, 'gravityMultiplier': 1.0, 'damping': 0.9, 'windResponsiveness': 0.5, 'segments': 6}))
    z.writestr('meta.json', json.dumps(meta))
(config / 'cosmetics-cape.json').write_text(json.dumps({'equippedCapeId': 'seedcape'}))
print('-Dvelo.tourOwned=' + ','.join(owned))
