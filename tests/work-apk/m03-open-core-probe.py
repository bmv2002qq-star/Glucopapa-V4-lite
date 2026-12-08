"""M03 opens pinned CORE home without confirming a synthetic proposal."""
import importlib.util
import pathlib
import sys
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui


def dump():
    u.adb("shell", "rm", "-f", u.DUMP)
    u.adb("shell", "uiautomator", "dump", u.DUMP)
    return u.adb("shell", "cat", u.DUMP)


def scroll(direction):
    w, h = map(int, u.adb("shell", "wm", "size").split()[-1].split("x"))
    low, high = h * 70 // 100, h * 35 // 100
    y1, y2 = (low, high) if direction == "down" else (high, low)
    u.adb("shell", "input", "swipe", str(w // 2), str(y1), str(w // 2), str(y2), "280")


def visible(label):
    return any(n.get("package") == e.PKGS["m03"] and
               label in (n.get("text"), n.get("content-desc"))
               for n in ET.fromstring(dump()).iter("node"))


def bring_into_view(label, direction):
    if not visible(label):
        scroll(direction)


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
        for role in ("core", "m01", "m03"):
            if "Success" not in adb("install", str(out / (role + ".apk"))).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения инъекций"):
            e.tap("core", label)
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Подтверждение проходит в CORE.")
        if visible("Открыть CORE"):
            raise AssertionError("Navigation visible without pending attempt")
        scroll("down")
        if visible("Открыть CORE"):
            raise AssertionError("Navigation visible without pending attempt")
        scroll("up")
        e.write_form("m03", "FixtureCoreNavigation", "1", "Быстрый")
        bring_into_view("Открыть CORE", "down")
        e.tap("m03", "Открыть CORE")
        e.expect("core", "Проверить предложение")
        adb("shell", "input", "keyevent", "4")
        bring_into_view("Предложение отправлено. Откройте CORE и подтвердите факт.", "up")
        e.expect("m03", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        bring_into_view("Сначала проверьте квитанцию", "down")
        e.expect("m03", "Сначала проверьте квитанцию")
        bring_into_view("Проверить квитанцию", "down")
        e.tap("m03", "Проверить квитанцию")
        bring_into_view("Квитанции пока нет. Это не подтверждает отсутствие записи.", "up")
        e.expect("m03", "Квитанции пока нет. Это не подтверждает отсутствие записи.")
        e.journal("Нет записей за этот день.")
        print("PASS M03 opens CORE for review without confirmation; Back preserves the local attempt", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
