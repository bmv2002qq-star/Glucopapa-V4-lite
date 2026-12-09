"""Build the owner functional profile and exercise only those APK bytes, with disposable keys."""
import datetime
import hashlib
import http.server
import json
import os
import pathlib
import re
import runpy
import secrets
import subprocess
import sys
import tempfile
import threading
import time

sys.dont_write_bytecode=True
base=runpy.run_path(str(pathlib.Path(__file__).with_name("owner-signed-build-probe.py")))
root,roles,java,sdk,interactive=(base[k] for k in ("root","roles","java","sdk","interactive"))

def loopback_runtime(kits):
    directory=pathlib.Path(__file__).resolve().parent
    e=runpy.run_path(str(directory/"entry-probe.py"))
    u=e["ui"]
    adb=u.adb
    packages=e["PKGS"]
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise AssertionError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in packages.values()):
        raise AssertionError("Refusing to replace existing apps")
    paths=[]
    measured=int((time.time()-10)*1000)
    original_zone=adb("shell","getprop","persist.sys.timezone") or "UTC"
    target="Pacific/Kiritimati" if original_zone!="Pacific/Kiritimati" else "Pacific/Honolulu"

    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self,*args): pass
        def do_GET(self):
            paths.append(self.path)
            if self.path!="/sgv.json?count=1":
                self.send_error(404);return
            data=json.dumps([{"date":measured,"sgv":126}]).encode("ascii")
            self.send_response(200)
            self.send_header("Content-Type","application/json")
            self.send_header("Content-Length",str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for role,pkg in packages.items():
            path=kits/("functional/core.apk" if role=="core" else role+".apk")
            if "Success" not in adb("install",str(path)).splitlines():
                raise AssertionError("Could not install role "+role)
            installed.append(pkg)
        u.launch(e["ACTS"]["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды","Разрешить предложения инъекций"):
            e["tap"]("core",label)
        e["journal"]("Нет записей за этот день.")
        with http.server.ThreadingHTTPServer(("127.0.0.1",17580),Handler) as server:
            worker=threading.Thread(target=server.serve_forever,daemon=True);worker.start()
            try:
                adb("reverse","tcp:17580","tcp:17580")
                u.launch(e["ACTS"]["core"])
                adb("shell","cmd","alarm","set-timezone",target)
                if adb("shell","getprop","persist.sys.timezone")!=target:
                    raise AssertionError("Could not set a non-UTC timezone on the disposable emulator")
                u.click(u.CORE,"Состояние источника xDrip")
                u.node(u.CORE,"Автозапуск просмотра xDrip: выкл.")
                if paths: raise AssertionError("Default source screen read xDrip without owner opt-in")
                u.click(u.CORE,"Проверить веб-службу xDrip (V1/V2)")
                u.node(u.CORE,"Локальная веб-служба вернула свежую запись. Источник не подтверждён, в журнал не записано.")
                if paths!=["/sgv.json?count=1"]:
                    raise AssertionError("Expected exactly one V1/V2 Web Service request")
                u.click(u.CORE,"Время: местное · ревизия 0")
                u.node(u.CORE,"Время: UTC · ревизия 1")
                adb("shell","input","keyevent","KEYCODE_BACK")
                u.click(u.CORE,"Состояние источника xDrip")
                u.node(u.CORE,"Время: UTC · ревизия 1")
                u.click(u.CORE,"Включить просмотр как в V2")
                expected=datetime.datetime.fromtimestamp(measured/1000,datetime.timezone.utc).strftime("%H:%M:%S")
                sizes=re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))
                width,height=map(int,sizes[-1])
                deadline=time.monotonic()+16
                while time.monotonic()<deadline:
                    adb("shell","uiautomator","dump",u.DUMP,check=False)
                    if "Веб-служба: 126 mg/dL · "+expected+" UTC" in adb("shell","cat",u.DUMP,check=False):
                        break
                    adb("shell","input","swipe",str(width//2),str(height*3//4),str(width//2),str(height//2),"320")
                else:
                    raise AssertionError("Live Web Service did not render the sample in saved UTC")
                if any(path!="/sgv.json?count=1" for path in paths) or len(paths)<2:
                    raise AssertionError("V2 live polling did not use its original one-row endpoint")
                print("PASS V2 live reading displayed the exact UTC timestamp after reopening CORE source screen",flush=True)
                adb("shell","cmd","alarm","set-timezone",original_zone)
                u.node(u.CORE,"Время устройства изменилось. Проверьте источник снова.")
                if "Веб-служба: 126 mg/dL" in adb("shell","cat",u.DUMP,check=False):
                    raise AssertionError("Clock change left the old CGM display visible")
                print("PASS unpinned V2 viewing clears the old reading when device timezone changes",flush=True)
                u.click(u.CORE,"Автозапуск просмотра xDrip: выкл.")
                u.node(u.CORE,"Автозапуск просмотра xDrip: вкл.")
                adb("shell","am","force-stop",u.CORE)
                u.launch(e["ACTS"]["core"])
                before=len(paths)
                u.click(u.CORE,"Состояние источника xDrip")
                u.node(u.CORE,"Остановить просмотр V2")
                deadline=time.monotonic()+5
                while len(paths)==before and time.monotonic()<deadline: time.sleep(.1)
                if paths[before:]!=["/sgv.json?count=1"]:
                    raise AssertionError("Saved autostart did not read only after entering the source screen")
                adb("shell","input","keyevent","KEYCODE_BACK")
                u.node(u.CORE,"Проверить предложение")
                after=len(paths)
                time.sleep(16)
                if len(paths)!=after:
                    raise AssertionError("xDrip polling continued after leaving the source screen")
                print("PASS explicit V2 autostart persists across process death, reads only on the source screen and stops on exit",flush=True)
                e["journal"]("Нет записей за этот день.")
                print("PASS exact owner APK read V1/V2 Web Service and kept journal empty",flush=True)
            finally:
                adb("reverse","--remove","tcp:17580",check=False)
                server.shutdown()
                worker.join(timeout=5)
        e["write_form"]("m02","FixtureV2Meal","5","Граммы");e["approve"]();e["receipt"]("m02")
        e["write_form"]("m03","FixtureV2Injection","1","Быстрый");e["approve"]();e["receipt"]("m03")
        adb("shell","am","force-stop",u.CORE)
        e["journal"]("Показано записей: 2")
        e["receipt"]("m02");e["receipt"]("m03")
        print("PASS owner functional CORE read one synthetic V1/V2 Web Service sample; no CGM journal fact; meal and injection receipts survive CORE restart",flush=True)
    finally:
        adb("shell","cmd","alarm","set-timezone",original_zone,check=False)
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


def main(loopback=False,protected=False,update_role=None):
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
        mode=["--protected-recovery-test" if protected else "--functional-v2-fresh-install"]
        code,msg=interactive(["--expected",expected,"--out",out,"--keys-dir",keys,*mode],password)
        if code!=0 or "PASS local technical build" not in msg:
            raise AssertionError("Local build did not finish: "+re.sub(r"[^\w .:\-]","?",msg[-240:]))
        inventory=out/"apk-inventory.json"
        verify=[sys.executable,root/"tools/verify-work-set.py","verify","--expected",expected,
                "--apks",out,"--build-tools",sdk/"build-tools/34.0.0","--inventory",inventory,*mode]
        r=subprocess.run(verify,check=True,capture_output=True,text=True,timeout=100)
        assert "exact identities and hashes of four technical APKs" in r.stdout
        assert set(p.name for p in out.iterdir())=={r+".apk" for r in roles}|{"apk-inventory.json","SHA256SUMS"}
        kits=work/"runtime";kits.mkdir()
        sys.dont_write_bytecode=True
        sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent))
        if protected:
            declared=json.loads(inventory.read_text())
            if declared["scope"]!="protected-recovery-emulator-only":
                raise AssertionError("Unexpected runtime inventory scope")
            expected_apks={row["packageName"]:row["sha256"] for row in declared["apk"]}
            (kits/"functional-bound").mkdir()
            for role in roles:
                relative=role+".apk" if role=="m01" else "functional-bound/"+role+".apk"
                (kits/relative).hardlink_to(out/(role+".apk"))
            # Input driver is a separately marked test utility, never part of the verified set.
            env=dict(os.environ,PROBE_M03_KEY=str(keys/"m03.p12"),WORK_ENTRY_ALIAS="glucopapa",
                     WORK_ENTRY_PASS=password["m03"])
            subprocess.run(["bash",root/"tests/work-apk/input-driver/build.sh",kits],
                           cwd=root,env=env,check=True,timeout=90,capture_output=True,text=True)
            test=runpy.run_path(str(pathlib.Path(__file__).with_name("functional-bound-attempt-probe.py")))
            upgrade=None
            verify_updated=None
            if update_role is not None:
                if update_role not in ("core","m02","m03"):raise AssertionError("Invalid protected update role")
                updated=work/"updated"
                updated.mkdir()
                for role in roles:
                    if role!=update_role:(updated/(role+".apk")).hardlink_to(out/(role+".apk"))
                new_meta=json.loads(json.dumps(metadata))
                new_meta["components"][update_role]["versionCode"]=6
                updated_config=work/"updated.json"
                updated_config.write_text(json.dumps(new_meta),encoding="utf-8")
                if update_role=="core":
                    core_env=dict(os.environ,WORK_CORE_KEYSTORE=str(keys/"core.p12"),WORK_CORE_ALIAS="glucopapa",
                                  WORK_CORE_PASS=password["core"],WORK_CORE_VERSION_CODE="6",
                                  WORK_PEER_SIGNER_SHA256=components["m01"]["certificateSha256"],
                                  WORK_M02_SIGNER_SHA256=components["m02"]["certificateSha256"],
                                  WORK_M03_SIGNER_SHA256=components["m03"]["certificateSha256"],
                                  WORK_LEDGER_V2_FUNCTIONAL="true",WORK_FUNCTIONAL_BOUND_QA="true",
                                  WORK_FUNCTIONAL_BOUND_RESTORE_QA="true",WORK_FUNCTIONAL_FIRST_RESTORE_QA="true")
                    core_build=work/"candidate-v6"
                    subprocess.run(["bash",root/"tools/build-work-pair.sh",core_build,"core"],cwd=root,env=core_env,
                                   check=True,timeout=150,capture_output=True,text=True)
                    (updated/"core.apk").hardlink_to(core_build/"core.apk")
                else:
                    entry_env=dict(os.environ,WORK_ENTRY_KEYSTORE=str(keys/(update_role+".p12")),WORK_ENTRY_ALIAS="glucopapa",
                                   WORK_ENTRY_PASS=password[update_role],WORK_ENTRY_VERSION_CODE="6",
                                   WORK_CORE_SIGNER_SHA256=components["core"]["certificateSha256"],WORK_ENTRY_BOUND_TRIAL="true")
                    subprocess.run(["bash",root/"tools/build-work-entry.sh",update_role,updated],cwd=root,env=entry_env,
                                   check=True,timeout=120,capture_output=True,text=True)
                updated_inventory=updated/"apk-inventory.json"
                updated_args=["--expected",updated_config,"--apks",updated,"--build-tools",sdk/"build-tools/34.0.0",
                              "--inventory",updated_inventory,*mode]
                verifier=[sys.executable,root/"tools/verify-work-set.py"]
                subprocess.run([*verifier,"record",*updated_args],
                               check=True,timeout=100,capture_output=True,text=True)
                later=json.loads(updated_inventory.read_text())
                if later["scope"]!="protected-recovery-emulator-only":
                    raise AssertionError("Updated set escaped the protected emulator profile")
                upgrade=(update_role,updated/(update_role+".apk"),{row["packageName"]:row["sha256"] for row in later["apk"]})
                verify_updated=[*verifier,"verify",*updated_args]
            test["main"](kits,first=True,expected_apks=expected_apks,upgrade=upgrade)
            subprocess.run(verify,check=True,timeout=100,capture_output=True,text=True)
            if verify_updated is not None:subprocess.run(verify_updated,check=True,timeout=100,capture_output=True,text=True)
            print("PASS exact four APKs from the protected owner CLI passed Android 16 first-profile recovery; no publication",flush=True)
            return
        (kits/"functional").mkdir()
        for role in roles:
            (kits/("functional/core.apk" if role=="core" else role+".apk")).hardlink_to(out/(role+".apk"))
        if loopback:
            loopback_runtime(kits)
        else:
            test=runpy.run_path(str(pathlib.Path(__file__).with_name("functional-v2-kit-probe.py")))
            test["refresh"](kits)
        print("PASS verified and exercised the same four owner CLI functional V2 APKs without publishing them",flush=True)


if __name__=="__main__":
    if sys.argv[1:] not in (["--functional-android"],["--functional-android","--loopback"],
                            ["--protected-android"],["--protected-update-android"],["--protected-update-m03-android"],["--protected-update-core-android"]):
        raise SystemExit("Usage: owner-signed-functional-android.py --functional-android [--loopback] | --protected-android | --protected-update-android | --protected-update-m03-android | --protected-update-core-android")
    update_role={"--protected-update-android":"m02","--protected-update-m03-android":"m03","--protected-update-core-android":"core"}.get(sys.argv[1])
    main(loopback="--loopback" in sys.argv[1:],protected=update_role is not None or "--protected-android" in sys.argv[1:],
         update_role=update_role)
