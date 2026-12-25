#!/usr/bin/env python3
"""The releases.json the Velo server serves for the launcher updater's mirror fallback (UpdateService.MIRROR / update_service.rs):
GitHub's release list, only the mirrored versions, every download URL pointing at velo-client.com/dl/<tag>/<file>. Split out of
mirror_release.sh so tools/release/native-dry-run.sh tests the real transform.

usage: mirror_releases_json.py <github releases json> <out> <version>...        (versions without the "v")
"""
import json, sys, urllib.parse


def transform(releases, versions):
    keep = []
    for r in releases:
        if r["draft"] or r["tag_name"].lstrip("v") not in versions:
            continue
        for a in r["assets"]:
            a["browser_download_url"] = f"https://velo-client.com/dl/{r['tag_name']}/{urllib.parse.quote(a['name'])}"
        keep.append({k: r[k] for k in ("tag_name", "name", "draft", "prerelease", "body", "html_url", "published_at", "assets")})
    return keep


if __name__ == "__main__":
    src, out, versions = sys.argv[1], sys.argv[2], set(sys.argv[3:])
    keep = transform(json.load(open(src)), versions)
    json.dump(keep, open(out, "w"))
    print("releases.json:", [r["tag_name"] for r in keep])
