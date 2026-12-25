#!/usr/bin/env python3
"""Builds the synthetic home the data-layer gate runs in: `fixtures.py <home>`. Nothing here is a real user's data."""
import gzip, hashlib, json, os, shutil, sqlite3, struct, sys, time, zipfile, zlib
from pathlib import Path

# fixed zip timestamps, so both homes get identical archives
zipfile.time.localtime = lambda *a: time.gmtime(1700000000)
home = Path(sys.argv[1])
port = sys.argv[2] if len(sys.argv) > 2 else '9'
shutil.rmtree(home, ignore_errors=True)
root = home / '.velo-client-dev'


def w(path, text='', binary=False):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(text if binary else text.encode())


def png(width, height, seed=0):
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xFFFFFFFF)
    rows = b''.join(b'\0' + bytes(((x * 7 + y * 13 + seed) % 256) if c < 3 else 255 for x in range(width) for c in range(4)) for y in range(height))
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b'')


def nbt_level(name, game_type, hardcore, last_played):
    def s(v):
        b = v.encode()
        return struct.pack('>H', len(b)) + b
    body = b'\x08' + s('LevelName') + s(name) + b'\x03' + s('GameType') + struct.pack('>i', game_type) + b'\x01' + s('hardcore') + bytes([hardcore])
    body += b'\x04' + s('LastPlayed') + struct.pack('>q', last_played) + b'\x09' + s('list') + b'\x03' + struct.pack('>i', 2) + struct.pack('>ii', 1, 2)
    body += b'\x06' + s('d') + struct.pack('>d', 1.5) + b'\x00'
    return gzip.compress(b'\x0a' + s('') + b'\x0a' + s('Data') + body + b'\x00')


config = root / 'config'
w(config / 'interface.json', '{\n  "sounds": false,\n  "titleMusic": true,\n  "guides": true\n}')
w(config / 'og-badge.json', '{"use":true,"eligible":false}')
w(config / 'plus-badge.json', '{"show": false}')
w(config / 'theme.json', '{"themeName":"Mine","moduleColorOverrides":{}}')
w(config / 'custom-themes.json', json.dumps({'themes': [{'name': 'Mine', 'background': -15000000, 'surface': -14000000, 'accentStart': -2000000, 'accentEnd': -3000000,
                                                         'text': -100, 'cornerRadius': 14, 'blurIntensity': 0.7, 'animationSpeed': 1.25, 'panelOpacity': 0.5}]}))
w(config / 'network.json', '{"serverUrl": "https://client.asteriasmp.net/"}')
w(config / 'launcher-settings.json', '{"memoryMode": "FIXED", "fixedMemoryMb": 6144}')
w(root / 'manifest.json', json.dumps({'modules': [{'id': 'fps', 'displayName': 'FPS', 'description': 'Shows <fps>', 'category': 'HUD', 'safetyTag': 'safe', 'defaultEnabled': True},
                                                     {'id': 'zoom', 'displayName': 'Zoom', 'description': 'z', 'category': 'Utility', 'safetyTag': None, 'defaultEnabled': False}]}))
w(root / 'profiles' / 'hypixel.json', json.dumps({'name': 'Hypixel', 'addressPatterns': ['*.hypixel.net', 'mc.test:25566'], 'safeMode': True, 'moduleStates': {'fps': True, 'zoom': False}}))
w(root / 'profiles' / 'broken.json', '{ not json')
w(root / 'saved-profiles' / 'taken.json', '{}')

# instances with installed-mods registries
inst = root / 'instances' / 'inst-one'
w(inst / 'instance.json', json.dumps({'id': 'inst-one', 'name': 'One', 'mcVersion': '1.21.11', 'icon': {'kind': 'BUILTIN', 'value': 'sword'}, 'createdAtEpochMillis': 1700000000000, 'ramMaxMb': 4096}))
for f in ('a.jar', 'c.jar.disabled', 'velo-client-1.jar', 'fabric-api-0.1.jar', 'loose.jar'):
    w(inst / 'mods' / f, b'x' + f.encode(), True)
