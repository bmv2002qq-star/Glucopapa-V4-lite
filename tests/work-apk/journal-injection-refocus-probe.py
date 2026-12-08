#!/usr/bin/env python3
"""Focused regression: injection-only journal revalidates its date after losing window focus."""
import importlib.util
import pathlib
import re
import sys
import time

spec = importlib.util.spec_from_file_location("zone", pathlib.Path(__file__).with_name("journal-zone-probe.py"))
zone = importlib.util.module_from_spec(spec)
spec.loader.exec_module(zone)
u = zone.u


def focus_contains(text):
    until = time.monotonic() + 12
    focus = []
    while time.monotonic() < until:
        dump = u.adb("shell", "dumpsys", "window")
        focus = re.findall(r"(?m)^\s*mCurrentFocus=(.*)$", dump)
        if not focus:
            focus = re.findall(r"(?m)^\s*mFocusedWindow=(.*)$", dump)
        if any(text in entry or (text == "NotificationShade" and "com.android.systemui" in entry)
               for entry in focus):
            return
        time.sleep(0.25)
    raise AssertionError(f"Expected focus {text!r}; observed {focus!r}")


def resumed_record(expected=None):
    until = time.monotonic() + 10
    records = []
    while time.monotonic() < until:
        dump = u.adb("shell", "dumpsys", "activity", "activities")
        records = list(dict.fromkeys(re.findall(
            r"(?m)^\s*(?:topResumedActivity|mTopResumedActivity|mResumedActivity)\s*[:=]\s*ActivityRecord\{(\S+)\s+u\d+\s+([^ }\s]+)", dump)))
        if len(records) == 1 and records[0][1].startswith(u.M01 + "/") and (expected is None or records[0] == expected):
            return records[0]
        time.sleep(0.25)
    raise AssertionError(f"The same M01 activity must stay resumed: {records!r}")


def main(folder, coverage=False):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", p) for p in (u.CORE, u.M01)):
        raise RuntimeError("Refusing existing app")
    initial = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    installed = []
    try:
        if coverage:
            adb("shell", "wm", "size", "320x640")
            adb("shell", "wm", "density", "160")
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
        if coverage:
            u.click(u.M01, "О данных")
            u.node(u.M01, "Что показывает журнал")
            u.node(u.M01, "В журнале показываются подтверждённые записи еды и инъекций. История глюкозы сюда не поступает. Пустой журнал не означает, что показаний нет.")
            u.click(u.M01, "Закрыть")
            u.node(u.M01, "Нет записей выбранного типа.")
            if u.node(u.M01, "Только инъекции").get("enabled") != "false":
                raise AssertionError("Help changed the filter")
            print("PASS compact journal explains absent CGM history separately from the empty filtered journal", flush=True)
            return
        focus_contains(u.M01)
        original = resumed_record()
        pid = adb("shell", "pidof", u.M01)
        adb("shell", "cmd", "statusbar", "expand-notifications")
        focus_contains("NotificationShade")
        resumed_record(original)
        print("CHECK notification shade has Android window focus", flush=True)
        second = zone.change_zone("Pacific/Kiritimati")
        if second <= first:
            raise AssertionError("Fixture did not cross a local date")
        adb("shell", "cmd", "statusbar", "collapse")
        focus_contains(u.M01)
        resumed_record(original)
        u.node(u.M01, "Журнал · " + str(second))
        u.node(u.M01, "Нет записей выбранного типа.")
        selected = u.node(u.M01, "Только инъекции")
        if selected.get("enabled") != "false" or not pid or adb("shell", "pidof", u.M01) != pid:
            raise AssertionError("The filter or M01 process changed unexpectedly")
        print("PASS injection-only journal refreshed its date on refocus without manual refresh or relaunch", flush=True)
    finally:
        if coverage:
            adb("shell", "wm", "size", "reset", check=False)
            adb("shell", "wm", "density", "reset", check=False)
        adb("shell", "cmd", "statusbar", "collapse", check=False)
        adb("shell", "cmd", "alarm", "set-timezone", initial, check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for p in reversed(installed):
            adb("uninstall", p, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]), len(sys.argv) == 3 and sys.argv[2] == "--coverage")
