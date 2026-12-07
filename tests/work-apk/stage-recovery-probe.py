"""Kill a seeded instrumentation process while its plaintext stages still exist; disposable emulator only."""
import importlib.util
import pathlib
import queue
import subprocess
import sys
import threading
import time

s=importlib.util.spec_from_file_location("ui",pathlib.Path(__file__).with_name("boot-probe.py"))
u=importlib.util.module_from_spec(s);s.loader.exec_module(u)
FIXTURE="org.glukopapa.v4.lite.fixture.transfer"
INSTRUMENT=FIXTURE+"/org.glukopapa.v4.lite.working.FixtureStageRecovery"


def await_marker(proc):
    lines=queue.Queue()
    def gather():
        for line in proc.stdout:lines.put(line)
        lines.put(None)
    threading.Thread(target=gather,daemon=True).start()
    deadline=time.monotonic()+40;history=[]
    while time.monotonic()<deadline:
        try:line=lines.get(timeout=max(.01,deadline-time.monotonic()))
        except queue.Empty:break
        if line is None:break
        history.append(line)
        if "INSTRUMENTATION_STATUS: stage=GP4STAGE_READY" in line:return
    raise RuntimeError("Fixture did not leave a stage before kill: "+str(history))


def main(path):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell","pm","list","packages",p) for p in (u.CORE,u.M01,FIXTURE)):
        raise RuntimeError("Refusing existing app")
    installed=[];proc=None
    try:
        adb("shell","input","keyevent","82")
        for pkg,name in [(u.CORE,"core.apk"),(u.M01,"m01.apk"),(FIXTURE,"fixture-transfer.apk")]:
            adb("install",str(path/name));installed.append(pkg)
        u.launch(u.CORE_ACTIVITY);u.click(u.CORE,"Создать локальный профиль")
        u.node(u.CORE,"Доступ к журналу отключён.")
        u.click(u.CORE,"Разрешить журнал");u.node(u.CORE,"Доступ к журналу разрешён.")
        proc=subprocess.Popen(["adb","shell","am","instrument","-w","-r","-e","fixture","GP4STAGE_SEED",INSTRUMENT],
                              stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
        await_marker(proc)
        old=adb("shell","pidof",u.CORE)
        assert old.strip().isdigit(),old
        adb("shell","am","force-stop",u.CORE)
        proc.wait(timeout=25)
        assert not adb("shell","pidof",u.CORE,check=False).strip()
        u.launch(u.CORE_ACTIVITY);u.node(u.CORE,"Доступ к журналу разрешён.")
        assert adb("shell","pidof",u.CORE)!=old
        log=adb("shell","am","instrument","-w","-r","-e","fixture","GP4STAGE_CHECK",INSTRUMENT)
        assert "INSTRUMENTATION_RESULT: result=PASS" in log,log
        u.launch(u.M01_ACTIVITY);u.node(u.M01,"Показано записей: 1")
        print("PASS real force-stop with residual SQLite files; restart purged only staging; owner grant, readable fact and validated encrypted original survived",flush=True)
    except Exception:
        print(adb("logcat","-d","-b","crash","-t","100",check=False),flush=True)
        print(adb("shell","pm","list","instrumentation","-f",check=False),flush=True)
        raise
    finally:
        if proc is not None and proc.poll() is None:
            adb("shell","am","force-stop",u.CORE,check=False);proc.terminate()
        for pkg in installed[::-1]:adb("uninstall",pkg,check=False)


if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
