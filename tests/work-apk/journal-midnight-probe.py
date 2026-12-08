#!/usr/bin/env python3
"""Exercise an actual midnight on a disposable API 36 emulator, not real records."""
from datetime import datetime, time as day_time, timedelta, timezone
import importlib.util
import pathlib
import sys
import time

spec = importlib.util.spec_from_file_location("zone", pathlib.Path(__file__).with_name("journal-zone-probe.py"))
zone = importlib.util.module_from_spec(spec)
spec.loader.exec_module(zone)
u = zone.u


def set_epoch(adb, target, check=True):
    adb("shell", "cmd", "alarm", "set-time", str(target * 1000), check=check)
    if check and abs(int(adb("shell", "date", "+%s")) - target) > 2:
        raise AssertionError("Emulator clock did not accept the test time")


def advance_through_midnight(adb, day):
    next_day = day + timedelta(days=1)
    boundary = int(datetime.combine(next_day, day_time.min, tzinfo=timezone.utc).timestamp())
    set_epoch(adb, boundary - 8)
    deadline = time.monotonic() + 16
    while time.monotonic() < deadline:
        if int(adb("shell", "date", "+%s")) >= boundary:
            return next_day
        time.sleep(0.3)
    raise AssertionError("Emulator did not cross midnight naturally")


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", p) for p in (u.CORE, u.M01)):
        raise RuntimeError("Refusing existing app")
    old_zone = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    old_auto = adb("shell", "settings", "get", "global", "auto_time")
    base_epoch = int(adb("shell", "date", "+%s"))
    started = time.monotonic()
    installed = []
    clock_changed = False
    try:
        today = zone.change_zone("Etc/UTC")
        adb("shell", "settings", "put", "global", "auto_time", "0")
        for name, pkg in (("core", u.CORE), ("m01", u.M01)):
            if "Success" not in adb("install", str(folder / (name + ".apk"))).splitlines():
                raise AssertionError("Install failed")
            installed.append(pkg)
        adb("shell", "input", "keyevent", "82")
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Разрешить журнал")
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01, "Журнал · " + str(today))
        u.node(u.M01, "Нет записей за этот день.")
        clock_changed = True
        tomorrow = advance_through_midnight(adb, today)
        u.node(u.M01, "Журнал · " + str(tomorrow))
        u.node(u.M01, "Нет записей за этот день.")
        u.click(u.M01, "Предыдущий день")
        u.node(u.M01, "Журнал · " + str(today))
        advance_through_midnight(adb, tomorrow)
        # Wait for the real system broadcast to reach the app without tapping Refresh.
        time.sleep(3)
        u.node(u.M01, "Журнал · " + str(today))
        print("PASS journal advances Today at midnight and preserves selected archive at the next midnight", flush=True)
    finally:
        if clock_changed:
            set_epoch(adb, base_epoch + int(time.monotonic() - started), check=False)
        adb("shell", "cmd", "alarm", "set-timezone", old_zone, check=False)
        if old_auto in ("0", "1"):
            adb("shell", "settings", "put", "global", "auto_time", old_auto, check=False)
        else:
            adb("shell", "settings", "delete", "global", "auto_time", check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for p in reversed(installed):
            adb("uninstall", p, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
