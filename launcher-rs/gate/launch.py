#!/usr/bin/env python3
"""Play on the same test profile with the Java launcher and with velo-core, and compare the game command.

gate/launch.py <launcher-app dir> <java home> <throwaway home> [case ...]
The throwaway home keeps the downloaded game files between runs. No display is passed on, so no window can open.
"""
import json, os, subprocess, sys, zipfile
from pathlib import Path

here = Path(__file__).resolve().parent
app, java_home, home = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
only = sys.argv[4:]
work = home / 'gate'
work.mkdir(parents=True, exist_ok=True)

# one folder per reference build: files of an older build (a stale `.vulkan` marker) made the two sides disagree
resources = Path(os.environ['VELO_LAUNCH_RESOURCES']) if os.environ.get('VELO_LAUNCH_RESOURCES') else work / f'resources-{app.name}'
with zipfile.ZipFile(app / 'launcher.jar') as jar:
    for name in jar.namelist():
        for folder in ('gamejars', 'modconfig'):
            prefix = f'net/veloclient/launcher/{folder}/'
            if name.startswith(prefix) and not name.endswith('/'):
                target = resources / folder / name[len(prefix):]
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(jar.read(name))
    version = dict(l.split('=', 1) for l in jar.read('net/veloclient/launcher/version.properties').decode().split())
dev = version.get('dev') == 'true'
root = home / ('.velo-client-dev' if dev else '.velo-client')
(root / 'config').mkdir(parents=True, exist_ok=True)
settings = root / 'config' / 'launcher-settings.json'
if not settings.exists():
    settings.write_text(json.dumps({'memoryMode': 'FIXED', 'fixedMemoryMb': 4096}))

gson = next(app.glob('gson-*.jar'))
classpath = f'{app}/launcher.jar:{gson}:{app}/webp-imageio-0.1.6.jar'
javafx = ':'.join(str(p) for p in app.glob('javafx-*.jar'))
classes = work / 'classes'
# The reference jar can be built from an older tree than the one Rust is ported from: the launch package comes from the
# source tree, and both sides get the marker of a Velo jar that brings its own Vulkan renderer (1.21.11).
sources = sorted((here.parent.parent / 'launcher/src/main/java/net/veloclient/launcher/launch').glob('*.java'))
subprocess.run([str(java_home / 'bin/javac'), '-nowarn', '-d', str(classes), '-cp', f'{classpath}:{javafx}', str(here / 'Launch.java'), *map(str, sources)],
               check=True)
# VELO_LAUNCH_NO_VULKAN_MARKER=1: a build without it (1.21.11 through VulkanMod or OpenGL)
for marker in (classes / 'net/veloclient/launcher/gamejars/1.21.11.vulkan', resources / 'gamejars/1.21.11.vulkan'):
    if os.environ.get('VELO_LAUNCH_NO_VULKAN_MARKER'):
        marker.unlink(missing_ok=True)
        continue
    marker.parent.mkdir(parents=True, exist_ok=True)
    marker.write_text('1')
subprocess.run([str(here / 'lib/cargo-fast'), 'build', '-q', '--release', '-p', 'velo-core', '--example', 'launch'],
               check=True, cwd=here.parent)
rust = here.parent / 'target/release/examples/launch'
env = {k: v for k, v in os.environ.items() if k not in ('DISPLAY', 'WAYLAND_DISPLAY', 'HOME', 'mesa_glthread')
       and not k.startswith(('__GL_', 'MESA_'))}
env['HOME'] = str(home)

CASES = {
    '1.21.11': ['1.21.11'], '26.2': ['26.2'], '1.8.9': ['1.8.9'], '1.21.1': ['1.21.1'], '1.21.10': ['1.21.10'],
    '26.1': ['26.1'], '26.3': ['26.3'], '1.9.4': ['1.9.4'],
    '26.2-server': ['26.2', '--server', 'mc.example.net:25566'],
    '1.8.9-server': ['1.8.9', '--server', 'mc.example.net'],
    '1.21.11-jvm': ['1.21.11', '--jvm', '-Dfoo=bar -d64 -XX:MaxPermSize=1g -Xss4M'],
}


