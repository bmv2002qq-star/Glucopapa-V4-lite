"""Distinct negative/positive phases on a pristine API36 emulator, never confirms a fact."""
import importlib.util
import pathlib
import sys

boot = pathlib.Path(__file__).resolve().parents[1] / "work-apk/boot-probe.py"
spec = importlib.util.spec_from_file_location("boot", boot)
u = importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
M02 = "org.glukopapa.v4.lite.m02"
TEST = "org.glukopapa.v4.lite.qa.planlink"


def phase(mode, when, expected):
    result = u.adb("shell", "am", "instrument", "-w", "-e", "mode", mode, "-e", "occurred", when,
                   TEST + "/" + TEST + ".PlanLinkInstrument")
    print(result, flush=True)
    if not {"INSTRUMENTATION_RESULT: result=PASS", "INSTRUMENTATION_CODE: -1",
            "INSTRUMENTATION_RESULT: detail=" + expected}.issubset(set(result.splitlines())):
        raise AssertionError("Ordinary M02 evidence missing: " + mode)


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    fixtures = ((u.CORE, "core.apk"), (u.M01, "m01.apk"), (M02, "m02.apk"), (TEST, "plan-link-test.apk"))
    if any(adb("shell", "pm", "list", "packages", name) for name, _ in fixtures):
        raise RuntimeError("Refusing existing packages")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        for name, file in fixtures:
            flags = ("-t",) if name == TEST else ()
            if "Success" not in adb("install", *flags, str(folder/file)):
                raise RuntimeError("Install not confirmed")
            installed.append(name)
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды"):
            u.click(u.CORE, label)
        when = adb("shell", "date", "-u", "+%Y-%m-%dT%H:%M:%SZ")
        phase("linked", when, "canonical plan-linked offer INVALID without receipt")
        u.click(u.CORE, "Проверить предложение")
        u.node(u.CORE, "Нет предложения для подтверждения.")
        u.click(u.CORE, "Открыть журнал")
        u.node(u.M01, "Нет записей за этот день.")
        adb("shell", "input", "keyevent", "4")
        u.node(u.CORE, "Проверить предложение", True)
        print("PASS linked rejection leaves no native pending offer, fact or receipt", flush=True)
        phase("unlinked", when, "same canonical meal without plan link STAGED without receipt")
        u.click(u.CORE, "Проверить предложение")
        u.node(u.CORE, "Подтвердить запись")
        print("PASS otherwise identical unlinked meal is staged for explicit owner review only", flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for name in reversed(installed):
            adb("uninstall", name, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
