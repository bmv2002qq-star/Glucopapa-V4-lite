#!/usr/bin/env python3
"""Owner-only detail and summary views use the new Android date without reopening CORE."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("journal_zone", pathlib.Path(__file__).with_name("journal-zone-probe.py"))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)
u = m.u

def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if adb("shell", "pm", "list", "packages", u.CORE):
        raise RuntimeError("Refusing existing CORE")
    initial = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    installed = False
    try:
        first = m.change_zone("Pacific/Honolulu")
        adb("install", str(folder / "core.apk"))
        installed = True
        adb("shell", "input", "keyevent", "82")
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Подробности записей")
        u.node(u.CORE, f"{first} · За этот день нет записей.")
        second = m.change_zone("Pacific/Kiritimati")
        if second <= first:
            raise AssertionError("Fixture did not cross a local date")
        u.click(u.CORE, "Обновить день")
        u.node(u.CORE, f"{second} · За этот день нет записей.")
        u.click(u.CORE, "Итоги питания")
        row = u.node(u.CORE, "За выбранный день", True)
        x0, y0, x1, y1 = map(int, re.findall(r"\d+", row.get("bounds")))
        adb("shell", "input", "tap", str((x0+x1)//2), str((y0+y1)//2))
        u.node(u.CORE, f"Записи с {second} по {second}")
        u.node(u.CORE, "Нет записанной еды за этот период.")
        print("PASS CORE detail date and nutrition period both follow Android timezone without relaunch", flush=True)
    finally:
        adb("shell", "cmd", "alarm", "set-timezone", initial, check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        if installed:
            adb("uninstall", u.CORE, check=False)

if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
