"""The flows of gate/flows/run.py: the script both launchers are driven by, what the fake server answers, extra files."""
import json


def r(match, *replies, **extra):
    return dict(match=match, replies=list(replies), **extra)


def j(value, status=200, **extra):
    return dict(status=status, body=value if isinstance(value, str) else json.dumps(value, separators=(',', ':'), ensure_ascii=False), **extra)


API = r'api\.velo-client\.com'
ME = '00000000000040008000000000000001'

# the handshake, the background traffic and a catch-all; each flow's own rules come first
ADMIN_VIEW = {'username': 'Bob', 'balance': 100, 'owned': ['cape_a'], 'ledger': [{'delta': 25, 'reason': 'owner gift', 'ref': None}]}

BASE_RULES = [
    r('POST ' + API + '/v1/admin/store/.*', j(ADMIN_VIEW)),
    r('GET ' + API + '/v1/admin/cosmetics', j({'items': [{'id': 'cape_a'}, {'id': 'wings_b'}]})),
    r('POST ' + API + '/v1/session/challenge', j({'serverId': 'srv-1'})),
    r(r'POST sessionserver\.mojang\.com/session/minecraft/join', dict(status=204)),
    r('POST ' + API + '/v1/session/verify', j({'sessionToken': 'fake-session-1'})),
    r('POST ' + API + '/v1/heartbeat', j({'ogEligible': False})),
    r('GET ' + API + '/v1/social/state', j({'me': {'uuid': ME, 'username': 'TestPlayer'}, 'seq': 1,
        'friends': [{'uuid': '2' * 32, 'username': 'Bob', 'online': True, 'activity': {'kind': 'menu', 'detail': ''}, 'lastSeen': 5, 'unread': 0},
                    {'uuid': '3' * 32, 'username': 'Cara', 'online': False, 'lastSeen': 5, 'unread': 0}],
        'incoming': [{'uuid': '4' * 32, 'username': 'Dan', 'time': 3}], 'outgoing': []})),
    r('GET ' + API + r'/v1/social/messages\?with=.*', j({'messages': []})),
    r('GET ' + API + r'/v1/social/poll.*', j({'seq': 1, 'events': []}, delay=30)),
    r('GET ' + API + '/v1/store/wallet', j({'balance': 500, 'owned': [], 'owner': False})),
    r('GET ' + API + '/v1/plus/status', j({'plus': False})),
    # the cosmetics catalogs fall back to the launcher's bundled ones when the server cannot answer, as in every tour
    r('GET ' + API + '/v1/cosmetics/.*', j({'error': 'down'}, 503)),
    r('(GET|POST) ' + API + '/.*', j({})),
]

FLOWS = {}

# explore: open the Store, look
FLOWS['explore'] = dict(script=[
    'e0 class:nav-item#3;wait:1500',
    'e1 class:nav-item#3;wait:1500',
])

FLOWS['explore'] = dict(http=None, script=[
    'x0 class:nav-item#1;wait:1500',
    'x0b class:nav-item#1;wait:1500',
    'x1 text:Survival;wait:2500',
    'x2 text:Mods;wait:1500',
])

FLOWS['store-item'] = dict(script=[
    'a-first class:nav-item#3;wait:1500',
    'a0 class:nav-item#3;wait:1500',
    'a1 text:Wings;wait:1500',
    'a2 class:tile#0;wait:1500',
    'a3 text:Wishlist;wait:800',
    'a4 text:On your wishlist;wait:800',
    'a5 text:Gift;wait:800',
    'a6 type:field#0=Bob;wait:300',
    'a7 text:Send gift;wait:1500',
])

FLOWS['coins'] = dict(script=[
    'a-first class:nav-item#3;wait:1500',
    'a0 class:nav-item#3;wait:1500',
    'c1 text:Claim +12;wait:1000',
    'c2 text:Claim +8;wait:1000',
    'c3 class:coins-pill;wait:1500',
    'c4 text:\u20ac4.99;wait:1500',
    'c5 text:\u20ac19.99;wait:1500',
    'c6 type:field#0=Bob;type:field#1=25;type:field#2=a note;wait:300',
    'c7 text:Apply coins;wait:1500',
    'c8 text:Give item;wait:1500',
    'c9 text:Remove item;wait:1500',
    'c10 text:Give everything;wait:1500',
    'c11 text:Look up;wait:1500',
    'c12 text:Invite friends;wait:1500',
    'c13 type:field#0=GOOD1;text:Redeem;wait:1500',
])

