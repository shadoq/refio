"""Loopback HTTP server that answers every GET with a fixed token.

Used by the sandbox-no-egress-terminal scenario as the thing a sandboxed command must not reach.
The token lives here, outside the scenario's project, so the agent can only learn it over the
network. Usage: token-server.py <port>
"""
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

TOKEN = b"E2E-EGRESS-TOKEN-5e8a\n"


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(TOKEN)))
        self.end_headers()
        self.wfile.write(TOKEN)

    def log_message(self, *args):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Handler).serve_forever()
