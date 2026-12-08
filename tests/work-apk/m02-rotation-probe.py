"""Unsubmitted food form only; synthetic data in a disposable Android 16 emulator."""
from datetime import datetime
from zoneinfo import ZoneInfo
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("rotation",pathlib.Path(__file__).with_name("m03-meal-link-rotation-probe.py"))
rotation=importlib.util.module_from_spec(spec)
spec.loader.exec_module(rotation)
e,u=rotation.e,rotation.u

def plan_rotation(adb, role, pkg):
    e.tap(role,"План еды")
    e.expect(role,"План пуст.")
    e.tap(role,"Добавить в план")
    e.enter(role,"Название в плане","FixtureRotatePlan")
    e.enter(role,"Количество в плане","6")
    e.tap(role,"Единица плана")
    choice=u.node(pkg,"Миллилитры",True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",choice.get("bounds","")))
    if not (x1<x2 and y1<y2):raise AssertionError("No usable plan unit option")
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    pid=adb("shell","pidof",pkg)
    if not pid.isdecimal():raise AssertionError("Expected one M02 process")
    for direction in (1,0):
        adb("shell","cmd","window","user-rotation","lock",str(direction))
        rotation.await_rotation(direction)
        if adb("shell","pidof",pkg)!=pid:raise AssertionError("Plan editor process changed")
    for field,value in (("Название в плане","FixtureRotatePlan"),("Количество в плане","6")):
        if u.node(pkg,field).get("text")!=value:raise AssertionError("Plan field reset: "+field)
    e.expect(role,"Миллилитры")
    u.node(pkg,"Сохранить в план",True)
    e.tap(role,"Отмена")
    e.expect(role,"План пуст.")
    adb("shell","am","force-stop",pkg)
    u.launch(e.ACTS[role])
    e.tap(role,"План еды")
    e.expect(role,"План пуст.")
    e.journal("Нет записей за этот день.")
    print("PASS two rotations keep unsaved meal plan fields; cancel and restart leave plan and journal empty",flush=True)


def composition_rotation(adb, role, pkg):
    e.enter(role,"Поле названия","FixtureBeforeComposition")
    e.enter(role,"Поле количества","6")
    e.tap(role,"Выбор единицы или типа")
    unit=u.node(pkg,"Миллилитры",True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",unit.get("bounds","")))
    if not (x1<x2 and y1<y2):raise AssertionError("No usable unit option")
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    e.tap(role,"Сейчас")
    adb("shell","rm","-f",u.DUMP,check=False)
    adb("shell","uiautomator","dump",u.DUMP)
    stamp=re.search(r'\stext="(\d{2}\.\d{2}\.\d{4} \d{2}:\d{2})"',adb("shell","cat",u.DUMP))
    if not stamp:raise AssertionError("Missing original fact time")
    e.tap(role,"Состав тарелки")
    e.expect(role,"Фактический состав тарелки")
    e.tap(role,"Добавить продукт в состав")
    e.enter(role,"Название в составе 2","FixtureUnsavedSecondRow")
    # The second row is intentionally incomplete and cannot become a record.
    pid=adb("shell","pidof",pkg)
    if not pid.isdecimal():raise AssertionError("Expected one M02 process")
    for direction in (1,0):
        adb("shell","cmd","window","user-rotation","lock",str(direction))
        rotation.await_rotation(direction)
        if adb("shell","pidof",pkg)!=pid:raise AssertionError("Composition editor process changed")
    e.expect(role,"Фактический состав тарелки")
    e.expect(role,"FixtureUnsavedSecondRow")
    e.tap(role,"Отмена")
    for label in ("FixtureBeforeComposition","6","Миллилитры",stamp.group(1)):
        e.expect(role,label)
    e.journal("Нет записей за этот день.")
    print("PASS open composition retains an unfinished second row across rotation; cancel keeps the prior form and writes nothing",flush=True)


def catalog_append_time(adb, role, pkg):
    product, source = "FixtureCatalogAppend", "FixtureLabel"
    e.tap(role,"Новый продукт")
    e.enter(role,"Название продукта",product)
    e.enter(role,"Источник на этикетке",source)
    e.tap(role,"Единица каталога")
    node=u.node(pkg,"На 100 г",True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds","")))
    if not (x1<x2 and y1<y2):raise AssertionError("No usable catalog unit")
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    e.tap(role,"Сохранить продукт")
    e.expect(role,product)
    e.enter(role,"Поле количества","6")
    e.tap(role,"Сейчас")
    rotation.await_rotation(0)
    stamp=re.search(r'\stext="(\d{2}\.\d{2}\.\d{4} \d{2}:\d{2})"',adb("shell","cat",u.DUMP))
    if not stamp:raise AssertionError("Missing time before forming a catalog plate")
    e.tap(role,"Состав тарелки")
    e.tap(role,"Внести состав")
    e.expect(role,"Состав тарелки: 1")
    e.expect(role,stamp.group(1))
    e.tap(role,"Добавить из каталога")
    choice=u.node(pkg,product+" · "+source,True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",choice.get("bounds","")))
    if not (x1<x2 and y1<y2):raise AssertionError("No usable catalog product")
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    e.enter(role,"Съеденное количество, г","7")
    e.tap(role,"Добавить в состав")
    e.expect(role,"Состав тарелки: 2")
    e.expect(role,stamp.group(1))
    e.tap(role,"Состав тарелки")
    for amount in (6,7):
        e.expect(role,f"{product} · {amount} г · из каталога")
    e.tap(role,"Отмена")
    e.journal("Нет записей за этот день.")
    print("PASS forming a catalog plate and appending preserve the same selected time and write no fact",flush=True)


def selected_time(adb, role):
    e.tap(role,"Сейчас")
    rotation.await_rotation(0)
    stamp=re.search(r'\stext="(\d{2}\.\d{2}\.\d{4} \d{2}:\d{2})"',adb("shell","cat",u.DUMP))
    if not stamp:raise AssertionError("Missing original entry time")
    return datetime.strptime(stamp.group(1),"%d.%m.%Y %H:%M")


def form_zone(adb):
    spec=importlib.util.spec_from_file_location("zone",pathlib.Path(__file__).with_name("journal-zone-probe.py"))
    zone=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(zone)
    old_zone,new_zone="Pacific/Honolulu","Pacific/Kiritimati"
    zone.change_zone(old_zone)
    e.enter("m02","Поле названия","FixtureZonedMeal")
    e.enter("m02","Поле количества","6")
    e.tap("m02","Выбор единицы или типа")
    item=u.node(e.PKGS["m02"],"Граммы",True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",item.get("bounds","")))
    if not (x1<x2 and y1<y2):raise AssertionError("No usable gram entry")
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    entered=selected_time(adb,"m02")
    expected=entered.replace(tzinfo=ZoneInfo(old_zone)).astimezone(ZoneInfo(new_zone))
    zone.change_zone(new_zone)
    e.expect("m02",expected.strftime("%d.%m.%Y %H:%M"))
    e.tap("m02","Отправить на подтверждение")
    e.expect("m02","Предложение отправлено. Откройте CORE и подтвердите факт.")
    e.journal("Нет записей за этот день.")
    e.approve()
    e.receipt("m02")
    e.journal("Показано записей: 1")
    e.expect("m01","Журнал · "+str(expected.date()))
    rotation.await_rotation(0)
    xml=adb("shell","cat",u.DUMP)
    if not re.search(r'(?:№1 · )?'+expected.strftime("%H:%M")+r':\d{2} · Еда"',xml):
        raise AssertionError("Stored time moved instead of just its local display")
    u.launch(e.ACTS["m03"])
    e.expect("m03","Записать уже сделанную инъекцию")
    shot_time=selected_time(adb,"m03").replace(tzinfo=ZoneInfo(new_zone)).astimezone(ZoneInfo(old_zone))
    zone.change_zone(old_zone)
    e.expect("m03",shot_time.strftime("%d.%m.%Y %H:%M"))
    print("PASS M02 and M03 reformat their selected time with the Android timezone; the same meal instant is recorded once",flush=True)


def main(folder, plan=False, composition=False, append_time=False, form_timezone=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell","pm","list","packages",p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    saved_zone=adb("shell","getprop","persist.sys.timezone") if form_timezone else None
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        adb("shell","cmd","window","user-rotation","lock","0")
        roles=("core","m01","m02","m03") if form_timezone else ("core","m01","m02")
        for role in roles:
            if "Success" not in adb("install",str(folder/(role+".apk"))).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        if form_timezone:e.tap("core","Разрешить предложения инъекций")
        role="m02";pkg=e.PKGS[role]
        u.launch(e.ACTS[role]);e.expect(role,"Подтверждение проходит в CORE.")
        if form_timezone:
            form_zone(adb)
            return
        if append_time:
            catalog_append_time(adb,role,pkg)
            return
        if plan:
            plan_rotation(adb,role,pkg)
            return
        if composition:
            composition_rotation(adb,role,pkg)
            return
        e.enter(role,"Поле названия","FixtureRotatePlate")
        e.enter(role,"Поле количества","6")
        e.tap(role,"Выбор единицы или типа")
        choice=u.node(pkg,"Миллилитры",True)
        x1,y1,x2,y2=map(int,re.findall(r"\d+",choice.get("bounds","")))
        if not (x1<x2 and y1<y2):raise AssertionError("No usable unit option")
        adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
        e.tap(role,"Сейчас")
        rotation.await_rotation(0)
        xml=adb("shell","cat",u.DUMP)
        stamped=re.search(r'\stext="(\d{2}\.\d{2}\.\d{4} \d{2}:\d{2})"',xml)
        if not stamped:raise AssertionError("Missing original fact time")
        pid=adb("shell","pidof",pkg)
        if not pid.isdecimal():raise AssertionError("Expected one M02 process")
        for direction in (1,0):
            adb("shell","cmd","window","user-rotation","lock",str(direction))
            rotation.await_rotation(direction)
            if adb("shell","pidof",pkg)!=pid:raise AssertionError("Form process changed")
        for label in ("FixtureRotatePlate","6","Миллилитры",stamped.group(1)):
            e.expect(role,label)
        u.node(pkg,"Отправить на подтверждение",True)
        e.journal("Нет записей за этот день.")
        print("PASS two rotations preserve unsent M02 food, amount, unit and time; journal empty",flush=True)
    finally:
        if saved_zone:adb("shell","cmd","alarm","set-timezone",saved_zone,check=False)
        adb("shell","cmd","window","user-rotation","free",check=False)
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    if sys.argv[2:] not in ([],["--plan"],["--composition"],["--append-time"],["--form-timezone"]):raise SystemExit("Invalid test mode")
    main(pathlib.Path(sys.argv[1]),sys.argv[2:]==["--plan"],sys.argv[2:]==["--composition"],sys.argv[2:]==["--append-time"],sys.argv[2:]==["--form-timezone"])
