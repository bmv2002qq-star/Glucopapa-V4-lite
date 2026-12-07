#!/usr/bin/env python3
"""Offline, read-only APK update comparison. Does not authorize or perform installation."""
import argparse
import hashlib
import importlib.util
import json
import pathlib
import sys

sys.dont_write_bytecode=True
SPEC=importlib.util.spec_from_file_location("verify_work_set",pathlib.Path(__file__).with_name("verify-work-set.py"))
verify=importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(verify)
DEVICE_SPEC=importlib.util.spec_from_file_location("verify_current_device",pathlib.Path(__file__).with_name("check-installed-work-set.py"))
installed_check=importlib.util.module_from_spec(DEVICE_SPEC)
DEVICE_SPEC.loader.exec_module(installed_check)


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


LINEAGE_V2 = "glucopapa-v4-lite-owner-update-v2"
LINEAGE_MAX_BYTES = 65536


def canonical_json(value):
    return (json.dumps(value, sort_keys=True, indent=2, allow_nan=False) + "\n").encode("utf-8")


def lineage_v2(current, candidate):
    """Derive the sidecar only from independently verified APK inventories."""
    changes = plan(current, candidate)
    if len(changes) != 1:
        raise ValueError("Strict lineage requires exactly one updated APK")
    role = changes[0]["role"]
    old = {row["role"]: row for row in current["apk"]}
    new = {row["role"]: row for row in candidate["apk"]}
    return {
        "schema": LINEAGE_V2,
        "scope": "offline-bytes-only",
        "baselineSetDeclaredCommit": current["declaredSourceCommit"],
        "baselineInventoryCanonicalSha256": hashlib.sha256(canonical_json(current)).hexdigest(),
        "replacementDeclaredSourceCommit": candidate["declaredSourceCommit"],
        "candidateInventoryCanonicalSha256": hashlib.sha256(canonical_json(candidate)).hexdigest(),
        "replacementApkSha256": new[role]["sha256"],
        "change": changes[0],
        "retainedApkSha256": {r: old[r]["sha256"] for r in verify.ROLES if r != role},
    }


def verify_lineage(path, current, candidate):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Expected a regular v2 update-lineage.json")
    with path.open("rb") as stream:
        raw = stream.read(LINEAGE_MAX_BYTES + 1)
    if len(raw) > LINEAGE_MAX_BYTES:
        raise ValueError("Update lineage exceeds inspection limit")
    observed = json.loads(raw.decode("utf-8"), object_pairs_hook=verify.no_duplicates)
    if not isinstance(observed, dict) or observed.get("schema") != LINEAGE_V2:
        raise ValueError("Strict lineage requires the v2 sidecar")
    # Comparing canonical encodings checks exact keys and types (e.g. True != 1).
    if canonical_json(observed) != canonical_json(lineage_v2(current, candidate)):
        raise ValueError("Update lineage does not match the verified pair and replacement APK")


def run(current,candidate,serial=None,adb="adb",*,verify_candidate=False):
    if verify_candidate and not serial:
        raise ValueError("Post-update verification requires an explicit device")
    changes=plan(current,candidate)
    result={"scope":"offline-apk-identity-only","deviceVerified":False,
            "installationPerformed":False,"changes":changes}
    if serial is not None:
        expected=candidate if verify_candidate else current
        entries={role["role"]:role for role in expected["apk"]}
        installed_check.verify_device(adb,serial,expected["declaredSourceCommit"],entries,emulator=False)
        result["scope"]="apk-identity-and-installed-candidate" if verify_candidate else "apk-identity-and-installed-baseline"
        result["deviceVerified"]=True
    return result


def main():
    p=argparse.ArgumentParser(description=__doc__)
    for option in ("current","current-pins","candidate","candidate-pins","build-tools"):
        p.add_argument("--"+option,type=pathlib.Path,required=True)
    p.add_argument("--device-serial",help="Additionally read installed APK bytes from this authorized physical Android 16")
    p.add_argument("--verify-installed-candidate",action="store_true",
                   help="After a manual update, compare installed APKs against the verified candidate instead")
    p.add_argument("--verify-lineage",action="store_true",
                   help="Require the v2 one-module sidecar to match both verified sets exactly")
    p.add_argument("--adb",default="adb")
    a=p.parse_args()
    if a.verify_installed_candidate and not a.device_serial:
        p.error("--verify-installed-candidate requires --device-serial")
    try:
        installed=read_set(a.current,a.current_pins,a.build_tools)
        candidate=read_set(a.candidate,a.candidate_pins,a.build_tools)
        if a.verify_lineage:
            verify_lineage(a.candidate/"update-lineage.json",installed,candidate)
        result=run(installed,candidate,a.device_serial,a.adb,verify_candidate=a.verify_installed_candidate)
        if a.verify_lineage:
            result["lineageVerified"]=True
        print(json.dumps(result,separators=(",",":")))
        return 0
    except (ValueError,OSError,verify.gate.subprocess.SubprocessError,verify.zipfile.BadZipFile) as e:
        print("REJECTED: "+str(e),file=sys.stderr)
        return 1


if __name__=="__main__":
    sys.exit(main())
