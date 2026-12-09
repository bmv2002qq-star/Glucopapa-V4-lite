"""Functional V2 CORE, real protected write attempts from both modules; no restore."""
import importlib.util
import pathlib
import re
import sys


def load(name):
    spec=importlib.util.spec_from_file_location(name,pathlib.Path(__file__).with_name(name+".py"))
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
    return module


meal=load("v1-bound-meal-probe")
shot=load("v1-bound-probe")
e,u=meal.e,meal.u


def v2_epoch_path(adb):
    files=load("backup-file-probe")
    name="Glucopapa-v2-trial.gp4w"
    path="/sdcard/Download/"+name
    phrase="FixtureOnlyV2Epoch2026"
    if adb("shell","ls",path,check=False)==path:
        raise RuntimeError("Refusing existing archive")
    try:
        u.launch(e.ACTS["m02"]);meal.stage_meal();e.approve();e.receipt("m02")
        e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        u.launch(e.ACTS["core"]);e.tap("core","Проверка восстановления V2")
        e.tap("core","Сохранить копию V2")
        files.secret("Фраза копии",phrase);e.tap("core","Подготовить файл")
        files.downloads();files.tap(files.doc_find({"Save","Сохранить"}))
        e.expect("core","Копия V2 сохранена и перечитана.")
        print("PASS V2 archive saved through SAF and read back before staging old attempt",flush=True)
        # Starting CORE again resumes its top Activity. Return to the home screen explicitly.
        adb("shell","input","keyevent","KEYCODE_BACK")
        e.expect("core","Проверка восстановления V2")
        u.launch(e.ACTS["m02"]);meal.stage_meal()
        u.launch(e.ACTS["core"]);e.tap("core","Проверка восстановления V2")
        e.tap("core","Выбрать копию V2")
        item=files.doc_find({name},seconds=7,optional=True)
        if item is None:
            files.downloads();item=files.doc_find({name})
        files.tap(item)
        e.expect("core","Предпросмотр копии V2")
        files.secret("Фраза копии",phrase);e.tap("core","Проверить файл")
        e.expect("core","Подтверждение замены V2")
        files.secret("Фраза копии",phrase);e.tap("core","Восстановить V2")
        e.expect("core","Журнал V2 восстановлен. Поправок: 0. Оригинал зашифрован.")
        adb("shell","input","keyevent","KEYCODE_BACK")
        e.expect("core","Старые версии модулей не могут отправлять записи или сверять квитанции в этом журнале. Журнал доступен отдельно.")
        e.tap("core","Проверить предложение");e.expect("core","Нет предложения для подтверждения.")
        u.launch(e.ACTS["m02"]);e.tap("m02","Проверить квитанцию");e.expect("m02",meal.STALE)
        adb("shell","am","force-stop",e.PKGS["m02"])
        u.launch(e.ACTS["m02"]);e.expect("m02",meal.STALE)
        if u.node(e.PKGS["m02"],"Попытка недействительна").get("enabled")!="false":
            raise AssertionError("Old epoch revived a protected draft")
        e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        meal.stage_meal();e.approve();e.receipt("m02");e.journal("Показано записей: 2")
        u.launch(e.ACTS["m03"]);shot.stage_entry();e.approve();e.receipt("m03");e.journal("Показано записей: 3")
        print("PASS functional V2 restored its own archive, fenced old attempt and accepted fresh M02/M03 in new epoch",flush=True)
    finally:
        adb("shell","rm","-f",path,check=False)


