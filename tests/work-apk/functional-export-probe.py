"""Disposable Android 16: export one confirmed journal fact through native SAF."""
import importlib.util
import pathlib
import re
import sys
import tempfile
import time

def load(name):
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

files = load("backup-file-probe")
e = load("entry-probe")
u = e.ui
DEST = "/sdcard/Download/Glucopapa-journal.gp4w"
PHRASE = "FixtureFunctionalExportOnly2026"
ROLES = ("core", "m01", "m02")

def field(role, label, value):
    e.tap(role, label)
    u.node(e.PKGS[role], label, True)
    time.sleep(.35)
    u.adb("shell", "input", "text", value)
    ime = u.adb("shell", "dumpsys", "input_method", check=False)
    if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime or "isInputViewShown=true" in ime:
        u.adb("shell", "input", "keyevent", "4")
        time.sleep(.35)

def run(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 emulator required")
    if any(adb("shell", "pm", "list", "packages", e.PKGS[r]) for r in ROLES):
        raise RuntimeError("Refusing existing test app")
    if adb("shell","ls","-d",DEST,check=False)==DEST:
        raise RuntimeError("Refusing an existing export")
    installed = []
    save_attempted = False
    previous_ime = adb("shell", "settings", "get", "secure", "show_ime_with_hard_keyboard")
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role in ROLES:
            apk = folder / ("functional/core.apk" if role == "core" else role + ".apk")
            if "Success" not in adb("install", str(apk)).splitlines():
                raise RuntimeError(f"APK install not confirmed: {role}")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        u.launch(e.ACTS["m02"])
        for label, value in (("Поле названия", "FixtureExportMeal"), ("Поле количества", "7")):
            field("m02", label, value)
            e.expect("m02", value)
        e.tap("m02", "Выбор единицы или типа")
        files.tap(u.node(e.PKGS["m02"], "Граммы", True))
        e.tap("m02", "Сейчас")
        e.tap("m02", "Отправить на подтверждение")
        e.expect("m02", "Предложение отправлено. Откройте CORE и подтвердите факт.")
        e.approve()
        e.receipt("m02")
        u.launch(u.CORE_ACTIVITY)
        width,height=map(int,re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1])
        adb("shell","input","swipe",str(width//2),str(height*8//10),str(width//2),str(height*4//10),"350")
        e.tap("core", "Зашифрованная копия журнала")
        e.tap("core", "Сохранить зашифрованную копию")
        for label in ("Фраза копии", "Повторите фразу копии"):
            field("core", label, PHRASE)
        e.tap("core", "Подготовить копию")
        files.downloads()
        save = files.doc_find({"Save", "Сохранить"})
        if adb("shell", "ls", "-d", DEST, check=False) == DEST:
            raise RuntimeError("Refusing a destination created out of band")
        save_attempted = True
        files.tap(save)
        e.expect("core", "Зашифрованная копия сохранена и проверена.")
        if adb("shell", "od", "-An", "-tx1", "-N", "6", DEST).split() != ["47", "50", "34", "57", "01", "01"]:
            raise AssertionError("Local export lacks the expected GP4W version/purpose framing")
        original_hash=adb("shell","sha256sum",DEST).split()[0]
        def verify(phrase, expected, target="Glucopapa-journal.gp4w"):
            e.tap("core","Проверить существующую копию")
            files.downloads()
            files.tap(files.doc_find({target}))
            field("core","Фраза копии",phrase)
            e.tap("core","Проверить")
            e.expect("core",expected)
        verify("WrongFixtureArchive2026","Копия не подтверждена. Проверьте фразу или файл. Журнал не изменён.")
        verify(PHRASE,"Копия проверена. Журнал не изменён.")
        with tempfile.TemporaryDirectory(prefix="gp4w-auth-") as td:
            original=pathlib.Path(td)/"original.gp4w"
            damaged=pathlib.Path(td)/"damaged.gp4w"
            adb("pull",DEST,str(original))
            fake=bytearray(original.read_bytes())
            if len(fake)<64:raise AssertionError("Expected a real encrypted test backup")
            fake[-1]^=1 # Change only the authentication tag of the emulator's own fixture file.
            damaged.write_bytes(fake)
            try:
                # Keep the existing DocumentsProvider entry; native Downloads does not list adb-only new files.
                adb("push",str(damaged),DEST)
                changed_hash=adb("shell","sha256sum",DEST).split()[0]
                if changed_hash==original_hash:raise AssertionError("Test file was not altered")
                verify(PHRASE,"Копия не подтверждена. Проверьте фразу или файл. Журнал не изменён.")
                if adb("shell","sha256sum",DEST).split()[0]!=changed_hash:
                    raise AssertionError("CORE changed the examined test file")
            finally:
                adb("push",str(original),DEST)
        if adb("shell","sha256sum",DEST).split()[0]!=original_hash:
            raise AssertionError("Review wrote to the original encrypted file")
        adb("shell", "am", "force-stop", e.PKGS["m02"])
        e.receipt("m02")
        e.journal("Показано записей: 1")
        print("PASS functional CORE verifies GP4W via SAF, rejects wrong phrase and altered authentication tag, and preserves the original file, receipt and live row", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        if save_attempted:
            adb("shell", "rm", "-f", DEST, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)
        if previous_ime == "null":
            adb("shell", "settings", "delete", "secure", "show_ime_with_hard_keyboard", check=False)
        elif previous_ime in ("0", "1"):
            adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", previous_ime, check=False)

if __name__ == "__main__":
    run(pathlib.Path(sys.argv[1]))
