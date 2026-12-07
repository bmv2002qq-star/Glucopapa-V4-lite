"""Verified effective quantities in the ordinary owner journal details route, V2 trial only."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location("linked", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u


def owner_details():
    u.launch(u.CORE_ACTIVITY)
    e.tap("core", "Подробности записей")


def amend(label, field, replacement):
    u.node(u.CORE, label)
    e.enter("core", field, replacement)
    e.tap("core", "Проверить поправку")
    e.tap("core", "Сохранить поправку")
    u.node(u.CORE, "Поправка сохранена.")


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
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.write_form("m02", "FixtureEffectiveMeal", "37", "Граммы")
        e.approve()
        owner_details()
        e.tap("core", link.detail_button("Еда · "))
        u.node(u.CORE, "Записанная порция: 37 г")
        if "Запись исправлена." in adb("shell", "cat", u.DUMP):
            raise AssertionError("Unamended record marked as corrected")
        meal_id = link.exact_meal_code()
        e.tap("core", "Закрыть")
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.expect("core", "Проверить предложение")
        link.fill_shot(meal_id)
        e.expect("core", "Факт сохранён.")
        if "Success" not in adb("install", "-r", str(out / "v2/core.apk")):
            raise RuntimeError("Same-signer V2 trial upgrade not confirmed")
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE, "Испытательная схема журнала: 2")
        e.tap("core", "Журнал V2: поправки")
        amend("Инъекция · №2", "Уточнённое записанное количество", "4.5")
        e.tap("core", "Выбрать запись для поправки")
        meal_choice=u.node(u.CORE,"Еда · №1")
        x1,y1,x2,y2=map(int,re.findall(r"\d+",meal_choice.get("bounds","")))
        if x1>=x2 or y1>=y2:
            raise AssertionError("Meal picker row has no bounds")
        adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
        amend("Еда · №1", "Уточнённая порция", "41")

        adb("shell", "am", "force-stop", u.CORE)
        owner_details()
        e.tap("core", link.detail_button("Еда · "))
        u.node(u.CORE, "Продукт: FixtureEffectiveMeal")
        u.node(u.CORE, "Записанная порция: 41 г")
        u.node(u.CORE, "Запись исправлена. Показаны значения с учётом поправки.")
        if link.exact_meal_code() != meal_id:
            raise AssertionError("Projected meal changed the journal fact ID")
        e.tap("core", "Закрыть")
        e.tap("core", link.detail_button("Инъекция · быстрый · "))
        u.node(u.CORE, "Записано: 4.5 ЕД")
        u.node(u.CORE, "Запись исправлена. Показаны значения с учётом поправки.")
        u.node(u.CORE, "Код связанной еды: " + meal_id)
        e.tap("core", "Открыть связанную запись еды")
        u.node(u.CORE, "Записанная порция: 41 г")
        u.node(u.CORE, "Запись исправлена. Показаны значения с учётом поправки.")
        if link.exact_meal_code() != meal_id:
            raise AssertionError("Projected linked meal changed the persisted link")
        adb("shell", "am", "force-stop", u.CORE)
        e.receipt("m02")
        e.receipt("m03")
        e.journal("Показано записей: 2")
        print("PASS only amended details marked corrected; effective amounts shown after restart; same meal ID/link and original receipts remain, M01 count unchanged", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
