#!/usr/bin/env python3
"""Java launcher classes and velo-net make the same calls against a fake internet; the requests they send, what they
print and the files they write must be the same.

gate/net/run.py [scenario ...]

Everything happens in a network namespace that holds only loopback: the fake servers answer for the real host names
(hosts file), so nothing can reach Microsoft, Mojang or Velo. Tokens are made up; the home is a throwaway folder.
"""
import difflib, json, os, re, shutil, subprocess, sys
from pathlib import Path

here = Path(__file__).resolve().parent
rs = here.parent.parent
work = Path(os.environ.get('VELO_GATE_NET_WORK') or Path.home() / '.cache/velo-rs-gate/net')
app = Path(os.environ.get('VELO_GATE_APP') or Path.home() / '.velo-client-dev/launcher-app/1.6.2.2')
java_home = Path('/usr/lib/jvm/java-25-amazon-corretto')
home = work / 'home'
sys.path.insert(0, str(here))
import scenarios as sc  # noqa: E402
sys.path.insert(0, str(here.parent / 'lib'))
import refcache  # noqa: E402   (the Java side of a scenario only runs when its input changed; VELO_GATE_NOCACHE=1 = always run)

SORTED_OUT = {'skins', 'social', 'store', 'clientimport'}
TIMEOUT = {'social_errors': 120, 'auth': 120, 'auth_errors': 240, 'relaunch': 120}
JEXC = re.compile(r'(?<=: )java\.[a-z.]*\w*(Exception|Error): ')
SECRET = re.compile(r'fake-mc-token|fake-refresh|fake-session|mc-dev|mc-ref|rt=1|ABCD-EFGH|\b123456\b|fake-party-token|fresh-token|Bearer')
NS = re.compile(r'\b1[6-9]\d{11}\b')
UUID = re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}')


HASHES = re.compile(r'(\\"hashes\\":\[)([^\]]*)(\])')


def norm(text):
    # Java walks a HashMap for the hashes it sends to Modrinth, Rust a different one: same set, any order
    text = HASHES.sub(lambda m: m.group(1) + ','.join(sorted(m.group(2).split(','))) + m.group(3), text)
    text = re.sub(r'(Mods) \d+( / \d+  ·)', r'\1 N\2', text)   # which jar is n-th follows each side's own hash order
    return UUID.sub('<uuid>', NS.sub('<ms>', text))


def build():
    classes = work / 'classes'
    cp = f"{here}/stub:{app}/launcher.jar:{app}/gson-2.11.0.jar:" + ':'.join(str(p) for p in sorted(app.glob('javafx-*.jar')))
    stamp = refcache.key_of(['j:', f'f:{here}/stub', f'f:{here}/Net.java'])
    if not ((classes / '.stamp').exists() and (classes / '.stamp').read_text() == stamp and (classes / 'Net.class').exists()):
        shutil.rmtree(classes, ignore_errors=True)
        subprocess.run([str(java_home / 'bin/javac'), '-d', str(classes), '-cp', cp, str(here / 'stub/javafx/application/Platform.java'),
                        str(here / 'Net.java')], check=True)
        (classes / '.stamp').write_text(stamp)
    subprocess.run([str(here.parent / 'lib/cargo-fast'), 'build', '-q', '-p', 'velo-net', '--features', 'gate-ca', '--example', 'net_gate'],
                   check=True, cwd=rs, env=dict(os.environ, CARGO_BUILD_JOBS='4'))
    subprocess.run([str(here / 'certs.sh'), str(work / 'certs'), str(java_home)], check=True)
    return classes, cp


def seed(spec):
    shutil.rmtree(home, ignore_errors=True)
    home.mkdir(parents=True)
    root = home / '.velo-client-dev'
    now = subprocess.run(['date', '+%s%3N'], capture_output=True, text=True).stdout.strip()
    for rel, content in spec.get('seed', {}).items():
        path = home / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content.replace('@NOW@', now).replace('@ROOT@', str(root)))
    for name in spec.get('clips', []):
        clip = home / 'clips' / name
        clip.parent.mkdir(parents=True, exist_ok=True)
        made = work / name
        if not made.exists():
            subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-f', 'lavfi', '-i', 'testsrc=size=320x240:rate=30:duration=1.5',
                            '-pix_fmt', 'yuv420p', str(made)], check=True)
        shutil.copy(made, clip)
        shutil.copy(made, clip.with_suffix('.jpg'))


