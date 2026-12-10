"""Host-side safety checks for the optional disposable-emulator update stage."""
import ast
import hashlib
from pathlib import Path
import re
import sys
import tempfile
import unittest


SOURCE=Path(sys.argv.pop(1)) if len(sys.argv)>1 else Path(__file__).with_name("personal-first-restore-probe.py")
tree=ast.parse(SOURCE.read_text(encoding="utf-8"))
only=ast.Module(body=[x for x in tree.body if isinstance(x,ast.FunctionDef) and x.name=="install_owner_update"],type_ignores=[])
scope={"hashlib":hashlib,"re":re}
exec(compile(only,str(SOURCE),"exec"),scope)
update=scope["install_owner_update"]
ROLES=("core","m01","m02","m03")


class OwnerUpdateProbe(unittest.TestCase):
    def run_fixture(self, problem=None):
        with tempfile.TemporaryDirectory() as folder:
            folder=Path(folder)
            current={x:1002 for x in ROLES}
            all_calls=[]
            if problem=="baseline":
                current["m01"]=1001
            before={"apk":[{"role":x,"versionCode":1002} for x in ROLES]}
            after={"apk":[]}
            for role in ROLES:
                data=role.encode()
                (folder/(role+".apk")).write_bytes(data)
                want=data if problem!="digest" or role!="m01" else b"tampered"
                after["apk"].append({"role":role,"versionCode":1003,"sha256":hashlib.sha256(want).hexdigest()})

            def adb(*args):
                all_calls.append(args)
                if args[:3]==("shell","dumpsys","package"):
                    return " versionCode="+str(current[args[3]])
                if args[:3]==("shell","am","force-stop"):
                    return ""
                if args[:2]==("install","-r"):
                    name=Path(args[2]).stem
                    if problem=="install" and name=="m01":
                        return "Failure"
                    current[name]=1003
                    return "Success"
                raise AssertionError(args)

            if problem:
                with self.assertRaises(AssertionError):
                    update(adb,folder,before,after,ROLES,{x:x for x in ROLES})
            else:
                update(adb,folder,before,after,ROLES,{x:x for x in ROLES})
                self.assertEqual(set(current.values()),{1003})
            return [x for x in all_calls if x[0]=="install"]

    def test_four_exact_role_updates(self):
        self.assertEqual(len(self.run_fixture()),4)

    def test_before_version_mismatch_never_installs(self):
        self.assertEqual(self.run_fixture("baseline"),[])

    def test_candidate_tamper_never_installs(self):
        self.assertEqual(self.run_fixture("digest"),[])

    def test_failed_install_does_not_continue(self):
        self.assertEqual(len(self.run_fixture("install")),2)


if __name__=="__main__":
    unittest.main()
