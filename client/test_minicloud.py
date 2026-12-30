"""Offline client tests against a scripted loopback server. Run with python3 -B client/test_minicloud.py."""
import contextlib
import http.server
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

import minicloud

IMAGE = "registry.example/app@sha256:" + "a" * 64
DROP = object()


def row(state="RUNNING", readiness="READY", reason="HEALTHY"):
    return dict(id="i-1", state=state, readiness=readiness, readinessReason=reason)


def error(status, message="synthetic", unknown=False):
    return status, dict(statusCode=status, message=message, fields=[], requestId="r-1", outcomeUnknown=unknown,
                        recovery="synthetic step")


class ClientTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.home = Path(temp.name)
        self.spec = self.home / "app.json"
        self.spec.write_text(json.dumps(dict(name="app", image=IMAGE, cpu=1, memory=32)))
        self.state = self.home / "app.state.json"
        self.script, self.seen = [], []
        test = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def serve(self):
                body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
                if self.path == "/users/login":
                    answer = (200, dict(token="session-token"))
                else:
                    test.seen.append((self.command, self.path, json.loads(body) if body else None))
                    expected, answer = test.script.pop(0) if test.script else (None, error(500))
                    if expected != self.command:
                        answer = error(418, f"unexpected {self.command}")
                if answer is DROP:
                    self.close_connection = True
                    return
                payload = json.dumps(answer[1]).encode() if answer[1] is not None else b""
                self.send_response(answer[0])
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)

            do_GET = do_POST = do_DELETE = serve

            def log_message(self, *_):
                pass

        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        threading.Thread(target=server.serve_forever, args=(0.01,), daemon=True).start()
        origin = f"http://127.0.0.1:{server.server_port}"
        environment = patch.dict(os.environ, dict(MINICLOUD_API_URL=origin, MINICLOUD_AUTH_URL=origin,
                                                  MINICLOUD_EMAIL="owner@example.invalid",
                                                  MINICLOUD_PASSWORD="synthetic-password"))
        environment.start()
        self.addCleanup(environment.stop)
        poll = patch("minicloud.POLL_SECONDS", 0.02)
        poll.start()
        self.addCleanup(poll.stop)

    def run_client(self, *args, script=(), timeout=5):
        self.script, self.seen = list(script), []
        output = io.StringIO()
        with patch.object(sys, "argv", ["minicloud", *map(str, args), "--timeout", str(timeout)]), \
                contextlib.redirect_stdout(output):
            code = minicloud.main()
        self.assertEqual([], self.script, "unused responses")
        for secret in ("synthetic-password", "session-token"):
            self.assertNotIn(secret, output.getvalue())
            for path in self.home.iterdir():
                self.assertNotIn(secret, path.read_text())
        return code, json.loads(output.getvalue())

    def deploy(self, *extra, **options):
        return self.run_client("deploy", self.spec, "--state", self.state, *extra, **options)

    def saved(self):
        return json.loads(self.state.read_text())

    def created(self):
        self.assertEqual(0, self.deploy(script=[("POST", (200, row("STARTING"))), ("GET", (200, row()))])[0])

    def test_lost_response_replays_one_token_and_later_runs_do_not_create(self):
        code, report = self.deploy(script=[("POST", DROP), ("POST", error(500, unknown=True)),
                                           ("POST", (200, row("STARTING", "NOT_READY", "STARTING"))),
                                           ("GET", (200, row("STARTING", "NOT_READY", "STARTING"))),
                                           ("GET", error(500)), ("GET", (200, row()))])
        self.assertEqual((0, True, "i-1"), (code, report["ready"], report["instanceId"]))
        tokens = {body["clientToken"] for method, _, body in self.seen if method == "POST"}
        self.assertEqual({self.saved()["clientToken"]}, tokens)
        self.assertEqual(0o600, self.state.stat().st_mode & 0o777)
        self.assertEqual(0, self.deploy(script=[("GET", (200, row()))])[0])

    def test_unconfirmed_create_blocks_cleanup_until_resolved(self):
        code, report = self.deploy(script=[("POST", DROP)], timeout=0)
        self.assertEqual((6, True), (code, report["outcomeUnknown"]))
        token = self.saved()["clientToken"]
        self.assertEqual(6, self.run_client("delete", "--state", self.state)[0])
        # A denial now says nothing about the earlier attempt.
        self.assertEqual(3, self.deploy(script=[("POST", error(403))])[0])
        self.assertEqual("pending", self.saved()["phase"])
        self.assertEqual(7, self.deploy(script=[("POST", error(409, minicloud.TOKEN_CONFLICT))])[0])
        self.assertEqual("pending", self.saved()["phase"])
        self.assertEqual(0, self.deploy(script=[("POST", (200, row())), ("GET", (200, row()))])[0])
        self.assertEqual(token, self.seen[0][2]["clientToken"])

    def test_refused_create_leaves_nothing_to_clean_up(self):
        for answer, expected in ((error(400), 7), (error(403), 3), (error(409), 7)):
            code, report = self.deploy(script=[("POST", answer)])
            self.assertEqual((expected, "r-1", "synthetic step"), (code, report["requestId"], report["recovery"]))
            self.assertEqual("rejected", self.saved()["phase"])
            self.assertEqual(0, self.run_client("delete", "--state", self.state)[0])

    def test_failed_launch_timeout_and_missing_health_check_have_distinct_codes(self):
        diagnosis = dict(outcome="EXITED", exitCode=17, entries=[])
        code, report = self.deploy(script=[("POST", (200, row())), ("GET", (200, row("STOPPED", "NOT_READY", "FAILED"))),
                                           ("GET", (200, diagnosis))])
        self.assertEqual((4, 17), (code, report["diagnostics"]["exitCode"]))
        code, report = self.deploy(script=[("GET", (200, row("RUNNING", "NOT_READY", "UNHEALTHY"))),
                                           ("GET", error(403))], timeout=0)
        self.assertEqual((5, "timeout"), (code, report["error"]))
        self.assertIn("unavailable", report["diagnostics"])
        unchecked = ("GET", (200, row("RUNNING", "UNKNOWN", "NO_HEALTH_CHECK")))
        with patch("minicloud.POLL_SECONDS", 0):
            self.assertEqual("readiness_unknown", self.deploy(script=[unchecked])[1]["error"])
            code, report = self.deploy("--accept-running", script=[unchecked])
        self.assertEqual((0, None), (code, report["ready"]))

    def test_changed_workload_or_service_never_reuses_a_deployment(self):
        self.created()
        self.spec.write_text(json.dumps(dict(name="app", image=IMAGE, cpu=1, memory=64)))
        self.assertEqual((2, []), (self.deploy()[0], self.seen))
        self.state.write_text(json.dumps(dict(self.saved(), api="http://127.0.0.1:1")))
        self.assertEqual((2, []), (self.run_client("delete", "--state", self.state)[0], self.seen))

    def test_stop_and_start_settle_on_observed_state(self):
        self.created()
        stopped = ("GET", (200, row("STOPPED", "NOT_READY", "STOPPED")))
        state = ("--state", self.state)
        self.assertEqual(0, self.run_client("stop", *state, script=[
            ("POST", (202, None)), ("GET", (200, row("STOPPING", "NOT_READY", "STOPPING"))), stopped])[0])
        self.assertEqual(0, self.run_client("stop", *state, script=[("POST", error(409)), stopped, stopped])[0])
        code, report = self.run_client("stop", *state, script=[("POST", DROP), ("GET", (200, row()))])
        self.assertEqual((6, True), (code, report["outcomeUnknown"]))
        self.assertEqual(7, self.run_client("stop", *state, script=[("POST", error(409)), ("GET", (200, row("STARTING")))])[0])
        self.assertEqual(0, self.run_client("start", *state, script=[("POST", DROP), ("GET", (200, row())),
                                                                     ("GET", (200, row()))])[0])

    def test_delete_is_repeatable_and_a_typed_id_must_exist(self):
        self.created()
        code, report = self.run_client("delete", "--state", self.state, script=[
            ("DELETE", error(409)), ("DELETE", DROP), ("DELETE", error(404))])
        self.assertEqual((0, True), (code, report["alreadyAbsent"]))
        self.assertEqual((0, []), (self.run_client("delete", "--state", self.state)[0], self.seen))
        self.assertEqual(7, self.run_client("status", "--state", self.state)[0])
        self.assertEqual(7, self.run_client("delete", "--id", "i-typo", script=[("DELETE", error(404))])[0])
        self.assertEqual(3, self.run_client("delete", "--id", "i-1", script=[("DELETE", error(403))])[0])
        self.assertEqual({"/v1/instances/i-1"}, {path for _, path, _ in self.seen})
        self.created()

    def test_logs_pass_bounds_and_report_denial(self):
        code, report = self.run_client("logs", "--id", "i-1", "--tail", "5", "--since", "2026-12-30T10:00:00Z",
                                       script=[("GET", (200, dict(outcome="RUNNING")))])
        self.assertEqual((0, "RUNNING"), (code, report["diagnostics"]["outcome"]))
        self.assertEqual("/v1/instances/i-1/diagnostics?tail=5&since=2026-12-30T10%3A00%3A00Z", self.seen[0][1])
        self.assertEqual(3, self.run_client("logs", "--id", "i-1", script=[("GET", error(403))])[0])

    def test_unsafe_input_is_refused_before_any_request(self):
        for url in ("http://192.0.2.1:7070", "http://user@127.0.0.1", "ftp://127.0.0.1", "http://127.0.0.1:7070/x"):
            with patch.dict(os.environ, MINICLOUD_AUTH_URL=url):
                self.assertEqual((2, []), (self.run_client("status", "--id", "i-1")[0], self.seen))
        for image in ("app:latest", None):
            self.spec.write_text(json.dumps(dict(name="app", image=image)))
            self.assertEqual((2, []), (self.deploy()[0], self.seen))
        self.assertFalse(self.state.exists())

    def test_concurrent_command_is_refused_but_reads_continue(self):
        self.created()
        with minicloud.locked(self.state):
            self.assertEqual("busy", self.run_client("delete", "--state", self.state)[1]["error"])
            self.assertEqual(0, self.run_client("status", "--state", self.state, script=[("GET", (200, row()))])[0])


if __name__ == "__main__":
    unittest.main()
