#!/usr/bin/env python3
"""Turns cached bug reports (read only, ~/.cache/velo-reports*) into cases for run.py --cases: stub mod jars named like
the report's mod list (id from the file name, packages from the trace that contain the id), the crash and log texts,
the exit code. Written only into the scratch cache - nothing from a report (names, ids, tokens) goes into the repo.
Usage: reports.py <output dir> [max cases]"""
import glob
import gzip
import hashlib
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
OUT = Path(sys.argv[1])
LIMIT = int(sys.argv[2]) if len(sys.argv) > 2 else 400
SUPPORTED = {"1.21.1", "1.21.10", "1.21.11", "26.1", "26.2", "26.3"}
import importlib.util
import io
import zipfile


def stub(mod_id, version, packages):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        z.writestr(zipfile.ZipInfo("fabric.mod.json", (2024, 1, 1, 0, 0, 0)), json.dumps({"schemaVersion": 1, "id": mod_id, "version": version, "name": mod_id}))
        for p in packages:
            z.writestr(zipfile.ZipInfo(p.replace(".", "/") + "/A.class", (2024, 1, 1, 0, 0, 0)), b"x")
    return buffer.getvalue()


files = sorted(set(glob.glob(str(Path.home() / ".cache/velo-reports*/**/*.json*"), recursive=True)))
seen, count = set(), 0
for f in files:
    try:
        d = json.load(gzip.open(f) if f.endswith(".gz") else open(f))
    except Exception:  # noqa: BLE001
        continue
    if not isinstance(d, dict) or "system" not in d or not isinstance(d.get("mods"), list):
        continue
    mc = d["system"].get("Minecraft")
    crash, log = d.get("crash") or None, d.get("log") or None
    if mc not in SUPPORTED or not (crash or log):
        continue
    key = hashlib.sha1(((crash or "") + (log or "")).encode()).hexdigest()[:10]
    if key in seen:
        continue
    seen.add(key)
    text = (crash or "") + "\n" + (log or "")
    classes = set(m.group(1) for m in re.finditer(r"^\s+at (?:[\w.\-]*/+)?([\w.$]+)\.[\w$<>\-]+\(", text, re.M))
    prefixes = {".".join(c.split(".")[:3]) for c in classes if c.count(".") >= 2}
    case = OUT / f"report_{key}"
    mods = case / "home/.velo-client-dev/instances/i1/mods"
    mods.mkdir(parents=True)
    for name in d["mods"]:
        if not isinstance(name, str) or "/" in name or "\\" in name or not name.endswith((".jar", ".jar.disabled")):
            continue
        base = name.removesuffix(".disabled").removesuffix(".jar")
        mod_id = re.split(r"[-_+ ]\d|[-_ ]v?\d|-mc|-fabric", base.lower())[0].strip("-_ ") or "x"
        mod_id = re.sub(r"[^a-z0-9_-]", "", mod_id) or "x"
        packages = [p for p in prefixes if mod_id.replace("-", "").replace("_", "") in p.lower().replace("_", "")]
        (mods / name).write_bytes(stub(mod_id, "1.0.0", packages))
    for sub in ("resourcepacks", "shaderpacks", "logs"):
        (case / "home/.velo-client-dev/instances/i1" / sub).mkdir(exist_ok=True)
    for sub in ("config", "cache"):
        (case / "home/.velo-client-dev" / sub).mkdir(parents=True, exist_ok=True)
    (case / "home/.velo-client").mkdir(exist_ok=True)
    (case / "home/.velo-client-dev/config/network.json").write_text('{"serverUrl": ""}')
    (case / "home/.velo-client-dev/cache/doctor-rules.json").write_text("[]")
    (case / "home/.velo-client-dev/instances/i1/instance.json").write_text(json.dumps({"id": "i1", "name": "T", "mcVersion": mc, "createdAtEpochMillis": 1}))
    step = {"op": "afterCrash", "exit": int(re.sub(r"[^-0-9]", "", d["system"].get("Exit code", "1")) or 1)}
    if crash:
        (case / "crash.txt").write_text(crash)
        step["crash"] = "crash.txt"
    if log:
        (case / "log.txt").write_text(log)
        step["log"] = "log.txt"
    (case / "case.json").write_text(json.dumps({"instance": "i1", "steps": [step, {"op": "planAll"}, {"op": "report"}]}))
    count += 1
    if count >= LIMIT:
        break
print(count, "report cases")
