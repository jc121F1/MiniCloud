import hashlib
import json
from pathlib import Path
import tempfile
import unittest

import check


class EvidenceTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.folder = Path(work.name)
        digest = "sha256:" + "a" * 64
        manifest = json.dumps({"schemaVersion": 2, "config": {"digest": digest}, "layers": []}).encode()
        (self.folder / "manifest.json").write_bytes(manifest)
        (self.folder / "before.txt").write_bytes(b"")
        self.record = check.template()
        self.record.update(revision="b" * 40, platform="linux/amd64", fresh_host=True, http_status=200,
                           manifest_digest="sha256:" + hashlib.sha256(manifest).hexdigest(),
                           docker_image_id=digest, build=dict(expected="atlas1", http="atlas1", startup="atlas1"),
                           deploy=dict(ok=True, ready=True, instance=dict(
                               state="RUNNING", readiness="READY", hostAddress="127.0.0.1",
                               assignedHostPort=49152, imageDigest=digest)),
                           elapsed_ms=dict(zip(check.STAGES, [100, 200, 300, 350, 400, 500, 600, 899999])),
                           pulls_ms={"infrastructure": [1, 90], "application": [210, 290]})
        for row in check.ROWS:
            self.record["requirements"][row] = "pass"
            (self.folder / (row + ".txt")).write_text("synthetic evidence")

    def gaps(self):
        (self.folder / "trial.json").write_text(json.dumps(self.record))
        return check.check(self.folder)

    def test_client_readiness_and_platform(self):
        self.record["platform"] = "linux/arm64"
        deploy = self.record["deploy"]
        for value in (None, False, 1):
            deploy["ready"] = value
            self.assertEqual(["platform", "ready deployment"], self.gaps())
        deploy["ready"] = True
        deploy["instance"]["readiness"] = "UNKNOWN"
        self.assertIn("ready deployment", self.gaps())

    def test_http_status(self):
        for value in (None, "200", 200.0, 201, 302, 404):
            self.record["http_status"] = value
            self.assertEqual(["HTTP 200"], self.gaps())

    def test_endpoint_and_build(self):
        instance = self.record["deploy"]["instance"]
        for port in (1024, 65535):
            instance["assignedHostPort"] = port
            self.assertEqual([], self.gaps())
        for port in (True, 0, 1023, 65536, "8080"):
            instance["assignedHostPort"] = port
            self.assertEqual(["loopback endpoint"], self.gaps())
        instance.update(assignedHostPort=8080, hostAddress="0.0.0.0")
        self.assertEqual(["loopback endpoint"], self.gaps())
        for value in (None, " ", 42):
            self.record["build"] = dict.fromkeys(self.record["build"], value)
            self.assertIn("matching build IDs", self.gaps())
        self.record["build"] = dict(expected="atlas1", http="atlas1", startup="atlas2")
        self.assertIn("matching build IDs", self.gaps())

    def test_only_redacted_instance_fields(self):
        self.record["deploy"]["instance"]["env"] = {}
        with self.assertRaises(ValueError):
            self.gaps()

    def test_strict_deadline(self):
        self.assertEqual([], self.gaps())
        self.record["elapsed_ms"]["port_released"] = 900000
        self.assertIn("total below 900 seconds", self.gaps())

    def test_cache_and_separate_pull(self):
        (self.folder / "before.txt").write_text("an unrelated cached image")
        self.record["pulls_ms"]["application"] = None
        self.assertEqual(["empty image inventory", "application pull interval"], self.gaps())

    def test_invalid_timing(self):
        for value in (True, 201, 901000, None, 0, -1, 2.3, "500"):
            self.record["elapsed_ms"]["log_verified"] = value
            self.assertIn("ordered elapsed milliseconds", self.gaps())

    def test_distinct_registry_and_config_digests(self):
        self.record["deploy"]["instance"]["imageDigest"] = self.record["manifest_digest"]
        self.assertIn("manifest config, Docker ID and API digest", self.gaps())
        (self.folder / "manifest.json").write_bytes(b"{}")
        self.assertIn("registry manifest digest", self.gaps())

    def test_no_skipped_rows_or_empty_receipts(self):
        for row in check.ROWS:
            self.record["requirements"][row] = "skipped"
            self.assertEqual([row], self.gaps())
            self.record["requirements"][row] = "pass"
        (self.folder / "C01-02.txt").write_text("  ")
        (self.folder / "C01-10.txt").unlink()
        self.assertEqual(["C01-02", "C01-10"], self.gaps())

    def test_missing_and_duplicate_keys(self):
        del self.record["requirements"]["C01-01"]
        with self.assertRaises(ValueError):
            self.gaps()
        (self.folder / "trial.json").write_text('{"x": 1, "x": 2}')
        with self.assertRaises(ValueError):
            check.check(self.folder)

    def test_pull_intervals_stay_inside_measured_phases(self):
        self.record["pulls_ms"]["application"] = [200, 300]
        self.assertEqual([], self.gaps())
        for pair in ([199, 290], [210, 301], [310, 390], [230, 230], [230, 500], [True, 290], [210], "210"):
            self.record["pulls_ms"]["application"] = pair
            self.assertIn("application pull interval", self.gaps())

    def test_invalid_metadata_and_missing_files(self):
        self.record.update(revision=10**39, fresh_host=1, platform=None)
        (self.folder / "before.txt").unlink()
        (self.folder / "manifest.json").unlink()
        self.assertEqual(["revision", "platform", "fresh host declaration", "empty image inventory",
                          "platform manifest"], self.gaps())
