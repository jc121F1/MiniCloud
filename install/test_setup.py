"""Offline installer contract tests. Run with python3 -B install/test_setup.py."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import setup


class SetupTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.home = Path(temp.name)
        self.state = self.home / "installation.json"
        self.owner = ["u-test", "a-test"]
        self.email = "owner@example.invalid"
        self.password = "synthetic-only"
        self.session = dict(subjectId=self.owner[0], accountId=self.owner[1], token="test-token")
        override = patch.multiple(setup, HOME=self.home, STATE=self.state)
        override.start()
        self.addCleanup(override.stop)
        setup.save(dict(project="mc-test"))

    def claim(self, email=None, password=None):
        setup.claim(json.loads(self.state.read_text()), email or self.email, password or self.password)

    @patch("setup.api")
    def test_lost_response_and_reclaim(self, api):
        api.side_effect = [(500, None), ConnectionResetError()]
        with self.assertRaises(ConnectionResetError):
            self.claim()
        api.reset_mock()
        with self.assertRaisesRegex(SystemExit, "Conflict"):
            self.claim(password="different")
        with self.assertRaisesRegex(SystemExit, "Conflict"):
            self.claim(email="second@example.invalid")
        api.assert_not_called()
        api.side_effect = [(200, self.session), (200, self.session), (200, [])]
        self.claim()
        self.assertNotIn("/users/create", [call.args[1] for call in api.call_args_list])
        record = self.state.read_text()
        self.assertEqual(self.owner, json.loads(record)["owner"])
        for value in ("pending", self.password, self.session["token"]):
            self.assertNotIn(value, record)
        api.side_effect = [(200, dict(self.session, subjectId="u-other"))]
        with self.assertRaisesRegex(SystemExit, "Conflict"):
            self.claim()
        with self.assertRaisesRegex(SystemExit, "Conflict"):
            self.claim(email="second@example.invalid")
        self.assertEqual(record, self.state.read_text())

    @patch("setup.api")
    def test_existing_user_cannot_claim_fresh_install(self, api):
        api.return_value = (200, self.session)
        with self.assertRaisesRegex(SystemExit, "unused email"):
            self.claim()
        self.assertNotIn("owner", json.loads(self.state.read_text()))

    @patch("setup.api")
    def test_protected_operation_required(self, api):
        api.side_effect = [(500, None), (200, dict(userId="u-test", accountId="a-test")),
                           (200, self.session), (403, None)]
        with self.assertRaisesRegex(SystemExit, "Instance list failed"):
            self.claim()
        self.assertEqual(self.owner, json.loads(self.state.read_text())["owner"])

    @patch("setup.shutil.which", return_value=None)
    def test_missing_docker(self, _):
        with self.assertRaisesRegex(SystemExit, "Install Docker"):
            setup.install()

    @patch("setup.docker", return_value="")
    @patch("setup.shutil.which", return_value="docker")
    def test_concurrent_setup_and_missing_marker(self, *_):
        with (self.home / "lock").open("a") as lock:
            setup.fcntl.flock(lock, setup.fcntl.LOCK_EX)
            with self.assertRaisesRegex(SystemExit, "Another installation"):
                setup.install()
        self.state.unlink()
        (self.home / "data").mkdir()
        with self.assertRaisesRegex(SystemExit, "record missing"):
            setup.install()


if __name__ == "__main__":
    unittest.main()
