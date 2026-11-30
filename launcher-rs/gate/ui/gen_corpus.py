#!/usr/bin/env python3
"""Writes the geometry gate's scene corpus (gate/ui/corpus/*.json): constructs copied from the Java screens plus a
sweep over every selector of launcher.css."""
import json, os, re

HERE = os.path.dirname(os.path.abspath(__file__))
CSS = os.path.join(HERE, '../../../launcher/src/main/resources/net/veloclient/launcher/launcher.css')
THEME = ("-velo-background: rgba(12,10,10,1.000); -velo-surface: rgba(24,10,16,0.670); -velo-surface-2: rgba(255,255,255,0.07);"
         " -velo-accent: rgba(215,38,45,1.000); -velo-accent-start: rgba(215,38,45,1.000);")
LOREM = "Fabric profile with Sodium, Iris and every Velo module switched on, played today for two hours and a bit more."


def n(t, c=None, children=None, **kw):
    d = {'t': t}
    if c:
        d['c'] = c.split() if isinstance(c, str) else c
    if children is not None:
        d['children'] = children
    d.update(kw)
    return d


def L(text, c=None, **kw):
    return n('Label', c, text=text, **kw)


def B(text, c=None, **kw):
    return n('Button', c, text=text, **kw)


def box(w, h, **kw):
    return n('Region', minW=w, minH=h, maxW=w, maxH=h, **kw)


def grow(**kw):
    return n('Region', hgrow='ALWAYS', **kw)


def scene(name, w, h, root):
    root.setdefault('style', THEME)
    return {'name': name, 'w': w, 'h': h, 'root': root}


def settings_row(label, hint, controls):
    text = [L(label, 'settings-row-label')]
    if hint:
        text.append(L(hint, 'settings-row-hint', wrap=True))
    return n('HBox', 'settings-row', spacing=16, alignment='CENTER_LEFT', children=[
        n('VBox', spacing=1, minW=0, hgrow='ALWAYS', children=text),
        n('HBox', spacing=8, alignment='CENTER_RIGHT', minW='pref', children=controls)])


def settings(width):
    card = n('VBox', 'settings-card', spacing=2, children=[
        L('Performance', 'settings-card-title'),
        settings_row('Memory', 'How much memory Minecraft may use. ' + LOREM, [n('ComboBox', items=['Automatic', '4 GB', '8 GB'], selected=0)]),
        settings_row('Close after launch', None, [n('CheckBox', 'toggle-switch', selected=True)]),
        settings_row('Java arguments', 'Added to every start.', [n('TextField', prompt='-Xss1M', prefW=260), B('Reset', 'ghost-button')]),
        settings_row('Volume', 'Interface sounds', [n('Slider', value=40, prefW=180), L('40 %', 't-muted')]),
        settings_row('Download', None, [n('ProgressBar', progress=0.4, prefW=200), B('Cancel', 'button-compact')]),
    ])
    return scene(f'settings_{width}', width, 640, n('VBox', 'root', padding=[24, 32, 22, 32], spacing=14, children=[L('Settings', 'page-title'), card]))


def tile(name, rarity, price):
    stage = n('StackPane', 'tile-stage', minH=170, prefH=190,
              style="-fx-background-color: -velo-surface-2; -fx-background-radius: 14 14 0 0;", children=[
                  box(80, 100),
                  n('Region', minH=3, maxH=3, align='BOTTOM_CENTER', style='-fx-background-color: #7DBBFF;'),
                  L('-40%', 'badge badge-new', style='-fx-font-size: 11px;', align='TOP_LEFT', m=10)])
    text = n('VBox', spacing=5, padding=[12, 14, 14, 14], children=[
        L(rarity + '  ·  CAPE', style="-fx-text-fill: #7DBBFF; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-font-size: 10px;"),
        L(name, 't-strong', style='-fx-font-size: 15px;'),
        n('HBox', spacing=6, alignment='CENTER_LEFT', children=[
            L('', minW=17, minH=17, maxW=17, maxH=17, graphic=box(17, 17)),
            L(price, style="-fx-text-fill: -velo-gold; -fx-font-family: 'Geist'; -fx-font-weight: bold; -fx-font-size: 14px;"),
            L('2,000', style='-fx-text-fill: -velo-text-3; -fx-strikethrough: true; -fx-font-size: 12px;')])])
    return n('VBox', 'tile motion-card', prefW=240, maxW=240, children=[stage, text])


