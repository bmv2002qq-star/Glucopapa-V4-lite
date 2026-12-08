"""Verify one plan-derived actual meal correction on a clean functional CORE."""
import importlib.util
import pathlib
import sys

s=importlib.util.spec_from_file_location("plan",pathlib.Path(__file__).with_name("plan-single-fact-probe.py"))
p=importlib.util.module_from_spec(s);s.loader.exec_module(p)
e=p.e
u=p.u


def check_cut(adb,facts,corrections,settings):
    u.click(u.CORE,"Ручные настройки")
    u.node(u.CORE,f"Срез учёта: факты {facts} · поправки {corrections} · настройки {settings}. CGM в этот срез не входит.")


def main(out,cut=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",e.PKGS[m]) for m in ("core","m01","m02")):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        # ADB supplies input on the disposable emulator; keep the soft IME out of the way.
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for role in ("core","m01","m02"):
            artifact=out/("functional/core.apk" if role=="core" else role+".apk")
            if "Success" not in adb("install",str(artifact)):
                raise RuntimeError("Install not confirmed: "+role)
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал");e.tap("core","Разрешить предложения еды")
        u.node(u.CORE,"Техническая схема журнала: 2")
        p.open_plan();e.expect("m02","План пуст.")
        e.tap("m02","Добавить в план")
        e.enter("m02","Название в плане","PlanItem")
        e.enter("m02","Количество в плане","7")
        e.tap("m02","Единица плана");p.choose("Граммы")
        e.tap("m02","Сохранить в план")
        e.expect("m02","PlanItem · 7 г")
        e.tap("m02","PlanItem · 7 г")
        e.tap("m02","Взять название из плана")
        e.expect("m02","Из плана взяты только название и единица. Укажите съеденное количество и время.")
        e.enter("m02","Поле количества","3")
        e.tap("m02","Сейчас")
        e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve();e.receipt("m02")
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY);u.node(u.CORE,"Техническая схема журнала: 2")
        if cut:
            check_cut(adb,1,0,0)
            e.enter("core","УК, г/ЕД","1.25")
            u.click(u.CORE,"Сохранить")
            u.node(u.CORE,"Срез изменился. Откройте экран снова для проверки версий.")
            u.click(u.CORE,"Закрыть")
            check_cut(adb,1,0,1)
            u.click(u.CORE,"Закрыть")
        u.click(u.CORE,"Журнал: поправки")
        u.node(u.CORE,"Еда · №1");u.node(u.CORE,"Исходная порция: 3 г")
        e.enter("core","Уточнённая порция","5");u.click(u.CORE,"Проверить поправку")
        u.node(u.CORE,"Было: 3 г. Станет: 5 г. Исходная запись останется в истории.")
        u.click(u.CORE,"Сохранить поправку")
        u.node(u.CORE,"Поправка сохранена.")
        summary="Исходная порция: 3 г\nИсправленная порция: 5 г"
        u.node(u.CORE,summary)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        if cut:
            check_cut(adb,1,1,1)
            if u.node(u.CORE,"УК, г/ЕД").get("text")!="1.25":
                raise AssertionError("Snapshot hid or changed the note after an accounting correction")
            print("PASS CORE accounting cut follows distinct revisions: fact 1, note 1, correction 1; no CGM",flush=True)
            return
        u.click(u.CORE,"Журнал: поправки");u.node(u.CORE,summary)
        assert u.node(u.CORE,"Проверить поправку").get("enabled")=="false"
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.receipt("m02")
        # An authenticated receipt does not close the locally retained attempt.
        # Finish it via the public UI before navigating to the saved plan.
        e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        p.open_plan();e.expect("m02","PlanItem · 7 г")
        e.journal("Показано записей: 1")
        print("PASS TC-PLATE clean functional CORE: plan 7 g unchanged, original 3 g and corrected 5 g after restart, original attempt receipt found, one journal entry",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","7",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    if sys.argv[2:] not in ([],["--accounting-cut"]):
        raise SystemExit("Unrecognized probe mode")
    main(pathlib.Path(sys.argv[1]),cut="--accounting-cut" in sys.argv[2:])
