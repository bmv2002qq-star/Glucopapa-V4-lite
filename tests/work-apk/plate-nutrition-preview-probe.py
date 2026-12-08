"""Verify whole-plate nutrition from two catalog portions before any submission."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("volume",pathlib.Path(__file__).with_name("catalog-volume-fact-probe.py"))
volume=importlib.util.module_from_spec(spec)
spec.loader.exec_module(volume)
e,u=volume.e,volume.u


def add_product(name,source,basis,fields):
    e.tap("m02","Новый продукт")
    e.enter("m02","Название продукта",name)
    e.enter("m02","Источник на этикетке",source)
    e.tap("m02","Единица каталога")
    volume.case.select(basis)
    for field,value in fields:
        e.enter("m02",field,value)
    e.tap("m02","Сохранить продукт")
    e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")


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
            if "Success" not in adb("install",str(folder/(role+".apk"))):
                raise RuntimeError("Install was not confirmed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        u.launch(e.ACTS["m02"])
        add_product("WeightFixture","WeightSource","На 100 г",
                    (("Углеводы на 100","24"),("Белки на 100","0"),("ккал на 100","100")))
        add_product("VolumeFixture","LabelSource","На 100 мл",
                    (("Углеводы на 100","12.5"),("Белки на 100","0"),("ккал на 100","50")))
        e.enter("m02","Поле количества","40")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        e.tap("m02","Состав тарелки")
        e.expect("m02","VolumeFixture · 40 мл · из каталога")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав тарелки: 1")
        e.tap("m02","Добавить из каталога")
        volume.case.select("WeightFixture · WeightSource")
        e.tap("m02","Съеденное количество, г")
        adb("shell","input","text","25")
        e.expect("m02","25")
        e.tap("m02","Добавить в состав")
        e.expect("m02","Состав тарелки: 2")
        e.tap("m02","БЖУ и калории всей тарелки")
        e.expect("m02","Пищевая ценность всей тарелки")
        e.expect("m02","Углеводы: 11 г\nБелки: 0 г\nЖиры: не указано\nЭнергия: 45 ккал\n\n"
                 "Если значение отсутствует хотя бы у одного продукта, итог по нему не указан. "
                 "В журнал ничего не записано.")
        e.tap("m02","Закрыть")
        e.expect("m02","Состав тарелки: 2")
        e.journal("Нет записей за этот день.")
        print("PASS whole plate shows exact sums, known zero and unknown without writing a record",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
