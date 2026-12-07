"""Actual Android 16 package consent: cancellation, install, and preserved CORE fact."""
import importlib.util
import pathlib
import re
import sys
import time
import xml.etree.ElementTree as ET


def load(name):
    spec=importlib.util.spec_from_file_location(name,pathlib.Path(__file__).with_name(name+".py"))
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module


p=load("module-inspection-probe")
e=load("entry-probe")
f,u=p.f,p.u
FILE="gp4-module-upgrade-validation.apk"
PATH="/sdcard/Download/"+FILE
CANCEL="Установка отменена или не завершена. Версия не подтверждена."
DONE="Модуль установлен и повторно проверен: M01, версия 2."


def installer_or_done(labels,accept_core_status=False):
    adb=u.adb
    end=time.monotonic()+45
    while time.monotonic()<end:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:nodes=ET.fromstring(adb("shell","cat",u.DUMP,check=False)).iter("node")
        except ET.ParseError:continue
        for n in nodes:
            pkg=n.get("package","").casefold()
            if accept_core_status and pkg==u.CORE and n.get("text")==DONE:return None
            if ("packageinstaller" in pkg or "permissioncontroller" in pkg) and n.get("enabled")=="true" and any(
                n.get(k,"").strip().casefold() in labels for k in ("text","content-desc")):
                return n
        time.sleep(.3)
    raise AssertionError("Missing Android installer button: "+str(labels))


def begin():
    p.open_file(FILE,"Файл подходит: M01, версия 2. Установка не запущена.")
    u.click(u.CORE,"Запросить установку Android")


def updated_at(pkg):
    d=u.adb("shell","dumpsys","package",pkg)
    m=re.search(r"lastUpdateTime=(.+)",d);assert m,d[:300]
    return m.group(1).strip()


def main(base):
    adb=u.adb
    pkgs={k:v for k,v in e.PKGS.items() if k!="m03"}
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in pkgs.values()) or adb("shell","ls",PATH,check=False)==PATH:
        raise RuntimeError("Refusing existing app or file")
    owned=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,pkg in pkgs.items():
            adb("install",str(base/(role+".apk")));owned.append(pkg)
        adb("shell","appops","set",u.CORE,"REQUEST_INSTALL_PACKAGES","allow")
        adb("push",str(base/"upgrade/m01.apk"),PATH)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал");u.click(u.CORE,"Разрешить предложения еды")
        e.write_form("m02","FixtureUpdateMeal","50","Граммы");e.approve()
        e.journal("Показано записей: 1")
        before=updated_at(u.CORE)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Проверить файл модуля")
        begin();f.tap(installer_or_done({"cancel","отмена","отменить"}))
        u.node(u.CORE,CANCEL)
        assert p.version(p.PKG)=="1" and updated_at(u.CORE)==before
        print("PASS actual Android cancellation kept M01 v1",flush=True)
        begin();f.tap(installer_or_done({"update","install","обновить","установить"}))
        ok=installer_or_done({"done","готово","ok"},accept_core_status=True)
        if ok is not None:f.tap(ok)
        u.node(u.CORE,DONE)
        assert p.version(p.PKG)=="2" and p.version(u.CORE)=="1" and updated_at(u.CORE)==before
        adb("shell","input","keyevent","4");u.node(u.CORE,"Доступ к журналу разрешён.")
        e.journal("Показано записей: 1")
        print("PASS Android confirmed M01 v2; CORE version, update time, owner grant and existing fact unchanged",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","appops","set",u.CORE,"REQUEST_INSTALL_PACKAGES","default",check=False)
        adb("shell","rm","-f",PATH,u.DUMP,check=False)
        for pkg in owned[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