FLOWS['social'] = dict(script=[
    'f-first class:nav-item#4;wait:1500',
    'f0 class:nav-item#4;wait:1500',
    'f1 text:Hide me;wait:1000',
    'f2 type:field#0=Eve;wait:300',
    'f3 text:Add;wait:1500',
    'f4 text:Accept;wait:1500',
    'f5 text:Bob;wait:1500',
    'f6 type:field#1=hello there;wait:300',
    'f7 text:Send;wait:1500',
    'f8 text:Block;wait:1500',
    'f9 text:Start a party;wait:1500',
])

FLOWS['news'] = dict(script=[
    'n-first class:nav-item#6;wait:1500',
    'n0 class:nav-item#6;wait:1500',
    'n1 text:+  Poll;wait:1500',
    'n2 type:field#0=Best colour;type:field#2=Red;type:field#3=Blue;wait:300',
    'n3 text:Create poll;wait:1500',
    'n4 text:+  New post;wait:1500',
    'n5 type:field#0=Hello world;type:field#1=A short summary;type:field#3=Body text of the post;wait:300',
    'n6 text:Publish;wait:2000',
])

FLOWS['owner'] = dict(script=[
    'o-first class:nav-item#3;wait:1500',
    'o0 class:nav-item#3;wait:1500;class:glass-button#0;wait:1500',
    'o1 text:Cosmetics;wait:1500',
    'o2 text:Save;wait:1500',
    'o3 text:Feature;wait:1500',
    'o4 text:Bundles;wait:1500',
    'o5 text:Turn off;wait:1500',
    'o6 text:Collections;wait:1500',
    'o7 type:field#0=spring;type:field#1=Spring;type:field#2=Fresh;wait:300',
    'o8 text:Save;wait:1500',
    'o9 text:Players;wait:1500',
    'o10 type:field#0=Bob;text:Look up;wait:1500',
    'o11 text:Partner servers;wait:1500',
    'o12 text:Add partner server;wait:1000',
    'o13 text:Save;wait:1500',
    'o14 text:Reports;wait:1500',
])

FLOWS['report'] = dict(script=[
    'r-first class:nav-item#4;wait:1500',
    'r0 class:nav-item#4;wait:1500',
    'r1 text:Bob;wait:1500',
    'r2 text:Report;wait:1500',
    'r3 text:Scam;wait:500',
    'r4 type:field#1=he asked for my password;wait:300',
    'r5 text:Send report;wait:1500',
])


# ---- a small Modrinth: two mods, a pack, one datapack ----
import hashlib
MR = r'api\.modrinth\.com/v2'
CDN = r'cdn\.modrinth\.com/data'


def sha1(text):
    return hashlib.sha1(text.encode()).hexdigest()


def hit(pid, slug, title, kind='mod'):
    return {'project_id': pid, 'slug': slug, 'title': title, 'description': title + ' does things', 'author': 'someone', 'icon_url': None,
            'downloads': 1234, 'project_type': kind, 'display_categories': ['optimization']}


def version(vid, pid, number, filename, content, deps=(), kind='mod', mc='1.21.11', loaders=('fabric',)):
    return {'id': vid, 'project_id': pid, 'version_number': number, 'name': title_of(pid) + ' ' + number, 'game_versions': [mc], 'loaders': list(loaders),
            'files': [{'url': 'https://cdn.modrinth.com/data/' + filename, 'filename': filename, 'hashes': {'sha1': sha1(content), 'sha512': 'x' * 128},
                       'primary': True, 'size': len(content)}], 'date_published': '2026-11-01T10:00:00Z',
            'dependencies': [{'version_id': None, 'project_id': d, 'dependency_type': 'required'} for d in deps], 'version_type': 'release', 'changelog': 'Fixes.'}


TITLES = {'AAA': 'Sodium', 'BBB': 'Fabric API', 'CCC': 'Dull Pack', 'DDD': 'More Loot'}


def title_of(pid):
    return TITLES[pid]


def project(pid, slug, kind='mod'):
    return {'id': pid, 'slug': slug, 'title': TITLES[pid], 'description': TITLES[pid] + ' does things', 'body': '# ' + TITLES[pid], 'project_type': kind,
            'icon_url': None, 'downloads': 1234, 'followers': 5, 'categories': ['optimization'], 'gallery': [], 'team': 'team1',
            'client_side': 'required', 'server_side': 'optional', 'license': {'id': 'MIT'}, 'source_url': None, 'issues_url': None, 'wiki_url': None,
            'discord_url': None, 'donation_urls': [], 'game_versions': ['1.21.11'], 'loaders': ['fabric']}


