#!/usr/bin/env python3
"""Offline, read-only APK update comparison. Does not authorize or perform installation."""
import argparse
import importlib.util
import json
import pathlib
import sys

sys.dont_write_bytecode=True
SPEC=importlib.util.spec_from_file_location("verify_work_set",pathlib.Path(__file__).with_name("verify-work-set.py"))
verify=importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(verify)


def read_set(apks, pins, build_tools):
    expected=verify.config(pins)
    if expected["purpose"]!="owner-approved-pins":
        raise ValueError("A QA inventory cannot be used for an owner update")
    inventory=apks/"apk-inventory.json"
    if inventory.is_symlink() or not inventory.is_file() or inventory.stat().st_size>65536:
        raise ValueError("Expected a local verified inventory for the full set")
    declared=json.loads(inventory.read_text(encoding="utf-8"),object_pairs_hook=verify.no_duplicates)
    actual=verify.inspect(apks,expected,build_tools)
    if actual!=declared:
        raise ValueError("Inventory does not match the exact APKs")
    return actual


def plan(current, candidate):
    if any(v["purpose"]!="owner-approved-pins" for v in (current,candidate)):
        raise ValueError("A QA inventory cannot be used for an owner update")
    previous={entry["role"]:entry for entry in current["apk"]}
    following={entry["role"]:entry for entry in candidate["apk"]}
    if any(len(v["apk"])!=len(verify.ROLES) for v in (current,candidate)) or set(previous)!=set(verify.ROLES) or set(following)!=set(verify.ROLES):
        raise ValueError("All four distinct roles must be present")
    changes=[]
    for role in verify.ROLES:
        old,new=previous[role],following[role]
        if old["packageName"]!=verify.gate.PACKAGE[role] or old["packageName"]!=new["packageName"]:
            raise ValueError("Package changed: "+role)
        if old["certificateSha256"]!=new["certificateSha256"]:
            raise ValueError("Signing certificate changed: "+role)
        before,after=old["versionCode"],new["versionCode"]
        if after<before:
            raise ValueError("Version rollback rejected: "+role)
        if after==before and new!=old:
            raise ValueError("Different APK at the same version: "+role)
        if after>before:
            if new["sha256"]==old["sha256"]:
                raise ValueError("Version differs but APK bytes did not: "+role)
            changes.append({"role":role,"from":before,"to":after})
    return changes


def main():
    p=argparse.ArgumentParser(description=__doc__)
    for option in ("current","current-pins","candidate","candidate-pins","build-tools"):
        p.add_argument("--"+option,type=pathlib.Path,required=True)
    a=p.parse_args()
    try:
        installed=read_set(a.current,a.current_pins,a.build_tools)
        candidate=read_set(a.candidate,a.candidate_pins,a.build_tools)
        result=plan(installed,candidate)
        print(json.dumps({"scope":"offline-apk-identity-only","deviceVerified":False,
             "installationPerformed":False,"changes":result},separators=(",",":")))
        return 0
    except (ValueError,OSError,verify.gate.subprocess.SubprocessError,verify.zipfile.BadZipFile) as e:
        print("REJECTED: "+str(e),file=sys.stderr)
        return 1


if __name__=="__main__":
    sys.exit(main())
