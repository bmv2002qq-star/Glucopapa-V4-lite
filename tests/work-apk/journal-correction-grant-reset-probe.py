"""Disposable Android 16 only: a renewed journal grant must not revive a pending exact review."""
import importlib.util
import pathlib
import sys
from xml.etree import ElementTree as ET

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui

def enter_row():
    e.expect("m01","Показано записей: 1")
    root=ET.fromstring(u.adb("shell","cat",u.DUMP))
    matches=[n.get("content-desc","") for n in root.iter("node") if n.get("package")==u.M01
             and n.get("content-desc","").startswith("Открыть в CORE · №1 · ")]
    if len(matches)!=1:raise AssertionError("Expected one numbered row")
    e.tap("m01",matches[0])
    e.expect("core","Продукт: FixtureRevokedCorrection")
    e.expect("core","Записанная порция: 7 г")

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for role in ("core","m01","m02"):
            path=folder/("functional/core.apk" if role=="core" else role+".apk")
            if "Success" not in adb("install",str(path)).splitlines():raise AssertionError("Install failed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        e.write_form("m02","FixtureRevokedCorrection","7","Граммы")
        e.approve()
        e.journal("Показано записей: 1")
        enter_row()
        e.tap("core","Начать поправку в CORE")
        e.enter("core","Уточнённая порция","6")
        e.tap("core","Проверить поправку")
        e.expect("core","Было: 7 г. Станет: 6 г. Исходная запись останется в истории.")
        u.launch(e.ACTS["core"])
        e.tap("core","Отключить журнал")
        e.expect("core","Доступ к журналу отключён.")
        e.tap("core","Разрешить журнал")
        e.expect("core","Доступ к журналу разрешён.")
        adb("shell","input","keyevent","KEYCODE_BACK")
        e.expect("core","Журнал изменился. Откройте запись заново.")
        button=u.node(u.CORE,"Проверить поправку")
        if button.get("enabled")!="false" or "Сохранить поправку" in adb("shell","cat",u.DUMP):
            raise AssertionError("Previous correction authorisation was reused")
        adb("shell","input","keyevent","KEYCODE_BACK")
        enter_row()
        e.expect("core","Начать поправку в CORE")
        e.tap("core","Закрыть")
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS renewed journal grant did not revive active correction; original fact and receipt unchanged",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
