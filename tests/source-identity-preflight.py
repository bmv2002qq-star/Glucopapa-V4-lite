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
xml=' A: android:authorities(0x01010018)="com.eveningoutpost.dexdrip.contentprovider"'
signed="Signer #1 certificate SHA-256 digest: "+"a"*64
good=x.parse_identity(badging,xml,signed)
assert good==(124,"a"*64)
assert x.compare(good,good) is None
reject(lambda:x.parse_identity(badging.replace("124","0"),xml,signed))
reject(lambda:x.parse_identity(badging.replace("dexdrip","other"),xml,signed))
reject(lambda:x.parse_identity(badging,xml.replace("contentprovider","private"),signed))
reject(lambda:x.parse_identity(badging,xml,signed+"\n"+signed.replace("#1","#2")))
reject(lambda:x.compare(good,(124,"b"*64)))
reject(lambda:x.compare(good,(125,"a"*64)))
print("PASS installed xDrip identity preflight: constrained paths, single certificate, exact provider/version and independent pin")
