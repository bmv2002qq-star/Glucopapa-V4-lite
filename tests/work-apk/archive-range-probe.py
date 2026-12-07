#!/usr/bin/env python3
"""Only a verified archive may show recorded dates in the normal CORE screen."""
import datetime as dt
import importlib.util
import pathlib
import sys
from zoneinfo import ZoneInfo

spec=importlib.util.spec_from_file_location("files",pathlib.Path(__file__).with_name("backup-file-probe.py"))
files=importlib.util.module_from_spec(spec)
spec.loader.exec_module(files)
u=files.u
FIXTURE="org.glukopapa.v4.lite.fixture.transfer"


def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("A disposable Android 16 emulator is required")
    if any(adb("shell","pm","list","packages",p) for p in (u.CORE,FIXTURE)) or adb("shell","ls",files.PATH,check=False)==files.PATH:
        raise RuntimeError("Refusing to replace a package or archive")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,name in ((u.CORE,"core.apk"),(FIXTURE,"fixture-transfer.apk")):
            adb("install",str(folder/name));installed.append(role)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.node(u.CORE,"Доступ к журналу отключён.")
        result=adb("shell","am","instrument","-w","-e","fixture","GP4ARCHIVERANGE",
                   FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter")
        if "INSTRUMENTATION_RESULT: result=PASS" not in result:raise AssertionError(result)
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Копия журнала")
        u.click(u.CORE,"Сохранить копию журнала")
        files.secret("Фраза копии",files.PASSWORD)
        files.secret("Повтор фразы",files.PASSWORD)
        u.click(u.CORE,"Подготовить копию")
        files.downloads();files.tap(files.doc_find({"Save","Сохранить"}))
        u.node(u.CORE,"Копия сохранена и проверена повторным чтением.")
        digest=adb("shell","sha256sum",files.PATH).split()[0]
        files.select_for_preview()
        files.secret("Фраза копии",files.PASSWORD)
        u.click(u.CORE,"Проверить")
        u.node(u.CORE,"Копия проверена. Еда: 2. Инъекции: 0. Текущий журнал не изменён.")
        zone=ZoneInfo(adb("shell","getprop","persist.sys.timezone") or "UTC")
        show=lambda d:dt.datetime(2026,2,d,12,30,tzinfo=dt.timezone.utc).astimezone(zone).strftime("%d.%m.%Y %H:%M")
        label=f"Период записей в копии: {show(3)} – {show(5)}."
        u.node(u.CORE,label)
        files.select_for_preview()
        files.secret("Фраза копии","OtherFixturePassword2026")
        u.click(u.CORE,"Проверить")
        u.node(u.CORE,"Копия не подтверждена. Проверьте файл и фразу. Текущий журнал не изменён.")
        adb("shell","uiautomator","dump",u.DUMP)
        if "Период записей в копии:" in adb("shell","cat",u.DUMP):
            raise AssertionError("Prior verified range shown for an unverified archive")
        if digest!=adb("shell","sha256sum",files.PATH).split()[0]:
            raise AssertionError("Read-only preview changed the archive")
        print("PASS ordinary CORE shows the chronological range of a verified SAF archive; wrong phrase clears it and file bytes stay identical",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,files.PATH,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
