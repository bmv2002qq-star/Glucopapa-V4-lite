"""Exercise coexist orchestration without accessing a device or test APK."""
import contextlib
import importlib.util
import io
import pathlib
import tempfile

HERE=pathlib.Path(__file__).resolve().parent
spec=importlib.util.spec_from_file_location("coexist",HERE/"coexist-v3-probe.py")
probe=importlib.util.module_from_spec(spec)
spec.loader.exec_module(probe)
identity={"v3":("org.glukopapa.v3.m00.qa","example.Main"),
          **{role:(name,"example.Main") for role,name in probe.PACKAGE.items()}}
paths={r:pathlib.Path(r+".apk") for r in identity}


def emulate(*,preinstalled=(),sdk="36",fail=None,serial="emulator-5554"):
    packages={pkg:501+i for i,pkg in enumerate(preinstalled)}
    trace=[]
    def adb(*args,check=True):
        if args==("shell","getprop","ro.kernel.qemu"):return "1"
        if args==("shell","getprop","ro.build.version.sdk"):return sdk
        if args==("shell","am","get-current-user"):return "0"
        if args==("shell","pm","list","packages","-U"):
            return "\n".join(f"package:{pkg} uid:{uid}" for pkg,uid in packages.items())
        if args[0]=="install":
            role=pathlib.Path(args[1]).stem
            trace.append(("install",role))
            if fail==role:return "Failure"
            packages[identity[role][0]]=601+len(packages)
            return "Success"
        if args[0]=="uninstall":
            trace.append(("uninstall",args[1]));del packages[args[1]]
        return ""
    def log(name):
        return lambda *values:trace.append((name,*values))
    original=probe.runpy.run_path
    probe.runpy.run_path=lambda path:{"adb":adb,"launch":log("launch"),"node":log("node"),
                                    "click":log("click"),"CORE_ACTIVITY":"core-launch","DUMP":"tmp"}
    try:
        with contextlib.redirect_stdout(io.StringIO()):
            probe.run(paths,identity,serial)
    except (AssertionError,RuntimeError,ValueError) as exc:
        return trace,packages,str(exc)
    finally:
        probe.runpy.run_path=original
    return trace,packages,None


trace,packages,error=emulate()
assert error is None and not packages
assert trace[:3]==[("install","v3"),("install","core"),("launch","core-launch")]
assert trace.index(("click",probe.PACKAGE["core"],"Создать локальный профиль"))<trace.index(("install","m01"))
assert [e[1] for e in trace if e[0]=="uninstall"]==[identity[r][0] for r in reversed(identity)]
trace,packages,error=emulate(preinstalled=(probe.PACKAGE["core"],))
assert not trace and error and set(packages)=={probe.PACKAGE["core"]}
trace,packages,error=emulate(sdk="35")
assert not trace and error
trace,packages,error=emulate(serial="USB-DEVICE")
assert not trace and error
trace,packages,error=emulate(fail="m01")
assert error and not packages and ("uninstall",probe.PACKAGE["m01"]) not in trace
with tempfile.TemporaryDirectory() as temp:
    root=pathlib.Path(temp);src=root/"in.apk";src.write_bytes(b"fictional")
    try:probe.checked_copy(src,root/"out.apk","0"*64)
    except ValueError:pass
    else:raise AssertionError("Wrong APK digest was accepted")
print("PASS orchestration guard simulation: CORE first beside V3; refuse occupied/old/physical targets; bounded cleanup; wrong digest rejected")
