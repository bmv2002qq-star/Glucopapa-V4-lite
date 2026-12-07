"""Only the M02 saved-receipt button change; all records are invented."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui


def disabled(label):
    found = u.node(e.PKGS["m02"], label)
    if found.get("enabled") != "false":
        raise AssertionError("M02 send became actionable after CORE receipt")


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
            if "Success" not in adb("install", str(out / (role + ".apk"))).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды"):
            e.tap("core", label)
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
        u.node(e.PKGS["m02"], "Повторить тот же запрос", True)
        e.approve()
        e.receipt("m02")
        disabled("Запись подтверждена")
        adb("shell", "am", "force-stop", e.PKGS["m02"])
        u.launch(e.ACTS["m02"])
        e.receipt("m02")
        disabled("Запись подтверждена")
        e.journal("Показано записей: 1")
        print("PASS M02 confirmed receipt disables repeat after lookup before and after restart; M01 has one record", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
