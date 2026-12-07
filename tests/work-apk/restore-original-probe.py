"""Check actual encrypted original export after restarting CORE on disposable Android 16."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("restore",pathlib.Path(__file__).with_name("restore-ui-probe.py"))
r=importlib.util.module_from_spec(spec);spec.loader.exec_module(r)
f,u=r.f,r.u
NAME="Glucopapa-before-restore.gp4w"
OUTPUT="/sdcard/Download/"+NAME
ACTION="Сохранить версию до восстановления"


def main(path):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if adb("shell","pm","list","packages",u.CORE) or any(
        adb("shell","ls",p,check=False)==p for p in (f.PATH,OUTPUT)):
        raise RuntimeError("Refusing to touch existing app or files")
    installed=False
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        adb("install",str(path/"core.apk"));installed=True
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль");u.click(u.CORE,"Копия журнала")
        # Seed one original using the already-verified restore entry point.
        u.click(u.CORE,"Сохранить копию журнала")
        f.secret("Фраза копии",r.PASSWORD);f.secret("Повтор фразы",r.PASSWORD)
        u.click(u.CORE,"Подготовить копию")
        f.downloads();f.tap(f.doc_find({"Save","Сохранить"}))
        u.node(u.CORE,"Копия сохранена и проверена повторным чтением.")
        r.review()
        f.secret("Фраза для восстановления",r.PASSWORD)
        u.click(u.CORE,"Заменить журнал");u.node(u.CORE,r.OK)
        adb("shell","am","force-stop",u.CORE);u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Копия журнала")
        u.click(u.CORE,ACTION);f.secret("Фраза копии","WrongOriginalPhrase2026");u.click(u.CORE,"Проверить")
        u.node(u.CORE,"Оригинал не подтверждён. Проверьте фразу или наличие сохранённой версии.")
        assert adb("shell","ls",OUTPUT,check=False)!=OUTPUT
        print("PASS after restart wrong original passphrase refuses export",flush=True)
        u.click(u.CORE,ACTION);f.secret("Фраза копии",r.PASSWORD);u.click(u.CORE,"Проверить")
        f.downloads();f.tap(f.doc_find({"Save","Сохранить"}))
        u.node(u.CORE,"Оригинал сохранён и проверен повторным чтением.")
        first=adb("shell","sha256sum",f.PATH).split()[0]
        original=adb("shell","sha256sum",OUTPUT).split()[0]
        assert len(first)==64 and len(original)==64 and first!=original
        u.click(u.CORE,"Проверить файл копии")
        item=f.doc_find({NAME},seconds=7,optional=True)
        if item is None:
            f.downloads();item=f.doc_find({NAME})
        f.tap(item)
        f.secret("Фраза копии",r.PASSWORD);u.click(u.CORE,"Проверить")
        u.node(u.CORE,"Копия проверена. Еда: 0. Инъекции: 0. Текущий журнал не изменён.")
        print("PASS authenticated original exported through SAF and independently opens as a backup",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,f.PATH,OUTPUT,check=False)
        if installed:adb("uninstall",u.CORE,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
