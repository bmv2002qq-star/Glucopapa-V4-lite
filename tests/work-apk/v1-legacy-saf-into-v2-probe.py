"""Ordinary V1 archive through Android DocumentsUI into explicit Trial V2 legacy restore."""
import importlib.util
import pathlib
import re
import sys
import time
import xml.etree.ElementTree as ET


def load(name):
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


e, f = load("entry-probe"), load("backup-file-probe")
u = e.ui
PHRASE = "FixtureLegacySafV1IntoV22026"
PREVIEW = "Предпросмотр старой копии V1"
CONFIRM = "Подтверждение замены старой копией V1"
WARNING = ("Текущих записей: 2. В копии записей: 1, поправок: 0. "
           "Текущий журнал заменится. Сначала будет сохранён зашифрованный оригинал.")


def journal_rows(expected):
    end = time.monotonic() + 30
    while time.monotonic() < end:
        u.adb("shell", "rm", "-f", u.DUMP)
        u.adb("shell", "uiautomator", "dump", u.DUMP, check=False)
        try:
            tree = ET.fromstring(u.adb("shell", "cat", u.DUMP, check=False))
        except ET.ParseError:
            time.sleep(0.3)
            continue
        rows = [n.get("text", "") for n in tree.iter("node") if n.get("package") == u.CORE
                and n.get("text", "").startswith(("Еда · ", "Инъекция · "))]
        if len(rows) == expected and sum(row.startswith("Еда · ") for row in rows) == 1:
            return rows
    raise AssertionError(f"Expected exactly {expected} owner journal rows, including one meal")


def reset_core():
    u.adb("shell", "am", "force-stop", u.CORE)
    u.launch(u.CORE_ACTIVITY)


def visible_journal(expected):
    reset_core()
    u.click(u.CORE, "Подробности записей")
    rows = journal_rows(expected)
    u.click(u.CORE, next(row for row in rows if row.startswith("Еда · ")))
    u.node(u.CORE, "Продукт: FixtureLegacyMealA")
    u.node(u.CORE, "Записанная порция: 37 г")
    u.click(u.CORE, "Закрыть")
    if expected == 2:
        u.click(u.CORE, next(row for row in rows if row.startswith("Инъекция · быстрый · ")))
        u.node(u.CORE, "Название: FixtureLegacyLaterB")
        u.node(u.CORE, "Записано: 1 ЕД")
        u.click(u.CORE, "Закрыть")
    reset_core()


def source_hash():
    output = u.adb("shell", "sha256sum", f.PATH)
    digest = output.split()[0]
    if not re.fullmatch(r"[0-9a-f]{64}", digest):
        raise AssertionError("Expected SHA-256 of actual V1 Downloads file")
    return digest


def pick_v1_document():
    item = f.doc_find({f.NAME}, seconds=7, optional=True)
    if item is None:
        f.downloads()
        item = f.doc_find({f.NAME})
    f.tap(item)


def choose_legacy():
    u.click(u.CORE, "Выбрать старую копию V1")
    pick_v1_document()
    u.node(u.CORE, PREVIEW)
    f.secret("Фраза копии", PHRASE)
    u.click(u.CORE, "Проверить файл V1")
    u.node(u.CORE, CONFIRM)
    u.node(u.CORE, WARNING)


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    if adb("shell", "ls", f.PATH, check=False) == f.PATH:
        raise RuntimeError("Refusing existing V1 file")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for role, pkg in e.PKGS.items():
            adb("install", str(folder / (role + ".apk")))
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for action in ("Создать локальный профиль", "Разрешить журнал",
                       "Разрешить предложения еды", "Разрешить предложения инъекций"):
            u.click(u.CORE, action)
        e.write_form("m02", "FixtureLegacyMealA", "37", "Граммы")
        e.approve()
        u.click(u.CORE, "Копия журнала")
        u.click(u.CORE, "Сохранить копию журнала")
        f.secret("Фраза копии", PHRASE)
        f.secret("Повтор фразы", PHRASE)
        u.click(u.CORE, "Подготовить копию")
        f.downloads()
        f.tap(f.doc_find({"Save", "Сохранить"}))
        u.node(u.CORE, "Копия сохранена и проверена повторным чтением.")
        exact = source_hash()

        adb("install", "-r", str(folder / "v2/core.apk"))
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE, "Испытательная схема журнала: 2")
        e.write_form("m03", "FixtureLegacyLaterB", "1", "Быстрый")
        e.approve()
        visible_journal(2)

        u.click(u.CORE, "Копия журнала V2")
        u.click(u.CORE, "Выбрать копию V2")
        pick_v1_document()
        u.node(u.CORE, "Предпросмотр копии V2")
        f.secret("Фраза копии", PHRASE)
        u.click(u.CORE, "Проверить файл")
        u.node(u.CORE, "Копия V2 не подтверждена.")
        assert source_hash()==exact
        print("PASS V2 entry rejected actual V1 file without implicit fallback",flush=True)
        choose_legacy()
        u.click(u.CORE, "Отмена")
        u.node(u.CORE, "Восстановление отменено. Журнал не изменён.")
        assert source_hash() == exact
        adb("shell", "input", "keyevent", "4")
        visible_journal(2)

        u.click(u.CORE, "Копия журнала V2")
        choose_legacy()
        f.secret("Фраза копии", PHRASE)
        u.click(u.CORE, "Восстановить старую копию V1")
        u.node(u.CORE, "Журнал V2 восстановлен. Поправок: 0. Оригинал зашифрован.")
        assert source_hash() == exact
        for pkg in (u.CORE, u.M01):
            adb("shell", "am", "force-stop", pkg)
        e.journal("Показано записей: 1")
        adb("shell", "input", "keyevent", "4")
        visible_journal(1)
        print("PASS actual V1 SAF archive; legacy preview/cancel preserved both entries, confirmation restored exact meal details after restart, source bytes unchanged", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, f.PATH, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
