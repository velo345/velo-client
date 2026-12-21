"""Reads Minecraft region files (1.18+) into numpy arrays."""
import struct
import zlib
import gzip
from pathlib import Path
import numpy as np

FMT = {1: 'b', 2: 'h', 3: 'i', 4: 'q', 5: 'f', 6: 'd'}
SIZE = {1: 1, 2: 2, 3: 4, 4: 8, 5: 4, 6: 8}


def nbt(data):
    pos = 0

    def text():
        nonlocal pos
        n = struct.unpack_from('>H', data, pos)[0]
        pos += 2 + n
        return data[pos - n:pos].decode('utf8', 'replace')

    def value(t):
        nonlocal pos
        if t in FMT:
            v = struct.unpack_from('>' + FMT[t], data, pos)[0]
            pos += SIZE[t]
            return v
        if t == 8:
            return text()
        if t in (7, 11, 12):
            n = struct.unpack_from('>i', data, pos)[0]
            pos += 4
            kind = {7: '>i1', 11: '>i4', 12: '>i8'}[t]
            v = np.frombuffer(data, kind, n, pos)
            pos += v.nbytes
            return v
        if t == 9:
            k, n = struct.unpack_from('>bi', data, pos)
            pos += 5
            return [value(k) for _ in range(n)]
        out = {}
        while True:
            k = data[pos]
            pos += 1
            if k == 0:
                return out
            name = text()
            out[name] = value(k)

    pos = 1
    text()
    return value(10)


def level(world):
    return nbt(gzip.decompress((Path(world) / 'level.dat').read_bytes()))['Data']


def region_dir(world, dim='overworld'):
    world = Path(world)
    new = world / 'dimensions/minecraft' / dim / 'region'
    return new if new.is_dir() else world / {'overworld': 'region', 'the_nether': 'DIM-1/region', 'the_end': 'DIM1/region'}[dim]


def chunks(folder, x0=-10**9, z0=-10**9, x1=10**9, z1=10**9):
    """Yields (cx, cz, nbt) for generated chunks that touch the block rectangle."""
    for f in sorted(folder.glob('r.*.mca')):
        rx, rz = map(int, f.name.split('.')[1:3])
        if rx * 512 > x1 or rx * 512 + 511 < x0 or rz * 512 > z1 or rz * 512 + 511 < z0:
            continue
        raw = f.read_bytes()
        for i in range(1024 if len(raw) >= 8192 else 0):
            cx, cz = rx * 32 + i % 32, rz * 32 + i // 32
            if cx * 16 > x1 or cx * 16 + 15 < x0 or cz * 16 > z1 or cz * 16 + 15 < z0:
                continue
            off = int.from_bytes(raw[i * 4:i * 4 + 3], 'big') * 4096
            if not off or off + 5 > len(raw):
                continue
            n, kind = struct.unpack_from('>IB', raw, off)
            body = raw[off + 5:off + 4 + n]
            if kind not in (1, 2, 3):
                continue
            yield cx, cz, nbt(zlib.decompress(body) if kind == 2 else gzip.decompress(body) if kind == 1 else body)


def state(entry):
    p = entry.get('Properties')
    name = entry['Name'].removeprefix('minecraft:')
    return name + ('[' + ','.join(f'{k}={v}' for k, v in sorted(p.items())) + ']' if p else '')


def sections(chunk):
    """Yields (y, palette of state strings, 16x16x16 [y][z][x] index array)."""
    for s in chunk.get('sections', []):
        b = s.get('block_states')
        if not b:
            continue
        pal = [state(e) for e in b['palette']]
        if 'data' not in b:
            if pal[0] != 'air':
                yield s['Y'], pal, np.zeros((16, 16, 16), np.uint16)
            continue
        bits = max(4, (len(pal) - 1).bit_length())
        per = 64 // bits
        words = b['data'].astype(np.uint64)
        idx = ((words[:, None] >> (np.arange(per, dtype=np.uint64) * np.uint64(bits))) & np.uint64((1 << bits) - 1)).reshape(-1)[:4096]
        yield s['Y'], pal, idx.astype(np.uint16).reshape(16, 16, 16)
