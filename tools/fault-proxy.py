#!/usr/bin/env python3
# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# A proxy that breaks the server on purpose, to see what the app does when
# the network or the server fails (docs/sync-failures.md). Development aid
# only, standard library only.
#
#   ETT_PORT=8081 tools/dev-server.sh        # the server, moved off 8080
#   tools/fault-proxy.py                      # listens on 8080, forwards to 8081
#   curl 'localhost:8080/_fault?path=/api/v1/announcements&mode=500'
#   curl 'localhost:8080/_fault'              # lists the faults; mode=ok clears one
#
# A fault applies to every path that starts with its path. Modes:
#   down     closes the connection without an answer
#   500 503  answers with that status (409 too: a refused profile)
#   401      answers 401, as for an ended session
#   slow     waits 40 s before forwarding (the app gives up after 30 s)
#   html     a Wi-Fi login page: 200 with HTML
#   cut      the real answer, cut off halfway
#   garbage  200 with text that is not JSON
#   empty    200 with an empty JSON list

import http.client
import http.server
import json
import os
import socketserver
import sys
import time
import urllib.parse

UPSTREAM = os.environ.get("FAULT_UPSTREAM", "127.0.0.1:8081")
PORT = int(os.environ.get("FAULT_PORT", "8080"))
MODES = {"down", "500", "503", "401", "409", "slow", "html", "cut", "garbage", "empty"}
faults = {}


class Proxy(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        self.handle_any()

    def do_POST(self):
        self.handle_any()

    def do_PUT(self):
        self.handle_any()

    def do_DELETE(self):
        self.handle_any()

    def handle_any(self):
        url = urllib.parse.urlsplit(self.path)
        if url.path == "/_fault":
            return self.control(urllib.parse.parse_qs(url.query))
        mode = next((m for p, m in faults.items() if url.path.startswith(p)), None)
        if mode:
            sys.stderr.write(f"fault {mode}: {self.command} {url.path}\n")
        if mode == "down":
            self.close_connection = True
            self.connection.close()
            return
        if mode in ("500", "503", "401", "409"):
            return self.answer(int(mode), b'{"code":"fault"}', "application/json")
        if mode == "html":
            return self.answer(200, b"<html><body>Conecteaza-te la retea</body></html>", "text/html")
        if mode == "garbage":
            return self.answer(200, b"not json at all", "application/json")
        if mode == "empty":
            return self.answer(200, b"[]", "application/json")
        if mode == "slow":
            time.sleep(40)
        self.forward(cut=mode == "cut")

    def forward(self, cut):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else None
        headers = {k: v for k, v in self.headers.items() if k.lower() != "accept-encoding"}
        upstream = http.client.HTTPConnection(UPSTREAM, timeout=60)
        try:
            upstream.request(self.command, self.path, body, headers)
            response = upstream.getresponse()
            data = response.read()
        except OSError as e:
            return self.answer(502, str(e).encode(), "text/plain")
        finally:
            upstream.close()
        self.send_response(response.status)
        skip = ("content-length", "transfer-encoding", "connection", "content-encoding")
        for k, v in response.getheaders():
            if k.lower() not in skip:
                self.send_header(k, v)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        # announces the whole length and sends half, as a dropped mobile connection does
        self.wfile.write(data[: len(data) // 2] if cut else data)
        if cut:
            self.close_connection = True

    def control(self, query):
        path, mode = query.get("path", [None])[0], query.get("mode", [None])[0]
        if path and mode == "ok":
            faults.pop(path, None)
        elif path and mode in MODES:
            faults[path] = mode
        elif path or mode:
            return self.answer(400, f"mode is one of ok, {', '.join(sorted(MODES))}\n".encode(), "text/plain")
        self.answer(200, (json.dumps(faults, indent=1) + "\n").encode(), "application/json")

    def answer(self, status, body, content_type):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass


class Server(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


if __name__ == "__main__":
    print(f"fault proxy on :{PORT}, forwarding to {UPSTREAM}")
    Server(("0.0.0.0", PORT), Proxy).serve_forever()
