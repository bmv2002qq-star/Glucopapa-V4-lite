"""Targeted policy checks; exact APK inspection is exercised separately by verify-work-set."""
import copy
import importlib.util
import pathlib
import unittest
from unittest.mock import patch

file=pathlib.Path(__file__).resolve().parents[2]/"tools/check-work-update.py"
spec=importlib.util.spec_from_file_location("preflight",file)
p=importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)


class UpdatePreflight(unittest.TestCase):
    def setUp(self):
        self.before={"purpose":"owner-approved-pins","declaredSourceCommit":"a"*40,"apk":[
            {"role":role,"packageName":p.verify.gate.PACKAGE[role],"versionCode":1,
             "certificateSha256":str(i)*64,"sha256":hex(i+8)[2:]*64,"bytes":100}
            for i,role in enumerate(p.verify.ROLES,1)]}
        self.after=copy.deepcopy(self.before)

    def role(self,name="m01"):
        return next(item for item in self.after["apk"] if item["role"]==name)

    def test_changes_one_role(self):
        self.role().update(versionCode=2,sha256="e"*64)
        self.assertEqual(p.plan(self.before,self.after),[dict(role="m01",**{"from":1,"to":2})])

    def test_no_change_means_no_action(self):
        self.assertEqual(p.plan(self.before,self.after),[])

    def test_all_roles_must_be_present(self):
        self.after["apk"].pop()
        with self.assertRaisesRegex(ValueError,"distinct roles"):p.plan(self.before,self.after)

    def test_duplicate_role_rejected(self):
        self.after["apk"][-1]=self.after["apk"][0]
        with self.assertRaisesRegex(ValueError,"distinct roles"):p.plan(self.before,self.after)

    def test_package_swap(self):
        self.role()["packageName"]="org.glukopapa.v4.lite.m03"
        with self.assertRaisesRegex(ValueError,"Package changed"):p.plan(self.before,self.after)

    def test_signer_change_despite_higher_version(self):
        self.role().update(versionCode=2,certificateSha256="f"*64)
        with self.assertRaisesRegex(ValueError,"certificate changed"):p.plan(self.before,self.after)

    def test_same_version_other_bytes(self):
        self.role()["sha256"]="e"*64
        with self.assertRaisesRegex(ValueError,"same version"):p.plan(self.before,self.after)

    def test_rollback(self):
        self.before["apk"][0]["versionCode"]=2
        with self.assertRaisesRegex(ValueError,"rollback"):p.plan(self.before,self.after)

    def test_declared_forward_version_not_exact_bytes(self):
        self.role()["versionCode"]=2
        with self.assertRaisesRegex(ValueError,"bytes did not"):p.plan(self.before,self.after)

    def test_qa_cannot_authorize_update(self):
        self.after["purpose"]="qa-local"
        with self.assertRaisesRegex(ValueError,"QA inventory"):p.plan(self.before,self.after)

    def test_optional_phone_uses_verified_baseline_only(self):
        self.role().update(versionCode=2,sha256="e"*64)
        with patch.object(p.installed_check,"verify_device") as verify:
            report=p.run(self.before,self.after,"local-test-device","adb")
        args=verify.call_args.args
        self.assertEqual(args[2],"a"*40)
        self.assertEqual(args[3]["m01"]["versionCode"],1)
        self.assertEqual(verify.call_args.kwargs,{"emulator":False})
        self.assertTrue(report["deviceVerified"])
        self.assertFalse(report["installationPerformed"])
        self.assertNotIn("local-test-device",str(report))

    def test_reject_before_touching_device(self):
        self.role()["certificateSha256"]="f"*64
        with patch.object(p.installed_check,"verify_device") as verify:
            with self.assertRaisesRegex(ValueError,"certificate changed"):
                p.run(self.before,self.after,"local-test-device")
            verify.assert_not_called()

    def test_mismatched_installed_apk_has_no_plan(self):
        with patch.object(p.installed_check,"verify_device",side_effect=ValueError("Installed bytes differ: m01")):
            with self.assertRaisesRegex(ValueError,"Installed bytes differ"):
                p.run(self.before,self.after,"local-test-device")

    def test_offline_never_connects(self):
        with patch.object(p.installed_check,"verify_device") as verify:
            self.assertFalse(p.run(self.before,self.after)["deviceVerified"])
            verify.assert_not_called()

    def test_post_update_compares_all_exact_candidate_entries(self):
        self.after["declaredSourceCommit"]="b"*40
        self.role().update(versionCode=2,sha256="e"*64)
        with patch.object(p.installed_check,"verify_device") as check:
            report=p.run(self.before,self.after,"test-device",verify_candidate=True)
        args=check.call_args.args
        self.assertEqual(args[2],"b"*40)
        self.assertEqual(args[3],{entry["role"]:entry for entry in self.after["apk"]})
        self.assertEqual(check.call_args.kwargs,{"emulator":False})
        self.assertEqual(report["scope"],"apk-identity-and-installed-candidate")
        self.assertTrue(report["deviceVerified"])
        self.assertFalse(report["installationPerformed"])

    def test_post_update_requires_explicit_device(self):
        with patch.object(p.installed_check,"verify_device") as check:
            with self.assertRaisesRegex(ValueError,"requires an explicit device"):
                p.run(self.before,self.after,verify_candidate=True)
            check.assert_not_called()

    def test_post_update_does_not_report_success_on_partial_install(self):
        self.role().update(versionCode=2,sha256="e"*64)
        with patch.object(p.installed_check,"verify_device",side_effect=ValueError("Installed bytes differ: m01")):
            with self.assertRaisesRegex(ValueError,"Installed bytes differ"):
                p.run(self.before,self.after,"test-device",verify_candidate=True)


if __name__=="__main__":
    unittest.main(verbosity=2)
