"""Exercise the standalone COB fixture on a disposable Android 16 emulator."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
PKG="org.glukopapa.v4.lite.research.m04"
ACT=PKG+"/.FixtureCobActivity"

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    for pkg in (PKG,u.CORE,u.M01,"com.eveningoutpost.dexdrip"):
        if adb("shell","pm","list","packages",pkg):
            raise RuntimeError("Refusing an existing data or fixture environment")
    adb("shell","input","keyevent","82")
    if "Success" not in adb("install","-t",str(folder/"m04-fixture.apk")).splitlines():
        raise AssertionError("Disposable COB fixture did not install")
    try:
        u.launch(ACT)
        u.node(PKG,"М04 · стенд COB")
        u.node(PKG,"Только вымышленные данные. Остаток углеводов для лечения не рассчитывается.")
        u.node(PKG,"Выберите сценарий.")
        for button,outcome in (
            ("Согласованный снимок","Синтетический снимок согласован."),
            ("Поправка записи","Прежний результат отклонён."),
            ("Неполная история","История неполная. Результат недоступен."),
            ("Истёк срок","Снимок устарел. Результат недоступен."),
        ):
            u.click(PKG,button)
            u.node(PKG,outcome)
        print("PASS standalone Android 16 M04 fixture: snapshot, correction, missing coverage and expiry without a therapeutic value",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("uninstall",PKG,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
