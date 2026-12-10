"""Open exactly the linked meal among newer candidates; disposable Android 16."""
import importlib.util
import pathlib
import re
import sys
import time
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


def signed_injection_buttons():
    # Server-rendered IDs stay inside CORE; assert exact signed M01 row labels before/after navigation.
    root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP))
    return [n.get("content-desc","") for n in root.iter("node")
        if n.get("package")==u.M01 and n.get("content-desc","").startswith("Открыть в CORE · №")
        and n.get("content-desc","").endswith(" · Инъекция")]


def assert_absent(*labels):
    root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP))
    actual={n.get(k,"") for n in root.iter("node") if n.get("package")==u.CORE for k in ("text","content-desc")}
    if any(label in actual for label in labels):
        raise AssertionError("Read-only linked card exposed an unrelated record or action")


def signed_route(code):
    e.tap("m01","Только инъекции")
    e.expect("m01","Подходит записей: 1")
    original=signed_injection_buttons()
    if len(original)!=1:raise AssertionError("Missing signed originating injection")
    e.tap("m01",original[0])
    e.expect("core","Код связанной еды: "+code)
    e.tap("core","Открыть связанную запись еды")
    e.expect("core","Код записи еды: "+code)
    e.expect("core","Продукт: FixtureLinkedMeal")
    e.expect("core","Записанная порция: 42 г")
    assert_absent("Продукт: FixtureNewerMeal","Исправить запись","Начать поправку в CORE")
    e.tap("core","Назад к инъекции")
    e.expect("core","Код связанной еды: "+code)
    e.expect("core","Название: FixtureLinkedShot")
    e.tap("core","Закрыть")
    e.expect("m01","Подходит записей: 1")
    if signed_injection_buttons()!=original:raise AssertionError("Signed M01 filter or originating injection changed")
    e.tap("m01","Все записи");e.expect("m01","Показано записей: 3")
    e.receipt("m03")
    print("PASS signed M01 exact older meal, read-only child, original injection/filter and unchanged journal",flush=True)

    # Unlinked injection may not navigate to the most recent or nearest meal.
    u.launch(e.ACTS["m03"]);e.tap("m03","Закрыть попытку");e.tap("m03","Закрыть")
    e.expect("m03","Локальная попытка закрыта.")
    adb=u.adb
    adb("shell","am","force-stop",e.PKGS["m03"])
    e.write_form("m03","FixtureUnlinked","3","Быстрый");e.approve();e.receipt("m03")
    e.journal("Показано записей: 4")
    e.tap("m01","Только инъекции");e.expect("m01","Подходит записей: 2")
    now=signed_injection_buttons()
    if len(now)!=2:raise AssertionError("Expected exactly two signed injection rows")
    found_unlinked=False
    # Ordinals can shift with filter order, so identify the exact unlinked fixture from its card.
    for label in now:
        e.tap("m01",label);e.expect("core","Подтверждённая запись")
        root=ElementTree.fromstring(u.adb("shell","cat",u.DUMP))
        unlinked=any(n.get("package")==u.CORE and n.get("text")=="Название: FixtureUnlinked" for n in root.iter("node"))
        if unlinked:
            if found_unlinked:raise AssertionError("Duplicate unlinked record")
            e.expect("core","Связь с едой не указана.")
            assert_absent("Открыть связанную запись еды","Продукт: FixtureLinkedMeal","Продукт: FixtureNewerMeal")
            found_unlinked=True
        else:
            e.expect("core","Код связанной еды: "+code)
        e.tap("core","Закрыть");e.expect("m01","Подходит записей: 2")
    if not found_unlinked:raise AssertionError("Unlinked fixture unavailable")
    print("PASS signed M01 unlinked injection offers no inferred meal route",flush=True)


def resumed_core_component(adb):
    focused=adb("shell","dumpsys","activity","activities")
    matches=[line for line in focused.splitlines() if re.search(r"\b(?:topResumedActivity|mResumedActivity)\b",line)]
    return next((line for line in matches if u.CORE+"/" in line),"")


