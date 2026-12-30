"""Offline installer contract tests. Run with python3 -B install/test_setup.py."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import setup


class RegistrationTest(unittest.TestCase):
    @patch("setup.read_metadata")
    def test_recovery_requires_an_owner_not_a_member_or_missing_account(self, read):
        user = {"userId": {"S": "u-test"}, "accountId": {"S": "a-test"}}
        for result in ({}, {"Item": {"ownerId": {"S": "u-other"}}}):
            read.side_effect = [{"Items": [user]}, result]
            with self.assertRaisesRegex(SystemExit, "Conflict"):
                setup.registration("member@example.invalid")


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
        lookup = patch("setup.registration", return_value=None)
        self.lookup = lookup.start()
        self.addCleanup(lookup.stop)
        setup.save(dict(project="mc-test"))

    def claim(self, email=None, password=None):
        setup.claim(json.loads(self.state.read_text()), email or self.email, password or self.password)

    @patch("setup.api")
    def test_lost_response_and_reclaim(self, api):
        api.side_effect = [ConnectionResetError()]
        with self.assertRaises(ConnectionResetError):
            self.claim()
        self.lookup.return_value = self.owner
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
        self.lookup.return_value = self.owner
        api.return_value = (200, self.session)
        with self.assertRaisesRegex(SystemExit, "unused email"):
            self.claim()
        self.assertNotIn("owner", json.loads(self.state.read_text()))

    @patch("setup.api")
    def test_protected_operation_required(self, api):
        api.side_effect = [(200, dict(userId="u-test", accountId="a-test")),
                           (200, self.session), (403, None)]
        with self.assertRaisesRegex(SystemExit, "Instance list failed"):
            self.claim()
        self.assertEqual(self.owner, json.loads(self.state.read_text())["owner"])

    @patch("setup.api")
    def test_failed_lookup_and_rejected_create_cannot_adopt_existing_user(self, api):
        self.lookup.side_effect = [OSError(), None, self.owner]
        api.side_effect = [(409, None), (200, self.session)]
        with self.assertRaises(OSError):
            self.claim()
        api.assert_not_called()
        with self.assertRaisesRegex(SystemExit, "Registration rejected"):
            self.claim()
        with self.assertRaisesRegex(SystemExit, "unused email"):
            self.claim()
        self.assertEqual(json.loads(self.state.read_text()), {"project": "mc-test"})
        self.assertEqual(api.call_count, 1)

    @patch("setup.api")
    def test_uncertain_claim_survives_conflict_and_failed_login(self, api):
        self.lookup.side_effect = [None, None, self.owner]
        api.side_effect = [(500, None), (409, None), (500, None)]
        for message in ("outcome unknown", "outcome unknown", "Pending owner login failed"):
            with self.assertRaisesRegex(SystemExit, message):
                self.claim()
            self.assertIn("pending", json.loads(self.state.read_text()))
        with self.assertRaisesRegex(SystemExit, "Conflict"):
            self.claim(email="different@example.invalid")

    @patch("setup.shutil.which", return_value=None)
    def test_missing_docker(self, _):
        with self.assertRaisesRegex(SystemExit, "Install Docker"):
            setup.install()

    @patch("setup.claim")
    @patch("setup.getpass.getpass", return_value="synthetic-only")
    @patch("builtins.input", return_value="owner@example.invalid")
    @patch("setup.package")
    @patch("setup.api", return_value=(401, None))
    @patch("setup.docker", return_value="control")
    @patch("setup.shutil.which", return_value="docker")
    def test_approved_images_are_pinned_and_survive_a_plain_rerun(self, *_):
        self.home.chmod(0o700)
        first, second = (f"registry.example:5000/{name}@sha256:{'a' * 64}" for name in ("first", "second"))
        for unpinned in ("registry.example/first:v1", first + ",evil", "-Dx=y"):
            with self.assertRaisesRegex(SystemExit, "Approve a pinned image"):
                setup.install([unpinned])
        with patch.dict(setup.os.environ):
            for images in ([second], [first, second], []):
                setup.install(images)
            self.assertEqual(setup.os.environ["MC_ALLOWED_IMAGES"], f"jc121f1/alpine,{first},{second}")
        self.assertEqual([first, second], json.loads(self.state.read_text())["images"])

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
