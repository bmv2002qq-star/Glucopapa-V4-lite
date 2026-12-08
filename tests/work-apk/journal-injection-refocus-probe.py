#!/usr/bin/env python3
"""Focused regression: injection-only journal revalidates its date after losing window focus."""
import importlib.util
import pathlib
import sys
import time

spec = importlib.util.spec_from_file_location("zone", pathlib.Path(__file__).with_name("journal-zone-probe.py"))
zone = importlib.util.module_from_spec(spec)
spec.loader.exec_module(zone)
u = zone.u


def focus_contains(text):
    until = time.monotonic() + 12
    while time.monotonic() < until:
        dump = u.adb("shell", "dumpsys", "window", "windows")
        if any("mCurrentFocus=" in line and text in line for line in dump.splitlines()):
            return
        time.sleep(0.25)
    raise AssertionError("Expected Android window focus: " + text)


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", p) for p in (u.CORE, u.M01)):
        raise RuntimeError("Refusing existing app")
    initial = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    installed = []
    try:
        first = zone.change_zone("Pacific/Honolulu")
        for name, pkg in (("core", u.CORE), ("m01", u.M01)):
            if "Success" not in adb("install", str(folder / (name + ".apk"))).splitlines():
                raise AssertionError("Install failed")
            installed.append(pkg)
        adb("shell", "input", "keyevent", "82")
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Разрешить журнал")
        u.launch(u.M01_ACTIVITY)
        u.click(u.M01, "Только инъекции")
        u.node(u.M01, "Журнал · " + str(first))
        u.node(u.M01, "Нет записей выбранного типа.")
        focus_contains(u.M01)
        pid = adb("shell", "pidof", u.M01)
        adb("shell", "cmd", "statusbar", "expand-notifications")
        focus_contains("NotificationShade")
        print("CHECK notification shade has Android window focus", flush=True)
        second = zone.change_zone("Pacific/Kiritimati")
        if second <= first:
            raise AssertionError("Fixture did not cross a local date")
        adb("shell", "cmd", "statusbar", "collapse")
        focus_contains(u.M01)
        u.node(u.M01, "Журнал · " + str(second))
        u.node(u.M01, "Нет записей выбранного типа.")
        selected = u.node(u.M01, "Только инъекции")
        if selected.get("enabled") != "false" or not pid or adb("shell", "pidof", u.M01) != pid:
            raise AssertionError("The filter or M01 process changed unexpectedly")
        print("PASS injection-only journal refreshed its date on refocus without manual refresh or relaunch", flush=True)
    finally:
        adb("shell", "cmd", "statusbar", "collapse", check=False)
        adb("shell", "cmd", "alarm", "set-timezone", initial, check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for p in reversed(installed):
            adb("uninstall", p, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
