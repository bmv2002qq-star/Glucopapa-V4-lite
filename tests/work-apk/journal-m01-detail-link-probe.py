"""Check actual M01-to-CORE exact navigation, only on a disposable emulator."""
import importlib.util
import pathlib
import sys
import xml.etree.ElementTree as ET

s=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(s);s.loader.exec_module(e)
u=e.ui
LEAF=u.CORE+"/org.glukopapa.v4.lite.working.WorkJournalLinkActivity"

def tree():
    return ET.fromstring(u.adb("shell","cat",u.DUMP))

def main(out):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",p) for p in e.PKGS.values()):
        raise RuntimeError("Refuses existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ("core","m01","m02"):
            apk=out/("functional/core.apk" if role=="core" else role+".apk")
            if "Success" not in adb("install",str(apk)).splitlines():raise AssertionError("Install failed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        e.write_form("m02","FixtureM01ExactLink","6","Граммы");e.approve()
        e.journal("Показано записей: 1")
        found=[n.get("content-desc","") for n in tree().iter("node")
               if n.get("package")==e.PKGS["m01"] and n.get("content-desc","").startswith("Открыть в CORE · №1 ·")]
        if len(found)!=1:raise AssertionError("Exact row does not advertise detail navigation")
        e.tap("m01",found[0]);e.expect("core","Продукт: FixtureM01ExactLink")
        e.expect("core","Записанная порция: 6 г")
        details=[n.get("text","") for n in tree().iter("node") if n.get("package")==u.CORE]
        ids=[s.removeprefix("Код записи еды: ") for s in details if s.startswith("Код записи еды: ")]
        if len(ids)!=1 or "Исправить запись" in details:raise AssertionError("Expected exact read-only detail")
        e.tap("core","Закрыть")
        e.expect("m01","Показано записей: 1")
        adb("shell","am","start","-W","-n",LEAF,"-a","org.glukopapa.v4.lite.core.OPEN_EXACT_JOURNAL",
            "--es","journalFactId",ids[0],check=False)
        e.expect("m01","Показано записей: 1")
        if any(n.get("text","")=="Продукт: FixtureM01ExactLink" for n in tree().iter("node")):
            raise AssertionError("External invocation displayed details")
        u.launch(e.ACTS["core"]);e.tap("core","Отключить журнал")
        e.journal("Нет доступа к журналу.")
        if any(n.get("content-desc","").startswith("Открыть в CORE · №") for n in tree().iter("node")):
            raise AssertionError("Revoked Journal still offered an exact row")
        print("PASS granted M01 opened exact read-only CORE detail; shell and revoked access yielded no detail",flush=True)
    except Exception:
        # Only disposable emulator evidence, captured before cleanup destroys the task.
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            window=tree()
            for node in window.iter("node"):
                if node.get("package") in (u.CORE,e.PKGS["m01"]) and node.get("text"):
                    print("VISIBLE",node.get("package"),node.get("text"),flush=True)
        except ET.ParseError:
            print("UI dump unavailable",flush=True)
        for cmd in (("dumpsys","activity","activities"),
                    ("logcat","-d","-s","ActivityTaskManager:V","AndroidRuntime:E","*:S")):
            evidence=adb("shell",*cmd,check=False).splitlines()
            for line in [line for line in evidence if "glukopapa.v4.lite" in line or "FATAL EXCEPTION" in line][-70:]:
                print("ANDROID",line,flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for p in reversed(installed): adb("uninstall",p,check=False)

if __name__=="__main__":main(pathlib.Path(sys.argv[1]))
