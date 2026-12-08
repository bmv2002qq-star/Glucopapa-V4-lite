"""Dry tests of exact parsing and pins. No phone, keys, xDrip or glucose records are accessed."""
import importlib.util
import pathlib
import sys
sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("check_installed",root/"tools/check-installed-xdrip.py")
x=importlib.util.module_from_spec(spec);spec.loader.exec_module(x)


def reject(f):
    try:f()
    except ValueError:return
    raise AssertionError("Unexpected acceptance")


path="/data/app/~~abc/com.eveningoutpost.dexdrip-r4=/base.apk"
assert x.parse_base("package:"+path+"\n")==path
for bad in ("",path,"package:"+path+"\npackage:/data/app/x/split.apk","package:/data/app/../base.apk","package:/sdcard/base.apk"):
    reject(lambda:x.parse_base(bad))
badging="package: name='com.eveningoutpost.dexdrip' versionCode='124' versionName='1'"
xml = """  E: manifest (line=1)
      E: application (line=2)
        A: android:enabled(0x0101000e)=false
          E: provider (line=3)
            A: android:authorities(0x01010018)="com.eveningoutpost.dexdrip.contentprovider" (Raw: "com.eveningoutpost.dexdrip.contentprovider")
            A: android:exported(0x01010010)=true
            A: android:readPermission(0x01010007)="qa.permission.READ"
"""
full=xml.replace("android:","http://schemas.android.com/apk/res/android:")
assert x.manifest_advisory(full)=={
    "providerExportedDeclared":True,"providerEnabledDeclared":None,
    "applicationEnabledDeclared":False,"declaredReadPermission":"qa.permission.READ",
}
reject(lambda:x.manifest_advisory(xml.replace("E: provider","E: service")))
assert x.manifest_advisory(full.replace('"qa.permission.READ"',"@0x7f010011"))["declaredReadPermission"]=="UNRESOLVED"
print("PASS 4 binary manifest namespace and provider checks")
assert x.declared_access(x.manifest_advisory(xml))=="BLOCKED_BY_MANIFEST"
label=dict(x.manifest_advisory(xml),applicationEnabledDeclared=None)
assert x.declared_access(label)=="CHECK_ANDROID_PERMISSION"
assert x.declared_access(dict(label,declaredReadPermission="UNRESOLVED"))=="UNKNOWN_MANIFEST"
assert x.declared_access(dict(label,declaredReadPermission=None,providerExportedDeclared=None))=="UNKNOWN_MANIFEST"
assert x.declared_access(dict(label,declaredReadPermission=None))=="NO_EXPLICIT_BLOCKER"
assert x.declared_access(dict(label,providerEnabledDeclared=False))=="BLOCKED_BY_MANIFEST"
print("PASS six manifest-only compatibility assessments")
signed="Signer #1 certificate SHA-256 digest: "+"a"*64
good=x.parse_identity(badging,xml,signed)
assert x.parse_identity(badging,full,signed)==good
numbered_permission="\n  E: uses-permission\n    A: android:name(0x01010003)=\"android.permission.FLASHLIGHT\"\n  E: uses-permission-sdk-23\n    A: android:name(0x01010003)=\"android.permission.CAMERA\""
assert x.parse_identity(badging,xml.replace("  E: application",numbered_permission+"\n  E: application",1),signed)==good
assert good==(124,"a"*64,"1")
assert x.compare(good,good) is None
reject(lambda:x.parse_identity(badging.replace("124","0"),xml,signed))
reject(lambda:x.parse_identity(badging.replace("dexdrip","other"),xml,signed))
reject(lambda:x.parse_identity(badging,xml.replace("contentprovider","private"),signed))
reject(lambda:x.parse_identity(badging,xml,signed+"\n"+signed.replace("#1","#2")))
reject(lambda:x.compare(good,(124,"b"*64,"1")))
reject(lambda:x.compare(good,(125,"a"*64,"1")))
reject(lambda:x.compare(good,(124,"a"*64,"2")))
reject(lambda:x.parse_identity(badging.replace("versionName", "other"),xml,signed))
print("PASS installed xDrip identity preflight: constrained paths, single certificate, exact provider/version and independent pin")

# Exercise the complete read-only flow with an independent fake device.
import contextlib
import io
import tempfile
from types import SimpleNamespace
from unittest.mock import patch

with tempfile.TemporaryDirectory() as tmp:
    trusted=pathlib.Path(tmp)/"owner-trusted.apk"
    trusted.write_bytes(b"test")
    args=SimpleNamespace(serial="test-serial",adb="fake-adb",build_tools=pathlib.Path(tmp),trusted_apk=trusted)

    def scenario(users, sizes=("4","4"), paths=(path,path), copied=b"test", ok=False, early=False):
        user_values,size_values,path_values=map(iter,(users,sizes,paths))
        commands=[]
        def stub(adb, select, serial, *cmd, timeout=30):
            assert (adb,select,serial)==("fake-adb","-s","test-serial")
            commands.append(cmd)
            if cmd==("get-state",):return "device"
            if cmd[:2]==("shell","getprop"):return "36" if cmd[2]=="ro.build.version.sdk" else ""
            if cmd==("shell","am","get-current-user"):return next(user_values)
            if cmd==("shell","pm","path","--user","10",x.PACKAGE):return "package:"+next(path_values)
            if cmd[:4]==("shell","stat","-c","%s"):return next(size_values)
            if cmd[:2]==("pull",path):
                pathlib.Path(cmd[2]).write_bytes(copied)
                return ""
            raise AssertionError(cmd)
        out=io.StringIO()
        with patch.object(x,"invocation",stub), patch.object(x,"read_apk_with_manifest",return_value=(good,label)), contextlib.redirect_stdout(out):
            if ok:
                x.run(args)
                assert "INSTALLED_APK_IDENTITY_ONLY" in out.getvalue() and "test-serial" not in out.getvalue()
                assert '"user"' not in out.getvalue()
                report=x.json.loads(out.getvalue())
                assert report["exactApkBytesMatched"] is True
                assert report["runtimeReadChecked"] is False
                assert report["manifestAccess"]=="CHECK_ANDROID_PERMISSION"
            else:
                reject(lambda:x.run(args))
                assert not out.getvalue()
        if early:assert not any(c[0]=="pull" for c in commands)
        return commands

    scenario(("10","10","10","10"),ok=True)
    scenario(("10","0"),early=True)
    scenario(("10","10","0"))
    scenario(("10","10","10","0"))
    scenario(("10","10"),sizes=(str(x.MAX_APK_BYTES+1),),early=True)
    scenario(("10","10"),copied=b"different")
    scenario(("10","10","10"),sizes=("4","5"))
    scenario(("10","10","10"),paths=(path,path.replace("r4=","r5=")))
    # Same version, signer, path and byte count are not enough.
    scenario(("10","10","10","10"),copied=b"tast")
    with patch.object(x,"read_apk_with_manifest",side_effect=lambda *args: (trusted.write_bytes(b"tast"),(good,label))[1]):
        reject(lambda:x.checked_apk(trusted,pathlib.Path(tmp),"36"))
print("PASS 10 physical preflight simulations: exact bytes, stable source, active user, and no identifiers")