def store():
    tiles = [tile(x, 'RARE', '1,200') for x in ('Dragon Eye', 'Aurora', 'A very long cosmetic name that gets cut off here', 'Neon', 'Frost')]
    pills = n('HBox', spacing=8, children=[L('Owned', 'pill pill-green', graphic=box(12, 12)), L('Not for sale', 'pill pill-grey', graphic=box(12, 12)),
                                          L('NEW', 'badge badge-new'), L('Velo+', 'badge')])
    flow = n('FlowPane', hgap=14, vgap=14, children=tiles)
    content = n('VBox', spacing=18, padding=[24, 32, 22, 32], children=[L('Store', 'page-title'), pills, flow])
    return scene('store', 900, 700, n('StackPane', 'root', children=[n('ScrollPane', fitW=True, hbar='NEVER', content=content)]))


def topbar(w):
    search = n('StackPane', prefW=360, minW=160, children=[
        n('TextField', 'topbar-search-field', prompt='Search mods, servers, settings'),
        L('Ctrl K', 'kbd', align='CENTER_RIGHT', m=[0, 8, 0, 0]),
        L('', graphic=box(14, 14), align='CENTER_LEFT', m=[0, 0, 0, 12])])
    bell = n('StackPane', maxW='pref', maxH='pref', children=[B('', 'icon-button', graphic=box(18, 18)),
             box(9, 9, c=['bell-dot'], align='TOP_RIGHT')])
    coins = B('', 'coins-pill glass', graphic=n('HBox', spacing=8, alignment='CENTER_LEFT', children=[
        box(16, 16), L('4,250', 'coins-pill-text'), n('StackPane', 'coins-pill-plus', children=[box(11, 11)])]))
    bar = n('HBox', 'topbar', spacing=8, alignment='CENTER_LEFT', children=[
        search, n('HBox', alignment='CENTER_LEFT', minW=0, maxW=760, hgrow='SOMETIMES'), grow(),
        n('HBox', 'top-icons', spacing=2, alignment='CENTER', children=[bell, B('', 'icon-button', graphic=box(18, 18))]),
        coins,
        n('HBox', spacing=6, alignment='CENTER_LEFT', children=[box(8, 8, c=['status-square']), L('3 friends online', 'topbar-friends')]),
        box(1, 22, c=['hairline-v'], m=[0, 4, 0, 6])])
    return scene(f'topbar_{w}', w, 80, n('VBox', 'root', children=[bar]))


def nav():
    def item(active=False):
        cls = ['button', 'nav-item', 'no-motion'] + (['nav-item-active'] if active else [])
        return n('StackPane', maxW='pref', maxH='pref', children=[
            n('Button', setc=cls, graphic=box(22, 22)), box(9, 9, c=['nav-dot'], align='TOP_RIGHT', m=[7, 7, 0, 0], visible=False)])
    bar = n('VBox', 'nav-bar', spacing=6, alignment='TOP_CENTER', padding=[18, 10, 14, 10], prefW=72, maxW=72, minW=72, children=[
        n('StackPane', padding=[0, 0, 14, 0], style='-fx-cursor: hand;', children=[box(40, 40)]),
        item(True), item(), item(), item(), item(), n('Region', vgrow='ALWAYS'), item(), item(),
        n('Button', setc=['button', 'nav-account'], graphic=n('StackPane', minW=32, minH=32, maxW=32, maxH=32), m=[6, 0, 0, 0])])
    rail = n('VBox', 'sidebar-rail', spacing=2, minW=220, prefW=220, maxW=220, children=[
        n('HBox', spacing=10, alignment='CENTER_LEFT', padding=[2, 10, 20, 10], children=[box(26, 26), L('VELO', 'sidebar-brand')]),
        B('Home', 'sidebar-nav sidebar-nav-active', graphic=box(18, 18), maxW='max'),
        B('Library', 'sidebar-nav', graphic=box(18, 18), maxW='max'),
        B('Testing', 'sidebar-nav sidebar-testing', graphic=box(18, 18), maxW='max'),
        n('Region', 'sidebar-divider'), n('Region', vgrow='ALWAYS'),
        n('HBox', 'sidebar-strip', children=[
            n('VBox', 'sidebar-strip-cell', spacing=5, hgrow='ALWAYS', children=[L('VELO+', 't-overline sidebar-plus-label'), L('Active', 'sidebar-strip-value')]),
            n('VBox', 'sidebar-strip-cell', spacing=5, hgrow='ALWAYS', children=[L('COINS', 't-overline'), L('4,250', 'sidebar-strip-value')])])])
    return scene('nav', 900, 760, n('BorderPane', 'root', children=[
        n('HBox', slot='left', spacing=24, padding=[16, 0, 16, 16], children=[bar, rail]),
        n('VBox', slot='center', padding=[24, 32, 22, 32], spacing=10, children=[L('Home', 'page-title'), L(LOREM, 't-muted', wrap=True)])]))


