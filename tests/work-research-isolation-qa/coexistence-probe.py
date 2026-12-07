"""Disposable API 36 only: positive WORK control and three genuine TEST package denials."""
import importlib.util
import pathlib
import sys

BOOT = pathlib.Path(__file__).resolve().parents[1] / "work-apk/boot-probe.py"
spec = importlib.util.spec_from_file_location("boot", BOOT)
ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)
ROLES = {r: "org.glukopapa.v4.lite.g0." + r for r in ("m04", "m05", "m06")}
RUNNER = "org.glukopapa.v4.lite.qa.research.IsolationProbe"


def main(path):
    adb = ui.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16 emulator")
    apps = {"core": ui.CORE, "m01": ui.M01, **ROLES}
    for pkg in apps.values():
        listing = adb("shell", "pm", "list", "packages", pkg).splitlines()
        if "package:" + pkg in listing:
            raise RuntimeError("Refusing to change an existing app: " + pkg)
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        for role, pkg in apps.items():
            flags = ("-t",) if role in ROLES else ()
            if "Success" not in adb("install", *flags, str(path / (role + ".apk"))):
                raise RuntimeError("APK install not confirmed: " + role)
            installed.append(pkg)
        ui.launch(ui.CORE_ACTIVITY)
        ui.node(ui.CORE, "Локальный профиль не создан.")
        ui.click(ui.CORE, "Создать локальный профиль")
        ui.node(ui.CORE, "Доступ к журналу отключён.")
        ui.click(ui.CORE, "Разрешить журнал")
        ui.node(ui.CORE, "Доступ к журналу разрешён.")
        ui.click(ui.CORE, "Открыть журнал")
        ui.node(ui.M01, "Нет записей за этот день.")
        print("PASS authorized WORK M01 reads the empty WORK journal", flush=True)
        for role, pkg in ROLES.items():
            ui.launch(pkg + "/.MainActivity")
            result = adb("shell", "am", "instrument", "-w", pkg + "/" + RUNNER)
            print(result, flush=True)
            lines = set(result.splitlines())
            required = {
                "INSTRUMENTATION_RESULT: result=PASS",
                "INSTRUMENTATION_RESULT: case=" + pkg + " resolved WORK authority; exact DENIED",
                "INSTRUMENTATION_CODE: -1",
            }
            if not required.issubset(lines):
                raise AssertionError("Missing real authority and exact DENIED evidence for " + role)
        # Restart the actual trusted UI, rather than depending on the CORE task
        # being brought to the foreground by am after three instrumentation runs.
        adb("shell", "wm", "dismiss-keyguard", check=False)
        adb("shell", "input", "keyevent", "82")
        adb("shell", "am", "force-stop", ui.M01)
        ui.launch(ui.M01_ACTIVITY)
        ui.node(ui.M01, "Нет записей за этот день.")
        print("PASS a freshly started WORK M01 still reads the empty journal after all three denials", flush=True)
    finally:
        adb("shell", "rm", "-f", ui.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
