#!/usr/bin/env python3
"""Offline compatibility check of one disposable four-APK attempt-protocol test set."""
import argparse
import importlib.util
import json
import pathlib
import re
import sys
import zipfile

sys.dont_write_bytecode=True
spec=importlib.util.spec_from_file_location("work_gate",pathlib.Path(__file__).resolve().parents[1]/"tests/work-apk/check.py")
gate=importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)
AUTH="org.glukopapa.v4.lite.core.attempts"
CORE_MARKER="org.glukopapa.v4.lite.internalBoundV1"
CLIENT_MARKER="org.glukopapa.v4.lite.internalAttemptV2"
V2_MARKER="org.glukopapa.v4.lite.internalLedgerV2"
MUTATING_ROUTES=("Подготовить восстановление".encode(),"Сохранить версию до восстановления".encode())


def markers(xml,role,probe):
    if V2_MARKER in xml or "android.permission.REQUEST_INSTALL_PACKAGES" in xml:
        raise ValueError("Schema migration or installer not allowed in this V1 test set: "+role)
    core_expected=probe and role=="core"
    client_expected=probe and role in ("m02","m03")
    if (CORE_MARKER in xml)!=core_expected or (CLIENT_MARKER in xml)!=client_expected:
        raise ValueError("Mixed attempt protocols: "+role)
    auth_count=len(re.findall(r'android:authorities\([^)]*\)="'+re.escape(AUTH)+r'"',xml))
    if auth_count!=int(core_expected or client_expected):
        raise ValueError("Unexpected attempt authority: "+role)


def inspect(folder,tools,probe):
    apks={role:folder/(role+".apk") for role in gate.PACKAGE}
    if {p.name for p in folder.iterdir() if p.suffix.lower()==".apk"}!={p.name for p in apks.values()}:
        raise ValueError("Expected exactly four primary APK files")
    certs={}
    versions={}
    for role,apk in apks.items():
        if apk.is_symlink() or not apk.is_file():
            raise ValueError("Invalid APK path: "+role)
        sig=gate.cmd(tools/"apksigner","verify","--print-certs",apk)
        matched=gate.SIGNER.findall(sig)
        if len(matched)!=1:raise ValueError("Expected one test certificate: "+role)
        certs[role]=matched[0]
        gate.check(apk,role,certs[role],tools)
        xml=gate.cmd(tools/"aapt2","dump","xmltree","--file","AndroidManifest.xml",apk)
        markers(xml,role,probe)
        info=gate.cmd(tools/"aapt2","dump","badging",apk)
        v=re.findall(r"^package: name='[^']+' versionCode='([0-9]+)'",info,re.M)
        if len(v)!=1:raise ValueError("Ambiguous package version: "+role)
        versions[role]=int(v[0])
    if len(set(certs.values()))!=4:raise ValueError("Expected distinct role certificates")
    for role,apk in apks.items():
        expected={certs[p].encode() for p in certs if (p!="core" if role=="core" else p=="core")}
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                if not re.fullmatch(r"classes[0-9]*\.dex",name):continue
                data=z.read(name)
                if role=="core" and any(route in data for route in MUTATING_ROUTES):
                    raise ValueError("Journal replacement UI found in compatibility-only CORE")
                expected={p for p in expected if p not in data}
        if expected:raise ValueError("Peer certificates do not match the exact set: "+role)
    return {"scope":"disposable-apk-compatibility-only","mode":"v1-bound-probe" if probe else "legacy",
        "versions":versions,"installationPerformed":False,"releaseApproved":False}


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apks",type=pathlib.Path,required=True)
    p.add_argument("--build-tools",type=pathlib.Path,required=True)
    p.add_argument("--mode",choices=("legacy","v1-bound-probe"),required=True)
    a=p.parse_args()
    try:print(json.dumps(inspect(a.apks,a.build_tools,a.mode!="legacy"),sort_keys=True));return 0
    except (ValueError,OSError,zipfile.BadZipFile,gate.subprocess.SubprocessError) as error:
        print("REJECTED: "+str(error),file=sys.stderr);return 1

if __name__=="__main__":sys.exit(main())
