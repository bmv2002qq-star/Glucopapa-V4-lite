"""Pinned official xDrip with no data, or its built-in mock source on an offline CI emulator."""
import hashlib
import importlib.util
import pathlib
import json
import os
import sqlite3
import time
import urllib.request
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

def publisher_mock(adb, history=False):
    # Never used on a phone or on an existing xDrip profile. No APK changes.
    if (os.environ.get("GITHUB_ACTIONS")!="true" or
            not re.fullmatch(r"emulator-\d{4,5}",adb("get-serialno")) or
            adb("shell","getprop","ro.boot.qemu")!="1" and adb("shell","getprop","ro.kernel.qemu")!="1" or
            adb("shell","getprop","ro.hardware")!="ranchu" or
            adb("shell","getprop","ro.build.version.sdk")!="36" or
            adb("shell","am","get-current-user")!="0"):
        raise RuntimeError("Official mock requires a disposable Android 16 CI emulator")
    adb("root")
    adb("wait-for-device")
    if adb("shell","id","-u")!="0":raise RuntimeError("Disposable emulator did not grant fixture access")
    adb("shell","cmd","connectivity","airplane-mode","enable")
    adb("shell","svc","wifi","disable")
    adb("shell","svc","power","stayon","true")
    if adb("shell","settings","get","global","airplane_mode_on")!="1":
        raise RuntimeError("Refusing synthetic xDrip startup without airplane mode")
    data_dir="/data/user/0/"+SOURCE
    db=data_dir+"/databases/DexDrip.db"
    pref=data_dir+"/shared_prefs/"+SOURCE+"_preferences.xml"
    adb("shell","am","start","-W","-n",SOURCE+"/.Home")
    until=time.monotonic()+25
    while time.monotonic()<until:
        if adb("shell","test -s "+db+" && echo present",check=False)=="present":break
        time.sleep(.5)
    else:raise AssertionError("Official publisher did not initialise its fresh DB")
    adb("shell","am","force-stop",SOURCE)
    owner=adb("shell","stat","-c","%u",data_dir)
    if not re.fullmatch(r"10\d{3}",owner):raise AssertionError("Unexpected owner of fresh xDrip install")
    with tempfile.TemporaryDirectory() as tmp:
        host=pathlib.Path(tmp)
        for suffix in ("","-wal"):
            if adb("shell","test -f "+db+suffix+" && echo present",check=False)=="present":
                adb("pull",db+suffix,str(host/("DexDrip.db"+suffix)))
        if not (host/"DexDrip.db").is_file():raise AssertionError("No blank DB captured")
        with sqlite3.connect(host/"DexDrip.db") as cx:
            if cx.execute("PRAGMA user_version").fetchone()[0]!=41:
                raise AssertionError("Unexpected official synthetic DB schema version")
            if cx.execute("SELECT count(*) FROM Sensors").fetchone()!=(0,) or cx.execute("SELECT count(*) FROM BgReadings").fetchone()!=(0,):
                raise AssertionError("Refusing anything except an empty official profile")
            model_start=(int(adb("shell","date","+%s"))-10_800)*1000
            cx.execute("INSERT INTO Sensors(started_at,stopped_at,latest_battery_level,uuid,sensor_location) VALUES(?,0,0,?,NULL)",
                       (model_start,"00000000-0000-4000-8000-000000000001"))
            cx.commit()
            cx.execute("PRAGMA wal_checkpoint(TRUNCATE)").fetchone()
            cx.execute("PRAGMA journal_mode=DELETE").fetchone()
        # Seed only the synthetic Sensor, never BgReadings. The official APK must generate those itself.
        (host/"prefs.xml").write_text(
            '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map>'
            '<boolean name="engineering_mode" value="true"/>'
            '<string name="dex_collection_method">Mock</string>'
            '<boolean name="fake_data_pre_calibrated" value="true"/>'
            '<int name="mock_data_source_interval_in_minutes" value="1"/>'
            '<boolean name="host_content_provider" value="true"/>'
            '<boolean name="content_provider_write" value="false"/>'
            '<boolean name="xdrip_webservice" value="true"/>'
            '<boolean name="xdrip_webservice_open" value="false"/>'
            '<boolean name="enable_crashlytics" value="false"/>'
            '</map>',encoding="utf-8")
        remote="/data/local/tmp/v4-official-xdrip-test-"
        try:
            adb("push",str(host/"DexDrip.db"),remote+"db")
            adb("push",str(host/"prefs.xml"),remote+"prefs")
            adb("shell","mkdir","-p",data_dir+"/shared_prefs")
            adb("shell","chown",owner+":"+owner,data_dir+"/shared_prefs")
            adb("shell","chmod","770",data_dir+"/shared_prefs")
            adb("shell","cat "+remote+"db > "+db)
            adb("shell","rm","-f",db+"-wal",db+"-shm")
            adb("shell","cat "+remote+"prefs > "+pref)
            adb("shell","chown",owner+":"+owner,pref)
            adb("shell","chmod","660",pref)
            adb("shell","restorecon","-R",data_dir+"/shared_prefs")
        finally:
            adb("shell","rm","-f",remote+"db",remote+"prefs",check=False)
    adb("shell","am","start","-W","-n",SOURCE+"/.Home")
    forwarded=adb("forward","tcp:0","tcp:17580")
    if not forwarded.isdecimal():raise AssertionError("Could not forward official loopback")
    required=2 if history else 1
    request_count=288 if history else 1
    url=f"http://127.0.0.1:{int(forwarded)}/sgv.json?count={request_count}"
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        until=time.monotonic()+(205 if history else 135)
        while time.monotonic()<until:
            try:
                with opener.open(url,timeout=2) as response:
                    rows=json.loads(response.read(65536))
                if (isinstance(rows,list) and required<=len(rows)<=request_count
                        and all(isinstance(row.get("sgv"),int) and isinstance(row.get("date"),int) for row in rows)
                        and len({row["date"] for row in rows})>=required
                        and 0<=time.time()*1000-rows[0]["date"]<=180_000):
                    if history:
                        print("PASS published xDrip generated distinct synthetic history rows on its own count=288 local service",flush=True)
                    else:
                        print("PASS published xDrip APK generated a recent synthetic row using its own closed loopback service",flush=True)
                    return
            except (OSError,ValueError,AttributeError):
                pass
            time.sleep(2)
        raise AssertionError("Built-in xDrip mock did not generate a usable row within the test window")
    finally:
        adb("forward","--remove","tcp:"+forwarded,check=False)