w(inst / 'installed-mods.json', json.dumps([
    {'projectId': 'P1', 'versionId': 'V1', 'filename': 'a.jar', 'title': 'Alpha <mod>', 'description': 'd', 'iconUrl': 'https://x/i.png', 'versionNumber': '1.0', 'projectType': 'mod'},
    {'projectId': 'P2', 'versionId': 'V2', 'filename': 'b.jar', 'title': 'Missing', 'projectType': 'mod'},
    {'projectId': 'P3', 'versionId': 'V3', 'filename': 'c.jar', 'title': 'Charlie', 'projectType': 'mod'},
    {'projectId': 'P4', 'versionId': 'V4', 'filename': 'velo-client-1.jar', 'title': 'Velo', 'projectType': 'mod'}, None], indent=2))
w(inst / 'installed-resourcepacks.json', '[{"projectId":"R1","versionId":"RV","filename":"pack.zip","title":"Pack","projectType":"resourcepack"}]')
w(inst / 'resourcepacks' / 'pack.zip', b'zip', True)
w(inst / 'applied-modpack.json', '{"projectId":"MP","versionId":"MV","title":"Pack & Co","versionNumber":"2.0","iconUrl":null}')
w(inst / 'options.txt', 'maxFps:120\nfov:0.5\n')
w(inst / 'config' / 'a.toml', 'x=1', )
w(inst / 'saves' / 'World A' / 'level.dat', nbt_level('Alpha World', 1, 0, 1700000500000), True)
w(inst / 'saves' / 'World A' / 'icon.png', png(4, 4), True)
w(inst / 'saves' / 'World B' / 'level.dat', nbt_level('Beta', 3, 1, 1700000900000), True)
w(inst / 'saves' / 'Broken' / 'level.dat', b'not gzip', True)
w(inst / 'saves' / 'NoLevel' / 'x.txt', 'x')
w(inst / 'saves' / 'World A' / 'datapacks' / '.velo-datapacks.json', '[{"projectId":"D1","versionId":"DV","filename":"d.zip","title":"DP"},{"filename":"x.zip"}]')

# skins
skins = root / 'skins'
skin_png = png(64, 64, 3)
w(skins / 'aaaa1111.png', skin_png, True)
w(skins / 'library.json', json.dumps({'skins': [{'id': 'aaaa1111', 'name': 'Steve', 'slim': False, 'added': 1700000000000}, {'id': 'gone', 'name': 'Gone', 'slim': True, 'added': 1}], 'equippedId': 'aaaa1111'}, indent=2))
w(home / 'skin-same.png', skin_png, True)
w(home / 'skin-new.png', png(64, 32, 9), True)
w(home / 'skin-bad.png', png(10, 10), True)

# the server's cosmetics catalog as the launcher caches it
sha = lambda s: hashlib.sha256(s.encode()).hexdigest()
files = {n: sha(n) for n in ('mesh', 'texture', 'preview', 'gif', 'card', 'anim', 'mask', 'model', 'sheet', 'gifnew')}
catalog = {'items': [
    {'id': 'wings_foo', 'type': 'wings', 'name': 'Foo Wings', 'description': 'Dd', 'price': 100, 'inStore': True, 'collection': 'c1', 'accent': '#112233', 'glow': True,
     'files': {k: files[k] for k in ('mesh', 'texture', 'preview')}, 'scale': 0.8, 'offsetY': -0.25, 'availableUntil': 1800000000000, 'style': 'mech'},
    {'id': 'wings_other', 'type': 'wings', 'name': 'Bar', 'price': 0, 'inStore': False, 'collection': 'zzz'},
    {'id': 'cape_black_pattern', 'type': 'cape', 'name': 'Digitized 2', 'price': 0, 'inStore': True, 'files': {'gif': files['gif'], 'card': files['card']}},
    {'id': 'cape_new', 'type': 'cape', 'name': 'New Cloak', 'description': None, 'price': 500, 'inStore': True, 'files': {'gif': files['gifnew']}},
    {'id': 'aura_orbit', 'type': 'aura', 'name': 'Orbit X', 'price': 1500, 'inStore': True, 'accent': '#abcdef'},
    {'id': 'aura_ember', 'type': 'aura', 'description': 'Hot', 'inStore': False},
    {'id': 'killfx_shatter', 'type': 'killfx', 'price': 100, 'inStore': False},
    {'id': 'emote_wave', 'type': 'emote', 'name': 'Wave', 'price': 300, 'inStore': True, 'files': {'anim': files['anim']}},
    {'id': 'wear_cap', 'type': 'wear', 'slot': 'head', 'name': 'Cap', 'model': {'bone': 'head', 'mirror': None}, 'files': {'mask': files['mask'], 'model': files['model']}, 'inStore': True, 'price': 5},
    {'id': 'wear_glasses', 'type': 'wear', 'slot': 'face', 'name': 'Specs', 'model': {'bone': 'head', 'mirror': 'head2'}, 'files': {}, 'inStore': False},
    {'id': 'pet_ember', 'type': 'pet', 'price': 2000, 'inStore': True, 'description': 'x', 'files': {'sheet': files['sheet'], 'preview': files['preview']}},
    {'id': 'pet_panda', 'type': 'pet'}],
    'collections': [{'id': 'c1', 'name': 'Coll One', 'tag': 'NEW', 'description': 'dd'}, {'id': 'c0', 'name': 'Old'}], 'featured': 'c1'}
