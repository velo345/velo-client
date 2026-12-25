"""Reads the chunks of a Velo Rewind recording: what the client saw on a server."""
import json
import struct
import zlib
from pathlib import Path
from zipfile import ZipFile
import numpy as np

CHUNK, RESPAWN, POSITION = 44, 80, 70   # 1.21.11 (protocol 774) clientbound play ids


class Buf:
    def __init__(self, b, p=0):
        self.b, self.p = b, p

    def varint(self):
        r = s = 0
        while True:
            c = self.b[self.p]
            self.p += 1
            r |= (c & 127) << s
            s += 7
            if c < 128:
                return r

    def take(self, fmt):
        v = struct.unpack_from('>' + fmt, self.b, self.p)
        self.p += struct.calcsize('>' + fmt)
        return v[0] if len(v) == 1 else v

    def longs(self, n):
        v = np.frombuffer(self.b, '>i8', n, self.p).astype(np.uint64)
        self.p += n * 8
        return v

    def container(self, size, max_indirect, direct):
        bits = self.b[self.p]
        self.p += 1
        if bits == 0:
            return np.full(size, self.varint(), np.int32)
        pal = None
        if bits <= max_indirect:
            if size == 4096:
                bits = max(bits, 4)
            pal = np.array([self.varint() for _ in range(self.varint())], np.int32)
        else:
            bits = direct
        per = 64 // bits
        words = self.longs(-(-size // per))
        idx = ((words[:, None] >> (np.arange(per, dtype=np.uint64) * np.uint64(bits))) & np.uint64((1 << bits) - 1)).reshape(-1)[:size].astype(np.int32)
        return idx if pal is None else pal[idx]


def frames(data):
    p = 0
    while p < len(data):
        t = data[p]
        p += 1
        if t in (2, 3):
            yield t, None
            continue
        n = s = 0
        while True:
            c = data[p]
            p += 1
            n |= (c & 127) << s
            s += 7
            if c < 128:
                break
        yield t, data[p:p + n]
        p += n


def load(path, blocks_json, respawns=0, ticks=4000):
    """-> {(cx, cz): [(section y, 4096 ids)]}, id->state names, first player position. respawns = worlds to skip."""
    names = {}
    for name, b in json.loads(Path(blocks_json).read_text()).items():
        for s in b['states']:
            p = s.get('properties')
            names[s['id']] = name.removeprefix('minecraft:') + ('[' + ','.join(f'{k}={v}' for k, v in sorted(p.items())) + ']' if p else '')
    direct = max(names).bit_length()
    with ZipFile(path) as z:
        data = zlib.decompressobj().decompress(z.read('seg-0.bin'))
    out, pos, tick = {}, None, 0
    for t, body in frames(data):
        if t == 2:
            tick += 1
            if tick > ticks:
                break
        if t != 1:
            continue
        b = Buf(body)
        i = b.varint()
        if i == RESPAWN:
            if respawns == 0 and out:
                break
            respawns -= 1
            out, pos = {}, None
        elif i == POSITION and pos is None:
            b.varint()
            pos = b.take('ddd')
        elif i == CHUNK:
            cx, cz = b.take('ii')
            for _ in range(b.varint()):
                b.varint()
                n = b.varint()
                b.p += n * 8
            end = b.varint() + b.p
            secs, y = [], -4
            while b.p < end:
                b.take('h')
                ids = b.container(4096, 8, direct)
                b.container(64, 3, 7)
                secs.append((y, ids))
                y += 1
            out.setdefault((cx, cz), secs)
    return out, names, pos
