"""Open only the two approved module components without creating a CORE record."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u=e.ui
OPEN_MEAL="Открыть «Мою тарелку»"
OPEN_SHOT="Открыть «Инсулин»"


def inventory():
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    # Inventory sits at the bottom of the scrollable CORE home view.
    height=int(u.adb("shell","wm","size").split()[-1].split("x")[-1])
    width=int(u.adb("shell","wm","size").split()[-1].split("x")[0])
    u.adb("shell","input","swipe",str(width//2),str(height*8//10),str(width//2),str(height*3//10),"350")
    u.click(u.CORE,"Модули V4 Lite")


def check_button(label, enabled):
    if (u.node(u.CORE,label).get("enabled")=="true") != enabled:
        raise AssertionError(f"Unexpected enabled state for {label}")


def exact_app(role, class_name):
    limit=time.monotonic()+8
    while time.monotonic()<limit:
        info=u.adb("shell","dumpsys","activity","activities")
        if re.search(r"(?m)^\s*(?:topResumedActivity|mTopResumedActivity|mResumedActivity)\s*[:=].*\b"
                     +re.escape(e.PKGS[role]+"/org.glukopapa.v4.lite.working."+class_name)+r"[ }]",info):
            u.node(e.PKGS[role],"Подтверждение проходит в CORE.")
            return
        time.sleep(.25)
    raise AssertionError("Exact fixed module Activity did not open")


def main(folder, functional=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",p) for p in e.PKGS.values()):
        raise RuntimeError("Refuses existing packages")
    installed=[]
    def install(role):
        if "Success" not in adb("install",str(folder/("functional/core.apk" if functional and role=="core" else role+".apk"))):
            raise RuntimeError("Install was not confirmed")
        installed.append(e.PKGS[role])
    try:
        adb("shell","input","keyevent","82")
        for role in ("core","m01","m02"):
            install(role)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Создать локальный профиль")
        # Wait for initialization and its durable commit before force-stopping CORE.
        e.expect("core","Доступ к журналу отключён.")
        inventory()
        check_button(OPEN_MEAL,False);check_button(OPEN_SHOT,False)
        u.node(u.CORE,"Инсулин: не установлен.")
        if functional:
            root=ElementTree.fromstring(adb("shell","cat",u.DUMP))
            if any(n.get("package")==u.CORE and n.get("text")=="Сверить APK модуля" for n in root.iter("node")):
                raise AssertionError("Functional module inventory still offers archive inspection")
            print("PASS functional CORE inventory is available without old archive inspector",flush=True)
        install("m03")
        inventory()
        check_button(OPEN_MEAL,False);check_button(OPEN_SHOT,False)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        for title in ("Разрешить журнал","Разрешить предложения еды","Разрешить предложения инъекций"):
            e.tap("core",title)
        inventory()
        check_button(OPEN_MEAL,True);check_button(OPEN_SHOT,True)
        u.click(u.CORE,OPEN_MEAL)
        exact_app("m02","WorkMealEntryActivity")
        print("PASS exact meal screen opened from CORE",flush=True)
        # The launched front Activity belongs to another package in CORE's task.
        # Follow the user's Back path rather than force-stopping CORE underneath it.
        adb("shell","input","keyevent","4")
        check_button(OPEN_SHOT,True)
        u.click(u.CORE,OPEN_SHOT)
        exact_app("m03","WorkInjectionEntryActivity")
        print("PASS exact injection screen opened from CORE",flush=True)
        adb("shell","input","keyevent","4")
        check_button(OPEN_SHOT,True)
        adb("shell","input","keyevent","4")
        e.tap("core","Отключить предложения еды")
        inventory()
        check_button(OPEN_MEAL,False);check_button(OPEN_SHOT,True)
        e.journal("Нет записей за этот день.")
        print("PASS CORE opens only exact granted meal and injection screens, no record written",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    if sys.argv[2:] not in ([],["--functional"]):
        raise SystemExit("Expected ARTIFACTS [--functional]")
    main(pathlib.Path(sys.argv[1]),sys.argv[2:]==["--functional"])