def verify_history(adb):
    u.click(u.CORE,"Проверить историю xDrip (V2)")
    deadline=time.monotonic()+15
    count=0
    while time.monotonic()<deadline:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("shell","uiautomator","dump",u.DUMP,check=False)
        screen=adb("shell","cat",u.DUMP,check=False)
        match=re.search(r"История совпала с опорой: ([1-9]\d*)\. Источник истории не подтверждён, журнал не изменён\.",screen)
        if match:
            count=int(match.group(1))
            break
        if "История не совпала с опорным показанием" in screen:
            raise AssertionError("Official xDrip history did not match its own ContentProvider anchor")
    if not 1<=count<=287:
        raise AssertionError("No nonempty unverified preview from the exact publisher APK")
    u.click(u.CORE,"Сохранить отдельно, без журнала")
    u.node(u.CORE,f"Сохранено отдельно: {count}, повторов: 0. Журнал не изменён.")
    u.click(u.CORE,"График отдельной веб-истории")
    u.node(u.CORE,f"Неподтверждённая веб-история: {count} точек за сутки. Не для лечения.")
    print("PASS CORE anchored official xDrip mock history and showed only the separately archived points",flush=True)

def main(folder,wrong_digest=False,mock=False,history=False):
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
        if mock:
            publisher_mock(adb,history)
            # Fixture setup needs root; UI and CORE verification must run as the ordinary shell.
            adb("unroot")
            adb("wait-for-device")
            if adb("shell","id","-u")!="2000":raise AssertionError("Expected ordinary Android shell after fixture setup")
            adb("shell","input","keyevent","82")
            adb("shell","input","keyevent","KEYCODE_HOME")
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Создать локальный профиль")
        u.click(u.CORE,"Разрешить журнал")
        u.click(u.CORE,"Состояние источника xDrip")
        adb("logcat","-c")  # Disposable emulator; only trace this request.
        u.click(u.CORE,"Проверить источник")
        outcome=("Установка xDrip не совпадает с проверенным APK. Чтение запрещено." if wrong_digest
          else "xDrip не вернул показание. Причина не подтверждена. История не проверена.")
        if mock:
            outcome="xDrip вернул недавнее показание. История не проверена."
        u.node(u.CORE,outcome)
        if mock:
            u.click(u.CORE,"Проверить веб-службу xDrip (V1/V2)")
            u.node(u.CORE,"Локальная веб-служба вернула свежую запись. Источник не подтверждён, в журнал не записано.")
        if history:verify_history(adb)

        if "mg/dL" in adb("shell","cat",u.DUMP):
            raise AssertionError("Empty source unexpectedly displayed a value")
        u.launch(u.M01_ACTIVITY)
        u.node(u.M01,"Нет записей за этот день.")
        audit=adb("logcat","-d","-s","GP4SourceProof:W","*:S",check=False)
        if wrong_digest:
            if any(marker not in audit for marker in ("metadata_matched","opened_base","digest_rejected")) or "query_start" in audit:
                raise AssertionError("Missing digest-specific refusal before the provider query")
            print("PASS publisher APK with matching release and signer is refused before any query when the approved APK digest differs",flush=True)
        elif mock:
            if any(m not in audit for m in ("metadata_matched","digest_matched","query_start")) or "query_null_cursor" in audit:
                raise AssertionError("Real xDrip provider did not complete the identity-pinned positive path")
            print("PASS functional CORE received mock data from the exact publisher xDrip over ContentProvider and V1/V2 HTTP; journal stayed empty",flush=True)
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
        if mock:
            windows=adb("shell","dumpsys","window",check=False)
            print("\n".join(line for line in windows.splitlines() if "mCurrentFocus" in line or "mFocusedApp" in line),flush=True)
            print(adb("logcat","-d","-b","crash","-t","60",check=False),flush=True)
            print(adb("shell","uiautomator","dump",u.DUMP,check=False),flush=True)
        raise
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        for pkg in reversed(installed):adb("uninstall",pkg,check=False)

if __name__=="__main__":
    if sys.argv[2:] not in ([],["--wrong-digest"],["--publisher-mock"],["--publisher-mock-history"]):
        raise SystemExit("Unknown xDrip evidence mode")
    history="--publisher-mock-history" in sys.argv[2:]
    main(pathlib.Path(sys.argv[1]),"--wrong-digest" in sys.argv[2:],"--publisher-mock" in sys.argv[2:] or history,history)
