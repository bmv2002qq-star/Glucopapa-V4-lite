#!/usr/bin/env python3
"""Verify the separate journal APK's own date limit and period on disposable Android 16."""
import datetime as dt
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)

def main(folder):
    adb=u.adb
    if (adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36"
        or any(adb("shell","pm","list","packages",p) for p in (u.CORE,u.M01))):
        raise RuntimeError("Requires a clean disposable Android 16")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for pkg,name in ((u.CORE,"core"),(u.M01,"m01")):
            adb("install",str(folder/(name+".apk")));installed.append(pkg)
        current=dt.date.fromisoformat(adb("shell","date","+%F"))
        def heading(last):
            first=last-dt.timedelta(days=6)
            return f"Журнал · {first} – {last}"
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал")
        u.click(u.CORE,"Открыть журнал")
        u.click(u.M01,"7 дней")
        u.node(u.M01,heading(current))
        old=current-dt.timedelta(days=1)
        u.click(u.M01,"Предыдущий день")
        u.node(u.M01,heading(old))
        u.click(u.M01,"Дата")
        u.click(u.M01,"Отмена")
        u.node(u.M01,heading(old))
        u.click(u.M01,"Сегодня")
        u.node(u.M01,heading(current))
        if u.node(u.M01,"Следующий день").get("enabled")!="false":
            raise AssertionError("Tomorrow navigation enabled")
        u.node(u.M01,"Нет записей за этот период.")
        print("PASS separate M01 returns to today without changing its seven-day period; calendar cancel and future-date fence verified",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","35",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
