"""Nonempty SAF archive transfer on two sequential, clean instances of disposable Android 16."""
import hashlib
import importlib.util
import pathlib
import sys
import tempfile


def load(path,name):
    spec=importlib.util.spec_from_file_location(name,pathlib.Path(__file__).parent / path)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module);return module


r=load("restore-ui-probe.py","restore")
f,u=r.f,r.u
checks=load("transfer/compare.py","archive_checks")
FIXTURE="org.glukopapa.v4.lite.fixture.transfer"
INSTRUMENT=FIXTURE+"/org.glukopapa.v4.lite.working.FixtureLinkedWriter"
PASSWORD=r.PASSWORD


def export_archive():
    u.click(u.CORE,"Сохранить копию журнала")
    f.secret("Фраза копии",PASSWORD);f.secret("Повтор фразы",PASSWORD)
    u.click(u.CORE,"Подготовить копию")
    f.downloads();f.tap(f.doc_find({"Save","Сохранить"}))
    u.node(u.CORE,"Копия сохранена и проверена повторным чтением.")


def core(screen=None):
    u.adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    if screen:u.click(u.CORE,screen)


def grant_disabled():
    core()
    u.node(u.CORE,"Доступ к журналу отключён.")
    u.node(u.CORE,"Разрешить журнал",True)


def main(path):
    adb=u.adb
    names=[u.CORE,u.M01,FIXTURE]
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",pkg) for pkg in names) or adb("shell","ls",f.PATH,check=False)==f.PATH:
        raise RuntimeError("Refusing existing app or file")
    installed=[]
    def install(file,pkg):
        adb("install",str(path/file));installed.append(pkg)

    try:
        adb("shell","input","keyevent","82")
        adb("shell","settings","put","secure","show_ime_with_hard_keyboard","1")
        install("core.apk",u.CORE);install("m01.apk",u.M01);install("fixture-transfer.apk",FIXTURE)
        core("Создать локальный профиль");u.click(u.CORE,"Разрешить журнал")
        log=adb("shell","am","instrument","-w","-e","fixture","GP4TRANSFER",INSTRUMENT)
        assert "INSTRUMENTATION_RESULT: result=PASS" in log, log
        core("Копия журнала");export_archive()
        with tempfile.TemporaryDirectory() as tmp:
            a=pathlib.Path(tmp)/"source.gp4w";b=pathlib.Path(tmp)/"restored.gp4w"
            adb("pull",f.PATH,str(a));sha=hashlib.sha256(a.read_bytes()).hexdigest()
            adb("shell","rm","-f",f.PATH)
            for pkg in installed[::-1]:adb("uninstall",pkg);installed.remove(pkg)
            for pkg in names:assert not adb("shell","pm","list","packages",pkg),pkg
            install("core.apk",u.CORE);install("m01.apk",u.M01)
            core();u.node(u.CORE,"Локальный профиль не создан.")
            u.click(u.CORE,"Создать локальный профиль")
            # input tap returns before UI dispatch; wait for the committed profile before stopping.
            u.node(u.CORE,"Доступ к журналу отключён.")
            grant_disabled()
            adb("push",str(a),f.PATH)
            assert adb("shell","sha256sum",f.PATH).split()[0]==sha
            u.click(u.CORE,"Копия журнала");r.review()
            u.node(u.CORE,"Текущий журнал: 0 записей. В копии: 2 записей (еда: 1, инъекции: 1). "
                   "После замены текущие записи исчезнут из журнала. Перед заменой приложение сохранит "
                   "зашифрованный оригинал внутри CORE под той же фразой.")
            f.secret("Фраза для восстановления",PASSWORD)
            u.click(u.CORE,"Заменить журнал")
            u.node(u.CORE,"Копия восстановлена. Записей: 2. Оригинал сохранён зашифрованным.")
            grant_disabled()
            # Export in CORE before ever opening M01; no cross-package task focus dependency.
            adb("shell","rm","-f",f.PATH)
            u.click(u.CORE,"Копия журнала");export_archive()
            adb("pull",f.PATH,str(b))
            command=["java","-cp",str(path/"transfer-host"),
                     "org.glukopapa.v4.lite.working.FixtureArchivePipe"]
            checks.compare(checks.read(checks.pipe(command,"unpack",a.read_bytes())),
                           checks.read(checks.pipe(command,"unpack",b.read_bytes())))
            adb("shell","input","keyevent","4")
            u.node(u.CORE,"Доступ к журналу отключён.")
            u.click(u.CORE,"Разрешить журнал");u.click(u.CORE,"Открыть журнал")
            u.node(u.M01,"Показано записей: 2")
            print("PASS nonempty SAF restore after fresh install; exact two fact IDs, link, receipt fields and payloads; live epoch advanced; access was explicitly regranted",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","30",check=False),flush=True)
        summary=adb("shell","dumpsys","activity","activities",check=False)
        print("\n".join(line for line in summary.splitlines() if "ResumedActivity" in line),flush=True)
        raise
    finally:
        adb("shell","rm","-f",f.PATH,u.DUMP,check=False)
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
