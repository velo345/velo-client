#!/usr/bin/env python3
"""Sorts the missing literals (strings.json) into: dead Java code, dev/tour flags, log or exception text, JVM-only
classes, date patterns / regexes / script text, and the rest = user-visible candidates to check by hand.
Usage: classify.py [--list category]"""
import json, os, re, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import deadcode
JAVA = deadcode.JAVA
A = os.path.expanduser('~/.cache/velo-rs-gate/audit/')
dead, dc = deadcode.analyse()
d = json.load(open(A + 'strings.json'))
JVM = {'ClassPreloader.java', 'FxStallWatchdog.java', 'ui/FxStallWatchdog.java', 'ui/RenderGate.java', 'ui/NativeWindowDrag.java', 'ui/Clipboards.java',
       'ui/TesterLogging.java', 'ui/PromoCapture.java', 'ui/AuraPreviewExport.java', 'data/GifFrames.java', 'ui/glass/GameWindow.java',
       'launch/WindowsGpuPreference.java', 'launch/FolderAccess.java', 'launch/WindowsProcessBoost.java', 'ui/DressedPlayer.java', 'ui/PlayerSkin3DView.java',
       'net/ServerPinger.java', 'launch/AppUpdate.java', 'ui/AdventCalendar.java', 'ui/AuraFx.java', 'social/StoreApi.java', 'data/WingsCatalog.java',
       'ui/glass/HomePanels.java', 'ui/UiMotion.java'}
cat = collections.defaultdict(list)
for rel, items in d.items():
    lines = open(os.path.join(JAVA, rel), encoding='utf-8').read().split('\n')
    for line, txt in items:
        src = lines[line - 1].strip()
        if rel in dc or deadcode.in_dead(dead, rel, line): c = 'dead Java code'
        elif txt.startswith('velo.') or re.match(r'velo\.\w+', txt): c = 'dev/tour -D flag'
        elif rel in JVM: c = 'JVM/platform/dev class'
        elif re.search(r'LauncherLog\.|\.log\(|System\.err|printStackTrace|UpdateService\.log|new (IOException|IllegalStateException|IllegalArgumentException|RuntimeException|UncheckedIOException|Exception)\(|Logger', src): c = 'log or exception text'
        elif re.search(r'DateTimeFormatter|ofPattern|SimpleDateFormat|Pattern\.compile|\.matches\(|replaceAll|\.split\(|\.endsWith\(|\.startsWith\(|getProperty\(', src) or re.fullmatch(r"[dMyHhms ,:\-./]+", txt): c = 'date pattern / regex / property key'
        elif re.search(r'\[(tester|promo|ui|focus|app|launch|start|prepare)\]|resizetest|navtiming|pageFlicker|FPS %|Startup:|TOUR:|Tour |flicker|demo screenshot|Reward preview', txt + src): c = 'dev/tour -D flag'
        else: c = 'user-visible candidate'
        cat[c].append((rel, line, txt, src))
if '--list' in sys.argv:
    want = sys.argv[sys.argv.index('--list') + 1]
    for rel, line, txt, src in cat[want]: print(f'{rel}:{line}  {txt[:100]!r}   | {src[:100]}')
else:
    for c, v in sorted(cat.items(), key=lambda kv: -len(kv[1])): print(f'{len(v):4d} {c}')
json.dump({c: v for c, v in cat.items()}, open(A + 'classified.json', 'w'), indent=1)
