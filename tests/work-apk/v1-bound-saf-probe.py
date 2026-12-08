"""One new Android 16 journey: real SAF replacement crosses the live bound operation fence."""
import argparse
import base64
import importlib.util
import pathlib
import re
import tempfile
import time


def load(name):
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).with_name(name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


bound = load("v1-bound-probe")
meal = load("v1-bound-meal-probe")
restore = load("restore-ui-probe")
e, u, f = bound.e, bound.u, restore.f
FIXTURE = bound.RESTORE_FIXTURE
INSTRUMENT = FIXTURE + "/org.glukopapa.v4.lite.working.FixtureLinkedWriter"
STALE = "Попытка больше не действует. Сверьте журнал. Не повторяйте действие."


def fixture(mode):
    out = u.adb("shell", "am", "instrument", "-w", "-e", "fixture", mode, INSTRUMENT)
    if "INSTRUMENTATION_RESULT: result=PASS" not in out or "INSTRUMENTATION_CODE: -1" not in out:
        # Do not dump the instrument transport, which may contain archive bytes.
        phase = re.search(r"^INSTRUMENTATION_RESULT: phase=(.{1,200})$", out, re.M)
        raise AssertionError("V1 synthetic instrument did not finish: " + (phase[1] if phase else mode))
    return out


def field(out, name, pattern):
    matched = re.findall(rf"^INSTRUMENTATION_RESULT: {name}=({pattern})$", out, re.M)
    if len(matched) != 1:
        raise AssertionError("Missing single fixture output: " + name)
    return matched[0]


def main(folder, role):
    stage, grant, granted = {
        "m02": (meal.stage_meal, "Разрешить предложения еды", "Отключить предложения еды"),
        "m03": (bound.stage_entry, "Разрешить предложения инъекций", "Отключить предложения инъекций"),
    }[role]
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    packages = ((u.CORE, "core.apk"), (u.M01, "m01.apk"), (e.PKGS[role], role + ".apk"),
                (FIXTURE, "fixture-transfer.apk"), (bound.exact.DRIVER, "fixture-input-driver.apk"))
    if any(adb("shell", "pm", "list", "packages", p) for p, _ in packages) or adb("shell", "ls", f.PATH, check=False) == f.PATH:
        raise RuntimeError("Refusing existing applications or file")
    installed = []
    try:
        for pkg, file in packages:
            adb("install", str(folder / file))
            installed.append(pkg)
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
        u.launch(e.ACTS["core"])
        e.tap("core", "Создать локальный профиль")
        e.tap("core", "Разрешить журнал")
        e.tap("core", grant)
        e.expect("core", granted)
        # Fixture authors an archive of 2 linked rows and leaves 3 rows in live revision 3.
        # This avoids repeating the already proven app export and creates a discriminating source.
        adb("shell", "am", "force-stop", u.CORE)
        authored = fixture("GP4BOUNDSAF")
        original = field(authored, "record_fingerprint", r"[0-9a-f]{64}")
        packed = base64.b64decode(field(authored, "archive_base64", r"[A-Za-z0-9+/=]{1,100000}"), validate=True)
        with tempfile.TemporaryDirectory() as temp:
            source = pathlib.Path(temp) / f.NAME
            source.write_bytes(packed)
            adb("push", str(source), f.PATH)
        u.launch(e.ACTS["core"])
        e.journal("Показано записей: 3")
        u.launch(e.ACTS[role])
        e.expect(role, "Подтверждение проходит в CORE.")
        started = time.monotonic()
        stage()
        live_pid = adb("shell", "pidof", u.CORE)
        if not live_pid:
            raise AssertionError("CORE process not running with staged offer")
        u.launch(e.ACTS["core"])
        e.tap("core", "Копия журнала")
        restore.review()
        u.node(u.CORE, "При замене: только в текущем журнале 1, только в копии 0, совпадают 2, различаются 0.")
        f.secret("Фраза для восстановления", restore.PASSWORD)
        e.tap("core", "Заменить журнал")
        e.expect("core", "Копия восстановлена. Записей: 2. Оригинал сохранён зашифрованным.")
        print("PASS actual Android SAF and explicit confirmation replaced revision 3 with a 2-record linked V1 archive", flush=True)

        # No force-stop before this queue check: process death could mask a stale in-memory offer.
        adb("shell", "input", "keyevent", "4")
        e.tap("core", "Проверить предложение")
        e.expect("core", "Нет предложения для подтверждения.")
        if adb("shell", "pidof", u.CORE) != live_pid or time.monotonic() - started >= 100:
            raise AssertionError("Cannot attribute queue fencing to restore rather than process restart or 120-second expiry")
        for pkg in (e.PKGS[role], u.CORE):
            adb("shell", "am", "force-stop", pkg)
        u.launch(e.ACTS["core"])
        e.expect("core", granted)
        u.launch(e.ACTS[role])
        e.expect(role, "Есть незакрытая попытка. Проверьте квитанцию или повторите отправку.")
        e.tap(role, "Проверить квитанцию")
        e.expect(role, STALE)
        if u.node(e.PKGS[role],"Попытка недействительна").get("enabled")!="false":
            raise AssertionError("Stale button remains actionable")
        adb("shell","am","force-stop",e.PKGS[role])
        u.launch(e.ACTS[role])
        e.expect(role,STALE)
        if u.node(e.PKGS[role],"Попытка недействительна").get("enabled")!="false":
            raise AssertionError("Process restart revived a retired attempt")
        print("PASS authenticated stale attempt remains read-only after the module restarts",flush=True)
        u.launch(e.ACTS["core"])
        e.tap("core", "Проверить предложение")
        e.expect("core", "Нет предложения для подтверждения.")
        e.journal("Показано записей: 2")
        # Do not infer no duplicate from rendered row count alone. Compare exact durable content:
        # read-verified row IDs, link, epochs, timestamps and receipt digests tied to payload.
        adb("shell", "am", "force-stop", u.CORE)
        durable = field(fixture("GP4BOUNDSAFVERIFY"), "record_fingerprint", r"[0-9a-f]{64}")
        if durable != original:
            raise AssertionError("Durable V1 data after stale replay differs from the restored archive")
        print(f"PASS stale {role.upper()} queue and retired local attempt did not commit; durable revision 2/epoch 1 and archive fingerprint matched exactly", flush=True)
        if role == "m02":
            u.launch(e.ACTS["core"])
            u.launch(e.ACTS[role])
            e.tap(role, "Закрыть попытку")
            e.tap(role, "Закрыть")
            e.expect(role, "Локальная попытка закрыта.")
            stage()
            e.approve()
            e.receipt(role)
            e.journal("Показано записей: 3")
            print("PASS newly confirmed M02 has one receipt and exactly one new visible journal record", flush=True)
    except Exception:
        print(adb("logcat", "-d", "-b", "crash", "-t", "30", check=False), flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", f.PATH, u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk_dir",type=pathlib.Path)
    parser.add_argument("--role",choices=("m02","m03"),default="m03")
    args=parser.parse_args()
    main(args.apk_dir,args.role)
