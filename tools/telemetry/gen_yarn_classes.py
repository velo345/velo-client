#!/usr/bin/env python3
"""Writes assets/velo-client/perf/yarn-classes.txt: intermediary class number -> Yarn name.

Released 1.21.x games run with intermediary names (class_761), so the performance report's stack sampler needs this to
sort frames into "terrain", "entities", ... and to name them. Intermediary numbers are stable across versions, so one
table (the union of every 1.21.x mapping in the Loom cache, newest last) serves all of them. Re-run when a 1.21.x
version is added. 26.x is not obfuscated and needs none of this.
"""
import glob, os, re

root = os.path.join(os.path.dirname(__file__), "..", "..")
names = {}
version = lambda p: tuple(int(x) for x in re.search(r"fabric-loom/([0-9.]+)/", p).group(1).split("."))
for path in sorted(glob.glob(os.path.expanduser("~/.gradle/caches/fabric-loom/1.21*/net.fabricmc.yarn*/mappings.tiny")), key=version):
    with open(path, encoding="utf-8") as f:
        header = f.readline().rstrip("\n").split("\t")[3:]
        inter, named = header.index("intermediary"), header.index("named")
        for line in f:
            if line.startswith("c\t"):
                cols = line.rstrip("\n").split("\t")[1:]
                m = re.fullmatch(r"net/minecraft/(?:.*/)?class_(\d+)", cols[inter])
                if m and cols[named].startswith("net/minecraft/") and "class_" not in cols[named]:
                    names[int(m.group(1))] = cols[named][len("net/minecraft/"):].replace("/", ".")
out = os.path.join(root, "src/client/resources/assets/velo-client/perf/yarn-classes.txt")
with open(out, "w", encoding="utf-8") as f:
    for number in sorted(names):
        f.write(f"{number} {names[number]}\n")
print(len(names), "classes ->", os.path.normpath(out))
