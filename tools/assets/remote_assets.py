#!/usr/bin/env python3
"""Velo's remote assets: big art that is no longer in the mod jar.

The files live under server/cosmetics-seed/assets/<path> (path as under assets/velo-client/ in the jar, e.g.
textures/gui/title/pano_duel.png). The server stores them in its content-addressed file store at start and serves them
from /v1/assets/file/<sha256> (AssetRoutes: public art to anyone, cosmetic art by ownership / what online players wear).
The game finds them through the small manifest bundled in the jar (RemoteAssets) and keeps them in the cache the launcher
shares: <velo root>/cache/cosmetics/files/<sha256>.

    tools/assets/remote_assets.py            rewrite both manifests from the files
    tools/assets/remote_assets.py --check    fail when a manifest is stale (go.sh check)
    tools/assets/remote_assets.py --live URL fail when the server at URL lacks a file of the manifest (before a jar ships)

The pipelines (import_wings.py, living_wings.py, build_emotes.py, pets2/export_pets.js, tools/panorama, skyboxes) write
their output here instead of src/client/resources; run this afterwards and deploy the server before shipping a jar.
"""
import hashlib, json, os, re, sys, urllib.request

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ROOT = os.path.join(REPO, "server", "cosmetics-seed", "assets")
SERVER_INDEX = os.path.join(ROOT, "index.json")
CLIENT_MANIFEST = os.path.join(REPO, "src", "client", "resources", "assets", "velo-client", "remote-assets.json")

# path -> the store item whose owners (and whoever sees it worn) get the file; None = public art (title, skyboxes, previews)
RULES = [
    (r"textures/cosmetics/wings/[a-z0-9_]+_preview\.png", None),
    (r"textures/cosmetics/wings/living/([a-z0-9_]+?)_(crown|energy)\.png", "wings_{0}"),
    (r"cosmetics/wings/living/([a-z0-9_]+?)_living\.bin", "wings_{0}"),
    (r"textures/cosmetics/wings/living/([a-z0-9_]+?)_living\.bin", "wings_{0}"),
    (r"textures/cosmetics/wings/([a-z0-9_]+)\.png", "wings_{0}"),
    (r"cosmetics/wings/([a-z0-9_]+)\.vmesh", "wings_{0}"),
    (r"pets/mini_wide\.json\.gz", "pet_mini"),
    (r"pets/([a-z0-9_]+)\.json\.gz", "pet_{0}"),
    (r"textures/pets/thumb/[a-z0-9_]+\.png", None),
    (r"textures/pets/mini_wide(_\d+)?\.png", "pet_mini"),
    (r"textures/pets/([a-z]+?)(_\d+)?\.png", "pet_{0}"),
    (r"emotes/([a-z0-9_]+)\.vemote\.json", "emote_{0}"),
    (r"textures/gui/title/[a-z0-9_]+\.png", None),
    (r"textures/skybox/(preview/)?[a-z0-9_]+\.(jpg|png)", None),
]


def item_of(path):
    for pattern, item in RULES:
        m = re.fullmatch(pattern, path)
        if m:
            return item.format(*m.groups()) if item else None
    raise SystemExit(f"no rule for {path} (add one to RULES)")


def scan():
    entries = []
    for top, _, names in os.walk(ROOT):
        for name in names:
            full = os.path.join(top, name)
            path = os.path.relpath(full, ROOT).replace(os.sep, "/")
            if path == "index.json":
                continue
            data = open(full, "rb").read()
            entries.append({"path": path, "sha256": hashlib.sha256(data).hexdigest(), "size": len(data), "item": item_of(path)})
    entries.sort(key=lambda e: e["path"])
    return entries


def texts(entries):
    server = json.dumps({"files": entries}, indent=1) + "\n"
    client = json.dumps({e["path"]: {"sha256": e["sha256"], "size": e["size"], **({"item": e["item"]} if e["item"] else {})} for e in entries},
                        indent=1, sort_keys=True) + "\n"
    return server, client


def main():
    entries = scan()
    server, client = texts(entries)
    if "--check" in sys.argv:
        stale = [p for p, t in ((SERVER_INDEX, server), (CLIENT_MANIFEST, client)) if not os.path.exists(p) or open(p).read() != t]
        if stale:
            raise SystemExit("remote assets manifest out of date (run tools/assets/remote_assets.py): " + ", ".join(stale))
        jar = os.path.dirname(CLIENT_MANIFEST)
        bundled = [e["path"] for e in entries if os.path.exists(os.path.join(jar, e["path"]))]
        if bundled:
            raise SystemExit(f"{len(bundled)} remote assets are still in src/client/resources (the jar would carry them): " + ", ".join(bundled[:10]))
        print(f"remote assets: {len(entries)} files, manifests current")
        return
    if "--live" in sys.argv:
        url = sys.argv[sys.argv.index("--live") + 1].rstrip("/")
        have = set(json.load(urllib.request.urlopen(url + "/v1/assets/index", timeout=30))["sha256"])
        missing = [e["path"] for e in entries if e["sha256"] not in have]
        if missing:
            raise SystemExit(f"{len(missing)} remote assets missing on {url} (deploy the server first): " + ", ".join(missing[:10]))
        print(f"remote assets: all {len(entries)} on {url}")
        return
    open(SERVER_INDEX, "w").write(server)
    open(CLIENT_MANIFEST, "w").write(client)
    total = sum(e["size"] for e in entries)
    print(f"remote assets: {len(entries)} files, {total / 1e6:.1f} MB ({sum(1 for e in entries if not e['item'])} public)")


if __name__ == "__main__":
    main()