def wrapped(cmd):
    """VELO_LAUNCH_MEMINFO=<file>: both sides read this /proc/meminfo, so the memory plan (ZGC only where the PC has room right
    now) does not depend on what else runs while the gate does."""
    fake = os.environ.get('VELO_LAUNCH_MEMINFO')
    return ['bwrap', '--dev-bind', '/', '/', '--ro-bind', fake, '/proc/meminfo', *cmd] if fake else cmd


def java(case):
    mc, *rest = CASES[case]
    cmd = [str(java_home / 'bin/java'), f'-Duser.home={home}', '--module-path', javafx, '--add-modules', 'javafx.graphics',
           '-cp', f'{classes}:{classpath}', 'Launch', mc, f'gate-{case}', *rest]
    done = subprocess.run(wrapped(cmd), env=env, capture_output=True, text=True, timeout=1200)
    lines = {l.split(' ', 1)[0]: l.split(' ', 1)[1] for l in done.stdout.splitlines() if l.startswith(('[id]', '[command]'))}
    if '[command]' not in lines:
        raise RuntimeError('java: ' + (done.stderr or done.stdout)[-1500:])
    return lines['[id]'], json.loads(lines['[command]'])


def velo(case, instance):
    mc, *rest = CASES[case]
    cmd = [str(rust), str(resources), str(java_home), instance, '--version', version['version']]
    if dev:
        cmd.append('--dev')
    if '--server' in rest:
        cmd += ['--server', rest[rest.index('--server') + 1]]
    done = subprocess.run(wrapped(cmd), env=env, capture_output=True, text=True, timeout=1200)
    if done.returncode:
        raise RuntimeError('rust: ' + done.stderr[-1500:])
    return json.loads(done.stdout.strip().splitlines()[-1])


failed = 0
for case in CASES:
    if only and case not in only:
        continue
    try:
        instance, _ = java(case)          # first Play: both then see an installed profile
        ours = velo(case, instance)
        _, theirs = java(case)
    except Exception as e:
        failed += 1
        print(f'ERROR {case}: {e}')
        continue
    # intended difference (GAPS.md C, "Reserve memory up front"): Rust may raise -Xms where the PC has room. Accepted only when
    # Rust says it raised it, and only that one argument in the same place
    note = ''
    raised = ours.get('reservedXms')
    if raised:
        mine = [i for i, a in enumerate(ours['args']) if a.startswith('-Xms')]
        java_xms = [i for i, a in enumerate(theirs['args']) if a.startswith('-Xms')]
        if mine == java_xms and len(mine) == 1 and ours['args'][mine[0]] == f'-Xms{raised}m':
            note = f' (heap floor raised on purpose: {ours["args"][mine[0]]} vs Java {theirs["args"][mine[0]]})'
            ours['args'][mine[0]] = theirs['args'][mine[0]]
    differences = [k for k in ('program', 'args', 'cwd', 'env') if ours[k] != theirs[k]]
    if differences:
        failed += 1
        print(f'DIFFERENT {case}: {differences}')
        for k in differences:
            if k == 'args':
                a, b = theirs[k], ours[k]
                print('  only java:', [x[:160] for x in a if x not in b][:8])
                print('  only rust:', [x[:160] for x in b if x not in a][:8])
                if sorted(a) == sorted(b):
                    i = next(i for i, (x, y) in enumerate(zip(a, b)) if x != y)
                    print('  order differs at', i, a[i][:80], '|', b[i][:80])
            else:
                print('  java:', str(theirs[k])[:300], '\n  rust:', str(ours[k])[:300])
    else:
        print(f'same {case}: {len(ours["args"])} arguments{note}')
print('failed:', failed)
sys.exit(1 if failed else 0)
