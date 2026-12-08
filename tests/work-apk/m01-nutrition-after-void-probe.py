"""One functional V2 transition: a voided meal no longer makes M01 totals unknown."""
import importlib.util
import pathlib
import sys

HERE = pathlib.Path(__file__).parent


def load(stem):
    spec = importlib.util.spec_from_file_location(stem, HERE / (stem + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


volume = load("catalog-volume-fact-probe")
void = load("void-meal-probe")
u, e = volume.u, volume.e
PREFIX = load("m01-nutrition-probe").PREFIX
MISSING = (PREFIX + " углеводы не указаны в 1 из 2 записей, белки не указаны в 1 из 2 записей,"
           " жиры не указаны в 1 из 2 записей, энергия не указана в 1 из 2 записей.")
EXACT = PREFIX + " углеводы 0,1 г, белки 0 г, жиры 0,2 г, энергия 0,4 ккал."


def run(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16 emulator")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing packages")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role in ("core", "m01", "m02"):
            apk = folder / ("functional/core.apk" if role == "core" else role + ".apk")
            if "Success" not in adb("install", str(apk)):
                raise RuntimeError("Install not confirmed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        u.launch(e.ACTS["m02"])
        e.tap("m02", "Новый продукт")
        e.enter("m02", "Название продукта", "FixtureKnown")
        e.enter("m02", "Источник на этикетке", "FixtureLabel")
        e.tap("m02", "Единица каталога")
        volume.case.select("На 100 мл")
        for label, value in (("Углеводы на 100", "2"), ("Белки на 100", "0"),
                             ("Жиры на 100", "4"), ("ккал на 100", "8")):
            e.enter("m02", label, value)
        e.tap("m02", "Сохранить продукт")
        e.expect("m02", "Выбран продукт из каталога. Укажите съеденное количество и время.")
        e.enter("m02", "Поле количества", "5")
        e.tap("m02", "Сейчас")
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve()
        u.launch(e.ACTS["m02"])
        # Catalog UI plus CORE shortcut put receipt actions below the emulator viewport.
        adb("shell","input","swipe","160","575","160","270","360")
        e.tap("m02", "Проверить квитанцию")
        e.expect("m02", "Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале.")
        e.tap("m02", "Закрыть попытку")
        e.tap("m02", "Закрыть")
        e.expect("m02", "Локальная попытка закрыта.")
        adb("shell","am","force-stop",e.PKGS["m02"])

        e.write_form("m02", "FixtureUnknown", "7", "Граммы")
        e.approve()
        e.journal("Показано записей: 2")
        e.expect("m01", MISSING)

        void.corrections()
        void.select("Еда · №2")
        e.expect("core", "Исходная порция: 7 г")
        e.tap("core", "Аннулировать запись еды")
        e.tap("core", "Аннулировать")
        e.expect("core", "Запись еды аннулирована.")

        adb("shell", "am", "force-stop", u.M01)
        u.launch(e.ACTS["m01"])
        e.expect("m01", "Показано записей: 1")
        e.expect("m01", EXACT)
        print("PASS M01 recovers the exact catalog totals and known zero when the only unknown meal is voided", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: m01-nutrition-after-void-probe.py ARTIFACTS")
    run(pathlib.Path(sys.argv[1]))
