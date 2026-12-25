#!/usr/bin/env python3
"""Prepares the wing gates' inputs: <work>/res (what the jar carries: bundled meshes, atlas, living files) and a
throwaway home whose cosmetics cache knows every server wing from server/cosmetics-seed (no network)."""
import hashlib, json, os, shutil, sys, zipfile

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.abspath(os.path.join(here, "../../.."))
work = os.path.expanduser("~/.cache/velo-rs-gate/ui/wings")
jar = sys.argv[1]
res = os.path.join(work, "res")
shutil.rmtree(work, ignore_errors=True)
os.makedirs(res)
with zipfile.ZipFile(jar) as z:
    for name in z.namelist():
        for sub in ("wings/", "aura/"):
            prefix = "net/veloclient/launcher/" + sub
            if name.startswith(prefix) and not name.endswith("/"):
                out = os.path.join(res, name[len("net/veloclient/launcher/"):])
                os.makedirs(os.path.dirname(out), exist_ok=True)
                open(out, "wb").write(z.read(name))
seed = json.load(open(os.path.join(repo, "server/cosmetics-seed/seed.json")))
items = []
files = {}
for item in seed["items"]:
    if item.get("type") != "wings":
        continue
    o = dict(item)
    hashed = {}
    for role, path in item.get("files", {}).items():
        full = os.path.join(repo, "server/cosmetics-seed", path)
        if not os.path.exists(full):
            continue
        data = open(full, "rb").read()
        sha = hashlib.sha256(data).hexdigest()
        hashed[role] = sha
        files[sha] = full
    o["files"] = hashed
    o["inStore"] = True
    items.append(o)
catalog = {"items": items, "collections": seed.get("collections", [])}
for root in (".velo-client", ".velo-client-dev"):
    cache = os.path.join(work, "home", root, "cache/cosmetics")
    os.makedirs(os.path.join(cache, "files"))
    json.dump(catalog, open(os.path.join(cache, "launcher-catalog.json"), "w"))
    for sha, full in files.items():
        os.symlink(full, os.path.join(cache, "files", sha))
ids = [i["id"][len("wings_"):] for i in items]
open(os.path.join(work, "ids.txt"), "w").write("\n".join(ids) + "\n")
print(len(ids), "wings,", len(files), "server files")
