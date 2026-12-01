#!/usr/bin/env python3
"""Per Java class: counts of UI hooks (tooltips, context menus, drag and drop, timelines, key handling, window
listeners) against the same hooks in the Rust files that name the class. A big gap is where to look.
Usage: counts.py [min_gap]"""
import re, os, sys, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from methods import strip, JAVA, RS
J = {
 'tooltip': r'new Tooltip\(|Tooltip\.install|setTooltip\(',
 'ctxmenu': r'setOnContextMenuRequested|new ContextMenu|ContextMenu\.',
 'drag': r'setOnDrag\w+|setOnDragDetected|startDragAndDrop|Dragboard',
 'timeline': r'new Timeline\(|new PauseTransition\(|new AnimationTimer|new FadeTransition|new TranslateTransition|new ScaleTransition|new RotateTransition|new ParallelTransition|new SequentialTransition',
 'keys': r'KeyCode\.|setOnKey\w+|KeyEvent\.|KeyCodeCombination',
 'window': r'stage\.setOn\w+|\.setOnCloseRequest|\.iconifiedProperty|\.maximizedProperty|\.focusedProperty\(\)\.addListener|setOnShown|setOnHidden|setOnShowing|setOnHiding',
 'clipboard': r'Clipboard|ClipboardContent',
 'filechooser': r'FileChooser|DirectoryChooser',
}
R = {
 'tooltip': r'tooltip\(|install_tooltip|Tooltip::new',
 'ctxmenu': r'show_context_menu|ContextMenuRequested|MenuItem::new',
 'drag': r'on_drag_\w+|files_dropped|accept_transfer|DragOver|DragDropped|set_drop_completed',
 'timeline': r'\.timeline\(|pause_transition|animation_timer|\.fade\(|\.translate\(|scale_transition|rotate_transition|\.parallel\(|\.sequential\(',
 'keys': r'KeyCode::|on_key_\w+|add_accelerator|EventType::Key\w+|key_event',
 'window': r'window_listen|set_on_close_request|set_iconified|window_maximized|WindowProp::',
 'clipboard': r'clipboard_text|set_clipboard',
 'filechooser': r'FileChooser|show_open_dialog|show_save_dialog|show_directory_dialog|show_open_multiple_dialog',
}
rs = {}
for dp, dn, fn in os.walk(RS):
    if '/target' in dp: continue
    for f in fn:
        if f.endswith('.rs'):
            p = os.path.join(dp, f); rs[p] = open(p, encoding='utf-8', errors='replace').read()
classes = {}
for dp, dn, fn in os.walk(JAVA):
    for f in fn:
        if f.endswith('.java'):
            classes[f[:-5]] = os.path.join(dp, f)
cre = re.compile(r'\b(' + '|'.join(sorted(classes, key=len, reverse=True)) + r')\b')
mentions = collections.defaultdict(set)
for p, t in rs.items():
    for m in set(cre.findall(t)): mentions[m].add(p)
min_gap = int(sys.argv[1]) if len(sys.argv) > 1 else 2
rows = []
for c, p in sorted(classes.items()):
    src = strip(open(p, encoding='utf-8').read())
    jc = {k: len(re.findall(v, src)) for k, v in J.items()}
    rtext = '\n'.join(rs[q] for q in mentions.get(c, []))
    rc = {k: len(re.findall(v, rtext)) for k, v in R.items()}
    gap = {k: jc[k] - rc[k] for k in J if jc[k] - rc[k] >= min_gap}
    if gap: rows.append((c, sum(gap.values()), jc, rc, gap, len(mentions.get(c, []))))
rows.sort(key=lambda r: -r[1])
print(f'{"class":28} {"rs files":>8}  ' + '  '.join(f'{k[:7]:>9}' for k in J))
for c, s, jc, rc, gap, nf in rows[:60]:
    print(f'{c:28} {nf:8d}  ' + '  '.join(f'{jc[k]:4d}/{rc[k]:<4d}' for k in J))
