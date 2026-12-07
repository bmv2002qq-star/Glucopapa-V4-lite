#!/usr/bin/env python3
"""Compare installed V4 APK bytes to the owner's already verified inventory. Never installs or reads app data."""
import argparse
import hashlib
import importlib.util
import json
import pathlib
import re
import subprocess
import sys
import tempfile

sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parent
source=importlib.util.spec_from_file_location("installed_xdrip",root/"check-installed-xdrip.py")
transport=importlib.util.module_from_spec(source);source.loader.exec_module(transport)
ROLES={"core":"org.glukopapa.v4.lite.core","m01":"org.glukopapa.v4.lite.m01",
       "m02":"org.glukopapa.v4.lite.m02","m03":"org.glukopapa.v4.lite.m03"}
SHA=re.compile("[0-9a-f]{64}")
COMMIT=re.compile("[0-9a-f]{40}")
MAX_APK_BYTES=32*1024*1024


def unique(items):
    result={}
    for key,value in items:
        if key in result:raise ValueError("Duplicate key in expected inventory")
        result[key]=value
    return result


def expected_inventory(path,emulator):
    return parse_inventory(path.read_text(encoding="utf-8"),emulator)


def parse_inventory(raw,emulator):
    inventory=json.loads(raw,object_pairs_hook=unique)
    if (not isinstance(inventory,dict) or set(inventory)!={"schema","scope","purpose","declaredSourceCommit","apk"}
        or inventory["schema"]!="glucopapa-v4-lite-apk-inventory-v1" or inventory["scope"]!="technical-identity-only"
        or inventory["purpose"]!=("qa-local" if emulator else "owner-approved-pins")
        or not isinstance(inventory["declaredSourceCommit"],str) or not COMMIT.fullmatch(inventory["declaredSourceCommit"])
        or not isinstance(inventory["apk"],list) or len(inventory["apk"])!=len(ROLES)):
        raise ValueError("A separately verified inventory for this device mode is required")
    entries={}
    pins=set()
    for row in inventory["apk"]:
        if (not isinstance(row,dict)
            or set(row)!={"role","packageName","file","versionCode","versionName","certificateSha256","sha256","bytes"}):
            raise ValueError("Unexpected recorded APK metadata")
        role=row["role"]
        if (not isinstance(role,str) or role not in ROLES or role in entries
            or row["packageName"]!=ROLES[role] or row["file"]!=role+".apk"
            or type(row["versionCode"]) is not int or not 1<=row["versionCode"]<=999_999_999
            or not isinstance(row["versionName"],str) or not 1<=len(row["versionName"])<=100
            or type(row["bytes"]) is not int or not 1<=row["bytes"]<=MAX_APK_BYTES
            or not isinstance(row["sha256"],str) or not SHA.fullmatch(row["sha256"])
            or not isinstance(row["certificateSha256"],str) or not SHA.fullmatch(row["certificateSha256"])
            or row["certificateSha256"] in pins):
            raise ValueError("Unexpected recorded APK identity")
        pins.add(row["certificateSha256"]);entries[role]=row
    return inventory["declaredSourceCommit"],entries


def compare_installed(device,entries):
    previous={}
    user=transport.current_user(device)

    def ensure_user():
        if transport.current_user(device)!=user:
            raise ValueError("Active Android user changed during APK verification")

    def find_base(pkg):
        return transport.parse_base(device("shell","pm","path","--user",user,pkg))

    with tempfile.TemporaryDirectory(prefix="gp4-installed-work-") as scratch:
        for role,pkg in ROLES.items():
            entry=entries[role]
            ensure_user()
            base=find_base(pkg)
            size=device("shell","stat","-c","%s",base)
            if size!=str(entry["bytes"]):raise ValueError("Installed size differs: "+role)
            apk=pathlib.Path(scratch)/(role+".apk")
            device("pull",base,str(apk),timeout=90)
            if not apk.is_file() or apk.is_symlink() or apk.stat().st_size!=entry["bytes"]:
                raise ValueError("Installed copy differs: "+role)
            with apk.open("rb") as f:
                if hashlib.file_digest(f,"sha256").hexdigest()!=entry["sha256"]:
                    raise ValueError("Installed bytes differ: "+role)
            previous[role]=base
        for role,pkg in ROLES.items():
            ensure_user()
            base=find_base(pkg)
            if previous[role]!=base or device("shell","stat","-c","%s",base)!=str(entries[role]["bytes"]):
                raise ValueError("Package changed during verification: "+role)
        ensure_user()


def verify_device(adb,serial,commit,entries,emulator=False):
    if not transport.SERIAL.fullmatch(serial) or serial.startswith("-"):
        raise ValueError("Explicit attached Android serial required")
    def device(*cmd,timeout=30):
        return transport.invocation(adb,"-s",serial,*cmd,timeout=timeout)
    if device("get-state")!="device" or device("shell","getprop","ro.build.version.sdk")!="36":
        raise ValueError("An authorized Android 16 device is required")
    emulated=(device("shell","getprop","ro.kernel.qemu")=="1" or
        device("shell","getprop","ro.boot.qemu")=="1" or serial.startswith("emulator-"))
    if emulated!=emulator:
        raise ValueError("Device type does not match inventory mode")
    compare_installed(device,entries)
    return {"scope":"INSTALLED_APK_BYTES_ONLY","declaredSourceCommit":commit,
        "androidApi":36,"deviceType":"emulator" if emulated else "physical","matchedRoles":list(ROLES)}


def run(a):
    commit,entries=expected_inventory(a.inventory,a.emulator)
    print(json.dumps(verify_device(a.adb,a.serial,commit,entries,a.emulator),sort_keys=True))


def main():
    p=argparse.ArgumentParser()
    p.add_argument("--adb",default="adb");p.add_argument("--serial",required=True)
    p.add_argument("--inventory",type=pathlib.Path,required=True)
    p.add_argument("--emulator",action="store_true",help="Explicit QA mode; requires a qa-local inventory")
    try:run(p.parse_args())
    except (ValueError,OSError,subprocess.SubprocessError) as e:
        print("REJECTED: "+(str(e) if isinstance(e,ValueError) else "Local Android tools or files unavailable"),file=sys.stderr)
        return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
