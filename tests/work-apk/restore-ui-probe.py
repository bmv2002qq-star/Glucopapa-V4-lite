"""Target only the native gates for SAF restore on a disposable Android 16."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("fixtures",pathlib.Path(__file__).with_name("backup-file-probe.py"))
f=importlib.util.module_from_spec(spec);spec.loader.exec_module(f)
u=f.u
PASSWORD=f.PASSWORD
OK="Копия восстановлена. Записей: 0. Оригинал сохранён зашифрованным."
CANCELLED="Восстановление отменено. Журнал не изменён."
REFUSED="Замена не подтверждена. Проверьте фразу и начните с нового предпросмотра."


def review():
    u.click(u.CORE,"Подготовить восстановление")
    item=f.doc_find({f.NAME},seconds=7,optional=True)
    if item is None:
        f.downloads();item=f.doc_find({f.NAME})
    f.tap(item)
    f.secret("Фраза копии",PASSWORD)
    u.click(u.CORE,"Проверить")
    u.node(u.CORE,"Подтвердить замену журнала")
    u.node(u.CORE,"Заменить журнал")


def main(path):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if adb("shell","pm","list","packages",u.CORE) or adb("shell","ls",f.PATH,check=False)==f.PATH:
        raise RuntimeError("Refusing to touch existing app or file")
    installed=False
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        adb("install",str(path/"core.apk"));installed=True
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль");u.click(u.CORE,"Копия журнала")
        # Produce the exact archive for this owned test profile, not a bundled fixture.
        u.click(u.CORE,"Сохранить копию журнала")
        f.secret("Фраза копии",PASSWORD);f.secret("Повтор фразы",PASSWORD)
        u.click(u.CORE,"Подготовить копию")
        f.downloads();f.tap(f.doc_find({"Save","Сохранить"}))
        u.node(u.CORE,"Копия сохранена и проверена повторным чтением.")
        review()
        u.click(u.CORE,"Отмена");u.node(u.CORE,CANCELLED)
        print("PASS actual SAF preview reaches separate replacement confirmation; cancellation returns without apply",flush=True)
        review()
        f.secret("Фраза для восстановления","OtherFixturePassword2026")
        u.click(u.CORE,"Заменить журнал");u.node(u.CORE,REFUSED)
        print("PASS wrong second passphrase after a correct preview cannot apply",flush=True)
        review()
        f.secret("Фраза для восстановления",PASSWORD)
        u.click(u.CORE,"Заменить журнал");u.node(u.CORE,OK)
        print("PASS actual positive button with matching second passphrase applies the owned archive",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,f.PATH,check=False)
        if installed:adb("uninstall",u.CORE,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
