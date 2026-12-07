"""One real proposal combines a frozen label portion with a manual unknown portion."""
import importlib.util
import pathlib
import sys
import time
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location("volume",pathlib.Path(__file__).with_name("catalog-volume-fact-probe.py"))
volume=importlib.util.module_from_spec(spec)
spec.loader.exec_module(volume)
e,u=volume.e,volume.u


def check_journal_details():
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Подробности записей")
    u.click(u.CORE,volume.detail.current_meal_button())
    wanted={"Всего углеводов: не указано","Продукт: VolumeFixture","Записанная порция: 40 мл",
            "Углеводы: 5 г","Белки: 0 г","Жиры: не указано","Энергия: 20 ккал",
            "Продукт: ManualSide","Записанная порция: 37 г","Источник записи: manual · версия v1",
            "Углеводы: не указано","Белки: не указано","Энергия: не указано"}
    catalog_origin=False
    for _ in range(6):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            lines={n.get("text","") for n in ET.fromstring(u.adb("shell","cat",u.DUMP,check=False)).iter("node")
                   if n.get("package")==u.CORE}
            wanted-=lines
            catalog_origin|=any(x.startswith("Источник записи: USER_CATALOG:") and
                                  x.endswith(":LabelSource · версия manual-v1") for x in lines)
            if not wanted and catalog_origin:
                return
        except ET.ParseError:
            pass
        bounds=[int(x) for x in u.adb("shell","wm","size").split()[-1].split("x")]
        x,y=bounds[0]//2,bounds[1]
        u.adb("shell","input","swipe",str(x),str(y*73//100),str(x),str(y*35//100),"320")
        time.sleep(.3)
    raise AssertionError(f"missing catalog provenance or exact persisted lines: {wanted!r}")


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing packages")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ("core","m01","m02"):
            adb("install",str(folder/(role+".apk")));installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        u.launch(e.ACTS["m02"])
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","VolumeFixture")
        e.enter("m02","Источник на этикетке","LabelSource")
        e.tap("m02","Единица каталога");volume.case.select("На 100 мл")
        for field,value in (("Углеводы на 100","12.5"),("Белки на 100","0"),("ккал на 100","50")):
            e.enter("m02",field,value)
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
        e.tap("m02","Состав тарелки")
        e.expect("m02","Укажите количество продукта из каталога перед добавлением в состав.")
        e.enter("m02","Поле количества","40")
        # ADB injects input on the disposable emulator; keep the soft IME out of the dialog.
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        e.tap("m02","Состав тарелки")
        e.expect("m02","VolumeFixture · 40 мл · из каталога")
        e.tap("m02","Добавить продукт в состав")
        for label,value in (("Название в составе 2","ManualSide"),("Съедено в составе 2","37")):
            e.tap("m02",label);adb("shell","input","text",value);e.expect("m02",value)
        e.tap("m02","Единица состава 2");volume.case.select("Граммы")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав тарелки: 2")
        for control in ("Каталог еды","Новый продукт","План еды"):
            if u.node(e.PKGS["m02"],control).get("enabled")!="false":
                raise AssertionError("Prepared catalog composition must not be silently replaced")
        e.expect("m02","Сбросить состав тарелки")
        e.tap("m02","Состав тарелки")
        e.expect("m02","VolumeFixture · 40 мл · из каталога")
        e.tap("m02","Отмена")
        e.expect("m02","Состав тарелки: 2")
        e.tap("m02","Сейчас");e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Нет записей за этот день.")
        e.approve();e.receipt("m02")
        e.journal("Показано записей: 1")
        check_journal_details()
        print("PASS mixed frozen catalog/manual plate persists as one approved fact with exact label values and unknown totals",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","30",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
