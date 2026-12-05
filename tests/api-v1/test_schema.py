"""Synthetic draft contract tests. No Android or patient data."""
import json
import re
import unittest
from pathlib import Path
from datetime import datetime
from jsonschema import Draft202012Validator, FormatChecker

SCHEMA = json.loads((Path(__file__).resolve().parents[2] / "docs/api-v1.schema.json").read_text())
STAMP = dict(profileId="synthetic", schemaVersion=1, apiMajor=1, revision=5,
             inputRevision=3, restoreEpoch=0, settingsRevision=1, asOfUtc="2026-01-01T00:00:00Z")
COVER = dict(selectionComplete=True, realHistoryStatus="NOT_PROVEN",
             windowStartUtc="2026-01-01T00:00:00Z", windowEndUtc="2026-01-02T00:00:00Z", reasons=[])

UTC = re.compile(r"([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2})(?:\.([0-9]{1,9}))?Z")
CHECKER = FormatChecker()

def utc_key(value):
    match = UTC.fullmatch(value)
    if match is None:
        raise ValueError("Invalid canonical UTC")
    return (datetime.fromisoformat(match[1]), int((match[2] or "").ljust(9, "0")))

@CHECKER.checks("date-time", raises=(ValueError, TypeError))
def check_datetime(value):
    if not isinstance(value, str):
        return True  # JSON Schema type check handles nonstrings.
    utc_key(value)
    return True

def valid(name, value):
    validator = Draft202012Validator(dict(SCHEMA, **{"$ref": "#/$defs/" + name}), format_checker=CHECKER)
    if not validator.is_valid(value):
        return False
    if name == "Coverage":
        return utc_key(value["windowStartUtc"]) <= utc_key(value["windowEndUtc"])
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
        for val in ("yesterday", "2026-13-01T00:00:00Z", "2026-02-29T00:00:00Z", "2026-04-31T00:00:00Z", "2026-01-01T24:00:00Z", "2026-01-01T00:00:60Z", "2026-01-01T00:00:00+01:00", "2026-01-01T00:00:00.1234567890Z", "2026-01-01T00:00:00Z\n"):
            with self.subTest(value=val):
                self.assertFalse(valid("SnapshotStamp", dict(STAMP, asOfUtc=val)))
                self.assertFalse(valid("Coverage", dict(COVER, windowStartUtc=val)))
                self.assertFalse(valid("Coverage", dict(COVER, windowEndUtc=val)))
        for val in ("2028-02-29T00:00:00Z", "2026-01-01T00:00:00.123456789Z"):
            self.assertTrue(valid("SnapshotStamp", dict(STAMP, asOfUtc=val)))
    def test_nanosecond_window(self):
        self.assertFalse(valid("Coverage", dict(COVER, windowStartUtc="2026-01-01T00:00:00.000000002Z", windowEndUtc="2026-01-01T00:00:00.000000001Z")))
        self.assertTrue(valid("Coverage", dict(COVER, windowStartUtc="2026-01-01T00:00:00.000000001Z", windowEndUtc="2026-01-01T00:00:00.000000002Z")))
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
    def test_ports_exhaustive(self):
        read = {"registry/read","readSnapshot","readPage","readChanges"}
        correct = {"requestCorrection","lookupReceipt"}
        expected = {
            "M00":{"registry/read","import","restore","settings/write","registry/write"},
            "M01":read | correct | {"readModelResult"},
            "M02":read | correct | {"effectiveSettings","submitMealPlan","submitMealFact","readModelResult"},
            "M03":read | correct | {"submitInjectionFact"},
            "M04":read | {"effectiveSettings","publishModelResult"},
            "M05":read | {"effectiveSettings","publishModelResult"},
            "M06":read | {"effectiveSettings","publishModelResult","readModelResult"},
        }
        universe = set.union(*expected.values()) | {"unknown"}
        for module in list(expected) + ["UNKNOWN"]:
            for port in universe:
                with self.subTest(module=module, port=port):
                    self.assertEqual(valid("PortDeclaration",dict(moduleId=module,port=port)), port in expected.get(module,set()))
    def test_ports(self):
        for module, port in [("M01","readSnapshot"),("M02","submitMealFact"),("M03","submitInjectionFact"),("M04","publishModelResult"),("M05","effectiveSettings"),("M06","readModelResult"),("M00","restore")]:
            self.assertTrue(valid("PortDeclaration",dict(moduleId=module,port=port)))
        for module, port in [("M01","submitInjectionFact"),("M02","restore"),("M03","submitMealFact"),("M04","submitInjectionFact"),("M05","registry/write"),("M06","submitInjectionFact"),("UNKNOWN","readSnapshot"),("M01","unknown")]:
            self.assertFalse(valid("PortDeclaration",dict(moduleId=module,port=port)))

if __name__ == "__main__":
    unittest.main(verbosity=2)
