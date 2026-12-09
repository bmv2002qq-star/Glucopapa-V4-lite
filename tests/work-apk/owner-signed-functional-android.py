"""Build the owner functional profile and exercise only those APK bytes, with disposable keys."""
import hashlib
import json
import os
import pathlib
import re
import runpy
import secrets
import subprocess
import sys
import tempfile

sys.dont_write_bytecode=True
base=runpy.run_path(str(pathlib.Path(__file__).with_name("owner-signed-build-probe.py")))
root,roles,java,sdk,interactive=(base[k] for k in ("root","roles","java","sdk","interactive"))

def main():
    expected_source=subprocess.check_output(["git","rev-parse","HEAD"],cwd=root,text=True).strip()
    with tempfile.TemporaryDirectory(prefix="gp4-disposable-owner-proof-") as td:
        work=pathlib.Path(td)
        keys=work/"keys";keys.mkdir(mode=0o700)
        password={r:secrets.token_urlsafe(24) for r in roles}
        components={}
        for role in roles:
            env=dict(os.environ,GP4_DISPOSABLE_KEY_PASS=password[role])
            ks=keys/(role+".p12")
            subprocess.run([java,"-genkeypair","-alias","glucopapa","-keyalg","RSA","-keysize","2048",
                "-validity","2","-dname","CN=Disposable V4 test only "+role,"-storetype","PKCS12","-keystore",ks,
                "-storepass:env","GP4_DISPOSABLE_KEY_PASS"],env=env,check=True,timeout=30,capture_output=True)
            certificate=subprocess.check_output([java,"-exportcert","-alias","glucopapa","-keystore",ks,
                "-storepass:env","GP4_DISPOSABLE_KEY_PASS"],env=env,timeout=20,stderr=subprocess.DEVNULL)
            components[role]={"versionCode":5,"certificateSha256":hashlib.sha256(certificate).hexdigest()}
        metadata={"purpose":"owner-approved-pins","declaredSourceCommit":expected_source,"components":components}
        expected=work/"expected.json";expected.write_text(json.dumps(metadata),encoding="utf-8")
        out=work/"output"
        mode=["--functional-v2-fresh-install"]
        code,msg=interactive(["--expected",expected,"--out",out,"--keys-dir",keys,*mode],password)
        if code!=0 or "PASS local technical build" not in msg:
            raise AssertionError("Local build did not finish: "+re.sub(r"[^\w .:\-]","?",msg[-240:]))
        inventory=out/"apk-inventory.json"
        r=subprocess.run([sys.executable,root/"tools/verify-work-set.py","verify","--expected",expected,
            "--apks",out,"--build-tools",sdk/"build-tools/34.0.0","--inventory",inventory,*mode],
            check=True,capture_output=True,text=True,timeout=100)
        assert "exact identities and hashes of four technical APKs" in r.stdout
        assert set(p.name for p in out.iterdir())=={r+".apk" for r in roles}|{"apk-inventory.json","SHA256SUMS"}
        kits=work/"runtime";kits.mkdir()
        (kits/"functional").mkdir()
        for role in roles:
            (kits/("functional/core.apk" if role=="core" else role+".apk")).hardlink_to(out/(role+".apk"))
        sys.dont_write_bytecode=True
        sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent))
        test=runpy.run_path(str(pathlib.Path(__file__).with_name("functional-v2-kit-probe.py")))
        test["refresh"](kits)
        print("PASS verified and exercised the same four owner CLI functional V2 APKs without publishing them",flush=True)


if __name__=="__main__":
    if sys.argv[1:]!=["--functional-android"]:
        raise SystemExit("Usage: owner-signed-functional-android.py --functional-android")
    main()
