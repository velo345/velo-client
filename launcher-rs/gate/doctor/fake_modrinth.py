#!/usr/bin/env python3
"""A stand-in for api.modrinth.com / cdn.modrinth.com: an HTTPS proxy answering from a case's modrinth.json.
Runs inside the Java side's own network namespace: fake_modrinth.py <case dir> <cert> <key> -- command...
(PROXY_PORT in the command is replaced by the port)."""
import json
import socketserver
import ssl
import subprocess
import sys
import threading
import urllib.parse
from pathlib import Path

case, cert, key = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
command = sys.argv[sys.argv.index("--") + 1:]
answers = json.loads((case / "modrinth.json").read_text()) if (case / "modrinth.json").exists() else {}
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(cert, key)


def head(stream):
    lines = []
    while True:
        line = stream.readline()
        if line in (b"", b"\r\n", b"\n"):
            return lines
        lines.append(line.decode("latin-1").rstrip("\r\n"))


class Handler(socketserver.BaseRequestHandler):
    def handle(self):
        try:
            raw = self.request.makefile("rb", buffering=0)
            if not head(raw):
                return
            self.request.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
            with context.wrap_socket(self.request, server_side=True) as tls:
                stream = tls.makefile("rb")
                while True:
                    request = head(stream)
                    if not request:
                        return
                    path = urllib.parse.unquote(request[0].split(" ")[1].split("?")[0])
                    status, body = 200, None
                    if path in answers.get("files", {}):
                        body = (case / answers["files"][path]).read_bytes()
                    elif path in answers:
                        body = json.dumps(answers[path]).encode()
                    else:
                        status, body = 404, b"{}"
                    tls.sendall(f"HTTP/1.1 {status} X\r\nContent-Length: {len(body)}\r\n\r\n".encode() + body)
        except (OSError, ssl.SSLError):
            pass


class Server(socketserver.ThreadingTCPServer):
    daemon_threads = True


server = Server(("127.0.0.1", 0), Handler)
threading.Thread(target=server.serve_forever, daemon=True).start()
port = str(server.server_address[1])
sys.exit(subprocess.run([a.replace("PROXY_PORT", port) for a in command]).returncode)
