"""Offline console tests with an in-memory upstream and loopback forms."""
import http.client
import json
import threading
import unittest
from unittest.mock import Mock
from urllib.parse import urlencode

import serve


class ConsoleTest(unittest.TestCase):
    def setUp(self):
        self.api = Mock()
        self.console = serve.Console(self.api)
        self.addCleanup(self.console.server_close)
        self.addCleanup(self.console.shutdown)
        threading.Thread(target=self.console.serve_forever, args=(0.01,), daemon=True).start()
        self.host = self.console.authority
        self.origin = "http://" + self.host
        self.key = self.console.key

    def submit(self, origin=None, host=None, key=None, **fields):
        client = http.client.HTTPConnection(self.host, timeout=5)
        self.addCleanup(client.close)
        client.request("POST", "/", urlencode(dict(key=key or self.key, **fields)),
                       {"Origin": origin or self.origin, "Host": host or self.host,
                        "Content-Type": "application/x-www-form-urlencoded"})
        response = client.getresponse()
        self.assertEqual("no-store", response.headers["Cache-Control"])
        self.assertIn("frame-ancestors 'none'", response.headers["Content-Security-Policy"])
        return response.status, response.read().decode()

    def test_untrusted_requests_never_reach_service(self):
        for fields in (dict(origin="http://elsewhere.invalid"), dict(host="elsewhere.invalid"),
                       dict(key="fake"), dict(origin="null")):
            self.assertEqual(403, self.submit(**fields)[0])
        self.assertEqual(400, self.submit(action="delete", confirm="yes", instance="../users")[0])
        self.api.call.assert_not_called()

    def test_escape_names_and_require_delete_confirmation(self):
        self.api.call.return_value = (200, [dict(name="<script>", id="i-id", state="STOPPED")])
        status, html = self.submit(action="delete", instance="i-id")
        self.assertEqual(200, status)
        self.assertIn("Tick Confirm delete", html)
        self.assertIn("&lt;script&gt;", html)
        self.assertNotIn("<script>", html)
        self.api.call.assert_called_once_with("GET", "?limit=25")

    def test_replay_after_failure_preserves_token(self):
        token = "a" * 32
        workload = json.dumps(dict(image="example.invalid/app@sha256:" + "b" * 64))
        self.api.call.side_effect = [TimeoutError(), (200, [])]
        status, html = self.submit(action="create", workload=workload, token=token)
        self.assertEqual(200, status)
        self.assertIn("Outcome unknown", html)
        self.assertIn(token, html)
        self.assertEqual(token, self.api.call.call_args_list[0].kwargs["body"]["clientToken"])


if __name__ == "__main__":
    unittest.main()
