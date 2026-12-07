"""Confirm the integrated diagnostics remain disconnected by default."""
import importlib.util
import pathlib
import subprocess
import sys

s=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(s)
s.loader.exec_module(u)
adb=u.adb
if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
    raise RuntimeError("Requires disposable Android 16")
if adb("shell","pm","list","packages",u.CORE):
    raise RuntimeError("Refusing existing CORE")
adb("install",str(pathlib.Path(sys.argv[1])/"core.apk"))
try:
    adb("shell","input","keyevent","82")
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Состояние источника xDrip")
    u.node(u.CORE,"Только проверка источника. Значения не показываются, история не ведётся.")
    u.click(u.CORE,"Проверить источник")
    u.node(u.CORE,"Источник не настроен. Чтение не выполнялось.")
    cls=u.CORE+"/org.glukopapa.v4.lite.working.WorkSourceStatusActivity"
    r=subprocess.run(["adb","shell","am","start","-W","-n",cls],capture_output=True,text=True,timeout=30)
    if "Permission Denial" not in r.stdout+r.stderr:
        raise AssertionError("Private source screen was not explicitly denied to shell")
    print("PASS CORE source status is private; no approved pin reports disconnected without query and shows no readings",flush=True)
finally:
    adb("shell","rm","-f",u.DUMP,check=False)
    adb("uninstall",u.CORE,check=False)
