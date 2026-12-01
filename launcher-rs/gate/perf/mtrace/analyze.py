#!/usr/bin/env python3
"""analyze.py <dump> [top N]: live malloc bytes by library / owner, and the biggest stacks, symbolized."""
import bisect, collections, os, re, subprocess, sys

dump = sys.argv[1]
top_n = int(sys.argv[2]) if len(sys.argv) > 2 else 40
stacks, maps = [], []
for line in open(dump):
    if line.startswith('S '):
        p = line.split()
        stacks.append((int(p[1]), int(p[2]), [int(x, 16) for x in p[3:]]))
    elif line.startswith('M '):
        p = line[2:].split()
        if len(p) >= 6 and p[5].startswith('/'):
            a, b = (int(x, 16) for x in p[0].split('-'))
            maps.append((a, b, int(p[2], 16), p[5]))
maps.sort()
starts = [m[0] for m in maps]
loads = {}

def phdrs(path):
    if path not in loads:
        out = subprocess.run(['readelf', '-lW', path], capture_output=True, text=True).stdout
        loads[path] = [(int(m[1], 16), int(m[2], 16), int(m[4], 16)) for m in re.finditer(r'LOAD\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)\s+(0x[0-9a-f]+)', out)]
    return loads[path]

def where(pc):
    i = bisect.bisect_right(starts, pc) - 1
    if i < 0 or pc >= maps[i][1]:
        return None, 0
    a, b, off, path = maps[i]
    fo = pc - a + off
    for p_off, p_vaddr, filesz in phdrs(path):
        if p_off <= fo < p_off + filesz:
            return path, fo - p_off + p_vaddr
    return path, fo

# symbolize every (module, vaddr) once
want = collections.defaultdict(set)
for _, _, pcs in stacks:
    for pc in pcs:
        path, va = where(pc - 1)
        if path:
            want[path].add(va)
names = {}
for path, addrs in want.items():
    addrs = sorted(addrs)
    out = subprocess.run(['addr2line', '-f', '-C', '-e', path] + [hex(a) for a in addrs], capture_output=True, text=True).stdout.split('\n')
    for k, a in enumerate(addrs):
        fn = out[2 * k] if 2 * k < len(out) else '??'
        names[(path, a)] = fn

def frames(pcs):
    for pc in pcs:
        path, va = where(pc - 1)
        yield (os.path.basename(path) if path else '?', names.get((path, va), '??') if path else hex(pc))

GLUE = re.compile(r'^(malloc|calloc|realloc|free|posix_memalign|memalign|aligned_alloc|operator new|__rust_alloc|__rust_realloc|__rdl_|__rg_|alloc::|<alloc::|std::alloc|core::ptr|hashbrown::raw|RawVec|sk_malloc|sk_calloc|sk_realloc|SkMalloc|\?\?$|_dl_|__libc|g_malloc|g_realloc|g_slice|g_new|g_try_malloc|strdup|__strdup|<std::vec|<alloc|std::sys|tls_get_addr|__tls|dl_)')
LIBGLUE = re.compile(r'^(libmtrace|libc\.so|libstdc\+\+|libgcc_s|ld-linux|libglib)')

def owner(pcs):
    fr = list(frames(pcs))
    for mod, fn in fr:
        if LIBGLUE.match(mod) or GLUE.match(fn):
            continue
        if mod.startswith('velo-launcher'):
            if re.match(r'^(Sk|Gr|sk_|skgpu|SkSL|skif|GrGL|skia|\(anonymous namespace\)::Sk|SkTArray|skia_private|SkSurface|SkFont|SkTypeface|SkScaler|SkStrike|SkGlyph|SkPicture|SkRecord|SkCanvas|hb_|FT_|ft_|Fc)', fn):
                if fn.startswith(('hb_',)):
                    return 'harfbuzz (in binary)', fr
                if fn.startswith(('FT_', 'ft_')):
                    return 'freetype (in binary)', fr
                return 'skia', fr
            m = re.match(r'^<?(\w+)::', fn)
            return 'rust:' + (m.group(1) if m else fn[:30]), fr
        if 'nvidia' in mod or mod.startswith(('libGLX', 'libGL', 'libEGL', 'libglx')):
            return 'gl:' + mod.split('.so')[0], fr
        return mod.split('.so')[0], fr
    return 'unknown', fr

by = collections.Counter(); cnt = collections.Counter()
rows = []
for live, count, pcs in stacks:
    o, fr = owner(pcs)
    by[o] += live; cnt[o] += count
    rows.append((live, count, o, fr))
total = sum(by.values())
print(f'tracked live {total / 1048576:.1f} MB in {len(stacks)} stacks (top 3000 only)')
for o, b in by.most_common(40):
    print(f'{b / 1048576:8.2f} MB {cnt[o]:8d} allocs  {o}')
print()
for live, count, o, fr in rows[:top_n]:
    show = [f'{m}:{f[:70]}' for m, f in fr if not (LIBGLUE.match(m) or GLUE.match(f))][:9]
    print(f'{live / 1048576:7.2f} MB {count:6d}  [{o}]  ' + ' <- '.join(show))

if os.environ.get('GL_CALLERS'):
    print('\n--- GL driver bytes by first frames in the binary ---')
    g = collections.Counter(); gc = collections.Counter()
    for live, count, o, fr in rows:
        if not o.startswith(os.environ.get("GL_PREFIX", "gl:")):
            continue
        app = [f for m, f in fr if m.startswith('velo-launcher')]
        key = ' <- '.join(a[:60] for a in app[:int(os.environ.get('GL_CALLERS'))]) or '(no binary frame: ' + ' <- '.join(f'{m[:20]}:{f[:30]}' for m, f in fr[-4:]) + ')'
        g[key] += live; gc[key] += count
    for k, b in g.most_common(30):
        print(f'{b / 1048576:7.2f} MB {gc[k]:6d}  {k}')
