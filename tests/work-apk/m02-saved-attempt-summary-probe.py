"""Two recorded portions remain a local saved attempt until CORE confirmation."""
import importlib.util
import pathlib
import sys
from datetime import datetime

spec=importlib.util.spec_from_file_location("volume",pathlib.Path(__file__).with_name("catalog-volume-fact-probe.py"))
volume=importlib.util.module_from_spec(spec)
spec.loader.exec_module(volume)
e,u=volume.e,volume.u


def scroll_to_summary():
    w,h=map(int,u.adb('shell','wm','size').split()[-1].split('x'))
    u.adb('shell','input','swipe',str(w//2),str(h*80//100),str(w//2),str(h*27//100),'350')


def read_summary():
    scroll_to_summary()
    return u.node(e.PKGS['m02'],'Сохранённая попытка').get('text','')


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
        e.tap("m02","Сейчас");e.tap("m02","Отправить на подтверждение")
        e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
        before=read_summary()
        lines=before.splitlines()
        required={"Сохранённая попытка",
                  "Это локальная попытка. Подтверждение проверяйте по квитанции CORE.",
                  "Позиций в записи: 2","VolumeFixture · 40 мл","ManualSide · 37 г"}
        if not required.issubset(lines):
            raise AssertionError(f"Saved mixed meal differs: missing {required-set(lines)!r}")
        stamp=next(line.removeprefix("Время факта: ") for line in lines if line.startswith("Время факта: "))
        if datetime.fromisoformat(stamp).utcoffset() is None:
            raise AssertionError("Attempt timestamp is missing its offset")
        adb("shell","am","force-stop",e.PKGS["m02"])
        u.launch(e.ACTS["m02"])
        e.expect("m02","Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        if read_summary()!=before:
            raise AssertionError("The local mixed meal changed after process death")
        e.tap("m02","Закрыть попытку")
        e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        scroll_to_summary()
        adb("shell","rm","-f",u.DUMP)
        adb("shell","uiautomator","dump",u.DUMP)
        if "Сохранённая попытка" in adb("shell","cat",u.DUMP):
            raise AssertionError("Closed local mixed meal summary remains visible")
        e.journal("Нет записей за этот день.")
        print("PASS M02 mixed saved-attempt readback preserves two exact portions and timestamp after restart; close clears, journal empty",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","30",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
