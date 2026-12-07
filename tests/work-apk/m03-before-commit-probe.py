#!/usr/bin/env python3
"""The same encrypted request may be resumed after process stop, never an extra fact."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("exact",pathlib.Path(__file__).with_name("injection-input-probe.py"))
exact=importlib.util.module_from_spec(spec)
spec.loader.exec_module(exact)
e,u=exact.e,exact.u
STAGED="Предложение отправлено. Откройте CORE и подтвердите факт."
PENDING="Есть незакрытая попытка. Проверьте квитанцию или повторите отправку."
RECEIPT="Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале."


def resume_module():
    u.launch(e.ACTS["m03"])
    e.expect("m03",PENDING)


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    if any(adb("shell","pm","list","packages",p) for p in (*e.PKGS.values(),exact.DRIVER)):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        adb("install",str(folder/"fixture-input-driver.apk"));installed.append(exact.DRIVER)
        for role in ("core","m01","m03"):
            pkg=e.PKGS[role];adb("install",str(folder/(role+".apk")));installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения инъекций")
        u.launch(e.ACTS["m03"]);e.expect("m03","Подтверждение проходит в CORE.")
        e.tap("m03","Выбор единицы или типа")
        selected=u.node(e.PKGS["m03"],"Быстрый",True)
        a,b,c,d=map(int,re.findall(r"\d+",selected.get("bounds")))
        adb("shell","input","tap",str((a+c)//2),str((b+d)//2))
        e.expect("m03","Быстрый");e.tap("m03","Сейчас")
        exact.set_native_field("name");exact.set_native_field("comma")
        e.tap("m03","Отправить на подтверждение");e.expect("m03",STAGED)
        u.launch(e.ACTS["core"]);e.tap("core","Проверить предложение")
        e.expect("core","Подтвердить запись")
        # Deliberately interrupt an open native review before the owner has approved anything.
        adb("shell","am","force-stop",e.PKGS["core"])
        adb("shell","am","force-stop",e.PKGS["m03"])
        u.launch(e.ACTS["core"]);e.tap("core","Проверить предложение")
        e.expect("core","Нет предложения для подтверждения.")
        e.journal("Нет записей за этот день.")
        resume_module();e.tap("m03","Проверить квитанцию")
        e.expect("m03","Квитанции пока нет. Это не подтверждает отсутствие записи.")
        e.tap("m03","Повторить тот же запрос");e.expect("m03",STAGED)
        e.journal("Нет записей за этот день.")
        e.approve()
        print("PASS interrupted review made no entry; manual resubmission required a fresh explicit confirmation",flush=True)
        for role in ("core","m03"):
            adb("shell","am","force-stop",e.PKGS[role])
        u.launch(e.ACTS["core"])
        resume_module();e.tap("m03","Проверить квитанцию");e.expect("m03",RECEIPT)
        # Reopening the review makes a new confirmation timestamp. The same request ID must
        # reject a different confirmation, preserving its original receipt and one ledger row.
        e.tap("m03","Повторить тот же запрос");e.expect("m03",STAGED)
        u.launch(e.ACTS["core"]);e.tap("core","Проверить предложение")
        e.expect("core","Подтвердить запись");e.tap("core","Сохранить факт")
        e.expect("core","Факт не сохранён.")
        e.receipt("m03")
        e.journal("Показано записей: 1")
        print("PASS confirmed operation reconciles after stop; changed confirmation with the same request ID is refused without a duplicate",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
