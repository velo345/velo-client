"""What the fake internet answers in each gate/net scenario, and what the throwaway home starts with."""
import base64, hashlib, json

API = r'api\.velo-client\.com'
ME = '1' * 32
DASHED = '2' * 8 + '-' + '2222-2222-2222-' + '2' * 12


def r(match, *replies, **extra):
    return dict(match=match, replies=list(replies), **extra)


def j(value, status=200, **extra):
    return dict(status=status, body=value if isinstance(value, str) else json.dumps(value, separators=(',', ':'), ensure_ascii=False), **extra)


def sha1(text):
    return hashlib.sha1(text.encode()).hexdigest()


def textures(skin):
    value = base64.b64encode(json.dumps({'textures': skin}).encode()).decode()
    return {'id': 'x', 'properties': [{'name': 'textures', 'value': value}]}


def instance(id, name, mc, **extra):
    return json.dumps(dict(id=id, name=name, mcVersion=mc, icon={'kind': 'BUILTIN', 'value': 'grass'}, createdAtEpochMillis=1000,
                           **extra), indent=2)


def root(path):
    return '.velo-client-dev/' + path


MS = r'POST login\.microsoftonline\.com/consumers/oauth2/v2\.0/'
XBL = r'POST user\.auth\.xboxlive\.com/user/authenticate'
XSTS = r'POST xsts\.auth\.xboxlive\.com/xsts/authorize'
MCL = r'POST api\.minecraftservices\.com/authentication/login_with_xbox'
PROFILE = r'GET api\.minecraftservices\.com/minecraft/profile'


def chain(name, expires=86400):
    return [
        r(XBL, j({'Token': 'xbl-' + name, 'DisplayClaims': {'xui': [{'uhs': 'uhs1'}]}}), body_has='d=ms-' + name + '"'),
        r(XSTS, j({'Token': 'xsts-' + name, 'DisplayClaims': {'xui': [{'uhs': 'uhs2'}]}}), body_has='xbl-' + name + '"'),
        r(MCL, j({'access_token': 'mc-' + name, 'expires_in': expires}), body_has='xsts-' + name + '"'),
    ]


