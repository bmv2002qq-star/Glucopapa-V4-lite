"""Exercise the standalone IOB fixture on a disposable Android 16 emulator."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
PKG="org.glukopapa.v4.lite.research.m05"
ACT=PKG+"/.FixtureIobActivity"

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    for pkg in (PKG,u.CORE,u.M01,"com.eveningoutpost.dexdrip"):
        if adb("shell","pm","list","packages",pkg):
            raise RuntimeError("Refusing an existing data or fixture environment")
    adb("shell","input","keyevent","82")
    if "Success" not in adb("install","-t",str(folder/"m05-fixture.apk")).splitlines():
        raise AssertionError("Disposable IOB fixture did not install")
    try:
        u.launch(ACT)
        u.node(PKG,"М05 · стенд IOB")
        u.node(PKG,"Только вымышленные записи. Активный инсулин не рассчитывается.")
        u.node(PKG,"Выберите сценарий.")
        for button,outcome in (
            ("Полная история","История подтверждена только в стенде. IOB недоступен."),
            ("Только базальная запись","Базальная запись не входит в быстрый учёт. IOB недоступен."),
            ("Неполная история","История неполная. IOB недоступен."),
            ("Аннулирование записи","Прежний результат отклонён."),
            ("Истёк срок","Снимок устарел. IOB недоступен."),
        ):
            u.click(PKG,button)
            u.node(PKG,outcome)
        print("PASS standalone Android 16 M05 fixture: basal exclusion, missing history, voiding and expiry without numerical IOB",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("uninstall",PKG,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
