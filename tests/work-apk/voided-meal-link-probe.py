"""Refuse a new injection link to an already voided meal in functional CORE."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("linked", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
u,e = link.u,link.e


def corrections():
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    e.tap("core","Журнал: поправки")


def select(label):
    e.tap("core","Выбрать запись для поправки")
    row=u.node(u.CORE,label,True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",row.get("bounds","")))
    if x1>=x2 or y1>=y2:
        raise AssertionError("No valid selection bounds")
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Needs disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing packages")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for role,pkg in e.PKGS.items():
            if "Success" not in adb("install",str(folder/("functional/core.apk" if role=="core" else role+".apk"))):
                raise RuntimeError("Installation not confirmed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды","Разрешить предложения инъекций"):
            e.tap("core",label)
        e.write_form("m02","FixtureVoidLink","7","Граммы")
        e.approve()
        e.tap("core","Подробности записей");e.tap("core",link.detail_button("Еда · "))
        code=link.exact_meal_code()
        e.tap("core","Закрыть")
        corrections()
        e.expect("core","Исходная порция: 7 г")
        e.tap("core","Аннулировать запись еды");e.tap("core","Аннулировать")
        e.expect("core","Запись еды аннулирована.")
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.expect("core","Проверить предложение")
        link.fill_shot(code)
        e.expect("core","Инъекция не записана: связанная запись еды недоступна. Проверьте Журнал.")
        u.launch(e.ACTS["m03"])
        e.tap("m03","Проверить квитанцию")
        e.expect("m03","Квитанции пока нет. Это не подтверждает отсутствие записи.")
        e.journal("Нет записей за этот день.")

        u.launch(e.ACTS["m03"])
        e.tap("m03","Закрыть попытку");e.tap("m03","Закрыть")
        e.expect("m03","Локальная попытка закрыта.")
        adb("shell","am","force-stop",e.PKGS["m03"])
        e.write_form("m03","FixtureUnlinked","2","Быстрый")
        e.approve();e.receipt("m03")
        e.journal("Показано записей: 1")
        print("PASS voided meal cannot gain a new link; only explicit unlinked fact and receipt saved",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
