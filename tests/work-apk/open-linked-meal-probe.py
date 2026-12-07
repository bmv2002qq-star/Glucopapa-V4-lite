"""Open exactly the linked meal among more recent candidates; disposable Android 16."""
"""Targeted catalogue -> eaten portion -> owner review, on a throwaway emulator."""
import importlib.util
import pathlib
import re
import sys
import time
import re
from xml.etree import ElementTree

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui


def preview_contains(expected):
    for _ in range(5):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            tree=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            if any(n.get("package")==u.CORE and expected in (n.get("text") or "") for n in tree.iter("node")):
                return
        except ElementTree.ParseError:
            pass
        time.sleep(0.2)
    raise AssertionError("Missing explicit meal code in native preview")


def detail_button(prefix):
    for _ in range(5):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            labels=[n.get("text","") for n in root.iter("node") if n.get("package")==u.CORE and n.get("text","").startswith(prefix)]
            if len(labels)==1:return labels[0]
        except ElementTree.ParseError:
            pass
        time.sleep(0.2)
    raise AssertionError("No single detail button for "+prefix)


def exact_meal_code():
    for _ in range(5):
        u.adb("shell","rm","-f",u.DUMP)
        u.adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP,check=False))
            for n in root.iter("node"):
                if n.get("package")!=u.CORE:continue
                m=re.fullmatch(r"Код записи еды: ([a-f0-9-]{36})",n.get("text",""))
                if m:return m.group(1)
        except ElementTree.ParseError:
            pass
        time.sleep(0.2)
    raise AssertionError("Owner could not see saved meal code")


def fill_shot(code):
    u.launch(e.ACTS["m03"])
    e.tap("m03","Связать с записью еды")
    e.enter("m03","Поле кода еды",code)
    e.tap("m03","Указать связь")
    e.enter("m03","Поле названия","FixtureLinkedShot")
    e.enter("m03","Поле количества","2")
    e.tap("m03","Выбор единицы или типа")
    n=u.node(e.PKGS["m03"],"Быстрый",True)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",n.get("bounds")))
    u.adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    e.tap("m03","Сейчас");e.tap("m03","Отправить на подтверждение")
    e.expect("m03","Предложение отправлено. Откройте CORE и подтвердите факт.")
    u.launch(u.CORE_ACTIVITY);e.tap("core","Проверить предложение")
    e.expect("core","Подтвердить запись");preview_contains("Код связанной еды: "+code)
    e.tap("core","Сохранить факт")


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in ("core","m01","m02","m03"):
            pkg=e.PKGS[role];adb("install",str(folder/(role+".apk")));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал");e.tap("core","Разрешить предложения еды");e.tap("core","Разрешить предложения инъекций")
        e.write_form("m02","FixtureLinkedMeal","42","Граммы");e.approve()
        e.tap("core","Подробности записей");e.tap("core",detail_button("Еда · "))
        code=exact_meal_code()
        e.tap("core","Закрыть")
        adb("shell","input","keyevent","4")
        e.expect("core","Проверить предложение")
        u.launch(e.ACTS["m02"]);e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.write_form("m02","FixtureNewerMeal","63","Граммы");e.approve()
        fill_shot(code);e.expect("core","Факт сохранён.")
        e.receipt("m03");e.journal("Показано записей: 3")
        adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY);e.tap("core","Подробности записей")
        e.tap("core",detail_button("Инъекция · быстрый · "))
        e.expect("core","Код связанной еды: "+code)
        e.tap("core","Открыть связанную запись еды")
        e.expect("core","Код записи еды: "+code)
        e.expect("core","Продукт: FixtureLinkedMeal")
        e.tap("core","Закрыть")
        e.journal("Показано записей: 3")
        print("PASS owner opens exact linked earlier meal despite newer candidate; post-restart navigation creates no facts",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
