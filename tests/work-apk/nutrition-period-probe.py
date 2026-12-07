#!/usr/bin/env python3
"""Exact owner-only totals on disposable Android; no real data or calculation module."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
FIXTURE="org.glukopapa.v4.lite.fixture.transfer"

def select_period(label):
    # AlertDialog places text in a non-clickable child of a clickable list row.
    node=u.node(u.CORE,label,True)
    a,b,c,d=map(int,re.findall(r"\d+",node.get("bounds","")))
    if a>=c or b>=d:raise AssertionError("Period row has no visible bounds")
    u.adb("shell","input","tap",str((a+c)//2),str((b+d)//2))


def check_period(label, count, carbs, protein, energy):
    u.click(u.CORE,"Итоги питания")
    select_period(label)
    u.node(u.CORE,"Итоги записанного питания")
    for value in (f"Записей еды: {count}",f"Углеводы: {carbs} г",f"Белки: {protein} г",
                  f"Жиры: неполные данные (нет значения: 1 из {count})",f"Энергия: {energy} ккал"):
        u.node(u.CORE,value)
    u.click(u.CORE,"Закрыть")

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    if any(adb("shell","pm","list","packages",pkg) for pkg in (u.CORE,u.M01,FIXTURE)):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for pkg,name in ((u.CORE,"core.apk"),(FIXTURE,"fixture-transfer.apk")):
            adb("install",str(folder/name));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.node(u.CORE,"Доступ к журналу отключён.")
        out=adb("shell","am","instrument","-w","-e","fixture","GP4NUTRITION",
                FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter")
        if "INSTRUMENTATION_RESULT: result=PASS" not in out or "INSTRUMENTATION_RESULT: snapshot=PASS" not in out:
            raise AssertionError("Fixture did not initialize: "+out)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE,"Подробности записей",True)
        u.click(u.CORE,"Подробности записей")
        check_period("За выбранный день",2,"3.75","0","30")
        check_period("За 7 дней",2,"3.75","0","30")
        check_period("За 30 дней",3,"8","1","60")
        u.click(u.CORE,"Предыдущий день")
        u.click(u.CORE,"Итоги питания")
        select_period("За выбранный день")
        u.node(u.CORE,"Нет записанной еды за этот период.")
        print("PASS exact nutrition across 1/7/30 days, known zero distinct from incompleteness, per-nutrient missing count and empty period shown",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
