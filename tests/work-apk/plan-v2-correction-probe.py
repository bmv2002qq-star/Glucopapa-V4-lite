"""A plan-derived actual meal may be corrected without changing the saved plan."""
import importlib.util
import pathlib
import sys

s=importlib.util.spec_from_file_location("plan",pathlib.Path(__file__).with_name("plan-single-fact-probe.py"))
p=importlib.util.module_from_spec(s);s.loader.exec_module(p)
e=p.e
u=p.u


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
        p.open_plan();e.expect("m02","План пуст.")
        e.tap("m02","Добавить в план")
        e.enter("m02","Название в плане","PlanItem")
        e.enter("m02","Количество в плане","40")
        e.tap("m02","Единица плана");p.choose("Граммы")
        e.tap("m02","Сохранить в план")
        e.expect("m02","PlanItem · 40 г")
        e.tap("m02","PlanItem · 40 г")
        e.tap("m02","Взять название из плана")
        e.expect("m02","Из плана взяты только название и единица. Укажите съеденное количество и время.")
        e.enter("m02","Поле количества","17")
        e.tap("m02","Сейчас")
        e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve();e.receipt("m02")
        adb("install","-r",str(out/"v2/core.apk"))
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY);u.node(u.CORE,"Испытательная схема журнала: 2")
        u.click(u.CORE,"Журнал V2: поправки")
        u.node(u.CORE,"Еда · №1");u.node(u.CORE,"Исходная порция: 17 г")
        e.enter("core","Уточнённая порция","19");u.click(u.CORE,"Проверить поправку")
        u.node(u.CORE,"Было: 17 г. Станет: 19 г. Исходная запись останется в истории.")
        u.click(u.CORE,"Сохранить поправку")
        u.node(u.CORE,"Поправка сохранена.")
        summary="Исходная порция: 17 г\nИсправленная порция: 19 г"
        u.node(u.CORE,summary)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Журнал V2: поправки");u.node(u.CORE,summary)
        assert u.node(u.CORE,"Проверить поправку").get("enabled")=="false"
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.receipt("m02")
        adb("shell","am","force-stop",e.PKGS["m02"])
        p.open_plan();e.expect("m02","PlanItem · 40 г")
        e.journal("Показано записей: 1")
        print("PASS TC-PLATE isolated V2: plan 40 g unchanged, original 17 g and corrected 19 g after restart, original attempt receipt found, one journal entry",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
