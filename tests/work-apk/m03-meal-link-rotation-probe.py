"""Only pre-submit rotation retention; disposable Android 16 and invented data."""
import importlib.util
import pathlib
import re
import sys
import time

spec = importlib.util.spec_from_file_location(
    "picker", pathlib.Path(__file__).with_name("functional-meal-picker-probe.py")
)
picker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(picker)
e, u = picker.e, picker.u


def await_rotation(rotation):
    until = time.monotonic() + 30
    while time.monotonic() < until:
        u.adb("shell", "rm", "-f", u.DUMP)
        u.adb("shell", "uiautomator", "dump", u.DUMP, check=False)
        state = u.adb("shell", "cat", u.DUMP, check=False)
        if f'<hierarchy rotation="{rotation}">' in state:
            return
    raise AssertionError(f"Expected actual display rotation {rotation}")


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (*e.PKGS.values(), picker.FIXTURE)):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        adb("shell", "cmd", "window", "user-rotation", "lock", "0")
        for role in ("core", "m01", "m03"):
            path = folder / ("functional/core.apk" if role == "core" else role + ".apk")
            if "Success" not in adb("install", str(path)).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения инъекций"):
            e.tap("core", label)
        expected_older_id = picker.seed(folder)
        u.launch(e.ACTS["m03"])
        e.tap("m03", picker.BUTTON)
        picker.tap_node(picker.picker_rows())
        e.expect("m03", "Запись еды выбрана в CORE. Связь будет проверена при сохранении.")
        picker.enter_focused("Поле названия", "FixtureRotateShot", "text", "FixtureRotateShot")
        picker.enter_focused("Поле количества", "2", "keyevent", "KEYCODE_2")
        e.tap("m03", "Выбор единицы или типа")
        choice = u.node(e.PKGS["m03"], "Быстрый", True)
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", choice.get("bounds", "")))
        if not (x1 < x2 and y1 < y2):
            raise AssertionError("Missing usable bounds for the rapid insulin type")
        adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
        e.tap("m03", "Сейчас")
        until = time.monotonic() + 20
        timestamp = None
        while not timestamp and time.monotonic() < until:
            adb("shell", "rm", "-f", u.DUMP)
            adb("shell", "uiautomator", "dump", u.DUMP, check=False)
            timestamp = re.search(r'\stext="(\d{2}\.\d{2}\.\d{4} \d{2}:\d{2})"', adb("shell", "cat", u.DUMP, check=False))
        if not timestamp:
            raise AssertionError("Missing pre-rotation fact time")

        # Both configuration changes must retain the same process and live form.
        pid = adb("shell", "pidof", e.PKGS["m03"])
        if not pid.isdecimal():
            raise AssertionError("Expected one M03 process before rotation")
        adb("shell", "cmd", "window", "user-rotation", "lock", "1")
        await_rotation(1)
        if adb("shell", "pidof", e.PKGS["m03"]) != pid:
            raise AssertionError("M03 process changed during landscape rotation")
        e.expect("m03", "Записать уже сделанную инъекцию")
        u.node(e.PKGS["m03"], "Поле названия", True)
        adb("shell", "cmd", "window", "user-rotation", "lock", "0")
        await_rotation(0)
        if adb("shell", "pidof", e.PKGS["m03"]) != pid:
            raise AssertionError("M03 process changed during return to portrait")
        e.expect("m03", "Изменить связь с едой")
        e.expect("m03", "FixtureRotateShot")
        e.expect("m03", "2")
        e.expect("m03", "Быстрый")
        e.expect("m03", timestamp.group(1))
        e.tap("m03", "Изменить связь с едой")
        code_field = u.node(e.PKGS["m03"], "Поле кода еды")
        if code_field.get("text") != expected_older_id:
            raise AssertionError("Rotation did not preserve the exact selected association")
        e.tap("m03", "Отмена")
        picker.journal_count(2)
        print("PASS rotation preserves the unfinished M03 form and exact prior meal selection with no journal write", flush=True)
    finally:
        adb("shell", "cmd", "window", "user-rotation", "free", check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in installed[::-1]:
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
