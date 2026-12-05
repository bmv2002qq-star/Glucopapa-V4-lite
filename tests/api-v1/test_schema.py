"""Synthetic draft contract tests. No Android or patient data."""
import json
import unittest
from pathlib import Path
from datetime import datetime
from jsonschema import Draft202012Validator, FormatChecker

SCHEMA = json.loads((Path(__file__).resolve().parents[2] / "docs/api-v1.schema.json").read_text())
STAMP = dict(profileId="synthetic", schemaVersion=1, apiMajor=1, revision=5,
             inputRevision=3, restoreEpoch=0, settingsRevision=1, asOfUtc="2026-01-01T00:00:00Z")
COVER = dict(selectionComplete=True, realHistoryStatus="NOT_PROVEN",
             windowStartUtc="2026-01-01T00:00:00Z", windowEndUtc="2026-01-02T00:00:00Z", reasons=[])

def valid(name, value):
    validator = Draft202012Validator(dict(SCHEMA, **{"$ref": "#/$defs/" + name}), format_checker=FormatChecker())
    if not validator.is_valid(value):
        return False
    if name == "Coverage":
        return datetime.fromisoformat(value["windowStartUtc"]) <= datetime.fromisoformat(value["windowEndUtc"])
    return True

class ContractTests(unittest.TestCase):
    def test_schema(self):
        Draft202012Validator.check_schema(SCHEMA)
    def test_stamp(self):
        self.assertTrue(valid("SnapshotStamp", STAMP))
        self.assertTrue(valid("SnapshotStamp", dict(STAMP, futureOptional="ok")))
    def test_stamp_required(self):
        for key in STAMP:
            with self.subTest(key=key):
                self.assertFalse(valid("SnapshotStamp", {k:v for k,v in STAMP.items() if k != key}))
    def test_revision(self):
        for key in ("revision", "inputRevision", "restoreEpoch", "settingsRevision"):
            for val in (-1, 1.5, True, None, "1"):
                with self.subTest(key=key, val=val):
                    self.assertFalse(valid("SnapshotStamp", dict(STAMP, **{key:val})))
    def test_major(self):
        self.assertFalse(valid("SnapshotStamp", dict(STAMP, apiMajor=2)))
    def test_utc(self):
        for val in ("yesterday", "2026-13-01T00:00:00Z", "2026-01-01T00:00:00+01:00"):
            self.assertFalse(valid("SnapshotStamp", dict(STAMP, asOfUtc=val)))
    def test_coverage_unknown(self):
        self.assertTrue(valid("Coverage", COVER))
        self.assertTrue(valid("Coverage", dict(COVER, realHistoryStatus="UNKNOWN")))
        self.assertFalse(valid("Coverage", dict(COVER, realHistoryStatus="COMPLETE")))
    def test_coverage_proof(self):
        self.assertFalse(valid("Coverage", dict(COVER, realHistoryStatus="PROVEN")))
        self.assertFalse(valid("Coverage", dict(COVER, realHistoryStatus="PROVEN", evidenceRef="")))
        self.assertTrue(valid("Coverage", dict(COVER, realHistoryStatus="PROVEN", evidenceRef="synthetic-proof")))
    def test_coverage_window(self):
        self.assertFalse(valid("Coverage", dict(COVER, windowStartUtc="2026-01-03T00:00:00Z")))
    def test_ports(self):
        for module, port in [("M01","readSnapshot"),("M02","submitMealFact"),("M03","submitInjectionFact"),("M04","publishModelResult"),("M05","effectiveSettings"),("M06","readModelResult"),("M00","restore")]:
            self.assertTrue(valid("PortDeclaration",dict(moduleId=module,port=port)))
        for module, port in [("M01","submitInjectionFact"),("M02","restore"),("M03","submitMealFact"),("M04","submitInjectionFact"),("M05","registry/write"),("M06","submitInjectionFact"),("UNKNOWN","readSnapshot"),("M01","unknown")]:
            self.assertFalse(valid("PortDeclaration",dict(moduleId=module,port=port)))

if __name__ == "__main__":
    unittest.main(verbosity=2)
