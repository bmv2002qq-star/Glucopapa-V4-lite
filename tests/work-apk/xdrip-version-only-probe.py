#!/usr/bin/env python3
"""Read metadata only from an unconfigured CORE on a disposable Android 16."""
import importlib.util
import pathlib
import sys
from xml.etree import ElementTree

spec = importlib.util.spec_from_file_location("provider", pathlib.Path(__file__).with_name("xdrip-provider-probe.py"))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
u = p.u


def install(apk):
    if "Success" not in u.adb("install", str(apk)).splitlines():
        raise AssertionError("Could not install test APK")


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (u.CORE, p.SIM)):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        install(folder / "functional/core.apk")
        installed.append(u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Состояние источника xDrip")
        u.node(u.CORE, "Источник xDrip не настроен в этой сборке.")
        start = p.traces()
        u.click(u.CORE, "Узнать код версии xDrip")
        u.node(u.CORE, "Пакет xDrip не найден. Показания не читались.")
        install(folder / "sim-trusted.apk")
        installed.append(p.SIM)
        u.click(u.CORE, "Узнать код версии xDrip")
        u.node(u.CORE, "Код версии xDrip: 1. Полная версия: 0.1-sim. Источник не подтверждён. Показания не читались.")
        screen = ElementTree.fromstring(adb("shell", "cat", u.DUMP))
        if any(n.get("package") == u.CORE and n.get("text") == "Показать одно показание xDrip"
               for n in screen.iter("node")) or p.traces() != start:
            raise AssertionError("Metadata unexpectedly enabled preview or queried provider")
        adb("uninstall", p.SIM)
        installed.remove(p.SIM)
        u.node(u.CORE, "Пакет xDrip изменился. Уточните код версии снова.")
        u.click(u.CORE, "Проверить источник")
        u.node(u.CORE, "Источник не настроен. Чтение не выполнялось.")
        if p.traces() != start:
            raise AssertionError("Unconfigured diagnostic queried provider")
        print("PASS unconfigured CORE shows installed xDrip versionCode and versionName only, clears on removal, and makes no provider read", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
