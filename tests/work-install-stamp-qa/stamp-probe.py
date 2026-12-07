"""API 36 end-to-end: exact trial receipt remains usable after restart, unlike external replacement."""
import hashlib
import importlib.util
import pathlib
import re
import sys

path = pathlib.Path(__file__).resolve().parents[1] / "work-apk/module-install-probe.py"
spec = importlib.util.spec_from_file_location("installer_probe", path)
trial = importlib.util.module_from_spec(spec)
spec.loader.exec_module(trial)
u, f, p = trial.u, trial.f, trial.p
FILE = "gp4-stamp-only-v3.apk"
REMOTE = "/sdcard/Download/" + FILE
DONE = "Модуль установлен и повторно проверен: M01, версия 3."


def installed_hash():
    lines = u.adb("shell", "pm", "path", u.M01).splitlines()
    if len(lines) != 1 or not re.fullmatch(r"package:/data/app/[A-Za-z0-9_=~.+/\-]+/base\.apk", lines[0]):
        raise AssertionError("Expected exactly one installed M01 base APK")
    return u.adb("shell", "sha256sum", lines[0].removeprefix("package:")).split()[0]


def reset_both():
    for package in (u.CORE, u.M01):
        u.adb("shell", "am", "force-stop", package)
    for package in (u.CORE, u.M01):
        if u.adb("shell", "pidof", package, check=False):
            raise AssertionError("Expected package process to stop")


def main(folder):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in (u.CORE, u.M01)) or adb("shell", "ls", REMOTE, check=False)==REMOTE:
        raise RuntimeError("Refusing existing packages or files")
    chosen, substitute = folder / "verified/m01.apk", folder / "external/m01.apk"
    chosen_sha, substitute_sha = [hashlib.sha256(x.read_bytes()).hexdigest() for x in (chosen, substitute)]
    if chosen_sha == substitute_sha:
        raise AssertionError("Expected different APK bytes")
    owned = []
    try:
        adb("shell", "input", "keyevent", "82")
        for pkg, name in ((u.CORE,"core.apk"), (u.M01,"m01.apk")):
            if "Success" not in adb("install",str(folder/name)):
                raise RuntimeError("Install not confirmed: " + pkg)
            owned.append(pkg)
        if p.version(u.M01)!="2":
            raise AssertionError("Expected untracked baseline M01 v2")
        adb("shell", "appops", "set", u.CORE, "REQUEST_INSTALL_PACKAGES", "allow")
        adb("push", str(chosen), REMOTE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал")
        u.node(u.CORE,"Доступ к журналу разрешён.")
        u.click(u.CORE,"Открыть журнал")
        u.node(u.M01,"Нет записей за этот день.")
        print("PASS untracked pinned M01 v2 can read the empty journal",flush=True)
        adb("shell","input","keyevent","4")
        u.node(u.CORE,"Доступ к журналу разрешён.")
        u.click(u.CORE,"Проверить файл модуля")
        p.open_file(FILE,"Файл подходит: M01, версия 3. Установка не запущена.")
        u.click(u.CORE,"Запросить установку Android")
        f.tap(trial.installer_or_done({"update","install","обновить","установить"}))
        trial.DONE=DONE
        ok=trial.installer_or_done({"done","готово","ok"},accept_core_status=True)
        if ok is not None:
            f.tap(ok)
        u.node(u.CORE,DONE)
        if p.version(u.M01)!="3" or installed_hash()!=chosen_sha:
            raise AssertionError("Android did not install exact approved v3")
        reset_both()
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01,"Нет записей за этот день.")
        print("PASS selected v3 exact bytes and durable receipt permit journal read after genuine process stop",flush=True)

        if "Success" not in adb("install","-r",str(substitute)):
            raise RuntimeError("External synthetic replacement not confirmed")
        if p.version(u.M01)!="3" or installed_hash()!=substitute_sha:
            raise AssertionError("Same-version replacement is not the different expected APK")
        reset_both()
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01,"Нет доступа к журналу.")
        print("PASS external same-version same-signer APK bytes have no matching receipt; access remains denied across restart",flush=True)
    finally:
        adb("shell","appops","set",u.CORE,"REQUEST_INSTALL_PACKAGES","default",check=False)
        adb("shell","rm","-f",REMOTE,u.DUMP,check=False)
        for pkg in reversed(owned):
            adb("uninstall",pkg,check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
