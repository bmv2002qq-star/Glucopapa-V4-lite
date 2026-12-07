#!/usr/bin/env python3
"""Record and recheck exact V4 Lite APK identities. Not signing or release authorization."""
import argparse
import hashlib
import importlib.util
import json
import pathlib
import re
import sys
import zipfile

ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("work_apk_gate",ROOT/"tests/work-apk/check.py")
gate=importlib.util.module_from_spec(spec);spec.loader.exec_module(gate)
ROLES=tuple(gate.PACKAGE)
HEX40=re.compile("[0-9a-f]{40}")
QA_UI=tuple(x.encode() for x in (
    "Подготовить восстановление","Сохранить версию до восстановления","Проверить файл модуля","Запросить установку Android"))


def no_duplicates(items):
    out={}
    for key,value in items:
        if key in out:raise ValueError("Duplicate JSON key")
        out[key]=value
    return out


def config(path):
    data=json.loads(path.read_text(),object_pairs_hook=no_duplicates)
    if not isinstance(data,dict) or set(data)!={"purpose","declaredSourceCommit","components"}:
        raise ValueError("Invalid expected set schema")
    if data["purpose"] not in ("qa-local","owner-approved-pins"):
        raise ValueError("Expected explicit certificate purpose")
    if not isinstance(data["declaredSourceCommit"],str) or not HEX40.fullmatch(data["declaredSourceCommit"]):
        raise ValueError("Full declared commit required")
    requested=data["components"]
    if not isinstance(requested,dict) or set(requested)!=set(ROLES):
        raise ValueError("Exactly CORE, M01, M02 and M03 required")
    pins=[]
    for role,item in requested.items():
        if (not isinstance(item,dict) or set(item)!={"versionCode","certificateSha256"}
                or type(item["versionCode"]) is not int or not 1<=item["versionCode"]<=999_999_999
                or not isinstance(item["certificateSha256"],str) or not gate.SHA.fullmatch(item["certificateSha256"])):
            raise ValueError("Invalid version or exact expected certificate for "+role)
        pins.append(item["certificateSha256"])
    if len(set(pins))!=len(pins):
        raise ValueError("Component signing certificates must be distinct")
    return data


def inspect(path,expected,tools):
    inventory=[]
    files=set(x.name for x in path.iterdir() if x.suffix.lower()==".apk")
    if files!={r+".apk" for r in ROLES}:
        raise ValueError("Unexpected APK set")
    observed={}
    for role in ROLES:
        apk=path/(role+".apk")
        if apk.is_symlink() or not apk.is_file():raise ValueError("Invalid APK path")
        observed[role]=gate.check(apk,role,expected["components"][role]["certificateSha256"],tools)
    for role in ROLES:
        apk=path/(role+".apk")
        item=expected["components"][role]
        sha=observed[role]
        m=gate.cmd(tools/"aapt2","dump","badging",apk)
        fields=re.findall(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",m,re.M)
        if len(fields)!=1 or fields[0][:2]!=(gate.PACKAGE[role],str(item["versionCode"])):
            raise ValueError("Unexpected installed identity/version: "+role)
        xml=gate.cmd(tools/"aapt2","dump","xmltree","--file","AndroidManifest.xml",apk)
        if any(marker in xml for marker in ("org.glukopapa.v4.lite.internalLedgerV2","org.glukopapa.v4.lite.internalAttemptV2","org.glukopapa.v4.lite.internalBoundV1","org.glukopapa.v4.lite.core.attempts")):
            raise ValueError("Isolated ledger or attempt path cannot enter an ordinary APK set")
        if "android.permission.REQUEST_INSTALL_PACKAGES" in xml:
            raise ValueError("Installer probe permission present")
        peers=tuple(r for r in ROLES if r!="core") if role=="core" else ("core",)
        pinned={expected["components"][r]["certificateSha256"].encode() for r in peers}
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                if not re.fullmatch(r"classes[0-9]*\.dex",name):continue
                content=z.read(name)
                if role=="core" and any(s in content for s in QA_UI):
                    raise ValueError("Validation-only route present")
                pinned={p for p in pinned if p not in content}
        if pinned:raise ValueError("Expected peer certificate not present in "+role)
        # The exact bytes are verified a second time after metadata inspection.
        with apk.open("rb") as f:
            if hashlib.file_digest(f,"sha256").hexdigest()!=sha:raise ValueError("APK changed during verification")
        inventory.append({"role":role,"packageName":fields[0][0],"file":apk.name,
            "versionCode":item["versionCode"],"versionName":fields[0][2],
            "certificateSha256":item["certificateSha256"],"sha256":sha,"bytes":apk.stat().st_size})
    return {"schema":"glucopapa-v4-lite-apk-inventory-v1","scope":"technical-identity-only",
        "purpose":expected["purpose"],"declaredSourceCommit":expected["declaredSourceCommit"],"apk":inventory}


def main():
    p=argparse.ArgumentParser()
    p.add_argument("mode",choices=("record","verify"))
    p.add_argument("--expected",type=pathlib.Path,required=True)
    p.add_argument("--apks",type=pathlib.Path,required=True)
    p.add_argument("--build-tools",type=pathlib.Path,required=True)
    p.add_argument("--inventory",type=pathlib.Path,required=True)
    a=p.parse_args()
    try:
        observed=inspect(a.apks,config(a.expected),a.build_tools)
        if a.mode=="record":
            with a.inventory.open("x",encoding="utf-8") as f:
                f.write(json.dumps(observed,sort_keys=True,indent=2)+"\n")
        elif json.loads(a.inventory.read_text(),object_pairs_hook=no_duplicates)!=observed:
            raise ValueError("Inventory does not match exact APK bytes")
        print("PASS "+observed["purpose"]+": exact identities and hashes of four technical APKs")
    except (ValueError,OSError,gate.subprocess.SubprocessError,zipfile.BadZipFile) as e:
        print("REJECTED: "+str(e),file=sys.stderr);return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
