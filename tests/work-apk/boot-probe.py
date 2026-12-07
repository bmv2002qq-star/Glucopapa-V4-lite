#!/usr/bin/env python3
"""API 36, throwaway emulator only. Installs production-shaped APKs without instrumentation."""
import argparse
import pathlib
import re
import subprocess
import time
from xml.etree import ElementTree


CORE = "org.glukopapa.v4.lite.core"
M01 = "org.glukopapa.v4.lite.m01"
CORE_ACTIVITY = CORE + "/org.glukopapa.v4.lite.working.WorkCoreActivity"
M01_ACTIVITY = M01 + "/.WorkJournalActivity"
DUMP = "/data/local/tmp/v4-work-boot-probe.xml"


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True, timeout=45).stdout.strip()


def launch(component):
    result = adb("shell", "am", "start", "-W", "-n", component)
    if "Error:" in result or "Status: ok" not in result:
        raise RuntimeError("Activity did not start: " + component)


def node(package, label, require_enabled=False):
    until = time.monotonic() + 35
    last = []
    while time.monotonic() < until:
        adb("shell", "rm", "-f", DUMP)
        adb("shell", "uiautomator", "dump", DUMP, check=False)
        markup = adb("shell", "cat", DUMP, check=False)
        try:
            root = ElementTree.fromstring(markup)
        except ElementTree.ParseError:
            time.sleep(0.3)
            continue
        last = [(n.get("text"),n.get("bounds"),n.get("enabled")) for n in root.iter("node")
                if n.get("package")==package and n.get("text")]
        for n in root.iter("node"):
            if n.get("package") == package and any((n.get(k) or "").casefold()==label.casefold() for k in ("text","content-desc")):
                if not require_enabled or n.get("enabled") == "true":
                    return n
        time.sleep(0.3)
    raise AssertionError(f"Expected {package} state {label!r}; visible nodes: {last!r}")


def click(package, label):
    n = node(package, label, True)
    coords = re.findall(r"\d+", n.get("bounds") or "")
    if len(coords) != 4:
        raise AssertionError("Button bounds unavailable")
    x1, y1, x2, y2 = map(int, coords)
    x,y=(x1+x2)//2,(y1+y2)//2
    if n.get("clickable") != "true" or x1 >= x2 or y1 >= y2:
        raise AssertionError(f"Not an enabled clickable control: {label}, bounds {coords}")
    print(f"UI action: {label} ({x},{y})",flush=True)
    adb("shell", "input", "tap", str(x), str(y))


def main():
    p = argparse.ArgumentParser()
    p.add_argument("apk_dir", type=pathlib.Path)
    p.add_argument("--upgrade", action="store_true")
    args = p.parse_args()
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable API 36 emulator")
    for name in [CORE, M01]:
        if adb("shell", "pm", "list", "packages", name):
            raise RuntimeError("Refusing to touch an existing app: " + name)
    print("Display: "+adb("shell","wm","size"),flush=True)
    adb("shell", "input", "keyevent", "82")
    installed = []
    try:
        for name, file in [(CORE,"core.apk"),(M01,"m01.apk")]:
            adb("install", str(args.apk_dir / file))
            installed.append(name)
        launch(M01_ACTIVITY)
        node(M01, "Нет доступа к журналу.")
        print("PASS no access by default")
        launch(CORE_ACTIVITY)
        node(CORE, "Локальный профиль не создан.")
        click(CORE, "Создать локальный профиль")
        node(CORE, "Доступ к журналу отключён.")
        click(CORE, "Разрешить журнал")
        node(CORE, "Доступ к журналу разрешён.")
        click(CORE, "Открыть журнал")
        node(M01, "Нет записей за этот день.")
        if args.upgrade:
            def version(package):
                m = re.search(r"\bversionCode=(\d+)", adb("shell","dumpsys","package",package))
                if not m:
                    raise AssertionError("Missing installed versionCode")
                return int(m[1])
            if (version(CORE),version(M01))!=(1,1):
                raise AssertionError("Unexpected baseline versions")
            adb("install","-r",str(args.apk_dir / "upgrade" / "m01.apk"))
            if (version(CORE),version(M01))!=(1,2):
                raise AssertionError("Expected only the journal to update")
            launch(M01_ACTIVITY)
            node(M01,"Нет записей за этот день.")
            launch(CORE_ACTIVITY)
            node(CORE,"Доступ к журналу разрешён.")
            print("PASS only M01 updated to v2; CORE v1 and owner grant retained; journal available",flush=True)
        print("PASS explicit owner activation connects an empty journal")
        adb("shell", "am", "force-stop", M01)
        adb("shell", "am", "force-stop", CORE)
        launch(M01_ACTIVITY)
        node(M01, "Нет записей за этот день.")
        print("PASS grant survives process restart")
        launch(CORE_ACTIVITY)
        click(CORE, "Отключить журнал")
        node(CORE, "Доступ к журналу отключён.")
        adb("shell", "am", "force-stop", M01)
        launch(M01_ACTIVITY)
        node(M01, "Нет доступа к журналу.")
        print("PASS revocation closes access")
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", DUMP, check=False)
        for name in reversed(installed):
            adb("uninstall", name, check=False)


if __name__ == "__main__":
    main()
