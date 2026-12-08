"""One synthetic recorded-injection correction on a clean functional CORE Android 16 install."""
import importlib.util
import pathlib
import sys
from xml.etree import ElementTree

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


def open_journal_injection():
    e.journal("Показано записей: 2")
    tree=ElementTree.fromstring(u.adb("shell","cat",u.DUMP))
    links=[n.get("content-desc","") for n in tree.iter("node")
           if n.get("package")==u.M01 and n.get("content-desc","").startswith("Открыть в CORE · №")
           and n.get("content-desc","").endswith(" · Инъекция")]
    if len(links)!=1:raise AssertionError("Missing unique numbered injection")
    e.tap("m01",links[0])


def main(out, from_m01=False):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        # ADB supplies input on the emulator; avoid soft IME stealing the first key.
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role, pkg in e.PKGS.items():
            if "Success" not in adb("install", str(out / ("functional/core.apk" if role=="core" else role+".apk"))):
                raise RuntimeError("APK install not confirmed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for text in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды", "Разрешить предложения инъекций"):
            e.tap("core", text)
        e.write_form("m02", "FixtureCorrectionMeal", "7", "Граммы")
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
        u.node(u.CORE, "Техническая схема журнала: 2")
        if from_m01:
            open_journal_injection()
            e.expect("core","Записано: 2 ЕД")
            e.expect("core","Код связанной еды: "+code)
            e.tap("core","Начать поправку в CORE")
            amount=u.node(u.CORE,"Уточнённое записанное количество")
            if amount.get("enabled")!="true" or "Выбрать запись для поправки" in adb("shell","cat",u.DUMP):
                raise AssertionError("Exact editor did not expose editable recorded quantity")
        else:
            u.click(u.CORE, "Журнал: поправки")
            u.node(u.CORE, "Инъекция · №2")
        baseline = link.detail_button(ORIGINAL)
        lines = baseline.splitlines()
        assert len(lines) == 2 and lines[0] == ORIGINAL and lines[1].startswith("Класс: RAPID · Время: ")
        assert lines[1].endswith(" · Связь с едой сохранена")
        preview("4")
        u.click(u.CORE, "Сохранить поправку")
        u.node(u.CORE, "Поправка сохранена.")
        projected = ORIGINAL + "\nИсправленное записанное количество: 4 ЕД\n" + lines[1]
        if from_m01:
            u.node(u.CORE,"Вернитесь в журнал, чтобы увидеть изменения.")
            adb("shell","input","keyevent","KEYCODE_BACK")
            e.expect("m01","Показано записей: 2")
            open_journal_injection()
            e.expect("core","Записано: 4 ЕД")
            e.expect("core","Код связанной еды: "+code)
            if "Начать поправку в CORE" in adb("shell","cat",u.DUMP):
                raise AssertionError("Already corrected injection offered another exact edit")
            e.tap("core","Закрыть")
        else:
            u.node(u.CORE, projected)
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Журнал: поправки")
        u.node(u.CORE, projected)
        assert u.node(u.CORE, "Проверить поправку").get("enabled") == "false"
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Подробности записей")
        e.tap("core",link.detail_button("Инъекция · быстрый · "))
        e.expect("core","Записано: 4 ЕД")
        e.expect("core","Код связанной еды: "+code)
        e.receipt("m03")
        e.journal("Показано записей: 2")
        print("PASS functional CORE corrects recorded injection only, retaining original, exact meal link, receipt and two facts", flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    if sys.argv[2:] not in ([],["--from-m01"]):raise SystemExit("Unexpected injection probe mode")
    main(pathlib.Path(sys.argv[1]),len(sys.argv)==3)