def buttons():
    classes = ['', 'primary-button', 'ghost-button', 'button-compact', 'secondary-button', 'danger-button', 'accent-button', 'chip', 'segmented-button',
               'link-button', 'icon-action-button', 'home-play-button', 'title-menu-button', 'account-badge', 'filter-chip', 'tab-button', 'pill-button']
    rows = [n('HBox', spacing=10, alignment='CENTER_LEFT', children=[
        B('Play', c), B('A longer button label', c), B('', c, graphic=box(16, 16)), B('With icon', c, graphic=box(16, 16)),
        B('Disabled', c, disabled=True), L(c or 'plain', 't-muted')]) for c in classes]
    return scene('buttons', 900, 900, n('VBox', 'root', spacing=8, padding=20, children=rows))


def text():
    classes = ['', 'page-title', 'panel-title', 't-title', 't-strong', 't-muted', 't-overline', 't-mono', 'settings-card-title', 'settings-row-label',
               'settings-row-hint', 'field-label', 'home-greet-name', 'home-greet-over', 'badge', 'kbd', 'section-title', 'stat-value', 'coins-pill-text']
    kids = []
    for c in classes:
        kids.append(L('Velo Client — 1.6.1 Ägq', c))
        kids.append(L(LOREM, c, wrap=True, maxW=330))
        kids.append(L(LOREM, c, maxW=170))
    return scene('text', 1000, 1900, n('VBox', 'root', spacing=4, padding=16, fill=False, children=kids))


def forms(w):
    kids = [
        n('HBox', spacing=10, children=[n('TextField', text='My profile', hgrow='ALWAYS'), n('ComboBox', items=['Vanilla', 'Fabric', 'NeoForge (very long loader name)'], selected=1), B('Create', 'primary-button')]),
        n('TextArea', text='line one\nline two', rows=4, wrap=True),
        n('CheckBox', text='Show snapshots', selected=True), n('CheckBox', text='A check box with a long label that wraps', wrap=True, maxW=200),
        n('RadioButton', text='Release', selected=True), n('ToggleButton', text='Grid', selected=True),
        n('Slider', value=30), n('ProgressBar', progress=0.7), n('ProgressBar', progress=1, maxW='max'),
        n('TitledPane', text='What gets sent', content=n('VBox', padding=10, children=[L('Logs and your mod list.')])),
        n('TitledPane', text='Closed section', expanded=False, content=L('hidden'))]
    return scene(f'forms_{w}', w, 760, n('VBox', 'root', spacing=12, padding=20, children=kids))


