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
            shell("rm","-f","/sdcard/gp173-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp173-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp173-probe-ui.xml").strip())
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
        print("GP173 last tap UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
    except NameError: pass
    raise RuntimeError("Not found: "+find)
def show(find,timeout=45,package_contains="",enabled=None,focused_edit=False):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        try:
            shell("rm","-f","/sdcard/gp173-probe-ui.xml")
            shell("uiautomator","dump","/sdcard/gp173-probe-ui.xml")
            root=ET.fromstring(adb("exec-out","cat","/sdcard/gp173-probe-ui.xml").strip())
            if any(package_contains in n.get("package","") and (enabled is None or n.get("enabled")==enabled) and (not focused_edit or (n.get("class")=="android.widget.EditText" and n.get("focused")=="true")) and any(find in n.get(k,"") for k in ("text","content-desc")) for n in root.iter("node")):return
        except (ET.ParseError, subprocess.SubprocessError): pass
        time.sleep(.4)
    try:
        print("GP173 last UI:",[(n.get("package"),n.get("text"),n.get("content-desc")) for n in root.iter("node") if n.get("text") or n.get("content-desc")],flush=True)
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
import sqlite3, struct
from decimal import Decimal

CARD="LABLOWCard"
SOURCE="LabSource"
ACTION="Дал еду — записать в журнал"

def cold():
    shell("am","force-stop",pkg)
    need(not shell("pidof "+pkg+" || test $? -eq 1"),"CORE not stopped")

def sqlite_rows(tag, database, statement, args=()):
    folder="/data/user/0/"+pkg+"/databases"
    names=shell("ls","-1",folder).splitlines()
    need(database in names,"Database not found: "+database)
    dest=out/(tag+"-"+database)
    adb("pull",folder+"/"+database,str(dest))
    if database+"-wal" in names:
        adb("pull",folder+"/"+database+"-wal",str(dest)+"-wal")
    with sqlite3.connect(dest) as conn:
        return conn.execute(statement,args).fetchall()

def lowscreen():
    start();tap("Низкий сахар",exact=True,scroll=True)
    show("Низкий сахар",package_contains=pkg)

def journal(ref=""):
    start();tap("Открыть журнал",exact=True,scroll=True)
    if not ref:
        show("За этот день нет записей",package_contains=pkg);return
    show("Подтверждённые записи",package_contains=pkg)
    shell("uiautomator","dump","/sdcard/q17-low-journal.xml")
    root=ET.fromstring(adb("exec-out","cat","/sdcard/q17-low-journal.xml").strip())
    rows=[n for n in root.iter("node") if n.get("package")==pkg and n.get("content-desc","").startswith("Еда · ")]
    need(len(rows)==1,"Expected exactly one meal in journal")
    tap("Еда · ",scroll=True)
    show("Код записи еды: "+ref,package_contains=pkg)
    show("Записанная порция: 12.5 г",package_contains=pkg)
    show(CARD,package_contains=pkg)

start();tap("Создать локальный профиль",exact=True,scroll=True)
show("Создать локальный профиль",package_contains=pkg,enabled="false")
tap("Моя тарелка",exact=True,scroll=True)
tap("Открыть свои продукты",exact=True,scroll=True);tap("Новый продукт",exact=True,scroll=True)
enter("Название продукта",CARD);enter("Источник состава",SOURCE)
enter("Углеводы на 100","0")
tap("Основа состава",exact=True,scroll=True);tap("100 г",exact=True)
tap("Сохранить продукт",exact=True,scroll=True);show("Продукт сохранён.",package_contains=pkg)
journal()
cold();adb("root");adb("wait-for-device")
need(shell("id","-u")=="0","Disposable emulator root required; no runtime hooks")
base="/data/user/0/"+pkg+"/databases"
dbnames=shell("ls","-1",base).splitlines()
cards=sqlite_rows("card","working-food-catalog.db","SELECT id,rev,name,source,basis FROM product_version WHERE name=?",(CARD,))
need(len(cards)==1 and cards[0][1:]==(1,CARD,SOURCE,"G"),"Seeded catalogue identity mismatch")
card,rev,_,_,_=cards[0]
main_db=None
for n in dbnames:
    if n.endswith(("-wal","-shm","-journal")) or not re.fullmatch(r"[A-Za-z0-9_.-]+",n):continue
    if sqlite_rows("schema",n,"SELECT 1 FROM sqlite_master WHERE type='table' AND name='core_fact'"):
        main_db=n;break
need(main_db is not None,"Native CORE ledger not found")
Q="SELECT fact_id,request_id,revision,kind,payload FROM core_fact ORDER BY revision"
need(sqlite_rows("before",main_db,Q)==[],"Unexpected journal fact before action")

lowscreen()
tap("Выбрать продукт из каталога",exact=True,scroll=True)
tap(CARD+" · "+SOURCE+" · 100 г",exact=True,scroll=True)
show("Версия: 1",package_contains=pkg)
enter("Количество порции, г","12.500");hide_ime()
tap("Показать углеводы в указанной порции",exact=True,scroll=True)
show("Углеводы в указанной порции:",package_contains=pkg)
show(ACTION,enabled="true",package_contains=pkg)
need(sqlite_rows("armed",main_db,Q)==[],"Preview or manual input wrote facts")
tap(ACTION,exact=True,scroll=True)
show("Запись сохранена в журнале.",package_contains=pkg)
cold()
records=sqlite_rows("committed",main_db,Q)
need(len(records)==1,"Expected one durable confirmed meal")
fid,request,record_rev,kind,payload=records[0]
need(kind=="MEAL" and re.fullmatch(r"low:[a-f0-9-]{36}",request),"Wrong scoped LOW request")
# Parse only the existing synthetic one-item meal payload. All fixture strings ASCII.
pos=2
need(payload[pos]==0,"Unexpected plan linkage");pos+=1
need(struct.unpack_from(">I",payload,pos)[0]==1,"Unexpected row count");pos+=4
def utf():
    global pos
    size=struct.unpack_from(">H",payload,pos)[0];pos+=2
    value=payload[pos:pos+size].decode("ascii");pos+=size
    return value
need([utf() for _ in range(5)]==[card,CARD,SOURCE,str(rev),"G"],"Exact journal catalogue identity lost")
need(payload[pos]==1,"Portion missing");pos+=1
need(Decimal(utf())==Decimal("12.500"),"Entered portion changed")
need(payload[pos:]==b"\0\0\0\0","Unknown nutrients must remain unknown")
lowscreen()
show("Запись сохранена в журнале.",package_contains=pkg)
journal(fid);cold()
need(sqlite_rows("after",main_db,Q)==records,"Restart, readback or journal detail duplicated/changed the fact")
need(shell("pm","list","packages","org.glukopapa.v4.lite.")=="package:"+pkg,"Unexpected companion")
print("LOW NATIVE EXACT CONFIRMED FOOD PASS",installed_sha,flush=True)
