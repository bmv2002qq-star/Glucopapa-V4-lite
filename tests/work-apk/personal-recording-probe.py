"""Exercise ordinary product-mode epoch-bound recording, not restore, with disposable data."""
import importlib.util
import pathlib
import sys

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires a disposable Android 16 emulator")
    if any(adb("shell", "pm", "list", "packages", p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing packages")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        for role, pkg in e.PKGS.items():
            # No -t: personal candidates are ordinary signed APKs, not manifest-testOnly.
            if "Success" not in adb("install", str(folder / (role + ".apk"))):
                raise RuntimeError("Personal APK install not confirmed: " + role)
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения еды", "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.expect("core", "Техническая схема журнала: 2")
        # Shell is not an entry-role Binder caller, and product transport never exposes the QA session methods.
        attempts = "content://org.glukopapa.v4.lite.core.attempts"
        for method in ("issue.v2", "pair.begin.v2", "pair.capabilities.v2"):
            result = adb("shell", "content", "call", "--uri", attempts, "--method", method, check=False)
            if "DENIED" not in result:
                raise AssertionError("Expected exact shell/QA refusal from product provider: " + method)
        for role in ("m02","m03"):
            uri="content://org.glukopapa.v4.lite."+role+".recovery"
            response=adb("shell","content","call","--uri",uri,"--method","recovery.compat.v1",
                         "--extra","challenge:s:"+"a"*32,
                         "--extra","role:s:org.glukopapa.v4.lite."+role,
                         "--extra","coreVersion:l:2","--extra","peerVersion:l:2","--extra","protocol:i:1",check=False)
            if "Result: null" not in response:
                raise AssertionError("Unpinned caller got a product compatibility response: " + role)
        e.journal("Нет записей за этот день.")
        e.write_form("m02", "DisposablePersonalMeal", "8", "Граммы")
        e.journal("Нет записей за этот день.")
        e.approve()
        e.receipt("m02")
        e.journal("Показано записей: 1")
        e.write_form("m03", "DisposablePersonalRecord", "2", "Быстрый")
        e.journal("Показано записей: 1")
        e.approve()
        e.receipt("m03")
        e.journal("Показано записей: 2")
        for pkg in (u.CORE,e.PKGS["m02"],e.PKGS["m03"]):
            adb("shell","am","force-stop",pkg)
        e.receipt("m02");e.receipt("m03");e.journal("Показано записей: 2")
        print("PASS personal bound transport: real signed M02/M03, explicit CORE confirmation and exact persisted receipts; shell and TEST calls denied",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):
            adb("uninstall",pkg,check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
