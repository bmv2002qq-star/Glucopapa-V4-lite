#!/usr/bin/env python3
"""Keep pre-upgrade committed receipts readable without replaying a legacy draft."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("exact",pathlib.Path(__file__).with_name("injection-input-probe.py"))
exact=importlib.util.module_from_spec(spec)
spec.loader.exec_module(exact)
e,u=exact.e,exact.u
RESTORE_FIXTURE="org.glukopapa.v4.lite.fixture.transfer"

def stage_entry():
    adb=u.adb
    e.tap("m03","Выбор единицы или типа")
    selected=u.node(e.PKGS["m03"],"Быстрый",True)
    a,b,c,d=map(int,re.findall(r"\d+",selected.get("bounds")))
    adb("shell","input","tap",str((a+c)//2),str((b+d)//2))
    e.expect("m03","Быстрый");e.tap("m03","Сейчас")
    exact.set_native_field("name");exact.set_native_field("comma")
    e.tap("m03","Отправить на подтверждение")
    e.expect("m03","Предложение отправлено. Откройте CORE и подтвердите факт.")

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    packages=(u.CORE,u.M01,e.PKGS["m03"],exact.DRIVER)
    if any(adb("shell","pm","list","packages",p) for p in packages):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for pkg,apk in zip(packages,("v1bound/core.apk","m01.apk","m03.apk","fixture-input-driver.apk")):
            adb("install",str(folder/apk));installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения инъекций")
        u.launch(e.ACTS["m03"]);e.expect("m03","Подтверждение проходит в CORE.")
        stage_entry()
        e.approve()
        e.journal("Показано записей: 1")
        if "Success" not in adb("install","-r",str(folder/"v1bound/m03.apk")):
            raise AssertionError("Same-certificate module replacement failed")
        u.launch(e.ACTS["m03"])
        e.expect("m03","Старая попытка: доступна только проверка квитанции.")
        if u.node(e.PKGS["m03"],"Старый запрос нельзя повторить").get("enabled")!="false":
            raise AssertionError("Legacy request unexpectedly actionable")
        e.tap("m03","Проверить квитанцию")
        e.expect("m03","Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале.")
        u.launch(e.ACTS["core"]);e.tap("core","Проверить предложение")
        e.expect("core","Нет предложения для подтверждения.")
        e.journal("Показано записей: 1")
        print("PASS same-signer upgrade retained legacy receipt read-only; the old request cannot be submitted and no duplicate appeared",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
