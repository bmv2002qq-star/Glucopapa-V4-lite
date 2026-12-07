"""Targeted policy checks; exact APK inspection is exercised separately by verify-work-set."""
import copy
import importlib.util
import pathlib
import unittest

file=pathlib.Path(__file__).resolve().parents[2]/"tools/check-work-update.py"
spec=importlib.util.spec_from_file_location("preflight",file)
p=importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)


class UpdatePreflight(unittest.TestCase):
    def setUp(self):
        self.before={"purpose":"owner-approved-pins","apk":[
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


if __name__=="__main__":
    unittest.main(verbosity=2)
