"""Verify the Settings → Modules route on a disposable Android 16 install."""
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
            shell("rm","-f","/sdcard/gp162-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp162-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp162-probe-ui.xml").strip())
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
        print("GP162 last tap UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    raise RuntimeError("Not found: "+find)
def show(find,timeout=45,package_contains="",enabled=None,focused_edit=False):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp162-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp162-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp162-probe-ui.xml").strip())
            if any(package_contains in n.get("package","") and (enabled is None or n.get("enabled")==enabled) and (not focused_edit or (n.get("class")=="android.widget.EditText" and n.get("focused")=="true")) and any(find in n.get(k,"") for k in ("text","content-desc")) for n in root.iter("node")):return
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP162 last UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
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
need("Success" in adb("install",str(out/"core.apk")).decode(),"Install failed")
shell("wm","size","720x1550")
shell("wm","density","180")
shell("input","keyevent","82")

start();tap("Создать локальный профиль",exact=True,scroll=True)
show("Открыть журнал",package_contains=pkg)
tap("Настройки",exact=True,scroll=True)
tap("Диагностика xDrip",exact=True,scroll=True)
show("Только ручная проверка связи.",package_contains=pkg)
show("Проверка ещё не выполнена.",package_contains=pkg)
shell("uiautomator","dump","/sdcard/gp-xdrip-status.xml")
root=ET.fromstring(adb("exec-out","cat","/sdcard/gp-xdrip-status.xml"))
labels=[n.get("text","") for n in root.iter("node") if n.get("package")==pkg]
for forbidden in ("Показать одно показание xDrip", "Проверить историю xDrip (V2)",
                  "Сохранить отдельно, без журнала", "Включить просмотр как в V2",
                  "График отдельной веб-истории", "Вернуться со статусом"):
    need(forbidden not in labels,"Unexpected reading/history action: "+forbidden)
tap("Проверка связи",exact=True)
show("Источник не настроен. Чтение не выполнялось.",package_contains=pkg)
shell("input","keyevent","BACK")
show("Ручные настройки",package_contains=pkg)
tap("Диагностика xDrip",exact=True,scroll=True)
show("Проверка ещё не выполнена.",package_contains=pkg)
start();tap("Открыть журнал",exact=True,scroll=True)
show("нет записей.",package_contains=pkg)
print("V4 XDRIP SETTINGS STATUS API36 PASS: manual only, unconfigured no read, no history, empty journal")
