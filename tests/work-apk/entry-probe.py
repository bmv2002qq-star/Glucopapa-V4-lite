#!/usr/bin/env python3
"""Manually enter invented values in clean WORK-shaped APKs on a disposable Android 16."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
ui=importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)
PKGS={"core":ui.CORE,"m01":ui.M01,"m02":"org.glukopapa.v4.lite.m02","m03":"org.glukopapa.v4.lite.m03"}
ACTS={"core":ui.CORE_ACTIVITY,"m01":ui.M01_ACTIVITY,
      "m02":PKGS["m02"]+"/org.glukopapa.v4.lite.working.WorkMealEntryActivity",
      "m03":PKGS["m03"]+"/org.glukopapa.v4.lite.working.WorkInjectionEntryActivity"}


def tap(role, label):
    ui.click(PKGS[role],label)


def expect(role, label):
    ui.node(PKGS[role],label)


def enter(role,label,value):
    tap(role,label)
    ui.adb("shell","input","text",value)
    expect(role,value)
    state=ui.adb("shell","dumpsys","input_method",check=False)
    if "mInputShown=true" in state or "mIsInputViewShown=true" in state:
        ui.adb("shell","input","keyevent","4")


def write_form(role,title,amount,selector,expected="Предложение отправлено. Откройте CORE и подтвердите факт."):
    ui.launch(ACTS[role])
    expect(role,"Подтверждение проходит в CORE.")
    enter(role,"Поле названия",title)
    enter(role,"Поле количества",amount)
    tap(role,"Выбор единицы или типа")
    selected=ui.node(PKGS[role],selector,True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",selected.get("bounds")))
    ui.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    tap(role,"Сейчас")
    tap(role,"Отправить на подтверждение")
    expect(role,expected)


def approve():
    ui.launch(ACTS["core"])
    tap("core","Проверить предложение")
    expect("core","Подтвердить запись")
    tap("core","Сохранить факт")
    expect("core","Факт сохранён.")


def receipt(role):
    ui.launch(ACTS[role])
    tap(role,"Проверить квитанцию")
    expect(role,"Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале.")


def journal(label):
    ui.launch(ACTS["m01"])
    expect("m01",label)


def main(out):
    adb=ui.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires a disposable Android 16")
    if any(adb("shell","pm","list","packages",p) for p in PKGS.values()):
        raise RuntimeError("Refusing to replace existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for role,pkg in PKGS.items():
            adb("install",str(out/(role+".apk")));installed.append(pkg)
        ui.launch(ACTS["core"])
        tap("core","Создать локальный профиль")
        tap("core","Разрешить журнал")
        tap("core","Разрешить предложения еды")
        tap("core","Разрешить предложения инъекций")
        journal("Нет записей за этот день.")
        write_form("m02","FixtureMeal","5","Граммы")
        adb("shell","am","force-stop",PKGS["m02"])
        ui.launch(ACTS["m02"])
        expect("m02","Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        print("PASS encrypted draft survives restart; blank journal before owner approval",flush=True)
        journal("Нет записей за этот день.")
        approve()
        receipt("m02")
        journal("Показано записей: 1")
        print("PASS M02 owner review, receipt and exactly one journal record",flush=True)
        write_form("m03","FixtureInjection","1","Быстрый")
        approve()
        receipt("m03")
        journal("Показано записей: 2")
        print("PASS M03 native entry, separate permission, own receipt and second record",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",ui.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
