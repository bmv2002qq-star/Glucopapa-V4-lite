#!/usr/bin/env python3
"""Run INT-01 on a private disposable API 36 emulator using five independently pinned APKs."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import runpy
import shutil
import subprocess
import tempfile

PREFIX="org.glukopapa."
PACKAGE={role:PREFIX+"v4.lite."+role for role in ("core","m01","m02","m03")}
HEX=re.compile("[0-9a-f]{64}")
IDENT=re.compile("[a-zA-Z_][a-zA-Z0-9_.]*")


def command(*args):
    p=subprocess.run(args,check=True,capture_output=True,text=True,timeout=45)
    return p.stdout.strip()


def checked_copy(source,dest,digest):
    if not isinstance(digest,str) or not HEX.fullmatch(digest) or not source.is_file():
        raise ValueError("Every APK requires a regular file and an independently verified SHA-256")
    if source.stat().st_size>128*1024*1024:
        raise ValueError("APK beyond test size limit")
    shutil.copyfile(source,dest)
    with dest.open("rb") as f:
        if hashlib.file_digest(f,"sha256").hexdigest()!=digest:
            raise ValueError("APK differs from expected bytes")
    return dest


def apk_identity(tool,apk):
    badging=command(tool,"dump","badging",apk)
    package=re.findall(r"^package: name='([^']+)'",badging,re.M)
    launch=re.findall(r"^launchable-activity: name='([^']+)'",badging,re.M)
    if len(package)!=1 or not IDENT.fullmatch(package[0]) or len(launch)>1:
        raise ValueError("Ambiguous APK identity")
    if launch and not IDENT.fullmatch(launch[0]):
        raise ValueError("Unexpected launcher name")
    xml=command(tool,"dump","xmltree","--file","AndroidManifest.xml",apk)
    if re.search(r":sharedUserId\(",xml):
        raise ValueError("Shared Android UID is not supported by this proof")
    return package[0],next(iter(launch),None)


def launcher_state(output):
    if "Permission Denial" in output or "SecurityException" in output:
        return "permission denied"
    if "unable to resolve" in output or "does not exist" in output:
        return "activity not found"
    if "Error:" in output:
        return "Android rejected launch"
    if re.search(r"^Status: ok\s*$",output,re.M):
        return "started"
    if re.search(r"^Status: timeout\s*$",output,re.M):
        return "Android launch timed out"
    return "launch not confirmed"


def run(paths,identity,serial):
    if not re.fullmatch(r"emulator-[0-9]+",serial):
        raise ValueError("Only a named disposable Android emulator is allowed")
    os.environ["ANDROID_SERIAL"]=serial
    helper=runpy.run_path(str(pathlib.Path(__file__).with_name("boot-probe.py")))
    adb=helper["adb"]
    if (adb("shell","getprop","ro.kernel.qemu")!="1"
        or adb("shell","getprop","ro.build.version.sdk")!="36"
        or adb("shell","am","get-current-user")!="0"):
        raise ValueError("Requires an empty disposable Android 16 emulator on its default user")

    def installed():
        out={}
        for line in adb("shell","pm","list","packages","-U").splitlines():
            match=re.fullmatch(r"package:([^ ]+) uid:([0-9]+)",line.strip())
            if match is None:
                raise RuntimeError("Could not verify installed packages")
            out[match[1]]=int(match[2])
        return out

    pkgs={pkg for pkg,_ in identity.values()}
    before=installed()
    if pkgs & set(before) or any(x.startswith(PREFIX) for x in before):
        raise ValueError("Refusing to touch any existing GlucoPapa app")
    added=[]

    def install(role):
        try:
            result=adb("install",str(paths[role]))
        except subprocess.TimeoutExpired:
            raise RuntimeError("APK installation timed out: "+role) from None
        except subprocess.CalledProcessError:
            raise RuntimeError("Android rejected APK installation: "+role) from None
        if "Success" not in result.splitlines():
            raise RuntimeError("Installation failed: "+role)
        added.append(identity[role][0])

    def launch_role(role,component):
        try:
            result=subprocess.run(["adb","shell","am","start","-W","-n",component],
                                  check=False,capture_output=True,text=True,timeout=90)
        except subprocess.TimeoutExpired:
            raise RuntimeError("ADB timed out during launch: "+role) from None
        state=launcher_state(result.stdout+"\n"+result.stderr)
        if result.returncode and state=="started":
            state="ADB rejected launch"
        if state!="started":
            raise RuntimeError("Launch failed for "+role+": "+state)
        print("PASS launch "+role,flush=True)

    def uid_subset(roles):
        current=installed()
        return {role:current[identity[role][0]] for role in roles}

    try:
        adb("shell","input","keyevent","82")
        install("v3")
        v3_identity=uid_subset(("v3",))
        install("core")
        if uid_subset(("v3",))!=v3_identity or set(PACKAGE.values())&set(installed())!={PACKAGE["core"]}:
            raise AssertionError("CORE did not start from an isolated install beside V3")
        launch_role("core",helper["CORE_ACTIVITY"])
        helper["node"](PACKAGE["core"],"Локальный профиль не создан.")
        helper["click"](PACKAGE["core"],"Создать локальный профиль")
        helper["node"](PACKAGE["core"],"Доступ к журналу отключён.")
        initial=uid_subset(("v3","core"))
        print("PASS CORE created its own local profile beside V3 without any V4 companion",flush=True)
        for role in ("m01","m02","m03"):
            install(role)
        after=uid_subset(identity)
        if any(after[r]!=uid for r,uid in initial.items()) or len(set(after.values()))!=len(after):
            raise AssertionError("Android identities changed or were shared")
        for role in ("v3","m01","m02","m03"):
            pkg,activity=identity[role]
            launch_role(role,pkg+"/"+activity)
        launch_role("core",helper["CORE_ACTIVITY"])
        helper["node"](PACKAGE["core"],"Доступ к журналу отключён.")
        print("PASS V3 and all V4 companions launched with separate UIDs; CORE profile was retained",flush=True)
    finally:
        # Never uninstall anything present before this run.
        adb("shell","rm","-f",helper["DUMP"],check=False)
        for pkg in reversed(added):
            adb("uninstall",pkg,check=False)


def main():
    p=argparse.ArgumentParser(description=__doc__)
    for role in ("v3",*PACKAGE):
        p.add_argument("--"+role,type=pathlib.Path,required=True)
    p.add_argument("--expected",type=pathlib.Path,required=True,
                   help='JSON object of independently verified APK SHA-256 values: v3, core, m01, m02, m03')
    p.add_argument("--aapt2",type=pathlib.Path,required=True)
    p.add_argument("--serial",help="disposable Android 16 emulator, e.g. emulator-5554")
    p.add_argument("--inspect-only",action="store_true",help="check exact APK inputs without an emulator")
    args=p.parse_args()
    if not args.inspect_only and not args.serial:
        p.error("--serial is required for installation")
    expected=json.loads(args.expected.read_text())
    if not isinstance(expected,dict) or set(expected)!={"v3",*PACKAGE}:
        raise ValueError("Expected exactly the recorded digests of the five input APKs")
    with tempfile.TemporaryDirectory(prefix="v4-coexist-") as work:
        paths={role:checked_copy(getattr(args,role),pathlib.Path(work)/(role+".apk"),digest)
               for role,digest in expected.items()}
        identity={role:apk_identity(args.aapt2,apk) for role,apk in paths.items()}
        v3=identity["v3"][0]
        if not re.fullmatch(r"org\.glukopapa\.v3\.m00(?:\.[A-Za-z0-9_]+)*",v3):
            raise ValueError("This is not an accepted V3 package")
        if any(identity[role][0]!=pkg for role,pkg in PACKAGE.items()) or not all(x[1] for x in identity.values()):
            raise ValueError("Expected the launchable CORE, all three companions, and V3")
        print("PASS five pinned APK files with expected distinct package identities",flush=True)
        if not args.inspect_only:
            run(paths,identity,args.serial)


if __name__=="__main__":
    main()
