#!/usr/bin/env python3
"""Numeric literals of the Java launcher (limits, timeouts, delays, sizes) with no equal literal in the Rust files that name the class.
Layout numbers (setPrefWidth ...) are left out: those are compared by the page-box gates. Usage: numbers.py [class-substring]"""
import re, os, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import methods
ROOT = methods.ROOT
JAVA = methods.JAVA
files = methods.rust_files()
rtext = {p: re.sub(r'//.*', '', t) for p, t in files.items()}
classes = {os.path.basename(r)[:-5]: r for r in [os.path.relpath(os.path.join(dp, f), JAVA) for dp, _, fn in os.walk(JAVA) for f in fn if f.endswith('.java')]}
cls_re = re.compile(r'\b(' + '|'.join(sorted(classes, key=len, reverse=True)) + r')\b')
mention = collections.defaultdict(list)
for p, t in files.items():
    for m in set(cls_re.findall(t)): mention[m].append(p)
LAYOUT = re.compile(r'set(Pref|Min|Max)?(Width|Height|Size|Spacing|Padding|Layout[XY]|Translate[XY]|Fit(Width|Height)|Arc(Width|Height)|Opacity|Scale[XY]?|Hgap|Vgap|Font|Radius|StrokeWidth|Insets)|new (Insets|Rectangle|Circle|Color|HBox|VBox|FlowPane|StackPane|Font)\b|Color\.|rgba|rgb|Font\.font|Icons\.icon|Insets|DropShadow|setStyle|"[^"]*"')
NUM = re.compile(r'(?<![\w.#"])(\d[\d_]*(?:\.\d+)?)(?:L|d|f)?(?![\w."])')
only = sys.argv[1] if len(sys.argv) > 1 else ''
rows = []
for cls, rel in sorted(classes.items()):
    if only and only not in cls: continue
    if rel.startswith('sandbox') or cls in ('VoxelArt', 'VersionArt', 'PlayerSkin3DView', 'RidgelineView', 'ChipAudio', 'AdventCalendar', 'ParticleBackground'): continue
    fl = mention.get(cls, [])
    if not fl: continue
    rn = set()
    for p in fl:
        for n in NUM.findall(rtext[p]): rn.add(float(n.replace('_', '')))
    src = methods.strip(open(os.path.join(JAVA, rel), encoding='utf-8').read()).split('\n')
    miss = collections.OrderedDict()
    for i, l in enumerate(src, 1):
        if LAYOUT.search(l) and not re.search(r'Duration|sleep|limit|timeout|Timeout|delay|Delay|seconds|millis|minutes|hours|MAX|max\(|min\(|size\(\)\s*[<>]|[<>]=?\s*\d', l): continue
        for n in NUM.findall(l):
            v = float(n.replace('_', ''))
            if v in (0, 1, 2, 3, 4, 5, 8, 10, 100, 1000, 255) or v in rn: continue
            if v < 10 and not re.search(r'Duration|sleep|limit|timeout|seconds|millis', l): continue
            miss.setdefault(n, []).append(i)
    if miss: rows.append((cls, miss))
for cls, miss in rows:
    print(cls, ' '.join(f'{n}@{ls[0]}' for n, ls in miss.items()))