w(root / 'cache' / 'cosmetics' / 'launcher-catalog.json', json.dumps(catalog))
w(root / 'cache' / 'cosmetics' / 'files' / files['anim'], json.dumps({'fps': 20, 'loop': True, 'frames': [[[0, 1, 2, 3, 4, 5]] * 6, [[1, 2, 3, 4, 5, 6.5]] * 6, [[9, 8, 7, 6, 5, 4]] * 6],
                                                                   'events': [{'t': 0.5, 'fx': 1, 'shape': ['heart', 'star'], 'color': ['#ff0000'], 'speed': 2, 'radius': 0.5, 'count': 7, 'at': 'head', 'text': 'hi'},
                                                                              {'t': 1, 'sound': 'x'}, {'t': 1.5, 'fx': 1}]}))
w(root / 'cache' / 'cosmetics' / 'files' / files['preview'], png(2, 2), True)
w(root / 'cache' / 'cosmetics' / 'files' / files['card'], png(3, 3), True)
w(root / 'cache' / 'cosmetics' / 'files' / files['gifnew'], b'GIF89a-new', True)

# server rules (fresh, so no refresh is started)
w(root / 'cache' / 'server-profiles.json', json.dumps({'profiles': [
    {'id': 'hy', 'name': 'Hypixel', 'addresses': ['*.hypixel.net', 'play.test:25566'], 'forbid': [{'match': 'id', 'value': 'loosemod', 'label': 'Loose Mod'}, {'match': 'file', 'value': 'alpha'}],
     'recommend': [{'match': 'modrinth', 'value': 'p3'}, {'match': 'id', 'value': 'sodium', 'label': 'Sodium'}], 'note': 'Careful'}]}))
# a mod jar with a fabric.mod.json
with zipfile.ZipFile(inst / 'mods' / 'loose.jar', 'w') as z:
    z.writestr('fabric.mod.json', json.dumps({'id': 'LooseMod', 'name': 'Loose Mod Name', 'depends': {'minecraft': '~1.21'}}))

# a world to import (folder + zip) and a modpack
src = home / 'import-src'
w(src / 'My World' / 'level.dat', nbt_level('Imp', 0, 0, 5), True)
w(src / 'My World' / 'session.lock', 'lock')
w(src / 'My World' / 'region' / 'r.0.0.mca', b'\0' * 100, True)
with zipfile.ZipFile(home / 'world.zip', 'w') as z:
    z.writestr('Wrapped/level.dat', nbt_level('Zip', 2, 0, 6))
    z.writestr('Wrapped/session.lock', 'x')
    z.writestr('Wrapped/data/x.dat', 'data')
    z.writestr('__MACOSX/Wrapped/level.dat', 'junk')
with zipfile.ZipFile(home / 'flat.zip', 'w') as z:
    z.writestr('level.dat', nbt_level('Flat', 0, 0, 6))
with zipfile.ZipFile(home / 'evil.zip', 'w') as z:
    z.writestr('../escape.txt', 'x')
