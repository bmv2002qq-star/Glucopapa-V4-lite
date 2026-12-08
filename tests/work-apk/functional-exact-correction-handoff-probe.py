"""Open the exact older CORE fact and confirm a correction or cancel without side effects."""
import importlib.util
import pathlib
import sys
import time
from xml.etree import ElementTree

spec = importlib.util.spec_from_file_location("linked", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u
def journal_row(kind, expected_amended):
    until=time.monotonic()+15
    visible=[]
    while time.monotonic()<until:
        u.adb("shell","rm","-f",u.DUMP,check=False)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
        except ElementTree.ParseError:
            continue
        rows=[n for n in root.iter("node") if n.get("package")==u.M01 and
              n.get("content-desc","").startswith("Открыть в CORE · №") and
              n.get("content-desc","").endswith(" · "+kind)]
        if len(rows)==1:break
        visible=[(n.get("text"),n.get("content-desc"),n.get("bounds")) for n in root.iter("node")
                 if n.get("package")==u.M01 and (n.get("text") or n.get("content-desc"))]
    else:
        raise AssertionError("No unique numbered "+kind+"; visible "+repr(visible))
    text=rows[0].get("text","")
    action=rows[0].get("content-desc","")
    if (" · Исправлено · " in text)!=expected_amended:
        raise AssertionError("Unexpected amendment state in visible row: "+repr(text))
    if action!="Открыть в CORE · "+text:
        raise AssertionError("Visible and accessible labels differ")
    return action

def open_numbered_meal(expect_amended=False):
    e.journal("Показано записей: 2")
    if expect_amended:
        # At 320 px the longer meal control can push its neighbour below the fold.
        # Use real filters, rather than assuming both controls are in one XML dump.
        e.tap("m01","Только инъекции")
        e.expect("m01","Подходит записей: 1")
        journal_row("Инъекция",False)
        e.tap("m01","Только еда")
        e.expect("m01","Подходит записей: 1")
    else:
        journal_row("Инъекция",False)
    e.tap("m01",journal_row("Еда",expect_amended))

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
            open_numbered_meal()
            e.expect("core", "Код записи еды: " + code)
            e.expect("core", "Записанная порция: 7 г")
            if "Уточнённая порция" in adb("shell", "cat", u.DUMP):
                raise AssertionError("Viewing a journal row must not start the editor")
            e.tap("core", "Начать поправку в CORE")
        else:
            e.tap("core", "Подробности записей")
            e.tap("core", link.detail_button("Еда · "))
            e.expect("core", "Код записи еды: " + code)
            e.tap("core", "Исправить запись")
        u.node(u.CORE, "Исходная порция: 7 г")
        if "Выбрать запись для поправки" in adb("shell", "cat", u.DUMP):
            raise AssertionError("Exact correction unexpectedly shows a global picker")
        e.enter("core", "Уточнённая порция", "6")
        e.tap("core", "Проверить поправку")
        u.node(u.CORE, "Было: 7 г. Станет: 6 г. Исходная запись останется в истории.")
        e.tap("core", "Отмена")
        u.node(u.CORE, "Поправка отменена.")
        u.node(u.CORE, "Исходная порция: 7 г")
        e.enter("core", "Уточнённая порция", "5")
        e.tap("core", "Проверить поправку")
        u.node(u.CORE, "Было: 7 г. Станет: 5 г. Исходная запись останется в истории.")
        e.tap("core", "Сохранить поправку")
        u.node(u.CORE, "Поправка сохранена.")
        u.node(u.CORE, "Вернитесь в журнал, чтобы увидеть изменения.")
        assert u.node(u.CORE, "Проверить поправку").get("enabled")=="false"
        if from_m01:
            adb("shell","input","keyevent","KEYCODE_BACK")
            e.expect("m01","Показано записей: 2")
            open_numbered_meal(expect_amended=True)
            e.expect("core","Код записи еды: "+code)
            e.expect("core","Исходная порция: 7 г")
            e.expect("core","Записанная порция: 5 г")
            if "Начать поправку в CORE" in adb("shell","cat",u.DUMP):
                raise AssertionError("An amended record offered a second exact correction")
            e.tap("core","Закрыть")
            e.expect("m01","Подходит записей: 1")
            e.tap("m01","Все записи")
            e.expect("m01","Показано записей: 2")
            e.receipt("m02")
            print("PASS only the amended meal is marked in M01; original receipt and exact ID preserved",flush=True)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Подробности записей")
        e.tap("core",link.detail_button("Инъекция · быстрый · "))
        e.expect("core","Записано: 2 ЕД")
        e.expect("core","Код связанной еды: "+code)
        e.tap("core","Открыть связанную запись еды")
        e.expect("core","Код записи еды: "+code)
        e.expect("core","Продукт: FixtureCorrectionMeal")
        e.expect("core","Записанная порция: 5 г")
        e.expect("core","Исходная порция: 7 г")
        e.tap("core","Закрыть")
        e.journal("Показано записей: 2")
        print("PASS exact details handoff with no picker; cancel writes nothing and only older meal is amended",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    if sys.argv[2:] not in ([],["--from-m01"]):raise SystemExit("Unexpected correction probe mode")
    main(pathlib.Path(sys.argv[1]),len(sys.argv)==3)
