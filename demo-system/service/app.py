import json
import os
import signal
import sys
from http import HTTPStatus
from http.client import HTTPException
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Event
from urllib.request import ProxyHandler, build_opener


SERVICE_NAME = os.environ["SERVICE_NAME"]
INVENTORY_URL = os.environ["INVENTORY_URL"] if SERVICE_NAME == "orders" else None
DIRECT_HTTP = build_opener(ProxyHandler({}))
INVENTORY_FAILED = Event()


class HealthHandler(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/fail" or SERVICE_NAME != "inventory":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        INVENTORY_FAILED.set()
        self.send_json(HTTPStatus.OK, {"service": SERVICE_NAME, "status": "unhealthy"})

    def do_GET(self):
        if self.path != "/health":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        healthy = not INVENTORY_FAILED.is_set()
        result = {"service": SERVICE_NAME}
        if INVENTORY_URL is not None:
            try:
                with DIRECT_HTTP.open(INVENTORY_URL, timeout=0.5) as response:
                    healthy = 200 <= response.status < 300
            except (OSError, HTTPException):
                healthy = False

            result["inventory"] = "available" if healthy else "unavailable"

        result["status"] = "healthy" if healthy else "unhealthy"
        self.send_json(HTTPStatus.OK if healthy else HTTPStatus.SERVICE_UNAVAILABLE, result)

    def send_json(self, status, result):
        body = (json.dumps(result) + "\n").encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    with ThreadingHTTPServer(("0.0.0.0", 8080), HealthHandler) as server:
        server.serve_forever()
