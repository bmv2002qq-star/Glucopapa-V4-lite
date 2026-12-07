"""Verify the optional sidecar gate with already-checked fixture inventories, offline."""
import contextlib
import copy
import hashlib
import importlib.util
import io
import json
import pathlib
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.dont_write_bytecode = True
path = pathlib.Path(__file__).resolve().parents[2] / "tools" / "check-work-update.py"
spec = importlib.util.spec_from_file_location("work_update", path)
update = importlib.util.module_from_spec(spec)
spec.loader.exec_module(update)


class UpdateLineage(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.dir = pathlib.Path(temp.name)
        self.sidecar = self.dir / "update-lineage.json"
        self.baseline = {
            "schema": "glucopapa-v4-lite-apk-inventory-v1", "scope": "technical-identity-only",
            "purpose": "owner-approved-pins", "declaredSourceCommit": "a"*40,
            "apk": [
                {"role": r, "file": r+".apk", "packageName": update.verify.gate.PACKAGE[r],
                 "versionCode": 1, "versionName": "0.1.1", "certificateSha256": str(i)*64,
                 "sha256": format(i+8, "x")*64, "bytes": 100}
                for i, r in enumerate(update.verify.ROLES, 1)
            ],
        }
        self.candidate = copy.deepcopy(self.baseline)
        self.candidate["declaredSourceCommit"] = "b"*40
        self.updated(self.candidate).update(versionCode=2, versionName="0.1.2", sha256="e"*64)
        self.good = update.lineage_v2(self.baseline, self.candidate)

    def updated(self, inventory, role="m01"):
        return next(row for row in inventory["apk"] if row["role"] == role)

    def write(self, obj):
        self.sidecar.write_bytes(update.canonical_json(obj))

    def assert_rejected(self, regex="does not match"):
        with self.assertRaisesRegex(ValueError, regex):
            update.verify_lineage(self.sidecar, self.baseline, self.candidate)

    def main(self, *options):
        args = ["check-work-update.py", "--current", str(self.dir), "--candidate", str(self.dir),
                "--current-pins", "irrelevant-old", "--candidate-pins", "irrelevant-new",
                "--build-tools", "irrelevant-tools", *options]
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch.object(sys, "argv", args), patch.object(update, "read_set",
                side_effect=[self.baseline, self.candidate]), contextlib.redirect_stdout(stdout), \
                contextlib.redirect_stderr(stderr):
            code = update.main()
        return code, stdout.getvalue(), stderr.getvalue()

    def test_strict_v2_confirms_exact_pair_and_apk(self):
        self.write(self.good)
        code, output, _ = self.main("--verify-lineage")
        self.assertEqual(code, 0)
        result = json.loads(output)
        self.assertIs(result["lineageVerified"], True)
        self.assertIs(result["installationPerformed"], False)
        self.assertEqual(self.good["replacementApkSha256"], "e"*64)
        self.assertEqual(self.good["candidateInventoryCanonicalSha256"],
                         hashlib.sha256(update.canonical_json(self.candidate)).hexdigest())
        self.assertEqual(self.good["baselineInventoryCanonicalSha256"],
                         hashlib.sha256(update.canonical_json(self.baseline)).hexdigest())

    def test_same_versions_and_commits_but_different_new_apk(self):
        different = copy.deepcopy(self.candidate)
        self.updated(different)["sha256"] = "f"*64
        self.write(update.lineage_v2(self.baseline, different))
        self.assert_rejected()

    def test_sidecar_from_other_baseline_rejected_when_candidate_still_valid(self):
        prior = copy.deepcopy(self.baseline)
        self.updated(prior)["sha256"] = "f"*64
        self.write(update.lineage_v2(prior, self.candidate))
        self.assert_rejected()

    def test_retained_hash_and_change_fields_are_exact(self):
        for key, value in (("retainedApkSha256", {"core": "0"*64}),
                           ("change", dict(self.good["change"], **{"from": True}))):
            with self.subTest(key=key):
                self.write(dict(self.good, **{key: value}))
                self.assert_rejected()

    def test_schema_v1_rejected_and_default_still_ignores_sidecar(self):
        self.write(dict(self.good, schema="glucopapa-v4-lite-owner-update-v1"))
        self.assert_rejected("requires the v2")
        code, output, _ = self.main()
        self.assertEqual(code, 0)
        self.assertNotIn("lineageVerified", json.loads(output))

    def test_missing_sidecar_only_blocks_explicit_mode_and_before_adb(self):
        with patch.object(update.installed_check, "verify_device") as adb:
            code, output, err = self.main("--verify-lineage", "--device-serial", "phone")
        self.assertEqual(code, 1)
        self.assertEqual(output, "")
        self.assertIn("Expected a regular v2", err)
        adb.assert_not_called()
        self.assertEqual(self.main()[0], 0)

    def test_duplicate_key_rejected(self):
        canonical = update.canonical_json(self.good).decode()
        self.sidecar.write_text('{"scope":"offline-bytes-only",' + canonical[1:], encoding="utf-8")
        self.assert_rejected("Duplicate JSON key")

    def test_strict_rejects_multiple_updates(self):
        self.updated(self.candidate, "m02").update(versionCode=2, sha256="f"*64)
        self.write(self.good)
        self.assert_rejected("exactly one updated APK")


if __name__ == "__main__":
    unittest.main()
