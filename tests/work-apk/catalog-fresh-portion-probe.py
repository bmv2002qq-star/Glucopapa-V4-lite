#!/usr/bin/env python3
"""Do not carry time or quantity into a newly selected catalog item."""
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
        e.enter("m02","Поле названия","OldManual")
        e.enter("m02","Поле количества","99")
        e.tap("m02","Сейчас")
        e.tap("m02","Каталог еды");select("CatalogFood · LabelSource")
        e.tap("m02","Выбрать продукт")
        e.expect("m02","Укажите время факта.")
        field=at("Поле количества")
        if field.get("text") not in ("","Съеденное количество"):
            raise AssertionError("Catalog selection retained the previous entered amount")
        e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Заполните название, положительное количество, тип и время.")
        e.enter("m02","Поле количества","40")
        e.tap("m02","Сейчас");e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Нет записей за этот день.")
        e.approve();e.receipt("m02");e.journal("Показано записей: 1")
        print("PASS product switch clears previous amount and time; incomplete draft refused; only freshly entered portion yields one confirmed fact",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
