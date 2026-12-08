"""Official publisher APK, empty disposable Android 16. No CGM, data, or preferences are imported."""
import hashlib
import importlib.util
import pathlib
import re
import sys
import tempfile

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
SOURCE="com.eveningoutpost.dexdrip"
DIGEST="9554f1088f3bb8f2f4339ec7bf058e9b38b431e83621128999eb689fe99d661b"

def digest(path):
    with path.open("rb") as handle:
        return hashlib.file_digest(handle,"sha256").hexdigest()

def main(folder,wrong_digest=False):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Requires a disposable Android 16 emulator")
    if any(adb("shell","pm","list","packages",pkg) for pkg in (SOURCE,u.CORE,u.M01)):
        raise RuntimeError("Refusing an existing xDrip, CORE or journal")
    official=folder/"official-xdrip.apk"
    if digest(official)!=DIGEST:raise RuntimeError("Official artifact digest does not match")
    installed=[]
    try:
        adb("shell","input","keyevent","82")
        for pkg,apk in ((SOURCE,official),(u.CORE,folder/"functional/core.apk"),(u.M01,folder/"m01.apk")):
            if "Success" not in adb("install",str(apk)).splitlines():
                raise AssertionError("Android did not install the expected APK")
            installed.append(pkg)
        path=adb("shell","pm","path",SOURCE)
        m=re.fullmatch(r"package:(/data/app/[-A-Za-z0-9_./~=+]+/base\.apk)",path)
        if not m:raise AssertionError("Expected a single installed base APK")
        with tempfile.TemporaryDirectory() as tmp:
            base=pathlib.Path(tmp)/"base.apk"
            adb("pull",m.group(1),str(base))
            if digest(base)!=DIGEST:raise AssertionError("Installed bytes differ from the publisher's APK")
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал")
        u.click(u.CORE,"Состояние источника xDrip")
        adb("logcat","-c")  # Disposable emulator; only trace this request.
        u.click(u.CORE,"Проверить источник")
        outcome=("Установка xDrip не совпадает с проверенным APK. Чтение запрещено." if wrong_digest
          else "xDrip не вернул показание. Причина не подтверждена. История не проверена.")
        u.node(u.CORE,outcome)
        if "mg/dL" in adb("shell","cat",u.DUMP):
            raise AssertionError("Empty source unexpectedly displayed a value")
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01,"Нет записей за этот день.")
        audit=adb("logcat","-d","-s","GP4SourceProof:W","*:S",check=False)
        if wrong_digest:
            if any(marker not in audit for marker in ("metadata_matched","opened_base","digest_rejected")) or "query_start" in audit:
                raise AssertionError("Missing digest-specific refusal before the provider query")
            print("PASS publisher APK with matching release and signer is refused before any query when the approved APK digest differs",flush=True)
        else:
            expected=("metadata_matched","opened_base","digest_matched","query_start","query_null_cursor")
            if (any(marker not in audit for marker in expected)
                    or [audit.index(marker) for marker in expected]!=sorted(audit.index(marker) for marker in expected)
                    or any(bad in audit for bad in ("query_empty","query_exception_","digest_rejected"))):
                raise AssertionError("Expected the clean xDrip release to return its documented null response")
            print("PASS official xDrip APK: verified digest, documented null reply from guarded provider call, no journal write",flush=True)
    except Exception:
        trace=adb("logcat","-d","-s","GP4SourceProof:W","*:S",check=False)
        print(trace,flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    if sys.argv[2:] not in ([],["--wrong-digest"]):
        raise SystemExit("Unknown xDrip evidence mode")
    main(pathlib.Path(sys.argv[1]),bool(sys.argv[2:]))
