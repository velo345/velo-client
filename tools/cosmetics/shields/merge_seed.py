#!/usr/bin/env python3
"""Puts the exported shields (out/<id>.item.json, written by pixel_shields.py / hd_shields.py) into
server/cosmetics-seed/seed.json: new items are added (status "testing"), existing ones get their files, model and
text refreshed with rev + 1 when something changed. The "shields" collection is added when missing. Shields named
in REMOVED are taken out. VELO_SEED names another seed file to write (the art files are still looked up here).

    python3 tools/cosmetics/shields/merge_seed.py [id ...]     (all exported ones without arguments)
"""
import json
import os
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
FILES = HERE.parents[2] / "server/cosmetics-seed"
SEED = Path(os.environ.get("VELO_SEED") or FILES / "seed.json")
ORDER = ["lionheart", "blacktide", "drakescale", "hive", "sculkward", "toadstool", "geode"]
REMOVED = ["shield_ronin"]


def main():
    seed = json.loads(SEED.read_text())
    if not any(c["id"] == "shields" for c in seed["collections"]):
        seed["collections"].append({"id": "shields", "name": "Shields", "tag": "SHIELDS",
                                    "description": "Skins for the shield you hold and block with."})
    ids = sys.argv[1:] or sorted((p.name[:-len(".item.json")] for p in (HERE / "out").glob("*.item.json")),
                                 key=lambda i: (ORDER.index(i) if i in ORDER else len(ORDER), i))
    for gone in REMOVED:
        if any(i["id"] == gone for i in seed["items"]):
            seed["items"] = [i for i in seed["items"] if i["id"] != gone]
            print("removed", gone)
    by_id = {i["id"]: i for i in seed["items"]}
    for sid in ids:
        item = json.loads((HERE / "out" / f"{sid}.item.json").read_text())
        for path in item["files"].values():
            if not (FILES / path).exists():
                raise SystemExit(f"{sid}: {path} is missing")
        old = by_id.get(item["id"])
        if old is None:
            seed["items"].append(item)
            print("added", item["id"])
            continue
        keep = {k: old[k] for k in ("price", "status", "rev", "unlock") if k in old}
        changed = any(old.get(k) != item.get(k) for k in ("name", "description", "files", "model", "accent"))
        old.clear()
        old.update(item)
        old.update(keep)
        if changed:
            old["rev"] = keep.get("rev", 1) + 1
            print("updated", item["id"], "rev", old["rev"])
    # the seed's own formatting: tabs, but each model on one line (they are long lists of numbers)
    models = {}
    for i in seed["items"]:
        if i.get("type") == "shield" and isinstance(i.get("model"), dict):
            models[i["id"]] = i["model"]
            i["model"] = "@@model:" + i["id"]
    text = json.dumps(seed, indent="\t", ensure_ascii=False)
    for item_id, model in models.items():
        text = text.replace(json.dumps("@@model:" + item_id), json.dumps(model, separators=(",", ":")))
    SEED.write_text(text + "\n")


if __name__ == "__main__":
    main()
