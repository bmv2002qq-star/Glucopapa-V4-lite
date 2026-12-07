"""Native correction on the integrated CORE after upgrade, with unchanged M01 and M02."""
import importlib.util
import pathlib
import sys

s=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(s);s.loader.exec_module(e)
u=e.ui


def main(out):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",e.PKGS[m]) for m in ("core","m01","m02")):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ("core","m01","m02"):
            pkg=e.PKGS[role];adb("install",str(out/(role+".apk")));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал");e.tap("core","Разрешить предложения еды")
        e.write_form("m02","FixtureIntegratedEdit","37","Граммы");e.approve()
        adb("install","-r",str(out/"v2/core.apk"))
        u.launch(u.CORE_ACTIVITY);u.node(u.CORE,"Испытательная схема журнала: 2")
        u.click(u.CORE,"Журнал V2: поправки")
        u.node(u.CORE,"Еда · №1");u.node(u.CORE,"Исходная порция: 37 г")
        e.enter("core","Уточнённая порция","40");u.click(u.CORE,"Проверить поправку")
        u.node(u.CORE,"Было: 37 г. Станет: 40 г. Исходная запись останется в истории.")
        u.click(u.CORE,"Отмена")
        u.node(u.CORE,"Поправка отменена.");u.node(u.CORE,"Исходная порция: 37 г")
        e.enter("core","Уточнённая порция","41");u.click(u.CORE,"Проверить поправку")
        u.node(u.CORE,"Было: 37 г. Станет: 41 г. Исходная запись останется в истории.")
        u.click(u.CORE,"Сохранить поправку")
        u.node(u.CORE,"Поправка сохранена.")
        summary="Исходная порция: 37 г\nИсправленная порция: 41 г"
        u.node(u.CORE,summary)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Журнал V2: поправки");u.node(u.CORE,summary)
        assert u.node(u.CORE,"Проверить поправку").get("enabled")=="false"
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS CORE V2 native edit: cancel writes nothing, explicit correction and original shown after process restart, original M02 receipt and one M01 fact preserved",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
