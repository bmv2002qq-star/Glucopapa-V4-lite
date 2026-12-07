#!/usr/bin/env python3
"""Targeted catalogue -> eaten portion -> owner review, on a throwaway emulator."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def preview_contains(expected):
    for _ in range(5):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            tree=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            if any(n.get("package")==u.CORE and expected in (n.get("text") or "") for n in tree.iter("node")):
                return
        except ElementTree.ParseError:
            pass
        time.sleep(0.2)
    raise AssertionError("Missing explicit injection class in native preview")


def detail_button(prefix):
    for _ in range(5):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            labels=[n.get("text","") for n in root.iter("node") if n.get("package")==u.CORE and n.get("text","").startswith(prefix)]
            if len(labels)==1:return labels[0]
        except ElementTree.ParseError:
            pass
        time.sleep(0.2)
    raise AssertionError("No single detail button for "+prefix)


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ("core","m03"):
            pkg=e.PKGS[role];adb("install",str(folder/(role+".apk")));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль");e.tap("core","Разрешить предложения инъекций")
        for name,unit,choice,label in (("RecordedRapid","2","Быстрый","быстрый"),("RecordedBasal","3","Базальный","базальный")):
            e.write_form("m03",name,unit,choice)
            u.launch(u.CORE_ACTIVITY);e.tap("core","Проверить предложение")
            e.expect("core","Подтвердить запись")
            preview_contains(name+": "+unit+" ед. (указано вручную)\nТип: "+label)
            e.tap("core","Сохранить факт");e.expect("core","Факт сохранён.")
            e.receipt("m03")
            e.tap("m03","Закрыть попытку");e.tap("m03","Закрыть")
            e.expect("m03","Локальная попытка закрыта.")
            adb("shell","am","force-stop",e.PKGS["m03"])
        adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY);e.tap("core","Подробности записей")
        for label,qty in (("быстрый","2"),("базальный","3")):
            e.tap("core",detail_button("Инъекция · "+label+" · "))
            e.expect("core","Тип: "+label);e.expect("core","Записано: "+qty+" ЕД")
            e.expect("core","Связь с едой не указана.")
            e.tap("core","Закрыть")
        print("PASS manual rapid and basal classes visible on confirmation and independently persisted after restart; no inferred meal link",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
