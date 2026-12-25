#!/usr/bin/env python3
"""Cache for the Java side of the gates: Java runs only when its input changed (the Rust side is the one that changes).

  refcache.py key  <spec>...      prints the cache key (sha1) of the specs
  refcache.py fetch <key> <path>...   restores the stored files / folders to those paths; exit 0 = hit, 1 = miss
  refcache.py store <key> <path>...   stores them (call after a Java run that worked)

Specs:  f:<path>   content of a file, or of a whole folder tree
        s:<text>   a literal (script name, steps, env, ...)
        a:<dir>    every jar in that launcher-app folder
        j:         the Java reference: launcher.jar + every jar next to it (VELO_GATE_APP) and the JDK's release file
        t:         the clock (date + hour; the launcher shows greetings, Advent, Easter by the time of day.
                   VELO_GATE_CACHE_GRAIN=day makes it the date only)
The key also holds the cache format. Everything lives in ~/.cache/velo-rs-gate/speed/refcache (at most 3 GB, the least
recently used entries go first). VELO_GATE_NOCACHE=1: neither read nor written (Java runs for real, as before).
A hit prints one line to stderr ("refcache hit <key8>"), so a run says what it skipped.
"""
import hashlib, json, os, shutil, sys, threading, time
from pathlib import Path

ROOT = Path(os.environ.get('VELO_GATE_CACHE_DIR') or Path.home() / '.cache/velo-rs-gate/speed/refcache')
MAX_BYTES = int(float(os.environ.get('VELO_GATE_CACHE_MAX_GB', '3')) * 1024 ** 3)
FORMAT = 'refcache-1'
APP = Path(os.environ.get('VELO_GATE_APP') or Path.home() / '.velo-client-dev/launcher-app/1.6.2.2')
MEMO = ROOT / 'memo.json'
_memo = None
_lock = threading.RLock()


def memo():
    global _memo
    if _memo is None:
        try:
            _memo = json.loads(MEMO.read_text())
        except (OSError, ValueError):
            _memo = {}
    return _memo


def save_memo():
    if _memo is None:
        return
    try:
        with _lock:
            ROOT.mkdir(parents=True, exist_ok=True)
            tmp = MEMO.with_suffix(f'.{os.getpid()}.{threading.get_ident()}.tmp')
            tmp.write_text(json.dumps(_memo))
            os.replace(tmp, MEMO)
    except OSError:
        pass


def file_hash(path):
    st = os.stat(path)
    with _lock:
        ent = memo().get(str(path))
    if ent and ent[0] == st.st_mtime_ns and ent[1] == st.st_size:
        return ent[2]
    h = hashlib.sha1()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    with _lock:
        memo()[str(path)] = [st.st_mtime_ns, st.st_size, h.hexdigest()]
    return h.hexdigest()


def tree_hash(path):
    path = Path(path)
    if path.is_file():
        return file_hash(path)
    if not path.exists():
        return 'missing'
    h = hashlib.sha1()
    for p in sorted(path.rglob('*')):
        if p.is_file():
            h.update(f'{p.relative_to(path)}={file_hash(p)}\n'.encode())
    return h.hexdigest()


def key_of(specs):
    h = hashlib.sha1(FORMAT.encode())
    for spec in specs:
        kind, _, val = spec.partition(':')
        if kind == 'f':
            part = tree_hash(val)
        elif kind == 's':
            part = val
        elif kind == 'j':
            part = '|'.join(f'{p.name}={file_hash(p)}' for p in sorted(APP.glob('*.jar')))
            rel = Path('/usr/lib/jvm/java-25-amazon-corretto/release')
            part += '|' + (rel.read_text() if rel.exists() else '')
        elif kind == 'a':
            part = '|'.join(f'{p.name}={file_hash(p)}' for p in sorted(Path(val).glob('*.jar')))
        elif kind == 't':
            grain = '%Y%m%d' if os.environ.get('VELO_GATE_CACHE_GRAIN') == 'day' else '%Y%m%d%H'
            part = time.strftime(grain)
        else:
            raise SystemExit(f'refcache: bad spec {spec!r}')
        h.update(f'\n{spec[:2]}{part}'.encode())
    save_memo()
    return h.hexdigest()


def copy(src, dst):
    dst = Path(dst)
    if dst.is_dir() and not dst.is_symlink():
        shutil.rmtree(dst)
    elif dst.exists() or dst.is_symlink():
        dst.unlink()
    dst.parent.mkdir(parents=True, exist_ok=True)
    if Path(src).is_dir():
        shutil.copytree(src, dst, symlinks=True)
    else:
        shutil.copy2(src, dst)


def size_of(p):
    if p.is_file():
        return p.stat().st_size
    return sum(f.stat().st_size for f in p.rglob('*') if f.is_file())


def fetch(key, paths):
    if os.environ.get('VELO_GATE_NOCACHE'):
        return 1
    entry = ROOT / key[:2] / key
    try:
        meta = json.loads((entry / 'meta.json').read_text())
    except (OSError, ValueError):
        return 1
    if meta['n'] != len(paths) or any(not (entry / str(i)).exists() for i in range(len(paths))):
        return 1
    for i, p in enumerate(paths):
        copy(entry / str(i), p)
    try:
        os.utime(entry)
    except OSError:
        pass
    print(f'refcache hit {key[:8]}', file=sys.stderr)
    return 0


def evict():
    entries = []
    for d in ROOT.glob('??/*'):
        if d.is_dir() and not d.name.endswith('.tmp'):
            try:
                entries.append((d.stat().st_mtime, size_of(d), d))
            except OSError:
                pass
    total = sum(e[1] for e in entries)
    for _, size, d in sorted(entries):
        if total <= MAX_BYTES * 0.8:
            break
        shutil.rmtree(d, ignore_errors=True)
        total -= size
    # stale temp folders of a store that was killed
    for d in ROOT.glob('??/*.tmp'):
        if time.time() - d.stat().st_mtime > 3600:
            shutil.rmtree(d, ignore_errors=True)


def store(key, paths):
    if os.environ.get('VELO_GATE_NOCACHE'):
        return 0
    if any(not Path(p).exists() for p in paths):
        return 1
    entry = ROOT / key[:2] / key
    tmp = ROOT / key[:2] / f'{key}.{os.getpid()}.tmp'
    shutil.rmtree(tmp, ignore_errors=True)
    tmp.mkdir(parents=True)
    for i, p in enumerate(paths):
        copy(p, tmp / str(i))
    (tmp / 'meta.json').write_text(json.dumps(dict(n=len(paths), t=int(time.time()))))
    shutil.rmtree(entry, ignore_errors=True)
    os.replace(tmp, entry)
    evict()
    return 0


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    cmd, args = sys.argv[1], sys.argv[2:]
    if cmd == 'key':
        print(key_of(args))
    elif cmd == 'fetch':
        sys.exit(fetch(args[0], args[1:]))
    elif cmd == 'store':
        sys.exit(store(args[0], args[1:]))
    else:
        raise SystemExit(__doc__)


if __name__ == '__main__':
    main()
