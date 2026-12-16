"""Offline units: no real APK, catalogue data, SDK, signing or keys."""
from hashlib import sha256
from pathlib import Path
from tempfile import TemporaryDirectory
import runpy
import unittest
import warnings
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[2]
GATE = runpy.run_path(str(ROOT / "tools/verify-signed-core-upgrade.py"))
check = GATE["reference_material"]
member = GATE["REFERENCE_MEMBER"]


class ReferenceGate(unittest.TestCase):
    raw = b"synthetic bytes for payload identity only"
    pin = sha256(raw).hexdigest()

    def sample(self, entries):
        d = TemporaryDirectory()
        self.addCleanup(d.cleanup)
        p = Path(d.name) / "fixture.apk"
        with ZipFile(p, "w", ZIP_DEFLATED) as z, warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            z.writestr("assets/other.txt", b"ordinary")
            for name, data in entries:
                z.writestr(name, data)
        return p

    def test_absent_without_approval(self):
        check(self.sample([]))

    def test_approved_asset_missing(self):
        with self.assertRaises(ValueError):
            check(self.sample([]), self.pin)

    def test_exact_asset(self):
        check(self.sample([(member, self.raw)]), self.pin)

    def test_asset_without_approval(self):
        with self.assertRaises(ValueError):
            check(self.sample([(member, self.raw)]))

    def test_modified_asset(self):
        with self.assertRaises(ValueError):
            check(self.sample([(member, self.raw + b"!")]), self.pin)

    def test_duplicate_and_alias_entries(self):
        for other in (member, "./"+member, member.upper(), member.replace("/", "\\")):
            with self.subTest(other=other), self.assertRaises(ValueError):
                check(self.sample([(member, self.raw), (other, self.raw)]), self.pin)

    def test_alias_alone_without_approval(self):
        with self.assertRaises(ValueError):
            check(self.sample([("./"+member, self.raw)]))

    def test_invalid_approval(self):
        with self.assertRaises(ValueError):
            check(self.sample([(member, self.raw)]), "0"*64)

    def test_zero_or_oversize(self):
        for data in (b"", b"x"*(GATE["REFERENCE_LIMIT"]+1)):
            with self.subTest(size=len(data)), self.assertRaises(ValueError):
                check(self.sample([(member, data)]), sha256(data).hexdigest())


if __name__ == "__main__":
    unittest.main()
