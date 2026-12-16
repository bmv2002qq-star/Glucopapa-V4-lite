"""Disposable API36: save an own catalogue card under module v2 and confirm persistence after rollback."""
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
            shell("rm","-f","/sdcard/gp-plan-link-rollback-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp-plan-link-rollback-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp-plan-link-rollback-probe-ui.xml").strip())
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
            shell("rm","-f","/sdcard/gp-plan-link-rollback-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp-plan-link-rollback-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp-plan-link-rollback-probe-ui.xml").strip())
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

def manager():
    start();tap("Настройки",exact=True,scroll=True);tap("Модули",exact=True,scroll=True)
def select_file(name):
    manager();tap("Выбрать файл модуля",exact=True)
    show("Show roots",package_contains="documentsui")
    filename="gp164-"+name+".gpmodule"
    try:tap(filename,8,document=True)
    except RuntimeError:
        tap("Show roots");tap("Downloads",document=True,exact=True);tap(filename,scroll=True,document=True,exact=True)
def confirm(version):
    show("Подтвердить обновление",package_contains=pkg)
    show("Сводка плана · версия "+str(version),package_contains=pkg)
    tap("Обновить",exact=True)
    show("Версия модуля "+str(version)+" активна",package_contains=pkg)

need(serial.startswith("emulator-"),"Emulator serial required")
for prop,val in {"ro.build.version.sdk":"36","ro.hardware":"ranchu","ro.kernel.qemu":"1","sys.boot_completed":"1"}.items():
    need(shell("getprop",prop)==val,"Wrong Android/emulator state")
need(shell("am","get-current-user")=="0","Fresh emulator user required")
need(not shell("pm","list","packages","org.glukopapa.v4.lite."),"Fresh emulator required")
need("Success" in adb("install",str(out/"core.apk")).decode(),"Single QA CORE failed to install")
def identity():
    need(shell("pm","list","packages","org.glukopapa.v4.lite.").splitlines()==["package:"+pkg],"Unexpected companion")
    paths=shell("pm","path",pkg).splitlines()
    need(len(paths)==1 and paths[0].startswith("package:"),"Expected one installed APK")
    info=shell("dumpsys","package",pkg)
    first=re.search(r"(?m)^\s*firstInstallTime=([^\r\n]+)",info)
    need(first is not None,"Missing first install time")
    digest=shell("sha256sum",paths[0].removeprefix("package:")).split()[0]
    need(digest==hashlib.sha256((out/"core.apk").read_bytes()).hexdigest(),"Wrong installed APK")
    return digest,first.group(1)

before=identity()
shell("settings","put","secure","show_ime_with_hard_keyboard","0")
shell("wm","size","720x1550")
shell("wm","density","180")
shell("input","keyevent","82")
start()
tap("Создать локальный профиль",exact=True,scroll=True)
show("Открыть журнал",package_contains=pkg)
for name in ("v1","v2"):
    adb("push",str(out/"fixtures"/(name+".gpmodule")),"/sdcard/Download/gp164-"+name+".gpmodule")
select_file("v1");confirm(1)
select_file("v2");confirm(2)

def catalog():
    start();tap("Мои продукты",exact=True,scroll=True)
def check_saved_link():
    start();tap("План еды",exact=True,scroll=True)
    show("RollbackQaOwnCard · 12.500 мл · FixtureOwnLabel · версия 1",package_contains=pkg)
    tap("Состав плана",exact=True,scroll=True)
    show("Строк с найденной версией своей карточки: 1 из 1",package_contains=pkg)
    show("Углеводы: 0 г",package_contains=pkg)
catalog()
tap("Новый продукт",exact=True,scroll=True)
enter("Название продукта","RollbackQaOwnCard")
enter("Источник состава","FixtureOwnLabel")
enter("Углеводы на 100","0")
tap("Основа состава",exact=True,scroll=True)
tap("100 мл",exact=True)
tap("Сохранить продукт",exact=True,scroll=True)
show("Продукт сохранён.",package_contains=pkg)
tap("RollbackQaOwnCard\n100 мл · FixtureOwnLabel",exact=True,scroll=True)
tap("Добавить в черновик",exact=True,scroll=True)
show("Источник: FixtureOwnLabel · Версия карточки: 1",package_contains=pkg)
enter("Количество в плане","12.500")
tap("Сохранить в план",exact=True,scroll=True)
check_saved_link()
catalog()
tap("RollbackQaOwnCard\n100 мл · FixtureOwnLabel",exact=True,scroll=True)
tap("Изменить",exact=True,scroll=True)
tap("Источник состава",exact=True,scroll=True,edit_field=True)
shell("input","keyevent","KEYCODE_MOVE_END")
shell("input","text","V2")
show("FixtureOwnLabelV2",package_contains=pkg,focused_edit=True)
tap("Сохранить продукт",exact=True,scroll=True)
show("Продукт сохранён.",package_contains=pkg)
manager();tap("Вернуть проверенную версию",exact=True)
show("Версия модуля 1 активна",package_contains=pkg)
shell("am","force-stop",pkg)
manager();show("Версия модуля 1 активна",package_contains=pkg)
catalog()
tap("RollbackQaOwnCard\n100 мл · FixtureOwnLabelV2",exact=True,scroll=True)
show("Версия: 2",package_contains=pkg)
check_saved_link()
start();tap("Открыть журнал",exact=True,scroll=True)
show("нет записей.",package_contains=pkg)
need(identity()==before,"Rollback touched APK or installation")
print("V4 PLAN CATALOG REVISION AFTER ROLLBACK API36 PASS: plan retains v1 while catalogue retains v2; same installation")
