"""Ordinary signed personal first-empty recovery. Disposable Android 16 only; no QA APK modes."""
import argparse
import hashlib
import importlib.util
import pathlib
import re


def load(name):
    spec=importlib.util.spec_from_file_location(name,pathlib.Path(__file__).with_name(name+".py"))
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
    return module


link=load("explicit-meal-link-probe")
files=load("backup-file-probe")
export=load("functional-export-probe")
e,u=link.e,link.u
TITLE="Восстановить из копии"
READY="Восстановление только в новый пустой профиль."
INCOMPATIBLE="Для восстановления нужны совместимые модули еды и инъекций. Откройте экран заново после проверки комплекта."
NAME="Glucopapa-journal.gp4w"
DEST="/sdcard/Download/"+NAME
PHRASE="DisposablePersonalRestore2026"
PREVIEW="Текущих записей: 0. В копии записей: 2, поправок: 0. Копия добавится только в новый пустой профиль."


def scroll_home(adb):
    width,height=map(int,re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1])
    adb("shell","input","swipe",str(width//2),str(height*8//10),str(width//2),str(height*4//10),"350")


def select_checked_archive():
    e.tap("core","Выбрать копию V2")
    item=files.doc_find({NAME},seconds=7,optional=True)
    if item is None:
        files.downloads();item=files.doc_find({NAME})
    files.tap(item)
    e.expect("core","Предпросмотр копии V2")
    files.secret("Фраза копии",PHRASE);e.tap("core","Проверить файл")
    e.expect("core","Восстановление в пустой профиль")
    e.expect("core",PREVIEW)


def close_attempt(role):
    u.launch(e.ACTS[role])
    e.tap(role,"Закрыть попытку");e.tap(role,"Закрыть")
    e.expect(role,"Локальная попытка закрыта.")
    # The next write_form validates the normal fresh screen; preserve companion data.
    u.adb("shell","am","force-stop",e.PKGS[role])


def owner_pair(first, second, pins, build_tools):
    tool=pathlib.Path(__file__).resolve().parents[2]/"tools"/"check-work-update.py"
    spec=importlib.util.spec_from_file_location("owner_update",tool)
    compare=importlib.util.module_from_spec(spec);spec.loader.exec_module(compare)
    before=compare.read_set(first,pins,build_tools,personal_recovery=True)
    after=compare.read_set(second,pins,build_tools,personal_recovery=True)
    comparison=compare.compare_personal(before,after)
    roles={"core","m01","m02","m03"}
    if {item["role"] for item in comparison["changes"]}!=roles:
        raise ValueError("Expected a newer owner-signed APK for every role")
    return before,after


def install_owner_update(adb, folder, before, after, roles, packages):
    old={x["role"]:x for x in before["apk"]}
    new={x["role"]:x for x in after["apk"]}

    def require_version(role, expected):
        rows=adb("shell","dumpsys","package",packages[role])
        actual=set(re.findall(r"^[ \t]*versionCode=([0-9]+)\b",rows,re.M))
        if actual!={str(expected)}:
            raise AssertionError("Unexpected installed version for "+role)

    for role in roles:
        require_version(role,old[role]["versionCode"])
        with (folder/(role+".apk")).open("rb") as apk:
            if hashlib.file_digest(apk,"sha256").hexdigest()!=new[role]["sha256"]:
                raise AssertionError("Candidate APK changed after verification: "+role)
    for role in roles:
        adb("shell","am","force-stop",packages[role])
    for role in roles:
        if "Success" not in adb("install","-r",str(folder/(role+".apk"))).splitlines():
            raise AssertionError("Could not update owner-signed role: "+role)
    for role in roles:
        require_version(role,new[role]["versionCode"])


def main(folder,update_core=False,owner_update=None):
    adb=u.adb
    roles=("core","m01","m02","m03")
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",e.PKGS[r]) for r in roles):
        raise RuntimeError("Refusing existing packages")
    if adb("shell","ls","-d",DEST,check=False)==DEST:
        raise RuntimeError("Refusing existing archive")
    pair=owner_pair(folder,*owner_update) if owner_update is not None else None
    installed=[];own_archive=False
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for role in roles:
            if pair:
                expected=next(x["sha256"] for x in pair[0]["apk"] if x["role"]==role)
                with (folder/(role+".apk")).open("rb") as apk:
                    if hashlib.file_digest(apk,"sha256").hexdigest()!=expected:
                        raise AssertionError("Baseline APK changed after verification: "+role)
            if "Success" not in adb("install",str(folder/(role+".apk"))).splitlines():
                raise AssertionError("Could not install ordinary personal APK: "+role)
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        for label in ("Разрешить журнал","Разрешить предложения еды","Разрешить предложения инъекций"):e.tap("core",label)
        e.write_form("m02","DisposableOriginalMeal","8","Граммы");e.approve()
        e.tap("core","Подробности записей");e.tap("core",link.detail_button("Еда · "))
        code=link.exact_meal_code()
        e.tap("core","Закрыть")
        adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY)
        e.expect("core","Проверить предложение")
        link.fill_shot(code);e.expect("core","Факт сохранён.")
        e.receipt("m03");e.journal("Показано записей: 2")

        # Real product export via trusted native SAF, not test fixture injection.
        u.launch(u.CORE_ACTIVITY);scroll_home(adb)
        e.tap("core","Зашифрованная копия журнала")
        e.tap("core","Сохранить зашифрованную копию")
        for label in ("Фраза копии","Повторите фразу копии"):export.field("core",label,PHRASE)
        e.tap("core","Подготовить копию")
        files.downloads()
        save=files.doc_find({"Save","Сохранить"})
        if adb("shell","ls","-d",DEST,check=False)==DEST:
            raise RuntimeError("Refusing unexpected destination")
        own_archive=True;files.tap(save)
        e.expect("core","Зашифрованная копия сохранена и проверена.")
        original_hash=adb("shell","sha256sum",DEST).split()[0]

        # Leave a genuinely issued previous-epoch attempt in the surviving companion.
        close_attempt("m03")
        e.write_form("m03","DisposableOldUnconfirmed","3","Быстрый")
        if "Success" not in adb("shell","pm","clear",u.CORE).splitlines():
            raise AssertionError("Could not initialise fresh disposable CORE")
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        shot=e.PKGS["m03"]
        try:
            if "disabled-user" not in adb("shell","pm","disable-user","--user","0",shot):
                raise AssertionError("Could not disable the disposable counterpart")
            scroll_home(adb);e.tap("core",TITLE);e.expect("core",INCOMPATIBLE)
            e.tap("core","Выбрать копию V2");e.expect("core",INCOMPATIBLE)
            adb("shell","input","keyevent","KEYCODE_BACK")
        finally:
            if "enabled" not in adb("shell","pm","enable","--user","0",shot):
                raise AssertionError("Could not restore the disposable counterpart")
        # Re-enter cleanly; the product screen now requires both live signed compatibility responses.
        adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY);scroll_home(adb)
        e.tap("core",TITLE);e.expect("core",READY)
        select_checked_archive()
        e.tap("core","Отмена") # A reviewed archive does not write.
        e.expect("core","Восстановление отменено. Журнал не изменён.")
        select_checked_archive()
        files.secret("Фраза копии",PHRASE);e.tap("core","Восстановить V2")
        e.expect("core","Журнал V2 восстановлен. Поправок: 0. Оригинал зашифрован.")
        adb("shell","input","keyevent","KEYCODE_BACK")
        e.expect("core","Разрешить журнал")
        # CORE keeps its previous scroll offset when returning from the restore screen.
        # A clipped accessibility node can otherwise put the tap behind the status bar.
        width,height=map(int,re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1])
        adb("shell","input","swipe",str(width//2),str(height//4),str(width//2),str(height*9//10),"400")
        status=u.node(u.CORE,"Доступ к журналу отключён.")
        grant=u.node(u.CORE,"Разрешить журнал",True)
        top=int(re.findall(r"\d+",grant.get("bounds"))[1])
        status_bottom=int(re.findall(r"\d+",status.get("bounds"))[3])
        if not 0<status_bottom<=top:
            raise AssertionError("CORE grant button is clipped; refusing a status-bar tap")
        print("CHECK personal restore: grant button visible below CORE status",flush=True)
        for allow,deny in (("Разрешить журнал","Отключить журнал"),
                           ("Разрешить предложения еды","Отключить предложения еды"),
                           ("Разрешить предложения инъекций","Отключить предложения инъекций")):
            e.tap("core",allow);e.expect("core",deny)
        e.expect("core","Доступ к журналу разрешён.")
        print("CHECK personal restore: all three owner grants visibly enabled; opening journal from CORE",flush=True)
        adb("shell","am","force-stop",e.PKGS["m01"])
        e.tap("core","Открыть журнал")
        e.expect("m01","Показано записей: 2")
        print("CHECK personal restore: native CORE launch and exact restored journal count",flush=True)
        # M01 was started inside the CORE task. Back returns to its actual parent;
        # am start from shell can only foreground that same task with M01 on top.
        adb("shell","input","keyevent","KEYCODE_BACK")
        e.tap("core","Подробности записей")
        e.tap("core",link.detail_button("Инъекция · быстрый · "))
        e.expect("core","Код связанной еды: "+code);e.tap("core","Закрыть")
        adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY)
        u.launch(e.ACTS["m03"]);e.tap("m03","Проверить квитанцию")
        e.expect("m03","Попытка больше не действует. Сверьте журнал. Не повторяйте действие.")
        e.journal("Показано записей: 2")

        close_attempt("m02")
        e.write_form("m02","DisposableFreshMeal","6","Граммы");e.approve();e.receipt("m02")
        close_attempt("m03")
        e.write_form("m03","DisposableFreshRecord","2","Базальный" if update_core else "Быстрый");e.approve();e.receipt("m03")
        e.journal("Показано записей: 4")
        if pair:
            install_owner_update(adb,owner_update[0],*pair,roles,e.PKGS)
        if update_core:
            # CI only: genuine Android update of the already restored disposable CORE.
            # Companion identities and data are untouched.
            def version():
                info=adb("shell","dumpsys","package",u.CORE)
                return set(re.findall(r"^[ \t]*versionCode=([0-9]+)\b",info,re.M))
            if version()!={"2"}:
                raise AssertionError("Expected installed disposable CORE version 2 before update")
            if "Success" not in adb("install","-r",str(folder/"core-next.apk")).splitlines() or version()!={"3"}:
                raise AssertionError("Expected same-disposable-signer native CORE update 2→3")
        if update_core or pair:
            u.launch(u.CORE_ACTIVITY)
            e.expect("core","Отключить журнал")
            e.tap("core","Подробности записей")
            e.tap("core",link.detail_button("Инъекция · быстрый · "))
            e.expect("core","Код связанной еды: "+code)
            e.tap("core","Открыть связанную запись еды")
            e.expect("core","Код записи еды: "+code)
            e.tap("core","Закрыть")
            adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY)
            e.receipt("m02");e.receipt("m03")
            e.journal("Показано записей: 4")
        if adb("shell","sha256sum",DEST).split()[0]!=original_hash:
            raise AssertionError("Restore modified original archive")
        print("PASS ordinary personal first-empty restore: both live peers, preview cancellation, explicit confirmation, exact link/source, stale draft denied, new bound receipts",flush=True)
        if update_core:
            print("PASS disposable native CORE 2→3 after first-empty restore: four facts, exact restored link, both previously issued receipts and source archive retained",flush=True)
        if pair:
            print("PASS owner-signed native four-APK update: four facts, exact restored link, both receipts and unchanged source archive",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        if own_archive:adb("shell","rm","-f",DEST,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("folder",type=pathlib.Path)
    parser.add_argument("--update-core-fixture",action="store_true")
    parser.add_argument("--owner-update",type=pathlib.Path,metavar="SECOND_APK_DIRECTORY")
    parser.add_argument("--owner-pins",type=pathlib.Path)
    parser.add_argument("--build-tools",type=pathlib.Path)
    args=parser.parse_args()
    options=(args.owner_update,args.owner_pins,args.build_tools)
    if any(options) and (not all(options) or args.update_core_fixture):
        parser.error("Use --owner-update, --owner-pins and --build-tools together, without --update-core-fixture")
    main(args.folder,args.update_core_fixture,options if all(options) else None)
