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
# What each "user-visible candidate" turned out to be (read in the Java, then searched in the Rust): (file, first line, last line, verdict)
RULES = [
    ('LauncherApp.java', 267, 267, 'N/A: the fonts are embedded (res.rs)'),
    ('LauncherApp.java', 1032, 1032, 'dev: tour self-check text'),
    ('LauncherApp.java', 1082, 1082, 'dev: -Dvelo.startupProbe text'),
    ('LauncherApp.java', 2300, 2300, 'ported: Berlin date as UTC+1 (home/mod.rs)'),
    ('LauncherApp.java', 3507, 3507, 'dead Java code: old Home hero (buildHomeHero)'),
    ('LauncherApp.java', 4832, 4833, 'dev: -Dvelo.launcherDemo demo chat'),
    ('LauncherApp.java', 5635, 5637, 'N/A: Java exception path'),
    ('LauncherApp.java', 5995, 5995, 'pattern: .zip stripped from the default name (profiles.rs)'),
    ('LauncherApp.java', 7174, 7174, 'Java bug: unreachable "Update now" (GAPS E)'),
    ('doctor/CrashAnalyzer.java', 499, 499, 'ported: crash_analyzer.rs (inotify advice)'),
    ('launch/GameJars.java', 122, 122, 'N/A: gradle build hint'),
    ('launch/GameJars.java', 143, 146, 'ported as log: velo-core/mods.rs'),
    ('launch/GameLauncher.java', 196, 196, 'log text'),
    ('launch/JavaRuntimeFallback.java', 82, 82, 'N/A: gradle build hint'),
    ('launch/UpdateService.java', 632, 632, 'ported: velo-system/update_service.rs (msiexec arguments)'),
    ('ui/BugReportDialog.java', 309, 309, 'log text inside the sent report'),
    ('ui/BugReportDialog.java', 315, 315, 'ported: velo-system/update_reports.rs (token redaction)'),
    ('ui/CosmeticsView.java', 2097, 2097, 'pattern'),
    ('ui/CrashReportDialog.java', 362, 394, 'pattern'),
    ('ui/MediaView.java', 183, 613, 'pattern'),
    ('ui/CustomizeView.java', 1, 2000, 'dead: the "menu" and "launcher" tabs (CustomizeView.java:120-125 forces one of five tabs)'),
    ('ui/DatapacksTabView.java', 441, 535, 'dead: buildBrowseView (openBrowse is never used)'),
    ('ui/DiscoverView.java', 379, 440, 'dead: rewardRow is never called'),
    ('ui/InstanceDetailView.java', 379, 381, 'built, never shown: the SWITCH VERSION card (only the first aside card is placed)'),
    ('ui/InstanceDetailView.java', 768, 768, 'overwritten: the prompt is set to "Filter" at 936'),
    ('ui/InstanceDetailView.java', 828, 838, 'built, never added: "Add mods" / "Import file" toolbar buttons'),
    ('ui/InstanceDetailView.java', 922, 1160, 'dev flag'),
    ('ui/InstanceDetailView.java', 1511, 1820, 'dead: buildSearchView (only reachable from the unadded button)'),
    ('ui/InstanceDetailView.java', 2063, 2066, 'closed in this audit (#5, install.rs ask_for_access)'),
    ('ui/LoaderPicker.java', 144, 144, 'closed in this audit (chips.rs)'),
    ('ui/SignInDialog.java', 107, 125, 'N/A: Java exception path'),
    ('ui/SkinsSection.java', 1, 400, 'dead: SkinsSection.build is never called (only its static helpers)'),
    ('ui/TesterWindow.java', 1083, 1083, 'ported: tester/lists.rs:367 (built with format!)'),
    ('ui/TestingView.java', 1, 500, 'dead: the Testing page (the nav row opens the Tester window)'),
    ('ui/TopBar.java', 288, 590, 'dead: the old sidebar is built and never shown'),
    ('ui/UpdateDialog.java', 186, 186, 'ported: update_flow.rs describe'),
    ('ui/VersionDropdown.java', 72, 72, 'closed in this audit (packs.rs)'),
    ('ui/VersionMigration.java', 289, 289, 'closed by the method audit: version_migration.rs `failed_text` / `checked` ("Couldn\'t check the mods (...)" + Back, a panic in the check ends there)'),
    ('ui/glass/Glass.java', 241, 241, 'internal style string'),
]

def verdict(rel, line):
    for f, lo, hi, v in RULES:
        if f == rel and lo <= line <= hi:
            return v
    return 'OPEN: not checked'

for c in cat:
    if c == 'user-visible candidate':
        cat[c] = [(rel, line, txt, src + '  ==> ' + verdict(rel, line)) for rel, line, txt, src in cat[c]]
if '--open' in sys.argv:
    for c, v in cat.items():
        for rel, line, txt, src in v:
            if '==> OPEN' in src: print(f'{rel}:{line} {txt[:80]!r} {src.split("==>")[1]}')
    sys.exit(0)
if '--list' in sys.argv:
    want = sys.argv[sys.argv.index('--list') + 1]
    for rel, line, txt, src in cat[want]: print(f'{rel}:{line}  {txt[:100]!r}   | {src[:100]}')
else:
    for c, v in sorted(cat.items(), key=lambda kv: -len(kv[1])): print(f'{len(v):4d} {c}')
json.dump({c: v for c, v in cat.items()}, open(A + 'classified.json', 'w'), indent=1)
