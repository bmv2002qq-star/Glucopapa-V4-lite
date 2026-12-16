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
measured="LAB162Measured · 12.500 мл"
direct="LAB162Whole · БЖУ всей порции"

def launch():
    shell("am","start","-W","-f","0x10008000","-n",main)
def identity():
    need(shell("pm","list","packages","org.glukopapa.v4.lite.").splitlines()==["package:"+pkg],"Unexpected companion APK")
    bases=shell("pm","path",pkg).splitlines()
    need(len(bases)==1 and bases[0].startswith("package:"),"Expected one base APK")
    need(shell("sha256sum",bases[0].removeprefix("package:")).split()[0]==local_sha,"Installed bytes differ from preflight")
    info=shell("dumpsys","package",pkg)
    return tuple(re.search(r"(?m)^\s*"+k+r"=([^\r\n]+)",info).group(1).strip() for k in ("versionCode","firstInstallTime","lastUpdateTime"))
before=identity()
launch()
show("Локальный профиль не создан.",package_contains=pkg)
tap("Создать локальный профиль",exact=True,scroll=True)
show("Открыть журнал",package_contains=pkg)
def empty_journal():
    launch()
    tap("Открыть журнал",exact=True,scroll=True)
    show("нет записей.",package_contains=pkg)
empty_journal()
shell("settings","put","secure","show_ime_with_hard_keyboard","0")
launch();tap("План еды",exact=True,scroll=True)
show("План пуст.",package_contains=pkg)
def visible_plan_row(expected):
    last=[]
    for i in range(6):
        shell("rm","-f","/sdcard/gp164-plan.xml")
        shell("uiautomator","dump","/sdcard/gp164-plan.xml")
        root=ET.fromstring(adb("exec-out","cat","/sdcard/gp164-plan.xml").strip())
        nodes=[n for n in root.iter("node") if n.get("package")==pkg]
        last=[n.get("text") for n in nodes if n.get("text")]
        if any(n.get("text")==expected for n in nodes):return
        panel=next((n for n in nodes if n.get("scrollable")=="true"),None)
        if panel is not None:
            x1,y1,x2,y2=map(int,re.findall(r"\d+",panel.get("bounds","")))
            x=(x1+x2)//2
            ybottom,ytop=y1+4*(y2-y1)//5,y1+(y2-y1)//4
            bottom,top=(ybottom,ytop) if i<3 else (ytop,ybottom)
            shell("input","swipe",str(x),str(bottom),str(x),str(top),"400")
        time.sleep(.35)
    raise RuntimeError("Expected saved plan row "+expected+"; last UI: "+repr(last))
def add(label,amount,unit):
    tap("Добавить в план",exact=True,scroll=True)
    show("Строка плана",package_contains=pkg)
    enter("Название в плане",label)
    enter("Количество в плане",amount)
    show("Строка плана",timeout=12,package_contains=pkg)
    tap("Единица плана",exact=True,scroll=True);tap(unit,exact=True)
    tap("Сохранить в план",exact=True,scroll=True)
    visible_plan_row(label+" · "+amount+(" г" if unit=="Граммы" else " мл"))
add("LABModuleGrams","12.500","Граммы")
add("LABModuleMillilitres","25","Миллилитры")
for name in ("v1","v2","foreign"):
    adb("push",str(out/"fixtures"/(name+".gpmodule")),"/sdcard/Download/gp164-"+name+".gpmodule")
def manager():
    launch();tap("Модули",exact=True,scroll=True)
def activate(name,version):
    manager();tap("Выбрать файл модуля",exact=True)
    show("Show roots",package_contains="documentsui")
    filename="gp164-"+name+".gpmodule"
    try:tap(filename,8,document=True)
    except RuntimeError:
        tap("Show roots");tap("Downloads",document=True,exact=True);tap(filename,scroll=True,document=True,exact=True)
    if version is None:
        show("Изменение отклонено.",package_contains=pkg)
    else:
        show("Версия модуля "+str(version)+" активна",package_contains=pkg)
def verify(value):
    launch();tap("План еды",exact=True,scroll=True)
    show("Сводка плана: условный результат = "+str(value),package_contains=pkg)
    visible_plan_row("LABModuleGrams · 12.500 г")
    visible_plan_row("LABModuleMillilitres · 25 мл")
activate("v1",1);verify(4)
activate("v2",2);verify(2)
activate("foreign",None);verify(2)
need(identity()==before,"Module update changed the APK or installation")
launch()
tap("План еды",exact=True,scroll=True)
tap("Открыть план в «Инсулин и приём пищи»",exact=True,scroll=True)
show("Сохранённый черновик плана",package_contains=pkg)
visible_plan_row("LABModuleGrams · 12.500 г")
visible_plan_row("LABModuleMillilitres · 25 мл")
empty_journal()
# Save a new plan row while v2 is active; rolling back the module must
# not roll back the application's saved plan to a snapshot from v1.
launch();tap("План еды",exact=True,scroll=True)
add("LABModuleAfterV2","7","Граммы")
need(identity()==before,"Saving a draft changed installation identity")
manager()
show("Версия модуля 2 активна",package_contains=pkg)
tap("Вернуть проверенную версию",exact=True)
show("Версия модуля 1 активна",package_contains=pkg)
shell("am","force-stop",pkg)
manager()
show("Версия модуля 1 активна",package_contains=pkg)
launch();tap("План еды",exact=True,scroll=True)
for row in ("LABModuleGrams · 12.500 г", "LABModuleMillilitres · 25 мл", "LABModuleAfterV2 · 7 г"):
    visible_plan_row(row)
empty_journal()
need(identity()==before,"Module rollback changed app bytes or install timestamps")
print("GP164 PUBLIC ANDROID16 MODULE UPDATE AND ROLLBACK PASS",local_sha,flush=True)
