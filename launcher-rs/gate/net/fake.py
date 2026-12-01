"""The fake internet for gate/net: HTTPS for every host the launcher talks to, Minecraft status servers, the DNS SRV
answer and the arcade relay - all on loopback, inside a network namespace that has nothing else.

Every request is written to <log> as one JSON line; the replies come from the scenario's rules."""
import base64, hashlib, json, re, socket, ssl, struct, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

IGNORED_HEADERS = {'host', 'connection', 'upgrade', 'http2-settings'}


class State:
    def __init__(self, rules, log):
        self.rules = rules
        self.used = [0] * len(rules)
        self.log = open(log, 'a')
        self.lock = threading.Lock()
        self.lines = []

    def write(self, entry):
        with self.lock:
            self.log.write(json.dumps(entry, sort_keys=True) + '\n')
            self.log.flush()
            self.lines.append(entry['request'])

    def saw(self, pattern):
        with self.lock:
            return any(re.search(pattern, l) for l in self.lines)

    def reply(self, line, body, auth):
        with self.lock:
            for i, rule in enumerate(self.rules):
                # 'seen' / 'unseen': a request line (regex, searched) that came / did not come before this one - lets a
                # flow script the server's state without counting calls (the party state after "respond")
                earlier = self.lines   # includes this request: a pattern must not match its own line
                if re.fullmatch(rule['match'], line) and rule.get('body_has', '') in body.decode('latin-1') \
                        and rule.get('auth', '') in auth \
                        and (not rule.get('seen') or any(re.search(rule['seen'], l) for l in earlier)) \
                        and (not rule.get('unseen') or not any(re.search(rule['unseen'], l) for l in earlier)):
                    replies = rule['replies']
                    answer = replies[min(self.used[i], len(replies) - 1)]
                    self.used[i] += 1
                    return answer
        return {'status': 404, 'body': '{"error":"no rule"}'}


def handler(state):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = 'HTTP/1.1'

        def log_message(self, *args):
            pass

        def serve(self):
            length = int(self.headers.get('Content-Length') or 0)
            body = self.rfile.read(length) if length else b''
            host = (self.headers.get('Host') or '').split(':')[0]
            line = f'{self.command} {host}{self.path}'
            headers = {k.lower(): v for k, v in self.headers.items() if k.lower() not in IGNORED_HEADERS}
            entry = {'request': line, 'headers': headers}
            if body:
                entry['body'] = body.decode() if len(body) < 4000 and is_text(body) else 'sha256:' + hashlib.sha256(body).hexdigest()
            state.write(entry)
            answer = state.reply(line, body, headers.get('authorization', ''))
            if answer.get('hold_until'):
                # a long poll that answers when the flow has got far enough (a party event after the sync was applied)
                end = time.time() + answer.get('hold_max', 35)
                while time.time() < end and not state.saw(answer['hold_until']):
                    time.sleep(0.1)
            if answer.get('delay'):
                time.sleep(answer['delay'])
            if answer.get('drop'):
                self.close_connection = True
                return
            data = base64.b64decode(answer['b64']) if 'b64' in answer else answer.get('body', '').encode()
            try:
                self.send_response(answer.get('status', 200))
                for k, v in answer.get('headers', {}).items():
                    self.send_header(k, v)
                self.send_header('Content-Length', str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            except (BrokenPipeError, ConnectionResetError, ssl.SSLError):
                pass

        do_GET = do_POST = serve

    return Handler


def is_text(body):
    try:
        body.decode()
        return True
    except UnicodeDecodeError:
        return False


class Server(ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 256

    def handle_error(self, request, client_address):
        pass


def var_int(data, at):
    result = shift = 0
    while True:
        b = data[at]
        result |= (b & 0x7F) << shift
        at += 1
        if not b & 0x80:
            return result, at
        shift += 7


def put_var_int(n):
    out = b''
    while True:
        if n & ~0x7F == 0:
            return out + bytes([n])
        out += bytes([n & 0x7F | 0x80])
        n >>= 7


def listen(port, serve):
    s = socket.socket()
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(('127.0.0.1', port))
    s.listen(256)

    def loop():
        while True:
            client, _ = s.accept()
            threading.Thread(target=serve, args=(client,), daemon=True).start()

    threading.Thread(target=loop, daemon=True).start()


def status_server(state, port, spec):
    def serve(client):
        data = b''
        client.settimeout(3)
        try:
            while True:
                chunk = client.recv(4096)
                if not chunk:
                    return
                data += chunk
                length, at = var_int(data, 0)
                end = at + length
                if len(data) >= end + 2:
                    break
        except (OSError, IndexError):
            return
        state.write({'request': f'PING {port}', 'bytes': data.hex()})
        text = spec['json'].encode()
        payload = put_var_int(spec.get('packet', 0)) + put_var_int(len(text)) + text
        client.sendall(put_var_int(len(payload)) + payload)
        time.sleep(0.2)
        client.close()

    listen(port, serve)


def dns_server(state, records):
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(('127.0.0.1', 53))

    def name_bytes(name):
        return b''.join(bytes([len(p)]) + p.encode() for p in name.split('.')) + b'\0'

    def loop():
        while True:
            data, address = s.recvfrom(4096)
            at, labels = 12, []
            while data[at]:
                labels.append(data[at + 1:at + 1 + data[at]].decode())
                at += data[at] + 1
            name = '.'.join(labels)
            kind = struct.unpack('>H', data[at + 1:at + 3])[0]
            question = data[12:at + 5]
            record = records.get(name) if kind == 33 else None
            if kind == 33:
                state.write({'request': f'SRV {name}'})
            if record:
                port, target = record
                rdata = struct.pack('>HHH', 0, 0, port) + name_bytes(target)
                answer = data[:2] + struct.pack('>HHHHH', 0x8180, 1, 1, 0, 0) + question + b'\xc0\x0c' \
                    + struct.pack('>HHIH', 33, 1, 60, len(rdata)) + rdata
            else:
                answer = data[:2] + struct.pack('>HHHHH', 0x8183, 1, 0, 0, 0) + question
            s.sendto(answer, address)

    threading.Thread(target=loop, daemon=True).start()


def relay(state, port):
    """The arcade relay: HOST gets OPEN for a guest, a JOIN gets OK and one line back."""
    def serve(client):
        f = client.makefile('rwb')

        def line():
            return f.readline().decode().rstrip('\n')

        first = line()
        state.write({'request': f'RELAY {first}'})
        if first.startswith('ARCADE HOST'):
            f.write(b'OK\nOPEN s1 uuid-guest Guest Name\n')
        elif first.startswith('ARCADE JOIN badtoken'):
            f.write(b'ERR No such party\n')
        elif first.startswith('ARCADE JOIN'):
            f.write(b'OK\n{"t":"world","seed":7}\n')
        elif first.startswith('ARCADE DATA'):
            f.write(b'{"t":"move","x":1}\nnot json\n')
        f.flush()
        while True:
            got = line()
            if not got:
                break
            state.write({'request': f'RELAY-LINE {got}'})
        client.close()

    listen(port, serve)


def main():
    script, log, cert, key = sys.argv[1:5]
    spec = json.load(open(script))
    state = State(spec.get('http', []), log)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    context.set_alpn_protocols(['http/1.1'])
    server = Server(('127.0.0.1', 443), handler(state))
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    for port, status in spec.get('status', {}).items():
        status_server(state, int(port), status)
    dns_server(state, spec.get('srv', {}))
    relay(state, 25600)
    print('ready', flush=True)
    while True:
        time.sleep(60)


main()
