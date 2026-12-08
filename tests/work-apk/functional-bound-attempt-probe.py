"""Functional V2 CORE, real protected write attempts from both modules; no restore."""
import importlib.util
import pathlib
import sys


def load(name):
    spec=importlib.util.spec_from_file_location(name,pathlib.Path(__file__).with_name(name+".py"))
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
    return module


meal=load("v1-bound-meal-probe")
shot=load("v1-bound-probe")
e,u=meal.e,meal.u


def main(out):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    packages=((u.CORE,"functional-bound/core.apk"),(u.M01,"m01.apk"),
              (e.PKGS["m02"],"functional-bound/m02.apk"),(e.PKGS["m03"],"functional-bound/m03.apk"),
              (shot.exact.DRIVER,"fixture-input-driver.apk"))
    if any(adb("shell","pm","list","packages",pkg) for pkg,_ in packages):
        raise RuntimeError("Refusing a preinstalled application")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for pkg,apk in packages:
            if "Success" not in adb("install","-t",str(out/apk)).splitlines():
                raise AssertionError("Disposable paired APK did not install")
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.expect("core","Техническая схема журнала: 2")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения еды")
        e.tap("core","Разрешить предложения инъекций")
        e.journal("Нет записей за этот день.")
        for role,stage,n in (("m02",meal.stage_meal,1),("m03",shot.stage_entry,2)):
            u.launch(e.ACTS[role])
            e.expect(role,"Подтверждение проходит в CORE.")
            stage()
            e.approve()
            e.receipt(role)
            e.journal("Показано записей: "+str(n))
        print("PASS functional V2 CORE issued distinct bound attempts; owner confirmed M02 and M03; two receipts and facts",flush=True)
        if "Success" not in adb("install","-r",str(out/"functional-unbound-control/m02.apk")).splitlines():
            raise AssertionError("Disposable module without bound transport did not install")
        u.launch(e.ACTS["m02"])
        e.expect("m02","Защищённая попытка требует совместимого модуля. Проверьте журнал.")
        for control in ("Нужен совместимый модуль","Проверить квитанцию"):
            if u.node(e.PKGS["m02"],control).get("enabled")!="false":
                raise AssertionError("Protected attempt fell back to an older transport")
        e.journal("Показано записей: 2")
        print("PASS compatible-signature module without bound transport leaves the saved proof read-only",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
