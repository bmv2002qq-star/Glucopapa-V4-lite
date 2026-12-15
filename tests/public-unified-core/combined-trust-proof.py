"""One combined ordinary CORE after signing the keyless APK with a temporary signer."""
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

for prop, value in (("ro.build.version.sdk","36"),("ro.hardware","ranchu"),("ro.kernel.qemu","1"),("sys.boot_completed","1")):
    require(adb("shell", "getprop", prop) == value, "Not a clean API36 fixture")
require(not adb("shell", "pm", "list", "packages", "org.glukopapa.v4.lite."),"Existing app present")
adb("shell","input","keyevent","82")
app=out/"combined.apk"
require("Success" in adb("install",str(app)),"One ordinary test APK was not installed")
base=adb("shell","pm","path",pkg).removeprefix("package:")
digest=hashlib.sha256(app.read_bytes()).hexdigest()
require(adb("shell","sha256sum",base).split()[0]==digest,"Installed APK bytes differ")
core()
find_home("Создать локальный профиль")
find_home("Восстановить из копии")
show("Выбрать копию V2")
core()
find_home("Модули")
show("Модуль не установлен.")
u.node(pkg,"Выбрать файл модуля",require_enabled=True)
core()
find_home("Состояние источника xDrip")
click("Проверить источник")
# With complete fictional build pins the probe reaches package/provider lookup,
# not the missing-configuration state. No sensor or provider is installed.
u.node(pkg,"Провайдер xDrip не найден.")
require(adb("shell","pm","list","packages","org.glukopapa.v4.lite.").splitlines()==["package:"+pkg],
        "Unexpected installed companion")
require(adb("shell","sha256sum",base).split()[0]==digest,"Inspection changed installed APK")
print("GP174 ANDROID16 KEYLESS COMBINED TRUST PASS",digest,flush=True)
