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
def tap(find, timeout=45, scroll=False, document=False, exact=False, also=None):
    until=time.monotonic()+timeout
    scrolled=0
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp76-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp76-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp76-probe-ui.xml").strip())
            for n in root.iter("node"):
                labels=[n.get(k,"") for k in ("text","content-desc")]
                match=find.casefold() in [label.casefold() for label in labels] if exact else find in labels if document else any(find in label for label in labels)
                if match and also is not None:
                    match=any(m.get("text")==also and m.get("package")==pkg for m in root.iter("node"))
                if match and (not document or "documentsui" in n.get("package","")):
                    x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds","")))
                    if x2<=x1 or y2<=y1 or (n.get("class","").endswith("Button") and y2-y1<30): continue
                    clicked=time.monotonic()
                    shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
                    return clicked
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
        print("GP76 last tap UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    raise RuntimeError("Not found: "+find)
def show(find,timeout=45,package_contains="",enabled=None):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp76-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp76-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp76-probe-ui.xml").strip())
            if any(package_contains in n.get("package","") and (enabled is None or n.get("enabled")==enabled) and any(find in n.get(k,"") for k in ("text","content-desc")) for n in root.iter("node")):return
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP76 last UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    try: print(adb("logcat","-d","-s","PlanSummary","AndroidRuntime").decode()[-7000:],flush=True)
    except subprocess.SubprocessError: pass
    raise RuntimeError("Not visible: "+find)
def start(): shell("am","start","-W","-f","0x10008000","-n",main)
need(serial.startswith("emulator-"),"Emulator serial required")
for prop,val in {"ro.build.version.sdk":"36","ro.hardware":"ranchu","ro.kernel.qemu":"1","sys.boot_completed":"1"}.items():
    need(shell("getprop",prop)==val,"Wrong Android/emulator state")
need(not shell("pm","list","packages","org.glukopapa.v4.lite."),"Fresh emulator required")
need("Success" in adb("install",str(out/"core.apk")).decode(),"Single ordinary CORE install failed")


# Load the exact public publisher verifier from the pinned base checkout.
import importlib.util
helper=pathlib.Path("tests/work-apk/official-xdrip/probe.py").resolve()
spec=importlib.util.spec_from_file_location("pinned_official_xdrip",helper)
source=importlib.util.module_from_spec(spec)
spec.loader.exec_module(source)
p=pathlib.Path(sys.argv[3])/"official-xdrip.apk"
need(source.digest(p)==source.DIGEST,"Unexpected publisher APK bytes")
need(not shell("pm","list","packages",source.SOURCE),"Fresh publisher profile required")
need("Success" in adb("install",str(p)).decode(),"Official xDrip install failed")
path=shell("pm","path",source.SOURCE)
m=re.fullmatch(r"package:(/data/app/[-A-Za-z0-9_./~=+]+/base\.apk)",path)
need(m is not None,"Expected one pinned xDrip base APK")
with source.tempfile.TemporaryDirectory() as d:
    base=pathlib.Path(d)/"base.apk"
    adb("pull",m.group(1),str(base))
    need(source.digest(base)==source.DIGEST,"Installed xDrip bytes differ")

def source_adb(*args, check=True):
    return subprocess.run(["adb","-s",serial,*args],check=check,timeout=90,stdout=subprocess.PIPE).stdout.decode().strip()

source.publisher_mock(source_adb,False)
source_adb("unroot")
source_adb("wait-for-device")
need(shell("id","-u")=="2000","Expected ordinary shell after mock preparation")
shell("input","keyevent","82")
shell("input","keyevent","KEYCODE_HOME")

shell("wm","size","720x1500")
shell("wm","density","180")
start()
tap("Создать локальный профиль",exact=True,scroll=True)
show("Создать локальный профиль",package_contains=pkg,enabled="false")
tap("Проверить xDrip для главной",exact=True,scroll=True)
checked=tap("Проверить источник",exact=True,scroll=True)
tap("Вернуться со статусом",exact=True,timeout=14,
    also="xDrip вернул недавнее показание. История не проверена.")
show("Последняя проверка xDrip: ответ получен для просмотра. История не проверена.",
     timeout=9,package_contains=pkg)
seen=time.monotonic()
need(seen-checked<20,"Live status first seen after expected origin deadline")
deadline=checked+28
remaining=deadline-time.monotonic()
need(remaining>0,"No time left to evaluate expiry")
show("CGM: статус xDrip устарел. История не проверена.",timeout=remaining,package_contains=pkg)
expired=time.monotonic()-checked
need(expired<28,"Expiry not observed before the old 30-second return window")
print("GP160 home status elapsed at live/expired",round(seen-checked,2),round(expired,2),flush=True)
print("GP160 ANDROID16 ORIGINAL STATUS DEADLINE PASS",hashlib.sha256((out/"core.apk").read_bytes()).hexdigest(),flush=True)