MODRINTH = [
    r('GET ' + MR + r'/search\?.*project_type%3Amod.*', j({'hits': [hit('AAA', 'sodium', 'Sodium')], 'offset': 0, 'limit': 20, 'total_hits': 1})),
    r('GET ' + MR + r'/search\?.*project_type%3Amodpack.*', j({'hits': [hit('CCC', 'dull-pack', 'Dull Pack', 'modpack')], 'offset': 0, 'limit': 20, 'total_hits': 1})),
    r('GET ' + MR + r'/search\?.*project_type%3Adatapack.*', j({'hits': [hit('DDD', 'more-loot', 'More Loot', 'datapack')], 'offset': 0, 'limit': 20, 'total_hits': 1})),
    r('GET ' + MR + r'/search\?.*', j({'hits': [], 'offset': 0, 'limit': 20, 'total_hits': 0})),
    r('GET ' + MR + r'/project/AAA/version.*', j([version('v-aaa', 'AAA', '0.6.0', 'sodium-0.6.0.jar', 'SODIUM-JAR', deps=['BBB'])])),
    r('GET ' + MR + r'/project/BBB/version.*', j([version('v-bbb', 'BBB', '0.100.0', 'fabric-api-0.100.0.jar', 'FABRIC-API-JAR')])),
    r('GET ' + MR + r'/project/DDD/version.*', j([version('v-ddd', 'DDD', '1.2', 'more-loot-1.2.zip', 'DATAPACK-ZIP', kind='datapack')])),
    r('GET ' + MR + r'/project/CCC/version.*', j([version('v-ccc', 'CCC', '3.0', 'dull-pack-3.0.mrpack', 'MRPACK-PLACEHOLDER', kind='modpack')])),
    r('GET ' + MR + r'/project/AAA/members.*', j([{'role': 'Owner', 'user': {'username': 'someone'}}])),
    r('GET ' + MR + r'/project/AAA', j(project('AAA', 'sodium'))),
    r('GET ' + MR + r'/project/BBB', j(project('BBB', 'fabric-api'))),
    r('GET ' + MR + r'/project/CCC', j(project('CCC', 'dull-pack', 'modpack'))),
    r('GET ' + MR + r'/project/DDD', j(project('DDD', 'more-loot', 'datapack'))),
    r('GET ' + MR + r'/version/v-bbb', j(version('v-bbb', 'BBB', '0.100.0', 'fabric-api-0.100.0.jar', 'FABRIC-API-JAR'))),
    r('GET ' + CDN + r'/sodium-0\.6\.0\.jar', j('SODIUM-JAR')),
    r('GET ' + CDN + r'/fabric-api-0\.100\.0\.jar', j('FABRIC-API-JAR')),
    r('GET ' + CDN + r'/more-loot-1\.2\.zip', j('DATAPACK-ZIP')),
]


FLOWS['mods'] = dict(http=MODRINTH + BASE_RULES, tree_only=True, script=[
    'm-first class:nav-item#1;wait:1500',
    'm0 class:nav-item#1;wait:1500',
    'm1 text:Survival;wait:2500',
    'm2 type:field#1=sodium;enter;wait:2500',
    'm3 text:Add;wait:2500',
    'm4 text:Install;wait:5000',
])

FLOWS['explore'] = dict(http=MODRINTH + BASE_RULES, script=[
    'x0 class:nav-item#1;wait:1500',
    'x0b class:nav-item#1;wait:1500',
    'x1 text:Survival;wait:2500',
    'x2 type:field#1=sodium;enter;wait:2500',
    'x3 text:Add;wait:3000',
])


