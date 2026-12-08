"""Read the installed module inventory on a disposable physical-shaped API 36 emulator."""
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
folder=pathlib.Path(sys.argv[1])
meal="org.glukopapa.v4.lite.m02"
if any(adb("shell","pm","list","packages",p) for p in (u.CORE,u.M01,meal)):
    raise RuntimeError("Refusing existing apps")
installed=[]
try:
    for role,pkg in (("core",u.CORE),("m01",u.M01),("m02",meal)):
        apk=folder/("functional/core.apk" if role=="core" else role+".apk")
        if "Success" not in adb("install",str(apk)).splitlines():raise AssertionError("Install failed")
        installed.append(pkg)
    adb("shell","input","keyevent","82")
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Разрешить журнал")
    u.node(u.CORE,"Доступ к журналу разрешён.")
    u.click(u.CORE,"Разрешить предложения еды")
    adb("shell","input","swipe","160","560","160","260","350")
    u.click(u.CORE,"Модули V4 Lite")
    u.node(u.CORE,"Журнал: версия 1, подпись совпадает, разрешение выдано.")
    u.node(u.CORE,"Моя тарелка: версия 1, подпись совпадает, разрешение выдано.")
    u.node(u.CORE,"Открыть «Мою тарелку»",True)
    if "Success" not in adb("install","-r",str(folder/"incompatible/m02.apk")).splitlines():
        raise AssertionError("Same signer test replacement failed")
    u.node(u.CORE,"Моя тарелка: версия 1, подпись совпадает, несовместим с CORE.")
    if u.node(u.CORE,"Открыть «Мою тарелку»").get("enabled")!="false":
        raise AssertionError("Incompatible module could launch despite correct signer")
    u.node(u.CORE,"Инсулин: не установлен.")
    adb("shell","pm","disable-user","--user","0",meal)
    u.node(u.CORE,"Моя тарелка: отключён в Android.")
    adb("shell","pm","enable","--user","0",meal)
    u.node(u.CORE,"Моя тарелка: версия 1, подпись совпадает, несовместим с CORE.")
    if u.node(u.CORE,"Открыть «Мою тарелку»").get("enabled")!="false":
        raise AssertionError("Re-enabling Android did not keep incompatible module launch blocked")
    cls=u.CORE+"/org.glukopapa.v4.lite.working.WorkModuleStatusActivity"
    r=subprocess.run(["adb","shell","am","start","-W","-n",cls],capture_output=True,text=True,timeout=30)
    if "Permission Denial" not in r.stdout+r.stderr:
        raise AssertionError("Private module screen was not explicitly denied to shell")
    print("PASS open CORE module inventory refreshes on replacement, disable and enable without a click; incompatible launch stays blocked",flush=True)
finally:
    adb("shell","rm","-f",u.DUMP,check=False)
    for pkg in reversed(installed):adb("uninstall",pkg,check=False)
