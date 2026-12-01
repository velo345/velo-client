#!/usr/bin/env python3
"""UI flows that send to the server: the Java launcher (virtual KWin) and the Rust launcher (offscreen) get the same
click / type script against the same fake internet, and what they send must be the same.

gate/flows/run.py [--rust-only] <flow> [flow ...]      flows are in flows.py

Both sides run in their own network namespace that holds only loopback; the fake server answers for api.velo-client.com,
sessionserver.mojang.com and the rest (gate/net/fake.py), so the real session handshake runs and nothing leaves the
machine. Homes are throwaway folders under ~/.cache/velo-rs-gate/app-flows. Diffed: every POST/PUT/DELETE (order,
method, path, query, headers, body) and, as information, the GETs the clicks cause.
"""
import difflib, json, os, re, shutil, subprocess, sys
from pathlib import Path

here = Path(__file__).resolve().parent
rs = here.parent.parent
net = here.parent / 'net'
work = Path(os.environ.get('VELO_GATE_FLOWS_WORK') or Path.home() / '.cache/velo-rs-gate/flows')   # VELO_GATE_FLOWS_WORK / _HOMES: a private copy of the work folders (parallel runs)
homes = Path(os.environ.get('VELO_GATE_FLOWS_HOMES') or Path.home() / '.cache/velo-rs-gate/app-flows')
resources = Path.home() / '.cache/velo-rs-gate/core/flow-resources'   # app/resources, but with the reference launcher's own bundled game jars
app = Path(os.environ.get('VELO_GATE_APP') or Path.home() / '.velo-client-dev/launcher-app/1.6.2.2')
jh = Path('/usr/lib/jvm/java-25-amazon-corretto')
sys.path.insert(0, str(here))
sys.path.insert(0, str(net))
import flows as fl  # noqa: E402
sys.path.insert(0, str(here.parent / 'lib'))
import refcache  # noqa: E402   (the Java side of a flow only runs when its input changed; VELO_GATE_NOCACHE=1 = always run)

NS = re.compile(r'\b1[6-9]\d{11}\b')
UUID = re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}')
BACKGROUND = re.compile(r'^POST api\.velo-client\.com/v1/(heartbeat|session/.*)$|^POST sessionserver')
MUTATING = re.compile(r'^(POST|PUT|DELETE|PATCH) ')


def norm(text):
    return UUID.sub('<uuid>', NS.sub('<ms>', text))


def build():
    classes = work / 'classes'
    cp = f"{app}/launcher.jar:{app}/gson-2.11.0.jar:{app}/webp-imageio-0.1.6.jar"
    fx = ':'.join(f'{app}/javafx-{m}-21.0.11-linux.jar' for m in ('base', 'graphics', 'controls', 'swing'))
    # the harness is compiled again only when its sources or the reference jars changed
    stamp = refcache.key_of(['j:', f'f:{rs}/gate/app/DumpLauncher.java', f'f:{here}/FlowDump.java'])
    if (classes / '.stamp').exists() and (classes / '.stamp').read_text() == stamp and (classes / 'FlowDump.class').exists():
        pass
    else:
        shutil.rmtree(classes, ignore_errors=True)
        subprocess.run([str(jh / 'bin/javac'), '-d', str(classes), '-cp', f'{cp}:{fx}', str(rs / 'gate/app/DumpLauncher.java'), str(here / 'FlowDump.java')], check=True, stderr=subprocess.DEVNULL)
        (classes / '.stamp').write_text(stamp)
    subprocess.run([str(here.parent / 'lib/cargo-fast'), 'build', '-q', '-p', 'velo-app'], cwd=rs, check=True,
                   env=dict(os.environ, CARGO_BUILD_JOBS='4', CARGO_INCREMENTAL='0', PATH=os.path.expanduser('~/.cargo/bin') + ':' + os.environ['PATH']))
    make_resources()
    subprocess.run([str(net / 'certs.sh'), str(work / 'certs'), str(jh)], check=True)
    return classes, cp, fx