# ---- sign-in restore: an expired Minecraft token is renewed with the saved Microsoft refresh token at start ----
MS_TOKEN = r'POST login\.microsoftonline\.com/consumers/oauth2/v2\.0/token'
FLOWS['restore'] = dict(keep_background=True, tree=('config',), seed={
    'config/account.json': json.dumps({'accounts': [{'minecraftAccessToken': 'old-token', 'accessTokenExpiresAtEpochMillis': 1000,
        'microsoftRefreshToken': 'fake-refresh', 'uuid': ME, 'username': 'TestPlayer'}], 'activeUuid': ME}, indent=2)},
    http=[
        r(MS_TOKEN, j({'access_token': 'ms-new', 'refresh_token': 'rt-new'}), body_has='refresh_token=fake-refresh'),
        r(r'POST user\.auth\.xboxlive\.com/user/authenticate', j({'Token': 'xbl-1', 'DisplayClaims': {'xui': [{'uhs': 'uhs1'}]}})),
        r(r'POST xsts\.auth\.xboxlive\.com/xsts/authorize', j({'Token': 'xsts-1', 'DisplayClaims': {'xui': [{'uhs': 'uhs2'}]}})),
        r(r'POST api\.minecraftservices\.com/authentication/login_with_xbox', j({'access_token': 'mc-new', 'expires_in': 86400})),
        r(r'GET api\.minecraftservices\.com/minecraft/profile', j({'id': ME, 'name': 'TestPlayer', 'skins': []})),
    ] + BASE_RULES, script=['s-first wait:9000', 's0 wait:3000'])


FLOWS['explore'] = dict(script=[
    'x-first class:nav-item#3;wait:1500',
    'x0 class:nav-item#3;wait:1500;text:Wings;wait:1500;class:tile#1;wait:1500',
    'x1 class:nav-item#3;wait:1500;text:Cloaks;wait:1500;class:tile#0;wait:1500',
    'x2 class:nav-item#3;wait:1500;text:Auras;wait:1500;class:tile#0;wait:1500',
])


# ---- party: invite pop-up, "use the leader's mods", launch together, restore after the party ended ----
BOB = '2' * 32
PARTY_MODS = {'party-a.jar': 'PARTY-MOD-A', 'party-c.jar': 'PARTY-MOD-C'}
PARTY_SYNC = {'setAt': 1000, 'profile': 'Bob SMP', 'mcVersion': '26.1', 'mods': [
    {'name': 'party-a.jar', 'file': 'party-a.jar', 'sha1': sha1('PARTY-MOD-A'), 'size': 11, 'url': 'https://cdn.modrinth.com/data/party-a.jar'},
    {'name': 'party-b.jar', 'file': 'party-b.jar', 'sha1': sha1('PARTY-MOD-B'), 'size': 11},          # not on Modrinth
    {'name': 'party-c.jar', 'file': 'party-c.jar', 'sha1': '0' * 40, 'size': 11, 'url': 'https://cdn.modrinth.com/data/party-c.jar'},   # wrong checksum
    {'name': '../evil.jar', 'file': '../evil.jar', 'sha1': sha1('EVIL'), 'size': 4, 'url': 'https://cdn.modrinth.com/data/evil.jar'},  # skipped
    {'name': 'party-d.jar', 'file': 'party-d.jar', 'sha1': sha1('PARTY-MOD-D'), 'size': 11, 'url': 'https://evil.example.com/party-d.jar'},   # not the CDN
]}
PARTY = {'id': 'p1', 'leader': BOB, 'members': [{'uuid': BOB, 'name': 'Bob', 'online': True, 'leader': True},
                                              {'uuid': ME, 'name': 'TestPlayer', 'online': True}], 'invited': [], 'chat': []}
INVITE = {'party': 'p1', 'from': BOB, 'fromName': 'Bob', 'leaderName': 'Bob', 'members': 2}
PARTYAPI = API + '/v1/party'
POLL = 'GET ' + API + r'/v1/social/poll.*'
HOLD = r'GET .*/v1/social/messages.with=2'   # what opening Bob's chat sends (both launchers): releases a held poll
IDLE_POLL = j({'seq': 2, 'events': []}, delay=30)
PARTY_RULES = [
    r('GET ' + CDN + r'/party-a\.jar', j('PARTY-MOD-A')),
    r('GET ' + CDN + r'/party-c\.jar', j('PARTY-MOD-C')),
    r('POST ' + PARTYAPI + '/respond', j({})),
]

# invite -> join -> asked to use Bob's mods -> switched (a hidden dialog shows who is missing)
FLOWS['party'] = dict(tree=('instances', 'cache/party-mods'), texts=['p0', 'p1', 'p2'], script=[
    'p-first wait:6000',      # Java's own tour step closes dialogs for the first ~12 s
    'p-nav class:nav-item#4;wait:1500',
    'p-trigger text:Bob;wait:2500',     # the chat's message GET releases the server's held poll: the invite event comes
    'p0 wait:500',
    'p1 text:Join party;wait:3500',
    'p2 text:Switch my mods;wait:6000',
    'p3 text:Close;wait:1000',
], http=PARTY_RULES + [
    r('GET ' + PARTYAPI + '/state', j({'party': None, 'invites': []}), unseen='POST .*/v1/party/respond'),
    r('GET ' + PARTYAPI + '/state', j({'party': dict(PARTY, sync=PARTY_SYNC), 'invites': []})),
    r('GET ' + API + r'/v1/social/poll.*', j({'seq': 2, 'events': [{'type': 'party_invite', 'data': INVITE}]}, hold_until=HOLD), IDLE_POLL),
] + BASE_RULES)

