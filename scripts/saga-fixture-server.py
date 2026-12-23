"""Network-only synthetic dependencies for the disposable Saga smoke test.

Never serves files. SMTP discards message contents, including OTPs. The fault proxy
can hold a committed COD participant response to exercise an ambiguous retry.
"""
import http.client
import http.server
import json
import socketserver
import threading
import time
import urllib.parse

LOCK = threading.Lock()
STATE = {"mailAccepted": 0, "providerCalls": 0, "heldResponses": 0, "holdNextInitiate": False,
         "holdNextSettle": False, "participantUnavailable": False}
RELEASE = threading.Event()


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def reply(self, status, value):
        data = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def forward_smoke(self, body=None):
        """Expose only allowlisted synthetic apps, never an arbitrary URL or local file."""
        parts = self.path.split('/', 3)
        allowed = {'auth', 'restaurant', 'order', 'cart', 'payment', 'system-config', 'communication'}
        if len(parts) != 4 or parts[2] not in allowed:
            self.reply(404, {})
            return
        path = '/' + parts[3]
        if not path.startswith(('/api/v1/', '/actuator/health', '/.well-known/jwks.json')):
            self.reply(404, {})
            return
        connection = http.client.HTTPConnection('eatzy-' + parts[2] + '-service', 8080, timeout=50)
        try:
            headers = {key: value for key, value in self.headers.items()
                       if key.lower() in ('content-type', 'authorization', 'idempotency-key')}
            connection.request(self.command, path, body, headers)
            response = connection.getresponse()
            data = response.read(1048577)
            if len(data) > 1048576:
                self.reply(502, {})
                return
            self.send_response(response.status)
            for name in ('Content-Type', 'Set-Cookie', 'Retry-After', 'WWW-Authenticate'):
                value = response.getheader(name)
                if value:
                    self.send_header(name, value)
            self.send_header('Content-Length', str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        except (OSError, http.client.HTTPException):
            self.reply(503, {})
        finally:
            connection.close()

    def do_GET(self):
        if self.path.startswith('/smoke/'):
            self.forward_smoke()
            return
        path = urllib.parse.urlsplit(self.path).path
        if path == "/control":
            with LOCK:
                self.reply(200, dict(STATE))
        elif path == "/weather":
            self.reply(200, {"weather": [{"id": 800, "main": "Clear", "description": "clear sky"}], "main": {"temp": 28, "humidity": 50}, "wind": {"speed": 1}})
        elif path.startswith("/directions/"):
            self.reply(200, {"code": "Ok", "routes": [{"distance": 0}]})
        else:
            with LOCK:
                STATE["providerCalls"] += 1
            self.reply(503, {"error": "External provider calls are excluded"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        if length < 0 or length > 262144:
            self.reply(413, {})
            return
        body = self.rfile.read(length)
        if self.path.startswith('/smoke/'):
            self.forward_smoke(body)
            return
        if self.path == "/control/participant-unavailable":
            enabled = json.loads(body).get('enabled')
            if not isinstance(enabled, bool):
                self.reply(400, {})
                return
            with LOCK:
                STATE['participantUnavailable'] = enabled
            self.reply(200, {'enabled': enabled})
        elif self.path == "/control/hold-next-initiate":
            with LOCK:
                STATE["holdNextInitiate"] = True
            RELEASE.clear()
            self.reply(200, {"armed": True})
        elif self.path == "/control/hold-next-settle":
            with LOCK:
                STATE["holdNextSettle"] = True
            RELEASE.clear()
            self.reply(200, {"armed": True})
        elif self.path == "/control/release":
            RELEASE.set()
            self.reply(200, {"released": True})
        elif self.path.startswith("/payment-proxy/api/v1/internal/payment/operations/"):
            with LOCK:
                unavailable = STATE['participantUnavailable']
            if unavailable:
                self.reply(503, {'error': 'Synthetic participant outage'})
                return
            connection = http.client.HTTPConnection("eatzy-payment-service", 8080, timeout=15)
            try:
                headers = {key: value for key, value in self.headers.items()
                           if key.lower() in ("content-type", "x-eatzy-service", "x-eatzy-service-token")}
                connection.request("POST", self.path.removeprefix("/payment-proxy"), body, headers)
                response = connection.getresponse()
                data = response.read(262145)
                parsed = json.loads(body)
                hold = False
                with LOCK:
                    action = parsed.get("action")
                    flag = {"INITIATE": "holdNextInitiate", "SETTLE": "holdNextSettle"}.get(action)
                    if response.status == 200 and flag and STATE[flag]:
                        STATE[flag] = False
                        STATE["heldResponses"] += 1
                        hold = True
                if hold:
                    RELEASE.wait(180)
                self.send_response(response.status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
            except (OSError, http.client.HTTPException, ValueError):
                try:
                    self.reply(503, {"error": "Synthetic participant connection is unavailable"})
                except OSError:
                    pass
            finally:
                connection.close()
        else:
            with LOCK:
                STATE["providerCalls"] += 1
            self.reply(503, {"error": "External provider calls are excluded"})

    do_PATCH = do_POST
    do_PUT = do_POST
    do_DELETE = do_POST


class Smtp(socketserver.StreamRequestHandler):
    def handle(self):
        self.request.settimeout(15)
        self.wfile.write(b"220 synthetic.invalid ESMTP\r\n")
        data = False
        size = 0
        for line in self.rfile:
            if data:
                size += len(line)
                if size > 1048576:
                    return
                if line == b".\r\n":
                    data = False
                    with LOCK:
                        STATE["mailAccepted"] += 1
                    self.wfile.write(b"250 Accepted and discarded\r\n")
            elif line.upper().startswith((b"EHLO", b"HELO")):
                self.wfile.write(b"250 synthetic.invalid\r\n")
            elif line.upper().startswith(b"DATA"):
                data = True
                self.wfile.write(b"354 End with dot\r\n")
            elif line.upper().startswith(b"QUIT"):
                self.wfile.write(b"221 Bye\r\n")
                return
            else:
                self.wfile.write(b"250 OK\r\n")


if __name__ == "__main__":
    smtp = socketserver.ThreadingTCPServer(("0.0.0.0", 2525), Smtp)
    smtp.daemon_threads = True
    threading.Thread(target=smtp.serve_forever, daemon=True).start()
    http.server.ThreadingHTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