def make_resources():
    """The Rust launcher reads `velo.resources` where Java reads its jar: the reference jar's game jars, the rest of the app's resources."""
    source = Path.home() / '.cache/velo-rs-gate/app/resources'
    gamejars = resources / 'gamejars'
    stamp = gamejars / f'.from-{app.name}'
    if stamp.exists():
        return
    shutil.rmtree(resources, ignore_errors=True)
    gamejars.mkdir(parents=True)
    for part in source.iterdir():
        if part.name != 'gamejars':
            (resources / part.name).symlink_to(part)
    import zipfile
    prefix = 'net/veloclient/launcher/gamejars/'
    with zipfile.ZipFile(app / 'launcher.jar') as jar:
        for entry in jar.namelist():
            if entry.startswith(prefix) and not entry.endswith('/') and entry[len(prefix):] in ('1.21.11.jar', '1.8.9.jar', 'build.properties'):
                (gamejars / entry[len(prefix):]).write_bytes(jar.read(entry))
    stamp.write_text('')


def seed_home(side, flow):
    home = homes / f'home-{side}'
    subprocess.run([str(rs / 'gate/app/fixtures.py'), str(home)], check=True, stdout=subprocess.DEVNULL)
    root = home / '.velo-client-dev'
    for rel, content in flow.get('seed', {}).items():
        p = root / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(content, bytes):
            p.write_bytes(content)
        else:
            p.write_text(content if isinstance(content, str) else json.dumps(content))
    return home


def server_preamble(flow, log):
    """Shell lines that run inside the side's namespace: loopback up, the fake hosts, the fake server."""
    certs = work / 'certs'
    rules = work / 'rules.json'
    rules.write_text(json.dumps(dict(http=flow['http'])))
    ready = work / 'ready.txt'
    return f"""set -e
ip link set lo up
mount --bind {certs}/hosts /etc/hosts
mount --bind {certs}/resolv.conf /etc/resolv.conf
: > {ready}
python3 {net}/fake.py {rules} {log} {certs}/server.pem {certs}/server.key > {ready} &
fake=$!
for i in $(seq 100); do grep -q ready {ready} && break; sleep 0.1; done
set +e
"""


TEXTS = {}


def collect_texts(side, name, out):
    """The texts every step left in dialogs and popups (paths 'o...' of the step's box dump), per step name."""
    steps = {}
    for f in sorted(out.glob('*.json')):
        try:
            nodes = json.loads(f.read_text())
        except ValueError:
            continue
        steps[f.stem] = sorted({re.sub(r'connection to ([a-z0-9-]+\.)+(com|net|org|io|gg) was lost', 'connection to the download server was lost', n['text']) for n in nodes if str(n.get('p', '')).startswith('o') and n.get('t') != 'Button' and (n.get('text') or '').strip()})   # Java's dump skips a control's own parts: the buttons of a dialog's button bar are not in it
    TEXTS[(side, name)] = steps


def java_cache_files(name):
    return [work / f'java-{name}.requests', work / f'java-{name}.log', work / f'java-{name}.texts.json', work / f'java-{name}.tree.json']


def java_cache_key(name, flow):
    flow_text = json.dumps({k: v for k, v in flow.items() if k not in ('rust_args', 'rust_has', 'texts')}, sort_keys=True, default=repr)
    return refcache.key_of(['j:', 't:', f's:flow|{name}|{flow_text}', f'f:{rs}/gate/app/DumpLauncher.java', f'f:{here}/FlowDump.java', f'f:{rs}/gate/app/fixtures.py',
                            f'f:{net}/fake.py', f's:{os.environ.get("FLOW_KEEP", "")}'])


