"""Read-only Binder capability check on a disposable Android 16 emulator."""
import importlib.util
import os
import pathlib
import re
import subprocess
import sys
import queue
import threading
import time

root=pathlib.Path(sys.argv[1])
core="org.glukopapa.v4.lite.core"
m03="org.glukopapa.v4.lite.m03"
m02="org.glukopapa.v4.lite.m02"
m02_driver="org.glukopapa.v4.lite.test.inputdriver.mealcap"
driver="org.glukopapa.v4.lite.test.inputdriver"
def redact(text):
    return re.sub(r"\b[a-f0-9]{32}\b","[ephemeral]",text)

def adb(*args,check=True):
    result=subprocess.run(("adb",*args),check=False,stdout=subprocess.PIPE,
                          stderr=subprocess.STDOUT,text=True)
    if check and result.returncode:
        raise RuntimeError("ADB command failed ("+str(result.returncode)+"): "+redact(result.stdout[-600:]))
    return result.stdout
def result(component,key,*args):
    output=adb("shell","am","instrument","-w",*args,component)
    if not re.search(r"^INSTRUMENTATION_RESULT: "+key+r"=PASS\s*$",output,re.M):
        raise RuntimeError("Scope check failed: "+redact(output[-2000:]))
    print(component+": "+key+"=PASS",flush=True)
    pid=re.search(r"^INSTRUMENTATION_RESULT: cold_core_pid=([1-9][0-9]*)\s*$",output,re.M)
    if pid:print("New CORE PID rejected pre-replacement rehearsal: "+pid.group(1),flush=True)

if adb("shell","getprop","ro.kernel.qemu").strip()!="1" or adb("shell","getprop","ro.build.version.sdk").strip()!="36":
    raise RuntimeError("Only a disposable Android 16 emulator is allowed")
for pkg in (core,m02,m03,driver,m02_driver,"org.glukopapa.v4.lite.fixture.mealpicker"):
    if adb("shell","pm","path",pkg,check=False).startswith("package:"):
        raise RuntimeError("Refusing to touch a pre-existing package")
core_apk=root/"functional-bound/core.apk"
def fingerprint(apk):
    signer=subprocess.run((str(pathlib.Path(os.environ["ANDROID_SDK_ROOT"])/"build-tools/34.0.0/apksigner"),
        "verify","--print-certs",str(apk)),check=True,text=True,stdout=subprocess.PIPE).stdout
    certs=re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})$",signer,re.M)
    if len(certs)!=1:raise RuntimeError("Expected exactly one disposable signer")
    return certs[0]

meal=root/"functional-bound/m02.apk"
ordinary=root/"functional-unbound-control/m02.apk"
if fingerprint(meal)!=fingerprint(ordinary):
    raise RuntimeError("Ordinary negative control must reuse the exact M02 fixture signer")
for apk in (core_apk,meal,root/"functional-bound/m03.apk",root/"fixture-input-driver.apk",root/"fixture-capability-m02.apk",
            root/"functional-bound/fixture-meal-picker.apk"):
    if "Success" not in adb("install","-t",str(apk)).splitlines():
        raise RuntimeError("Disposable package did not install")
# Reuse only the normal UI driver to set up a genuinely fresh profile. No restore actions.
spec=importlib.util.spec_from_file_location("entry_ui",pathlib.Path(__file__).with_name("functional-bound-attempt-probe.py"))
entry=importlib.util.module_from_spec(spec)
spec.loader.exec_module(entry)
adb("shell","input","keyevent","82")
entry.u.launch(entry.e.ACTS["core"])
entry.e.tap("core","Создать локальный профиль")
entry.e.expect("core","Техническая схема журнала: 2")

baseline="org.glukopapa.v4.lite.fixture.mealpicker/org.glukopapa.v4.lite.working.FixtureMealPicker"
m02_component=m02_driver+"/org.glukopapa.v4.lite.test.inputdriver.CapabilityPeerProbe"
result(baseline,"capability_state","-e","fixture","GP4CAPBASELINE")
result(m02_component,"capability_transport","-e","core_pin",fingerprint(core_apk),"-e","fixture_mode","m02")
result(driver+"/.CapabilityPeerProbe","capability_transport","-e","core_pin",fingerprint(core_apk))
result(driver+"/.CapabilityPeerProbe\\$WrongPeer","capability_transport")
events=queue.Queue()
worker=subprocess.Popen(("adb","shell","am","instrument","-w","-e","fixture","GP4CAPPAIR",baseline),
                        stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,bufsize=1)
