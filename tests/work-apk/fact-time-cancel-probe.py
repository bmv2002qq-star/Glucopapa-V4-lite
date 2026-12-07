"""Cancel an explicit time selection in M03 without creating a journal record."""
import importlib.util
import pathlib
import sys
spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Clean Android 16 only")
    roles=("core","m01","m03")
    if any(adb("shell","pm","list","packages",e.PKGS[r]) for r in roles):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for role in roles:
            adb("install",str(folder/(role+".apk")));installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль");e.tap("core","Разрешить журнал")
        u.launch(e.ACTS["m03"]);e.expect("m03","Подтверждение проходит в CORE.")
        e.tap("m03","Другое время");e.tap("m03","Отмена")
        e.expect("m03","Укажите время факта.")
        e.tap("m03","Другое время")
        # Confirm another app is actually foreground before returning. Back-to-back
        # HOME and am start did not prove that M03 had received onStop.
        u.launch(e.ACTS["core"])
        e.expect("core","Копия журнала")
        u.launch(e.ACTS["m03"])
        e.expect("m03","Укажите время факта.")
        e.tap("m03","Другое время");e.tap("m03","Отмена")
        e.journal("Нет записей за этот день.")
        print("PASS date cancellation/background leaves no occurrence time and empty journal",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
