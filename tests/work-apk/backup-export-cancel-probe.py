"""SAF cancellation never publishes a file; fresh explicit export still succeeds."""
import importlib.util
import pathlib
import sys
import time

spec = importlib.util.spec_from_file_location("files", pathlib.Path(__file__).with_name("backup-file-probe.py"))
files = importlib.util.module_from_spec(spec)
spec.loader.exec_module(files)
u = files.u


def enter_phrase():
    u.click(u.CORE, "Сохранить копию журнала")
    files.secret("Фраза копии", files.PASSWORD)
    files.secret("Повтор фразы", files.PASSWORD)
    u.click(u.CORE, "Подготовить копию")


def main(apks):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    if adb("shell", "pm", "list", "packages", u.CORE) or adb("shell", "ls", files.PATH, check=False) == files.PATH:
        raise RuntimeError("Refusing already installed application or output file")
    installed = False
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        adb("install", str(apks / "core.apk"))
        installed = True
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Копия журнала")
        u.click(u.CORE, "Сохранить копию журнала")
        u.node(u.CORE, "Защитить копию")
        adb("shell", "am", "start", "-W", "-a", "android.settings.SETTINGS")
        until = time.monotonic() + 12
        while time.monotonic() < until:
            resumed = adb("shell", "dumpsys", "activity", "activities")
            if any("ResumedActivity" in row and "com.android.settings/" in row for row in resumed.splitlines()):
                break
            time.sleep(.3)
        else:
            raise AssertionError("Settings never became the foreground activity")
        # Wait for the backup activity to be stopped, without immediately interrupting the transition.
        time.sleep(1)
        u.launch(u.CORE_ACTIVITY)
        u.node(u.CORE, "Выберите действие.")
        enter_phrase()
        files.downloads()
        files.doc_find({"Save", "Сохранить"})
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        u.node(u.CORE, "Выбор файла отменён.")
        if adb("shell", "ls", files.PATH, check=False) == files.PATH:
            raise AssertionError("Cancelled picker produced a backup file")
        enter_phrase()
        files.downloads()
        files.tap(files.doc_find({"Save", "Сохранить"}))
        u.node(u.CORE, "Копия сохранена и проверена повторным чтением.")
        size = adb("shell", "stat", "-c", "%s", files.PATH)
        if not size.isdigit() or int(size) <= 0:
            raise AssertionError("Explicit fresh export did not write a backup")
        print("PASS background dismisses passphrase; picker cancellation writes no file; fresh consent saves verified encrypted file", flush=True)
    except Exception:
        print(adb("logcat", "-d", "-b", "crash", "-t", "40", check=False), flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, files.PATH, check=False)
        if installed:
            adb("uninstall", u.CORE, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
