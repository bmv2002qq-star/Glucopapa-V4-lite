"""Verify pending catalog recovery controls on a small Android 16 display."""
import importlib.util
import pathlib
import re
import sys
import time

HERE = pathlib.Path(__file__).parent


def load(stem):
    spec = importlib.util.spec_from_file_location(stem, HERE / (stem + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


volume = load("catalog-volume-fact-probe")
u, e = volume.u, volume.e


def in_view(label, enabled):
    row=u.node(e.PKGS["m02"], label, enabled)
    if row.get("enabled")!=str(enabled).lower():
        raise AssertionError(f"Wrong enabled state for {label}")
    x1,y1,x2,y2=map(int,re.findall(r"\d+",row.get("bounds","")))
    if not (0<=x1<x2<=320 and 0<=y1<y2<=640 and y2-y1>=40):
        raise AssertionError(f"Clipped action: {label}: {(x1,y1,x2,y2)}")


def enter_catalog(label, value):
    e.tap("m02",label)
    # On the emulator, wait for the exact input to be present after focus/IME changes.
    u.node(e.PKGS["m02"],label,True)
    time.sleep(0.35)
    u.adb("shell","input","text",value)
    e.expect("m02",value)
    state=u.adb("shell","dumpsys","input_method",check=False)
    if "mInputShown=true" in state or "mIsInputViewShown=true" in state:
        u.adb("shell","input","keyevent","4")


def run(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16 emulator")
    if adb("shell","wm","size").split()[-1]!="320x640":
        raise RuntimeError("Expected exact 320x640 emulator display")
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
        enter_catalog("Название продукта", "Seed")
        enter_catalog("Источник на этикетке", "Label")
        e.tap("m02", "Единица каталога")
        volume.case.select("На 100 мл")
        for label, value in (("Углеводы на 100", "2"), ("Белки на 100", "0"),
                             ("Жиры на 100", "4"), ("ккал на 100", "8")):
            enter_catalog(label, value)
        e.tap("m02", "Сохранить продукт")
        e.expect("m02", "Выбран продукт из каталога. Укажите съеденное количество и время.")
        e.enter("m02", "Поле количества", "5")
        e.tap("m02", "Сейчас")
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        for label in ("Открыть CORE", "Проверить квитанцию"):
            in_view(label, True)
        for label in ("Поле названия", "Поле количества"):
            if u.node(e.PKGS["m02"],label).get("enabled")!="false":
                raise AssertionError(f"Pending catalog form unlocked {label}")
        e.tap("m02", "Открыть CORE")
        e.tap("core", "Проверить предложение")
        e.expect("core", "Подтвердить запись")
        e.tap("core", "Сохранить факт")
        e.expect("core", "Факт сохранён.")
        # CORE was opened inside M02’s task; leave it via Back before restarting M02.
        adb("shell","input","keyevent","4")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        adb("shell", "am", "force-stop", e.PKGS["m02"])
        u.launch(e.ACTS["m02"])
        for label in ("Открыть CORE", "Проверить квитанцию"):
            in_view(label, True)
        e.tap("m02", "Проверить квитанцию")
        e.expect("m02", "Для этой попытки найдена квитанция CORE. Запись проверяйте в Журнале.")
        in_view("Запись подтверждена", False)
        in_view("Проверить квитанцию", True)
        xml=adb("shell","cat",u.DUMP)
        if "Открыть CORE" in xml or "Повторить тот же запрос" in xml:
            raise AssertionError("Shortcut or actionable resend stayed visible after receipt")
        e.journal("Показано записей: 1")
        print("PASS 320x640 M02 pending shortcut and receipt unclipped; explicit CORE save, authentic receipt and one journal row",flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: m02-pending-actions-probe.py ARTIFACTS")
    run(pathlib.Path(sys.argv[1]))
