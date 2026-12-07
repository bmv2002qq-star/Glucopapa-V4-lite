#!/usr/bin/env python3
"""Check exact decimal entry and safe rejection before any proposal on QA Android."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui
DRIVER = "org.glukopapa.v4.lite.test.inputdriver"
REJECT = "Введите фактически записанное количество в ЕД: одно число, без букв. Дробь можно ввести через запятую или точку."
MISSING = "Укажите название, выберите тип и время уже сделанной инъекции."


def set_native_field(fixture):
    out = u.adb("shell", "am", "instrument", "-w", "-e", "fixture", fixture, DRIVER+"/.ExactFieldInput")
    if "INSTRUMENTATION_RESULT: result=PASS" not in out or "INSTRUMENTATION_CODE: -1" not in out:
        raise AssertionError("Native test input did not complete: "+out)


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (*e.PKGS.values(), DRIVER)):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("install", str(folder / "fixture-input-driver.apk"))
        installed.append(DRIVER)
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role in ("core", "m01", "m03"):
            pkg = e.PKGS[role]
            adb("install", str(folder / (role + ".apk")))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core", "Создать локальный профиль")
        e.tap("core", "Разрешить журнал")
        e.tap("core", "Разрешить предложения инъекций")
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Подтверждение проходит в CORE.")
        set_native_field("name")
        set_native_field("mixed")
        e.tap("m03", "Сейчас")
        e.tap("m03", "Отправить на подтверждение")
        e.expect("m03", REJECT)
        set_native_field("comma")
        e.tap("m03", "Отправить на подтверждение")
        e.expect("m03", MISSING)
        print("PASS mixed input and no selected class cannot submit", flush=True)
        e.journal("Нет записей за этот день.")
        adb("shell", "am", "force-stop", e.PKGS["m03"])
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Подтверждение проходит в CORE.")
        # Select the class before touching any edit field; a soft keyboard can never cover the menu.
        e.tap("m03", "Выбор единицы или типа")
        selected = u.node(e.PKGS["m03"], "Быстрый", True)
        a, b, c, d = map(int, re.findall(r"\d+", selected.get("bounds")))
        adb("shell", "input", "tap", str((a+c)//2), str((b+d)//2))
        e.expect("m03", "Быстрый")
        e.tap("m03", "Сейчас")
        set_native_field("name")
        set_native_field("comma")
        e.expect("m03", "Быстрый")
        e.expect("m03", "1,5")
        e.tap("m03", "Отправить на подтверждение")
        e.expect("m03", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Нет записей за этот день.")
        e.approve()
        e.receipt("m03")
        e.journal("Показано записей: 1")
        adb("shell", "am", "force-stop", e.PKGS["core"])
        u.launch(e.ACTS["core"])
        e.tap("core", "Подробности записей")
        spec = importlib.util.spec_from_file_location("cls_probe", pathlib.Path(__file__).with_name("injection-class-probe.py"))
        probe = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(probe)
        e.tap("core", probe.detail_button("Инъекция · быстрый · "))
        e.expect("core", "Записано: 1.5 ЕД")
        print("PASS nonnumeric input was not reinterpreted; missing class did not submit; comma quantity was saved exactly with owner receipt")
    except Exception:
        print(adb("logcat", "-d", "-b", "crash", "-t", "40", check=False), flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
