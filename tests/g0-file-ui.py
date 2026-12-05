#!/usr/bin/env python3
"""Synthetic Android emulator only: exercise production SAF and installer UI."""
import argparse
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

CORE = "org.glukopapa.v4.lite.g0.core"
parser = argparse.ArgumentParser()
parser.add_argument("--module", choices=["m01","m02","m03"], default="m01")
parser.add_argument("--apk", default="artifacts/m01-b.apk")
parser.add_argument("--version", default="2")
args = parser.parse_args()
MODULE = "org.glukopapa.v4.lite.g0." + args.module
EVIDENCE = pathlib.Path("artifacts/evidence")
FILENAME = "g0-" + args.module + "-selected.apk"
REMOTE = "/sdcard/Download/" + FILENAME
EVIDENCE_NAME = "file-ui.xml" if args.module == "m01" else "file-ui-" + args.module + ".xml"

def adb(*args, check=True):
    p = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=35)
    if check and p.returncode:
        raise RuntimeError(p.stdout + p.stderr)
    return p.stdout + p.stderr

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/g0-window.xml", check=False)
    raw = adb("exec-out", "cat", "/sdcard/g0-window.xml", check=False)
    try:
        return list(ET.fromstring(raw).iter("node"))
    except ET.ParseError:
        return []

def tap(node):
    coords = [int(x) for x in re.findall(r"\d+", node.get("bounds", ""))]
    if len(coords) != 4 or coords[0] >= coords[2] or coords[1] >= coords[3]:
        raise RuntimeError("Invalid element bounds")
    adb("shell", "input", "tap", str((coords[0]+coords[2])//2), str((coords[1]+coords[3])//2))

def find(labels, seconds=45, optional=False):
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        for n in nodes():
            if n.get("enabled") == "true" and any(
                n.get(k, "").strip().casefold() in labels for k in ("text", "content-desc")
            ):
                return n
        time.sleep(0.5)
    if optional:
        return None
    raise RuntimeError("Element not found: " + str(labels))

def version():
    return re.search(r"\bversionCode=(\d+)", adb("shell", "dumpsys", "package", MODULE))

def find_module_button():
    labels = {"установить / обновить "+args.module+" из apk",
              "установить / обновить "+args.module.replace("m","м")+" из apk"}
    for _ in range(8):
        button = find(labels, seconds=3, optional=True)
        if button is not None:
            return button
        screen = adb("shell", "wm", "size")
        sizes = re.findall(r"(\d+)x(\d+)", screen)
        if not sizes:
            raise RuntimeError("Unknown screen size")
        width, height = map(int, sizes[-1])
        adb("shell","input","swipe",str(width//2),str(height*4//5),str(width//2),str(height//4),"400")
    raise RuntimeError("Selected module install button unavailable")

try:
    adb("shell", "input", "keyevent", "82")
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    adb("push", args.apk, REMOTE)
    # Only the ephemeral test device grants the source permission. Confirmation is still UI driven.
    adb("shell", "appops", "set", CORE, "REQUEST_INSTALL_PACKAGES", "allow")
    adb("shell", "am", "start", "-W", "-n", CORE+"/.MainActivity")
    tap(find_module_button())
    item = find({FILENAME}, seconds=12, optional=True)
    if item is None:
        nav = find({"show roots", "open navigation drawer", "open navigation menu", "show navigation drawer", "открыть меню навигации"})
        tap(nav)
        tap(find({"downloads", "загрузки"}))
        item = find({FILENAME})
    tap(item)
    confirmation = find({"update", "install", "обновить", "установить"})
    package = confirmation.get("package", "")
    if "packageinstaller" not in package and "permissioncontroller" not in package:
        raise RuntimeError("Confirmation is not from Android installer: "+package)
    tap(confirmation)
    end = time.monotonic() + 55
    while time.monotonic() < end:
        m = version()
        if m and m.group(1) == args.version:
            print("PASS: actual SAF selection and Android confirmation installed "+args.module.upper()+" v"+args.version)
            break
        time.sleep(1)
    else:
        raise RuntimeError("Selected module version not installed")
finally:
    adb("shell", "uiautomator", "dump", "/sdcard/g0-window.xml", check=False)
    subprocess.run(["adb", "pull", "/sdcard/g0-window.xml", str(EVIDENCE/EVIDENCE_NAME)], check=False)
    adb("shell", "rm", "-f", REMOTE, "/sdcard/g0-window.xml", check=False)
    adb("shell", "appops", "set", CORE, "REQUEST_INSTALL_PACKAGES", "default", check=False)
