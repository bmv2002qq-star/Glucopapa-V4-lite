#!/usr/bin/env python3
"""Disposable API36: only the new separate M01 nutrition projection and owner access."""
import importlib.util
import pathlib
import sys
from xml.etree import ElementTree

spec = importlib.util.spec_from_file_location("boot", pathlib.Path(__file__).with_name("boot-probe.py"))
u = importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
FIXTURE = "org.glukopapa.v4.lite.fixture.transfer"
PREFIX = "Итоги записанного питания за период:"
DAILY = PREFIX + " углеводы 3,75 г, белки 0 г, жиры не указаны в 1 из 2 записей, энергия 30 ккал."
MONTH = PREFIX + " углеводы 8,00 г, белки 1 г, жиры не указаны в 1 из 3 записей, энергия 60 ккал."


def no_totals():
    u.adb("shell", "rm", "-f", u.DUMP)
    u.adb("shell", "uiautomator", "dump", u.DUMP)
    state = ElementTree.fromstring(u.adb("shell", "cat", u.DUMP))
    if any(n.get("package") == u.M01 and (n.get("text") or "").startswith(PREFIX) for n in state.iter("node")):
        raise AssertionError("M01 displayed nutrition outside the authorized visible period/filter")


def main(folder, missing_count_only=False):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable API 36 emulator")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (u.CORE, u.M01, FIXTURE)):
        raise RuntimeError("Refusing an existing app")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        for pkg, name in ((u.CORE, "core.apk"), (u.M01, "m01.apk"), (FIXTURE, "fixture-transfer.apk")):
            if "Success" not in adb("install", str(folder / name)):
                raise RuntimeError("Install not confirmed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.node(u.CORE, "Доступ к журналу отключён.")
        seeded = adb("shell", "am", "instrument", "-w", "-e", "fixture", "GP4NUTRITION",
                     FIXTURE + "/org.glukopapa.v4.lite.working.FixtureLinkedWriter")
        if "INSTRUMENTATION_RESULT: result=PASS" not in seeded or "INSTRUMENTATION_RESULT: snapshot=PASS" not in seeded:
            raise AssertionError("Fixture setup not confirmed")
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01, "Нет доступа к журналу.")
        no_totals()
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Разрешить журнал")
        u.node(u.CORE, "Доступ к журналу разрешён.")
        u.click(u.CORE, "Открыть журнал")
        u.node(u.M01, DAILY)
        u.click(u.M01, "30 дней")
        u.node(u.M01, MONTH)
        print("PASS separate M01 shows bounded period totals, distinguishing known zero from missing", flush=True)
        if missing_count_only:
            return
        u.click(u.M01, "Только инъекции")
        u.node(u.M01, "Нет записей выбранного типа.")
        no_totals()
        u.click(u.M01, "Все записи")
        u.node(u.M01, MONTH)
        before=adb("shell","pidof",u.M01)
        if not before.isdigit(): raise AssertionError("Expected one running M01 process")
        adb("shell","input","keyevent","KEYCODE_BACK")
        # CORE opened the journal in this back stack; do not start a fresh task.
        u.click(u.CORE, "Отключить журнал")
        if adb("shell","pidof",u.M01)!=before:
            raise AssertionError("M01 process changed before verification of revoke")
        u.node(u.CORE, "Доступ к журналу отключён.")
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01, "Нет доступа к журналу.")
        no_totals()
        if adb("shell","pidof",u.M01)!=before:
            raise AssertionError("M01 process restarted across revoke")
        print("PASS filter hides totals and revoke clears the previous aggregate without restarting M01", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    args = sys.argv[1:]
    if len(args) not in (1,2) or (len(args)==2 and args[1]!="--missing-count-only"):
        raise SystemExit("Usage: m01-nutrition-probe.py ARTIFACTS [--missing-count-only]")
    main(pathlib.Path(args[0]), len(args)==2)
