"""Functional CORE/M01/M02/M03 smoke on disposable API 36, no private-data reads."""
import importlib.util
import pathlib
import sys
from xml.etree import ElementTree
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("link", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u

BLOCKED = "Техническая сборка требует Android 16 и чистый профиль. Существующий журнал не изменён."
CORRECTIONS = "Журнал: поправки"


def install(path, replace=False):
    command = ("install", "-r") if replace else ("install",)
    if "Success" not in u.adb(*command, str(path)).splitlines():
        raise AssertionError("Expected APK installation to succeed")


def assert_absent(labels):
    u.adb("shell", "rm", "-f", u.DUMP)
    u.adb("shell", "uiautomator", "dump", u.DUMP)
    root = ET.fromstring(u.adb("shell", "cat", u.DUMP))
    actual = {node.get(key) for node in root.iter("node") if node.get("package") == u.CORE
              for key in ("text", "content-desc")}
    if set(labels) & actual:
        raise AssertionError("Unexpected CORE surface")


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    functional_core = out / "functional/core.apk"
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for role, pkg in e.PKGS.items():
            install(out / (role + ".apk"))
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить предложения инъекций"):
            e.tap("core", label)
        # Use M03 here so no stale M02 local attempt can affect the fresh-CORE case.
        e.write_form("m03", "FixtureExistingV1Only", "1", "Быстрый")
        e.approve()
        e.receipt("m03")
        adb("shell", "am", "force-stop", u.CORE)
        install(functional_core, replace=True)
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE, BLOCKED)
        assert_absent(("Создать локальный профиль", "Подробности записей", CORRECTIONS))
        u.launch(e.ACTS["m03"])
        e.tap("m03", "Проверить квитанцию")
        # The blocked CORE does not publish its provider; M03 maps the absent receipt to UNAVAILABLE.
        e.expect("m03", "Квитанция недоступна. Попробуйте сверить позже.")
        print("PASS same-signer functional upgrade refuses a populated V1 profile and denies prior receipt access", flush=True)

        if "Success" not in adb("shell", "pm", "clear", u.CORE).splitlines():
            raise AssertionError("Could not reset disposable CORE")
        adb("shell", "input", "keyevent", "4")
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды"):
            e.tap("core", label)
        u.node(u.CORE, "Техническая схема журнала: 2")
        u.node(u.CORE, CORRECTIONS, True)
        assert_absent(("Копия журнала V2", "Копия журнала", "Выбрать старую копию V1",
                       "Проверить файл модуля", "Запросить установку Android"))
        e.write_form("m02", "FixtureFunctionalFresh", "37", "Граммы")
        e.approve()
        e.tap("core", "Подробности записей")
        e.tap("core", link.detail_button("Еда · "))
        u.node(u.CORE, "Записанная порция: 37 г")
        meal_id = link.exact_meal_code()
        e.tap("core", "Закрыть")
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core", CORRECTIONS)
        u.node(u.CORE, "Еда · №1")
        e.enter("core", "Уточнённая порция", "41")
        e.tap("core", "Проверить поправку")
        e.tap("core", "Сохранить поправку")
        u.node(u.CORE, "Поправка сохранена.")
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE, "Техническая схема журнала: 2")
        e.tap("core", "Подробности записей")
        e.tap("core", link.detail_button("Еда · "))
        u.node(u.CORE, "Продукт: FixtureFunctionalFresh")
        u.node(u.CORE, "Записанная порция: 41 г")
        if link.exact_meal_code() != meal_id:
            raise AssertionError("Amendment changed the original meal ID")
        adb("shell", "am", "force-stop", u.CORE)
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS fresh functional CORE creates V2, projects one amended quantity after restart, preserves fact ID and receipt; M01 lists one record", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh(out):
    """Verify connectivity of the exact four APKs being delivered, not old cases."""
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        u.node(u.CORE, "Техническая схема журнала: 2")
        u.click(u.CORE, "Состояние источника xDrip")
        u.node(u.CORE, "Источник xDrip не настроен в этой сборке.")
        u.click(u.CORE, "Проверить источник")
        u.node(u.CORE, "Источник не настроен. Чтение не выполнялось.")
        screen = ElementTree.fromstring(adb("shell", "cat", u.DUMP))
        if any(n.get("package") == u.CORE and n.get("text") == "Показать одно показание xDrip"
               for n in screen.iter("node")):
            raise AssertionError("Exact delivery CORE unexpectedly offers a preview without a source")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Подтверждение проходит в CORE.")
        e.expect("m03", "Записать уже сделанную инъекцию")
        e.write_form("m02", "FixtureKitRefresh", "37", "Граммы")
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 1")
        root = ElementTree.fromstring(adb("shell", "cat", u.DUMP))
        row_prefix = "Открыть в CORE · №1 · "
        rows = [node for node in root.iter("node")
                if node.get("package") == u.M01 and node.get("content-desc", "").startswith(row_prefix)]
        if len(rows) != 1:
            raise AssertionError("Exact kit has no unique link to the confirmed meal")
        row_label = rows[0].get("text", "")
        detail_action = rows[0].get("content-desc", "")
        if not row_label.startswith("№1 · ") or detail_action != "Открыть в CORE · " + row_label:
            raise AssertionError("Exact kit journal does not show a visible matching row number")
        e.tap("m01", detail_action)
        e.expect("core", "Продукт: FixtureKitRefresh")
        e.expect("core", "Записанная порция: 37 г")
        assert_absent(("Исправить запись", "Уточнённая порция", "Открыть связанную запись еды"))
        e.tap("core", "Начать поправку в CORE")
        e.expect("core", "Исходная порция: 37 г")
        e.enter("core", "Уточнённая порция", "38")
        e.tap("core", "Проверить поправку")
        e.expect("core", "Было: 37 г. Станет: 38 г. Исходная запись останется в истории.")
        e.tap("core", "Сохранить поправку")
        e.expect("core", "Поправка сохранена.")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        e.expect("m01", "Показано записей: 1")
        changed_action = detail_action.removesuffix(" · Еда") + " · Исправлено · Еда"
        changed = u.node(u.M01, changed_action, True)
        if " · Исправлено · " not in changed.get("text", ""):
            raise AssertionError("Exact kit did not show the confirmed amendment in the row")
        e.tap("m01", changed_action)
        e.expect("core", "Записанная порция: 38 г")
        e.expect("core", "Исходная порция: 37 г")
        e.tap("core", "Закрыть")
        e.expect("m01", "Показано записей: 1")
        e.receipt("m02")
        print("PASS exact technical APKs confirmed amendment, returned to the numbered row, showed the new label and retained the original receipt", flush=True)
        print("PASS exact fresh Android 16 kit: four installed; CORE V2, M03 opens, M02 owner receipt and one M01 record; xDrip unconfigured with no preview control", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_plate(out):
    """Confirm the catalogue and manual composer work together in the delivered APKs."""
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    probe = importlib.util.spec_from_file_location(
        "catalog_draft", pathlib.Path(__file__).with_name("catalog-preserves-draft-probe.py"))
    draft = importlib.util.module_from_spec(probe)
    probe.loader.exec_module(draft)
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Записать уже сделанную инъекцию")
        u.launch(e.ACTS["m02"])
        e.enter("m02", "Поле названия", "FixtureKitManual")
        e.enter("m02", "Поле количества", "7.5")
        e.tap("m02", "Выбор единицы или типа")
        draft.catalog.select("Миллилитры")
        e.tap("m02", "Сейчас")
        entered = draft.meal_time()
        e.tap("m02", "Новый продукт")
        e.enter("m02", "Название продукта", "FixtureKitCatalog")
        e.enter("m02", "Источник на этикетке", "FixtureKitLabel")
        e.tap("m02", "Единица каталога")
        draft.catalog.select("На 100 г")
        e.tap("m02", "Сохранить продукт")
        e.expect("m02", "Продукт сохранён в каталоге. Введённая порция не изменена.")
        e.tap("m02", "Состав тарелки")
        first = u.node(e.PKGS["m02"], "Название в составе 1")
        if first.get("text") != "FixtureKitManual":
            raise AssertionError("The saved catalogue product replaced the first manual row")
        e.expect("m02", "7.5")
        e.expect("m02", "Миллилитры")
        e.tap("m02", "Добавить продукт в состав")
        e.enter("m02", "Название в составе 2", "FixtureKitSecond")
        e.enter("m02", "Съедено в составе 2", "12")
        e.tap("m02", "Единица состава 2")
        draft.catalog.select("Граммы")
        e.tap("m02", "Внести состав")
        e.expect("m02", "Состав тарелки: 2")
        e.expect("m02", entered)
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Нет записей за этот день.")
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS exact Android 16 kit preserves the manual draft through catalogue save and composer, then records one meal only after owner approval", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_journal_and_plate(out):
    """WORK-200: prove both changed flows with the same four exact APKs."""
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")

    def probe(name):
        s = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).with_name(name + ".py"))
        mod = importlib.util.module_from_spec(s)
        s.loader.exec_module(mod)
        return mod

    refocus = probe("journal-injection-refocus-probe")
    draft = probe("catalog-preserves-draft-probe")
    old_zone = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    installed = []
    try:
        first = refocus.zone.change_zone("Pacific/Honolulu")
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        e.write_form("m03", "FixtureKitRecord", "1", "Быстрый")
        e.approve()
        e.receipt("m03")
        e.journal("Показано записей: 1")
        e.tap("m01", "Только инъекции")
        e.expect("m01", "Журнал · " + str(first))
        refocus.focus_contains(u.M01)
        original = refocus.resumed_record()
        pid = adb("shell", "pidof", u.M01)
        adb("shell", "cmd", "statusbar", "expand-notifications")
        refocus.focus_contains("NotificationShade")
        refocus.resumed_record(original)
        second = refocus.zone.change_zone("Pacific/Kiritimati")
        if second <= first:
            raise AssertionError("Fixture did not cross a local date")
        adb("shell", "cmd", "statusbar", "collapse")
        refocus.focus_contains(u.M01)
        refocus.resumed_record(original)
        e.expect("m01", "Журнал · " + str(second))
        e.expect("m01", "Подходит записей: 1")
        e.expect("m01", "Записи еды: 0 · записи инъекций: 1")
        if u.node(u.M01, "Только инъекции").get("enabled") != "false" or adb("shell", "pidof", u.M01) != pid:
            raise AssertionError("Refocus discarded the filter or restarted the process")
        e.tap("m01", "Все записи")
        print("PASS exact kit refreshed the filtered journal after focus return and retained one real fixture record", flush=True)

        u.launch(e.ACTS["m02"])
        e.tap("m02", "Состав тарелки")
        e.enter("m02", "Название в составе 1", "FixtureKitFirst")
        e.enter("m02", "Съедено в составе 1", "12")
        e.tap("m02", "Единица состава 1")
        draft.catalog.select("Граммы")
        e.tap("m02", "Внести состав")
        e.expect("m02", "Состав тарелки: 1")
        e.tap("m02", "Сейчас")
        entered = draft.meal_time()
        e.tap("m02", "Состав тарелки")
        e.expect("m02", "FixtureKitFirst")
        e.tap("m02", "Добавить продукт в состав")
        e.enter("m02", "Название в составе 2", "FixtureKitSecond")
        e.enter("m02", "Съедено в составе 2", "23")
        e.tap("m02", "Единица состава 2")
        draft.catalog.select("Миллилитры")
        e.tap("m02", "Внести состав")
        e.expect("m02", "Состав тарелки: 2")
        e.expect("m02", entered)
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Показано записей: 1")
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 2")
        print("PASS exact kit re-edited composition retained its time; approved meal added one record and receipt", flush=True)
    finally:
        adb("shell", "cmd", "statusbar", "collapse", check=False)
        adb("shell", "cmd", "alarm", "set-timezone", old_zone, check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_calendar(out):
    """WORK-201: midnight and coverage notice on the exact technical APKs."""
    import time
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    mspec = importlib.util.spec_from_file_location(
        "midnight", pathlib.Path(__file__).with_name("journal-midnight-probe.py"))
    midnight = importlib.util.module_from_spec(mspec)
    mspec.loader.exec_module(midnight)
    old_zone = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    old_auto = adb("shell", "settings", "get", "global", "auto_time")
    base_epoch = int(adb("shell", "date", "+%s"))
    started = time.monotonic()
    installed = []
    clock_changed = False
    try:
        today = midnight.zone.change_zone("Etc/UTC")
        adb("shell", "settings", "put", "global", "auto_time", "0")
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Записать уже сделанную инъекцию")
        e.journal("Нет записей за этот день.")
        e.expect("m01", "Журнал · " + str(today))
        e.tap("m01", "Только инъекции")
        e.tap("m01", "О данных")
        e.expect("m01", "Что показывает журнал")
        e.expect("m01", "В журнале показываются подтверждённые записи еды и инъекций. История глюкозы сюда не поступает. Пустой журнал не означает, что показаний нет.")
        e.tap("m01", "Закрыть")
        e.expect("m01", "Нет записей выбранного типа.")
        clock_changed = True
        tomorrow = midnight.advance_through_midnight(adb, today)
        e.expect("m01", "Журнал · " + str(tomorrow))
        e.expect("m01", "Нет записей выбранного типа.")
        if u.node(u.M01, "Только инъекции").get("enabled") != "false":
            raise AssertionError("Filter changed at midnight")
        e.tap("m01", "Предыдущий день")
        e.expect("m01", "Журнал · " + str(today))
        midnight.advance_through_midnight(adb, tomorrow)
        time.sleep(3)
        e.expect("m01", "Журнал · " + str(today))
        e.tap("m01", "Сегодня")
        e.tap("m01", "Все записи")
        e.write_form("m02", "FixtureCalendarMeal", "14", "Граммы")
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS exact kit preserves the archived day, advances Today, explains CGM coverage, and records one confirmed meal", flush=True)
    finally:
        if clock_changed:
            midnight.set_epoch(adb, base_epoch + int(time.monotonic() - started), check=False)
        adb("shell", "cmd", "alarm", "set-timezone", old_zone, check=False)
        if old_auto in ("0", "1"):
            adb("shell", "settings", "put", "global", "auto_time", old_auto, check=False)
        else:
            adb("shell", "settings", "delete", "global", "auto_time", check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_version_only(out):
    """WORK-202: confirm the exact unconfigured CORE can read metadata, not the provider."""
    spec = importlib.util.spec_from_file_location(
        "version_only", pathlib.Path(__file__).with_name("xdrip-version-only-probe.py"))
    probe = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(probe)
    probe.main(out)
    adb = u.adb
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        e.journal("Нет записей за этот день.")
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Подтверждение проходит в CORE.")
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Записать уже сделанную инъекцию")
        print("PASS exact unconfigured Android 16 kit opens all four packages and never reads xDrip through the version control", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_injection_links(out):
    """WORK-204: exercise both changed behaviors with the exact four shipped APKs."""
    def probe(name):
        spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).with_name(name + ".py"))
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module

    probe("functional-meal-picker-probe").main(out, link_controls_only=True)
    probe("voided-meal-link-probe").main(out)
    print("PASS exact Android 16 kit checked explicit draft unlink and denied unavailable meal without a fact or receipt", flush=True)


def refresh_catalog_plate_time(out):
    """Exercise the changed M02 catalog workflow with the exact kit, then record once."""
    spec = importlib.util.spec_from_file_location(
        "m02_rotation", pathlib.Path(__file__).with_name("m02-rotation-probe.py"))
    probe = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(probe)
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a clean Android 16 emulator")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        adb("shell", "cmd", "window", "user-rotation", "lock", "0")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        u.launch(e.ACTS["m03"])
        e.expect("m03", "Записать уже сделанную инъекцию")
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Подтверждение проходит в CORE.")
        probe.catalog_append_time(adb, "m02", e.PKGS["m02"])
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Состав тарелки: 2")
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.journal("Нет записей за этот день.")
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS exact Android 16 kit preserves catalog meal time and records one confirmed meal with receipt", flush=True)
    finally:
        adb("shell", "cmd", "window", "user-rotation", "free", check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_timezone(out):
    """Exercise a single exact kit across two Android time zones."""
    spec = importlib.util.spec_from_file_location(
        "m02_rotation", pathlib.Path(__file__).with_name("m02-rotation-probe.py"))
    probe = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(probe)
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a clean Android 16 emulator")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    initial_zone = adb("shell", "getprop", "persist.sys.timezone") or "UTC"
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        adb("shell", "cmd", "window", "user-rotation", "lock", "0")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        u.launch(e.ACTS["m02"])
        e.expect("m02", "Подтверждение проходит в CORE.")
        probe.form_zone(adb)
        e.journal("Показано записей: 1")
        now = int(adb("shell", "date", "+%s"))
        old_day = probe.datetime.fromtimestamp(now,probe.ZoneInfo("Pacific/Honolulu")).date()
        e.expect("m01","Журнал · "+str(old_day))
        adb("shell","cmd","alarm","set-timezone","Pacific/Kiritimati")
        new_day = probe.datetime.fromtimestamp(now,probe.ZoneInfo("Pacific/Kiritimati")).date()
        if new_day <= old_day:
            raise AssertionError("Fixture did not cross a local date")
        e.expect("m01","Журнал · "+str(new_day))
        e.expect("m01","Показано записей: 1")
        print("PASS exact Android 16 kit follows timezone in open journal and keeps one recorded meal",flush=True)
    finally:
        adb("shell","cmd","alarm","set-timezone",initial_zone,check=False)
        adb("shell", "cmd", "window", "user-rotation", "free", check=False)
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_module_live(out):
    """Verify live module state and the exact no-write APK kit on clean Android 16."""
    spec = importlib.util.spec_from_file_location(
        "launch", pathlib.Path(__file__).with_name("module-launch-probe.py"))
    launch = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(launch)
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a clean Android 16 emulator")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        for role, pkg in e.PKGS.items():
            install(out / ("functional/core.apk" if role == "core" else role + ".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        launch.inventory()
        ready = "Моя тарелка: версия 1, подпись совпадает, разрешение выдано."
        e.expect("core", ready)
        launch.check_button(launch.OPEN_MEAL, True)
        adb("shell", "pm", "disable-user", "--user", "0", e.PKGS["m02"])
        e.expect("core", "Моя тарелка: отключён в Android.")
        launch.check_button(launch.OPEN_MEAL, False)
        launch.check_button(launch.OPEN_SHOT, True)
        adb("shell", "pm", "enable", "--user", "0", e.PKGS["m02"])
        e.expect("core", ready)
        launch.check_button(launch.OPEN_MEAL, True)
        e.tap("core", launch.OPEN_MEAL)
        launch.exact_app("m02", "WorkMealEntryActivity")
        adb("shell", "input", "keyevent", "4")
        e.tap("core", launch.OPEN_SHOT)
        launch.exact_app("m03", "WorkInjectionEntryActivity")
        e.journal("Нет записей за этот день.")
        print("PASS exact Android 16 kit updates open CORE module inventory, opens only granted apps and writes no fact", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


def refresh_journal_live(out):
    """Exact functional CORE and all three shipped modules; fixture is not packaged."""
    spec = importlib.util.spec_from_file_location(
        "picker", pathlib.Path(__file__).with_name("functional-meal-picker-probe.py"))
    picker = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(picker)
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a clean Android 16 emulator")
    if any(adb("shell","pm","list","packages",pkg) for pkg in (*e.PKGS.values(),picker.FIXTURE)):
        raise RuntimeError("Refusing existing packages")
    installed = []
    try:
        adb("shell","input","keyevent","82")
        for role,pkg in e.PKGS.items():
            install(out/("functional/core.apk" if role=="core" else role+".apk"))
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды",
                      "Разрешить предложения инъекций"):
            e.tap("core",label)
        e.expect("core","Техническая схема журнала: 2")
        u.launch(e.ACTS["m02"])
        e.expect("m02","Подтверждение проходит в CORE.")
        u.launch(e.ACTS["m03"])
        e.expect("m03","Записать уже сделанную инъекцию")
        u.launch(e.ACTS["m01"])
        e.tap("m01","Только еда")
        e.expect("m01","Нет записей выбранного типа.")
        pid=adb("shell","pidof",u.M01)
        if not pid.isdecimal():
            raise AssertionError("Missing journal process")
        picker.seed(out)
        e.expect("m01","Подходит записей: 2")
        if u.node(u.M01,"Только еда").get("enabled")!="false" or adb("shell","pidof",u.M01)!=pid:
            raise AssertionError("The journal filter or process changed")
        if "Success" not in adb("install",str(out/"functional/fixture-meal-picker.apk")).splitlines():
            raise AssertionError("Could not install disposable revocation fixture")
        try:
            result=adb("shell","am","instrument","-w","-e","fixture","GP4JOURNALREVOKE",
                       picker.FIXTURE+"/org.glukopapa.v4.lite.working.FixtureMealPicker")
            if result.splitlines()!=["INSTRUMENTATION_RESULT: journal_revoked=true","INSTRUMENTATION_CODE: -1"]:
                raise AssertionError("Revocation not confirmed")
            e.expect("m01","Нет доступа к журналу.")
            xml=adb("shell","cat",u.DUMP)
            if any(mark in xml for mark in (" · Еда","Итоги записанного питания","Подходит записей: 2","Открыть CORE")):
                raise AssertionError("Revoked journal retained previous rows or actions")
            if adb("shell","pidof",u.M01)!=pid:
                raise AssertionError("Revocation restarted the journal")
        finally:
            if "Success" not in adb("uninstall",picker.FIXTURE).splitlines():
                raise AssertionError("Disposable fixture was not removed")
        print("PASS exact Android 16 kit refreshes the open journal and hides prior rows after revoked access",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


def refresh_journal_position(out):
    spec = importlib.util.spec_from_file_location(
        "return_anchor", pathlib.Path(__file__).with_name("journal-return-anchor-probe.py"))
    probe = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(probe)
    probe.main(out, whole_kit=True)
    print("PASS exact Android 16 kit preserves the visible page-two journal row across live refresh",flush=True)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[2] == "--refresh-journal-position":
        refresh_journal_position(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-journal-live":
        refresh_journal_live(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-module-live":
        refresh_module_live(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-timezone":
        refresh_timezone(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-catalog-plate-time":
        refresh_catalog_plate_time(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-injection-links":
        refresh_injection_links(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-version-only":
        refresh_version_only(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-calendar":
        refresh_calendar(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-journal-and-plate":
        refresh_journal_and_plate(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh-plate":
        refresh_plate(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 3 and sys.argv[2] == "--refresh":
        refresh(pathlib.Path(sys.argv[1]))
    elif len(sys.argv) == 2:
        main(pathlib.Path(sys.argv[1]))
    else:
        raise SystemExit("Usage: functional-v2-kit-probe.py ARTIFACTS [--refresh|--refresh-plate|--refresh-journal-and-plate|--refresh-calendar|--refresh-version-only|--refresh-injection-links|--refresh-catalog-plate-time|--refresh-timezone|--refresh-module-live|--refresh-journal-live|--refresh-journal-position]")
