"""Cancel an already entered synthetic journal proposal, not a real injection."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("entry",pathlib.Path(__file__).with_name("entry-probe.py"))
e=importlib.util.module_from_spec(spec);spec.loader.exec_module(e)
u=e.ui

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Clean Android 16 only")
    roles=("core","m01","m03")
    if any(adb("shell","pm","list","packages",e.PKGS[r]) for r in roles):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role in roles:
            adb("install",str(folder/(role+".apk")));installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        e.tap("core","Создать локальный профиль")
        e.tap("core","Разрешить журнал")
        e.tap("core","Разрешить предложения инъекций")
        e.write_form("m03","InventedCancelProof","1","Базальный")
        u.launch(e.ACTS["core"])
        e.tap("core","Проверить предложение")
        e.expect("core","Подтвердить запись")
        e.tap("core","Отмена")
        e.tap("core","Проверить предложение")
        e.expect("core","Нет предложения для подтверждения.")
        adb("shell","am","force-stop",e.PKGS["core"])
        adb("shell","am","force-stop",e.PKGS["m03"])
        u.launch(e.ACTS["m03"])
        e.expect("m03","Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        e.tap("m03","Проверить квитанцию")
        e.expect("m03","Квитанции пока нет. Это не подтверждает отсутствие записи.")
        e.journal("Нет записей за этот день.")
        print("PASS explicit owner cancellation clears the inbox; no receipt and no journal entry after restart",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