def collect():
    for line in worker.stdout:
        line=line.rstrip("\n")
        print(redact(line),flush=True)
        events.put(line)
    events.put(None)
threading.Thread(target=collect,daemon=True).start()
def expect(pattern):
    limit=time.monotonic()+45
    while time.monotonic()<limit:
        line=events.get(timeout=max(.01,limit-time.monotonic()))
        if line is None:raise RuntimeError("CORE coordinator stopped before "+pattern)
        match=re.fullmatch(pattern,line)
        if match:return match
    raise RuntimeError("No rehearsal phase: "+pattern)

try:
    token=expect(r"INSTRUMENTATION_STATUS: rehearsal=TOKEN:([a-f0-9]{32})").group(1)
    coordinator_pid=expect(r"INSTRUMENTATION_STATUS: rehearsal=PID:([1-9][0-9]*)").group(1)
    expect(r"INSTRUMENTATION_STATUS: rehearsal=WAITING_0")
    result(m02_component,"capability_transport","-e","core_pin",fingerprint(core_apk),
           "-e","fixture_mode","m02","-e","session",token)
    expect(r"INSTRUMENTATION_STATUS: rehearsal=WAITING_1")
    result(m02_component,"capability_transport","-e","core_pin",fingerprint(core_apk),
           "-e","fixture_mode","m02-duplicate","-e","session",token)
    wrong="0"*32 if token!="0"*32 else "1"*32
    result(driver+"/.CapabilityPeerProbe","capability_transport","-e","core_pin",fingerprint(core_apk),
           "-e","fixture_mode","stale","-e","session",wrong)
    result(driver+"/.CapabilityPeerProbe","capability_transport","-e","core_pin",fingerprint(core_apk),"-e","session",token)
    expect(r"INSTRUMENTATION_STATUS: rehearsal=READY_DRY_RUN")
    if adb("shell","pidof",core).strip()!=coordinator_pid:
        raise RuntimeError("Expected original coordinator alive before disabling peer")
    if "disabled-user" not in adb("shell","pm","disable-user","--user","0",m02):
        raise RuntimeError("Disposable M02 could not be disabled")
    expect(r"INSTRUMENTATION_STATUS: rehearsal=INVALID_SESSION")
    invalid_pid=expect(r"INSTRUMENTATION_STATUS: rehearsal=INVALID_PID:([1-9][0-9]*)").group(1)
    if invalid_pid!=coordinator_pid:raise RuntimeError("Invalidation must originate in the original CORE process")
    expect(r"INSTRUMENTATION_RESULT: capability_pair=PASS")
    if worker.wait(timeout=10)!=0:raise RuntimeError("Coordinator instrumentation did not finish")
finally:
    if worker.poll() is None:worker.terminate()

# Test package replacement and cold-token refusal separately from the same-process check.
if "enabled" not in adb("shell","pm","enable","--user","0",m02):
    raise RuntimeError("Disposable M02 could not be re-enabled")
def core_pid():
    return adb("shell",f"pidof {core} || test $? -eq 1").strip()

print("CORE PID before ordinary replacement: "+(core_pid() or "none"),flush=True)
if "Success" not in adb("install","-r",str(ordinary)).splitlines():
    raise RuntimeError("Disposable same-signer ordinary control did not install")
print("CORE PID after ordinary replacement: "+(core_pid() or "none"),flush=True)
adb("shell","am","force-stop",core)
if core_pid():raise RuntimeError("CORE did not stop before the old-session check")
result(baseline,"cold_old_session","-e","fixture","GP4CAPOLD","-e","old_session",token,"-e","old_pid",coordinator_pid)
result(m02_component,"capability_transport","-e","fixture_mode","ordinary-m02")
result(driver+"/.CapabilityPeerProbe","capability_transport","-e","core_pin",fingerprint(core_apk),
       "-e","fixture_mode","stale","-e","session",token)
result(baseline,"capability_state","-e","fixture","GP4CAPBASELINE")
print("PASS one role waiting, two roles one protected session ready dry run only, same-process disable invalidates; actual replacement plus cold reopen rejects old token; facts/grants unchanged")
