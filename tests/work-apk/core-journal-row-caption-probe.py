"""One Android 16 check: exact selection of two same-minute CORE journal rows."""
import importlib.util
import pathlib
import re
import sys

spec = importlib.util.spec_from_file_location(
    "link", pathlib.Path(__file__).with_name("explicit-meal-link-probe.py"))
link = importlib.util.module_from_spec(spec)
spec.loader.exec_module(link)
e, u = link.e, link.u


FIXTURE="org.glukopapa.v4.lite.fixture.transfer"
RUNNER=FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter"


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Clean Android 16 emulator required")
    packages=((u.CORE,"core.apk"),(FIXTURE,"fixture-transfer.apk"))
    if any(adb("shell","pm","list","packages",pkg) for pkg,_ in packages):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for pkg,name in packages:
            if "Success" not in adb("install",str(out/name)):
                raise RuntimeError("Install not confirmed: "+pkg)
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Создать локальный профиль")
        e.expect("core","Доступ к журналу отключён.")
        fixture=adb("shell","am","instrument","-w","-e","fixture","GP4ROWCAPTION",RUNNER)
        if "INSTRUMENTATION_RESULT: result=PASS" not in fixture:
            raise AssertionError("Fixture insertion failed: "+fixture)
        def value(key, pattern):
            found=re.search(r"(?m)^INSTRUMENTATION_RESULT: "+key+"=("+pattern+r")\s*$",fixture)
            if not found:
                raise AssertionError("Missing synthetic fixture marker: "+key)
            return found.group(1)
        clock=value("clock",r"[0-9]{2}:[0-9]{2}:[0-9]{2}")
        alpha=value("alpha",r"[a-f0-9-]{36}")
        beta=value("beta",r"[a-f0-9-]{36}")
        if alpha==beta:
            raise AssertionError("Expected distinct fixture codes")
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        e.tap("core","Подробности записей")
        for name,code in (("CaptionAlpha",alpha),("CaptionBeta",beta),("CaptionAlpha",alpha)):
            e.tap("core","Еда · "+clock[:5]+". "+clock+" · "+name)
            e.expect("core","Продукт: "+name)
            e.expect("core","Код записи еды: "+code)
            e.tap("core","Закрыть")
        print("PASS same-minute owner CORE rows show distinct captions and select exact stable codes",flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
