"""Bound meal and injection attempts before and after confirmed Android file restore."""
import importlib.util
import pathlib
import sys


def load(name):
    spec=importlib.util.spec_from_file_location(name,pathlib.Path(__file__).with_name(name+".py"))
    m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m);return m


e=load("entry-probe");f=load("backup-file-probe");u=e.ui
NAME="Glucopapa-v2-trial.gp4w"
PATH="/sdcard/Download/"+NAME
PHRASE="FixtureV2Integrated2026"
READY="Подтверждение замены V2"


def choose():
    u.click(u.CORE,"Выбрать копию V2")
    item=f.doc_find({NAME},seconds=7,optional=True)
    if item is None:
        f.downloads();item=f.doc_find({NAME})
    f.tap(item)
    f.secret("Фраза копии",PHRASE)
    u.click(u.CORE,"Проверить файл")
    u.node(u.CORE,READY)
    u.node(u.CORE,"Текущих записей: 2. В копии записей: 1, поправок: 0. "
        "Текущий журнал заменится. Сначала будет сохранён зашифрованный оригинал.")


def main(out):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values()) or adb("shell","ls",PATH,check=False)==PATH:
        raise RuntimeError("Refusing existing apps or file")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,pkg in e.PKGS.items():
            folder=out if role=="m01" else out/"v2"
            adb("install",str(folder/(role+".apk")));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY);e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал");e.tap("core","Разрешить предложения еды");e.tap("core","Разрешить предложения инъекций")
        e.write_form("m02","FixtureIntegratedV2Meal","37","Граммы");e.approve()
        e.receipt("m02")
        adb("shell","am","force-stop",e.PKGS["m02"])
        e.receipt("m02")
        u.launch(u.CORE_ACTIVITY);u.node(u.CORE,"Испытательная схема журнала: 2")
        u.click(u.CORE,"Копия журнала V2")
        u.click(u.CORE,"Сохранить копию V2")
        f.secret("Фраза копии",PHRASE);u.click(u.CORE,"Подготовить файл")
        f.downloads();f.tap(f.doc_find({"Save","Сохранить"}))
        u.node(u.CORE,"Копия V2 сохранена и перечитана.")
        exact=adb("shell","sha256sum",PATH).split()[0]
        adb("shell","input","keyevent","4")
        e.write_form("m03","FixtureIntegratedV2Shot","1","Быстрый");e.approve()
        e.receipt("m03");e.journal("Показано записей: 2")
        adb("shell","am","force-stop",u.M01)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Копия журнала V2")
        choose();f.secret("Фраза копии",PHRASE);u.click(u.CORE,"Восстановить V2")
        u.node(u.CORE,"Журнал V2 восстановлен. Поправок: 0. Оригинал зашифрован.")
        assert adb("shell","sha256sum",PATH).split()[0]==exact
        adb("shell","am","force-stop",u.CORE);adb("shell","am","force-stop",u.M01)
        e.journal("Показано записей: 1")
        stale="Попытка больше не действует. Сверьте журнал. Не повторяйте действие."
        for role in ("m02","m03"):
            adb("shell","am","force-stop",e.PKGS[role])
            u.launch(e.ACTS[role]);e.tap(role,"Проверить квитанцию");e.expect(role,stale)
            if role == "m03":
                # A stale receipt is not NOT_CONFIRMED: injection resend must stay disabled.
                retry = u.node(e.PKGS[role], "Сначала проверьте квитанцию")
                if retry.get("enabled") != "false":
                    raise AssertionError("M03 resend became actionable after stale receipt")
                print("PASS stale M03 receipt leaves resend disabled", flush=True)
            else:
                e.tap(role,"Повторить тот же запрос");e.expect(role,stale)
        u.launch(u.CORE_ACTIVITY);e.tap("core","Проверить предложение")
        e.expect("core","Нет предложения для подтверждения.")
        for role in ("m02","m03"):
            u.launch(e.ACTS[role]);e.tap(role,"Закрыть попытку");e.tap(role,"Закрыть")
            e.expect(role,"Локальная попытка закрыта.")
            adb("shell","am","force-stop",e.PKGS[role])
        e.write_form("m02","FixtureMealAfterRestore","39","Граммы");e.approve();e.receipt("m02")
        e.write_form("m03","FixtureShotAfterRestore","2","Быстрый");e.approve();e.receipt("m03")
        e.journal("Показано записей: 3")
        print("PASS both pre-restore receipt lookups rejected after restart, M02 resend rejected, M03 resend disabled, no stale offer; fresh signed M02 and M03 records confirmed with own receipts and exactly three journal rows",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True);raise
    finally:
        adb("shell","rm","-f",u.DUMP,PATH,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
