"""Only an isolated CORE build can publish journal snapshot stamps for this Android 16 test."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("picker",pathlib.Path(__file__).with_name("functional-meal-picker-probe.py"))
p=importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
e,u=p.e,p.u

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell","pm","list","packages",pkg) for pkg in (*e.PKGS.values(),p.FIXTURE)):
        raise RuntimeError("Refusing existing packages")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for name,pkg in (("functional/core.apk",u.CORE),("m01.apk",u.M01)):
            if "Success" not in adb("install",str(folder/name)).splitlines():
                raise AssertionError("APK install did not succeed")
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал")
        u.launch(e.ACTS["m01"])
        e.tap("m01","Только еда")
        e.expect("m01","Нет записей выбранного типа.")
        pid=adb("shell","pidof",u.M01)
        if not pid.isdecimal():raise AssertionError("Missing foreground journal process")
        p.seed(folder)
        e.expect("m01","Подходит записей: 2")
        if u.node(u.M01,"Только еда").get("enabled")!="false":
            raise AssertionError("Automatic refresh reset the selected filter")
        if adb("shell","pidof",u.M01)!=pid:
            raise AssertionError("Journal reload restarted the reader")
        print("PASS focused M01 refreshes confirmed synthetic rows after a changed CORE snapshot without a tap",flush=True)
        if "Success" not in adb("install",str(folder/"functional/fixture-meal-picker.apk")).splitlines():
            raise AssertionError("Could not install disposable revocation fixture")
        try:
            out=adb("shell","am","instrument","-w","-e","fixture","GP4JOURNALREVOKE",
                    p.FIXTURE+"/org.glukopapa.v4.lite.working.FixtureMealPicker")
            if out.splitlines()!=["INSTRUMENTATION_RESULT: journal_revoked=true","INSTRUMENTATION_CODE: -1"]:
                raise AssertionError("Disposable revocation not confirmed: "+out)
            e.expect("m01","Нет доступа к журналу.")
            xml=adb("shell","cat",u.DUMP)
            if any(mark in xml for mark in (" · Еда","Итоги записанного питания","Подходит записей: 2","Открыть CORE")):
                raise AssertionError("Revoked journal retained previous rows or actions")
            if adb("shell","pidof",u.M01)!=pid:
                raise AssertionError("Revocation restarted the reader")
            print("PASS focused M01 removes stale rows, nutrition and CORE action after grant revocation",flush=True)
        finally:
            if "Success" not in adb("uninstall",p.FIXTURE).splitlines():
                raise AssertionError("Disposable revocation fixture was not removed")
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
