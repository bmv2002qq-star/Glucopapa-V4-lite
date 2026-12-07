"""A plan-derived, explicitly entered actual meal survives retry without a duplicate."""
import importlib.util
import pathlib
import sys
import re

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui
dspec=importlib.util.spec_from_file_location("details",pathlib.Path(__file__).with_name("meal-detail-totals-probe.py"))
details=importlib.util.module_from_spec(dspec);dspec.loader.exec_module(details)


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
        e.tap("core","Разрешить предложения еды")
        open_plan();e.expect("m02","План пуст.")
        e.tap("m02","Добавить в план")
        e.enter("m02","Название в плане","PlanItem")
        e.enter("m02","Количество в плане","40")
        e.tap("m02","Единица плана");choose("Граммы")
        e.tap("m02","Сохранить в план")
        e.expect("m02","PlanItem · 40 г")
        e.tap("m02","PlanItem · 40 г")
        e.tap("m02","Взять название из плана")
        e.expect("m02","Из плана взяты только название и единица. Укажите съеденное количество и время.")
        e.enter("m02","Поле количества","17")
        e.tap("m02","Сейчас")
        e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        u.launch(e.ACTS["m02"])
        e.expect("m02","Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        e.tap("m02","Повторить тот же запрос")
        e.expect("m02","CORE уже показывает предложение. Проверьте его в CORE.")
        e.journal("Нет записей за этот день.")
        e.approve()
        e.receipt("m02")
        u.launch(e.ACTS["m02"])
        e.tap("m02","Повторить тот же запрос")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        u.launch(e.ACTS["core"])
        e.tap("core","Проверить предложение")
        e.tap("core","Сохранить факт")
        e.expect("core","Факт не сохранён.")
        e.receipt("m02")
        e.journal("Показано записей: 1")
        u.launch(e.ACTS["core"]);e.tap("core","Подробности записей")
        e.tap("core",details.current_meal_button())
        e.expect("core","Продукт: PlanItem")
        e.expect("core","Записанная порция: 17 г")
        for label in ("Всего углеводов","Всего белков","Всего жиров","Всего энергии"):
            e.expect("core",label+": не указано")
        open_plan();e.expect("m02","PlanItem · 40 г")
        print("PASS M02 plan remained 40 g, confirmed actual 17 g with unknown nutrients; retry before and after commit created no duplicates",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for p in reversed(installed):
            adb("uninstall",p,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
