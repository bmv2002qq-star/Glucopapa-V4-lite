"""Only on a disposable Android 16 emulator: return to an exact journal row on page two."""
import importlib.util
import pathlib
import re
import sys
from xml.etree import ElementTree

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(spec);spec.loader.exec_module(u)
FIXTURE="org.glukopapa.v4.lite.fixture.mealpicker"
RUNNER=FIXTURE+"/org.glukopapa.v4.lite.working.FixtureMealPicker"
PREFIX="Открыть в CORE · №34 · "

def snap():
    u.adb("shell","rm","-f",u.DUMP,check=False)
    u.adb("shell","uiautomator","dump",u.DUMP)
    return ElementTree.fromstring(u.adb("shell","cat",u.DUMP))

def seek():
    for _ in range(42):
        root=snap()
        found=[n.get("content-desc","") for n in root.iter("node") if n.get("package")==u.M01
               and n.get("content-desc","").startswith(PREFIX)]
        if len(found)==1:return found[0]
        views=[n for n in root.iter("node") if n.get("package")==u.M01 and n.get("class")=="android.widget.ScrollView"]
        if len(views)!=1:raise AssertionError("Expected one journal scroll area")
        x1,y1,x2,y2=map(int,re.findall(r"\d+",views[0].get("bounds","")))
        if y2-y1<56:raise AssertionError("Journal scroll area too small: "+repr((x1,y1,x2,y2)))
        x=str((x1+x2)//2)
        u.adb("shell","input","swipe",x,str(y2-6),x,str(y1+6),"80")
    raise AssertionError("Could not reach the page-two row")

def main(folder, whole_kit=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    roles=((u.CORE,"functional/core.apk"),(u.M01,"m01.apk"),(FIXTURE,"functional/fixture-meal-picker.apk"))
    m02,m03="org.glukopapa.v4.lite.m02","org.glukopapa.v4.lite.m03"
    if whole_kit: roles+=((m02,"m02.apk"),(m03,"m03.apk"))
    if any(adb("shell","pm","list","packages",pkg) for pkg,_ in roles):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        # A fixed, small viewport must still expose both the list and full totals.
        if not whole_kit:
            adb("shell","wm","size","320x640")
            adb("shell","wm","density","160")
        adb("shell","input","keyevent","82")
        for pkg,file in roles:
            if "Success" not in adb("install",str(folder/file)).splitlines():raise AssertionError("Install failed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал")
        u.node(u.CORE,"Доступ к журналу разрешён.")
        if whole_kit:
            for pkg,title,screen in ((m02,"Разрешить предложения еды","WorkMealEntryActivity"),
                                     (m03,"Разрешить предложения инъекций","WorkInjectionEntryActivity")):
                u.click(u.CORE,title)
            for pkg,screen in ((m02,"WorkMealEntryActivity"),(m03,"WorkInjectionEntryActivity")):
                u.launch(pkg+"/org.glukopapa.v4.lite.working."+screen)
                u.node(pkg,"Подтверждение проходит в CORE.")
            adb("shell","wm","size","320x640")
            adb("shell","wm","density","160")
        adb("shell","am","force-stop",u.CORE)
        result=adb("shell","am","instrument","-w","-e","fixture","GP4JOURNALRETURN",RUNNER)
        if "return_rows=36" not in result or "INSTRUMENTATION_CODE: -1" not in result:
            raise AssertionError("Disposable pagination fixture failed")
        adb("uninstall",FIXTURE)
        installed.remove(FIXTURE)
        u.launch(u.M01_ACTIVITY)
        u.click(u.M01,"7 дней")
        u.node(u.M01,"Показано записей: 30")
        u.click(u.M01,"Подробнее об итогах питания")
        u.node(u.M01,"Итоги питания за период")
        totals=u.adb("shell","cat",u.DUMP)
        for field in ("углеводы не указаны в 36 из 36 записей","белки не указаны в 36 из 36 записей",
                      "жиры не указаны в 36 из 36 записей","энергия не указана в 36 из 36 записей"):
            if field not in totals:raise AssertionError("Full nutrition totals were truncated: "+field)
        u.click(u.M01,"Закрыть итоги")
        u.node(u.M01,"Показано записей: 30")
        u.click(u.M01,"Следующая страница")
        u.node(u.M01,"Показано записей: 36")
        action=seek()
        pid=adb("shell","pidof",u.M01)
        if not pid.isdecimal():raise AssertionError("Missing journal process")
        if "Success" not in adb("install",str(folder/"functional/fixture-meal-picker.apk")).splitlines():
            raise AssertionError("Install disposable append fixture failed")
        installed.append(FIXTURE)
        result=adb("shell","am","instrument","-w","-e","fixture","GP4JOURNALAPPEND",RUNNER)
        if "return_rows=37" not in result or "INSTRUMENTATION_CODE: -1" not in result:
            raise AssertionError("Disposable append failed")
        u.node(u.M01,"Показано записей: 37")
        if u.node(u.M01,action,True).get("clickable")!="true" or adb("shell","pidof",u.M01)!=pid:
            raise AssertionError("Auto-refresh lost the visible page-two row")
        print("PASS automatic refresh preserves the visible row on page two after one new fact",flush=True)
        u.click(u.M01,action)
        u.node(u.CORE,"Продукт: FixtureJournalReturn34")
        u.click(u.CORE,"Закрыть")
        u.node(u.M01,"Показано записей: 37")
        returned=u.node(u.M01,action,True)
        if returned.get("clickable")!="true":raise AssertionError("Expected the same row in the viewport")
        print("PASS compact totals remain available and leave room to scroll; return shows the exact row on fresh page two",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
