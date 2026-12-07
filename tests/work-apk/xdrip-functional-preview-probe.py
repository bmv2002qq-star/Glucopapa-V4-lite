"""Only WORK technical preview, with the existing disposable local provider."""
import datetime as dt
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree as ET
from zoneinfo import ZoneInfo

spec = importlib.util.spec_from_file_location("provider", pathlib.Path(__file__).with_name("xdrip-provider-probe.py"))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
u = p.u
PREVIEW = "Показать одно показание xDrip"
INITIAL = "Проверка ещё не выполнена."
ACTIVITY = "WorkSourceStatusActivity"


def read_preview():
    until = time.monotonic() + 18
    while time.monotonic() < until:
        u.adb("shell", "rm", "-f", u.DUMP)
        u.adb("shell", "uiautomator", "dump", u.DUMP, check=False)
        try:
            root = ET.fromstring(u.adb("shell", "cat", u.DUMP, check=False))
        except ET.ParseError:
            continue
        for node in root.iter("node"):
            if node.get("package") == u.CORE:
                match = re.fullmatch(r"xDrip: 123\.5 mg/dL · (\d{2}\.\d{2} \d{2}:\d{2}:\d{2})\s+Только просмотр\. Не для расчёта доз\.",
                                     node.get("text", ""))
                if match:
                    return match.group(1)
    raise AssertionError("No original fixture value, unit, timestamp and view-only warning")


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell", "pm", "list", "packages", name) for name in (u.CORE, p.SIM)):
        raise RuntimeError("Refusing installed CORE or xDrip")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        for pkg, file in ((u.CORE, "functional/core.apk"), (p.SIM, "sim-trusted.apk")):
            if "Success" not in adb("install", str(out / file)).splitlines():
                raise AssertionError("Fixture installation failed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Состояние источника xDrip")
        u.node(u.CORE, INITIAL)
        before = p.traces()
        zone = ZoneInfo(adb("shell", "getprop", "persist.sys.timezone") or "UTC")
        lo = int(adb("shell", "date", "+%s"))
        u.click(u.CORE, PREVIEW)
        seen = read_preview()
        hi = int(adb("shell", "date", "+%s"))
        if seen not in {dt.datetime.fromtimestamp(s, zone).strftime("%d.%m %H:%M:%S") for s in range(lo - 2, hi + 1)}:
            raise AssertionError("Fixture display timestamp is outside query interval")
        if p.traces() != before + 1:
            raise AssertionError("Preview did not do exactly one read")
        record = re.search(r"ActivityRecord\{(\S+)[^\n]*" + ACTIVITY, adb("shell", "dumpsys", "activity", "activities"))
        if not record:
            raise AssertionError("Missing running preview Activity")
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
        sleep_until = time.monotonic() + 10
        while time.monotonic() < sleep_until:
            info = adb("shell", "dumpsys", "window", "windows")
            if any("mCurrentFocus=" in line and "Window{" in line and u.CORE not in line
                   for line in info.splitlines()):
                break
            time.sleep(0.3)
        else:
            raise AssertionError("Preview did not leave foreground")
        adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
            "-f", "0x10200000", "-n", u.CORE_ACTIVITY)
        u.node(u.CORE, INITIAL)
        if record.group(1) not in adb("shell", "dumpsys", "activity", "activities"):
            raise AssertionError("Preview Activity was recreated instead of resumed")
        if "123.5" in adb("shell", "cat", u.DUMP) or p.traces() != before + 1:
            raise AssertionError("Preview value survived background or provider reread")
        print("PASS one original-unit xDrip fixture preview; same Activity clears on background, no new read", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
