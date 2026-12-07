"""Drive WORK's read-only module archive gate through real Android DocumentsUI."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("fixture",pathlib.Path(__file__).with_name("backup-file-probe.py"))
f=importlib.util.module_from_spec(spec);spec.loader.exec_module(f)
u=f.u
PKG="org.glukopapa.v4.lite.m01"


def open_file(name,expected):
    u.click(u.CORE,"Выбрать APK")
    item=f.doc_find({name},seconds=7,optional=True)
    if item is None:
        f.downloads();item=f.doc_find({name})
    f.tap(item)
    u.node(u.CORE,expected)


def version(pkg):
    raw=u.adb("shell","dumpsys","package",pkg)
    versions=set(re.findall(r"\bversionCode=(\d+)",raw))
    assert len(versions)==1,(pkg,versions)
    return versions.pop()


def main(base):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    names={"gp4-module-current.apk":base/"m01.apk",
           "gp4-module-trusted.apk":base/"upgrade/m01.apk",
           "gp4-module-wrong.apk":base/"other/m01.apk",
           "gp4-not-module.apk":base/"core.apk"}
    paths={name:"/sdcard/Download/"+name for name in names}
    if any(adb("shell","pm","list","packages",p) for p in (u.CORE,PKG)) or any(
        adb("shell","ls",p,check=False)==p for p in paths.values()):
        raise RuntimeError("Refusing existing app or file")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for pkg,apk in [(u.CORE,base/"core.apk"),(PKG,base/"m01.apk")]:
            adb("install",str(apk));installed.append(pkg)
        for name,apk in names.items():adb("push",str(apk),paths[name])
        assert version(PKG)==version(u.CORE)=="1"
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал")
        u.click(u.CORE,"Проверить файл модуля")
        open_file("gp4-module-current.apk","Версия файла не новее установленной.")
        open_file("gp4-module-wrong.apk","Не совпадает доверенная подпись модуля.")
        open_file("gp4-not-module.apk","Файл не является допустимым рабочим модулем.")
        open_file("gp4-module-trusted.apk","Файл подходит: M01, версия 2. Установка не запущена.")
        assert version(PKG)==version(u.CORE)=="1"
        adb("shell","input","keyevent","4")
        u.node(u.CORE,"Доступ к журналу разрешён.")
        print("PASS WORK SAF inspection accepted signed M01 v2; rejected same version, wrong signer and CORE; changed no installed package or grant",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,*paths.values(),check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
