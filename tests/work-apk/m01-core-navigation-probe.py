"""WORK M01 opens only the verified CORE home on clean Android 16."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role in ("core", "m01", "m02"):
            if "Success" not in adb("install", str(out / ("functional/core.apk" if role=="core" else role + ".apk"))).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        e.tap("core", "Создать локальный профиль")
        e.journal("Нет доступа к журналу.")
        if "Открыть CORE" in adb("shell", "cat", u.DUMP):
            raise AssertionError("CORE handoff visible without journal grant")
        u.launch(u.CORE_ACTIVITY)
        e.tap("core", "Разрешить журнал")
        e.tap("core", "Разрешить предложения еды")
        e.journal("Нет записей за этот день.")
        if "Открыть CORE" in adb("shell", "cat", u.DUMP):
            raise AssertionError("CORE handoff visible on empty journal")
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Подтверждение проходит в CORE.")
        e.tap("m02", "Состав тарелки")
        for label, value in (("Название в составе 1", "MealReceipt"), ("Съедено в составе 1", "37")):
            e.tap("m02", label)
            adb("shell", "input", "text", value)
            e.expect("m02", value)
        e.tap("m02", "Единица состава 1")
        row = u.node(e.PKGS["m02"], "Граммы", True)
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", row.get("bounds", "")))
        if x1 >= x2 or y1 >= y2:
            raise AssertionError("Meal unit picker row has no bounds")
        adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
        e.tap("m02", "Внести состав")
        e.expect("m02", "Состав тарелки: 1")
        e.tap("m02", "Сейчас")
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve()
        e.journal("Показано записей: 1")
        e.tap("m01", "Открыть CORE")
        e.expect("core", "Журнал: поправки")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        e.expect("m01", "Показано записей: 1")
        print("PASS M01 opens pinned CORE only after nonempty authorized read and leaves one journal row unchanged", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
