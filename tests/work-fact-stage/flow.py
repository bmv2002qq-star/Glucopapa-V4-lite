"""One use case across four APKs; isolated empty emulator and fabricated records only."""
import importlib.util
import pathlib
import sys

here = pathlib.Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("ui_probe", here.parent/"work-apk"/"boot-probe.py")
ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)
CORE = "org.glukopapa.v4.lite.core.factstageprobe"
PKG = {"core":CORE, "m01":ui.M01, "m02":"org.glukopapa.v4.lite.m02", "m03":"org.glukopapa.v4.lite.m03"}
NATIVE = CORE+"/org.glukopapa.v4.lite.working.FlowOwnerActivity"


def instrument(package, cls, key, val):
    result = ui.adb("shell", "am", "instrument", "-w", "-e", key, str(val),
                    PKG[package]+"/org.glukopapa.v4.lite.working."+cls)
    if "INSTRUMENTATION_RESULT: result=PASS" not in result:
        raise AssertionError(package+" probe: "+result)


def journal(expected):
    instrument("m01","FlowJournalInstrument","expected",expected)


def offer(role):
    instrument(role,"TypedOfferInstrument" if TYPED else "StageClientInstrument","flow","yes")


def review(action):
    ui.launch(NATIVE)
    ui.click(CORE,"Проверить предложение")
    ui.node(CORE,"Подтвердить запись")
    ui.click(CORE,action)
    if action!="Отмена":
        ui.node(CORE,"Факт сохранён.")


def main(folder):
    adb=ui.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    for pkg in PKG.values():
        if adb("shell","pm","list","packages",pkg):
            raise RuntimeError("Refusing to replace "+pkg)
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for role,pkg in PKG.items():
            adb("install",str(folder/(role+".apk")))
            installed.append(pkg)
        offer("m02")
        journal(0)
        review("Отмена")
        journal(0)
        print("PASS confirmed empty across M02 offer and owner cancellation",flush=True)
        offer("m02")
        review("Сохранить факт")
        journal(1)
        print("PASS owner confirmed exactly one meal visible to separate M01",flush=True)
        offer("m03")
        journal(1)
        review("Сохранить факт")
        journal(2)
        adb("shell","am","force-stop",CORE)
        ui.launch(NATIVE)
        journal(2)
        print("PASS recorded injection adds one distinct journal fact; both survive restart",flush=True)
    finally:
        adb("shell","rm","-f",ui.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    TYPED=len(sys.argv)>2 and sys.argv[2]=="typed"
    main(pathlib.Path(sys.argv[1]))
