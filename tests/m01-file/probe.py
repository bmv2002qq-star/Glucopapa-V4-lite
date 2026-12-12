"""Disposable Android 16, system-confirmed M01 install/update with an unchanged CORE ledger."""
import importlib.util
import pathlib
import re
import sys

folder=pathlib.Path(__file__).resolve().parents[1]/"work-apk"
spec=importlib.util.spec_from_file_location("links",folder/"open-linked-meal-probe.py")
links=importlib.util.module_from_spec(spec)
spec.loader.exec_module(links)
ui=links.u
PROBE="org.glukopapa.v4.embeddedprobe"


def snapshot(mode):
    result=ui.adb("shell","am","instrument","-w","-e","mode",mode,
                  PROBE+"/org.glukopapa.v4.lite.working.Fixture")
    value=re.search(r"^INSTRUMENTATION_RESULT: snapshot=([0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f]{64}/[0-9a-f]{64})$",result,re.M)
    if value is None or "INSTRUMENTATION_CODE: -1" not in result:
        raise AssertionError("Fixture failed: "+result)
    return value[1]


loader=importlib.util.spec_from_file_location("installer",folder/"module-install-probe.py")
installer=importlib.util.module_from_spec(loader)
loader.loader.exec_module(installer)


def run(out):
    adb=ui.adb
    pkg=ui.M01
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires a fresh Android 16 emulator")
    if any(adb("shell","pm","list","packages",p) for p in (*links.e.PKGS.values(),PROBE)):
        raise RuntimeError("Refusing existing applications")
    files={v:"gp4-file-"+v+".apk" for v in ("first","newer","foreign")}
    paths=["/sdcard/Download/"+name for name in files.values()]
    if any(adb("shell","ls","-d",p,check=False)==p for p in paths):
        raise RuntimeError("Refusing existing fixture files")
    installed=[]
    pushed=[]

    def menu():
        adb("shell","am","force-stop",ui.CORE)
        ui.launch(ui.CORE_ACTIVITY)
        # Scroll the ordinary CORE menu to its module settings entry.
        width,height=map(int,re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1])
        adb("shell","input","swipe",str(width//2),str(height*8//10),str(width//2),str(height*3//10),"350")
        ui.click(ui.CORE,"Модули V4 Lite")
        ui.click(ui.CORE,"Установить или обновить М01 из файла")

    def accept_file(key,version):
        installer.p.open_file(files[key],f"Файл подходит: M01, версия {version}. Установка не запущена.")
        ui.click(ui.CORE,"Запросить установку Android")

    def confirm(version):
        installer.f.tap(installer.installer_or_done({"update","install","обновить","установить"}))
        # Some system installers return directly to CORE; others display Done.
        installer.DONE=f"Модуль установлен и повторно проверен: M01, версия {version}."
        done=installer.installer_or_done({"done","готово","ok"},accept_core_status=True)
        if done is not None:installer.f.tap(done)
        ui.node(ui.CORE,installer.DONE)
        assert installer.p.version(pkg)==str(version)

    try:
        for name,package,opts in (("core",ui.CORE,[]),("probe",PROBE,["-t"])):
            assert "Success" in adb("install",*opts,str(out/(name+".apk"))).splitlines()
            installed.append(package)
        for (key,name),path in zip(files.items(),paths):
            adb("push",str(out/key/"m01.apk"),path)
            pushed.append(path)
        adb("shell","input","keyevent","82")
        ui.launch(ui.CORE_ACTIVITY)
        ui.click(ui.CORE,"Создать локальный профиль")
        ui.click(ui.CORE,"Открыть журнал")
        ui.node(ui.CORE,"Журнал")
        before=snapshot("seed")
        core=(installer.p.version(ui.CORE),installer.updated_at(ui.CORE))
        menu()
        installer.p.open_file(files["foreign"],"Не совпадает доверенная подпись модуля.")
        accept_file("first",1)
        # Standard Android settings UI, never grant installation via shell/appops.
        installer.f.tap(ui.node("com.android.settings","Allow from this source"))
        adb("shell","input","keyevent","4")
        accept_file("first",1)
        installer.f.tap(installer.installer_or_done({"cancel","отмена","отменить"}))
        ui.node(ui.CORE,installer.CANCEL)
        assert not adb("shell","pm","list","packages",pkg)
        accept_file("first",1)
        confirm(1)
        installed.append(pkg)
        installer.p.open_file(files["first"],"Версия файла не новее установленной.")
        accept_file("newer",2)
        confirm(2)
        installer.p.open_file(files["first"],"Версия файла не новее установленной.")
        assert core==(installer.p.version(ui.CORE),installer.updated_at(ui.CORE))
        assert before==snapshot("inspect")
        ui.launch(ui.CORE_ACTIVITY)
        ui.click(ui.CORE,"Разрешить журнал")
        ui.click(ui.CORE,"Открыть журнал")
        ui.node(pkg,"Показано записей: 2")
        assert before==snapshot("inspect")
        print("PASS CORE stable, M01 system cancel/install/update, foreign/same/older rejected, linked facts unchanged")
    finally:
        for path in pushed:adb("shell","rm","-f",path,check=False)
        for package in reversed(installed):adb("uninstall",package,check=False)


if __name__=="__main__":
    run(pathlib.Path(sys.argv[1]))