def wait_revoked_link_exit(adb,meal_code):
    deadline=time.monotonic()+15
    while time.monotonic()<deadline:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("shell","uiautomator","dump",u.DUMP,check=False)
        try:
            root=ElementTree.fromstring(adb("shell","cat",u.DUMP,check=False))
        except ElementTree.ParseError:
            continue
        labels={n.get(k,"") for n in root.iter("node") if n.get("package")==u.CORE for k in ("text","content-desc")}
        core=resumed_core_component(adb)
        if {"Код записи еды: "+meal_code,"Продукт: FixtureLinkedMeal","Продукт: FixtureNewerMeal",
            "Назад к инъекции","Уточнённое записанное количество","Сохранить поправку"} & labels or "Correction" in core:
            raise AssertionError("Revoked signed route rendered a meal or handed off to an editor")
        if "WorkJournalDetailsActivity" not in core and "Подтверждённая запись" not in labels:
            return
    raise AssertionError("Revoked exact injection card did not close")


def signed_revocation_route(code):
    adb=u.adb
    e.tap("m01","Только инъекции");e.expect("m01","Подходит записей: 1")
    original=signed_injection_buttons()
    if len(original)!=1:raise AssertionError("Missing exact injection anchor")
    e.tap("m01",original[0]);e.expect("core","Код связанной еды: "+code)
    if "WorkJournalDetailsActivity" not in resumed_core_component(adb):
        raise AssertionError("Expected signed exact CORE card before revocation")
    pid=adb("shell","pidof",u.CORE)
    if not pid.isdecimal():raise AssertionError("Expected one live disposable CORE process")
    try:
        if "disabled-user" not in adb("shell","pm","disable-user","--user","0",u.M01):
            raise AssertionError("Unable to disable the disposable M01 companion")
        # This must still be the original foreground card, not a process restart or
        # an automatic dismissal. The human's next tap exercises the real grant check.
        e.expect("core","Код связанной еды: "+code)
        if "WorkJournalDetailsActivity" not in resumed_core_component(adb):
            raise AssertionError("Exact card left foreground before the revoked tap")
        e.tap("core","Открыть связанную запись еды")
        wait_revoked_link_exit(adb,code)
        if adb("shell","pidof",u.CORE)!=pid:raise AssertionError("CORE process changed instead of denying the revoked route")
    finally:
        if "enabled" not in adb("shell","pm","enable","--user","0",u.M01):
            raise AssertionError("Unable to re-enable the disposable M01 companion")
    u.launch(e.ACTS["m01"])
    if u.node(u.M01,"Все записи").get("enabled")=="true":e.tap("m01","Все записи")
    e.expect("m01","Показано записей: 3")
    e.receipt("m03")
    print("PASS signed M01 disabled after open; unchanged CORE rejected related meal and editor, kept exact receipt and three facts",flush=True)


def main(folder,from_m01=False,revocation=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 required")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0" if from_m01 else "1")
        for role in ("core","m01","m02","m03"):
            pkg=e.PKGS[role]
            apk=folder/("functional/core.apk" if from_m01 and role=="core" else role+".apk")
            if "Success" not in adb("install",str(apk)):raise RuntimeError("APK install not confirmed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал");e.tap("core","Разрешить предложения еды");e.tap("core","Разрешить предложения инъекций")
        e.write_form("m02","FixtureLinkedMeal","42","Граммы");e.approve()
        e.tap("core","Подробности записей");e.tap("core",detail_button("Еда · "))
        code=exact_meal_code()
        e.tap("core","Закрыть")
        if from_m01:
            # Same deterministic fixture reset as the existing signed-injection correction test.
            # The generic Back sent during dialog dismissal can leave the details Activity on top.
            adb("shell","am","force-stop",u.CORE)
            u.launch(u.CORE_ACTIVITY)
        else:
            adb("shell","input","keyevent","4")
        e.expect("core","Проверить предложение")
        u.launch(e.ACTS["m02"]);e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.write_form("m02","FixtureNewerMeal","63","Граммы");e.approve()
        fill_shot(code);e.expect("core","Факт сохранён.")
        e.receipt("m03");e.journal("Показано записей: 3")
        if from_m01:
            (signed_revocation_route if revocation else signed_route)(code)
            return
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
    if sys.argv[2:] not in ([],["--from-m01"],["--from-m01-revocation"]):raise SystemExit("Unexpected linked meal probe mode")
    main(pathlib.Path(sys.argv[1]),len(sys.argv)==3,sys.argv[2:]==["--from-m01-revocation"])
