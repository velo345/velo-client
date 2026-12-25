#!/usr/bin/env python3
"""Determinism gate: run each script through the Java arcade (in a virtual KWin) and the Rust arcade and compare the
state after every tick.

usage: game.py [scenario ...]     (default: all scenarios of scripts.py)
"""
import os, subprocess, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
W = Path.home() / ".cache/velo-rs-gate/world"
sys.path.insert(0, str(HERE))
import scripts  # noqa: E402

# VELO_GATE_REUSE=1: keep the Java output of scenarios whose script did not change, run only Rust (Java is the slow side)
REUSE = os.environ.get("VELO_GATE_REUSE") == "1"
names = sys.argv[1:] or list(scripts.SCENARIOS)
# the guest's script is made from what the Java host sent, so it runs after the others
GUEST_LAST = "coop_guest" in names and len(names) > 1
if GUEST_LAST:
    names.remove("coop_guest")
# VELO_GATE_INTRINSICS=1 runs the Java side like the shipping launcher (own folder, so the two references don't mix)
RUN = "run-shipping" if os.environ.get("VELO_GATE_INTRINSICS") == "1" else "run"
if RUN == "run-shipping":
    os.environ.setdefault("JAVA_EXTRA", "-XX:TieredStopAtLevel=1")
(W / RUN).mkdir(parents=True, exist_ok=True)
inner = W / "game-inner.sh"
lines = ["#!/bin/bash"]
for n in names:
    d = W / RUN / n
    d.mkdir(parents=True, exist_ok=True)
    text = "\n".join(scripts.SCENARIOS[n]()) + "\n"
    if REUSE and (d / "java.txt").exists() and (d / "script.txt").exists() and (d / "script.txt").read_text() == text:
        continue
    for old in d.glob("*"):
        if old.is_file():
            old.unlink()
    (d / "script.txt").write_text(text)
    prefix = ""
    if "\nsocial " in "\n" + text:
        # a party scenario runs like a real launcher (the tour never joins one), from an empty save
        prefix = f"rm -f {W}/home/.velo-client-dev/arcade.json {W}/home/.velo-client/arcade.json; VELO_GATE_NOTOUR=1 "
    lines.append(f"{prefix}{HERE}/run-java.sh net.veloclient.launcher.sandbox.GameGate {d}/script.txt {d}; cp {W}/java.log {d}/java.log")
inner.write_text("\n".join(lines) + "\n")
inner.chmod(0o755)

subprocess.run([str(HERE / "build-java.sh")], check=True)
# release by default (the dungeon scenarios are 200 MB of state); VELO_GATE_DEBUG=1 builds debug, where integer overflow panics
PROFILE = "debug" if os.environ.get("VELO_GATE_DEBUG") == "1" else "release"
subprocess.run([str(Path(__file__).resolve().parent.parent / "lib/cargo-fast"), "build", "-q", "-p", "velo-world", "--example", "gate_game"] + (["--release"] if PROFILE == "release" else []),
               cwd=ROOT, check=True, env={**os.environ, "CARGO_BUILD_JOBS": "4", "CARGO_INCREMENTAL": "0"})
if len(lines) > 1:
    subprocess.run([str(HERE / "kwin.sh"), str(inner)], check=False)

def tail(path, n=4000):
    with open(path, "rb") as f:
        f.seek(0, 2)
        f.seek(max(0, f.tell() - n))
        return f.read().decode(errors="replace")


def compare(n):
    """-> (ok, text)"""
    d = W / RUN / n
    r = subprocess.run([str(ROOT / f"target/{PROFILE}/examples/gate_game"), str(d / "script.txt"), str(d)], capture_output=True, text=True)
    java, rust = d / "java.txt", d / "rust.txt"
    if not java.exists():
        return False, f"{n}: no Java output (see {d}/java.log)"
    ticks = lines_total = cme = 0
    first = None
    with open(java, errors="replace") as a, open(rust, errors="replace") as b:
        context = []
        while True:
            x, y = a.readline(), b.readline()
            if not x and not y:
                break
            lines_total += 1
            if x.startswith("A "):
                ticks += 1
            if x.startswith("T "):
                cme += 1
            if x != y:
                first = (lines_total, ticks, x, y, context[-3:])
                break
            context.append(x)
            if len(context) > 8:
                del context[0]
    if first is None and r.returncode == 0 and "script line failed" not in tail(java):
        return True, f"{n}: same ({ticks} ticks, {lines_total} lines, {cme} Java exceptions)"
    if first:
        line, tick, x, y, ctx = first
        text = [f"{n}: DIFFERENT at line {line}, tick {tick}"]
        text += ["   same | " + c.rstrip()[:200] for c in ctx]
        i = next((i for i, (p, q) in enumerate(zip(x, y)) if p != q), min(len(x), len(y)))
        text.append(f"   java | ...{x[max(0, i - 150):i + 150].rstrip()}")
        text.append(f"   rust | ...{y[max(0, i - 150):i + 150].rstrip()}")
        return False, "\n".join(text)
    return False, f"{n}: FAILED rust rc={r.returncode} {r.stderr[-600:]} (Java tail: {tail(java, 300)!r})"


from concurrent.futures import ThreadPoolExecutor  # noqa: E402

with ThreadPoolExecutor(int(os.environ.get("VELO_GATE_JOBS", "2"))) as pool:
    results = list(pool.map(compare, names))
bad = 0
for ok, text in results:
    print(text)
    bad += not ok
print(f"{len(names) - bad} of {len(names)} scenarios the same")
if GUEST_LAST:
    sys.stdout.flush()
    bad += subprocess.run([sys.executable, __file__, "coop_guest"]).returncode
sys.exit(1 if bad else 0)
