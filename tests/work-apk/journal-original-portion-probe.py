"""Functional CORE details compare only the changed food portion with its original."""
import importlib.util
import pathlib
import sys
import time
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location("mixed",pathlib.Path(__file__).with_name("mixed-plate-correction-probe.py"))
mixed=importlib.util.module_from_spec(spec)
spec.loader.exec_module(mixed)
e,u=mixed.e,mixed.u
adb=u.adb


def inspect_details(corrected):
    adb("shell","am","force-stop",u.CORE)
    mixed.effective.owner_details()
    e.tap("core",mixed.effective.link.detail_button("Еда · "))
    wanted={"Продукт: VolumeFixture","Записанная порция: 40 мл","Продукт: ManualSide",
            "Записанная порция: "+("41 г" if corrected else "37 г")}
    if corrected:
        wanted.add("Исходная порция: 37 г")
    width,height=map(int,adb("shell","wm","size").split()[-1].split("x"))
    originals=set()
    paired=False
    for _ in range(5):
        adb("shell","rm","-f",u.DUMP)
        adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            lines=[n.get("text","") for n in ET.fromstring(adb("shell","cat",u.DUMP,check=False)).iter("node")
                   if n.get("package")==u.CORE]
        except ET.ParseError:
            lines=[]
        wanted.difference_update(lines)
        observed=[x for x in lines if x.startswith("Исходная порция: ")]
        if len(observed)>1:
            raise AssertionError("Original quantities must not be duplicated")
        originals.update(observed)
        paired|=any(a=="Записанная порция: 41 г" and b=="Исходная порция: 37 г"
                    for a,b in zip(lines,lines[1:]))
        adb("shell","input","swipe",str(width//2),str(height*7//10),str(width//2),str(height*4//10),"320")
        time.sleep(.25)
    if wanted or (corrected and not paired) or originals!=({"Исходная порция: 37 г"} if corrected else set()):
        raise AssertionError(f"Unexpected portion comparison: missing {wanted!r}, originals {originals!r}")
    e.tap("core","Закрыть")


def main(folder):
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing packages")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ("core","m01","m02"):
            path=folder/("functional/core.apk" if role=="core" else role+".apk")
            if "Success" not in adb("install",str(path)):
                raise RuntimeError("Install not confirmed")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        u.node(u.CORE,"Техническая схема журнала: 2")
        u.launch(e.ACTS["m02"])
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","VolumeFixture")
        e.enter("m02","Источник на этикетке","LabelSource")
        e.tap("m02","Единица каталога");mixed.volume.case.select("На 100 мл")
        # Leave optional nutrients unknown: only frozen source and actual portion matter here.
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
        e.enter("m02","Поле количества","40")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        e.tap("m02","Состав тарелки")
        e.tap("m02","Добавить продукт в состав")
        for label,value in (("Название в составе 2","ManualSide"),("Съедено в составе 2","37")):
            e.tap("m02",label);adb("shell","input","text",value);e.expect("m02",value)
        e.tap("m02","Единица состава 2");mixed.volume.case.select("Граммы")
        e.tap("m02","Внести состав")
        e.expect("m02","Состав тарелки: 2")
        e.tap("m02","Сейчас");e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve()
        inspect_details(False)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Журнал: поправки")
        e.tap("core","Выбрать строку еды")
        mixed.choose_core_row("Строка 2: ManualSide · 37 г")
        e.tap("core","Уточнённая порция");adb("shell","input","text","41");e.expect("core","41")
        e.tap("core","Проверить поправку");e.tap("core","Сохранить поправку")
        e.expect("core","Поправка сохранена.")
        inspect_details(True)
        print("PASS CORE details compare original and corrected food portion only on the changed row",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","30",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
