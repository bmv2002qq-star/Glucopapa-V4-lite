#!/usr/bin/env python3
"""A visual M01 filter does not change the ledger or imply a complete history."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
FIXTURE="org.glukopapa.v4.lite.fixture.transfer"
INSTRUMENT=FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter"
ROW=re.compile(r"(?:\d{4}-\d{2}-\d{2} · )?\d{2}:\d{2}:\d{2} · (Еда|Инъекция)")


def expect_rows(types):
    until=time.monotonic()+22
    actual=[]
    while time.monotonic()<until:
        u.adb("shell","rm","-f",u.DUMP,check=False)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            actual=[m.group(1) for n in root.iter("node") if n.get("package")==u.M01
                    and (m:=ROW.fullmatch(n.get("text","")))]
            if sorted(actual)==sorted(types):return
        except ElementTree.ParseError:pass
        time.sleep(.2)
    raise AssertionError("Expected selected types "+str(types)+" but saw "+str(actual))


def main(folder):
    adb=u.adb
    packages=[u.CORE,u.M01,FIXTURE]
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    if any(adb("shell","pm","list","packages",pkg) for pkg in packages):
        raise RuntimeError("Refusing existing app")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for pkg,name in zip(packages,("core.apk","m01.apk","fixture-transfer.apk")):
            adb("install",str(folder/name));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.node(u.CORE,"Доступ к журналу отключён.")
        u.click(u.CORE,"Разрешить журнал")
        u.node(u.CORE,"Доступ к журналу разрешён.")
        output=adb("shell","am","instrument","-w","-e","fixture","GP4TRANSFER",INSTRUMENT)
        if "INSTRUMENTATION_RESULT: result=PASS" not in output:
            raise AssertionError("Local disposable facts were not created: "+output)
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01,"Показано записей: 2");expect_rows(["Еда","Инъекция"])
        u.click(u.M01,"Только еда")
        u.node(u.M01,"Подходит записей: 1");expect_rows(["Еда"])
        u.node(u.M01,"Записи еды: 1 · записи инъекций: 1")
        u.click(u.M01,"Только инъекции")
        u.node(u.M01,"Подходит записей: 1");expect_rows(["Инъекция"])
        u.node(u.M01,"Записи еды: 1 · записи инъекций: 1")
        u.click(u.M01,"Предыдущий день")
        u.node(u.M01,"Нет записей выбранного типа.");expect_rows([])
        u.click(u.M01,"Следующий день")
        u.node(u.M01,"Подходит записей: 1");expect_rows(["Инъекция"])
        u.click(u.M01,"Все записи")
        u.node(u.M01,"Показано записей: 2");expect_rows(["Еда","Инъекция"])
        print("PASS M01 filter changes visible rows only, retains full loaded counts and handles an empty day",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
