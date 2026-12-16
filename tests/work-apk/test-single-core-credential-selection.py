"""Test credential input selection with inert bytes. No APK or real key is used."""
import base64
import json
import os
from pathlib import Path
import runpy
import tempfile
import unittest

load = runpy.run_path(str(Path(__file__).resolve().parents[2] / "tools/sign-single-owner-core.py"))["load_core_material"]
PASS = "synthetic_test_password_0000"
BYTES = b"x" * 640


class CredentialSelection(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / "inert.p12"
        self.path.write_bytes(BYTES)
        self.path.chmod(0o600)
        self.bundle = json.dumps({"schema": 1, "password": PASS,
            "keys": {"core": base64.b64encode(BYTES).decode(), "m01": "", "m02": "", "m03": ""}})

    def test_existing_store_only(self):
        self.assertEqual(load(self.path, PASS, ""), (BYTES, PASS))

    def test_previous_bundle_still_works(self):
        self.assertEqual(load(None, "", self.bundle), (BYTES, PASS))

    def test_sources_cannot_be_mixed(self):
        for args in ((self.path, PASS, self.bundle), (None, PASS, self.bundle)):
            with self.assertRaises(ValueError):
                load(*args)

    def test_bad_password_or_file_size_refused(self):
        for password in ("", "short"):
            with self.assertRaises(ValueError):
                load(self.path, password, "")
        for size in (499, 8193):
            self.path.write_bytes(b"x" * size)
            with self.assertRaises(ValueError):
                load(self.path, PASS, "")

    def test_shared_permissions_refused(self):
        self.path.chmod(0o640)
        with self.assertRaises(ValueError):
            load(self.path, PASS, "")

    def test_symlink_and_special_file_refused(self):
        link = self.path.with_name("link.p12")
        link.symlink_to(self.path)
        with self.assertRaises(OSError):
            load(link, PASS, "")
        pipe = self.path.with_name("fifo.p12")
        os.mkfifo(pipe, 0o600)
        with self.assertRaises(ValueError):
            load(pipe, PASS, "")


if __name__ == "__main__":
    unittest.main()
