"""Restore through one ordinary, certificate-pinned CORE; synthetic API36 only."""
import hashlib
import importlib.util
import json
import os
import pathlib
import re
import sys
import time

out = pathlib.Path(sys.argv[1])
serial = sys.argv[2]
if not re.fullmatch(r"emulator-[0-9]+", serial):
    raise SystemExit("Fresh emulator required")
os.environ["ANDROID_SERIAL"] = serial
root = pathlib.Path(__file__).resolve().parents[1] / "work-apk"
spec = importlib.util.spec_from_file_location("backup_files", root / "backup-file-probe.py")
files = importlib.util.module_from_spec(spec)
spec.loader.exec_module(files)
u = files.u
adb = u.adb
pkg = u.CORE
name = files.NAME
phrase = "FixtureReviewTargetOnly2026"

def require(ok, reason):
    if not ok:
        raise AssertionError(reason)

def core():
    result=adb("shell","am","start","-W","-f","0x10008000","-n",u.CORE_ACTIVITY)
    require("Status: ok" in result,"Could not reopen CORE")

def click(label):
    u.click(pkg, label)

def show(label):
    u.node(pkg, label)

def scroll():
    width, height = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    adb("shell", "input", "swipe", str(width//2), str(height*4//5), str(width//2), str(height//3), "350")

def find_home(label, prefix=False):
    wanted=label.casefold()
    for attempt in range(14):
        adb("shell","uiautomator","dump",u.DUMP)
        xml=adb("shell","cat",u.DUMP)
        try:
            view=u.ElementTree.fromstring(xml)
            for node in view.iter("node"):
                if node.get("package")==pkg and any((node.get(k,"").casefold().startswith(wanted) if prefix
                    else node.get(k,"").casefold()==wanted) for k in ("text","content-desc")):
                    files.tap(node)
                    return
        except u.ElementTree.ParseError:
            pass
        if attempt>=3 and attempt % 2 == 1:
            scroll()
        time.sleep(.35)
    raise AssertionError("Native control missing: "+label)

def copies():
    core()
    find_home("Настройки")
    find_home("Экспорт: зашифрованная копия журнала")
    show("Проверить существующую копию")

def open_journal():
    core()
    find_home("Открыть журнал")
    show("Все события")

def read_text(prefix):
    for _ in range(14):
        adb("shell","uiautomator","dump",u.DUMP)
        try:
            view=u.ElementTree.fromstring(adb("shell","cat",u.DUMP))
            for node in view.iter("node"):
                text=node.get("text","")
                if node.get("package")==pkg and prefix in text:
                    return text
        except u.ElementTree.ParseError:
            pass
        time.sleep(.35)
    raise AssertionError("Expected journal text: "+prefix)

def linked_meal_id():
    open_journal()
    find_home("Инъекция · быстрый · ",prefix=True)
    text=read_text("Код связанной еды: ")
    linked=text.split("Код связанной еды: ",1)[1].splitlines()[0].strip()
    require(re.fullmatch(r"[A-Za-z0-9_-]+",linked),"Missing exact synthetic food link")
    return linked

for prop, value in (("ro.build.version.sdk","36"),("ro.hardware","ranchu"),("ro.kernel.qemu","1"),("sys.boot_completed","1")):
    require(adb("shell", "getprop", prop) == value, "Not a clean API36 fixture")
require(not adb("shell", "pm", "list", "packages", "org.glukopapa.v4.lite."),"Existing app present")
require(adb("shell","ls",files.PATH,check=False)!=files.PATH,"Existing download present")
candidate=out/"candidate.apk"
receipt=json.loads((out/"receipt.json").read_text())
digest=hashlib.sha256(candidate.read_bytes()).hexdigest()
require(digest==receipt["candidateSha256"],"Candidate bytes differ from build receipt")
adb("shell","input","keyevent","82")
adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
require("Success" in adb("install","-t",str(out/"seeded-1002.apk")),"Synthetic baseline not installed")
require("Success" in adb("install",str(out/"baseline-m01.apk")),"Synthetic historical journal not installed")
core()
find_home("Создать локальный профиль")
find_home("GP70 synthetic seed")
show("GP70_SEED_READY")
require("Success" in adb("install","-r",str(candidate)),"Preview candidate not installed")
before=linked_meal_id()
copies()
click("Сохранить зашифрованную копию")
for label in ("Фраза копии","Повторите фразу копии"):
    files.secret(label,phrase)
click("Подготовить копию")
files.downloads()
files.tap(files.doc_find({"Save","Сохранить"}))
show("Зашифрованная копия сохранена и проверена.")
archive_hash=adb("shell","sha256sum",files.PATH).split()[0]
# Remove only the two fixtures installed above on the verified disposable emulator.
require("Success" in adb("uninstall",pkg),"Could not remove fixture source CORE")
require("Success" in adb("uninstall",u.M01),"Could not remove fixture source M01")
test_apk=out/"pinned-restore.apk"
require("Success" in adb("install",str(test_apk)),"Could not install ordinary certificate-pinned APK")
require(adb("shell","pm","list","packages","org.glukopapa.v4.lite.").splitlines()==["package:"+pkg],
        "A companion APK is present during standalone restore")
core()
find_home("Создать локальный профиль")

def open_restore_preview():
    core()
    find_home("Настройки")
    find_home("Восстановить из копии")
    click("Выбрать копию V2")
    item=files.doc_find({name},seconds=7,optional=True)
    if item is None:
        files.downloads()
        item=files.doc_find({name})
    files.tap(item)
    files.secret("Фраза копии",phrase)
    click("Проверить файл")

open_restore_preview()
show("Восстановление в пустой профиль")
click("Отмена")
show("Восстановление отменено. Журнал не изменён.")
open_journal()
read_text("За этот день нет записей.")
open_restore_preview()
show("Восстановление в пустой профиль")
files.secret("Фраза копии",phrase)
click("Восстановить V2")
show("Журнал V2 восстановлен. Поправок: 0. Оригинал зашифрован.")
require(linked_meal_id()==before,"Restored synthetic link differs from the source")
adb("shell","am","force-stop",pkg)
require(linked_meal_id()==before,"Restored synthetic link did not survive restart")
open_restore_preview()
show("Копия V2 не подтверждена.")
require(linked_meal_id()==before,"Rejected repeat changed the restored link")
require(adb("shell","sha256sum",files.PATH).split()[0]==archive_hash,"Restore modified the selected archive")
print("GP172 ANDROID16 ORDINARY PINNED NATIVE RESTORE PASS",
      hashlib.sha256(test_apk.read_bytes()).hexdigest(),flush=True)
