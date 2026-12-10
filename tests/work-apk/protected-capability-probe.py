"""Read-only Binder capability check on a disposable Android 16 emulator."""
import os
import pathlib
import re
import subprocess
import sys

root=pathlib.Path(sys.argv[1])
core="org.glukopapa.v4.lite.core"
m03="org.glukopapa.v4.lite.m03"
driver="org.glukopapa.v4.lite.test.inputdriver"
def adb(*args,check=True):
    return subprocess.run(("adb",*args),check=check,stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT,text=True).stdout
def result(component,key,*args):
    output=adb("shell","am","instrument","-w",*args,component)
    if not re.search(r"^INSTRUMENTATION_RESULT: "+key+r"=PASS\s*$",output,re.M):
        raise RuntimeError("Scope check failed: "+output[-2000:])
    print(key+"=PASS",flush=True)

if adb("shell","getprop","ro.kernel.qemu").strip()!="1" or adb("shell","getprop","ro.build.version.sdk").strip()!="36":
    raise RuntimeError("Only a disposable Android 16 emulator is allowed")
for pkg in (core,m03,driver,"org.glukopapa.v4.lite.fixture.mealpicker"):
    if adb("shell","pm","path",pkg,check=False).startswith("package:"):
        raise RuntimeError("Refusing to touch a pre-existing package")
core_apk=root/"functional-bound/core.apk"
signer=subprocess.run((str(pathlib.Path(os.environ["ANDROID_SDK_ROOT"])/"build-tools/34.0.0/apksigner"),
    "verify","--print-certs",str(core_apk)),check=True,text=True,stdout=subprocess.PIPE).stdout
certs=re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})$",signer,re.M)
if len(certs)!=1:raise RuntimeError("Expected exactly one disposable CORE signer")
for apk in (core_apk,root/"functional-bound/m03.apk",root/"fixture-input-driver.apk",
            root/"functional-bound/fixture-meal-picker.apk"):
    if "Success" not in adb("install","-t",str(apk)).splitlines():
        raise RuntimeError("Disposable package did not install")
baseline="org.glukopapa.v4.lite.fixture.mealpicker/org.glukopapa.v4.lite.working.FixtureMealPicker"
result(baseline,"capability_state","-e","fixture","GP4CAPBASELINE")
result(driver+"/.CapabilityPeerProbe","capability_transport","-e","core_pin",certs[0])
result(driver+"/.CapabilityPeerProbe\\$WrongPeer","capability_transport")
result(baseline,"capability_state","-e","fixture","GP4CAPBASELINE")
print("PASS authenticated TEST transport only, wrong caller and stale generation/challenge denied; no facts or grants issued")