def run_java(name, flow, classes, cp, fx):
    key = None if os.environ.get('FLOW_KEEP') else java_cache_key(name, flow)
    if key and refcache.fetch(key, [str(p) for p in java_cache_files(name)]) == 0:
        TEXTS[('java', name)] = json.loads((work / f'java-{name}.texts.json').read_text())
        return work / f'java-{name}.requests'
    home = seed_home('java', flow)
    out = work / f'java-{name}'
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    log = work / f'java-{name}.requests'
    log.write_text('')
    script = work / f'{name}.script'
    script.write_text('\n'.join(flow['script']) + '\n')
    certs = work / 'certs'
    mods = ':'.join(f'{app}/javafx-{m}-21.0.11-linux.jar' for m in ('base', 'graphics', 'controls', 'swing'))
    inner = work / 'java-inner.sh'
    inner.write_text('#!/bin/bash\nexec unshare -rnm bash -c ' + shlex_quote(
        server_preamble(flow, log) + f"""timeout 240 {jh}/bin/java -Duser.home={home} -Djavax.net.ssl.trustStore={certs}/truststore.p12 -Djavax.net.ssl.trustStorePassword=gatepass -Djavax.net.ssl.trustStoreType=PKCS12 \
 -Dvelo.launcherTour={out} -Dvelo.launcherTourOnly=01-home -Dvelo.flowScript={script} -Dvelo.launcherTourStay=150 {' '.join(flow.get('java_args', []))} \
 --module-path {mods} --add-modules javafx.controls,javafx.graphics,javafx.swing --enable-native-access=ALL-UNNAMED \
 --add-exports=javafx.graphics/com.sun.javafx.stage=ALL-UNNAMED --add-exports=javafx.graphics/com.sun.glass.ui=ALL-UNNAMED --add-opens=javafx.graphics/com.sun.javafx.tk.quantum=ALL-UNNAMED \
 -Xmx768m -XX:ErrorFile={work}/hs_err_pid%p.log -cp {classes}:{cp} FlowDump > {work}/java-{name}.log 2>&1
code=$?
kill $fake 2>/dev/null
exit $code
"""))
    inner.chmod(0o755)
    env = {k: v for k, v in os.environ.items() if k not in ('DISPLAY', 'WAYLAND_DISPLAY', 'DBUS_SESSION_BUS_ADDRESS')}
    done = subprocess.run(['flock', '/tmp/velo-gui.lock', 'dbus-run-session', '--', 'kwin_wayland', '--virtual', '--xwayland', '--no-lockscreen', '--width', '1920',
                           '--height', '1080', '--exit-with-session', str(inner)], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=400)
    subprocess.run([os.path.expanduser('~/.cache/velo-bench/bench/cleanup.sh')], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    collect_texts('java', name, out)
    (work / f'java-{name}.texts.json').write_text(json.dumps(TEXTS[('java', name)]))
    (work / f'java-{name}.tree.json').write_text(json.dumps(tree(home, flow.get('tree', ('instances',)))))
    if not os.environ.get('FLOW_KEEP'):
        shutil.rmtree(out, ignore_errors=True)
    if key and done.returncode == 0 and not misses(name, 'java'):
        refcache.store(key, [str(p) for p in java_cache_files(name)])
    return log


def shlex_quote(s):
    import shlex
    return shlex.quote(s)


def run_rust(name, flow, keep=False):
    home = seed_home('rust', flow)
    out = work / f'rust-{name}'
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    log = work / f'rust-{name}.requests'
    log.write_text('')
    script = work / f'{name}.script'
    script.write_text('\n'.join(flow['script']) + '\n')
    certs = work / 'certs'
    runtime = work / 'runtime'
    runtime.mkdir(exist_ok=True)
    binary = rs / 'target/debug/velo-launcher'
    cmd = server_preamble(flow, log) + f"""timeout 300 {binary} -Dvelo.gateTour={out} -Dvelo.gateSteps=01-home -Dvelo.gateScript={script} -Dvelo.launcherTour={out} -Dvelo.dev=true -Dvelo.flows=true -Dvelo.resources={resources} {' '.join(flow.get('rust_args', []))} > {work}/rust-{name}.log 2>&1
code=$?
kill $fake 2>/dev/null
exit $code
"""
    env = dict(HOME=str(home), PATH='/usr/bin:/bin', LANG='C.UTF-8', XDG_RUNTIME_DIR=str(runtime), JAVA_HOME=str(jh), GATE_CA=str(certs / 'ca.pem'), RUST_BACKTRACE='1')
    done = subprocess.run(['unshare', '-rnm', 'bash', '-c', cmd], env=env, timeout=400)
    collect_texts('rust', name, out)
    if not keep:
        shutil.rmtree(out, ignore_errors=True)
    return log, done.returncode


def tree(home, roots=('instances',)):
    """What a flow left on disk: every file under the profiles, as normalised text or a hash, by relative path."""
    out = {}
    base = home / '.velo-client-dev'
    for root in roots:
        for path in sorted((base / root).rglob('*')) if (base / root).exists() else []:
            if not path.is_file() or path.suffix in ('.log', '.lock') or 'crash-reports' in path.parts:
                continue
            data = path.read_bytes()
            try:
                text = norm(data.decode())
                if len(text) > 300:
                    text = 'text sha1 ' + __import__('hashlib').sha1(text.encode()).hexdigest()
            except UnicodeDecodeError:
                text = 'binary sha1 ' + __import__('hashlib').sha1(data).hexdigest()
            out[norm(str(path.relative_to(base)))] = text
    return out


def requests(log):
    entries = []
    for line in log.read_text().split('\n'):
        if line:
            e = json.loads(line)
            entries.append(e)
    return entries


def show(e):
    text = norm(e['request'])
    headers = {k: v for k, v in e.get('headers', {}).items() if k != 'content-length'}   # the length follows the body
    body = norm(e.get('body', ''))
    return text, json.dumps(headers, sort_keys=True), body


MISSES = re.compile(r'gate script: nothing matches[^\n]*|flow: no text field[^\n]*|\bException\b[^\n]*|panicked at[^\n]*')


def misses(name, side):
    """Steps that found nothing to press / type into, and exceptions: a flow that did nothing must not pass as 'same'."""
    path = work / f'{side}-{name}.log'
    return sorted({m.group(0)[:120] for m in MISSES.finditer(path.read_text(errors='replace'))}) if path.exists() else []


def collapse(entries, pattern):
    """Runs of identical lines that match `pattern` become one: how often a start-up rebuild of Home asks the server for the party members' looks is timing."""
    out = []
    for e in entries:
        if out and out[-1] == e and pattern and re.search(pattern, e):
            continue
        out.append(e)
    return out


def diff(title, a, b):
    lines = list(difflib.unified_diff(a, b, 'java', 'rust', lineterm='', n=1))
    if lines:
        print(f'  DIFFERENT {title}:')
        for line in lines[:60]:
            print('    ' + line[:500])
    return not lines


def main():
    args = sys.argv[1:]
    rust_only = '--rust-only' in args
    names = [a for a in args if not a.startswith('--')] or list(fl.FLOWS)
    work.mkdir(parents=True, exist_ok=True)
    homes.mkdir(parents=True, exist_ok=True)
    classes, cp, fx = (None, None, None) if '--compare-only' in args else build()
    bad = 0
    for name in names:
        flow = fl.FLOWS[name]
        flow['http'] = flow.get('http') or fl.BASE_RULES
        if '--compare-only' in args:
            jlog, rlog, code = work / f'java-{name}.requests', work / f'rust-{name}.requests', 0
        else:
            jlog = None if rust_only else run_java(name, flow, classes, cp, fx)
            rlog, code = run_rust(name, flow, rust_only)
        rtree = tree(homes / 'home-rust', flow.get('tree', ('instances',)))
        rreq = requests(rlog)
        rmut = [show(e) for e in rreq if MUTATING.match(e['request']) and (flow.get('keep_background') or not BACKGROUND.match(e['request']))]
        if jlog is None:
            print(f'{name}: rust sent {len(rmut)} mutating requests (exit {code})')
            for r in rmut:
                print('   ', r[0], r[2][:200])
            continue
        jtree_file = work / f'java-{name}.tree.json'
        jtree = json.loads(jtree_file.read_text()) if jtree_file.exists() else tree(homes / 'home-java', flow.get('tree', ('instances',)))
        jreq = requests(jlog)
        jmut = [show(e) for e in jreq if MUTATING.match(e['request']) and (flow.get('keep_background') or not BACKGROUND.match(e['request']))]
        dedupe = flow.get('dedupe')
        if flow.get('ignore_requests'):    # quit-time requests the gate's Rust run never reaches (documented in the parity doc)
            jmut = [m for m in jmut if not re.search(flow['ignore_requests'], m[0])]
            rmut = [m for m in rmut if not re.search(flow['ignore_requests'], m[0])]
        ok = diff('mutating requests', collapse([f'{m[0]} {m[2]}' for m in jmut], dedupe), collapse([f'{m[0]} {m[2]}' for m in rmut], dedupe))
        ok = diff('mutating request headers', collapse([f'{m[0]} {m[1]}' for m in jmut], dedupe), collapse([f'{m[0]} {m[1]}' for m in rmut], dedupe)) and ok
        jget = sorted({norm(e['request']) for e in jreq if e['request'].startswith('GET ')})
        rget = sorted({norm(e['request']) for e in rreq if e['request'].startswith('GET ')})
        diff('GET paths (information)', jget, rget)
        seed_tree = tree(seed_home('seed', flow), flow.get('tree', ('instances',)))
        skip = flow.get('tree_ignore')
        if skip:
            # files whose Java record is timing-dependent (Java bug, see the parity doc): left out of both sides, Rust's own is checked below
            jtree = {k: v for k, v in jtree.items() if not re.search(skip, k)}
            rtree = {k: v for k, v in rtree.items() if not re.search(skip, k)}
        changed = sorted(set(jtree) | set(rtree))
        ok = diff('files left behind (new or changed against the start)', [f'{f}: {jtree.get(f, "(gone)")}' for f in changed if jtree.get(f) != seed_tree.get(f)],
                  [f'{f}: {rtree.get(f, "(gone)")}' for f in changed if rtree.get(f) != seed_tree.get(f)]) and ok
        for key, wanted in flow.get('rust_has', {}).items():
            got = (homes / 'home-rust' / '.velo-client-dev' / key)
            body = got.read_text() if got.exists() else ''
            lacking = [w for w in wanted if w not in body]
            if lacking:
                print(f'  RUST FILE {key} lacks {lacking}')
                ok = False
        nfiles = len([f for f in changed if jtree.get(f) != seed_tree.get(f)])
        for step in flow.get('texts', ()):
            jt, rt = TEXTS.get(('java', name), {}).get(step), TEXTS.get(('rust', name), {}).get(step)
            if jt is None or rt is None:
                print(f'  TEXTS {step}: no dump (java {jt is not None}, rust {rt is not None})')
                ok = False
            else:
                ok = diff(f'dialog texts after step {step} ({len(jt)} java / {len(rt)} rust)', jt, rt) and ok
        for side in ('java', 'rust'):
            found = [m for m in misses(name, side) if not any(k in m for k in flow.get('allow_log', ()))]
            if found:
                print(f'  {side.upper()} LOG PROBLEMS: ' + ' | '.join(found[:6]))
                ok = False
        ok = ok and code == 0 and (len(jmut) > 0 or flow.get('tree_only'))
        print(f'{"same" if ok else "FAILED"}: {name}  ({len(jmut)} java / {len(rmut)} rust mutating requests, {nfiles} files changed on both sides, rust exit {code})')
        bad += not ok
    sys.exit(1 if bad else 0)


main()
