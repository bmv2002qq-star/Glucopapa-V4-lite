"""Update only CORE (same temporary signer) on Android 16; preserve installed modules and data."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def identity(pkg):
    text=u.adb("shell","dumpsys","package",pkg)
    v=re.search(r"\bversionCode=(\d+)",text)
    t=re.search(r"lastUpdateTime=(.+)",text)
    assert v and t,pkg
    return v.group(1),t.group(1).strip()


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
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал");e.tap("core","Разрешить предложения еды");e.tap("core","Разрешить предложения инъекций")
        e.write_form("m02","FixtureBeforeCoreMigration","51","Граммы");e.approve()
        e.journal("Показано записей: 1")
        before={pkg:identity(pkg) for pkg in installed}
        assert all(v[0]=="1" for v in before.values())
        adb("shell","am","force-stop",u.M01)
        adb("shell","am","force-stop",u.CORE)
        adb("install","-r",str(path/"v2/core.apk"))
        assert identity(u.CORE)[0]=="2"
        for role,pkg in e.PKGS.items():
            if role!="core":assert identity(pkg)==before[pkg],role
        u.launch(u.CORE_ACTIVITY)
        e.expect("core","Испытательная схема журнала: 2")
        e.expect("core","Доступ к журналу разрешён.")
        e.receipt("m02")
        e.journal("Показано записей: 1")
        e.write_form("m03","FixtureAfterCoreMigration","1","Быстрый");e.approve();e.receipt("m03")
        adb("shell","am","force-stop",u.M01);adb("shell","am","force-stop",u.CORE)
        e.journal("Показано записей: 2")
        print("PASS same-signer CORE-only V1-to-V2 upgrade; all other APKs unchanged; old fact/receipt/grant preserved and new fact/receipt work",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","50",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
