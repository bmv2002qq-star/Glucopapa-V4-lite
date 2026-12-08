"""Disposable Android 16: carry the started manual portion into the composer; never create a fact."""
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
        e.expect("m02","Подтверждение проходит в CORE.")
        e.enter("m02","Поле названия","FixtureCompositionFirst")
        e.enter("m02","Поле количества","7.5")
        e.tap("m02","Выбор единицы или типа")
        catalog.select("Миллилитры")
        e.tap("m02","Сейчас")
        entered=draft.meal_time()
        e.tap("m02","Состав тарелки")
        e.expect("m02","Фактический состав тарелки")
        for control,want in (("Название в составе 1","FixtureCompositionFirst"),
                             ("Съедено в составе 1","7.5")):
            if u.node(e.PKGS["m02"],control).get("text")!=want:
                raise AssertionError("Wrong carried row field: "+control)
        e.expect("m02","Миллилитры")
        e.tap("m02","Отмена")
        for text in ("FixtureCompositionFirst","7.5","Миллилитры",entered):e.expect("m02",text)
        e.tap("m02","Состав тарелки")
        e.tap("m02","Добавить продукт в состав")
        e.enter("m02","Название в составе 2","FixtureCompositionSecond")
        e.enter("m02","Съедено в составе 2","12")
        e.tap("m02","Единица состава 2")
        catalog.select("Граммы")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав тарелки: 2")
        e.expect("m02",entered)
        e.journal("Нет записей за этот день.")
        print("PASS manual draft carried into composition and canceled safely; two rows retained the original time; no journal write",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
