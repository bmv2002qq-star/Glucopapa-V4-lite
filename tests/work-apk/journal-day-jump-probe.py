#!/usr/bin/env python3
"""Private CORE calendar and jump to current day; clean Android 16 only."""
import datetime as dt
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    if adb("shell","pm","list","packages",u.CORE):
        raise RuntimeError("Refusing existing apps")
    installed=False
    try:
        adb("shell","input","keyevent","82")
        adb("install",str(folder/"core.apk"));installed=True
        current=dt.date.fromisoformat(adb("shell","date","+%F"))
        old=current-dt.timedelta(days=2)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Подробности записей")
        u.node(u.CORE,f"{current} · За этот день нет записей.")
        for i in (1,2):
            u.click(u.CORE,"Предыдущий день")
            day=current-dt.timedelta(days=i)
            u.node(u.CORE,f"{day} · За этот день нет записей.")
        u.click(u.CORE,"Выбрать дату")
        u.click(u.CORE,"Отмена")
        u.node(u.CORE,f"{old} · За этот день нет записей.")
        u.click(u.CORE,"Сегодня")
        u.node(u.CORE,f"{current} · За этот день нет записей.")
        if u.node(u.CORE,"Следующий день").get("enabled")!="false":
            raise AssertionError("Future date traversal became enabled")
        print("PASS private journal can jump back to today, calendar cancel leaves the date unchanged, future day navigation stays disabled",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        if installed:adb("uninstall",u.CORE,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
