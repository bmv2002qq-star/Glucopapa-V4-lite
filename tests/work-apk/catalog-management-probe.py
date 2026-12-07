#!/usr/bin/env python3
"""Local search and reversible visibility, on a throwaway Android 16 emulator."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def at(label):
    return u.node(e.PKGS["m02"],label,True)


def select(label):
    item=at(label)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",item.get("bounds")))
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    for pkg in e.PKGS.values():
        if adb("shell","pm","list","packages",pkg):
            raise RuntimeError("Refusing to replace existing package")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ["core","m01","m02"]:
            adb("install",str(folder/(role+".apk")));installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль");e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения еды")
        u.launch(e.ACTS["m02"]);e.expect("m02","Подтверждение проходит в CORE.")
        e.tap("m02","Каталог еды")
        e.expect("m02","Каталог пуст. Добавьте продукт с этикетки.")
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","CatalogFood")
        e.enter("m02","Источник на этикетке","LabelSource")
        e.tap("m02","Единица каталога");select("На 100 г")
        e.enter("m02","Углеводы на 100","12.5")
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        u.launch(e.ACTS["m02"]);e.expect("m02","Подтверждение проходит в CORE.")
        e.tap("m02","Каталог еды")
        e.enter("m02","Поиск по названию или источнику","NotPresent")
        e.expect("m02","Ничего не найдено.")
        e.tap("m02","Закрыть")
        e.tap("m02","Каталог еды")
        e.enter("m02","Поиск по названию или источнику","label")
        e.expect("m02","Найдено: 1")
        select("CatalogFood · LabelSource")
        e.tap("m02","Скрыть");e.tap("m02","Скрыть продукт")
        e.expect("m02","Продукт скрыт.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        u.launch(e.ACTS["m02"]);e.expect("m02","Подтверждение проходит в CORE.")
        e.tap("m02","Каталог еды");e.expect("m02","Ничего не найдено.")
        e.tap("m02","Скрытые продукты");select("CatalogFood · LabelSource")
        e.tap("m02","Вернуть в каталог");e.expect("m02","Продукт возвращён в каталог.")
        e.tap("m02","Каталог еды");select("CatalogFood · LabelSource")
        e.expect("m02","Источник: LabelSource\nВерсия: 1")
        e.journal("Нет записей за этот день.")
        print("PASS name/source search and reversible hidden catalogue after restart; retained exact product version; journal remains empty",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