with zipfile.ZipFile(home / 'pack.mrpack', 'w') as z:
    z.writestr('modrinth.index.json', json.dumps({'formatVersion': 1, 'game': 'minecraft', 'versionId': '1.2', 'name': 'Test Pack', 'summary': 's',
                                                   'files': [{'path': 'mods/serveronly.jar', 'hashes': {'sha1': 'x'}, 'env': {'client': 'unsupported', 'server': 'required'}, 'downloads': ['http://127.0.0.1:%s/files/x' % port], 'fileSize': 1},
                                                             {'path': '../../escape.jar', 'hashes': {}, 'downloads': ['http://127.0.0.1:%s/files/y' % port], 'fileSize': 1},
                                                             {'path': 'mods/nodownload.jar', 'downloads': [], 'fileSize': 0},
                                                             {'path': 'mods/real.jar', 'hashes': {'sha1': hashlib.sha1(b'real jar bytes').hexdigest()}, 'downloads': ['http://127.0.0.1:%s/files/real.jar' % port], 'fileSize': 14},
                                                             {'path': 'config/nested/real.txt', 'hashes': {}, 'env': {'client': 'required'}, 'downloads': ['http://127.0.0.1:%s/files/real.jar' % port], 'fileSize': 14}],
                                                   'dependencies': {'minecraft': '1.21.11', 'fabric-loader': '0.19.5'}}))
    z.writestr('overrides/config/over.txt', 'o')
    z.writestr('overrides/options.txt', 'o')
    z.writestr('client-overrides/options.txt', 'client wins')
    z.writestr('overrides/../evil.txt', 'e')
w(home / 'serve' / 'files' / 'real.jar', b'real jar bytes', True)
shutil.copy(home / 'pack.mrpack', home / 'serve' / 'files' / 'pack.mrpack')
with zipfile.ZipFile(home / 'generic.zip', 'w') as z:
    z.writestr('some/deep/sodium.jar', 'jar')
    z.writestr('config/x.cfg', 'c')
    z.writestr('stuff/config/y.cfg', 'c')
    z.writestr('readme.txt', 'r')
with zipfile.ZipFile(home / 'schem.json.zip', 'w'):
    pass

