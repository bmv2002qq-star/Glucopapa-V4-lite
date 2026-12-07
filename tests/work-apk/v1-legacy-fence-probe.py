#!/usr/bin/env python3
"""Ordinary V1 apps, test-only restore trigger, real Binder request from the old module."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("exact",pathlib.Path(__file__).with_name("injection-input-probe.py"))
exact=importlib.util.module_from_spec(spec)
spec.loader.exec_module(exact)
e,u=exact.e,exact.u
RESTORE_FIXTURE="org.glukopapa.v4.lite.fixture.transfer"

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    packages=(u.CORE,u.M01,e.PKGS["m03"],exact.DRIVER,RESTORE_FIXTURE)
    if any(adb("shell","pm","list","packages",p) for p in packages):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for pkg,apk in zip(packages,("core.apk","m01.apk","m03.apk","fixture-input-driver.apk","fixture-transfer.apk")):
            adb("install",str(folder/apk));installed.append(pkg)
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
        e.tap("m03","Отправить на подтверждение")
        e.expect("m03","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Нет записей за этот день.")
        adb("shell","am","force-stop",u.CORE)
        out=adb("shell","am","instrument","-w","-e","fixture","GP4LEGACYV1",
            RESTORE_FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter")
        if "INSTRUMENTATION_RESULT: result=PASS" not in out or "INSTRUMENTATION_RESULT: v1restore=PASS" not in out:
            raise AssertionError("V1 recovery fixture failed: "+out)
        for role in ("m03","core"):
            adb("shell","am","force-stop",e.PKGS[role])
        u.launch(e.ACTS["core"])
        e.expect("core","Отключить предложения инъекций")
        u.launch(e.ACTS["m03"])
        e.expect("m03","Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        e.tap("m03","Проверить квитанцию");e.expect("m03","CORE не разрешил сверку квитанции.")
        e.tap("m03","Повторить тот же запрос");e.expect("m03","Нет разрешения в CORE или подпись не совпадает.")
        u.launch(e.ACTS["core"])
        e.tap("core","Проверить предложение");e.expect("core","Нет предложения для подтверждения.")
        e.journal("Показано записей: 1")
        print("PASS after a real V1 restore, a still-enabled legacy module cannot restage an old draft or access its receipt; journal still shows the restored row",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
