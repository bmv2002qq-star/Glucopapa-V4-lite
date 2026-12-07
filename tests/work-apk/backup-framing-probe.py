"""Android SAF read-back with strict framing; never restore."""
import importlib.util
import pathlib
import re
import sys
import time
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec);spec.loader.exec_module(u)
NAME="Glucopapa-journal.gp4w"
DOCS="com.google.android.documentsui"
PASSWORD="FixtureBackupOnly2026"
PATH="/sdcard/Download/"+NAME


def secret(label, phrase):
    u.click(u.CORE,label)
    u.adb("shell","input","text",phrase)
    flags=u.adb("shell","dumpsys","input_method",check=False)
    if "mInputShown=true" in flags or "mIsInputViewShown=true" in flags:
        u.adb("shell","input","keyevent","4")


def doc_find(labels, seconds=22, optional=False):
    expire=time.monotonic()+seconds
    labels={s.casefold() for s in labels}
    while time.monotonic()<expire:
        u.adb("shell","rm","-f",u.DUMP,check=False)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        raw=u.adb("shell","cat",u.DUMP,check=False)
        try:
            root=ET.fromstring(raw)
        except ET.ParseError:
            time.sleep(.3)
            continue
        for n in root.iter("node"):
            if "documentsui" in n.get("package","") and n.get("enabled")=="true" and any(
                n.get(k,"").strip().casefold() in labels for k in ("text","content-desc")):
                return n
        time.sleep(.3)
    if optional:return None
    raise AssertionError("Document picker control not found: "+str(labels))


def tap(node):
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds","")))
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))


def downloads():
    nav=doc_find({"Show roots","Open navigation drawer","Open navigation menu","открыть меню навигации"},seconds=7,optional=True)
    if nav is not None:
        tap(nav);tap(doc_find({"Downloads","Загрузки"}))


def select_for_preview():
    u.click(u.CORE,"Проверить файл копии")
    item=doc_find({NAME},seconds=7,optional=True)
    if item is None:
        downloads();item=doc_find({NAME})
    tap(item)


def main(path):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if adb("shell","pm","list","packages",u.CORE) or adb("shell","ls",PATH,check=False)==PATH:
        raise RuntimeError("Refusing to touch existing app or existing file")
    installed=False
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        adb("install",str(path/"core.apk"));installed=True
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль");u.click(u.CORE,"Копия журнала")
        u.click(u.CORE,"Сохранить копию журнала")
        secret("Фраза копии",PASSWORD)
        secret("Повтор фразы",PASSWORD)
        u.click(u.CORE,"Подготовить копию")
        downloads();tap(doc_find({"Save","Сохранить"}))
        u.node(u.CORE,"Копия сохранена и проверена повторным чтением.")
        print("PASS Android document picker saved encrypted file and exact read-back",flush=True)
        select_for_preview()
        secret("Фраза копии",PASSWORD);u.click(u.CORE,"Проверить")
        u.node(u.CORE,"Копия проверена. Еда: 0. Инъекции: 0. Текущий журнал не изменён.")
        adb("shell","printf X >> "+PATH)
        select_for_preview()
        secret("Фраза копии",PASSWORD);u.click(u.CORE,"Проверить")
        u.node(u.CORE,"Копия не подтверждена. Проверьте файл и фразу. Текущий журнал не изменён.")
        print("PASS correctly framed encrypted backup accepted, trailing bytes refused without replacement",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,PATH,check=False)
        if installed:adb("uninstall",u.CORE,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
