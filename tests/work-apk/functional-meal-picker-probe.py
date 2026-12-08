"""Functional CORE → M03 explicit meal selection on a disposable Android 16."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec = importlib.util.spec_from_file_location(
    "explicit_link", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py")
)
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u

OLDER, NEWER = "FixtureOlderMeal", "FixtureNewerMeal"
PICKER = "org.glukopapa.v4.lite.working.WorkMealLinkPickerActivity"
ACTION = "org.glukopapa.v4.lite.core.action.PICK_MEAL_LINK"
BUTTON = "Выбрать запись еды в CORE"


def tap_node(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    if x1 >= x2 or y1 >= y2 or node.get("clickable") != "true":
        raise AssertionError("Control is not actionable")
    u.adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def picker_rows():
    until = time.monotonic() + 35
    while time.monotonic() < until:
        u.adb("shell", "rm", "-f", u.DUMP)
        u.adb("shell", "uiautomator", "dump", u.DUMP, check=False)
        try:
            tree = ElementTree.fromstring(u.adb("shell", "cat", u.DUMP, check=False))
        except ElementTree.ParseError:
            continue
        matches = {name: [
            n for n in tree.iter("node") if n.get("package") == u.CORE
            and n.get("enabled") == "true" and f" · {name} · " in n.get("text", "")
        ] for name in (OLDER, NEWER)}
        if all(len(nodes) == 1 for nodes in matches.values()):
            return matches[OLDER][0]
        time.sleep(0.3)
    raise AssertionError("Expected exactly one older and one newer named choice in CORE")


FIXTURE = "org.glukopapa.v4.lite.fixture.mealpicker"


def seed(folder):
    adb = u.adb
    if "Success" not in adb("install", str(folder / "functional/fixture-meal-picker.apk")).splitlines():
        raise AssertionError("Fixture install failed")
    try:
        adb("shell", "am", "force-stop", u.CORE)
        result = adb("shell", "am", "instrument", "-w", "-e", "fixture", "GP4MEALPICKER",
                     FIXTURE + "/org.glukopapa.v4.lite.working.FixtureMealPicker")
        lines = result.splitlines()
        older = re.fullmatch(r"INSTRUMENTATION_RESULT: older_id=([a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})", lines[0]) if len(lines) == 2 and lines[1] == "INSTRUMENTATION_CODE: -1" else None
        if not older:
            raise AssertionError("Expected two synthetic records and only the older code")
        return older.group(1)
    finally:
        if "Success" not in adb("uninstall", FIXTURE).splitlines():
            raise AssertionError("Fixture uninstall failed")
        if adb("shell", "pm", "list", "packages", FIXTURE):
            raise AssertionError("Fixture still present")


def journal_count(count):
    u.launch(e.ACTS["m01"])
    e.tap("m01", "7 дней")
    e.expect("m01", f"Показано записей: {count}")


def enter_focused(label, value, *command):
    pkg = e.PKGS["m03"]
    e.tap("m03", label)
    focused = u.node(pkg, label)
    if focused.get("focused") != "true" or focused.get("class") != "android.widget.EditText":
        raise AssertionError("Expected the exact M03 entry field to have focus")
    u.adb("shell", "input", *command)
    entered = u.node(pkg, value)
    if entered.get("class") != "android.widget.EditText":
        raise AssertionError("Value not found in M03 editable field")
    ime = u.adb("shell", "dumpsys", "input_method", check=False)
    if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime:
        u.adb("shell", "input", "keyevent", "4")


def main(folder, link_controls_only=False):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (*e.PKGS.values(), FIXTURE)):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role, pkg in e.PKGS.items():
            path = folder / ("functional/core.apk" if role == "core" else role + ".apk")
            if "Success" not in adb("install", str(path)).splitlines():
                raise AssertionError("APK install failed")
            installed.append(pkg)

        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал",
                      "Разрешить предложения еды", "Разрешить предложения инъекций"):
            e.tap("core", label)
        older_id = seed(folder)
        journal_count(2)

        u.launch(e.ACTS["m03"])
        e.expect("m03", BUTTON)
        # Correct explicit action/component but no authenticated activity-for-result.
        adb("shell", "am", "start", "-W", "-a", ACTION, "-n", u.CORE + "/" + PICKER)
        e.expect("m03", "Связать с записью еды")
        print("PASS direct shell launch does not reach the owner picker", flush=True)

        e.tap("m03", BUTTON)
        e.expect("core", "Выберите запись еды в CORE")
        picker_rows()
        e.tap("core", "Отмена")
        e.expect("m03", "Связать с записью еды")
        print("PASS cancel leaves the M03 fact unlinked", flush=True)

        e.tap("m03", BUTTON)
        e.expect("core", "Выберите запись еды в CORE")
        tap_node(picker_rows())
        e.expect("m03", "Запись еды выбрана в CORE. Связь будет проверена при сохранении.")
        e.expect("m03", "Изменить связь с едой")
        if link_controls_only:
            e.tap("m03", BUTTON)
            e.expect("core", "Выберите запись еды в CORE")
            e.tap("core", "Отмена")
            e.expect("m03", "Выбор отменён. Прежняя связь с едой сохранена.")
            e.tap("m03", "Изменить связь с едой")
            e.expect("m03", older_id)
            e.tap("m03", "Убрать связь")
            e.expect("m03", "Связь с едой убрана из формы. Журнал не изменён.")
            e.expect("m03", "Связать с записью еды")
            journal_count(2)
            print("PASS cancel preserved the exact selected meal; explicit unlink cleared only the draft and wrote no record", flush=True)
            return
        enter_focused("Поле названия", "FixturePickerShot", "text", "FixturePickerShot")
        enter_focused("Поле количества", "2", "keyevent", "KEYCODE_2")
        e.tap("m03", "Выбор единицы или типа")
        # Android Spinner reports the checked text itself as nonclickable; its row owns the tap.
        rapid = u.node(e.PKGS["m03"], "Быстрый", True)
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", rapid.get("bounds", "")))
        if x1 >= x2 or y1 >= y2:
            raise AssertionError("Rapid spinner row has no visible bounds")
        adb("shell", "input", "tap", str((x1 + x2)//2), str((y1 + y2)//2))
        e.expect("m03", "Быстрый")
        e.tap("m03", "Сейчас")
        e.tap("m03", "Отправить на подтверждение")
        e.expect("m03", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        journal_count(2)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core", "Проверить предложение")
        e.expect("core", "Подтвердить запись")
        link.preview_contains("Код связанной еды: " + older_id)
        e.tap("core", "Сохранить факт")
        e.expect("core", "Факт сохранён.")
        e.receipt("m03")
        journal_count(3)

        u.launch(u.CORE_ACTIVITY)
        e.tap("core", "Подробности записей")
        e.tap("core", link.detail_button("Инъекция · быстрый · "))
        link.preview_contains("Код связанной еды: " + older_id)
        e.tap("core", "Открыть связанную запись еды")
        if link.exact_meal_code() != older_id:
            raise AssertionError("Opened linked meal is not the selected original")
        e.expect("core", "Продукт: " + OLDER)
        print("PASS picked the older of two meals without copying its code; one owner-approved fact and its receipt", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in installed[::-1]:
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]), sys.argv[2:] == ["--link-controls-only"])
