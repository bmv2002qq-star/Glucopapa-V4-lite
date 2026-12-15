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
            shell("rm","-f","/sdcard/owner-home-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/owner-home-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/owner-home-probe-ui.xml").strip())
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
        print("GP175 last tap UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    raise RuntimeError("Not found: "+find)
def show(find,timeout=45,package_contains="",enabled=None,focused_edit=False):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/owner-home-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/owner-home-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/owner-home-probe-ui.xml").strip())
            if any(package_contains in n.get("package","") and (enabled is None or n.get("enabled")==enabled) and (not focused_edit or (n.get("class")=="android.widget.EditText" and n.get("focused")=="true")) and any(find in n.get(k,"") for k in ("text","content-desc")) for n in root.iter("node")):return
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP175 last UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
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


shell("wm","size","720x1550")
shell("wm","density","180")
shell("input","keyevent","82")
start()
tap("Создать локальный профиль",exact=True)
show("Доступ к журналу отключён.",package_contains=pkg)
show("Канал xDrip:",package_contains=pkg)
show("CGM: проверка на главной ещё не выполнена.",package_contains=pkg)
shell("uiautomator","dump","/sdcard/owner-home-probe-ui.xml")
root=ET.fromstring(adb("exec-out","cat","/sdcard/owner-home-probe-ui.xml").strip())
for node in root.iter("node"):
    if node.get("package")==pkg:
        for field in ("text","content-desc"):
            need("схема журнала" not in node.get(field,"").casefold(),"Developer database schema leaked on home")
tap("Открыть журнал",exact=True,scroll=True)
show("За этот день нет записей.",package_contains=pkg)
print("PASS Android 16 ordinary home: database schema hidden; journal status, CGM warning and journal link preserved",flush=True)
