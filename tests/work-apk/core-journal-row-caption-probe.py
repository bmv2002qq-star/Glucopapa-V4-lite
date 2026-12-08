"""One Android 16 check: exact selection of two same-minute CORE journal rows."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec = importlib.util.spec_from_file_location(
    "link", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u


def field(resource):
    adb = u.adb
    end = time.monotonic() + 20
    while time.monotonic() < end:
        adb("shell", "rm", "-f", u.DUMP)
        adb("shell", "uiautomator", "dump", u.DUMP, check=False)
        try:
            root = ElementTree.fromstring(adb("shell", "cat", u.DUMP, check=False))
        except ElementTree.ParseError:
            continue
        for node in root.iter("node"):
            if node.get("package") == e.PKGS["m02"] and node.get("resource-id") == resource:
                if node.get("enabled") == "true":
                    return node
    raise AssertionError("Native time field not found: " + resource)


def tap_node(node):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    if not x1 < x2 or not y1 < y2:
        raise AssertionError("Invalid native control bounds")
    u.adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def set_midnight():
    # Android 16 platform DatePicker/TimePicker IDs avoid locale-dependent captions.
    e.tap("m02", "Другое время")
    tap_node(field("android:id/button1"))
    tap_node(field("android:id/toggle_mode"))
    for resource in ("android:id/input_hour", "android:id/input_minute"):
        node = field(resource)
        tap_node(node)
        time.sleep(0.35)
        u.adb("shell", "input", "keyevent", "KEYCODE_MOVE_END", "KEYCODE_DEL", "KEYCODE_DEL")
        u.adb("shell", "input", "text", "0")
        if field(resource).get("text") not in ("0", "00"):
            raise AssertionError("Native picker did not accept zero: " + resource)
    tap_node(field("android:id/button1"))
    date = u.adb("shell", "date", "+%d.%m.%Y")
    e.expect("m02", date + " 00:00")


def record(name):
    u.launch(e.ACTS["m02"])
    e.expect("m02", "Подтверждение проходит в CORE.")
    for label,value in (("Поле названия",name),("Поле количества","7")):
        e.tap("m02",label)
        u.node(e.PKGS["m02"],label,True)
        time.sleep(0.35)
        u.adb("shell","input","text",value)
        e.expect("m02",value)
    e.tap("m02", "Выбор единицы или типа")
    tap_node(u.node(e.PKGS["m02"], "Граммы", True))
    set_midnight()
    e.tap("m02", "Отправить на подтверждение")
    e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
    e.approve()
    e.receipt("m02")
    e.tap("m02", "Закрыть попытку")
    e.tap("m02", "Закрыть")
    e.expect("m02", "Локальная попытка закрыта.")
    u.adb("shell","am","force-stop",e.PKGS["m02"])


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Clean Android 16 emulator required")
    roles = ("core", "m02")
    if any(adb("shell", "pm", "list", "packages", e.PKGS[r]) for r in roles):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        adb("shell", "settings", "put", "system", "time_12_24", "24")
        for role in roles:
            if "Success" not in adb("install", str(out / (role + ".apk"))):
                raise RuntimeError("Install not confirmed: " + role)
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for text in ("Создать локальный профиль", "Разрешить предложения еды"):
            e.tap("core", text)
        for name in ("CaptionAlpha", "CaptionBeta"):
            record(name)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core", "Подробности записей")
        codes = {}
        for name in ("CaptionAlpha", "CaptionBeta", "CaptionAlpha"):
            e.tap("core", "Еда · 00:00. 00:00:00 · " + name)
            e.expect("core", "Продукт: " + name)
            code = link.exact_meal_code()
            if name in codes and codes[name] != code:
                raise AssertionError("Same owner row opened a different code")
            codes[name] = code
            e.tap("core", "Закрыть")
        if len(set(codes.values())) != 2:
            raise AssertionError("Two owner rows have same fact code")
        print("PASS same-minute owner CORE rows show distinct captions and select exact stable codes", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
