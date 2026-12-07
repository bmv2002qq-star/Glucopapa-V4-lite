#!/usr/bin/env python3
"""Purely synthetic native M02 decimal inputs on a disposable Android 16."""
import pathlib
import sys
import time
from xml.etree import ElementTree

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from importlib import import_module

driver = import_module("injection-input-probe")
catalog = import_module("catalog-label-probe")
e, u = driver.e, driver.u


def main(folder):
    adb = u.adb
    if (adb("shell", "getprop", "ro.kernel.qemu") != "1"
            or adb("shell", "getprop", "ro.build.version.sdk") != "36"):
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (*e.PKGS.values(), driver.DRIVER)):
        raise RuntimeError("Refusing to replace installed apps")
    installed = []
    try:
        adb("install", str(folder / "fixture-input-driver.apk"))
        installed.append(driver.DRIVER)
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for role in ("core", "m01", "m02"):
            adb("install", str(folder / (role + ".apk")))
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды"):
            e.tap("core", label)
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Подтверждение проходит в CORE.")

        def tap(label):
            e.tap("m02", label)

        def expect(label):
            e.expect("m02", label)

        def enter(label, value):
            e.enter("m02", label, value)

        tap("План еды")
        expect("План пуст.")
        tap("Добавить в план")
        enter("Название в плане", "DecimalPlan")
        tap("Единица плана")
        catalog.select("Граммы")
        driver.set_native_field("meal-plan-comma")
        tap("Сохранить в план")
        expect("DecimalPlan · 1.5 г")
        adb("shell", "input", "keyevent", "4")
        expect("Записать съеденное")
        print("PASS decimal comma kept when saving a plan portion", flush=True)

        tap("Состав тарелки")
        enter("Название в составе 1", "DecimalPlate")
        tap("Единица состава 1")
        catalog.select("Граммы")
        driver.set_native_field("meal-plate-comma")
        tap("Внести состав")
        expect("Состав внесён в форму. Укажите время и отправьте на подтверждение.")
        tap("Состав тарелки")
        expect("1.5")
        tap("Отмена")
        tap("Вернуться к ручному вводу")
        print("PASS decimal comma kept on reopening a prepared plate line", flush=True)

        tap("Новый продукт")
        enter("Название продукта", "DecimalFood")
        enter("Источник на этикетке", "ManualLabel")
        tap("Единица каталога")
        catalog.select("На 100 мл")
        driver.set_native_field("meal-label-excess")
        tap("Сохранить продукт")
        expect("Проверьте значения и актуальность версии.")
        driver.set_native_field("meal-label-comma")
        tap("Сохранить продукт")
        expect("Выбран продукт из каталога. Укажите съеденное количество и время.")
        tap("Каталог еды")
        catalog.select("DecimalFood · ManualLabel")
        expect("Углеводы: 12,5 г")
        tap("Выбрать продукт")
        print("PASS invalid overlong label value refused entirely; decimal comma stored", flush=True)

        tap("Сейчас")
        driver.set_native_field("meal-mixed")
        tap("Отправить на подтверждение")
        expect("Заполните название, положительное количество, тип и время.")
        driver.set_native_field("meal-comma")
        tap("Отправить на подтверждение")
        expect("Предложение отправлено. Откройте CORE и подтвердите факт.")
        u.launch(e.ACTS["core"])
        e.tap("core", "Проверить предложение")
        e.expect("core", "Подтвердить запись")
        for _ in range(4):
            adb("shell", "rm", "-f", u.DUMP)
            adb("shell", "uiautomator", "dump", u.DUMP, check=False)
            try:
                nodes = ElementTree.fromstring(adb("shell", "cat", u.DUMP, check=False))
                expected = "• DecimalFood: 1.5 мл"
                if any(n.get("package") == u.CORE and expected in (n.get("text") or "").splitlines()
                       for n in nodes.iter("node")):
                    break
            except ElementTree.ParseError:
                pass
            time.sleep(0.2)
        else:
            raise AssertionError("CORE did not show the exact confirmed-unit preview")
        e.tap("core", "Отмена")
        e.journal("Нет записей за этот день.")
        print("PASS mixed text not converted to a number; owner sees exact decimal volume; no confirmed record",
              flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
