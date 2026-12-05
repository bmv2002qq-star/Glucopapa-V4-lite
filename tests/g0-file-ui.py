#!/usr/bin/env python3
"""Synthetic Android emulator only: exercise production SAF and installer UI."""
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

CORE = "org.glukopapa.v4.lite.g0.core"
M01 = "org.glukopapa.v4.lite.g0.m01"
EVIDENCE = pathlib.Path("artifacts/evidence")
REMOTE = "/sdcard/Download/g0-m01-b.apk"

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
    return re.search(r"\bversionCode=(\d+)", adb("shell", "dumpsys", "package", M01))

try:
    adb("shell", "input", "keyevent", "82")
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    adb("push", "artifacts/m01-b.apk", REMOTE)
    # Only the ephemeral test device grants the source permission. Confirmation is still UI driven.
    adb("shell", "appops", "set", CORE, "REQUEST_INSTALL_PACKAGES", "allow")
    adb("shell", "am", "start", "-W", "-n", CORE+"/.MainActivity")
    tap(find({"установить / обновить м01 из apk"}))
    item = find({"g0-m01-b.apk"}, seconds=12, optional=True)
    if item is None:
        nav = find({"show roots", "open navigation drawer", "open navigation menu", "show navigation drawer", "открыть меню навигации"})
        tap(nav)
        tap(find({"downloads", "загрузки"}))
        item = find({"g0-m01-b.apk"})
    tap(item)
    confirmation = find({"update", "install", "обновить", "установить"})
    package = confirmation.get("package", "")
    if "packageinstaller" not in package and "permissioncontroller" not in package:
        raise RuntimeError("Confirmation is not from Android installer: "+package)
    tap(confirmation)
    end = time.monotonic() + 55
    while time.monotonic() < end:
        m = version()
        if m and m.group(1) == "2":
            print("PASS: actual SAF selection and Android confirmation installed M01 v2")
            break
        time.sleep(1)
    else:
        raise RuntimeError("M01 v2 not installed")
finally:
    adb("shell", "uiautomator", "dump", "/sdcard/g0-window.xml", check=False)
    subprocess.run(["adb", "pull", "/sdcard/g0-window.xml", str(EVIDENCE/"file-ui.xml")], check=False)
    adb("shell", "rm", "-f", REMOTE, "/sdcard/g0-window.xml", check=False)
    adb("shell", "appops", "set", CORE, "REQUEST_INSTALL_PACKAGES", "default", check=False)
