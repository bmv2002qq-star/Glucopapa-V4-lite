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


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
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
        e.write_form("m02", OLDER, "42", "Граммы")
        e.approve()
        e.tap("core", "Подробности записей")
        e.tap("core", link.detail_button("Еда · "))
        older_id = link.exact_meal_code()
        e.tap("core", "Закрыть")
        # The first fact is already confirmed. Clear any retained details task before staging the next draft.
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.expect("core", "Проверить предложение")
        u.launch(e.ACTS["m02"])
        e.tap("m02", "Закрыть попытку")
        e.tap("m02", "Закрыть")
        e.expect("m02", "Локальная попытка закрыта.")
        adb("shell", "am", "force-stop", e.PKGS["m02"])
        e.write_form("m02", NEWER, "63", "Граммы")
        e.approve()
        e.journal("Показано записей: 2")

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
        e.enter("m03", "Поле названия", "FixturePickerShot")
        e.enter("m03", "Поле количества", "2")
        e.tap("m03", "Выбор единицы или типа")
        tap_node(u.node(e.PKGS["m03"], "Быстрый", True))
        e.tap("m03", "Сейчас")
        e.tap("m03", "Отправить на подтверждение")
        e.expect("m03", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Показано записей: 2")
        u.launch(u.CORE_ACTIVITY)
        e.tap("core", "Проверить предложение")
        e.expect("core", "Подтвердить запись")
        link.preview_contains("Код связанной еды: " + older_id)
        e.tap("core", "Сохранить факт")
        e.expect("core", "Факт сохранён.")
        e.receipt("m03")
        e.journal("Показано записей: 3")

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
    main(pathlib.Path(sys.argv[1]))
