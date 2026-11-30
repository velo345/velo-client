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
(W / "run").mkdir(parents=True, exist_ok=True)
inner = W / "game-inner.sh"
lines = ["#!/bin/bash"]
for n in names:
    d = W / "run" / n
    d.mkdir(parents=True, exist_ok=True)
    text = "\n".join(scripts.SCENARIOS[n]()) + "\n"
    if REUSE and (d / "java.txt").exists() and (d / "script.txt").exists() and (d / "script.txt").read_text() == text:
        continue
    for old in d.glob("*"):
        if old.is_file():
            old.unlink()
    (d / "script.txt").write_text(text)
    lines.append(f"{HERE}/run-java.sh net.veloclient.launcher.sandbox.GameGate {d}/script.txt {d}; cp {W}/java.log {d}/java.log")
inner.write_text("\n".join(lines) + "\n")
inner.chmod(0o755)

subprocess.run([str(HERE / "build-java.sh")], check=True)
# release by default (the dungeon scenarios are 200 MB of state); VELO_GATE_DEBUG=1 builds debug, where integer overflow panics
PROFILE = "debug" if os.environ.get("VELO_GATE_DEBUG") == "1" else "release"
subprocess.run([str(Path.home() / ".cargo/bin/cargo"), "build", "-q", "-p", "velo-world", "--example", "gate_game"] + (["--release"] if PROFILE == "release" else []),
               cwd=ROOT, check=True, env={**os.environ, "CARGO_BUILD_JOBS": "4", "CARGO_INCREMENTAL": "0"})
if len(lines) > 1:
    subprocess.run([str(HERE / "kwin.sh"), str(inner)], check=False)

bad = 0
for n in names:
    d = W / "run" / n
    r = subprocess.run([str(ROOT / f"target/{PROFILE}/examples/gate_game"), str(d / "script.txt"), str(d)], capture_output=True, text=True)
    java, rust = d / "java.txt", d / "rust.txt"
    if not java.exists():
        print(f"{n}: no Java output (see {d}/java.log)")
        bad += 1
        continue
    ticks = lines_total = 0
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
            if x != y:
                first = (lines_total, ticks, x, y, context[-3:])
                break
            context.append(x)
            if len(context) > 8:
                del context[0]
    cme = sum(1 for line in open(java, errors="replace") if line.startswith("T "))
    if first is None and r.returncode == 0 and "script line failed" not in java.read_text(errors="replace")[-4000:]:
        print(f"{n}: same ({ticks} ticks, {lines_total} lines, {cme} Java exceptions)")
    else:
        bad += 1
        if first:
            line, tick, x, y, ctx = first
            print(f"{n}: DIFFERENT at line {line}, tick {tick}")
            for c in ctx:
                print("   same |", c.rstrip()[:200])
            i = next((i for i, (p, q) in enumerate(zip(x, y)) if p != q), min(len(x), len(y)))
            print(f"   java | ...{x[max(0, i - 150):i + 150].rstrip()}")
            print(f"   rust | ...{y[max(0, i - 150):i + 150].rstrip()}")
        else:
            print(f"{n}: FAILED rust rc={r.returncode} {r.stderr[-600:]}")
print(f"{len(names) - bad} of {len(names)} scenarios the same")
sys.exit(1 if bad else 0)
