#!/usr/bin/env python3
"""Trial native correction of exactly one explicitly selected manual meal row."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def at(label):
    return u.node(e.PKGS["m02"],label,True)


def select(label):
    item=at(label)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",item.get("bounds")))
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))


def choose_row(product, amount):
    u.click(u.CORE,"Выбрать строку еды")
    pattern=re.compile(r"Строка [1-8]: "+re.escape(product)+r" · "+re.escape(amount))
    for _ in range(6):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            rows=[n for n in root.iter("node") if n.get("package")==u.CORE
                  and n.get("enabled")=="true" and pattern.fullmatch(n.get("text",""))]
            if len(rows)==1:
                label=rows[0].get("text","")
                x1,y1,x2,y2=map(int,re.findall(r"\d+",rows[0].get("bounds","")))
                if x1<x2 and y1<y2:
                    # Android's list owns the click; the exact text child by itself is not clickable.
                    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
                    return label.split(" · ",1)[0]
        except ElementTree.ParseError:
            pass
        time.sleep(0.2)
    raise AssertionError("Missing unique named meal row: "+product)


def open_v2():
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.node(u.CORE,"Испытательная схема журнала: 2")
    u.click(u.CORE,"Журнал V2: поправки")
    u.node(u.CORE,"Еда · №1")
    u.node(u.CORE,"Выберите строку еды для просмотра или поправки.")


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
        e.tap("m02","Состав тарелки")
        e.enter("m02","Название в составе 1","PlateFoodA")
        e.enter("m02","Съедено в составе 1","37")
        e.tap("m02","Единица состава 1");select("Граммы")
        e.tap("m02","Добавить продукт в состав")
        e.enter("m02","Название в составе 2","PlateFoodB")
        e.enter("m02","Съедено в составе 2","55")
        e.tap("m02","Единица состава 2");select("Миллилитры")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав внесён в форму. Укажите время и отправьте на подтверждение.")
        e.expect("m02","Укажите время факта.")
        e.tap("m02","Сейчас");e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve()
        e.receipt("m02")
        adb("install","-r",str(folder/"v2/core.apk"))
        open_v2()
        assert u.node(u.CORE,"Проверить поправку").get("enabled")=="false","Explicit row selection required"
        named=choose_row("PlateFoodB","55 мл")
        e.expect("core",named+"\nИсходная порция: 55 мл")
        e.enter("core","Уточнённая порция","61")
        e.tap("core","Проверить поправку")
        e.expect("core",named+". Было: 55 мл. Станет: 61 мл. Исходная запись останется в истории.")
        e.tap("core","Сохранить поправку")
        e.expect("core","Поправка сохранена.")
        open_v2()
        named=choose_row("PlateFoodB","55 мл")
        e.expect("core",named+"\nИсходная порция: 55 мл\nИсправленная порция: 61 мл")
        other=choose_row("PlateFoodA","37 г")
        e.expect("core",other+"\nИсходная порция: 37 г\nПорция не менялась.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS V2 manual plate: explicit B row, 55 to 61 ml; A stayed 37 g, same attempt receipt and one journal entry after restart",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
