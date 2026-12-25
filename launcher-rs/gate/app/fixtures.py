#!/usr/bin/env python3
"""The throwaway home both launchers show: `fixtures.py <home>`. Made-up data only, no real account."""
import json, shutil, sys
from pathlib import Path

home = Path(sys.argv[1])
assert ".cache/velo-rs-gate/app" in str(home), "only inside the gate folder"
shutil.rmtree(home, ignore_errors=True)
root = home / '.velo-client-dev'
NOW = 1796000000000          # a fixed "now" far enough back for "x days ago" texts to be stable within a run


def w(path, data):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(data if isinstance(data, str) else json.dumps(data, indent=2))


config = root / 'config'
# a fake session: the token is a literal placeholder and never expires, so nothing tries to refresh it
w(config / 'account.json', {'accounts': [
    {'minecraftAccessToken': 'fake-token', 'accessTokenExpiresAtEpochMillis': 4102444800000, 'microsoftRefreshToken': 'fake-refresh',
     'uuid': '00000000000040008000000000000001', 'username': 'TestPlayer'},
    {'minecraftAccessToken': 'fake-token-2', 'accessTokenExpiresAtEpochMillis': 4102444800000, 'microsoftRefreshToken': 'fake-refresh-2',
     'uuid': '00000000000040008000000000000002', 'username': 'SecondTester'}],
    'activeUuid': '00000000000040008000000000000001'})
w(config / 'interface.json', {'sounds': False, 'titleMusic': False, 'guides': False})
w(config / 'launcher-settings.json', {})
profiles = [('p-survival', 'Survival', '1.21.11', 'sword', NOW - 9 * 86400000),
            ('p-pvp', 'PvP Practice', '1.21.4', 'diamond', NOW - 6 * 86400000),
            ('p-snapshot', 'Newest', '26.2', 'grass', NOW - 2 * 86400000),
            ('p-legacy', 'Old times', '1.8.9', 'tnt', NOW - 86400000)]
for pid, name, version, icon, created in profiles:
    w(root / 'instances' / pid / 'instance.json',
      {'id': pid, 'name': name, 'mcVersion': version, 'icon': {'kind': 'BUILTIN', 'value': icon}, 'createdAtEpochMillis': created})
    (root / 'instances' / pid / 'mods').mkdir(parents=True, exist_ok=True)
for i in range(3):
    (root / 'instances' / 'p-survival' / 'mods' / f'sample-{i}.jar').write_bytes(b'x')
w(config / 'servers.json', [{'id': 's1', 'name': 'Example SMP', 'host': 'play.example.net', 'port': 25565, 'instanceId': 'p-survival'},
                            {'id': 's2', 'name': 'Practice', 'host': 'pvp.example.org', 'port': 25565},
                            {'id': 's3', 'name': 'Friends World', 'host': 'friends.example.com', 'port': 25570}])
w(config / 'quick_launch.json', [{'instanceId': 'p-survival', 'serverAddress': None, 'lastLaunchedEpochMillis': NOW - 3600000},
                                 {'instanceId': 'p-survival', 'serverAddress': 'play.example.net', 'lastLaunchedEpochMillis': NOW - 7200000},
                                 {'instanceId': 'p-pvp', 'serverAddress': 'pvp.example.org', 'lastLaunchedEpochMillis': NOW - 86400000}])
w(config / 'playtime.json', {'millisByProfile': {'p-survival': 45296000, 'p-pvp': 5400000}, 'sessionsByProfile': {'p-survival': 21, 'p-pvp': 4},
                             'longestSessionMillis': 9000000})

# VELO_GATE_MEDIA=1: clips and screenshots for the Media page (made with FFmpeg's test picture)
import os, subprocess
if os.environ.get('VELO_GATE_MEDIA'):
    game = root / 'instances' / 'p-survival'
    clips, shots = game / 'velo-clips', game / 'screenshots'
    clips.mkdir(parents=True, exist_ok=True)
    shots.mkdir(parents=True, exist_ok=True)

    def ff(*args):
        subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', *map(str, args)], check=True)

    def stamp(path, minutes):
        os.utime(path, (NOW / 1000 - minutes * 60,) * 2)

    source = ['-f', 'lavfi', '-i', 'testsrc=duration=2:size=640x360:rate=20']
    ff(*source, '-c:v', 'mjpeg', '-q:v', '5', clips / 'fight.avi')
    ff(*source, '-pix_fmt', 'yuv420p', clips / 'clip.mp4')
    for name in ('fight', 'clip'):
        ff(*source, '-frames:v', '1', clips / f'{name}.jpg')
    w(clips / 'fight.json', {'seconds': 2.0, 'recap': {'outcome': 'WON', 'opponent': 'Steve', 'durationMillis': 41200, 'hitsDealt': 18, 'hitsTaken': 9,
                                                        'attacks': 25, 'bestCombo': 6, 'crits': 4, 'averageReach': 2.71, 'maxReach': 3.02,
                                                        'damageDealt': 38.0, 'damageTaken': 17.0}})
    w(clips / 'clip.json', {'seconds': 2.0, 'server': 'play.example.net'})
    ff(*source, '-frames:v', '1', shots / '2026-11-20_18.02.11.png')
    ff('-f', 'lavfi', '-i', 'testsrc2=size=854x480:rate=1', '-frames:v', '1', shots / '2026-11-19_09.40.00.png')
    for minutes, path in enumerate([clips / 'fight.avi', clips / 'clip.mp4', shots / '2026-11-20_18.02.11.png', shots / '2026-11-19_09.40.00.png']):
        stamp(path, 60 + minutes * 600)

# VELO_GATE_TESTER=1: a made-up test plan the Tester window shows offline (<data folder>/tester-plan-preview.json)
if os.environ.get('VELO_GATE_TESTER'):
    w(root / 'tester-plan-preview.json', {
        'version': '9.9.9.9', 'title': 'Gate build',
        'changes': ['A change'],
        'test': [{'id': 'a1', 'group': 'Launcher', 'title': 'Starts and shows Home', 'how': 'Start the launcher and look at Home.'},
                 {'id': 'a2', 'group': 'Launcher', 'title': 'Pages open', 'how': 'Click through every page of the side bar.'},
                 {'id': 'b1', 'group': 'Game', 'title': 'The game starts', 'how': 'Press Play and wait for the title screen.'}]})