def layouts():
    grid = n('GridPane', hgap=12, vgap=8, children=[
        L('Name', 'field-label', col=0, row=0), n('TextField', text='x', col=1, row=0, hgrow='ALWAYS'),
        L('Version', 'field-label', col=0, row=1), n('ComboBox', items=['1.21.11', '26.2'], selected=0, col=1, row=1),
        L(LOREM, col=0, row=2, cspan=2, wrap=True), B('Save', col=1, row=3)])
    cards = n('HBox', spacing=14, children=[
        n('VBox', 'card', spacing=6, hgrow='ALWAYS', children=[L('One', 't-strong'), L(LOREM, 't-muted', wrap=True), B('Open')]),
        n('VBox', 'card', spacing=6, hgrow='ALWAYS', children=[L('Two', 't-strong'), L('short', 't-muted'), B('Open')]),
        n('VBox', 'card-2', spacing=6, hgrow='SOMETIMES', children=[L('Three', 't-strong'), n('Region', vgrow='ALWAYS'), B('Open', maxW='max')])])
    flow = n('FlowPane', hgap=8, vgap=8, children=[B(s, 'chip') for s in ['All', 'Capes', 'Wings', 'Auras', 'Emotes', 'Pets', 'Hats', 'Bodywear', 'Badges', 'Kill effects', 'Loading screens', 'Skins']])
    stack = n('StackPane', 'card', prefH=120, children=[L('center'), L('tl', align='TOP_LEFT'), L('br', align='BOTTOM_RIGHT', m=[0, 7, 5, 0]), L('cl', align='CENTER_LEFT')])
    return scene('layouts', 720, 860, n('VBox', 'root', spacing=16, padding=20, children=[grid, cards, flow, stack,
                 n('HBox', spacing=10, alignment='BASELINE_LEFT', children=[L('Big', 'page-title'), L('small', 't-muted'), B('btn')]),
                 n('HBox', spacing=7.5, padding=3.25, alignment='CENTER', children=[box(10.5, 10), L('fraction'), box(33.3, 12)])]))


def scrolls():
    rows = [n('HBox', 'server-card', spacing=12, alignment='CENTER_LEFT', children=[box(48, 48), n('VBox', spacing=2, hgrow='ALWAYS', children=[
        L(f'Server {i}', 't-strong'), L(LOREM, 't-muted')]), B('Join', 'primary-button')]) for i in range(12)]
    a = n('ScrollPane', fitW=True, hbar='NEVER', prefH=300, content=n('VBox', spacing=8, children=rows[:8]))
    b = n('ScrollPane', fitW=True, hbar='NEVER', prefH=200, content=n('VBox', spacing=8, children=rows[8:9]))
    c = n('ScrollPane', prefH=140, content=n('HBox', spacing=8, children=[box(200, 100) for _ in range(6)]))
    d = n('ScrollPane', fitW=True, fitH=True, prefH=120, content=n('StackPane', children=[L('fit both')]))
    return scene('scrolls', 640, 900, n('VBox', 'root', spacing=12, padding=20, children=[a, b, c, d]))


def dialogs():
    out = []
    cases = [
        ('dialog_confirm', n('DialogPane', 'velo-dialog', header='Delete profile', contentText='This removes its mods and worlds. This cannot be undone.', buttons=['OK', 'CANCEL'])),
        ('dialog_message', n('DialogPane', 'velo-dialog', contentText='Done.', buttons=['OK'])),
        ('dialog_form', n('DialogPane', 'velo-dialog', header='Add server', buttons=['Save', 'CANCEL'], content=n('VBox', spacing=8, prefW=420, children=[
            L('NAME', 'field-label'), n('TextField', prompt='My server'), L('ADDRESS', 'field-label'), n('TextField', text='play.example.net'),
            n('CheckBox', text='Use the server resource pack', selected=True)]))),
        ('dialog_long', n('DialogPane', 'velo-dialog', header='A very long dialog heading that has to wrap onto a second line to fit', contentText=LOREM + ' ' + LOREM, buttons=['YES', 'NO', 'CANCEL'])),
    ]
    for name, d in cases:
        d['maxW'] = 'pref'
        d['maxH'] = 'pref'
        out.append(scene(name, 800, 600, n('StackPane', 'root', children=[d])))
    return out


def ridgelines():
    # RidgelineView builds its whole picture from SplittableRandom: every star, cloud and ridge step has to match
    return [scene(f'ridgeline_{w}', w, h, n('VBox', 'root', children=[n('RidgelineView', prefW=w, prefH=h)])) for w, h in ((792, 520), (1200, 700))]


