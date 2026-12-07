#!/usr/bin/env python3
"""Check exact backup passphrase boundaries through the ordinary Android screen."""
import importlib.util
import pathlib
import sys
import tempfile
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("file_probe", pathlib.Path(__file__).with_name("backup-file-probe.py"))
f = importlib.util.module_from_spec(spec)
spec.loader.exec_module(f)
u = f.u
CONTROL = "gp4w-cancel-fixture.bin"
CONTROL_PATH = "/sdcard/Download/" + CONTROL

def assert_preview_cancel():
    adb = u.adb
    u.click(u.CORE, "Проверить файл копии")
    item = f.doc_find({CONTROL}, seconds=7, optional=True)
    if item is None:
        f.downloads()
        item = f.doc_find({CONTROL})
    f.tap(item)
    f.secret("Фраза копии", f.PASSWORD)
    u.click(u.CORE, "Отмена")
    u.node(u.CORE, CANCELLED)
    u.node(u.CORE, "Проверить файл копии", True)
    print("PASS preview passphrase cancellation independent of file export", flush=True)


def window_summary():
    adb = u.adb
    adb("shell", "rm", "-f", u.DUMP, check=False)
    adb("shell", "uiautomator", "dump", u.DUMP, check=False)
    raw = adb("shell", "cat", u.DUMP, check=False)
    try:
        nodes = ET.fromstring(raw).iter("node")
        print("Focused window nodes:", [
            (n.get("package"), n.get("resource-id"), n.get("class"), n.get("enabled"))
            for n in list(nodes)[:60]
        ], flush=True)
    except ET.ParseError:
        print("No readable view hierarchy", flush=True)


LIMIT = "0123456789abcdef" * 16
EXCESS = LIMIT + "Z"
CANCELLED = "Ввод фразы отменён. Журнал не изменён."
LENGTH_ERROR = "Фраза должна содержать от 12 до 256 символов. Ввод не обрезан."


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 required")
    if adb("shell", "pm", "list", "packages", u.CORE) or adb("shell", "ls", f.PATH, check=False) == f.PATH:
        raise RuntimeError("Refusing existing app or file")
    if adb("shell", "ls", CONTROL_PATH, check=False) == CONTROL_PATH:
        raise RuntimeError("Refusing existing cancellation fixture")
    installed = False
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        adb("install", str(folder / "core.apk"))
        installed = True
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Копия журнала")
        with tempfile.TemporaryDirectory() as tmp:
            control = pathlib.Path(tmp) / CONTROL
            control.write_bytes(b"QA cancellation only; not a journal")
            adb("push", str(control), CONTROL_PATH)
        u.click(u.CORE, "Сохранить копию журнала")
        f.secret("Фраза копии", EXCESS)
        f.secret("Повтор фразы", EXCESS)
        u.click(u.CORE, "Подготовить копию")
        u.node(u.CORE, LENGTH_ERROR)
        u.click(u.CORE, "Отмена")
        u.node(u.CORE, CANCELLED)
        if adb("shell", "ls", f.PATH, check=False) == f.PATH:
            raise AssertionError("Rejected input unexpectedly created an archive")
        print("PASS 257-character export request rejected before opening the file picker", flush=True)
        assert_preview_cancel()

        u.click(u.CORE, "Сохранить копию журнала")
        f.secret("Фраза копии", LIMIT)
        f.secret("Повтор фразы", LIMIT)
        u.click(u.CORE, "Подготовить копию")
        save = f.doc_find({"Save", "Сохранить"}, seconds=10, optional=True)
        if save is None:
            f.downloads()
            save = f.doc_find({"Save", "Сохранить"})
        f.tap(save)
        u.node(u.CORE, "Копия сохранена и проверена повторным чтением.")

        f.select_for_preview()
        f.secret("Фраза копии", EXCESS)
        u.click(u.CORE, "Проверить")
        u.node(u.CORE, LENGTH_ERROR)
        u.click(u.CORE, "Отмена")
        u.node(u.CORE, CANCELLED)
        f.select_for_preview()
        f.secret("Фраза копии", LIMIT)
        u.click(u.CORE, "Проверить")
        u.node(u.CORE, "Копия проверена. Еда: 0. Инъекции: 0. Текущий журнал не изменён.")
        print("PASS both cancellations returned to a clean backup screen; reopening worked", flush=True)
        print("PASS 256-character phrase worked byte-for-byte; adding one character was refused at preview", flush=True)
    except Exception:
        window_summary()
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, f.PATH, CONTROL_PATH, check=False)
        if installed:
            adb("uninstall", u.CORE, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
