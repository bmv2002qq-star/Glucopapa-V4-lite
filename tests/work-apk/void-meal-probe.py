"""One owner-confirmed, unlinked food entry voided; original kept in owner history."""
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
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,pkg in e.PKGS.items():
            if "Success" not in adb("install",str(folder/("functional/core.apk" if role=="core" else role+".apk"))):
                raise RuntimeError("Installation not confirmed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды","Разрешить предложения инъекций"):
            e.tap("core",label)
        e.write_form("m02","FixtureLinkedMeal","42","Граммы");e.approve()
        e.tap("core","Подробности записей");e.tap("core",link.detail_button("Еда · "))
        linked=link.exact_meal_code()
        e.tap("core","Закрыть")
        # Launching into the existing CORE task can keep the journal on top.
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.expect("core","Проверить предложение")
        u.launch(e.ACTS["m02"]);e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.write_form("m02","FixtureDuplicateMeal","63","Граммы");e.approve()
        link.fill_shot(linked);e.expect("core","Факт сохранён.")
        e.journal("Показано записей: 3")
        corrections()
        select("Еда · №1");e.tap("core","Аннулировать запись еды")
        e.expect("core","Нельзя аннулировать запись еды, связанную с инъекцией.")
        select("Еда · №2");e.expect("core","Исходная порция: 63 г")
        e.tap("core","Аннулировать запись еды");e.expect("core","Аннулировать запись еды?")
        e.tap("core","Отмена");e.expect("core","Запись не изменена.")
        e.journal("Показано записей: 3")
        corrections();select("Еда · №2")
        e.tap("core","Аннулировать запись еды");e.tap("core","Аннулировать")
        e.expect("core","Запись еды аннулирована.")
        e.journal("Показано записей: 2")
        corrections();select("Еда · №2")
        e.expect("core","Исходная порция: 63 г\nЗапись отменена; оригинал сохранён.")
        e.receipt("m02")
        e.journal("Показано записей: 2")
        print("PASS meal void preserves original and receipt, excludes one row only, cancel and linked denial preserve facts",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
