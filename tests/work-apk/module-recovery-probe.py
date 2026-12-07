"""Explicit Android system install of a same-signer recovery APK, disposable API 36 only."""
import hashlib
import importlib.util
import pathlib
import re
import subprocess
import sys


def load(name, path):
    spec=importlib.util.spec_from_file_location(name,path)
    mod=importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


here=pathlib.Path(__file__).resolve().parent
root=here.parents[1]
install=load("module_install",here/"module-install-probe.py")
link=load("link_probe",here/"explicit-meal-link-probe.py")
verify=load("work_set",root/"tools/check-installed-work-set.py")
e,u=install.e,install.u
FILE="gp4-m01-recovery-validation.apk"
DEVICE_PATH="/sdcard/Download/"+FILE
DISABLED="Доступ к журналу отключён."


def require(condition,message):
    if not condition:
        raise AssertionError(message)


def reopen_core():
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)


def open_detail(prefix):
    reopen_core()
    e.tap("core","Подробности записей")
    e.tap("core",link.detail_button(prefix))


def apk_entry(path):
    with path.open("rb") as f:
        return {"bytes":path.stat().st_size,"sha256":hashlib.file_digest(f,"sha256").hexdigest()}


def main(folder):
    adb=u.adb
    devices=[line.split() for line in adb("devices").splitlines()[1:] if line.strip()]
    require(len(devices)==1 and len(devices[0])>=2 and devices[0][1]=="device"
        and re.fullmatch(r"emulator-[0-9]+",devices[0][0]),"Requires exactly one disposable emulator")
    serial=devices[0][0]
    require(adb("shell","getprop","ro.kernel.qemu")=="1" and
        adb("shell","getprop","ro.build.version.sdk")=="36","Requires disposable Android 16")
    require(not any(adb("shell","pm","list","packages",pkg) for pkg in e.PKGS.values())
        and adb("shell","ls",DEVICE_PATH,check=False)!=DEVICE_PATH,"Refusing to overwrite existing apps or files")
    commit=subprocess.check_output(["git","rev-parse","HEAD"],cwd=root,text=True).strip()
    before={role:apk_entry(folder/(role+".apk")) for role in e.PKGS}
    candidate=folder/"recovery/m01.apk"
    after=dict(before,m01=apk_entry(candidate))
    require(before["m01"]!=after["m01"],"Recovery candidate bytes must differ")
    owned=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        for role,pkg in e.PKGS.items():
            adb("install",str(folder/(role+".apk")))
            owned.append(pkg)
        require(install.p.version(install.p.PKG)=="2","Expected M01 v2")
        verify.verify_device("adb",serial,commit,before,emulator=True)
        adb("shell","appops","set",u.CORE,"REQUEST_INSTALL_PACKAGES","allow")
        u.launch(u.CORE_ACTIVITY)
        for action in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды",
                       "Разрешить предложения инъекций"):
            e.tap("core",action)
        e.write_form("m02","FixtureRecoveryMeal","42","Граммы")
        e.approve()
        e.receipt("m02")
        open_detail("Еда · ")
        code=link.exact_meal_code()
        reopen_core()
        link.fill_shot(code)
        e.expect("core","Факт сохранён.")
        e.receipt("m03")
        e.journal("Показано записей: 2")
        open_detail("Инъекция · быстрый · ")
        e.expect("core","Код связанной еды: "+code)
        reopen_core()
        e.tap("core","Отключить журнал")
        e.expect("core",DISABLED)
        adb("shell","am","force-stop",u.M01)
        e.journal("Нет доступа к журналу.")
        adb("push",str(candidate),DEVICE_PATH)
        reopen_core()
        e.tap("core","Проверить файл модуля")
        install.DONE="Модуль установлен и повторно проверен: M01, версия 3."
        install.p.open_file(FILE,"Файл подходит: M01, версия 3. Установка не запущена.")
        e.tap("core","Запросить установку Android")
        install.f.tap(install.installer_or_done({"update","install","обновить","установить"}))
        done=install.installer_or_done({"done","готово","ok"},accept_core_status=True)
        if done is not None:
            install.f.tap(done)
        e.expect("core",install.DONE)
        require(install.p.version(install.p.PKG)=="3","Expected installed M01 v3")
        verify.verify_device("adb",serial,commit,after,emulator=True)
        reopen_core()
        e.expect("core",DISABLED)
        adb("shell","am","force-stop",u.M01)
        e.journal("Нет доступа к журналу.")
        reopen_core()
        e.tap("core","Разрешить журнал")
        e.expect("core","Доступ к журналу разрешён.")
        e.journal("Показано записей: 2")
        open_detail("Еда · ")
        require(link.exact_meal_code()==code,"Original meal identifier changed")
        open_detail("Инъекция · быстрый · ")
        e.expect("core","Код связанной еды: "+code)
        e.receipt("m02")
        e.receipt("m03")
        e.journal("Показано записей: 2")
        print("PASS Android16 M01 same-signer recovery v2->v3: exact APK bytes for all four roles, explicit regrant, same two linked records and original attempt receipts; simulated owner-disabled state",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","40",check=False),flush=True)
        raise
    finally:
        if u.CORE in owned:
            adb("shell","appops","set",u.CORE,"REQUEST_INSTALL_PACKAGES","default",check=False)
        adb("shell","rm","-f",DEVICE_PATH,u.DUMP,check=False)
        for pkg in reversed(owned):
            adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
