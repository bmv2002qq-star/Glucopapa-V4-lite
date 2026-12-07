#!/usr/bin/env python3
"""A same-signer M03 package replacement must keep one committed receipt and journal fact."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("exact",pathlib.Path(__file__).with_name("injection-input-probe.py"))
exact=importlib.util.module_from_spec(spec)
spec.loader.exec_module(exact)
e,u=exact.e,exact.u


def identity(pkg):
    info=u.adb("shell","dumpsys","package",pkg)
    v=re.search(r"\bversionCode=(\d+)",info)
    t=re.search(r"\blastUpdateTime=([^\n]+)",info)
    if not v or not t:raise AssertionError("Package version or update time unavailable")
    return (int(v.group(1)),t.group(1).strip())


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
        for role,pkg in e.PKGS.items():
            adb("install",str(folder/(role+".apk")));installed.append(pkg)
        previous={role:identity(pkg) for role,pkg in e.PKGS.items()}
        if any(x[0]!=1 for x in previous.values()):raise AssertionError("Unexpected initial package version")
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
        e.approve()
        e.journal("Показано записей: 1")
        # The attempt remains locally retained and the receipt has not been looked up yet.
        installed_upgrade=adb("install","-r",str(folder/"upgrade/m03.apk"))
        if "Success" not in installed_upgrade:raise AssertionError("Module update not installed")
        current={role:identity(pkg) for role,pkg in e.PKGS.items()}
        if current["m03"][0]!=2 or any(current[k]!=previous[k] for k in ("core","m01","m02")):
            raise AssertionError("Unexpected replacement or changed peer APK")
        adb("shell","am","force-stop",e.PKGS["core"])
        u.launch(e.ACTS["m03"])
        e.expect("m03","Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        e.tap("m03","Проверить квитанцию")
        e.expect("m03","Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале.")
        e.journal("Показано записей: 1")
        print("PASS same-signer M03 v1-to-v2 keeps durable attempt, original receipt and exactly one journal row; CORE/M01/M02 untouched",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
