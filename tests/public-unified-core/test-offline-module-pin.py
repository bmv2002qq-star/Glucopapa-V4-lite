"""Focused synthetic method-scoping checks. No APK, signing keys, or Android needed."""
import pathlib
import runpy
import unittest

ROOT=pathlib.Path(__file__).resolve().parents[2]
MATCH=runpy.run_path(str(ROOT/"tools/verify-signed-core-upgrade.py"))["module_pin_in_key_method"]
PIN="a"*64
WRONG="b"*64
HEADER="000000: |[000040] org.glukopapa.v4.lite.working.PlanSummaryStore.key:(Landroid/content/Context;)Ljava/security/PublicKey;\n"
OTHER="000002: |[000060] org.glukopapa.v4.lite.working.Decoy.key:()V\n"

def literal(pin):
    return '000004: |0000: const-string v1, "'+pin+'" // string@0000\n'

class ModulePinMethod(unittest.TestCase):
    def test_exact_method_pin(self):
        self.assertTrue(MATCH(HEADER+literal(PIN),PIN))

    def test_wrong_literal_not_rescued_by_other_method(self):
        self.assertFalse(MATCH(HEADER+literal(WRONG)+OTHER+literal(PIN),PIN))

    def test_missing_method(self):
        self.assertFalse(MATCH(OTHER+literal(PIN),PIN))

    def test_duplicate_method_refused(self):
        self.assertFalse(MATCH(HEADER+literal(PIN)+HEADER+literal(PIN),PIN))

if __name__=="__main__":
    unittest.main()
