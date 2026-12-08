"""Two frozen catalog rows plus one manual row retain one confirmed receipt on Android 16."""
import importlib.util
import pathlib
import re
import sys
import time
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location("volume",pathlib.Path(__file__).with_name("catalog-volume-fact-probe.py"))
volume=importlib.util.module_from_spec(spec)
spec.loader.exec_module(volume)
e,u=volume.e,volume.u


# Same fixture and canonical readback as the proven mixed-meal scenario.
spec2=importlib.util.spec_from_file_location("effective",pathlib.Path(__file__).with_name("effective-v2-journal-probe.py"))
effective=importlib.util.module_from_spec(spec2)
spec2.loader.exec_module(effective)


def choose_core_row(label):
    row=u.node(u.CORE,label,True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",row.get("bounds","")))
    if x1>=x2 or y1>=y2:
        raise AssertionError("Invalid row selector bounds")
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))


def check_journal_details(before_id):
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Подробности записей")
    u.click(u.CORE,volume.detail.current_meal_button())
    if effective.link.exact_meal_code()!=before_id:
        raise AssertionError("Correction changed the original meal ID")
    wanted={"Запись исправлена. Показаны значения с учётом поправки.","Всего углеводов: не указано","Продукт: VolumeFixture","Записанная порция: 40 мл",
            "Углеводы: 5 г","Белки: 0 г","Жиры: не указано","Энергия: 20 ккал",
            "Продукт: WeightFixture","Записанная порция: 25 г","Углеводы: 6 г","Энергия: 25 ккал",
            "Продукт: ManualSide","Записанная порция: 41 г","Источник записи: manual · версия v1",
            "Углеводы: не указано","Белки: не указано","Энергия: не указано"}
    catalog_origins=set()
    for _ in range(6):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            lines={n.get("text","") for n in ET.fromstring(u.adb("shell","cat",u.DUMP,check=False)).iter("node")
                   if n.get("package")==u.CORE}
            wanted-=lines
            for label in ("LabelSource","WeightSource"):
                if any(x.startswith("Источник записи: USER_CATALOG:") and
                       x.endswith(":"+label+" · версия manual-v1") for x in lines):
                    catalog_origins.add(label)
            if not wanted and len(catalog_origins)==2:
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
            adb("install",str(folder/("functional/core.apk" if role=="core" else role+".apk")));installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        u.node(u.CORE,"Техническая схема журнала: 2")
        u.launch(e.ACTS["m02"])
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","WeightFixture")
        e.enter("m02","Источник на этикетке","WeightSource")
        e.tap("m02","Единица каталога");volume.case.select("На 100 г")
        e.enter("m02","Углеводы на 100","24")
        e.enter("m02","ккал на 100","100")
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","VolumeFixture")
        e.enter("m02","Источник на этикетке","LabelSource")
        e.tap("m02","Единица каталога");volume.case.select("На 100 мл")
        for field,value in (("Углеводы на 100","12.5"),("Белки на 100","0"),("ккал на 100","50")):
            e.enter("m02",field,value)
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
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
        e.tap("m02","Добавить из каталога")
        volume.case.select("WeightFixture · WeightSource")
        e.tap("m02","Съеденное количество, г")
        adb("shell","input","text","25")
        e.expect("m02","25")
        e.tap("m02","Добавить в состав")
        e.expect("m02","Состав тарелки: 3")
        e.tap("m02","Сейчас");e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve();e.receipt("m02")
        adb("shell","am","force-stop",u.CORE)
        effective.owner_details()
        e.tap("core",effective.link.detail_button("Еда · "))
        before_id=effective.link.exact_meal_code()
        e.tap("core","Закрыть")
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Журнал: поправки")
        e.tap("core","Выбрать строку еды")
        choose_core_row("Строка 3: WeightFixture · 25 г")
        for label in ("Уточнённая порция","Проверить поправку"):
            if u.node(u.CORE,label).get("enabled")!="false":
                raise AssertionError(f"Frozen catalog row enabled {label}")
        if "Порция из каталога не редактируется." not in adb("shell","cat",u.DUMP):
            raise AssertionError("Catalog row lock explanation missing")
        e.tap("core","Выбрать строку еды")
        choose_core_row("Строка 2: ManualSide · 37 г")
        e.tap("core","Уточнённая порция")
        adb("shell","input","text","41")
        e.expect("core","41")
        e.tap("core","Проверить поправку")
        e.tap("core","Сохранить поправку")
        u.node(u.CORE,"Поправка сохранена.")
        check_journal_details(before_id)
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS multiple exact catalog portions and one amended manual portion preserve the original receipt and one journal row",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","30",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