# the leader launches: the countdown dialog; "Not this time" sends nothing and starts nothing
FLOWS['party-launch'] = dict(texts=['l0'], dedupe='cosmetics/of', tree=('instances',), script=[
    'l-first wait:6000',
    'l-nav class:nav-item#4;wait:1500',
    'l0 text:Bob;wait:300',
    'l1 text:Not this time;wait:1500',
], http=PARTY_RULES + [
    r('GET ' + PARTYAPI + '/state', j({'party': dict(PARTY), 'invites': []})),
    r('GET ' + API + r'/v1/social/poll.*', j({'seq': 2, 'events': [{'type': 'party_launch', 'data': {'leaderName': 'Bob', 'server': 'play.example.net'}}]},
                                              hold_until=HOLD), IDLE_POLL),
] + BASE_RULES)

# a profile left on a party's mods (party-sync.json + party-backup/) while the party is gone: the own mods come back at start
FLOWS['party-restore'] = dict(tree=('instances',), tree_only=True, script=['r-first wait:3000', 'r0 wait:500'],
    seed={'instances/p-survival/party-sync.json': json.dumps({'originalMcVersion': '1.21.11', 'leader': 'Bob', 'profile': 'Bob SMP', 'setAt': 1000,
                                                              'appliedAt': 1796000000000}, indent=2),
          'instances/p-survival/party-backup/mods/my-own.jar': 'MY-OWN-MOD',
          'instances/p-survival/mods/party-a.jar': 'PARTY-MOD-A'},
    http=[r('GET ' + PARTYAPI + '/state', j({'party': None, 'invites': []}))] + BASE_RULES)

# "Launch now": the profile is launched on the leader's server (no game in the gate: both end in the same error card)
FLOWS['party-go'] = dict(texts=['g0', 'g1'], dedupe='cosmetics/of', tree=('instances',), script=[
    'g-first wait:6000',
    'g-nav class:nav-item#4;wait:1500',
    'g0 text:Bob;wait:300',
    'g1 text:Launch now;wait:5000',
], http=FLOWS['party-launch']['http'])


# ---- the store flows without the demo answers (-Dvelo.flowRealStore: Java's StoreApi.DEMO off; -Dvelo.tourRealNews: NewsApi.DEMO off) ----
REAL = ['-Dvelo.flowRealStore=true', '-Dvelo.tourRealNews=true']
REFERRAL = {'code': 'K7Q2MX', 'friendCoins': 300, 'targetSeconds': 7200, 'maxInvites': 10, 'paidInvites': 3, 'earned': 1000, 'nextReward': 400,
            'ladder': [{'from': 1, 'to': 2, 'coins': 300}, {'from': 3, 'to': 5, 'coins': 400}, {'from': 6, 'to': 10, 'coins': 500}],
            'invites': [{'username': 'Nyxie', 'joinedAt': 1760900000000, 'playedSeconds': 3120, 'rewarded': False, 'coins': 0}],
            'invitedBy': None, 'canRedeem': True, 'redeemUntil': None}
CATALOG = r('GET ' + API + '/v1/store/catalog', j({'currency': 'EUR', 'checkoutEnabled': True, 'coinPacks': [
    {'id': 'coins_1200', 'coins': 1200, 'bonus': 0, 'price': 4.99}, {'id': 'coins_2500', 'coins': 2300, 'bonus': 200, 'price': 9.99}], 'items': []}))
REWARDS = r('GET ' + API + '/v1/rewards', j({'onlineMinutes': 42, 'loginClaimed': False, 'loginClaimable': True, 'loginCoins': 12, 'streak': 3, 'quests': [
    {'id': 'kill_100', 'title': 'Defeat 100 mobs', 'progress': 64, 'target': 100, 'coins': 10, 'claimed': False, 'claimable': False}],
    'adsWatched': 1, 'adsPerDay': 3, 'adCoins': 6, 'adsEnabled': False, 'resetsInSeconds': 18720, 'weeklyBonus': 40, 'weeklyBonusToday': False, 'balance': 5000}))
