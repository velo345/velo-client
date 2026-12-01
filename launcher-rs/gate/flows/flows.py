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
    r('GET ' + API + '/v1/social/state', j({'me': {'uuid': ME, 'username': 'TestPlayer'}, 'friends': [], 'seq': 1})),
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

FLOWS['explore'] = dict(script=[
    'x0 class:nav-item#3;wait:1500',
    'x1 class:coins-pill;wait:1500',
    'x2 text:Invite friends;wait:1500',
    'x3 class:nav-item#3;wait:1500;class:coins-pill;wait:1500;text:\u20ac4.99;wait:1500',
    'x4 text:Browse the Store;wait:1500;text:Wings;wait:1500;class:tile#3;wait:1500',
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
