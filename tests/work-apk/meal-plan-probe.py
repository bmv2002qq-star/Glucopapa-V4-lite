"""Only plan actions: no write grant to CORE is ever enabled."""
import importlib.util
import pathlib
import sys
import re

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def choose(label):
    hit=u.node(e.PKGS["m02"],label,True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",hit.get("bounds")))
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))


def open_plan():
    u.launch(e.ACTS["m02"]);e.tap("m02","План еды")


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    roles=["core","m01","m02"]
    if any(adb("shell","pm","list","packages",e.PKGS[r]) for r in roles):
        raise RuntimeError("Refusing to replace existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in roles: adb("install",str(folder/(role+".apk")));installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"]);e.tap("core","Создать локальный профиль");e.tap("core","Разрешить журнал")
        open_plan();e.expect("m02","План пуст.")
        e.tap("m02","Добавить в план")
        e.enter("m02","Название в плане","PlanItem")
        e.enter("m02","Количество в плане","40")
        e.tap("m02","Единица плана");choose("Граммы")
        e.tap("m02","Сохранить в план")
        e.expect("m02","PlanItem · 40 г")
        adb("shell","am","force-stop",e.PKGS["m02"])
        open_plan();e.expect("m02","PlanItem · 40 г")
        e.journal("Нет записей за этот день.")
        open_plan();e.tap("m02","PlanItem · 40 г")
        e.tap("m02","Убрать из плана");e.expect("m02","План пуст.")
        e.journal("Нет записей за этот день.")
        print("PASS empty plan, explicit addition, restart and removal, no journal write or writing grant",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for p in reversed(installed):
            adb("uninstall",p,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