def scenarios():
    out = {}

    device = {'device_code': 'dc 1+/=', 'user_code': 'ABCD-EFGH', 'verification_uri': 'https://www.microsoft.com/link',
              'expires_in': 900, 'interval': 1, 'message': 'go there'}
    out['auth'] = dict(http=[
        r(MS + 'devicecode', j(device)),
        r(MS + 'token', j({'error': 'authorization_pending'}, 400), j({'error': 'slow_down'}, 400),
          j({'access_token': 'ms-dev', 'refresh_token': 'rt=1'}), body_has='device_code'),
        r(MS + 'token', j({'access_token': 'ms-ref'}), body_has='grant_type=refresh_token'),
        r(XBL, j('slow down', 429, headers={'Retry-After': '1'}), j({'Token': 'xbl-dev', 'DisplayClaims': {'xui': [{'uhs': 'u1'}]}}),
          body_has='d=ms-dev"'),
        r(XSTS, j('', 503), j({'Token': 'xsts-dev', 'DisplayClaims': {'xui': [{'uhs': 'u2'}]}}), body_has='xbl-dev"'),
        r(MCL, j({'access_token': 'mc-dev', 'expires_in': 3600}), body_has='xsts-dev"'),
        *chain('ref'),
        r(PROFILE, j({'id': ME, 'name': 'Alice'})),
    ])

    errors = []
    token = MS + 'token'

    def refresh(name, *replies):
        errors.append(r(token, *replies, body_has='refresh_token=' + name + '&'))

    refresh('dead', j({'error': 'invalid_grant', 'error_description': 'AADSTS70000 <expired> & gone'}, 400))
    refresh('ratelimited', j('{"x":1}', 429, headers={'Retry-After': '1'}))
    refresh('outage', j('<html>down</html>', 503))
    refresh('html400', j('<html>no</html>', 400))
    refresh('badjson', j('not json'))
    refresh('dropped', {'drop': True})
    for name in ('noxbox', 'child', 'region', 'adult', 'xblfail', 'allowlist', 'nomctoken', 'noprofile'):
        refresh(name, j({'access_token': 'ms-' + name, 'refresh_token': 'r2'}))
    codes = {'noxbox': 2148916233, 'child': 2148916238, 'region': 2148916235, 'adult': 2148916236}
    for name, code in codes.items():
        errors.append(r(XBL, j({'Token': 'xbl-' + name, 'DisplayClaims': {'xui': [{'uhs': 'u'}]}}), body_has='d=ms-' + name + '"'))
        errors.append(r(XSTS, j({'XErr': code, 'Message': ''}, 401), body_has='xbl-' + name + '"'))
    errors.append(r(XBL, j({}), body_has='d=ms-xblfail"'))
    for name in ('allowlist', 'nomctoken', 'noprofile'):
        errors.extend(chain(name))
    errors.insert(0, r(MCL, j({'path': '/x', 'errorMessage': 'Invalid app registration, see https://aka.ms/AppRegInfo'}, 403), body_has='xsts-allowlist"'))
    errors.insert(0, r(MCL, j({'something': 1}), body_has='xsts-nomctoken"'))
    errors.append(r(PROFILE, j({'path': '/minecraft/profile', 'error': 'NOT_FOUND'}, 404)))
    errors.append(r(MS + 'devicecode', j({'error': 'invalid_client', 'error_description': 'AADSTS bad client'}, 400), body_has='client_id=nocode&'))
    for name, error in (('declined', 'authorization_declined'), ('expired', 'expired_token'), ('weird', 'bad_thing')):
        errors.append(r(MS + 'devicecode', j(dict(device, device_code='dc-' + name)), body_has='client_id=' + name + '&'))
        errors.append(r(token, j({'error': error}, 400), body_has='device_code=dc-' + name))
    out['auth_errors'] = dict(http=errors)

    out['accounts'] = dict(http=[])

    skin_profile = {'id': 'x', 'skins': [{'state': 'INACTIVE', 'url': 'https://textures.minecraft.net/t/old'},
                                          {'state': 'ACTIVE', 'variant': 'SLIM', 'url': 'https://textures.minecraft.net/t/mine'}]}
    session = r'GET sessionserver\.mojang\.com/session/minecraft/profile/'
    out['skins'] = dict(http=[
        r(PROFILE, j(skin_profile), auth='fake-mc-token-tok1'),
        r(PROFILE, j('no', 500), auth='tok-500'),
        r(PROFILE, j({'id': 'x'}), auth='tok-noskin'),
        r(r'GET textures\.minecraft\.net/t/mine', j('PNG-mine')),
        r(r'GET textures\.minecraft\.net/t/other', j('PNG-other')),
        r(r'GET textures\.minecraft\.net/t/fresh', j('PNG-fresh')),
        r(session + '2' * 32, j(textures({'SKIN': {'url': 'http://textures.minecraft.net/t/fresh'}}))),
        r(session + '3' * 32, j(textures({'SKIN': {'url': 'http://textures.minecraft.net/t/other'}}))),
        r(session + '4' * 32, dict(status=204)),
        r(session + '5' * 32, j(textures({}))),
    ])

    friend = {'uuid': '2' * 32, 'username': 'Bob', 'online': True, 'activity': {'kind': 'server', 'detail': 'mc.x'}, 'lastSeen': 5, 'unread': 2}
    state = {'me': {'uuid': ME, 'username': 'Alice', 'invisible': True}, 'friends': [friend],
             'incoming': [{'uuid': 'in1', 'username': 'In', 'time': 3}], 'outgoing': None, 'seq': 5}
    message = {'id': 1, 'from': '2' * 32, 'to': ME, 'text': 'hi <3', 'time': 9, 'kind': 'text'}
    events = [
        {'type': 'message', 'data': {'message': message, 'fromName': 'Bob'}},
        {'type': 'message', 'data': {'message': message}},
        {'type': 'friend_request', 'data': {'uuid': 'in2', 'username': 'New', 'time': 4}},
        {'type': 'presence', 'data': friend},
        {'type': 'party', 'data': {'party': {'id': 'p0', 'leader': ME, 'members': [{'uuid': ME, 'name': 'Alice'}]}}},
        {'type': 'party_invite', 'data': {'party': 'p1', 'from': 'u3', 'fromName': 'Cy'}},
        {'type': 'party_chat', 'data': {'from': ME, 'text': 'yo'}},
        {'type': 'party_follow', 'data': {}},
        {'type': 'party_launch', 'data': None},
        {'type': 'web_code', 'data': None},
        {'type': 'something_new'},
    ]
    out['social'] = dict(unordered=True, http=[
        r('POST ' + API + '/v1/session/challenge', j({'serverId': 'srv-1'})),
        r(r'POST sessionserver\.mojang\.com/session/minecraft/join', dict(status=204)),
        r('POST ' + API + '/v1/session/verify', j({'sessionToken': 'fake-session-1'})),
        r('GET ' + API + '/v1/web/pending', j({'code': '123456'})),
        r('GET ' + API + '/v1/staffpanel/pending', j({'code': None})),
        r('GET ' + API + '/v1/plus/status', j({'plus': True})),
        r('POST ' + API + '/v1/heartbeat', j({'ogEligible': True})),
        r('GET ' + API + '/v1/party/state', j({'party': {'id': 'p0', 'leader': ME, 'members': [{'uuid': ME, 'name': 'Alice'}]},
          'invites': [{'party': 'p9', 'from': 'u9', 'fromName': 'Zed'}]})),
        r('GET ' + API + '/v1/social/state', j(state), j(state), j(dict(state, seq=20, friends=None))),
        r('GET ' + API + r'/v1/social/poll\?since=5', j({'seq': 9, 'events': events})),
        r('GET ' + API + r'/v1/social/poll\?since=9', j({'reset': True})),
        r('GET ' + API + r'/v1/social/poll\?since=20', j({'seq': 20, 'events': []}, delay=60)),
        r('GET ' + API + r'/v1/social/messages\?with=u\+8', j({'messages': [message, {'id': 2, 'from': ME, 'to': 'u 8', 'time': 10,
            'kind': 'waypoint', 'waypoint': {'name': 'home'}}]})),
        r('GET ' + API + r'/v1/social/messages\?with=bad', j({'error': 'Not your friend'}, 403)),
        r('POST ' + API + '/v1/social/cancel', j('<html>', 502)),
        r('POST ' + API + '/v1/social/unfriend', j('<html>', 400)),
        r('POST ' + API + '/v1/social/block', j({'error': 'Already blocked'}, 409)),
        r('POST ' + API + '/v1/social/unblock', {'drop': True}),
        r('GET ' + API + '/v1/staffpanel/launcher-status', j({'team': True, 'url': 'https://staff'})),
        r('POST ' + API + '/.*', j({})),
    ])

    out['social_errors'] = dict(unordered=True, http=[
        r('POST ' + API + '/v1/session/challenge', j({'serverId': 'srv-1'})),
        r(r'POST sessionserver\.mojang\.com/session/minecraft/join', j({'error': 'ForbiddenOperationException'}, 403), dict(status=204)),
        r('POST ' + API + '/v1/session/verify', j({'sessionToken': 'fake-session-2'})),
        r('GET ' + API + '/v1/(web|staffpanel)/pending', j({})),
        r('GET ' + API + '/v1/plus/status', j({'plus': False})),
        r('POST ' + API + '/v1/heartbeat', j('down', 503), j({'ogEligible': False})),
        r('GET ' + API + '/v1/party/state', j({}, 404)),
        r('GET ' + API + '/v1/social/state', j({'seq': 3})),
        r('GET ' + API + r'/v1/social/poll\?since=3', j({'error': 'expired'}, 401, delay=2)),
    ])

    wallet = {'balance': 10, 'owned': ['cape_a'], 'owner': True, 'welcomeGift': True, 'welcomeGiftUntil': 123}
    catalog = {'currency': 'EUR', 'coinPacks': [{'id': 'c', 'price': 4.99}], 'items': [
        {'id': 'a', 'price': 100, 'fullPrice': 200, 'rarity': 'epic'}, {'id': 'b', 'price': 50, 'fullPrice': None}, {'noid': 1}]}
    get = 'GET ' + API
    post = 'POST ' + API
    out['store'] = dict(unordered=True, http=[
        r(get + '/v1/store/catalog', j(catalog)),
        r(get + '/v1/store/wallet', j(wallet)),
        r(post + '/v1/store/welcome-gift', j({'balance': 10, 'owned': ['cape_a', 'cape_b']})),
        r(post + '/v1/store/buy', j({'balance': 5, 'owned': ['cape_a', 'cape_b', 'cape_c']})),
        r(get + r'/v1/store/order\?id=o%2F1', j({'balance': 77})),
        r(post + '/v1/advent/open', j({'balance': 4, 'reward': {'type': 'plus'}})),
        r(get + '/v1/rewards', j({'balance': 3})),
        r(post + '/v1/rewards/ad', j({'url': 'https://ads'})),
        r(get + '/v1/plus/status', j({'plus': True}), j({'plus': True}), j({'plus': False}), j({'plus': True})),
        r(get + r'/v1/plus/addons/file\?mc=26\.2', j('JARBYTES')),
        r(get + r'/v1/plus/addons/file\?mc=1\.8\.9', j({'error': 'members only'}, 403)),
        r(get + '/v1/plus/addons', j({'addons': []}), j({'error': 'token expired'}, 401), j('<html>', 500), j('<html>'), {'drop': True}),
        r(post + '/v1/referral/redeem', j({'ok': 1}), body_has='"ABC"'),
        r(post + '/v1/referral/redeem', j({'ok': 1}), body_has='GOOD1'),
        r(post + '/v1/referral/redeem', j({'error': 'busy'}, 503), body_has='BUSY'),
        r(post + '/v1/referral/redeem', j({'error': 'No player has that code'}, 404), body_has='NOPE'),
        r('(GET|POST) ' + API + '/.*', j({'ok': True, 'x': 'a<b'})),
    ])

    out['store_demo'] = dict(args=['-Dvelo.launcherTour=1', '-Dvelo.tourSale=true', '-Dvelo.adventDay=21'], http=[
        r(get + '/v1/partners', j({'partners': []})),
    ])

    img = r(get + r'/v1/news/image/' + '0123456789abcdef' * 2 + r'\.png', j('IMG'))
    out['news'] = dict(http=[
        r(get + '/v1/news', j('{"posts":[{"id":"1","t":"\\u003cb\\u003e  ","n":1.5,"z":null}],"polls":[]}'), j('<html>', 500)),
        img,
        r(get + r'/v1/news/image/a{32}\.jpg', dict(status=302, headers={'Location': 'https://other.velo.test/img2'})),
        r(r'GET other\.velo\.test/img2', j('IMG2')),
        r(get + r'/v1/news/image/f{32}\.jpg', j('no', 404)),
        r(post + '/v1/admin/news/image', j({'id': 'b' * 32 + '.png'})),
        r(get + '/v1/admin/reports', j({'reports': [1]})),
        r(get + r'/v1/admin/reports/get\?id=r\+1', j({'id': 'r 1'})),
        r(get + '/v1/reports/mine', j({'reports': []})),
        r(get + '/v1/reports/questions', j({'questions': [2]})),
        r(post + '/v1/reports/reply', j({'questions': [3]})),
        r(post + '/v1/reports', j({'id': 'r9'}), j({'error': 'Too many reports'}, 429), j('<html>', 502)),
        r(post + '/.*', j({'ok': True})),
    ])

    out['tester'] = dict(http=[
        r(get + '/v1/tester/me', j({'tester': True}), j({'error': 'Testers only'}, 403), j('<html>', 500)),
        r(get + '/v1/tester/builds', j({'builds': [{'version': '1'}]}), j({})),
        r(get + '/v1/tester/overview', j({'a': 1})),
        r(get + r'/v1/tester/file\?version=1\.0\+a&name=velo%26\.jar', j('hello world')),
        r(get + r'/v1/tester/file\?version=redirect&name=f', dict(status=302, headers={'Location': 'https://cdn.modrinth.com/dl/f'})),
        r(r'GET cdn\.modrinth\.com/dl/f', j('redirected')),
        r(get + r'/v1/tester/file\?.*', j({'error': 'no'}, 403)),
        r(post + '/v1/tester/event', j({})),
        r(post + '/v1/tester/report', j({'id': 'rep-1'})),
        r(get + '/v1/tester/reports', j({'reports': [1]})),
        r(get + r'/v1/tester/my-reports.*', j({'reports': []})),
        r(get + '/v1/tester/issues', j({})),
        r(get + r'/v1/tester/report/file\?id=r1&name=log\.txt', j('the log')),
        r(post + '/.*', j({'ok': True})),
    ])

    def lookup(content, file_sha=None, url=None):
        version = {'id': 'ver-' + content, 'project_id': 'proj-' + content, 'version_number': '1', 'files': [
            {'url': url or 'https://cdn.modrinth.com/data/%s.jar' % content, 'filename': content + '.jar',
             'hashes': {'sha1': file_sha or sha1(content)}, 'primary': True, 'size': len(content)}]}
        return r(r'GET api\.modrinth\.com/v2/version_file/%s\?algorithm=sha1' % sha1(content), j(version))

    seed = {
        root('instances/leader/instance.json'): instance('leader', 'Leader', '1.21.11'),
        root('instances/leader/mods/sodium.jar'): 'SODIUM',
        root('instances/leader/mods/lithium.jar'): 'LITHIUM',
        root('instances/leader/mods/custom.jar'): 'CUSTOM',
        root('instances/leader/mods/velo-client-1.jar'): 'VELO',
        root('instances/leader/mods/Fabric-API-x.jar'): 'FAPI',
        root('instances/leader/mods/off.jar.disabled'): 'OFF',
        root('instances/mine/instance.json'): instance('mine', 'Mine <&>', '26.2', ramMaxMb=3000, extraJvmArgs='-Da=b'),
        root('instances/mine/mods/mine.jar'): 'MINE',
        root('instances/mine/mods/other.jar.disabled'): 'OTHER',
        root('instances/mine/mods/velo-client-2.jar'): 'VELO2',
        root('cache/party-mods/%s.jar' % sha1('CACHED')): 'CACHED',
    }

    def mod(file, content, url=True, sha=None):
        entry = {'name': file, 'file': file, 'sha1': sha or sha1(content)}
        if url is True:
            entry['url'] = 'https://cdn.modrinth.com/data/%s' % file
        elif url:
            entry['url'] = url
        return entry

    sync = {'profile': "Lead's", 'mcVersion': '1.21.11', 'setAt': 5, 'mods': [
        mod('a.jar', 'AAA'), mod('b.jar', 'BBB'), mod('c.jar', 'CCC', 'https://evil.example/c.jar'), {'file': 'd.jar'},
        mod('../e.jar', 'EEE'), mod('f.jar', 'CACHED', False), mod('g.jar', 'GGG', False), mod('h.jar', 'HHH'),
        mod('up.jar', 'UPPER', sha=sha1('UPPER').upper())]}
    party_seed = dict(seed)
    party_seed['sync.json'] = json.dumps(sync)
    out['party'] = dict(seed=party_seed, http=[
        lookup('SODIUM'),
        r(r'GET api\.modrinth\.com/v2/version_file/%s\?algorithm=sha1' % sha1('LITHIUM'), j({}, 404)),
        lookup('CUSTOM', file_sha='0' * 40),
        r(r'GET cdn\.modrinth\.com/data/a\.jar', j('AAA')),
        r(r'GET cdn\.modrinth\.com/data/b\.jar', j('not bbb')),
        r(r'GET cdn\.modrinth\.com/data/h\.jar', j('gone', 404)),
        r(r'GET cdn\.modrinth\.com/data/up\.jar', j('UPPER')),
    ])

    def versions(slug, files):
        return r(r'GET api\.modrinth\.com/v2/project/%s/version\?.*' % slug, j(files))

    def file_of(name, content, sha=None):
        return {'url': 'https://cdn.modrinth.com/data/' + name, 'filename': name, 'primary': True, 'size': len(content),
                'hashes': {'sha1': sha or sha1(content)}}

    relaunch_seed = dict(seed)
    relaunch_seed[root('instances/stale/instance.json')] = instance('stale', 'World: Old', '26.2')
    relaunch_seed[root('instances/stale/velo-world-temporary')] = 'Temporary profile for a hosted world'
    relaunch_seed['mod-fix.json'] = json.dumps({'at': '@NOW@', 'pid': 999999999, 'gameDir': '@ROOT@/instances/mine', 'mc': '26.2',
        'server': 'play.example:25566', 'remove': ['mine.jar', '../instance.json', 'nothere.jar'],
        'add': [{'modrinth': 'good', 'label': 'Good Mod'}, {'modrinth': 'none'}, {'modrinth': 'badsha'}]}).replace('"@NOW@"', '@NOW@')
    relaunch_seed['world.json'] = json.dumps({'relaunch': True, 'at': '@NOW@', 'pid': 999999999, 'version': '26.2', 'hostName': 'Hosty',
        'world': 'w-1', 'mods': [{'id': 'sod', 'name': 'Sodium', 'file': 'sodium.jar', 'sha1': sha1('AAA')},
                                 {'id': 'nomod', 'sha1': '0' * 40}, {'id': 'nosha', 'name': 'NoSha'}]}).replace('"@NOW@"', '@NOW@')
    out['relaunch'] = dict(seed=relaunch_seed, http=[
        versions('good', [{'id': 'v-beta', 'project_id': 'p', 'version_type': 'beta', 'files': [file_of('good-beta.jar', 'BETA')]},
                          {'id': 'v-rel', 'project_id': 'p', 'version_type': 'release', 'files': [file_of('good-2.jar', 'GOOD')]}]),
        versions('none', []),
        versions('badsha', [{'id': 'v', 'project_id': 'p', 'version_type': 'release', 'files': [file_of('bad.jar', 'BAD', '1' * 40)]}]),
        r(r'GET cdn\.modrinth\.com/data/good-2\.jar', j('GOOD')),
        r(r'GET cdn\.modrinth\.com/data/bad\.jar', j('BAD')),
        r(r'GET api\.modrinth\.com/v2/version_file/%s\?algorithm=sha1' % sha1('AAA'),
          j({'id': 'v', 'project_id': 'p', 'files': [file_of('AAA.jar', 'AAA')]})),
        r(r'GET api\.modrinth\.com/v2/version_file/0{40}\?algorithm=sha1', j({}, 404)),
        r(r'GET cdn\.modrinth\.com/data/AAA\.jar', j('AAA')),
    ])

    simple = json.dumps({'description': '§aGreen §lbold§r plain §x?', 'players': {'online': 3, 'max': 20}, 'version': {'name': 'Paper 26.2'}})
    rich = json.dumps({'description': {'text': ' A ', 'color': '#12ab34', 'bold': True, 'extra': [{'text': 'B', 'italic': True}, 'C§9D',
                       {'text': 'E', 'color': 'gold', 'extra': [{'text': 'F', 'bold': False, 'underlined': 'true'}]}]},
                       'favicon': 'data:image/png;base64,AAAB', 'players': {}})
    status = {'25601': {'json': simple}, '25602': {'json': rich}, '25603': {'json': '{}', 'packet': 1},
              '25604': {'json': '{"description":{"text":"two\nlines"},"version":{}}'}, '25565': {'json': '{"description":"no srv"}'},
              '25605': {'json': '{"description":"via srv"}'}}
    out['ping'] = dict(http=[], status=status, srv={'_minecraft._tcp.srv.velo.test': [25605, 'other.velo.test']})

    out['misc'] = dict(unordered=True, http=[
        r(post + '/v1/cosmetics/of', j({'users': [{'uuid': ME, 'cape': 'c'}]}), body_has=ME),
        r(post + '/v1/cosmetics/of', j({'users': []})),
        r(get + r'/v1/cosmetics/item\?id=cape_a\+b%26c', j({'name': 'A'})),
        r(get + r'/v1/cosmetics/item\?id=cape_x', j({'name': 'X'})),
        r(get + '/v1/cosmetics/file/abc123', j('GIFBYTES')),
        r(post + r'/v1/clips/upload\?.*', j('{"id":"AbC123xyz9","url":"https:\\/\\/velo-client.com\\/c\\/AbC123xyz9","expiresAt":123}'),
          j({'error': 'Velo+ only'}, 403)),
        r(post + r'/v1/clips/thumb\?id=AbC123xyz9', j({})),
        r(post + '/v1/clips/report', j({})),
        r(r'GET sessionserver\.mojang\.com/session/minecraft/profile/' + '3' * 32,
          j(textures({'SKIN': {'url': 'http://textures.minecraft.net/t/r', 'metadata': {'model': 'slim'}}}))),
        r(r'GET textures\.minecraft\.net/t/r', j('PNG-r')),
        r(r'GET sessionserver.*', dict(status=204)),
    ])

    ci_seed = {
        root('instances/mine/instance.json'): instance('mine', 'Mine', '1.21.11'),
        'ext/mods/known.jar': 'KNOWN-FORGE', 'ext/mods/other.jar': 'OTHER-JAR', 'ext/mods/lib.jar': 'LIB-JAR',
    }

    def mver(content, pid, fname, mc='1.21.11'):
        return {'id': 'v-' + pid, 'project_id': pid, 'version_number': '2', 'name': fname, 'game_versions': [mc], 'loaders': ['fabric'],
                'files': [{'url': 'https://cdn.modrinth.com/data/' + fname, 'filename': fname, 'primary': True, 'size': 5,
                           'hashes': {'sha1': sha1(content + '-NEW'), 'sha512': 'x'}}], 'date_published': '2026-01-01T00:00:00Z', 'dependencies': [],
                'version_type': 'release'}

    known = mver('KNOWN-FORGE', 'PKNOWN', 'known-fabric.jar')
    out['clientimport'] = dict(seed=ci_seed, unordered=True, http=[
        r(r'POST api\.modrinth\.com/v2/version_files', j({sha1('KNOWN-FORGE'): dict(known, game_versions=['1.20.1'], loaders=['forge'])})),
        r(r'POST api\.modrinth\.com/v2/version_files/update', j({sha1('KNOWN-FORGE'): known})),
        r(r'GET api\.modrinth\.com/v2/projects\?ids=.*', j([{'id': 'PKNOWN', 'slug': 'known', 'title': 'Known Mod', 'description': 'd', 'icon_url': None,
                                                                'project_type': 'mod', 'downloads': 1}])),
        r(r'GET cdn\.modrinth\.com/data/known-fabric\.jar', j('KNOWN-FORGE-NEW')),
    ])

    out['ipv6'] = dict(seed={root('config/network.json'): '{"serverUrl":"https://velo.test"}'},
                       http=[r(r'GET velo\.test/v1/partners', j({'partners': []}))])
    out['services'] = dict(unordered=True, http=[
        r(get + '/v1/store/wallet', j(wallet)),
        r(post + '/v1/store/welcome-gift', j({'balance': 10, 'owned': ['cape_a', 'cape_b']}), body_has='cape_b'),
        r(post + '/v1/store/buy', j({'error': 'Not enough coins'}, 409), body_has='cape_c'),
        r(get + '/v1/plus/status', j({'plus': True})),
        r(get + '/v1/plus/token', j({'token': 'fake-plus-proof'})),
        r(get + r'/v1/plus/addons/file\?mc=26\.2', j('JARBYTES')),
        r(get + '/v1/plus/addons', j({'addons': []})),
        r(get + '/v1/tester/builds', j({'builds': [{'version': '1.0'}]})),
        r(get + r'/v1/tester/file\?version=1\.0&name=t\.jar', j('TJAR!')),
        r(post + '/v1/reports', j({'id': 'rep-2'})),
        r(post + '/v1/session/end-game', j({})),
    ])
    ok = j({'id': 'AbC123xyz9', 'url': 'https://velo-client.com/c/AbC123xyz9', 'expiresAt': 4102444800000})
    out['share'] = dict(clips=['a.mp4', 'b.mp4'], http=[
        r(post + r'/v1/clips/upload\?.*', ok, ok, j({'error': 'Velo+ only'}, 403)),
        r(post + r'/v1/clips/thumb\?id=AbC123xyz9', j({})),
    ])
    out['coop'] = dict(unordered=True, http=[])
    out['baseurl'] = dict(http=[])
    return out


MOTDS = [
    '', '"plain"', '"§4red §Lbold §r back §k obf § end§"', '{"text":"a","color":"red","extra":[{"text":"b"},{"text":"§lc","italic":true}]}',
    '[{"text":"x","bold":true},"y",3,true]', '{"extra":["only"]}', '{"text":"  spaced  ","color":"#zzzzzz"}',
    '{"text":"hex","color":"#FF8800","strikethrough":true,"underlined":true}', '{"text":"\\u00a0nbsp\\u00a0 ","color":"nope"}',
    '{"text":5,"extra":null}', 'null', '"§A§Mupper"', '{"translate":"x"}', '"a§"', '"\\n  line one\\nline two  "',
]
