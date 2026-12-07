"""Install one exact approved-for-QA bundle and compare installed APKs; no app data or simulations."""
import importlib.util
import pathlib
import subprocess
import sys

s=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(s);s.loader.exec_module(u)
root=pathlib.Path(__file__).resolve().parents[2]
p=pathlib.Path(sys.argv[1])
adb=u.adb
serial=adb("get-serialno")
roles={"core":u.CORE,"m01":u.M01,"m02":"org.glukopapa.v4.lite.m02","m03":"org.glukopapa.v4.lite.m03"}
if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
    raise RuntimeError("Requires disposable Android 16")
if any(adb("shell","pm","list","packages",pkg) for pkg in roles.values()):
    raise RuntimeError("Refusing to touch existing apps")
installed=[]
try:
    for role,pkg in roles.items():
        adb("install",str(p/(role+".apk")));installed.append(pkg)
    output=subprocess.check_output([sys.executable,str(root/"tools/check-installed-work-set.py"),
        "--serial",serial,"--emulator","--inventory",str(p/"apk-inventory.json")],text=True,timeout=210)
    assert '"scope": "INSTALLED_APK_BYTES_ONLY"' in output
    print(output.strip())
    # Mutate one expected digest without touching the APKs: the same read must deny the mismatch.
    import json
    data=json.loads((p/"apk-inventory.json").read_text(encoding="utf-8"))
    next(row for row in data["apk"] if row["role"]=="core")["sha256"]="0"*64
    altered=p/"wrong-inventory.json"
    altered.write_text(json.dumps(data),encoding="utf-8")
    result=subprocess.run([sys.executable,str(root/"tools/check-installed-work-set.py"),"--serial",serial,
        "--emulator","--inventory",str(altered)],capture_output=True,text=True,timeout=90)
    assert result.returncode==1 and "Installed bytes differ: core" in result.stderr,result.stderr
    print("PASS exact installed bytes of all four APKs; a changed expected digest was rejected")
finally:
    for pkg in reversed(installed):adb("uninstall",pkg,check=False)
