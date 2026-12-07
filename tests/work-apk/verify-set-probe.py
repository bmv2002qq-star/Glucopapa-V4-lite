"""Temporary keys and APKs only; verify trust, containment and exact inventory rejection."""
import argparse
import json
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile


ROLES=("core","m01","m02","m03")
ROOT=pathlib.Path(__file__).resolve().parents[2]


def run_verify(root,apks,tools,mode,ok=True,reason=None):
    p=subprocess.run([sys.executable,str(ROOT/"tools/verify-work-set.py"),mode,
        "--expected",str(root/"expected.json"),"--apks",str(apks),
        "--build-tools",str(tools),"--inventory",str(root/"inventory.json")],
        text=True,capture_output=True)
    assert (p.returncode==0)==ok,(p.stdout,p.stderr)
    if reason:assert reason in p.stderr,p.stderr


def main(apks,tools):
    pins={}
    for role in ROLES:
        raw=subprocess.check_output([str(tools/"apksigner"),"verify","--print-certs",str(apks/(role+".apk"))],text=True)
        pins[role]=re.search(r"Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})",raw).group(1)
    with tempfile.TemporaryDirectory() as d:
        root=pathlib.Path(d)
        git=subprocess.check_output(["git","rev-parse","HEAD"],cwd=ROOT,text=True).strip()
        original={"purpose":"qa-local","declaredSourceCommit":git,
                  "components":{r:{"versionCode":1,"certificateSha256":pins[r]} for r in ROLES}}
        expected=root/"expected.json"
        def save(value):
            expected.write_text(json.dumps(value))
        def altered():
            return json.loads(json.dumps(original))
        save(original)
        run_verify(root,apks,tools,"record");run_verify(root,apks,tools,"verify")
        bad=altered();bad["components"]["m01"]["certificateSha256"]="a"*64
        save(bad);run_verify(root,apks,tools,"verify",False,"sole expected signer")
        bad=altered();bad["components"]["m01"]["certificateSha256"]=pins["core"]
        save(bad);run_verify(root,apks,tools,"verify",False,"certificates must be distinct")
        bad=altered();bad["components"]["m02"]["versionCode"]=2
        save(bad);run_verify(root,apks,tools,"verify",False,"Unexpected installed identity/version")
        save(original)
        dst=root/"comparator";dst.mkdir()
        for role in ROLES:
            src=apks/("diagnostic/core.apk" if role=="core" else role+".apk")
            shutil.copyfile(src,dst/(role+".apk"))
        run_verify(root,dst,tools,"verify",False,"Installer probe permission present")
        shutil.copyfile(apks/"core.apk",dst/"core.apk")
        shutil.copyfile(apks/"core.apk",dst/"extra.apk")
        run_verify(root,dst,tools,"verify",False,"Unexpected APK set")
        inv=root/"inventory.json"
        data=json.loads(inv.read_text());data["apk"][0]["sha256"]="0"*64
        inv.write_text(json.dumps(data))
        run_verify(root,apks,tools,"verify",False,"Inventory does not match exact APK bytes")
    print("PASS: record and verify exact clean four-APK set; reject wrong or repeated signer, wrong version, diagnostic CORE, extra APK, and edited inventory")


if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("apks",type=pathlib.Path);p.add_argument("tools",type=pathlib.Path)
    a=p.parse_args();main(a.apks,a.tools)
