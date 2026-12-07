"""Only a historical synthetic M03 quantity edit in a disposable Android 16 V2 trial."""
import importlib.util
import pathlib
import sys

spec = importlib.util.spec_from_file_location("linked", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u
AMOUNT = "Уточнённое записанное количество"
ORIGINAL = "Исходное записанное количество: 2 ЕД"


def preview(replacement):
    e.enter("core", AMOUNT, replacement)
    u.click(u.CORE, "Проверить поправку")
    u.node(u.CORE, "Записано: 2 ЕД. Поправка записи: " + replacement + " ЕД. Исходная запись останется в истории.")


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for role, pkg in e.PKGS.items():
            if "Success" not in adb("install", str(out / (role + ".apk"))):
                raise RuntimeError("APK install not confirmed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for text in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды", "Разрешить предложения инъекций"):
            e.tap("core", text)
        e.write_form("m02", "FixtureCorrectionMeal", "42", "Граммы")
        e.approve()
        e.tap("core", "Подробности записей")
        e.tap("core", link.detail_button("Еда · "))
        code = link.exact_meal_code()
        e.tap("core", "Закрыть")
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.expect("core", "Проверить предложение")
        link.fill_shot(code)
        e.expect("core", "Факт сохранён.")
        if "Success" not in adb("install", "-r", str(out / "v2/core.apk")):
            raise RuntimeError("Trial upgrade not confirmed")
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE, "Испытательная схема журнала: 2")
        u.click(u.CORE, "Журнал V2: поправки")
        u.node(u.CORE, "Инъекция · №2")
        baseline = link.detail_button(ORIGINAL)
        lines = baseline.splitlines()
        assert len(lines) == 2 and lines[0] == ORIGINAL and lines[1].startswith("Класс: RAPID · Время: ")
        assert lines[1].endswith(" · Связь с едой сохранена")
        preview("3")
        u.click(u.CORE, "Отмена")
        u.node(u.CORE, "Поправка отменена.")
        u.node(u.CORE, baseline)
        preview("4.5")
        u.click(u.CORE, "Сохранить поправку")
        u.node(u.CORE, "Поправка сохранена.")
        projected = ORIGINAL + "\nИсправленное записанное количество: 4.5 ЕД\n" + lines[1]
        u.node(u.CORE, projected)
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Журнал V2: поправки")
        u.node(u.CORE, projected)
        assert u.node(u.CORE, "Проверить поправку").get("enabled") == "false"
        e.receipt("m03")
        e.journal("Показано записей: 2")
        print("PASS V2 historical M03 correction: cancel unchanged; accepted units-only correction persisted with immutable original and verified same metadata after restart; original receipt and two facts remain", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