# a GIF with disposal methods and transparency (hand-written LZW-free: uses PIL if present)
try:
    from PIL import Image
    frames = []
    for i in range(4):
        im = Image.new('RGBA', (64, 32), (0, 0, 0, 0))
        for x in range(8 + i * 8):
            for y in range(10):
                im.putpixel((x, y), (255 - i * 40, 20 * i, 200, 255))
        frames.append(im)
    frames[0].save(home / 'anim.gif', save_all=True, append_images=frames[1:], duration=[30, 100, 10, 250], loop=0, disposal=[1, 2, 3, 0], transparency=0)
    big = Image.new('RGBA', (256, 128), (0, 0, 0, 0))
    for x in range(256):
        for y in range(128):
            big.putpixel((x, y), ((x * 3) % 256, (y * 5) % 256, (x + y) % 256, 255 if (x // 7 + y // 5) % 3 else 0))
    big.save(home / 'big.gif', save_all=True, append_images=[big.rotate(90).resize((256, 128))], duration=[100, 60], loop=0)
except ImportError:
    print('no PIL: GIF checks skipped', file=sys.stderr)

# cloaks to import
w(home / 'cape128.png', png(128, 64, 5), True)
w(home / 'cape-bad.png', png(100, 60, 5), True)
w(home / 'cape-square.png', png(128, 128, 2), True)

# a fake SQLite database (NoRisk's app.db) with a WAL
nr = home / '.local' / 'share' / 'noriskclientv3'
(nr / 'meta' / 'mod_cache').mkdir(parents=True)
(nr / 'profiles' / 'p1').mkdir(parents=True)
(nr / 'profiles' / 'p2' / 'custom_mods').mkdir(parents=True)
w(nr / 'profiles' / 'p2' / 'custom_mods' / 'cm.jar', 'x')
w(nr / 'profiles' / 'p1' / 'optionsNRC.json', '{"_meta":{"lastLaunchedVersion":"26.2"}}')
for f in ('sodium-abc123456.jar', 'nrc-client-1.jar', 'added-mod.jar', 'wavey-capes-IDENT99.jar', 'sodium-other.jar'):
    w(nr / 'meta' / 'mod_cache' / f, 'jar')
w(nr / 'norisk_modpacks.json', json.dumps({'packs': {
    'norisk-prod': {'mods': [
        {'id': 'sodium', 'source': {'type': 'modrinth'}, 'compatibility': {'26.2': {'fabric': {'identifier': 'abc123456'}}, '1.21.11': {'fabric': {'identifier': 'zzz'}}}},
        {'id': 'waveycapes', 'source': {'type': 'modrinth'}, 'compatibility': {'26.2': {'fabric': {'identifier': 'IDENT99'}}}},
        {'id': 'nrc-x', 'compatibility': {}}, {'id': 'excluded', 'compatibility': {'26.2': {'fabric': {'filename': 'sodium-other.jar'}}}},
        {'id': 'fetchme', 'source': {'type': 'modrinth'}, 'compatibility': {'26.2': {'fabric': {'identifier': 'VERSIONID1'}}}}], 'excludeMods': ['excluded']},
    'child': {'inheritsFrom': 'norisk-prod', 'mods': [{'id': 'extra', 'compatibility': {'26.2': {'fabric': {'filename': 'added-mod.jar'}}}}]}}}))
db = nr / 'meta' / 'app.db'
c = sqlite3.connect(db)
c.execute('PRAGMA page_size=1024')
c.execute('CREATE TABLE profiles (id TEXT PRIMARY KEY, name TEXT NOT NULL, path TEXT, game_version TEXT, loader TEXT, selected_norisk_pack_id TEXT, n INTEGER, r REAL, b BLOB)')
c.execute('CREATE TABLE profile_mods (id INTEGER PRIMARY KEY, profile_id TEXT, file_name TEXT, file_name_override TEXT, enabled INTEGER)')
c.execute('CREATE TABLE profile_disabled_norisk_mods (profile_id TEXT, pack_id TEXT, mod_id TEXT, game_version TEXT)')
c.execute("INSERT INTO profiles VALUES ('id1','Profile One','p1','26.2','fabric','norisk-prod',-5,2.5,x'0102')")
c.execute("INSERT INTO profiles VALUES ('id2','Profile Two','p2','1.21.11','fabric','child',300,0.1,NULL)")
c.execute("INSERT INTO profiles VALUES ('id3','Gone','nowhere','1','fabric',NULL,1,1,NULL)")
c.execute("INSERT INTO profile_mods VALUES (1,'id1','added-mod.jar',NULL,1)")
c.execute("INSERT INTO profile_mods VALUES (2,'id1','sodium-other.jar',NULL,0)")
c.execute("INSERT INTO profile_disabled_norisk_mods VALUES ('id2','child','sodium','1.21.11')")
for i in range(300):
    c.execute('INSERT INTO profile_mods VALUES (?,?,?,?,1)', (10 + i, 'other', 'filler-%03d-%s.jar' % (i, 'x' * 40), None))
c.commit()
c.execute('PRAGMA journal_mode=WAL')
c.execute("INSERT INTO profiles VALUES ('id4','From WAL','p1','26.2','fabric','norisk-prod',7,1.0,NULL)")
c.commit()
# keep the WAL: copy database and log while the connection is still open
shutil.copy(db, str(db) + '.keep')
shutil.copy(str(db) + '-wal', str(db) + '.keep-wal')
c.close()
for suffix in ('', '-wal', '-shm'):
    if Path(str(db) + suffix).exists():
        os.remove(str(db) + suffix)
os.replace(str(db) + '.keep', db)
os.replace(str(db) + '.keep-wal', str(db) + '-wal')

# other launchers' folders for ClientImport.detect
# real Fabric jars in Prism's instance: which ones the import copies without Modrinth
ranges = {'exact': '1.21.11', 'tilde': '~1.21', 'ge': '>=1.21.11', 'star': '*', 'list': ['1.20.1', '1.21.11'], 'x': '1.21.x', 'old': '1.20.1', 'older': '<1.21', 'prefix': '1.21.1',
          'space': '>=1.21 <1.22', 'caret': '^1.21.11', 'none': None, 'num': ['~1.21.1']}
modsdir = home / '.local' / 'share' / 'PrismLauncher' / 'instances' / 'PrismInst' / '.minecraft' / 'mods'
modsdir.mkdir(parents=True, exist_ok=True)
def jar(name, meta, extra=None):
    with zipfile.ZipFile(modsdir / name, 'w') as z:
        if meta is not None:
            z.writestr('fabric.mod.json', json.dumps(meta))
        for n, t in (extra or {}).items():
            z.writestr(n, t)
for key, value in ranges.items():
    jar('r-%s.jar' % key, {'id': 'r_' + key, 'name': 'R ' + key, **({'depends': {'minecraft': value}} if value is not None else {})})
jar('dup-a.jar', {'id': 'dupe', 'depends': {'minecraft': '*'}})
jar('dup-b.jar', {'id': 'dupe', 'depends': {'minecraft': '*'}})
jar('lib-module.jar', {'id': 'fabric-rendering-v1'})
jar('extras.jar', {'id': 'mixinextras'})
jar('theirs.jar', {'id': 'oneconfig-v1'})
jar('velo-client-9.jar', {'id': 'velo'})
jar('foreign.jar', {'id': 'foreign'}, {'com/moonsworth/A.class': 'x'})
jar('forge-only.jar', None, {'META-INF/mods.toml': 'modId="some_mod"\n'})
tie = home / '.technic' / 'modpacks' / 'Tie'
w(tie / 'mods' / 'a-1.20.1.jar', 'j')
w(tie / 'mods' / 'b-1.19.2.jar', 'j')
mc = home / '.minecraft'
w(mc / 'options.txt', 'fov:0.7\nkey_key.jump:key.keyboard.space\nbroken line\n:nokey\n')
w(mc / 'servers.dat', b'dat', True)
w(mc / 'mods' / 'sodium-fabric-0.8.9+mc26.1.1.jar', 'j')
w(mc / 'mods' / 'appleskin-fabric-mc1.21.11-3.0.8.jar', 'j')
w(mc / 'mods' / 'appleskin2-fabric-mc1.21.11-3.0.8.jar', 'j')
w(mc / 'mods' / 'dependencies' / 'fabric-entity-events-v1-3.0.5+4ebb5c083e-c57b74e2adb457ee.jar', 'j')
w(mc / 'resourcepacks' / 'a.zip', 'z')
w(mc / 'resourcepacks' / 'folder' / 'pack.mcmeta', '{}')
w(mc / 'shaderpacks' / 'sh.zip', 'z')
w(mc / 'saves' / 'W1' / 'level.dat', 'x')
w(mc / 'config' / 'c.json', '{}')
w(mc / 'versions' / 'iso-1.20.4' / 'options.txt', 'x')
w(mc / 'versions' / 'iso-1.20.4' / 'mods' / 'fabric-api-0.97.0+1.20.4.jar', 'j')
w(mc / 'labymod-neo' / 'fabric' / '1.21.1' / 'mods' / 'lm.jar', 'j')
lunar = home / '.lunarclient' / 'profiles' / 'lunar' / '1.21' / 'mods'
w(lunar / 'fabric-1.21.1' / 'mod.jar', 'j')
w(home / '.lunarclient' / 'profiles' / 'lunar' / '1.21' / 'resourcepacks' / 'lp.zip', 'z')
w(home / 'Documents' / 'curseforge' / 'minecraft' / 'Instances' / 'CF Pack' / 'mods' / 'm-1.20.1.jar', 'j')
w(home / 'Documents' / 'curseforge' / 'minecraft' / 'Instances' / 'CF Pack' / 'minecraftinstance.json', json.dumps({'gameVersion': '1.20.1', 'baseModLoader': {'name': 'forge-47.1.0'}}))
pr = home / '.local' / 'share' / 'PrismLauncher' / 'instances' / 'PrismInst'
w(pr / 'instance.cfg', 'InstanceType=OneSix\nname=My Prism\n')
w(pr / 'mmc-pack.json', json.dumps({'components': [{'uid': 'net.minecraft', 'version': '1.21.4'}, {'uid': 'net.fabricmc.fabric-loader', 'version': '0.16'}]}))
w(pr / '.minecraft' / 'mods' / 'p.jar', 'j')
w(pr / '.minecraft' / 'options.txt', 'x')
mr = home / '.local' / 'share' / 'ModrinthApp' / 'profiles' / 'MrProf'
w(mr / 'mods' / 'mr.jar', 'j')
w(mr / 'profile.json', json.dumps({'metadata': {'game_version': '1.20.6', 'loader': 'Fabric'}}))
w(home / '.local' / 'share' / 'Polyfrost' / 'OneClient' / 'clusters' / '1.21.11 fabric' / 'mods' / 'oc.jar', 'j')
w(home / '.var' / 'app' / 'com.example.lunarclient' / '.minecraft' / 'options.txt', 'x')
w(home / '.var' / 'app' / 'com.modrinth.ModrinthApp' / 'data' / 'ModrinthApp' / 'profiles' / 'FP' / 'mods' / 'fp.jar', 'j')

# fake FFmpegs: they log their arguments instead of encoding anything
tools = home / 'fake-tools'
script = """#!/bin/sh
case "$0" in
  *ffmpeg-none) ENC="" ;;
  *ffmpeg-old) ENC="  V....D libx264              libx264 H.264" ;;
  *) ENC="  V....D libx264              libx264 H.264
  V....D libsvtav1            SVT-AV1
  A....D libopus              libopus Opus" ;;
esac
for a in "$@"; do
  case "$a" in
    -version) echo "ffmpeg version fake"; exit 0 ;;
    -encoders) echo "Encoders:"; echo "$ENC"; exit 0 ;;
  esac
done
if [ "$1 $2" = "-hide_banner -i" ] && [ $# -eq 3 ]; then
  if [ "$3" = "missing.mp4" ]; then echo "missing.mp4: No such file or directory"; exit 1; fi
  if [ "$3" = "audio.mp3" ]; then echo "Stream #0:0: Audio: mp3"; exit 1; fi
  cat <<'EOT'
Input #0, mov,mp4, from 'x.mp4':
  Duration: 00:01:02.50, start: 0.000000, bitrate: 3000 kb/s
  Stream #0:0(und): Video: h264 (High), yuv420p, 1920x1080 [SAR 1:1 DAR 16:9], 3000 kb/s, 59.94 fps, 60 tbr, 90k tbn
  Stream #0:1(und): Audio: aac (LC), 48000 Hz, stereo
EOT
  exit 1
fi
{ for a in "$@"; do echo "$a"; done; echo "---"; } >> "$FFLOG"
for last; do :; done
touch "$last"
[ -f "$(dirname "$0")/fail" ] && { echo "first line" >&2; echo "Conversion failed!" >&2; exit 3; }
exit 0
"""
for name in ('ffmpeg', 'ffmpeg-old', 'ffmpeg-none'):
    w(tools / name, script)
    os.chmod(tools / name, 0o755)
w(tools / 'plain' / 'ffmpeg', script)
os.chmod(tools / 'plain' / 'ffmpeg', 0o755)

# what the local server hands out
serve = home / 'serve'
w(serve / 'catalog.json', json.dumps(catalog))
for name in ('mesh', 'texture', 'preview', 'gif', 'card', 'anim', 'mask', 'model', 'sheet'):
    w(serve / 'cosmetics' / files[name], name)   # the file is its name, so its sha256 is right
w(serve / 'cosmetics' / files['gifnew'], 'WRONG CONTENT')   # a checksum mismatch must not be kept
w(serve / 'server-profiles.json', json.dumps({'profiles': [{'id': 'new', 'name': 'Fresh', 'addresses': ['x.test'], 'forbid': [], 'recommend': []}]}))
w(serve / 'shared.json', json.dumps({'name': 'Shared', 'minecraft': '1.21.11', 'by': 'someone', 'mods': [], 'resourcepacks': [], 'shaders': [], 'options': 'fov:0.9\n', 'skipped': 2}))