def first_restore_path(adb,out,*,unbound_control=True):
    files=load("backup-file-probe")
    name="Glucopapa-journal.gp4w"
    dest="/sdcard/Download/"+name
    secret="FixtureOnlyFreshArchive2026"
    if adb("shell","ls",dest,check=False)==dest:
        raise RuntimeError("Refusing an existing archive")
    made=False

    def swipe_core(down=True):
        width,height=map(int,re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1])
        y1,y2=(height*8//10,height*4//10) if down else (height*4//10,height*8//10)
        adb("shell","input","swipe",str(width//2),str(y1),str(width//2),str(y2),"350")

    def select_copy():
        e.tap("core","Выбрать копию V2")
        item=files.doc_find({name},seconds=7,optional=True)
        if item is None:
            files.downloads();item=files.doc_find({name})
        files.tap(item)
        e.expect("core","Предпросмотр копии V2")
        files.secret("Фраза копии",secret);e.tap("core","Проверить файл")

    try:
        u.launch(e.ACTS["m02"]);meal.stage_meal();e.approve();e.receipt("m02")
        e.journal("Показано записей: 1")
        u.launch(e.ACTS["core"])
        swipe_core()
        e.tap("core","Зашифрованная копия журнала")
        e.tap("core","Сохранить зашифрованную копию")
        files.secret("Фраза копии",secret)
        files.secret("Повторите фразу копии",secret)
        e.tap("core","Подготовить копию")
        files.downloads()
        save=files.doc_find({"Save","Сохранить"})
        made=True;files.tap(save)
        e.expect("core","Зашифрованная копия сохранена и проверена.")
        saved=adb("shell","sha256sum",dest).split()[0]
        # Leave a genuinely issued but unconfirmed attempt in M02 before recreating CORE.
        u.launch(e.ACTS["m02"]);e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        e.expect("m02","Локальная попытка закрыта.")
        meal.stage_meal()
        # Only the app installed in main() on this disposable emulator is cleared.
        if "Success" not in adb("shell","pm","clear",u.CORE).splitlines():
            raise AssertionError("Could not initialise new disposable CORE")
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        swipe_core()
        e.tap("core","Проверка восстановления V2")
        e.expect("core","Восстановление только в новый пустой профиль.")
        if "disabled-user" not in adb("shell","pm","disable-user","--user","0",e.PKGS["m03"]):
            raise AssertionError("Unable to disable the disposable injection module")
        e.tap("core","Выбрать копию V2")
        e.expect("core","Для восстановления нужны оба совместимых модуля: еда и инъекции. Откройте экран заново после проверки комплекта.")
        if "enabled" not in adb("shell","pm","enable",e.PKGS["m03"]):
            raise AssertionError("Unable to re-enable the disposable injection module")
        adb("shell","input","keyevent","KEYCODE_BACK")
        swipe_core()
        e.tap("core","Проверка восстановления V2")
        e.expect("core","Восстановление только в новый пустой профиль.")
        select_copy()
        e.expect("core","Восстановление в пустой профиль")
        files.secret("Фраза копии",secret);e.tap("core","Восстановить V2")
        e.expect("core","Журнал V2 восстановлен. Поправок: 0. Оригинал зашифрован.")
        select_copy()
        e.expect("core","Копия V2 не подтверждена.")
        if saved!=adb("shell","sha256sum",dest).split()[0]:
            raise AssertionError("Restore changed the encrypted source")
        adb("shell","input","keyevent","KEYCODE_BACK")
        swipe_core(down=False)
        e.tap("core","Разрешить журнал")
        e.journal("Показано записей: 1")
        print("PASS owner-facing first restore UI: local encrypted archive, native confirmation, fresh profile only, repeated import denied, exactly one recovered journal row",flush=True)
        print("PASS first restore refuses a disabled companion before opening the document picker and accepts the matching enabled pair on re-entry",flush=True)
        u.launch(e.ACTS["core"])
        e.tap("core","Разрешить предложения еды")
        e.tap("core","Разрешить предложения инъекций")
        e.tap("core","Проверить предложение")
        e.expect("core","Нет предложения для подтверждения.")
        u.launch(e.ACTS["m02"])
        e.tap("m02","Проверить квитанцию");e.expect("m02",meal.STALE)
        if u.node(e.PKGS["m02"],"Попытка недействительна").get("enabled")!="false":
            raise AssertionError("A protected pre-restore draft can be replayed")
        adb("shell","am","force-stop",e.PKGS["m02"])
        u.launch(e.ACTS["m02"]);e.expect("m02",meal.STALE)
        e.tap("m02","Закрыть попытку");e.tap("m02","Закрыть")
        meal.stage_meal();e.approve();e.receipt("m02");e.journal("Показано записей: 2")
        u.launch(e.ACTS["m03"]);shot.stage_entry();e.approve();e.receipt("m03")
        e.journal("Показано записей: 3")
        print("PASS first-profile restore fenced the old protected draft across restart and gave new M02/M03 receipts in the recovered journal",flush=True)
        if not unbound_control:return
        # Same validation signer and matching package, but deliberately no epoch-bound IPC.
        if "Success" not in adb("install","-r",str(out/"functional-unbound-control/m02.apk")).splitlines():
            raise AssertionError("Unbound compatibility control did not install")
        if "Success" not in adb("shell","pm","clear",e.PKGS["m02"]).splitlines():
            raise AssertionError("Could not clear the disposable companion's saved attempt")
        e.write_form("m02","RestoreCompatibilityFixture","5","Граммы",
                     expected="Нет разрешения в CORE или подпись не совпадает.")
        u.launch(e.ACTS["core"]);e.tap("core","Проверить предложение")
        e.expect("core","Нет предложения для подтверждения.")
        e.journal("Показано записей: 3")
        print("PASS same-signer ordinary unbound M02 cannot add a fact to the restored epoch; recovered journal stays readable",flush=True)
    finally:
        if made:adb("shell","rm","-f",dest,check=False)

def verify_installed(adb,expected_apks):
    for pkg,digest in expected_apks.items():
        path=re.fullmatch(r"package:(/data/app/[-A-Za-z0-9_./~=+]+/base\.apk)",adb("shell","pm","path",pkg))
        if not path:
            raise AssertionError("Expected a single installed base APK: "+pkg)
        result=adb("shell","sha256sum",path.group(1)).split()
        if not result or result[0]!=digest:
            raise AssertionError("Installed APK differs from the verified build: "+pkg)

def verify_protected_update(adb,initial,role,upgrade_path,updated):
    if role not in ("core","m02","m03"):
        raise AssertionError("Unexpected update role")
    pkg=e.PKGS[role]
    if initial.keys()!=updated.keys() or {item for item in initial if initial[item]!=updated[item]}!={pkg}:
        raise AssertionError("The upgrade test must replace only its chosen component")
    if role=="core":
        e.journal("Показано записей: 3")
        for companion in ("m02","m03"):
            adb("shell","am","force-stop",e.PKGS[companion])
            e.receipt(companion)
        if "Success" not in adb("install","-r","-t",str(upgrade_path)).splitlines():
            raise AssertionError("Protected CORE did not update in place")
        verify_installed(adb,updated)
        u.launch(e.ACTS["core"]);e.expect("core","Техническая схема журнала: 2")
        e.journal("Показано записей: 3")
        for companion,stage,rows in (("m02",meal.stage_meal,4),("m03",shot.stage_entry,5)):
            adb("shell","am","force-stop",e.PKGS[companion])
            e.receipt(companion)
            if u.node(e.PKGS[companion],"Запись подтверждена").get("enabled")!="false":
                raise AssertionError("A confirmed attempt became replayable after CORE update")
            e.tap(companion,"Закрыть попытку");e.tap(companion,"Закрыть")
            e.expect(companion,"Локальная попытка закрыта.")
            stage();e.approve();e.receipt(companion)
            e.journal("Показано записей: "+str(rows))
        verify_installed(adb,updated)
        print("PASS protected CORE updated in place; three recovered entries and both old receipts survived; both unchanged companions recorded one new fact each",flush=True)
        return
    stage=meal.stage_meal if role=="m02" else shot.stage_entry
    e.journal("Показано записей: 3")
    adb("shell","am","force-stop",pkg)
    e.receipt(role)
    if "Success" not in adb("install","-r",str(upgrade_path)).splitlines():
        raise AssertionError("Protected recording module did not update in place")
    verify_installed(adb,updated)
    adb("shell","am","force-stop",pkg)
    e.receipt(role)
    if u.node(pkg,"Запись подтверждена").get("enabled")!="false":
        raise AssertionError("A receipt-backed entry became replayable after updating")
    e.journal("Показано записей: 3")
    u.launch(e.ACTS[role]);e.tap(role,"Закрыть попытку");e.tap(role,"Закрыть")
    e.expect(role,"Локальная попытка закрыта.")
    stage();e.approve();e.receipt(role)
    e.journal("Показано записей: 4")
    verify_installed(adb,updated)
    print(f"PASS protected {role.upper()} in-place update recovered the same receipt, blocked resend, accepted one fresh fact and left the other three APKs unchanged",flush=True)

def main(out,restore=False,first=False,expected_apks=None,upgrade=None):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    packages=((u.CORE,"functional-bound/core.apk"),(u.M01,"m01.apk"),
              (e.PKGS["m02"],"functional-bound/m02.apk"),(e.PKGS["m03"],"functional-bound/m03.apk"),
              (shot.exact.DRIVER,"fixture-input-driver.apk"))
    if any(adb("shell","pm","list","packages",pkg) for pkg,_ in packages):
        raise RuntimeError("Refusing a preinstalled application")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for pkg,apk in packages:
            if "Success" not in adb("install","-t",str(out/apk)).splitlines():
                raise AssertionError("Disposable paired APK did not install")
            installed.append(pkg)
        if expected_apks is not None:
            if set(expected_apks)!={pkg for pkg,_ in packages if pkg!=shot.exact.DRIVER}:
                raise AssertionError("Runtime requires the four verified package identities")
            verify_installed(adb,expected_apks)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.expect("core","Техническая схема журнала: 2")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения еды")
        e.tap("core","Разрешить предложения инъекций")
        e.journal("Нет записей за этот день.")
        if restore:
            v2_epoch_path(adb)
            return
        if first:
            first_restore_path(adb,out,unbound_control=expected_apks is None)
            if expected_apks is not None:
                verify_installed(adb,expected_apks)
                print("PASS installed bytes of all four owner-verified protected APKs matched before and after recovery",flush=True)
            if upgrade is not None:
                if expected_apks is None:raise AssertionError("An update requires a verified starting set")
                verify_protected_update(adb,expected_apks,*upgrade)
            return
        for role,stage,n in (("m02",meal.stage_meal,1),("m03",shot.stage_entry,2)):
            u.launch(e.ACTS[role])
            e.expect(role,"Подтверждение проходит в CORE.")
            stage()
            e.approve()
            e.receipt(role)
            e.journal("Показано записей: "+str(n))
        print("PASS functional V2 CORE issued distinct bound attempts; owner confirmed M02 and M03; two receipts and facts",flush=True)
        if "Success" not in adb("install","-r",str(out/"functional-unbound-control/m02.apk")).splitlines():
            raise AssertionError("Disposable module without bound transport did not install")
        u.launch(e.ACTS["m02"])
        e.expect("m02","Защищённая попытка требует совместимого модуля. Проверьте журнал.")
        for control in ("Нужен совместимый модуль","Проверить квитанцию"):
            if u.node(e.PKGS["m02"],control).get("enabled")!="false":
                raise AssertionError("Protected attempt fell back to an older transport")
        e.journal("Показано записей: 2")
        print("PASS compatible-signature module without bound transport leaves the saved proof read-only",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    if sys.argv[2:] not in ([],["--restore-v2"],["--first-restore"]):
        raise SystemExit("Unknown test mode")
    main(pathlib.Path(sys.argv[1]),restore="--restore-v2" in sys.argv[2:],first="--first-restore" in sys.argv[2:])
