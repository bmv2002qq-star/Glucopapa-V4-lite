"""Confirm the integrated diagnostics remain disconnected by default."""
import importlib.util
import pathlib
import subprocess
import sys
from xml.etree import ElementTree

s=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(s)
s.loader.exec_module(u)
adb=u.adb
if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
    raise RuntimeError("Requires disposable Android 16")
if adb("shell","pm","list","packages",u.CORE):
    raise RuntimeError("Refusing existing CORE")
adb("install",str(pathlib.Path(sys.argv[1])/"functional"/"core.apk"))
try:
    adb("shell","input","keyevent","82")
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Состояние источника xDrip")
    u.node(u.CORE,"Источник xDrip не настроен в этой сборке.")
    def no_preview():
        tree=ElementTree.fromstring(adb("shell","cat",u.DUMP))
        if any(n.get("package")==u.CORE and n.get("text")=="Показать одно показание xDrip"
               for n in tree.iter("node")):
            raise AssertionError("Unconfigured CORE offers an unusable preview")
    no_preview()
    u.click(u.CORE,"Проверить источник")
    u.node(u.CORE,"Источник не настроен. Чтение не выполнялось.")
    no_preview()
    cls=u.CORE+"/org.glukopapa.v4.lite.working.WorkSourceStatusActivity"
    r=subprocess.run(["adb","shell","am","start","-W","-n",cls],capture_output=True,text=True,timeout=30)
    if "Permission Denial" not in r.stdout+r.stderr:
        raise AssertionError("Private source screen was not explicitly denied to shell")
    print("PASS unconfigured functional CORE keeps status private and shows no preview control before or after check",flush=True)
finally:
    adb("shell","rm","-f",u.DUMP,check=False)
    adb("uninstall",u.CORE,check=False)