def css_sweep():
    """One isolated Label, Button and filled VBox per selector chain of the stylesheet."""
    src = re.sub(r'/\*.*?\*/', '', open(CSS).read(), flags=re.S)
    internal = {'scroll-bar', 'thumb', 'track', 'viewport', 'arrow', 'arrow-button', 'increment-button', 'decrement-button', 'increment-arrow',
                'decrement-arrow', 'bar', 'box', 'mark', 'radio', 'dot', 'content', 'list-view', 'list-cell', 'combo-box-popup', 'menu-item', 'context-menu',
                'tab', 'tab-pane', 'tab-header-area', 'tab-header-background', 'headers-region', 'tab-label', 'tab-content-area', 'focus-indicator',
                'dialog-pane', 'button-bar', 'header-panel', 'titled-pane', 'title', 'corner', 'axis', 'scroll-pane', 'combo-box', 'combo-box-base',
                'text-field', 'text-area', 'check-box', 'radio-button', 'slider', 'progress-bar', 'progress-indicator', 'tooltip', 'root', 'text-input',
                'password-field', 'percentage', 'separator', 'line', 'spinner', 'color-picker', 'date-picker', 'menu-button', 'container', 'graphic-container', 'label', 'button'}
    chains = []
    seen = set()
    for m in re.finditer(r'([^{}]+)\{', src):
        for sel in m.group(1).split(','):
            sel = sel.strip().replace('>', ' ')
            parts = sel.split()
            chain = []
            ok = bool(parts)
            for p in parts:
                if not re.fullmatch(r'(\.[A-Za-z0-9_-]+)+(:[a-z-]+)*', p):
                    ok = False
                    break
                classes = [c for c in p.split(':')[0].split('.') if c]
                chain.append(classes)
            if not ok:
                continue
            last = chain[-1]
            if any(c in internal for cs in chain for c in cs if c not in ('label', 'button', 'root')):
                continue
            key = json.dumps(chain)
            if key not in seen:
                seen.add(key)
                chains.append(chain)
    scenes = []
    per, cols = 24, 4
    for start in range(0, len(chains), per):
        kids = []
        for i, chain in enumerate(chains[start:start + per]):
            last = chain[-1]
            is_button = any('button' in c or c in ('chip', 'nav-item', 'sidebar-nav') for c in last)
            leaf = lambda t, extra=[]: n(t, extra + last, text='Velo 1.21 Ag')
            first = leaf('Button', ['button']) if is_button else leaf('Label', ['label'])
            other = leaf('Label', ['label']) if is_button else leaf('Button', ['button'])
            holder = n('VBox', last, children=[L('first line'), L('second')])
            group = n('VBox', spacing=3, fill=False, children=[first, other, holder])
            for cs in reversed(chain[:-1]):
                group = n('VBox', cs, fill=False, children=[group])
            group['x'] = 10 + (i % cols) * 400
            group['y'] = 10 + (i // cols) * 220
            kids.append(group)
        scenes.append(scene(f'sweep_{start // per:02d}', 1600, 1340, n('Pane', 'root', children=kids)))
    return scenes


MONO = "-fx-font-family: 'Monocraft'; -fx-font-size: 13px; -fx-fill: white;"


def requests():
    """Constructs screen agents asked about."""
    icon = box(15, 15)
    menu = n('HBox', None, spacing=10, children=[
        n('MenuButton', 'glass-button', text='Import', graphic=icon),
        n('MenuButton', 'profile-menu glass-button', text='Profile', graphic=box(15, 15)),
        n('MenuButton', None, text='Plain'),
        B('Import', 'glass-button', graphic=box(15, 15)),
    ])
    baseline = n('HBox', None, spacing=8, alignment='BASELINE_LEFT', prefW=500, maxW=500, children=[
        L('Installed packs', 'section-title'), n('Region', hgrow='ALWAYS'), B('Add', 'glass-button'), L('small', 'settings-row-label')])
    flows = n('VBox', None, spacing=8, prefW=420, maxW=420, fill=True, children=[
        n('TextFlow', None, lineSpacing=1, children=[n('Text', None, text='A Minecraft Server', style=MONO), n('Text', None, text=' - struck', style=MONO, strike=True)]),
        n('TextFlow', None, lineSpacing=1, children=[n('Text', None, text='Line one\nline two', style=MONO)]),
        n('TextFlow', None, children=[n('Text', None, text='Plain words and ', style="-fx-font-size: 13px; -fx-fill: white;"),
                                      n('Text', None, text='some code', style="-fx-font-family: 'Geist Mono'; -fx-font-size: 12.5px; -fx-fill: white;"),
                                      n('Text', None, text=' and ', style="-fx-font-size: 13px; -fx-fill: white;"),
                                      n('Text', None, text='bold', style="-fx-font-size: 13px; -fx-font-weight: bold; -fx-fill: white;")]),
        n('TextFlow', None, children=[n('Text', None, text='Geist run ', style="-fx-font-family: 'Geist'; -fx-font-size: 14px; -fx-fill: white;"),
                                      n('Text', None, text='mono', style="-fx-font-family: 'Geist Mono Medium'; -fx-font-size: 12px; -fx-fill: white;")]),
    ])
    others = n('HBox', None, spacing=12, children=[
        n('ProgressIndicator', None, prefW=16, prefH=16, value=-1),
        n('ProgressIndicator', None, prefW=16, prefH=16, value=0.5),
        n('Group', None, children=[n('Arc', None, r=20, length=360)]),
        n('Group', None, children=[n('Arc', None, r=20, length=-360)]),
        n('Spinner', None, prefW=120),
        n('Spinner', None),
        n('ComboBox', None, items=['News', 'Update'], selected=0, editable=True, prefW=160),
        n('ComboBox', None, items=['News', 'Update'], selected=1, prefW=160),
    ])
    pickers = n('HBox', None, spacing=12, prefH=80, minH=80, children=[
        n('ColorPicker', None, value='#d7262d'),
        n('ColorPicker', 'button swatch-picker', value='#4f7dff', style='-fx-color-label-visible: false;'),
        n('ColorPicker', 'swatch-picker', value='#00ff00'),
    ])
    door = lambda quad, dim=None, **kw: n('StackPane', None, prefW=120, prefH=80, minW=120, minH=80, maxW=120, maxH=80, persp=dict(quad=quad, **({'dim': dim} if dim is not None else {})), style='-fx-background-color: #c8202e; -fx-background-radius: 6; -fx-border-color: #f2c24a; -fx-border-width: 3; -fx-border-radius: 6;', children=[L('OPEN', None, style='-fx-text-fill: white;')])
    doors = n('HBox', None, spacing=30, padding=[20, 20, 20, 20], children=[
        door([0, 0, 120, 0, 120, 80, 0, 80]),
        door([0, 0, 95, -9, 95, 89, 0, 80], -0.2),
        door([0, 0, 40, -16, 40, 96, 0, 80], -0.45),
        door([10, 5, 110, -5, 125, 85, 0, 70]),
    ])
    swatch = lambda adj, color: n('Region', None, minW=44, minH=30, maxW=44, maxH=30, adjust=adj, style=f'-fx-background-color: linear-gradient(to right, {color}, #3a86ff); -fx-background-radius: 6;')
    adjusts = n('HBox', None, spacing=8, children=[swatch(a, c) for a, c in (
        ([0, 0, 0, 0], '#e63946'), ([0, 0, -0.45, 0], '#e63946'), ([0, 0, 0.4, 0], '#e63946'), ([0.3, 0, 0, 0], '#e63946'), ([-0.5, 0, 0, 0], '#2a9d8f'),
        ([0, -0.85, -0.1, 0], '#f4a261'), ([0, 0.6, 0, 0], '#8ecae6'), ([0, 0, 0, 0.5], '#f4a261'), ([0, 0, 0, -0.5], '#f4a261'), ([0.1, 0.3, -0.2, 0.2], '#c77dff'))])
    return [scene('requests', 900, 640, n('VBox', 'root', spacing=18, padding=16, fill=False, children=[menu, baseline, flows, others, pickers, doors, adjusts]))]


def main():
    out = os.path.join(HERE, 'corpus')
    os.makedirs(out, exist_ok=True)
    screens = [nav(), topbar(1200), topbar(760), store(), settings(900), settings(560), buttons(), text(), forms(720), forms(420), layouts(), scrolls()] + dialogs() + ridgelines()
    for name, scenes in (('screens', screens), ('sweep', css_sweep()), ('requests', requests())):
        json.dump({'scenes': scenes}, open(os.path.join(out, name + '.json'), 'w'), indent=1)
        print(name, len(scenes), 'scenes')


main()
