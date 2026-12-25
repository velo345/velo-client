#!/usr/bin/env python3
"""Extra files for the smoke run's throwaway home: `smoke-seed.py <home>`. A made-up skin in the cache (so Home builds
the 3D player offline), the first-start marker (no setup guide) and a first start exactly one year ago (the Velo
birthday's party hat)."""
import datetime, json, struct, sys, zlib
from pathlib import Path

home = Path(sys.argv[1])
assert ".cache/velo-rs-gate/app" in str(home), "only inside the gate folder"
root = home / '.velo-client-dev'


def png(path, width, height, pixel):
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
    raw = b''.join(b'\0' + b''.join(bytes(pixel(x, y)) for x in range(width)) for y in range(height))
    path.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0))
                     + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b''))


skins = root / 'cache' / 'skins'
skins.mkdir(parents=True, exist_ok=True)


def skin(x, y):
    if y >= 32 and not (x >= 16 and y >= 48 and x < 48):
        return (0, 0, 0, 0)          # no second layer
    if x >= 32 and y < 16:
        return (0, 0, 0, 0)          # no hat layer
    if y < 16:
        return (214, 160, 120, 255) if y >= 8 else (92, 58, 38, 255)
    return (215, 38, 45, 255) if x < 40 else (60, 60, 72, 255)


png(skins / '00000000000040008000000000000001.png', 64, 64, skin)

today = datetime.datetime.now()
first = today.replace(year=today.year - 1, day=min(today.day, 28) if today.month == 2 else today.day, hour=12)
(root / 'config').mkdir(parents=True, exist_ok=True)
# not a first start: no setup guide over the pages
(root / 'config' / 'default-profile-created').write_text('')
(root / 'config' / 'launcher-settings.json').write_text(json.dumps({'firstStartedAt': int(first.timestamp() * 1000)}))
