#!/usr/bin/env python3
"""Production-shaped CORE can export a protected original, but cannot restore."""
import importlib.util
import pathlib
import sys
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("file_probe", pathlib.Path(__file__).with_name("backup-file-probe.py"))
f = importlib.util.module_from_spec(spec)
spec.loader.exec_module(f)
u = f.u
DRIVER = "org.glukopapa.v4.lite.fixture.transfer"
NAME = "Glucopapa-before-restore.gp4w"
FILE = "/sdcard/Download/" + NAME
EXPORT = "Сохранить версию до восстановления"

def assert_absent(*labels):
    u.adb("shell", "rm", "-f", u.DUMP)
    u.adb("shell", "uiautomator", "dump", u.DUMP)
    tree = ET.fromstring(u.adb("shell", "cat", u.DUMP))
    for node in tree.iter("node"):
        if node.get("package") == u.CORE and node.get("text") in labels:
            raise AssertionError("Unexpected backup action: " + node.get("text"))

def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell", "pm", "list", "packages", p) for p in (u.CORE, DRIVER)) or adb("shell", "ls", FILE, check=False) == FILE:
        raise RuntimeError("Refusing existing app or file")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for package, name in ((u.CORE, "core.apk"), (DRIVER, "fixture-transfer.apk")):
            adb("install", str(folder / name))
            installed.append(package)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Копия журнала")
        u.node(u.CORE, "Проверить файл копии")
        assert_absent(EXPORT, "Подготовить восстановление")

        out = adb("shell", "am", "instrument", "-w", "-e", "fixture", "GP4LEGACYV1",
                  DRIVER + "/org.glukopapa.v4.lite.working.FixtureLinkedWriter")
        if "INSTRUMENTATION_RESULT: v1restore=PASS" not in out or "INSTRUMENTATION_RESULT: result=PASS" not in out:
            raise AssertionError("Isolated restore fixture did not prepare a protected original")
        adb("shell", "am", "force-stop", u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Копия журнала")
        u.node(u.CORE, EXPORT, True)
        assert_absent("Подготовить восстановление")
        u.click(u.CORE, EXPORT)
        f.secret("Фраза копии", "WrongOriginalPhrase2026")
        u.click(u.CORE, "Проверить")
        u.node(u.CORE, "Оригинал не подтверждён. Проверьте фразу или наличие сохранённой версии.")
        if adb("shell", "ls", FILE, check=False) == FILE:
            raise AssertionError("Wrong passphrase exported a file")
        u.click(u.CORE, EXPORT)
        f.secret("Фраза копии", "Disposable%slegacy%sfence%sarchive")
        u.click(u.CORE, "Проверить")
        f.downloads()
        f.tap(f.doc_find({"Save", "Сохранить"}))
        u.node(u.CORE, "Оригинал сохранён и проверен повторным чтением.")
        print("PASS normal CORE exported only the verified protected original; ordinary restore remained unavailable", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, FILE, check=False)
        for package in reversed(installed):
            adb("uninstall", package, check=False)

if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