def run_side(side, name, spec, classes, cp, extra):
    seed(spec)
    certs = work / 'certs'
    log = work / f'{side}-{name}.requests'
    log.write_text('')
    rules = work / f'{name}.rules.json'
    rules.write_text(json.dumps(spec))
    props = spec.get('args', [])
    if side == 'java':
        trust = [f'-Djavax.net.ssl.trustStore={certs}/truststore.p12', '-Djavax.net.ssl.trustStorePassword=gatepass',
                 '-Djavax.net.ssl.trustStoreType=PKCS12']
        command = [str(java_home / 'bin/java'), f'-Duser.home={home}', '-Dstdout.encoding=UTF-8', '-Dfile.encoding=UTF-8', *trust, *props,
                   '-cp', f'{classes}:{cp}', 'Net', name, *extra]
    else:
        command = [str(rs / 'target/debug/examples/net_gate'), name, str(work / 'resources'), str(java_home), *extra, *props]
    (work / 'resources').mkdir(exist_ok=True)
    script = f"""set -e
cd {work}
ip link set lo up
mount --bind {certs}/hosts /etc/hosts
mount --bind {certs}/resolv.conf /etc/resolv.conf
python3 {here}/fake.py {rules} {log} {certs}/server.pem {certs}/server.key > {work}/ready.txt &
fake=$!
for i in $(seq 100); do grep -q ready {work}/ready.txt && break; sleep 0.1; done
set +e
"$@" > {work}/{side}-{name}.out 2> {work}/{side}-{name}.err
code=$?
kill $fake 2>/dev/null
exit $code
"""
    env = {k: v for k, v in os.environ.items() if k not in ('DISPLAY', 'WAYLAND_DISPLAY', 'DBUS_SESSION_BUS_ADDRESS')}
    env.update(HOME=str(home), GATE_CA=str(certs / 'ca.pem'), LANG='C.UTF-8')
    done = subprocess.run(['unshare', '-rnm', 'bash', '-c', script, 'x', *command], env=env, timeout=TIMEOUT.get(name, 90),
                          capture_output=True, text=True)
    out = (work / f'{side}-{name}.out').read_text()
    logs = sorted(norm(JEXC.sub('', l)) for l in (out + (work / f'{side}-{name}.err').read_text()).split('\n') if l.startswith(('[INFO] ', '[WARN] ')))
    for stream in (out.split('\n'), (work / f'{side}-{name}.err').read_text().split('\n')):
        for l in stream:
            if l.startswith(('[INFO] ', '[WARN] ')) and SECRET.search(l):
                print(f'  SECRET in a log line of {side}: {l[:120]}')
                logs.append('SECRET')
    requests = [norm(l) for l in log.read_text().split('\n') if l]
    return done.returncode, out, requests, snapshot(), logs


def cached_java(name, spec, classes, cp, extra):
    """run_side('java', ...) or, when nothing it depends on changed, what the last run of it gave (gate/lib/refcache.py)."""
    key = refcache.key_of(['j:', 't:', f's:net-java|{name}|{json.dumps(spec, sort_keys=True, default=repr)}|{extra}', f'f:{here}/Net.java', f'f:{here}/stub',
                           f'f:{here}/fake.py'] + [f'f:{p}' for p in extra if os.path.exists(p)])
    cache_file = work / f'java-{name}.result.json'
    if refcache.fetch(key, [str(cache_file)]) == 0:
        code, out, requests, files, logs = json.loads(cache_file.read_text())
        return code, out, requests, files, logs
    result = run_side('java', name, spec, classes, cp, extra)
    if result[0] == 0:
        cache_file.write_text(json.dumps(result))
        refcache.store(key, [str(cache_file)])
    return result


def snapshot():
    files = {}
    for path in sorted(home.rglob('*')):
        rel = path.relative_to(home)
        # verified-files.tsv: Java saves that cache only after a game launch, Rust also after an import (a speed-up, nothing visible)
        if not path.is_file() or rel.parts[0] in ('.java', '.cache', '.local', '.openjfx') or 'tools' in rel.parts or path.name == 'verified-files.tsv':
            continue
        data = path.read_bytes()
        try:
            text = norm(data.decode())
        except UnicodeDecodeError:
            text = 'binary ' + str(len(data))
        files[norm(str(rel))] = text
    return files


def diff(title, a, b):
    lines = list(difflib.unified_diff(a, b, 'java', 'rust', lineterm='', n=1))
    if lines:
        print(f'  DIFFERENT {title}:')
        for line in lines[:40]:
            print('    ' + line[:400])
    return not lines


def main():
    names = sys.argv[1:] or [*sc.scenarios(), 'motd']
    work.mkdir(parents=True, exist_ok=True)
    classes, cp = build()
    specs = sc.scenarios()
    extra_for = {}
    motds = work / 'motds.txt'
    motds.write_text('\n'.join(sc.MOTDS) + '\n')
    extra_for['motd'] = [str(motds)]
    specs['motd'] = dict(http=[])
    failed = 0
    for name in names:
        spec = specs[name]
        results = {}
        for side in ('java', 'rust'):
            try:
                results[side] = cached_java(name, spec, classes, cp, extra_for.get(name, [])) if side == 'java' else run_side(side, name, spec, classes, cp, extra_for.get(name, []))
            except subprocess.TimeoutExpired:
                results[side] = (-1, 'TIMEOUT', [], {}, [])
        (jc, jo, jr, jf, jlog), (rc, ro, rr, rf, rlog) = results['java'], results['rust']
        jl, rl = [l for l in norm(jo).split('\n') if not l.startswith('[INFO] ')], [l for l in norm(ro).split('\n') if not l.startswith('[INFO] ')]
        ordered = name in SORTED_OUT
        if ordered:
            jl.sort(), rl.sort()
        if spec.get('unordered'):
            jr.sort(), rr.sort()
        files = sorted(set(jf) | set(rf))
        same = [diff('output', jl, rl), diff('log lines', jlog, rlog), diff('requests', jr, rr),
                diff('files', [f'{f}\n{jf.get(f)}' for f in files if jf.get(f) != rf.get(f)] and [f'{f}: {jf.get(f)!r}' for f in files if jf.get(f) != rf.get(f)],
                     [f'{f}: {rf.get(f)!r}' for f in files if jf.get(f) != rf.get(f)])]
        ok = all(same) and jc == 0 and rc == 0 and (len(jr) > 0 or name in ('accounts', 'baseurl', 'motd', 'store_demo'))
        print(f'{"same" if ok else "FAILED"}: {name}  (exit {jc}/{rc}, {len(jl)} lines, {len(jr)} requests, {len(jf)} files)')
        if not ok:
            failed += 1
            if jc or rc:
                print('   java stderr:', (work / f'java-{name}.err').read_text()[-600:])
                print('   rust stderr:', (work / f'rust-{name}.err').read_text()[-600:])
    print(f'{len(names) - failed} of {len(names)} scenarios the same')
    sys.exit(1 if failed else 0)


main()
