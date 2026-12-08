#!/usr/bin/env python3
"""Real Android provider calls with independently signed disposable simulated packages."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
SIM="com.eveningoutpost.dexdrip"

def traces():
    logs=u.adb("logcat","-d","-s","GP4_SIM_READ:I","*:S")
    return logs.count("one display read")

def begin():
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Состояние источника xDrip")
    u.click(u.CORE,"Проверить источник")

def main(folder, expiry_only=False, no_display_row=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell","pm","list","packages",p) for p in (u.CORE,SIM)):
        raise RuntimeError("Refusing to touch installed CORE or xDrip")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("install",str(folder/"core.apk"));installed.append(u.CORE)
        start=traces()
        if no_display_row:
            adb("install",str(folder/"sim-trusted.apk"));installed.append(SIM)
            begin()
            u.node(u.CORE,"xDrip не вернул показание. Причина не подтверждена. История не проверена.")
            if traces()!=start+1:
                raise AssertionError("Empty response triggered retries or a second query")
            dump=adb("shell","cat",u.DUMP)
            if any(value in dump for value in ("123.5","123,5","0 mg/dL","0 ммоль/л")):
                raise AssertionError("An empty reply invented a value")
            print("PASS xDrip returned no display row; no value, history claim or automatic retry",flush=True)
            return
        if expiry_only:
            adb("install",str(folder/"sim-trusted.apk"));installed.append(SIM)
            begin()
            recent="xDrip вернул недавнее показание. История не проверена."
            expired="Проверка устарела. Проверьте источник снова."
            for expected in (start+1,start+2):
                u.node(u.CORE,recent)
                u.node(u.CORE,expired)
                if traces()!=expected:raise AssertionError("Expiry unexpectedly reread provider")
                if expected==start+1:u.click(u.CORE,"Проверить источник")
            print("PASS recent check expires twice; only explicit actions read the local provider",flush=True)
            return
        begin();u.node(u.CORE,"Провайдер xDrip не найден.")
        if traces()!=start:raise AssertionError("No-source check made a display read")
        adb("install",str(folder/"sim-trusted.apk"));installed.append(SIM)
        begin();u.node(u.CORE,"xDrip вернул недавнее показание. История не проверена.")
        if traces()!=start+1:raise AssertionError("Matching identity did not make exactly one read")
        dump=adb("shell","cat",u.DUMP)
        if any(value in dump for value in ("123.5","123,5")):
            raise AssertionError("Synthetic value unexpectedly shown")
        adb("uninstall",SIM);installed.remove(SIM)
        adb("install",str(folder/"sim-other-name.apk"));installed.append(SIM)
        begin();u.node(u.CORE,"Версия или подпись xDrip не совпадает. Чтение запрещено.")
        if traces()!=start+1:raise AssertionError("A different release name with the same code and certificate was queried")
        print("PASS different release name with same package, code, and certificate makes no query",flush=True)
        adb("uninstall",SIM);installed.remove(SIM)
        adb("install",str(folder/"sim-foreign.apk"));installed.append(SIM)
        begin();u.node(u.CORE,"Версия или подпись xDrip не совпадает. Чтение запрещено.")
        if traces()!=start+1:raise AssertionError("Untrusted provider was queried")
        print("PASS pinned Android provider was read once; absent and different signer never queried; no value or history exposed",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]), sys.argv[2:]==["--expiry-only"], sys.argv[2:]==["--no-display-row"])
