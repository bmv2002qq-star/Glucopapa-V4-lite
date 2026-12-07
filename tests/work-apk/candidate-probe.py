"""Single combined UI smoke for an exact temporary-key bundle on disposable Android 16."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def main(path):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,pkg in e.PKGS.items():
            adb("install",str(path/(role+".apk")));installed.append(pkg)
        u.launch(e.ACTS["core"]);e.tap("core","Создать локальный профиль")
        e.expect("core","Доступ к журналу отключён.")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения еды")
        e.tap("core","Разрешить предложения инъекций")
        e.journal("Нет записей за этот день.")
        e.write_form("m02","FixtureBundleMeal","42","Граммы");e.approve();e.receipt("m02")
        e.write_form("m03","FixtureBundleInjection","1","Быстрый");e.approve();e.receipt("m03")
        for pkg in (u.CORE,u.M01):adb("shell","am","force-stop",pkg)
        e.journal("Показано записей: 2")
        adb("shell","am","force-stop",u.M01)
        u.launch(e.ACTS["core"]);e.tap("core","Отключить журнал")
        e.expect("core","Доступ к журналу отключён.")
        u.launch(e.ACTS["m01"])
        e.expect("m01","Нет доступа к журналу.")
        print("PASS exact four-APK technical bundle: empty journal, two facts and separate receipts; persisted after restart; revoked access denied",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
