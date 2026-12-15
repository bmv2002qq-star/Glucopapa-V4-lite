"""Disposable API36 ranchu only. Does not uninstall, reset, or replace any package."""
import pathlib, re, subprocess, sys, time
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
def tap(find, timeout=45, scroll=False, document=False, exact=False):
    until=time.monotonic()+timeout
    scrolled=0
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp69-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp69-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp69-probe-ui.xml").strip())
            for n in root.iter("node"):
                labels=[n.get(k,"") for k in ("text","content-desc")]
                match=find.casefold() in [label.casefold() for label in labels] if exact else find in labels if document else any(find in label for label in labels)
                if match and n.get("enabled")!="false" and (not document or "documentsui" in n.get("package","")):
                    x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds","")))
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
        print("GP69 last tap UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    raise RuntimeError("Not found: "+find)
def show(find,timeout=45,package_contains=""):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp69-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp69-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp69-probe-ui.xml").strip())
            if any(package_contains in n.get("package","") and any(find in n.get(k,"") for k in ("text","content-desc")) for n in root.iter("node")):return
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP69 last UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    try: print(adb("logcat","-d","-s","PlanSummary","AndroidRuntime").decode()[-7000:],flush=True)
    except subprocess.SubprocessError: pass
    raise RuntimeError("Not visible: "+find)
def start(): shell("am","start","-W","-n",main)
import hashlib, json
need(serial.startswith("emulator-"),"Emulator serial required")
for prop,val in {"ro.build.version.sdk":"36","ro.hardware":"ranchu","ro.kernel.qemu":"1","sys.boot_completed":"1"}.items():
    need(shell("getprop",prop)==val,"Wrong Android/emulator state")
need(not shell("pm","list","packages","org.glukopapa.v4.lite."),"Fresh emulator required")
m01="org.glukopapa.v4.lite.m01"
receipt=json.loads((out/"receipt.json").read_text())
need((receipt["package"],receipt["oldVersion"],receipt["candidateVersion"])==(pkg,1002,1017),"Wrong exact preflight identity")
def info(version, digest):
    result=shell("dumpsys","package",pkg)
    found=set(re.findall(r"(?m)^\s*versionCode=(\d+)\b",result))
    first=set(re.findall(r"(?m)^\s*firstInstallTime=([^\r\n]+)",result))
    need(found=={str(version)} and len(first)==1,"Wrong installed version or missing installation time")
    bases=shell("pm","path",pkg).splitlines()
    need(len(bases)==1 and bases[0].startswith("package:"),"Expected one installed base APK")
    need(set(shell("pm","list","packages","org.glukopapa.v4.lite.").splitlines())=={"package:"+pkg,"package:"+m01},"Unexpected installed packages")
    need(shell("sha256sum",bases[0].removeprefix("package:")).split()[0]==digest,"Installed bytes differ from signed preflight")
    return next(iter(first))
for name,pin in (("candidate.apk","candidateSha256"),):
    need(hashlib.sha256((out/name).read_bytes()).hexdigest()==receipt[pin],"Local APK differs from preflight")
shell("input","keyevent","82")
need("Success" in adb("install","-t",str(out/"seeded-1002.apk")).decode().splitlines(),"Historical CORE installation failed")
need("Success" in adb("install",str(out/"baseline-m01.apk")).decode().splitlines(),"Historical M01 installation failed")
def m01_identity():
    result=shell("dumpsys","package",m01)
    need(set(re.findall(r"(?m)^\s*versionCode=(\d+)\b",result))=={"1002"},"Wrong legacy M01 version")
    base=shell("pm","path",m01).splitlines()
    need(len(base)==1 and base[0].startswith("package:"),"Expected installed legacy M01")
    return shell("sha256sum",base[0].removeprefix("package:")).split()[0]
old_m01=m01_identity()
need(old_m01==hashlib.sha256((out/"baseline-m01.apk").read_bytes()).hexdigest(),"Legacy M01 differs from fixture")
first=info(1002,hashlib.sha256((out/"seeded-1002.apk").read_bytes()).hexdigest())
def launch():
    shell("am","start","-W","-f","0x10008000","-n",main)
launch()
show("Локальный профиль не создан.",package_contains=pkg)
tap("Создать локальный профиль",exact=True,scroll=True)

tap("GP70 synthetic seed",exact=True,scroll=True)
show("GP70_SEED_READY",package_contains=pkg)
def xml():
    shell("rm","-f","/sdcard/gp105-ui.xml")
    shell("uiautomator","dump","/sdcard/gp105-ui.xml")
    return ET.fromstring(adb("exec-out","cat","/sdcard/gp105-ui.xml").strip())
def current_meal_code():
    find="Код записи еды: "
    for node in xml().iter("node"):
        if node.get("package")!=pkg: continue
        t=node.get("text","")
        if find in t:
            return t.split(find,1)[1].splitlines()[0].strip()
    raise RuntimeError("Historical meal identifier unavailable")
tap("Подробности записей",exact=True,scroll=True)
tap("Еда · ",scroll=True)
show("Код записи еды:",package_contains=pkg)
meal=current_meal_code()
need(bool(re.fullmatch(r"[A-Za-z0-9_-]+",meal)),"Expected synthetic exact meal identity")
print("GP105 old test-only 1002 contains an actual linked synthetic meal record",flush=True)
shell("am","force-stop",pkg)
need("Success" in adb("install","-r",str(out/"candidate.apk")).decode().splitlines(),"Android rejected replacement")
need(info(1017,receipt["candidateSha256"])==first,"Update lost first installation time")
def verify_history():
    launch();tap("Открыть журнал",exact=True,scroll=True)
    show("Все события",package_contains=pkg)
    tap("Инъекция · быстрый · ",scroll=True)
    show("Код связанной еды: "+meal,package_contains=pkg)
    tap("Открыть связанную запись еды",exact=True,scroll=True)
    show("Код записи еды: "+meal,package_contains=pkg)
verify_history()
print("GP105 exact old receipt opened from linked synthetic injection after migration",flush=True)
shell("am","force-stop",pkg);verify_history()
need(info(1017,receipt["candidateSha256"])==first,"Candidate or first installation changed")
need(m01_identity()==old_m01,"Legacy journal companion changed")
print("GP165 PUBLIC ANDROID16 SYNTHETIC LINKED JOURNAL UPGRADE PASS",receipt["candidateSha256"],flush=True)
