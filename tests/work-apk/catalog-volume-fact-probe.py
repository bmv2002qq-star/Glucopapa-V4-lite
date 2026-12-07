"""Record a real catalog-derived volume in the disposable WORK apps only."""
import importlib.util
import pathlib
import sys
import time
import xml.etree.ElementTree as ET

here=pathlib.Path(__file__).parent
def load(stem):
    spec=importlib.util.spec_from_file_location(stem,here/(stem+".py"))
    module=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

case=load("catalog-fresh-portion-probe")
detail=load("meal-detail-totals-probe")
e,u=case.e,case.u


def check_saved():
    adb=u.adb
    adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Подробности записей")
    u.click(u.CORE,detail.current_meal_button())
    for text in ("Записанная порция: 40 мл","Всего углеводов: 5 г","Всего белков: 0 г",
                 "Всего жиров: не указано","Всего энергии: 20 ккал"):
        u.node(u.CORE,text)
    for _ in range(3):
        adb("shell","rm","-f",u.DUMP)
        adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            nodes=ET.fromstring(adb("shell","cat",u.DUMP,check=False)).iter("node")
            for n in nodes:
                text=n.get("text","")
                if n.get("package")==u.CORE and text.startswith("Источник записи: USER_CATALOG:") and text.endswith(":LabelSource · версия manual-v1"):
                    return
        except ET.ParseError:
            pass
        adb("shell","input","swipe","158","520","158","240","260")
        time.sleep(.3)
    raise AssertionError("Recorded origin and version were not shown")


def check_preview():
    label="БЖУ и калории порции"
    e.tap("m02",label)
    e.expect("m02","Укажите допустимое количество для порции из каталога.")
    e.enter("m02","Поле количества","40")
    e.tap("m02",label)
    e.expect("m02","Состав указанной порции")
    root=ET.fromstring(u.adb("shell","cat",u.DUMP))
    message="\n".join(n.get("text","") for n in root.iter("node") if n.get("package")==e.PKGS["m02"])
    for expected in ("VolumeFixture · 40 мл","Углеводы: 5 г","Белки: 0 г","Жиры: не указано",
                     "Энергия: 20 ккал","В журнал ничего не записано."):
        if expected not in message:
            raise AssertionError("Portion preview mismatch: "+expected)
    e.tap("m02","Закрыть")
    e.journal("Нет записей за этот день.")
    print("PASS exact selected portion nutrients before send; no fact created",flush=True)


def main(folder, preview_only=False):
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
        e.expect("m02","Подтверждение проходит в CORE.")
        e.tap("m02","Новый продукт")
        e.enter("m02","Название продукта","VolumeFixture")
        e.enter("m02","Источник на этикетке","LabelSource")
        e.tap("m02","Единица каталога");case.select("На 100 мл")
        e.enter("m02","Углеводы на 100","12.5")
        e.enter("m02","Белки на 100","0")
        e.enter("m02","ккал на 100","50")
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
        if preview_only:
            check_preview()
            return
        e.enter("m02","Поле количества","40");e.tap("m02","Сейчас")
        ml=u.node(e.PKGS["m02"],"Миллилитры")
        if ml.get("enabled")!="false":
            raise AssertionError("Selected ml catalog basis must be locked in the form")
        print("PASS selected milliliter basis cannot be switched to grams",flush=True)
        e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve();e.receipt("m02")
        check_saved()
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.receipt("m02")
        e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        e.tap("m02","Каталог еды");case.select("VolumeFixture · LabelSource")
        e.tap("m02","Изменить")
        e.tap("m02","Источник на этикетке")
        adb("shell","input","keyevent","KEYCODE_MOVE_END")
        adb("shell","input","text","V2")
        e.expect("m02","LabelSourceV2")
        ime=adb("shell","dumpsys","input_method",check=False)
        if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime:
            adb("shell","input","keyevent","4")
        e.tap("m02","Сохранить продукт")
        e.expect("m02","Выбран продукт из каталога. Укажите съеденное количество и время.")
        e.tap("m02","Каталог еды");case.select("VolumeFixture · LabelSourceV2")
        e.expect("m02","Источник: LabelSourceV2\nВерсия: 2")
        check_saved()
        print("PASS ml basis cannot be replaced by grams; confirmed 40 ml persisted exact nutrition and label v1 after catalog v2 and restart",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","30",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]),sys.argv[2:]==["--preview-only"])
