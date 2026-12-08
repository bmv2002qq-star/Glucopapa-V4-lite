"""Ordinary M02 on a clean API36 emulator: accept native date and time, never submit."""
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui
PACKAGE = e.PKGS["m02"]
LAST = {}


def snapshot(stage):
    adb = u.adb
    adb("shell", "rm", "-f", u.DUMP)
    result = adb("shell", "uiautomator", "dump", u.DUMP, check=False)
    xml = adb("shell", "cat", u.DUMP, check=False)
    try:
        nodes = list(ElementTree.fromstring(xml).iter("node"))
    except ElementTree.ParseError:
        nodes = []
    LAST[stage] = (result, nodes)
    return nodes


def focus():
    return [line.strip() for line in u.adb("shell", "dumpsys", "window", check=False).splitlines()
            if "mCurrentFocus=" in line or "mFocusedApp=" in line]


def diagnostic():
    print("Focused window at failure:", focus(), flush=True)
    for stage, (result, nodes) in LAST.items():
        print(f"{stage}: {result}", flush=True)
        selected = [node for node in nodes if (node.get("package") in (PACKAGE, "android")
                    and (node.get("resource-id") or node.get("text") or node.get("clickable") == "true"))]
        for node in selected[:90]:
            print(" ", {key: node.get(key) for key in ("package", "class", "resource-id", "text",
                   "content-desc", "enabled", "clickable", "bounds")}, flush=True)
    print(u.adb("logcat", "-d", "-b", "crash", "-t", "30", check=False), flush=True)


def bounds(node):
    match = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not match:
        raise AssertionError("No valid control bounds")
    x1, y1, x2, y2 = map(int, match.groups())
    if x1 >= x2 or y1 >= y2:
        raise AssertionError("Empty control bounds")
    return x1, y1, x2, y2


def tap(node):
    if node.get("enabled") != "true" or node.get("clickable") != "true":
        raise AssertionError("Target control is not enabled and clickable")
    x1, y1, x2, y2 = bounds(node)
    u.adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def open_picker():
    # Ordinary M02 can place its date action below the first fold on a small screen.
    size = re.findall(r"(\d+)x(\d+)", u.adb("shell", "wm", "size"))
    if not size:
        raise AssertionError("Missing emulator display size")
    width, height = map(int, size[-1])
    for _ in range(4):
        for node in snapshot("before-date-tap"):
            if node.get("package") == PACKAGE and (node.get("text") or "").casefold() == "другое время":
                _, y1, _, y2 = bounds(node)
                if y2 - y1 >= min(28, height // 25) and y2 < height - height // 20:
                    print("Before date tap:", focus(), flush=True)
                    tap(node)
                    return
        u.adb("shell", "input", "swipe", str(width // 2), str(height * 77 // 100),
              str(width // 2), str(height * 50 // 100), "350")
    raise AssertionError("Could not reveal M02's date/time action")


def control(nodes, name):
    choices = [node for node in nodes if node.get("package") in (PACKAGE, "android")
               and node.get("resource-id") == "android:id/" + name]
    return choices[0] if len(choices) == 1 else None


def wait_dialog(stage, is_dialog):
    end = time.monotonic() + 20
    recognized = False
    while time.monotonic() < end:
        nodes = snapshot(stage)
        if is_dialog(nodes):
            recognized = True
            button = control(nodes, "button1")
            if button is not None and button.get("enabled") == "true" and button.get("clickable") == "true":
                if not any(PACKAGE in row for row in focus() if row.startswith("mCurrentFocus=")):
                    raise AssertionError(stage + " does not have M02 window focus")
                return nodes, button
        time.sleep(0.25)
    raise AssertionError(stage + (": positive control unavailable" if recognized else ": native dialog not recognized"))


def calendar(nodes):
    return (any(node.get("package") in (PACKAGE, "android") and node.get("class") == "android.widget.DatePicker"
                for node in nodes) or control(nodes, "date_picker_header_year") is not None)


def clock(nodes):
    return control(nodes, "hours") is not None and control(nodes, "minutes") is not None


def run(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16 emulator")
    if adb("shell", "pm", "list", "packages", PACKAGE):
        raise RuntimeError("Refusing to replace an existing app")
    previous = adb("shell", "settings", "get", "system", "time_12_24")
    installed = False
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "system", "time_12_24", "24")
        if "Success" not in adb("install", str(folder / "m02.apk")):
            raise RuntimeError("Install not confirmed")
        installed = True
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Подтверждение проходит в CORE.")
        day = adb("shell", "date", "+%d.%m.%Y")
        open_picker()
        _, date_ok = wait_dialog("after-date-tap", calendar)
        tap(date_ok)
        nodes, time_ok = wait_dialog("after-date-confirm", clock)
        hour = int(control(nodes, "hours").get("text", "").strip())
        minute = int(control(nodes, "minutes").get("text", "").strip())
        if not 0 <= hour <= 24 or not 0 <= minute <= 59:
            raise AssertionError("Clock values outside native 24-hour bounds")
        tap(time_ok)
        if day != adb("shell", "date", "+%d.%m.%Y"):
            raise AssertionError("Fixture crossed local midnight; use a stable local day")
        label = f"{day} {hour % 24:02d}:{minute:02d}"
        e.expect("m02", label)
        print("PASS M02 accepted the exact native calendar date and visible clock time: " + label, flush=True)
    except Exception:
        if installed:
            snapshot("failure-final")
            diagnostic()
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        if installed:
            adb("uninstall", PACKAGE, check=False)
        if previous == "null":
            adb("shell", "settings", "delete", "system", "time_12_24", check=False)
        else:
            adb("shell", "settings", "put", "system", "time_12_24", previous, check=False)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: m02-native-time-accept-probe.py ARTIFACTS")
    run(pathlib.Path(sys.argv[1]))
