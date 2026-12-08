"""Disposable Android 16: editing an existing composition keeps the chosen factual time."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("draft",pathlib.Path(__file__).with_name("catalog-preserves-draft-probe.py"))
draft=importlib.util.module_from_spec(spec);spec.loader.exec_module(draft)
e,u,catalog=draft.e,draft.u,draft.catalog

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
            if "Success" not in adb("install",str(folder/(role+".apk"))).splitlines():
                raise AssertionError("Install failed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        u.launch(e.ACTS["m02"])
        e.tap("m02","Состав тарелки")
        e.enter("m02","Название в составе 1","FixtureOriginalPlate")
        e.enter("m02","Съедено в составе 1","12")
        e.tap("m02","Единица состава 1")
        catalog.select("Граммы")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав тарелки: 1")
        e.tap("m02","Сейчас")
        entered=draft.meal_time()
        e.tap("m02","Состав тарелки")
        e.expect("m02","FixtureOriginalPlate")
        e.tap("m02","Добавить продукт в состав")
        e.enter("m02","Название в составе 2","FixtureAddedPlate")
        e.enter("m02","Съедено в составе 2","23")
        e.tap("m02","Единица состава 2")
        catalog.select("Миллилитры")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав тарелки: 2")
        e.expect("m02",entered)
        e.journal("Нет записей за этот день.")
        print("PASS re-editing an existing composition retained its factual time and did not write to the journal",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
