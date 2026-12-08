"""Unsubmitted food form only; synthetic data in a disposable Android 16 emulator."""
import importlib.util
import pathlib
import re
import sys

spec=importlib.util.spec_from_file_location("rotation",pathlib.Path(__file__).with_name("m03-meal-link-rotation-probe.py"))
rotation=importlib.util.module_from_spec(spec)
spec.loader.exec_module(rotation)
e,u=rotation.e,rotation.u

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell","pm","list","packages",p) for p in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
        adb("shell","cmd","window","user-rotation","lock","0")
        for role in ("core","m01","m02"):
            if "Success" not in adb("install",str(folder/(role+".apk"))).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(e.ACTS["core"])
        for label in ("Создать локальный профиль","Разрешить журнал","Разрешить предложения еды"):
            e.tap("core",label)
        role="m02";pkg=e.PKGS[role]
        u.launch(e.ACTS[role]);e.expect(role,"Подтверждение проходит в CORE.")
        e.enter(role,"Поле названия","FixtureRotatePlate")
        e.enter(role,"Поле количества","6")
        e.tap(role,"Выбор единицы или типа")
        choice=u.node(pkg,"Миллилитры",True)
        x1,y1,x2,y2=map(int,re.findall(r"\d+",choice.get("bounds","")))
        if not (x1<x2 and y1<y2):raise AssertionError("No usable unit option")
        adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
        e.tap(role,"Сейчас")
        rotation.await_rotation(0)
        xml=adb("shell","cat",u.DUMP)
        stamped=re.search(r'\stext="(\d{2}\.\d{2}\.\d{4} \d{2}:\d{2})"',xml)
        if not stamped:raise AssertionError("Missing original fact time")
        pid=adb("shell","pidof",pkg)
        if not pid.isdecimal():raise AssertionError("Expected one M02 process")
        for direction in (1,0):
            adb("shell","cmd","window","user-rotation","lock",str(direction))
            rotation.await_rotation(direction)
            if adb("shell","pidof",pkg)!=pid:raise AssertionError("Form process changed")
        for label in ("FixtureRotatePlate","6","Миллилитры",stamped.group(1)):
            e.expect(role,label)
        u.node(pkg,"Отправить на подтверждение",True)
        e.journal("Нет записей за этот день.")
        print("PASS two rotations preserve unsent M02 food, amount, unit and time; journal empty",flush=True)
    finally:
        adb("shell","cmd","window","user-rotation","free",check=False)
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":main(pathlib.Path(sys.argv[1]))
