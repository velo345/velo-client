#!/usr/bin/env python3
"""A local stand-in for the Velo server and file hosts for the data-layer gate: `server.py <port> <serve dir> <log file>`.
Serves what is in the serve dir and logs every request (method, path, the headers that matter, body hash)."""
import hashlib, json, sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

port, serve, log = int(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *args):
        pass

    def record(self, body=b''):
        line = '%s %s auth=%s type=%s accept=%s body=%d:%s\n' % (self.command, self.path, self.headers.get('Authorization'), self.headers.get('Content-Type'),
                                                                   None if self.headers.get('Accept') == '*/*' else self.headers.get('Accept'), len(body), hashlib.sha256(body).hexdigest()[:16])
        with log.open('a') as f:
            f.write(line)

    def send(self, status, body, kind='application/json'):
        data = body if isinstance(body, bytes) else body.encode()
        self.send_response(status)
        self.send_header('Content-Type', kind)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        self.record()
        path = self.path.split('?')[0]
        routes = {'/v1/cosmetics/catalog': 'catalog.json', '/v1/servers/profiles': 'server-profiles.json'}
        if path in routes:
            return self.send(200, (serve / routes[path]).read_bytes())
        if path.startswith('/v1/cosmetics/file/'):
            f = serve / 'cosmetics' / path.rsplit('/', 1)[1]
            return self.send(200, f.read_bytes(), 'application/octet-stream') if f.is_file() else self.send(404, '{"error":"gone"}')
        if path.startswith('/v1/profiles/shared/'):
            if path.endswith('/ABC234'):
                return self.send(200, (serve / 'shared.json').read_bytes())
            return self.send(404, '{"error":"No such profile code"}')
        f = serve / path.lstrip('/')
        if f.is_file():
            return self.send(200, f.read_bytes(), 'application/octet-stream')
        self.send(404, '{}')

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get('Content-Length') or 0))
        self.record(body)
        path = self.path.split('?')[0]
        if self.headers.get('Authorization') == 'Bearer badtoken':
            return self.send(403, '{"error":"Velo+ members only"}')
        if path == '/v1/clips/upload':
            return self.send(200, '{"id":"AbCdEfGh12","url":"https:\\/\\/velo-client.com\\/c\\/AbCdEfGh12","expiresAt":1900000000000}')
        if path == '/v1/profiles/share':
            return self.send(200, '{"code":"VELO-ABC234"}')
        self.send(200, '{}')


ThreadingHTTPServer(('127.0.0.1', port), Handler).serve_forever()
