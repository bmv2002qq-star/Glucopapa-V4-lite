#!/usr/bin/env python3
"""M02 after V1 recovery: a changed owner grant makes a previous draft unusable."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("exact",pathlib.Path(__file__).with_name("injection-input-probe.py"))
exact=importlib.util.module_from_spec(spec)
spec.loader.exec_module(exact)
e,u=exact.e,exact.u
FIXTURE="org.glukopapa.v4.lite.fixture.transfer"
STALE="Попытка больше не действует. Сверьте журнал. Не повторяйте действие."

def stage_meal():
    e.tap("m02","Выбор единицы или типа")
    selected=u.node(e.PKGS["m02"],"Граммы",True)
    a,b,c,d=map(int,re.findall(r"\d+",selected.get("bounds")))
    u.adb("shell","input","tap",str((a+c)//2),str((b+d)//2))
    e.expect("m02","Граммы")
    e.tap("m02","Сейчас")
    exact.set_native_field("meal-name");exact.set_native_field("meal-qty")
    e.tap("m02","Отправить на подтверждение")
    e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    packages=(u.CORE,u.M01,e.PKGS["m02"],exact.DRIVER,FIXTURE)
    if any(adb("shell","pm","list","packages",p) for p in packages):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for pkg,apk in zip(packages,("v1bound/core.apk","m01.apk","v1bound/m02.apk","fixture-input-driver.apk","fixture-transfer.apk")):
            adb("install",str(folder/apk));installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения еды")
        e.expect("core","Отключить предложения еды")
        adb("shell","am","force-stop",u.CORE)
        out=adb("shell","am","instrument","-w","-e","fixture","GP4LEGACYV1",
            FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter")
        if "INSTRUMENTATION_RESULT: result=PASS" not in out or "INSTRUMENTATION_RESULT: v1restore=PASS" not in out:
            raise AssertionError("V1 recovery fixture failed: "+out)
        adb("shell","am","force-stop",u.CORE)
        u.launch(e.ACTS["core"]);e.expect("core","Отключить предложения еды")
        e.journal("Показано записей: 1")
        u.launch(e.ACTS["m02"]);e.expect("m02","Подтверждение проходит в CORE.");stage_meal()
        u.launch(e.ACTS["core"])
        e.tap("core","Отключить предложения еды")
        e.expect("core","Разрешить предложения еды")
        e.tap("core","Разрешить предложения еды")
        e.expect("core","Отключить предложения еды")
        adb("shell","am","force-stop",u.CORE);u.launch(e.ACTS["core"])
        u.launch(e.ACTS["m02"])
        e.tap("m02","Проверить квитанцию");e.expect("m02",STALE)
        if u.node(e.PKGS["m02"],"Попытка недействительна").get("enabled")!="false":
            raise AssertionError("Stale attempt is still actionable")
        e.journal("Показано записей: 1")
        u.launch(e.ACTS["m02"])
        e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        stage_meal()
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 2")
        print("PASS meal draft issued after V1 restore cannot survive owner grant turnover; a newly confirmed meal has one receipt and one new row",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
