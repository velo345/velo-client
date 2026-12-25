#!/usr/bin/env python3
"""Velo Shaders: writes the 26.3 copies of the post shaders and velo_* includes from the 26.2 pack.

26.3 compiles post shaders to SPIR-V through its own preprocessor: #include instead of #moj_import, explicit
in/out locations, the separate-shader-objects extension, and include guards instead of a #version line in includes.
Everything else is the same GLSL. Core shaders (terrain/entity/sky/particle) and globals.glsl differ for real and are
not touched. Usage: tools/shaders/sync_26_3.py [--check]
"""
import os, re, sys
ROOT = os.path.join(os.path.dirname(__file__), '..', '..', 'src', 'client', 'resources', 'resourcepacks')
SRC = os.path.join(ROOT, 'velo_shaders_26_2', 'assets', 'minecraft')
DST = os.path.join(ROOT, 'velo_shaders_26_3', 'assets', 'minecraft')

def post(text):
    lines = text.split('\n')
    out = [lines[0], '#extension GL_ARB_separate_shader_objects : require']
    for l in lines[1:]:
        l = re.sub(r'^#moj_import ', '#include ', l)
        if l == 'in vec2 texCoord;':
            l = 'layout(location = 0) in vec2 texCoord;'
        if l == 'out vec4 fragColor;':
            l = 'layout(location = 0) out vec4 fragColor;'
        out.append(l)
    return '\n'.join(out)

def include(name, text):
    guard = 'VELO_' + name.upper().replace('.', '_')
    lines = text.split('\n')
    assert lines[0].startswith('#version'), name
    body = '\n'.join(lines[1:]).rstrip('\n')
    return '#ifndef %s\n#define %s%s\n\n#endif\n' % (guard, guard, '\n' + body if body else '')

check = '--check' in sys.argv
changed = []
for sub, conv in (('shaders/post', lambda n, t: post(t)), ('shaders/include', include)):
    for n in sorted(os.listdir(os.path.join(SRC, sub))):
        if sub.endswith('include') and not n.startswith('velo_'):
            continue
        src = open(os.path.join(SRC, sub, n)).read()
        new = conv(n, src)
        dst = os.path.join(DST, sub, n)
        old = open(dst).read() if os.path.exists(dst) else None
        if old != new:
            changed.append(os.path.join(sub, n))
            if not check:
                open(dst, 'w').write(new)
for n in sorted(os.listdir(os.path.join(SRC, 'post_effect'))):
    src = open(os.path.join(SRC, 'post_effect', n)).read()
    dst = os.path.join(DST, 'post_effect', n)
    if not os.path.exists(dst) or open(dst).read() != src:
        changed.append('post_effect/' + n)
        if not check:
            open(dst, 'w').write(src)
print(('would change: ' if check else 'updated: ') + (', '.join(changed) if changed else 'nothing'))
