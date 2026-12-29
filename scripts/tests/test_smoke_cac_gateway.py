#!/usr/bin/env python3
"""Offline tests for scripts/smoke-cac-gateway.sh (ENC-1309).

Run: python3 -m unittest scripts.tests.test_smoke_cac_gateway -v
(or: python3 -m unittest discover -s scripts/tests -v)

No network beyond loopback: a stub HTTP server stands in for the
cacGateway and answers with configurable status codes per probe kind.
"""

import os
import subprocess
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / "smoke-cac-gateway.sh"
GOOD_TOKEN = "good-token"


class StubHandler(BaseHTTPRequestHandler):
    # Class-level status configuration, reset per test.
    unauth_status = 401
    auth_status = 200

    def do_GET(self):
        auth = self.headers.get("Authorization", "")
        if auth == f"Bearer {GOOD_TOKEN}":
            status = type(self).auth_status
        else:
            status = type(self).unauth_status
        self.send_response(status)
        self.end_headers()

    def log_message(self, *args):
        pass


class SmokeCacGatewayTest(unittest.TestCase):
    def setUp(self):
        StubHandler.unauth_status = 401
        StubHandler.auth_status = 200
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), StubHandler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        port = self.server.server_address[1]
        self.base_url = f"http://127.0.0.1:{port}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def run_smoke(self, token=None):
        env = dict(os.environ)
        env["CAC_GATEWAY_URL"] = self.base_url
        env.pop("CAC_GATEWAY_SMOKE_TOKEN", None)
        if token is not None:
            env["CAC_GATEWAY_SMOKE_TOKEN"] = token
        return subprocess.run(
            ["bash", str(SCRIPT)],
            capture_output=True,
            text=True,
            env=env,
            timeout=60,
        )

    def test_mounted_routes_pass_unauthenticated(self):
        result = self.run_smoke()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("PASS unauthenticated GET /api/environments -> 401", result.stdout)
        self.assertIn("authenticated probes skipped", result.stdout)

    def test_mounted_routes_pass_authenticated(self):
        result = self.run_smoke(token=GOOD_TOKEN)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("PASS authenticated GET /api/account/github-installation -> 200", result.stdout)

    def test_stale_gateway_405_fails_unauthenticated(self):
        # The ENC-1309 production regression: pre-management handler 405s GETs.
        StubHandler.unauth_status = 405
        result = self.run_smoke()
        self.assertEqual(result.returncode, 1)
        self.assertIn("405 (registered route not mounted", result.stderr)

    def test_authenticated_405_fails(self):
        StubHandler.auth_status = 405
        result = self.run_smoke(token=GOOD_TOKEN)
        self.assertEqual(result.returncode, 1)
        self.assertIn("FAIL authenticated GET /api/environments -> 405", result.stderr)

    def test_authenticated_401_fails(self):
        StubHandler.auth_status = 401
        result = self.run_smoke(token=GOOD_TOKEN)
        self.assertEqual(result.returncode, 1)
        self.assertIn("smoke token rejected", result.stderr)

    def test_unmounted_route_404_fails(self):
        StubHandler.unauth_status = 404
        result = self.run_smoke()
        self.assertEqual(result.returncode, 1)


if __name__ == "__main__":
    unittest.main()