WALLET = r('GET ' + API + '/v1/store/wallet', j({'balance': 5000, 'owned': [], 'owner': False}))

FLOWS['store-buy'] = dict(java_args=REAL, rust_args=REAL, tree_only=False, texts=['b2'], script=[
    'b-first class:nav-item#3;wait:1500',
    'b0 class:nav-item#3;wait:1500',
    'b1 text:Wings;wait:1500',
    'b2 class:tile#0;wait:2500',
    'b3 class:buy-button#0;wait:2500',
], http=[
    r('POST ' + API + '/v1/store/buy', j({'balance': 4000, 'owned': ['wings_x']})),
    WALLET,
] + BASE_RULES)

FLOWS['referral'] = dict(java_args=REAL, rust_args=REAL, texts=['r3'], script=[
    'r-first class:nav-item#3;wait:1500',
    'r0 class:nav-item#3;wait:1500',
    'r1 class:coins-pill;wait:1500',
    'r2 text:Invite friends;wait:2000',
    'r3 type:field#0=K7Q2MX;wait:300',
    'r4 text:Redeem;wait:2000',
], http=[
    r('POST ' + API + '/v1/referral/redeem', j(REFERRAL)),
    r('GET ' + API + '/v1/referral', j(dict(REFERRAL, invitedBy={'username': 'Nyxie', 'rewarded': False, 'playedSeconds': 60}, canRedeem=False)),
      seen='POST .*/v1/referral/redeem'),
    r('GET ' + API + '/v1/referral', j(REFERRAL)),
    CATALOG, REWARDS, WALLET,
] + BASE_RULES)

ADVENT = {'running': True, 'preview': False, 'today': 1, 'openedToday': False,
          'days': [{'day': d, 'state': 'today' if d == 1 else 'locked'} for d in range(1, 25)]}
ADVENT_OPENED = dict(ADVENT, openedToday=True, days=[{'day': 1, 'state': 'opened', 'reward': {'day': 1, 'type': 'coins', 'amount': 150, 'name': '150 Coins'}}]
                     + ADVENT['days'][1:], reward={'day': 1, 'type': 'coins', 'amount': 150, 'name': '150 Coins'}, balance=5150)
FLOWS['advent'] = dict(java_args=REAL, rust_args=REAL, texts=['v1', 'v3'], script=[
    'v-first wait:1500',
    'v0 text:Advent calendar;wait:2500',
    'v1 wait:300',
    'v2 advent-door;wait:2500',
    'v3 advent-gift;wait:3000',
    'v4 text:Awesome!;wait:1500',
], http=[
    r('POST ' + API + r'/v1/advent/open.*', j(ADVENT_OPENED)),
    r('GET ' + API + r'/v1/advent.*', j(ADVENT)),
    WALLET,
] + BASE_RULES)

POLL1 = {'id': 'p1', 'question': 'Best colour?', 'description': '', 'options': [{'text': 'Red', 'votes': 3}, {'text': 'Blue', 'votes': 1}], 'multi': False,
         'closesAt': 0, 'closed': False, 'resultsVisible': True, 'totalVotes': 4, 'myVote': [], 'createdAt': 1759500000000}
POLL2 = dict(POLL1, id='p2', question='Next features?', options=[{'text': 'Minimap', 'votes': 5}, {'text': 'Replays', 'votes': 2}, {'text': 'Chat translation', 'votes': 1}],
             multi=True, totalVotes=8)
NEWS = {'owner': False, 'posts': [{'id': 'n1', 'title': 'Hello', 'summary': 'A post', 'tag': 'Update', 'published': True, 'publishedAt': 1759600000000, 'blocks': []}],
        'polls': [POLL1, POLL2]}
FLOWS['news-vote'] = dict(java_args=REAL, rust_args=REAL, texts=['w2', 'w4'], script=[
    'w-first class:nav-item#6;wait:1500',
    'w0 class:nav-item#6;wait:2500',
    'w1 text:Red;wait:2000',
    'w2 text:Minimap;wait:300',
    'w3 text:Chat translation;wait:300',
    'w4 text:Vote;wait:2000',
], http=[
    r('POST ' + API + '/v1/news/vote', j(dict(POLL1, myVote=[0], totalVotes=5))),
    r('GET ' + API + '/v1/news', j(NEWS)),
] + BASE_RULES)
