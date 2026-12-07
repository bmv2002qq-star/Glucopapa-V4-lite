"""Offline tests of staging and publication; APK parser/signatures use fixture metadata."""
import copy
import hashlib
import importlib.util
import json
import pathlib
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.dont_write_bytecode = True
path = pathlib.Path(__file__).resolve().parents[2] / "tools" / "prepare-work-update.py"
spec = importlib.util.spec_from_file_location("prepare_update", path)
update = importlib.util.module_from_spec(spec)
spec.loader.exec_module(update)


def digest(data):
    return hashlib.sha256(data).hexdigest()


class PrepareUpdate(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.base = pathlib.Path(tmp.name)
        self.current = self.base / "current"
        self.current.mkdir()
        self.replacement = self.base / "new.apk"
        self.out = self.base / "ready"
        self.current_pins = self.base / "approved-old.json"
        self.after_pins = self.base / "approved-new.json"
        self.before = {
            "purpose": "owner-approved-pins", "declaredSourceCommit": "a" * 40,
            "components": {r: {"certificateSha256": str(i) * 64, "versionCode": 1}
                           for i, r in enumerate(update.verify.ROLES, 1)},
        }
        self.after = copy.deepcopy(self.before)
        self.after["declaredSourceCommit"] = "b" * 40
        self.after["components"]["m01"]["versionCode"] = 2
        for role, identity in self.before["components"].items():
            self.apk(self.current / (role + ".apk"), role, identity)
        self.apk(self.replacement, "m01", self.after["components"]["m01"])
        self.write(self.current / "apk-inventory.json", self.inspect(self.current, self.before, None))
        p = patch.object(update.verify, "inspect", side_effect=self.inspect)
        self.addCleanup(p.stop)
        p.start()

    def write(self, path, value):
        path.write_bytes(update.json_bytes(value))

    def apk(self, path, role, identity):
        self.write(path, {"pkg": update.verify.gate.PACKAGE[role], **identity})

    def inspect(self, folder, expected, tools):
        self.assertEqual({p.name for p in folder.glob("*.apk")},
                         {r + ".apk" for r in update.verify.ROLES})
        rows = []
        for r, identity in expected["components"].items():
            file = r + ".apk"
            payload = (folder / file).read_bytes()
            actual = json.loads(payload)
            if actual != {"pkg": update.verify.gate.PACKAGE[r], **identity}:
                raise ValueError("Unexpected APK identity: " + r)
            rows.append({"file": file, "packageName": actual["pkg"], "role": r, **identity,
                         "sha256": digest(payload), "bytes": len(payload), "versionName": str(actual["versionCode"])})
        return {"schema": "glucopapa-v4-lite-apk-inventory-v1", "scope": "technical-identity-only",
                "purpose": expected["purpose"], "declaredSourceCommit": expected["declaredSourceCommit"], "apk": rows}

    def pack(self, **kwargs):
        self.write(self.current_pins, self.before)
        self.write(self.after_pins, self.after)
        return update.prepare(self.current, self.current_pins, self.after_pins, "m01",
                              self.replacement, self.out, self.base / "tools", **kwargs)

    def rejected(self, pattern, **kwargs):
        with self.assertRaisesRegex((ValueError, OSError), pattern):
            self.pack(**kwargs)
        self.assertFalse(self.out.exists())
        self.assertEqual(list(self.base.glob(".v4-update-*")), [])

    def test_only_selected_apk_changes_in_complete_output(self):
        previous = {p.name: p.read_bytes() for p in self.current.iterdir()}
        new = self.replacement.read_bytes()
        actual = self.pack(replacement_sha256=digest(new))
        self.assertFalse(actual["installationPerformed"])
        self.assertEqual(actual["change"], {"role": "m01", "from": 1, "to": 2})
        for role in update.verify.ROLES:
            name = role + ".apk"
            self.assertEqual((self.out / name).read_bytes(), new if role == "m01" else previous[name])
        self.assertEqual({p.name: p.read_bytes() for p in self.current.iterdir()}, previous)
        self.assertEqual((self.out / "apk-inventory.json").read_bytes(),
                         update.json_bytes(self.inspect(self.out, self.after, None)))
        lineage = json.loads((self.out / "update-lineage.json").read_bytes())
        self.assertEqual(lineage["baselineSetDeclaredCommit"], "a" * 40)
        self.assertEqual(lineage["replacementDeclaredSourceCommit"], "b" * 40)
        self.assertEqual(lineage["retainedApkSha256"],
                         {r: digest(previous[r + ".apk"]) for r in ("core", "m02", "m03")})
        checks = (self.out / "SHA256SUMS").read_text().splitlines()
        self.assertEqual(checks, [digest((self.out / (r + ".apk")).read_bytes()) + "  " + r + ".apk"
                                  for r in update.verify.ROLES])

    def test_other_role_approval_conflicts(self):
        self.after["components"]["m02"]["versionCode"] = 2
        self.rejected("More than one role")

    def test_approved_signer_cannot_change(self):
        self.after["components"]["m01"]["certificateSha256"] = "f" * 64
        self.rejected("Signing certificate changed")

    def test_replacement_cannot_have_wrong_signer(self):
        self.apk(self.replacement, "m01", dict(self.after["components"]["m01"], certificateSha256="f"*64))
        self.rejected("Unexpected APK identity")

    def test_replacement_cannot_have_wrong_package(self):
        self.apk(self.replacement, "m03", self.after["components"]["m01"])
        self.rejected("Unexpected APK identity")

    def test_same_version_rejected_before_copy(self):
        self.after["components"]["m01"]["versionCode"] = 1
        self.rejected("strictly newer version")

    def test_expected_replacement_hash_is_checked(self):
        self.rejected("Replacement SHA-256 does not match", replacement_sha256="0"*64)

    def test_qa_never_used_as_owner_baseline(self):
        self.before["purpose"] = "qa-local"
        self.rejected("QA pins")

    def test_changed_baseline_inventory_rejected(self):
        file = self.current / "apk-inventory.json"
        wrong = json.loads(file.read_bytes())
        wrong["apk"][0]["sha256"] = "0" * 64
        self.write(file, wrong)
        self.rejected("Baseline inventory")

    def test_baseline_replaced_between_inspection_and_copy_rejected(self):
        native = update.copy_checked
        def replace(src, dst):
            if src == self.current / "m02.apk":
                src.write_bytes(src.read_bytes() + b" ")
            return native(src, dst)
        with patch.object(update, "copy_checked", side_effect=replace):
            self.rejected("Baseline APK changed")

    def test_does_not_replace_existing_empty_directory(self):
        self.out.mkdir()
        with self.assertRaisesRegex(ValueError, "new and separate"):
            self.pack()
        self.assertEqual(list(self.out.iterdir()), [])

    def test_late_output_race_does_not_replace_existing_empty_directory(self):
        native = update.publish_new
        original = []
        def late_dir(staged, dest):
            dest.mkdir()
            original.append(dest.stat().st_ino)
            native(staged, dest)
        with patch.object(update, "publish_new", side_effect=late_dir), self.assertRaises(FileExistsError):
            self.pack()
        self.assertEqual(self.out.stat().st_ino, original[0])
        self.assertEqual(list(self.out.iterdir()), [])
        self.assertEqual(list(self.base.glob(".v4-update-*")), [])

    def test_replacement_symlink_is_rejected(self):
        source = self.base / "actual.apk"
        self.replacement.rename(source)
        self.replacement.symlink_to(source)
        self.rejected("Too many levels of symbolic links")


if __name__ == "__main__":
    unittest.main()
