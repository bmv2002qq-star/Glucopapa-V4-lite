"""Exercise the real owner CLI with disposable keys. Do not upload the resulting APKs or keys."""
import errno
import hashlib
import json
import os
import pathlib
import pty
import re
import secrets
import select
import subprocess
import sys
import tempfile
import time

root=pathlib.Path(__file__).resolve().parents[2]
roles=("core","m01","m02","m03")
java=pathlib.Path(os.environ["JAVA_HOME"])/"bin/keytool"
sdk=pathlib.Path(os.environ["ANDROID_SDK_ROOT"])
owner=root/"tools/build-owner-work-set.py"


def interactive(args,passwords):
    pid,fd=pty.fork()
    if pid==0:
        os.chdir(root)
        clean={k:os.environ[k] for k in ("PATH","HOME","LANG","LC_ALL","JAVA_HOME","ANDROID_SDK_ROOT") if k in os.environ}
        os.execve(sys.executable,[sys.executable,str(owner),*map(str,args)],clean)
    data=b"";sent=0;exited=False;closed=False
    deadline=time.monotonic()+240
    try:
        while time.monotonic()<deadline:
            if closed:
                time.sleep(0.02)
            elif select.select([fd],[],[],0.5)[0]:
                try:chunk=os.read(fd,16384)
                except OSError as exc:
                    if exc.errno!=errno.EIO:raise
                    chunk=b""
                closed=not chunk
                data+=chunk
                if len(data)>160_000:raise RuntimeError("Unexpected output size")
                if sent<len(roles) and ("Пароль хранилища "+roles[sent].upper()+": ").encode() in data:
                    # getpass changes the tty attributes before emitting the prompt.
                    os.write(fd,(passwords[roles[sent]]+"\n").encode());sent+=1
            child,status=os.waitpid(pid,os.WNOHANG)
            if child:
                exited=True
                # Remaining non-secret text may still be queued.
                while select.select([fd],[],[],0)[0]:
                    try:tail=os.read(fd,4096)
                    except OSError:break
                    if not tail:break
                    data+=tail
                break
        if not exited:
            child,status=os.waitpid(pid,os.WNOHANG)
            if child:exited=True
        if not exited:raise RuntimeError("Local signing timed out")
        if not all(secret.encode() not in data for secret in passwords.values()):
            raise AssertionError("Password was echoed")
        if sent!=len(roles):raise AssertionError("Unexpected key prompt count")
        return os.waitstatus_to_exitcode(status),data.decode("utf-8","replace")
    finally:
        os.close(fd)
        if not exited:
            try:os.kill(pid,15)
            except ProcessLookupError:pass
            os.waitpid(pid,0)


def main(protected=False):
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
        wrong=work/"wrong.json"
        bad=json.loads(json.dumps(metadata));bad["components"]["core"]["certificateSha256"]="0"*64
        wrong.write_text(json.dumps(bad),encoding="utf-8")
        negative=work/"must-not-exist"
        code,msg=interactive(["--expected",wrong,"--out",negative,"--keys-dir",keys],password)
        assert code==1 and "Unexpected owner certificate for core" in msg and not negative.exists()
        out=work/"output"
        flag=["--protected-recovery-test"] if protected else []
        code,msg=interactive(["--expected",expected,"--out",out,"--keys-dir",keys,*flag],password)
        if code!=0 or "PASS local technical build" not in msg:
            raise AssertionError("Local build did not finish: "+re.sub(r"[^\w .:\-]","?",msg[-240:]))
        inventory=out/"apk-inventory.json"
        verify=[sys.executable,root/"tools/verify-work-set.py","verify","--expected",expected,
                "--apks",out,"--build-tools",sdk/"build-tools/34.0.0","--inventory",inventory]
        r=subprocess.run(verify+flag,check=True,capture_output=True,text=True,timeout=100)
        assert "exact identities and hashes of four technical APKs" in r.stdout
        assert set(p.name for p in out.iterdir())=={r+".apk" for r in roles}|{"apk-inventory.json","SHA256SUMS"}
        if protected:
            exact=json.loads(inventory.read_text())
            assert exact["scope"]=="protected-recovery-emulator-only"
            assert subprocess.run(verify,capture_output=True,text=True,timeout=100).returncode==1
            mixed=work/"ordinary"
            env=dict(os.environ,WORK_ENTRY_KEYSTORE=str(keys/"m02.p12"),WORK_ENTRY_ALIAS="glucopapa",
                     WORK_ENTRY_PASS=password["m02"],WORK_ENTRY_VERSION_CODE="5",
                     WORK_CORE_SIGNER_SHA256=components["core"]["certificateSha256"])
            for key in ("WORK_ENTRY_BOUND_TRIAL","WORK_FUNCTIONAL_BOUND_QA"):
                env.pop(key,None)
            subprocess.run(["bash",root/"tools/build-work-entry.sh","m02",mixed],cwd=root,env=env,
                           check=True,capture_output=True,text=True,timeout=120)
            import shutil
            shutil.copyfile(mixed/"m02.apk",out/"m02.apk")
            refused=subprocess.run(verify+flag,capture_output=True,text=True,timeout=100)
            assert refused.returncode==1 and "manifest mode mismatch: m02" in refused.stderr,refused.stderr
            print("PASS owner CLI verified four exact emulator-only protected APKs and rejected the same-signer same-version ordinary M02 replacement")
            return
        print("PASS owner CLI signed four APKs with distinct disposable keys; correct APK inventory; wrong pin rejected; no echo or publication")
        print("PASS verified all four ordinary APKs contain no debug research classes, demo assets or embedded database")


if __name__=="__main__":
    if sys.argv[1:] not in ([],["--protected-recovery-test"]):
        raise SystemExit("Unknown owner build probe mode")
    main(protected="--protected-recovery-test" in sys.argv[1:])
