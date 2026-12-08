"""Verify presentation of an amended meal from its exact linked injection."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("linked", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u
def main(out):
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
        u.click(u.CORE, "Журнал: поправки")
        e.tap("core", "Выбрать запись для поправки")
        choice=u.node(u.CORE, "Еда · №1")
        x1,y1,x2,y2=map(int,re.findall(r"\d+",choice.get("bounds","")))
        if x1>=x2 or y1>=y2:
            raise AssertionError("Meal picker row has no bounds")
        adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
        u.node(u.CORE, "Еда · №1")
        u.node(u.CORE, "Исходная порция: 7 г")
        e.enter("core", "Уточнённая порция", "5")
        u.click(u.CORE, "Проверить поправку")
        u.node(u.CORE, "Было: 7 г. Станет: 5 г. Исходная запись останется в истории.")
        u.click(u.CORE, "Сохранить поправку")
        u.node(u.CORE, "Поправка сохранена.")
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Подробности записей")
        e.tap("core",link.detail_button("Инъекция · быстрый · "))
        e.expect("core","Код связанной еды: "+code)
        e.tap("core","Открыть связанную запись еды")
        e.expect("core","Код записи еды: "+code)
        e.expect("core","Продукт: FixtureCorrectionMeal")
        e.expect("core","Записанная порция: 5 г")
        e.expect("core","Исходная порция: 7 г")
        e.tap("core","Закрыть")
        e.journal("Показано записей: 2")
        print("PASS linked amended meal shows verified original and effective portions without new records",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
