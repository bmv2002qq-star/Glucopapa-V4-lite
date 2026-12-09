"""Exercise the standalone IOB fixture on a disposable Android 16 emulator."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
PKG="org.glukopapa.v4.lite.research.iobnumeric"
ACT=PKG+"/.NumericIobActivity"

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    for pkg in (PKG,u.CORE,u.M01,"com.eveningoutpost.dexdrip"):
        if adb("shell","pm","list","packages",pkg):
            raise RuntimeError("Refusing an existing data or fixture environment")
    adb("shell","input","keyevent","82")
    if "Success" not in adb("install","-t",str(folder/"m05-numeric-fixture.apk")).splitlines():
        raise AssertionError("Disposable IOB fixture did not install")
    try:
        u.launch(ACT)
        u.node(PKG,"М05 · численный тест IOB")
        u.node(PKG,"Вымышленный эталон. Не использовать для лечения.")
        u.node(PKG,"Выберите испытание.")
        for button,outcome in (
            ("Проверить эталон","IOB: 0,716882 условных единиц"),
            ("Только базальная запись","IOB: 0,000000 условных единиц"),
            ("Неполная история","Результат недоступен: история не подтверждена."),
        ):
            u.click(PKG,button)
            u.node(PKG,outcome)
        if "условных единиц" in adb("shell","cat",u.DUMP):
            raise AssertionError("Incomplete history left an old result on the screen")
        print("PASS standalone Android 16 M05 matches fractional independent IOB fixture, excludes basal, and incomplete history clears numeric output",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("uninstall",PKG,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
