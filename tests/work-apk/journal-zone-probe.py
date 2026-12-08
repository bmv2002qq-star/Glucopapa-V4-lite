#!/usr/bin/env python3
"""A real timezone change in a disposable Android 16, no seeded journal."""
from datetime import datetime, timedelta
import importlib.util
import pathlib
import sys
from zoneinfo import ZoneInfo

spec = importlib.util.spec_from_file_location("boot", pathlib.Path(__file__).with_name("boot-probe.py"))
u = importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)


def change_zone(zone):
    u.adb("shell", "cmd", "alarm", "set-timezone", zone)
    if u.adb("shell", "getprop", "persist.sys.timezone") != zone:
        raise AssertionError("Android did not change the zone")
    return datetime.fromtimestamp(int(u.adb("shell", "date", "+%s")), ZoneInfo(zone)).date()


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", p) for p in (u.CORE, u.M01)):
        raise RuntimeError("Refusing existing app")
    initial = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    installed = []
    try:
        first = change_zone("Pacific/Honolulu")
        for name, pkg in (("core", u.CORE), ("m01", u.M01)):
            adb("install", str(folder / (name + ".apk")))
            installed.append(pkg)
        adb("shell", "input", "keyevent", "82")
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Разрешить журнал")
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01, "Журнал · " + str(first))
        u.node(u.M01, "Нет записей за этот день.")
        u.click(u.M01, "Только инъекции")
        u.node(u.M01, "Нет записей выбранного типа.")
        pid = adb("shell", "pidof", u.M01)
        if not pid.isdecimal():
            raise AssertionError("Expected one foreground journal process")
        second = change_zone("Pacific/Kiritimati")
        if second <= first:
            raise AssertionError("Fixture zones did not cross a local date")
        u.node(u.M01, "Журнал · " + str(second))
        u.node(u.M01, "Нет записей выбранного типа.")
        if u.node(u.M01, "Только инъекции").get("enabled") != "false":
            raise AssertionError("Zone change reset the filter")
        for offset in (1, 2, 3):
            u.click(u.M01, "Предыдущий день")
            archived = second - timedelta(days=offset)
            u.node(u.M01, "Журнал · " + str(archived))
        change_zone("Pacific/Honolulu")
        u.node(u.M01, "Журнал · " + str(archived))
        u.node(u.M01, "Нет записей выбранного типа.")
        if adb("shell", "pidof", u.M01) != pid:
            raise AssertionError("Journal process restarted")
        print("PASS focused journal follows the Android timezone broadcast without manual reload and keeps the archived date and filter", flush=True)
    finally:
        adb("shell", "cmd", "alarm", "set-timezone", initial, check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for p in reversed(installed):
            adb("uninstall", p, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
