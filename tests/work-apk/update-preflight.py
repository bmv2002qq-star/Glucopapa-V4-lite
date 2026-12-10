"""Targeted policy checks; exact APK inspection is exercised separately by verify-work-set."""
import copy
import importlib.util
import pathlib
import tempfile
import json
import unittest
from unittest.mock import patch

file=pathlib.Path(__file__).resolve().parents[2]/"tools/check-work-update.py"
spec=importlib.util.spec_from_file_location("preflight",file)
p=importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)


class UpdatePreflight(unittest.TestCase):
    def setUp(self):
        self.before={"purpose":"owner-approved-pins","scope":p.ORDINARY_SCOPE,"declaredSourceCommit":"a"*40,"apk":[
            {"role":role,"packageName":p.verify.gate.PACKAGE[role],"versionCode":1,
             "certificateSha256":str(i)*64,"sha256":hex(i+8)[2:]*64,"bytes":100}
            for i,role in enumerate(p.verify.ROLES,1)]}
        self.after=copy.deepcopy(self.before)

    def role(self,name="m01"):
        return next(item for item in self.after["apk"] if item["role"]==name)

    def personal_pair(self):
        for inv in (self.before,self.after):
            inv["scope"]=p.PERSONAL_SCOPE
            for role in inv["apk"]:role["versionCode"]=2

    def test_personal_same_mode_is_not_upgrade_authorization(self):
        self.personal_pair()
        self.after["declaredSourceCommit"]="b"*40
        self.role().update(versionCode=3,sha256="e"*64)
        result=p.compare_personal(self.before,self.after)
        self.assertEqual(result["scope"],"offline-personal-identity-comparison")
        self.assertEqual(result["changes"],[{"role":"m01","from":2,"to":3}])
        for name in ("deviceVerified","upgradeAuthorized","installationPerformed","migrationPerformed","recoveryPerformed"):
            self.assertIs(result[name],False)
        self.assertEqual(p.compare_personal(self.before,self.before)["changes"],[])

    def test_personal_mixing_and_lineage_regressions_rejected(self):
        self.personal_pair()
        stable=copy.deepcopy(self.after)
        for update in ({"scope":p.ORDINARY_SCOPE},{"scope":p.PROTECTED_SCOPE},{"purpose":"qa-local"}):
            mixed=dict(stable,**update)
            for pair in ((mixed,stable),(stable,mixed)):
                with self.assertRaisesRegex(ValueError,"Two exact owner personal"):p.compare_personal(*pair)
        for updates,error in (
            ({"versionCode":1},"rollback"),({"sha256":"e"*64},"same version"),
            ({"versionCode":3},"bytes did not"),({"certificateSha256":"f"*64,"versionCode":3},"certificate changed"),
        ):
            self.after=copy.deepcopy(stable)
            self.role().update(updates)
            with self.assertRaisesRegex(ValueError,error):p.compare_personal(self.before,self.after)

    def test_personal_inspects_exact_bytes_in_explicit_mode(self):
        self.personal_pair()
        with tempfile.TemporaryDirectory() as tmp:
            directory=pathlib.Path(tmp)
            inventory=directory/"apk-inventory.json"
            inventory.write_text(json.dumps(self.before))
            with patch.object(p.verify,"config",return_value={"purpose":"owner-approved-pins"}), patch.object(
                p.verify,"inspect",return_value=self.before) as inspect:
                self.assertEqual(p.read_set(directory,pathlib.Path("pin"),pathlib.Path("sdk"),personal_recovery=True),self.before)
                inspect.assert_called_once_with(directory,{"purpose":"owner-approved-pins"},pathlib.Path("sdk"),personal_recovery=True)
                inventory.write_text(json.dumps(dict(self.before,declaredSourceCommit="0"*40)))
                with self.assertRaisesRegex(ValueError,"exact APKs"):
                    p.read_set(directory,pathlib.Path("pin"),pathlib.Path("sdk"),personal_recovery=True)
                inventory.write_text(json.dumps(dict(self.before,scope=p.ORDINARY_SCOPE)))
                inspect.reset_mock()
                with self.assertRaisesRegex(ValueError,"personal recovery inventory"):
                    p.read_set(directory,pathlib.Path("pin"),pathlib.Path("sdk"),personal_recovery=True)
                inspect.assert_not_called()

    def test_personal_cli_never_touches_device(self):
        command=["check-work-update","--current","current","--current-pins","c-pins",
                 "--candidate","candidate","--candidate-pins","n-pins","--build-tools","tools",
                 "--compare-personal-recovery"]
        for flags in (["--device-serial","unused"],["--verify-installed-candidate"],["--verify-lineage"],
                      ["--candidate-purpose","ordinary-update"]):
            with patch.object(p.sys,"argv",command+flags),patch.object(p,"read_set") as read, patch.object(
                p.installed_check,"verify_device") as device, patch.object(p.sys,"stderr"):
                with self.assertRaises(SystemExit) as result:p.main()
                self.assertEqual(result.exception.code,2)
                read.assert_not_called()
                device.assert_not_called()
        self.personal_pair()
        with patch.object(p.sys,"argv",command),patch.object(p,"read_set",side_effect=[self.before,self.after]) as read, patch.object(
            p.installed_check,"verify_device") as device, patch("builtins.print") as printed:
            self.assertEqual(p.main(),0)
            self.assertEqual([call.kwargs for call in read.call_args_list],[{"personal_recovery":True},{"personal_recovery":True}])
            self.assertIs(json.loads(printed.call_args.args[0])["upgradeAuthorized"],False)
            device.assert_not_called()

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

    def test_personal_recovery_does_not_authorize_ordinary_update(self):
        for inventory in (self.before,self.after):
            previous=inventory["scope"]
            inventory["scope"]="personal-recovery-package-identity"
            with patch.object(p.installed_check,"verify_device") as verify:
                with self.assertRaisesRegex(ValueError,"Only ordinary APK sets"):
                    p.run(self.before,self.after,"unused-fixture-device")
                verify.assert_not_called()
            inventory["scope"]=previous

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

    def test_explicit_ordinary_audit_never_claims_restore_from_export(self):
        self.role().update(versionCode=2,sha256="e"*64)
        with patch.object(p.installed_check,"verify_device") as device:
            report=p.audit(self.before,self.after,"ordinary-update")
        device.assert_not_called()
        self.assertEqual(report["updateComparison"]["status"],"VERIFIED_OFFLINE")
        self.assertEqual(report["updateComparison"]["exactLineage"],"NOT_REQUESTED")
        hashes=report["verifiedApkInventories"]
        self.assertNotEqual(hashes["baselineCanonicalSha256"],hashes["candidateCanonicalSha256"])
        self.assertEqual(hashes["candidateCanonicalSha256"],p.hashlib.sha256(p.canonical_json(self.after)).hexdigest())
        self.assertEqual(report["nativeUpdate"]["status"],"NOT_RUN")
        self.assertEqual(report["nativeRecovery"]["status"],"NOT_RUN")
        self.assertEqual(report["nativeRecovery"]["packageRoute"],"NO_ORDINARY_RESTORE_ROUTE")
        self.assertFalse(report["installationPerformed"])
        self.assertFalse(report["recoveryPerformed"])

    def test_protected_apks_never_enter_owner_update_plan(self):
        self.after["scope"]=p.PROTECTED_SCOPE
        with self.assertRaisesRegex(ValueError,"expected candidate purpose"):
            p.audit(self.before,self.after,"ordinary-update")
        with self.assertRaisesRegex(ValueError,"Only ordinary APK sets"):
            p.plan(self.before,self.after)
        report=p.audit(self.before,self.after,"protected-recovery-emulator")
        self.assertEqual(report["updateComparison"]["status"],"NOT_APPLICABLE")
        self.assertEqual(report["nativeRecovery"]["packageRoute"],"PROTECTED_EMULATOR_ONLY")
        self.assertEqual(report["nativeRecovery"]["status"],"NOT_RUN")
        with self.assertRaisesRegex(ValueError,"not applicable"):
            p.audit(self.before,self.after,"protected-recovery-emulator",lineage_path=pathlib.Path("unused"))

    def test_old_qa_inventory_cannot_satisfy_either_current_preflight(self):
        self.before["purpose"]="qa-local"
        for purpose in ("ordinary-update","protected-recovery-emulator"):
            with self.subTest(purpose=purpose),self.assertRaisesRegex(ValueError,"QA inventory"):
                p.audit(self.before,self.after,purpose)

    def test_ordinary_audit_preserves_exact_sidecar_gate(self):
        self.role().update(versionCode=2,sha256="e"*64)
        with patch.object(p,"verify_lineage",side_effect=ValueError("lineage mismatch")):
            with self.assertRaisesRegex(ValueError,"lineage mismatch"):
                p.audit(self.before,self.after,"ordinary-update",lineage_path=pathlib.Path("unused"))
        with patch.object(p,"verify_lineage") as lineage:
            report=p.audit(self.before,self.after,"ordinary-update",lineage_path=pathlib.Path("specified"))
        lineage.assert_called_once_with(pathlib.Path("specified"),self.before,self.after)
        self.assertEqual(report["updateComparison"]["exactLineage"],"VERIFIED_OFFLINE")
        self.assertEqual(report["nativeRecovery"]["status"],"NOT_RUN")

    def test_protected_reads_use_exact_structural_verifier(self):
        self.after["scope"]=p.PROTECTED_SCOPE
        with tempfile.TemporaryDirectory() as tmp:
            root=pathlib.Path(tmp)
            pins,tools=root/"pins.json",root/"tools"
            inventory=root/"apk-inventory.json"
            inventory.write_text(json.dumps(self.after),encoding="utf-8")
            with patch.object(p.verify,"config",return_value={"purpose":"owner-approved-pins"}) as config, \
                 patch.object(p.verify,"inspect",return_value=self.after) as inspect:
                self.assertEqual(p.read_set(root,pins,tools,protected_recovery=True),self.after)
                config.assert_called_once_with(pins)
                inspect.assert_called_once_with(root,{"purpose":"owner-approved-pins"},tools,protected_recovery_test=True)
                inventory.write_text(json.dumps(self.before),encoding="utf-8")
                with self.assertRaisesRegex(ValueError,"Inventory does not match"):
                    p.read_set(root,pins,tools,protected_recovery=True)
            with patch.object(p.verify,"config",return_value={"purpose":"qa-local"}), \
                 patch.object(p.verify,"inspect") as inspect:
                with self.assertRaisesRegex(ValueError,"QA inventory"):
                    p.read_set(root,pins,tools,protected_recovery=True)
                inspect.assert_not_called()


if __name__=="__main__":
    unittest.main(verbosity=2)
