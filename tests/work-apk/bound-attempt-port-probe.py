"""One defensive Android test: shell is not an authorized signed companion."""
import importlib.util
import pathlib
import subprocess
import sys

out=pathlib.Path(sys.argv[1])
s=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(s)
s.loader.exec_module(u)
adb=u.adb
if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
    raise RuntimeError("Disposable Android 16 only")
meal="org.glukopapa.v4.lite.m02"
if any(adb("shell","pm","list","packages",pkg) for pkg in (u.CORE,meal)):
    raise RuntimeError("Refusing existing apps")
installed=[]
try:
    adb("install",str(out/"v2/core.apk"));installed.append(u.CORE)
    adb("install",str(out/"m02.apk"));installed.append(meal)
    adb("shell","input","keyevent","82")
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Разрешить предложения еды")
    u.node(u.CORE,"Отключить предложения еды")
    for method in ("issue.v2","offer.v2","lookup.v2"):
        result=subprocess.run(
            ["adb","shell","content","call","--uri","content://org.glukopapa.v4.lite.core.attempts",
             "--method",method,"--extra","profile:s:local-owner","--extra","kind:s:MEAL"],
            capture_output=True,text=True,timeout=20,check=True)
        assert "Bundle[{code=DENIED}]" in result.stdout, (method,result.stdout,result.stderr)
    print("PASS installed bound attempt provider denies all three actions from untrusted shell",flush=True)
finally:
    adb("shell","rm","-f",u.DUMP,check=False)
    for pkg in reversed(installed):adb("uninstall",pkg,check=False)
