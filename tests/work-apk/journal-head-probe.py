"""Snapshot comparison via a separate M01-signed diagnostic APK; clean API 36 only."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u=e.ui
fixture="org.glukopapa.v4.lite.fixture.journalhead"
adb=u.adb

def request(op,code,tag=None,profile="local-owner"):
    args=["-e","fixture","GP4_JOURNAL_HEAD","-e","op",op,"-e","profile",profile]
    if tag is not None:args+=["-e","tag",tag]
    out=adb("shell","am","instrument","-w",*args,fixture+"/.JournalHeadProbe")
    if "INSTRUMENTATION_CODE: -1" not in out or "INSTRUMENTATION_RESULT: code="+code not in out.splitlines():
        raise AssertionError(f"Expected {code!r}; observed {out!r}")
    tags=re.findall(r"(?m)^INSTRUMENTATION_RESULT: tag=([0-9a-f]{64})$",out)
    if (op=="read" and code=="OK") != (len(tags)==1):
        raise AssertionError("Opaque stamp missing or unexpected")
    return tags[0] if tags else None

def main(folder):
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell","pm","list","packages",p) for p in (*e.PKGS.values(),fixture)):
        raise RuntimeError("Refusing an existing profile or fixture")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        for pkg,name in ((u.CORE,"functional/core.apk"),(u.M01,"m01.apk"),
                         (e.PKGS["m02"],"m02.apk"),(fixture,"fixture-journal-head.apk")):
            flags=["-t"] if pkg==fixture else []
            if "Success" not in adb("install",*flags,str(folder/name)).splitlines():
                raise AssertionError("Installation failed")
            installed.append(pkg)
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.expect("core","Доступ к журналу отключён.")
        request("check","DENIED","0"*64)
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения еды")
        first=request("read","OK")
        request("check","UNCHANGED",first)
        request("check","DENIED",first,profile="other-profile")
        request("check","BAD_QUERY","not-a-tag")
        e.write_form("m02","FixtureSnapshotOnly","7","Граммы")
        request("check","UNCHANGED",first)
        e.approve()
        request("check","CHANGED",first)
        second=request("read","OK")
        request("check","UNCHANGED",second)
        if first==second:raise AssertionError("Write did not rotate snapshot stamp")
        u.launch(e.ACTS["core"])
        e.tap("core","Журнал: поправки")
        e.expect("core","Исходная порция: 7 г")
        e.tap("core","Аннулировать запись еды");e.tap("core","Аннулировать")
        e.expect("core","Запись еды аннулирована.")
        request("check","CHANGED",second)
        third=request("read","OK")
        request("check","UNCHANGED",third)
        adb("shell","input","keyevent","4")
        e.tap("core","Отключить журнал")
        request("check","DENIED",third)
        e.tap("core","Разрешить журнал")
        request("check","CHANGED",third)
        request("check","UNCHANGED",request("read","OK"))
        e.journal("Нет записей за этот день.")
        print("PASS authorized snapshot compare separates pending, commit, correction and revoked or renewed journal access",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
