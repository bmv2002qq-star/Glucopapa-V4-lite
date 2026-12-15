"""One ordinary CORE checks the same synthetic archive against two disposable journals."""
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

def find_home(label):
    wanted=label.casefold()
    for _ in range(7):
        adb("shell","uiautomator","dump",u.DUMP)
        xml=adb("shell","cat",u.DUMP)
        try:
            view=u.ElementTree.fromstring(xml)
            for node in view.iter("node"):
                if node.get("package")==pkg and any(node.get(k,"").casefold()==wanted for k in ("text","content-desc")):
                    files.tap(node)
                    return
        except u.ElementTree.ParseError:
            pass
        scroll()
    raise AssertionError("Home control missing: "+label)

def copies():
    core()
    find_home("Зашифрованная копия журнала")
    show("Проверить существующую копию")

def preview():
    click("Проверить существующую копию")
    item = files.doc_find({name}, seconds=6, optional=True)
    if item is None:
        files.downloads()
        item = files.doc_find({name})
    files.tap(item)
    files.secret("Фраза копии", phrase)
    click("Проверить")

def history():
    core()
    find_home("Открыть журнал")
    show("Все события")
    # The label is assembled dynamically; record existence is checked from the native UI.
    adb("shell", "uiautomator", "dump", u.DUMP)
    return adb("shell", "cat", u.DUMP)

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
click("Создать локальный профиль")
find_home("GP70 synthetic seed")
show("GP70_SEED_READY")
require("Success" in adb("install","-r",str(candidate)),"Preview candidate not installed")
before=history()
require("Инъекция · " in before and "Еда · " in before,"Nonempty fixture missing from native journal")
copies()
click("Сохранить зашифрованную копию")
for label in ("Фраза копии","Повторите фразу копии"):
    files.secret(label,phrase)
click("Подготовить копию")
files.downloads()
files.tap(files.doc_find({"Save","Сохранить"}))
show("Зашифрованная копия сохранена и проверена.")
archive_hash=adb("shell","sha256sum",files.PATH).split()[0]
preview()
show("Копия проверена. Журнал не изменён. Текущий журнал содержит записи.")
after=history()
require("Инъекция · " in after and "Еда · " in after,"Read-only preview changed the visible records")
# Only the two synthetic APKs installed above on the verified throwaway emulator are removed.
require("Success" in adb("uninstall",pkg),"Could not replace isolated fixture with fresh profile")
require("Success" in adb("uninstall",u.M01),"Could not remove isolated legacy journal")
require("Success" in adb("install",str(candidate)),"Could not install exact ordinary single CORE")
core()
click("Создать локальный профиль")
copies()
preview()
show("Копия проверена. Журнал не изменён. Текущий журнал пуст.")
empty=history()
require("Инъекция · " not in empty and "Еда · " not in empty,"Preview imported records into the fresh profile")
require(adb("shell","sha256sum",files.PATH).split()[0]==archive_hash,"Preview changed archive bytes")
require(adb("shell","pm","list","packages","org.glukopapa.v4.lite.").splitlines()==["package:"+pkg],
        "Fresh preview used a companion APK")
print("GP169 ANDROID16 NATIVE ARCHIVE TARGET PREVIEW PASS",digest,flush=True)
