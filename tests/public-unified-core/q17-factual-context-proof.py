"""Disposable API36 ranchu only. Does not uninstall, reset, or replace any package."""
import hashlib, os, pathlib, re, subprocess, sys, time
from xml.etree import ElementTree as ET

out = pathlib.Path(sys.argv[1]).resolve()
serial = sys.argv[2]
pkg = "org.glukopapa.v4.lite.core"
main = pkg + "/org.glukopapa.v4.lite.working.WorkCoreActivity"
def adb(*args):
    return subprocess.run(["adb","-s",serial,*args],check=True,timeout=90,stdout=subprocess.PIPE).stdout
def shell(*args): return adb("shell",*args).decode().strip()
def need(ok,message):
    if not ok: raise RuntimeError(message)
def tap(find, timeout=45, scroll=False, document=False, exact=False, edit_field=False):
    until=time.monotonic()+timeout
    scrolled=0
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp180-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp180-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp180-probe-ui.xml").strip())
            for n in root.iter("node"):
                labels=[n.get(k,"") for k in ("text","content-desc")]
                match=find.casefold() in [label.casefold() for label in labels] if exact else find in labels if document else any(find in label for label in labels)
                if match and (not document or "documentsui" in n.get("package","")):
                    if edit_field and (n.get("class")!="android.widget.EditText" or n.get("package")!=pkg): continue
                    x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds","")))
                    if x2<=x1 or y2<=y1 or (find=="Создать локальный профиль" and y2-y1<30): continue
                    shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
                    return
            if scroll and scrolled < 4:
                for n in root.iter("node"):
                    if n.get("scrollable")=="true":
                        x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds","")))
                        x=(x1+x2)//2
                        shell("input","swipe",str(x),str(y1+(y2-y1)*4//5),str(x),str(y1+(y2-y1)//5),"400")
                        scrolled+=1
                        break
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP180 last tap UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    raise RuntimeError("Not found: "+find)
def show(find,timeout=45,package_contains="",enabled=None,focused_edit=False):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp180-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp180-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp180-probe-ui.xml").strip())
            if any(package_contains in n.get("package","") and (enabled is None or n.get("enabled")==enabled) and (not focused_edit or (n.get("class")=="android.widget.EditText" and n.get("focused")=="true")) and any(find in n.get(k,"") for k in ("text","content-desc")) for n in root.iter("node")):return
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP180 last UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    try: print(adb("logcat","-d","-s","PlanSummary","AndroidRuntime").decode()[-7000:],flush=True)
    except subprocess.SubprocessError: pass
    raise RuntimeError("Not visible: "+find)
def start(): shell("am","start","-W","-f","0x10008000","-n",main)
need(serial.startswith("emulator-"),"Emulator serial required")
for prop,val in {"ro.build.version.sdk":"36","ro.hardware":"ranchu","ro.kernel.qemu":"1","sys.boot_completed":"1"}.items():
    need(shell("getprop",prop)==val,"Wrong Android/emulator state")
need(shell("am","get-current-user")=="0","Fresh emulator user required")
need(not shell("pm","list","packages","org.glukopapa.v4.lite."),"Fresh emulator required")
need("Success" in adb("install",str(out/"core.apk")).decode(),"Single ordinary APK install failed")



shell("settings","put","secure","show_ime_with_hard_keyboard","0")
def hide_ime():
    ime=""
    for _ in range(3):
        try: ime=shell("dumpsys","input_method");break
        except subprocess.CalledProcessError: time.sleep(.3)
    if "mInputShown=true" in ime or "mIsInputViewShown=true" in ime:shell("input","keyevent","BACK")

def enter(name,value):
    tap(name,exact=True,scroll=True,edit_field=True)
    show(name,timeout=12,package_contains=pkg,focused_edit=True)
    shell("input","text",value)
    show(value,timeout=12,package_contains=pkg,focused_edit=True)

shell("wm","size","720x1550")
shell("wm","density","180")
shell("input","keyevent","82")
local_sha=hashlib.sha256((out/"core.apk").read_bytes()).hexdigest()
paths=shell("pm","path",pkg).splitlines()
need(len(paths)==1 and paths[0].startswith("package:"),"Expected one installed base APK")
installed_sha=shell("sha256sum",paths[0].removeprefix("package:")).split()[0]
need(installed_sha==local_sha,"Installed bytes differ")
start()
tap("Создать локальный профиль",exact=True,scroll=True)
show("Создать локальный профиль",package_contains=pkg,enabled="false")
tap("План еды",exact=True,scroll=True)
tap("Добавить в план",exact=True,scroll=True)
enter("Название в плане","LAB180Planned")
enter("Количество в плане","30")
tap("Единица плана",exact=True,scroll=True);tap("Миллилитры",exact=True)
tap("Сохранить в план",exact=True,scroll=True)
show("LAB180Planned · 30 мл",package_contains=pkg)

def from_plan():
    start();tap("План еды",exact=True,scroll=True)
    show("LAB180Planned · 30 мл",package_contains=pkg)
    tap("Открыть план в «Инсулин и приём пищи»",exact=True,scroll=True)
    tap("Проверить данные плана",exact=True,scroll=True)
    show("Данные перед расчётом",package_contains=pkg)
    tap("Записать съеденное по этому плану",exact=True,scroll=True)
    show("Контекст черновика: ревизия 1. Порция вводится отдельно.",package_contains=pkg)
    show("Что съели",package_contains=pkg)
    show("Сколько съели",package_contains=pkg)
    shell("uiautomator","dump","/sdcard/gp180-empty.xml")
    root=ET.fromstring(adb("exec-out","cat","/sdcard/gp180-empty.xml").strip())
    fields=[x for x in root.iter("node") if x.get("package")==pkg and x.get("class")=="android.widget.EditText"]
    need(len(fields)==2 and all(x.get("text","") in {"","Что съели","Сколько съели"} for x in fields),
        "The planned name or amount was prefilled in the factual form")

def entered():
    enter("Что съели","LAB180ActuallyEaten")
    enter("Сколько съели","7.5")
    tap("Единица съеденной порции",exact=True,scroll=True);tap("Граммы",exact=True)
    tap("Проверить запись",exact=True,scroll=True)
    show("LAB180ActuallyEaten · 7.5 г",package_contains=pkg)

from_plan();entered();tap("Отмена",exact=True)
start();tap("Открыть журнал",exact=True,scroll=True);show("За этот день нет записей.",package_contains=pkg)
from_plan();entered();tap("Записать факт",exact=True)
show("Запись сохранена в журнале.",package_contains=pkg)
start();tap("Открыть журнал",exact=True,scroll=True)
show("Подтверждённые записи",package_contains=pkg)
shell("uiautomator","dump","/sdcard/gp180-proof.xml")
out_xml=ET.fromstring(adb("exec-out","cat","/sdcard/gp180-proof.xml").strip())
need(sum(n.get("package")==pkg and n.get("content-desc","").startswith("Еда · ") for n in out_xml.iter("node"))==1,
     "Expected exactly the confirmed meal fact")
tap("Еда · ",scroll=True)
show("Записанная порция: 7.5 г",package_contains=pkg)
show("LAB180ActuallyEaten",package_contains=pkg)
show("Контекст черновика: ревизия 1. Записана фактическая порция.",package_contains=pkg)
start();tap("План еды",exact=True,scroll=True);show("LAB180Planned · 30 мл",package_contains=pkg)
print("GP180 ANDROID16 Q17 CONTEXT LINKS ONLY CONFIRMED ACTUAL MEAL PASS",installed_sha,flush=True)
