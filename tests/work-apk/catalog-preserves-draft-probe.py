"""Disposable Android 16 only: catalogue edits must not replace a started factual meal."""
import importlib.util
import pathlib
import re
import sys
from xml.etree import ElementTree as ET

spec=importlib.util.spec_from_file_location("catalog",pathlib.Path(__file__).with_name("catalog-management-probe.py"))
catalog=importlib.util.module_from_spec(spec);spec.loader.exec_module(catalog)
e,u=catalog.e,catalog.u

def meal_time():
    u.adb("shell","rm","-f",u.DUMP,check=False)
    u.adb("shell","uiautomator","dump",u.DUMP)
    root=ET.fromstring(u.adb("shell","cat",u.DUMP))
    values=[n.get("text","") for n in root.iter("node") if n.get("package")==e.PKGS["m02"]
            and re.fullmatch(r"\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}",n.get("text",""))]
    if len(values)!=1:raise AssertionError("Expected exactly one entered meal time")
    return values[0]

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
        e.enter("m02","Поле названия","FixtureManualMeal")
        e.enter("m02","Поле количества","7.5")
        e.tap("m02","Выбор единицы или типа")
        catalog.select("Миллилитры")
        e.tap("m02","Сейчас")
        entered=meal_time()
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","FixtureCatalogFood")
        e.enter("m02","Источник на этикетке","FixtureCatalogLabel")
        e.tap("m02","Единица каталога")
        catalog.select("На 100 г")
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Продукт сохранён в каталоге. Введённая порция не изменена.")
        e.expect("m02","FixtureManualMeal")
        e.expect("m02","7.5")
        e.expect("m02","Миллилитры")
        e.expect("m02",entered)
        e.tap("m02","Каталог еды")
        catalog.select("FixtureCatalogFood · FixtureCatalogLabel")
        e.expect("m02","Источник: FixtureCatalogLabel\nВерсия: 1")
        e.tap("m02","Выбрать продукт")
        e.expect("m02","FixtureCatalogFood")
        e.expect("m02","Граммы")
        e.expect("m02","Укажите время факта.")
        if u.node(e.PKGS["m02"],"Поле количества").get("text") not in ("","Съеденное количество"):
            raise AssertionError("The old amount was carried into the newly chosen product")
        e.journal("Нет записей за этот день.")
        print("PASS catalogue save preserved the manual draft; explicit selection reset quantity/time; no journal write",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
