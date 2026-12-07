#!/usr/bin/env python3
"""Check the native permission denial for the pinned simulator on disposable Android 16."""
import importlib.util
import pathlib
import sys

common = pathlib.Path(__file__).resolve().parents[1] / "xdrip-provider-probe.py"
spec = importlib.util.spec_from_file_location("provider_probe", common)
probe = importlib.util.module_from_spec(spec)
spec.loader.exec_module(probe)
u = probe.u


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell", "pm", "list", "packages", p) for p in (u.CORE, probe.SIM)):
        raise RuntimeError("Refusing to touch installed CORE or xDrip")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        for file, package in (("core.apk", u.CORE), ("sim-trusted.apk", probe.SIM)):
            adb("install", str(folder / file))
            installed.append(package)
        reads_before = probe.traces()
        probe.begin()
        u.node(u.CORE, "xDrip не разрешил чтение.")
        if probe.traces() != reads_before:
            raise AssertionError("Read permission denial let the call reach provider query()")
        dump = adb("shell", "cat", u.DUMP)
        if any(value in dump for value in ("123.5", "123,5", "xDrip вернул недавнее показание.")):
            raise AssertionError("Permission denial displayed a sample or a successful source status")
        print("PASS Android signature read permission denied a pinned source before query(); no display value", flush=True)
    except Exception:
        print(adb("logcat", "-d", "-b", "crash", "-t", "40", check=False), flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for package in reversed(installed):
            adb("uninstall", package, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
