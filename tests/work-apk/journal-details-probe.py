"""One focused test of the owner-only details screen; disposable API 36."""
import importlib.util
import pathlib
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

s=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(s);s.loader.exec_module(e)
u=e.ui


def current_meal_button():
    deadline=time.monotonic()+30
    while time.monotonic()<deadline:
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:items=ET.fromstring(u.adb("shell","cat",u.DUMP,check=False)).iter("node")
        except ET.ParseError:continue
        rows=[n.get("text","") for n in items if n.get("package")==u.CORE and n.get("text","").startswith("Еда · ")]
        if len(rows)==1:return rows[0]
    raise AssertionError("Expected exactly one recorded meal button")


def main(path):
    adb=u.adb
    pkgs={r:e.PKGS[r] for r in ("core","m02")}
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in pkgs.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,pkg in pkgs.items():
            adb("install",str(path/(role+".apk")));installed.append(pkg)
        target=u.CORE+"/org.glukopapa.v4.lite.working.WorkJournalDetailsActivity"
        # Android reports activity-security errors on stderr; the shared helper returns only stdout.
        assert adb("shell","id","-u")=="2000","Requires unprivileged Android shell caller"
        result=subprocess.run(["adb","shell","am","start","-W","-n",target],capture_output=True,text=True,timeout=45)
        output=result.stdout+"\n"+result.stderr
        assert "not exported" in output.lower() and "Permission Denial" in output,output
        print("PASS Android denied the non-exported detail activity to the shell UID",flush=True)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить предложения еды")
        e.write_form("m02","FixtureDetailMeal","51","Граммы");e.approve()
        u.click(u.CORE,"Подробности записей")
        u.node(u.CORE,"Подробности журнала")
        u.click(u.CORE,current_meal_button())
        u.node(u.CORE,"Подтверждённая запись")
        u.node(u.CORE,"Продукт: FixtureDetailMeal")
        u.node(u.CORE,"Записанная порция: 51 г")
        u.node(u.CORE,"Углеводы: не указано")
        u.click(u.CORE,"Закрыть")
        u.click(u.CORE,"Предыдущий день")
        u.click(u.CORE,"Следующий день")
        u.click(u.CORE,current_meal_button())
        u.node(u.CORE,"Записанная порция: 51 г")
        print("PASS owner-only fact detail; one recorded meal, exact portion and unknown nutrient; external launch denied; day navigation preserves fact",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
