"""Only WORK technical preview, with the existing disposable local provider."""
import datetime as dt
import importlib.util
import pathlib
import re
import sys
import time
from xml.etree import ElementTree as ET
from zoneinfo import ZoneInfo

spec = importlib.util.spec_from_file_location("provider", pathlib.Path(__file__).with_name("xdrip-provider-probe.py"))
p = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p)
u = p.u
PREVIEW = "Показать одно показание xDrip"
INITIAL = "Проверка ещё не выполнена."
ACTIVITY = "WorkSourceStatusActivity"


def read_preview():
    until = time.monotonic() + 18
    while time.monotonic() < until:
        u.adb("shell", "rm", "-f", u.DUMP)
        u.adb("shell", "uiautomator", "dump", u.DUMP, check=False)
        try:
            root = ET.fromstring(u.adb("shell", "cat", u.DUMP, check=False))
        except ET.ParseError:
            continue
        for node in root.iter("node"):
            if node.get("package") == u.CORE:
                match = re.fullmatch(r"xDrip: 123\.5 mg/dL · (\d{2}\.\d{2} \d{2}:\d{2}:\d{2})\s+Только просмотр\. Не для расчёта доз\.",
                                     node.get("text", ""))
                if match:
                    return match.group(1)
    raise AssertionError("No original fixture value, unit, timestamp and view-only warning")


def wait_resumed(adb, accept, failure):
    until = time.monotonic() + 10
    last = []
    while time.monotonic() < until:
        info = adb("shell", "dumpsys", "activity", "activities")
        rows = re.findall(r"(?m)^\s*(?:topResumedActivity|mTopResumedActivity|mResumedActivity)\s*[:=]\s*ActivityRecord\{(\S+)\s+u\d+\s+([^ }\s]+)", info)
        last = list(dict.fromkeys(rows))
        if len(last) == 1 and accept(last[0]):
            return last[0]
        time.sleep(0.3)
    raise AssertionError(f"{failure}: resumed records {last!r}")


def wait_focus(adb, accept):
    until = time.monotonic() + 8
    focus = ""
    while time.monotonic() < until:
        # Full WM dump includes the display focus fields; the windows-only selector omits them.
        raw = adb("shell", "dumpsys", "window")
        candidates = re.findall(r"(?m)^\s*mCurrentFocus=(.*)$", raw)
        if not candidates:
            candidates = re.findall(r"(?m)^\s*mFocusedWindow=(.*)$", raw)
        focus = " | ".join(candidates)
        if any(accept(window) for window in candidates):
            return
        time.sleep(0.25)
    raise AssertionError("Unexpected Android window focus: " + focus)


def shade_cycle(adb, record, before):
    try:
        adb("shell", "cmd", "statusbar", "expand-notifications")
        wait_focus(adb, lambda x: "NotificationShade" in x or "com.android.systemui" in x)
        wait_resumed(adb, lambda row: row == record, "Shade paused or replaced the source Activity")
    finally:
        adb("shell", "cmd", "statusbar", "collapse")
    wait_focus(adb, lambda x: u.CORE in x and ACTIVITY in x)
    wait_resumed(adb, lambda row: row == record, "The original source Activity did not return")
    u.node(u.CORE, INITIAL)
    if "123.5" in adb("shell", "cat", u.DUMP) or p.traces() != before:
        raise AssertionError("Shade close retained a prior value or caused a reread")
    print("PASS notification shade hides the sample on focus loss without an automatic query", flush=True)


def near_expiry(adb, before):
    for label, visible in (("Проверить источник", "xDrip вернул недавнее показание. История не проверена."),
                           (PREVIEW, None)):
        start = time.monotonic()
        u.click(u.CORE, label)
        if visible is None:
            read_preview()
        else:
            u.node(u.CORE, visible)
        u.node(u.CORE, "Проверка устарела. Проверьте источник снова.")
        if time.monotonic() - start >= 19:
            raise AssertionError("Near-age-limit display used the old 20 second lifetime")
        if "123.5" in adb("shell", "cat", u.DUMP):
            raise AssertionError("Expired value is still visible")
        before += 1
        if p.traces() != before:
            raise AssertionError("Expiry changed the provider read count")
    print("PASS xDrip near-age-limit status and preview expire early, no reread", flush=True)


def source_loss(adb, before):
    # The caller has just installed only a fresh signed simulator in a throwaway emulator.
    pkey = p.SIM
    u.click(u.CORE, PREVIEW)
    read_preview()
    if p.traces() != before + 1:
        raise AssertionError("Initial preview did not read once")
    active = wait_resumed(adb, lambda row: row[1].endswith("." + ACTIVITY),
                          "Source screen not active")
    changed = adb("shell", "pm", "disable-user", "--user", "0", pkey)
    if "disabled-user" not in changed:
        raise AssertionError("Disposable provider did not disable: " + changed)
    wait_resumed(adb, lambda row: row == active, "Source screen changed on simulator loss")
    u.node(u.CORE, "Пакет xDrip изменился. Проверьте источник снова.")
    if "123.5" in adb("shell", "cat", u.DUMP) or p.traces() != before + 1:
        raise AssertionError("Package event kept the previous value or queried the provider")
    u.click(u.CORE, PREVIEW)
    u.node(u.CORE, "Провайдер xDrip не найден.")
    xml = adb("shell", "cat", u.DUMP)
    if "123.5" in xml or "123,5" in xml or p.traces() != before + 1:
        raise AssertionError("Lost source kept a visible sample or was queried")
    changed = adb("shell", "pm", "enable", "--user", "0", pkey)
    if "enabled" not in changed:
        raise AssertionError("Disposable provider did not re-enable: " + changed)
    u.node(u.CORE, "Пакет xDrip изменился. Проверьте источник снова.")
    if p.traces() != before + 1:
        raise AssertionError("Enabling the source caused an automatic read")
    u.click(u.CORE, PREVIEW)
    read_preview()
    if p.traces() != before + 2:
        raise AssertionError("Explicit preview after source return did not read exactly once")
    print("PASS package loss clears preview before a request, and source return requires explicit read", flush=True)


def clock_change(adb, before):
    original = adb("shell","getprop","persist.sys.timezone") or "UTC"
    auto = adb("shell","settings","get","global","auto_time")
    started = time.monotonic()
    epoch = int(adb("shell","date","+%s"))
    active = wait_resumed(adb, lambda row: row[1].endswith("." + ACTIVITY), "Source screen not active")
    try:
        adb("shell","settings","put","global","auto_time","0")
        for kind in ("timezone","wall clock"):
            u.click(u.CORE, PREVIEW)
            read_preview()
            before += 1
            if p.traces() != before:
                raise AssertionError("Explicit preview did not read once")
            if kind == "timezone":
                target = "Pacific/Kiritimati" if original != "Pacific/Kiritimati" else "Pacific/Honolulu"
                adb("shell","cmd","alarm","set-timezone",target)
                if adb("shell","getprop","persist.sys.timezone") != target:
                    raise AssertionError("Emulator timezone did not change")
            else:
                old = int(adb("shell","date","+%s"))
                adb("shell","cmd","alarm","set-time",str((old + 65) * 1000))
                if int(adb("shell","date","+%s")) - old < 60:
                    raise AssertionError("Emulator clock did not change")
            u.node(u.CORE,"Время устройства изменилось. Проверьте источник снова.")
            wait_resumed(adb, lambda row: row == active, "Clock change replaced the active screen")
            if "123.5" in adb("shell","cat",u.DUMP) or p.traces() != before:
                raise AssertionError("Clock change kept a prior value or reread the provider")
        print("PASS timezone and clock changes clear the disposable preview without a reread",flush=True)
    finally:
        adb("shell","cmd","alarm","set-time",str((epoch + int(time.monotonic()-started)) * 1000),check=False)
        adb("shell","cmd","alarm","set-timezone",original,check=False)
        if auto in ("0","1"):
            adb("shell","settings","put","global","auto_time",auto,check=False)
        else:
            adb("shell","settings","delete","global","auto_time",check=False)


def zone_preference(adb, before):
    original = adb("shell","getprop","persist.sys.timezone") or "UTC"
    target = "Pacific/Kiritimati"
    if target == original:
        target = "Pacific/Honolulu"
    adb("shell","cmd","alarm","set-timezone",target)
    try:
        if adb("shell","getprop","persist.sys.timezone") != target:
            raise AssertionError("Expected a non-UTC disposable test timezone")
        u.node(u.CORE,"Время: местное · ревизия 0")
        u.click(u.CORE,"Время: местное · ревизия 0")
        u.node(u.CORE,"Время: UTC · ревизия 1")
        if p.traces()!=before:
            raise AssertionError("Changing presentation queried the provider")
        lo=int(adb("shell","date","+%s"))
        u.click(u.CORE,PREVIEW)
        seen=read_preview()
        hi=int(adb("shell","date","+%s"))
        if seen not in {dt.datetime.fromtimestamp(s,dt.timezone.utc).strftime("%d.%m %H:%M:%S") for s in range(lo-2,hi+1)}:
            raise AssertionError("Saved UTC presentation did not apply")
        adb("shell","am","force-stop",u.CORE)
        u.launch(u.CORE_ACTIVITY)
        u.click(u.CORE,"Состояние источника xDrip")
        u.node(u.CORE,"Время: UTC · ревизия 1")
        u.node(u.CORE,INITIAL)
        if p.traces()!=before+1:
            raise AssertionError("Restart repeated a provider query")
        u.click(u.CORE,"Время: UTC · ревизия 1")
        u.node(u.CORE,"Время: местное · ревизия 2")
        if p.traces()!=before+1:
            raise AssertionError("Local selection queried the provider")
        print("PASS versioned display zone persists across process restart; UTC formatting; no automatic source read",flush=True)
    finally:
        adb("shell","cmd","alarm","set-timezone",original,check=False)


def check_legacy_sgv(adb):
    import http.server
    import json
    import threading
    requests=[]
    state={"mode":"fresh"}
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self,*args): pass
        def do_GET(self):
            requests.append(self.path)
            if self.path!="/sgv.json?count=1":
                self.send_error(404);return
            if state["mode"]=="redirect":
                self.send_response(302);self.send_header("Location","/must-not-follow");self.end_headers();return
            delta=1200 if state["mode"]=="stale" else 10
            stamp=state["live_stamp"] if state["mode"] in ("auto_live","auto_conflict") else (int(time.time())-delta)*1000
            iso=dt.datetime.fromtimestamp(stamp/1000,dt.timezone(dt.timedelta(hours=3))).strftime("%Y-%m-%dT%H:%M:%S.000%z")
            row={"sgv":122 if state["mode"]=="auto_conflict" else 121,"dateString":iso}
            if state["mode"] in ("fresh","mismatch"): row["date"]=stamp+(1000 if state["mode"]=="mismatch" else 0)
            if state["mode"]=="future": row={"sgv":121,"date":int((time.time()+60)*1000)}
            payload=[] if state["mode"]=="empty" else [row]
            data=json.dumps(payload).encode("ascii")
            self.send_response(200);self.send_header("Content-Type","application/json")
            self.send_header("Content-Length",str(len(data)));self.end_headers();self.wfile.write(data)
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Состояние источника xDrip")
    with http.server.ThreadingHTTPServer(("127.0.0.1",17580),Handler) as server:
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        adb("reverse","tcp:17580","tcp:17580")
        try:
            for mode,status in (
                ("fresh","Локальная веб-служба вернула свежую запись. Источник не подтверждён, в журнал не записано."),
                ("stale","Локальная веб-служба вернула старую запись. Источник не подтверждён."),
                ("empty","Локальная веб-служба ответила, но записей нет."),
                ("mismatch","Локальная веб-служба недоступна или ответ отклонён."),
                ("future","Ответ веб-службы не прошёл проверку формата или времени."),
                ("redirect","Локальная веб-служба недоступна или ответ отклонён."),
            ):
                state["mode"]=mode
                u.click(u.CORE,"Проверить веб-службу xDrip (V1/V2)");u.node(u.CORE,status)
            if requests!=["/sgv.json?count=1"]*6:
                raise AssertionError("Unexpected request, retry, or redirect")
            if "121 mg/dL" in adb("shell","cat",u.DUMP):
                raise AssertionError("Unverified loopback value leaked to the screen")
            state["live_stamp"]=(int(time.time())-10)*1000
            state["mode"]="auto_live"
            before=len(requests)
            u.click(u.CORE,"Включить просмотр как в V2")
            expect_rows=time.monotonic()+10
            while len(requests)<before+1 and time.monotonic()<expect_rows: time.sleep(.1)
            if len(requests)!=before+1 or requests[-1]!="/sgv.json?count=1":
                raise AssertionError("V2 viewing did not start with the local Web Service")
            deadline=time.monotonic()+12
            rendered=False
            while time.monotonic()<deadline and not rendered:
                adb("shell","rm","-f",u.DUMP,check=False)
                adb("shell","uiautomator","dump",u.DUMP,check=False)
                try:
                    nodes=ET.fromstring(adb("shell","cat",u.DUMP,check=False)).iter("node")
                    rendered=any(n.get("package")==u.CORE and
                        (n.get("text") or "").startswith("Веб-служба: 121 mg/dL · ") and
                        "Источник не подтверждён. Только просмотр, без записи или расчёта доз." in (n.get("text") or "")
                        for n in nodes)
                except ET.ParseError:
                    pass
            if not rendered: raise AssertionError("Legacy viewing omitted its source warning or original unit")
            state["mode"]="auto_conflict"
            u.node(u.CORE,"Несовпадающие показания с одинаковым временем. Просмотр отклонён.")
            u.click(u.CORE,"Остановить просмотр V2")
            u.node(u.CORE,"Проверка ещё не выполнена.")
            print("PASS CORE reads V1/V2 local SGV; fresh, stale, empty, conflicting/future time, redirect and opt-in V2 viewing",flush=True)
        finally:
            adb("reverse","--remove","tcp:17580",check=False)
            server.shutdown()
            thread.join(timeout=5)


def check_legacy_history(adb,out):
    import http.server
    import json
    import threading
    anchor=int((out/"v2-history-anchor-ms.txt").read_text())
    mode={"kind":"match"}
    paths=[]
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self,*args): pass
        def do_GET(self):
            paths.append(self.path)
            if self.path=="/sgv.json?count=1":
                data=json.dumps([{"date":(int(time.time())-2)*1000,"sgv":126}]).encode("ascii")
                self.send_response(200);self.send_header("Content-Length",str(len(data)));self.end_headers();self.wfile.write(data)
                return
            if self.path!="/sgv.json?count=288":
                self.send_error(404);return
            earlier={"date":anchor-60_000,"sgv":121}
            ref={"date":anchor,"sgv":124 if mode["kind"]=="mismatch" else 123}
            other={"date":anchor-60_000,"sgv":122} if mode["kind"]=="conflict" else earlier
            old={"date":anchor-5*3600_000,"sgv":128}
            body=json.dumps([ref,earlier,other,old]).encode("ascii")
            self.send_response(200);self.send_header("Content-Length",str(len(body)))
            self.end_headers();self.wfile.write(body)
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Состояние источника xDrip")
    with http.server.ThreadingHTTPServer(("127.0.0.1",17580),Handler) as server:
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        adb("reverse","tcp:17580","tcp:17580")
        try:
            u.click(u.CORE,"График отдельной веб-истории")
            u.node(u.CORE,"В отдельной веб-истории нет сохранённых точек за сутки.")
            for kind,status in (
                ("match","История совпала с опорой: 2. Источник истории не подтверждён, журнал не изменён."),
                ("mismatch","История не совпала с опорным показанием. Записи не приняты."),
                ("conflict","В истории разные значения с одинаковым временем. Записи не приняты."),
            ):
                mode["kind"]=kind
                u.click(u.CORE,"Проверить историю xDrip (V2)");u.node(u.CORE,status)
                if kind=="match":
                    u.click(u.CORE,"Сохранить отдельно, без журнала")
                    u.node(u.CORE,"Сохранено отдельно: 2, повторов: 0. Журнал не изменён.")
                    u.click(u.CORE,"Проверить историю xDrip (V2)");u.node(u.CORE,status)
                    u.click(u.CORE,"Сохранить отдельно, без журнала")
                    u.node(u.CORE,"Сохранено отдельно: 0, повторов: 2. Журнал не изменён.")
                    u.click(u.CORE,"График отдельной веб-истории")
                    u.node(u.CORE,"Неподтверждённая веб-история: 2 точек за сутки. Не для лечения.")
                    u.node(u.CORE,"График неподтверждённой веб-истории, мг/дл")
            u.click(u.CORE,"График отдельной веб-истории")
            u.click(u.CORE,"Период графика: 24 ч")
            u.node(u.CORE,"Неподтверждённая веб-история: 1 точек за 3 ч. Не для лечения.")
            u.click(u.CORE,"График неподтверждённой веб-истории, мг/дл")
            zone=ZoneInfo(adb("shell","getprop","persist.sys.timezone") or "UTC")
            time_label=dt.datetime.fromtimestamp((anchor-60_000)/1000,zone).strftime("%d.%m %H:%M:%S")
            expected="Точка веб-истории: 121 mg/dL · "+time_label
            deadline=time.monotonic()+10
            while time.monotonic()<deadline:
                adb("shell","rm","-f",u.DUMP,check=False)
                adb("shell","uiautomator","dump",u.DUMP,check=False)
                xml=adb("shell","cat",u.DUMP,check=False)
                if expected in xml and "Источник не подтверждён. Не для лечения." in xml:
                    break
            else:
                raise AssertionError("Selected archive point did not show its exact timestamp and source warning")
            print("PASS CGM chart tap shows the exact archived value and timestamp with an unverified-source warning",flush=True)
            u.click(u.CORE,"Период графика: 3 ч")
            u.node(u.CORE,"Неподтверждённая веб-история: 2 точек за 6 ч. Не для лечения.")
            u.click(u.CORE,"Период графика: 6 ч")
            u.node(u.CORE,"Неподтверждённая веб-история: 2 точек за сутки. Не для лечения.")
            if paths!=["/sgv.json?count=288"]*4: raise AssertionError("Graph period made an extra xDrip request")
            print("PASS archived CGM graph switches 24h / 3h / 6h with correct point counts and no new HTTP reads",flush=True)
            u.click(u.CORE,"Единицы просмотра: мг/дл")
            u.node(u.CORE,"Единицы просмотра: ммоль/л")
            u.click(u.CORE,"График отдельной веб-истории")
            u.node(u.CORE,"Неподтверждённая веб-история: 2 точек за сутки. Не для лечения.")
            u.node(u.CORE,"График неподтверждённой веб-истории, ммоль/л")
            u.click(u.CORE,"Включить просмотр как в V2")
            expect_text=time.monotonic()+12
            found=False
            while time.monotonic()<expect_text:
                adb("shell","rm","-f",u.DUMP,check=False);adb("shell","uiautomator","dump",u.DUMP,check=False)
                xml=adb("shell","cat",u.DUMP,check=False)
                if "Веб-служба: 7,0 ммоль/л" in xml and "Источник не подтверждён." in xml:
                    found=True;break
            if not found: raise AssertionError("Display-only conversion not visible in mmol/L")
            u.click(u.CORE,"Остановить просмотр V2")
            u.node(u.CORE,"Проверка ещё не выполнена.")
            adb("shell","am","force-stop",u.CORE)
            u.launch(u.CORE_ACTIVITY)
            u.click(u.CORE,"Состояние источника xDrip")
            u.node(u.CORE,"Единицы просмотра: ммоль/л")
            u.click(u.CORE,"График отдельной веб-истории")
            u.node(u.CORE,"График неподтверждённой веб-истории, ммоль/л")
            u.node(u.CORE,"Неподтверждённая веб-история: 2 точек за сутки. Не для лечения.")
            u.click(u.CORE,"Единицы просмотра: ммоль/л")
            u.click(u.CORE,"График отдельной веб-истории")
            u.node(u.CORE,"График неподтверждённой веб-истории, мг/дл")
            print("PASS CGM display units survive process death and archive raw values are unchanged",flush=True)
            print("PASS CGM view switches between original and converted units; archived raw point preserved",flush=True)
            print("PASS native V4 history inspection: exact APK anchor, count=288, unverified explicit archival and replay, mismatches and conflicts",flush=True)
        finally:
            adb("reverse","--remove","tcp:17580",check=False)
            server.shutdown();thread.join(timeout=5)


def check_legacy_kit(adb,out,entry):
    import http.server
    import json
    import threading
    anchor=int((out/"v2-history-anchor-ms.txt").read_text())
    calls=[]
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self,*args): pass
        def do_GET(self):
            calls.append(self.path)
            if self.path=="/sgv.json?count=1":
                rows=[{"date":int((time.time()-10)*1000),"sgv":121}]
            elif self.path=="/sgv.json?count=288":
                older={"date":anchor-60_000,"sgv":121}
                rows=[{"date":anchor,"sgv":123},older,older]
            else:
                self.send_error(404);return
            data=json.dumps(rows).encode("ascii")
            self.send_response(200);self.send_header("Content-Length",str(len(data)))
            self.end_headers();self.wfile.write(data)
    e=entry
    adb("shell","settings","put","secure","show_ime_with_hard_keyboard","0")
    u.click(u.CORE,"Создать локальный профиль")
    for label in ("Разрешить журнал","Разрешить предложения еды","Разрешить предложения инъекций"):
        e.tap("core",label)
    e.journal("Нет записей за этот день.")
    e.write_form("m02","FixtureKitMeal","5","Граммы");e.approve();e.receipt("m02")
    e.write_form("m03","FixtureKitInjection","1","Быстрый");e.approve();e.receipt("m03")
    e.journal("Показано записей: 2")
    before=p.traces()
    with http.server.ThreadingHTTPServer(("127.0.0.1",17580),Handler) as server:
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        adb("reverse","tcp:17580","tcp:17580")
        try:
            u.launch(u.CORE_ACTIVITY)
            u.click(u.CORE,"Состояние источника xDrip")
            u.click(u.CORE,"Проверить веб-службу xDrip (V1/V2)")
            u.node(u.CORE,"Локальная веб-служба вернула свежую запись. Источник не подтверждён, в журнал не записано.")
            if p.traces()!=before: raise AssertionError("Direct web check queried the provider")
            u.click(u.CORE,"Проверить историю xDrip (V2)")
            u.node(u.CORE,"История совпала с опорой: 1. Источник истории не подтверждён, журнал не изменён.")
            u.click(u.CORE,"Сохранить отдельно, без журнала")
            u.node(u.CORE,"Сохранено отдельно: 1, повторов: 0. Журнал не изменён.")
            if calls!=["/sgv.json?count=1","/sgv.json?count=288"] or p.traces()!=before+1:
                raise AssertionError("One web check and one anchored history request expected")
        finally:
            adb("reverse","--remove","tcp:17580",check=False);server.shutdown();thread.join(timeout=5)
    adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Состояние источника xDrip")
    u.click(u.CORE,"График отдельной веб-истории")
    u.node(u.CORE,"График неподтверждённой веб-истории, мг/дл")
    e.journal("Показано записей: 2")
    e.receipt("m02");e.receipt("m03")
    e.journal("Показано записей: 2")
    print("PASS one Android 16 kit: separate V2 SGV archive and graph, two native receipts, and exactly two journal facts after restart",flush=True)


def check_legacy_fallback(adb,out,unconfigured=False):
    import http.server
    import json
    import threading
    paths=[]
    mode={"stale":False}
    mode["fresh_time"]=(int((time.time()-10)*1000) if unconfigured
                        else int((out/"v2-history-anchor-ms.txt").read_text())-1000)
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self,*args): pass
        def do_GET(self):
            paths.append(self.path)
            if self.path!="/sgv.json?count=1":
                self.send_error(404);return
            time_ms=int((time.time()-1800)*1000) if mode["stale"] else mode["fresh_time"]
            body=json.dumps([{"date":time_ms,"sgv":121}]).encode("ascii")
            self.send_response(200);self.send_header("Content-Length",str(len(body)))
            self.end_headers();self.wfile.write(body)
    def wait_text(*needles,timeout=12):
        deadline=time.monotonic()+timeout
        while time.monotonic()<deadline:
            adb("shell","rm","-f",u.DUMP,check=False)
            adb("shell","uiautomator","dump",u.DUMP,check=False)
            try:
                nodes=ET.fromstring(adb("shell","cat",u.DUMP,check=False)).iter("node")
                if any(n.get("package")==u.CORE and all(x.casefold() in (n.get("text") or "").casefold() for x in needles) for n in nodes):
                    return
            except ET.ParseError: pass
        raise AssertionError("Missing browser source order or fallback result")
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Состояние источника xDrip")
    with http.server.ThreadingHTTPServer(("127.0.0.1",17580),Handler) as server:
        thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
        adb("reverse","tcp:17580","tcp:17580")
        try:
            before=p.traces()
            u.click(u.CORE,"Включить просмотр как в V2")
            wait_text("Веб-служба: 121 mg/dL","Источник не подтверждён")
            u.click(u.CORE,"Остановить просмотр V2")
            if p.traces()!=before or paths!=["/sgv.json?count=1"]:
                raise AssertionError("Preferred fresh source did not suppress fallback")
            mode["stale"]=True
            u.click(u.CORE,"Включить просмотр как в V2")
            if unconfigured:
                msg="Локальная веб-служба вернула старую запись. Источник не подтверждён."
                u.node(u.CORE,msg)
                if p.traces()!=before:
                    raise AssertionError("Unpinned local provider was contacted")
                u.click(u.CORE,"Остановить просмотр V2")
                u.click(u.CORE,"Проверить источник")
                u.node(u.CORE,"Источник не настроен. Чтение не выполнялось.")
                if paths!=["/sgv.json?count=1"]*2 or p.traces()!=before:
                    raise AssertionError("Unsigned fallback or unexpected web request")
                print("PASS ordinary unpinned CORE uses local Web Service but never the unpinned ContentProvider",flush=True)
                return
            wait_text("Веб-служба вернула старую запись","Запасной ContentProvider: xDrip вернул недавнее показание",
                      "123.5 mg/dL","Только просмотр, без записи или расчёта доз.")
            mode["stale"]=False
            u.node(u.CORE,"Получена более ранняя запись. Текущий просмотр не обновлён.")
            if "121 mg/dL" in adb("shell","cat",u.DUMP,check=False):
                raise AssertionError("An older web reading replaced the more recent provider reading")
            mode["fresh_time"]=int((time.time()-2)*1000)
            wait_text("Веб-служба: 121 mg/dL","Источник не подтверждён",timeout=22)
            u.click(u.CORE,"Остановить просмотр V2")
            u.node(u.CORE,"Проверка ещё не выполнена.")
            if p.traces()!=before+1 or paths!=["/sgv.json?count=1"]*4:
                raise AssertionError("V2 source-selection count differs")
            u.click(u.CORE,"Канал автопросмотра: авто (веб-служба → ContentProvider)")
            u.node(u.CORE,"Канал автопросмотра: только веб-служба")
            mode["stale"]=True
            u.click(u.CORE,"Включить просмотр как в V2")
            wait_text("Локальная веб-служба вернула старую запись")
            u.click(u.CORE,"Остановить просмотр V2")
            if p.traces()!=before+1 or paths!=["/sgv.json?count=1"]*5:
                raise AssertionError("Web-only mode fell back to the signed provider")
            u.click(u.CORE,"Канал автопросмотра: только веб-служба")
            u.node(u.CORE,"Канал автопросмотра: только ContentProvider")
            adb("shell","am","force-stop",u.CORE)
            u.launch(u.CORE_ACTIVITY)
            u.node(u.CORE,"Канал xDrip: только ContentProvider")
            if p.traces()!=before+1 or len(paths)!=5:
                raise AssertionError("Showing the configured route on the home screen read xDrip")
            u.click(u.CORE,"Состояние источника xDrip")
            u.node(u.CORE,"Канал автопросмотра: только ContentProvider")
            u.click(u.CORE,"Включить просмотр как в V2")
            wait_text("ContentProvider: xDrip вернул недавнее показание","123.5 mg/dL")
            u.click(u.CORE,"Остановить просмотр V2")
            if p.traces()!=before+2 or paths!=["/sgv.json?count=1"]*5:
                raise AssertionError("Provider-only mode contacted the Web Service")
            print("PASS persisted V2 source choice bypasses the non-selected route",flush=True)
            print("PASS V2 source order and continuity: newer pinned fallback, older web rejected, then newer web accepted",flush=True)
        finally:
            adb("reverse","--remove","tcp:17580",check=False);server.shutdown();thread.join(timeout=5)


def check_owner_notes(adb):
    def choose(label):
        row=u.node(u.CORE,label,True)
        coords=list(map(int,re.findall(r"[0-9]+",row.get("bounds",""))))
        if row.get("enabled")!="true" or len(coords)!=4 or coords[0]>=coords[2] or coords[1]>=coords[3]:
            raise AssertionError("Expected enabled choice row")
        x1,y1,x2,y2=coords
        adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
    label="УК, г/ЕД"
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Ручные настройки")
    u.node(u.CORE,"Ревизия 0. Только запись. Расчёты не используют эти данные.")
    u.node(u.CORE,"Срез учёта: факты 0 · поправки 0 · настройки 0. CGM в этот срез не входит.")
    u.click(u.CORE,"Болезнь и активность")
    u.node(u.CORE,"Отметки ещё не сохранялись.")
    u.node(u.CORE,"Только отметки. Расчёты и дозы не меняются.")
    u.click(u.CORE,"Болезнь: не указано")
    choose("Болезнь: есть")
    u.click(u.CORE,"Активность: не указана")
    choose("Активность: повышенная")
    u.click(u.CORE,"Отмена")
    u.click(u.CORE,"Болезнь и активность")
    u.node(u.CORE,"Болезнь: не указано")
    u.node(u.CORE,"Активность: не указана")
    u.click(u.CORE,"Болезнь: не указано")
    choose("Болезнь: есть")
    u.click(u.CORE,"Активность: не указана")
    choose("Активность: повышенная")
    u.click(u.CORE,"Готово")
    raw=u.node(u.CORE,label).get("text","")
    if raw not in ("",label):
        raise AssertionError("Unexpected default in manual note")
    u.click(u.CORE,label)
    adb("shell","input","text","1.25")
    adb("shell","input","keyevent","KEYCODE_BACK")
    u.click(u.CORE,"Сохранить")
    u.node(u.CORE,"Ревизия 1. Сохранено как запись, без расчётов.")
    u.node(u.CORE,"Срез изменился. Откройте экран снова для проверки версий.")
    adb("shell","am","force-stop",u.CORE)
    u.launch(u.CORE_ACTIVITY)
    u.click(u.CORE,"Ручные настройки")
    u.node(u.CORE,"Ревизия 1. Только запись. Расчёты не используют эти данные.")
    u.node(u.CORE,"Срез учёта: факты 0 · поправки 0 · настройки 1. CGM в этот срез не входит.")
    if u.node(u.CORE,label).get("text")!="1.25":
        raise AssertionError("Fixture note was not restored exactly")
    if u.node(u.CORE,"Цель, ммоль/л").get("text","") not in ("","Цель, ммоль/л"):
        raise AssertionError("An unspecified field was filled")
    u.click(u.CORE,"Болезнь и активность")
    u.node(u.CORE,"Болезнь: есть")
    u.node(u.CORE,"Активность: повышенная")
    u.click(u.CORE,"Отмена")
    print("PASS owner illness and activity context defaults to unspecified, cancel discards edits, save reopens after restart with one revision and no dose effects",flush=True)
    print("PASS CORE shows exact accounting versions, invalidates the captured cut after a note change, and reopens notes without CGM or calculation",flush=True)


def readonly_module_picker(adb,out,update=False):
    u.click(u.CORE,"Создать локальный профиль")
    u.click(u.CORE,"Модули V4 Lite")
    u.click(u.CORE,"Сверить APK модуля")
    u.node(u.CORE,"Проверка APK модуля. Установка здесь недоступна.")
    u.click(u.CORE,"Выбрать APK")
    wait_resumed(adb,lambda row:"documentsui" in row[1].lower(),"System file picker did not open")
    adb("shell","input","keyevent","KEYCODE_BACK")
    u.node(u.CORE,"Выбор отменён.")
    if adb("shell","pm","list","packages",u.M01):
        raise AssertionError("Read-only inspection installed a module")
    raw=adb("shell","cat",u.DUMP)
    if "Запросить установку" in raw:
        raise AssertionError("Read-only inspector exposed installation")
    spec=importlib.util.spec_from_file_location("documents_probe",pathlib.Path(__file__).with_name("backup-file-probe.py"))
    documents=importlib.util.module_from_spec(spec);spec.loader.exec_module(documents)
    candidates=[
        ("gp4-readonly-module-fixture.apk",out/"m01.apk","Файл подходит: M01, версия 1. Установка не запущена."),
        ("gp4-readonly-not-module.apk",out/"functional/core.apk","Файл не является допустимым рабочим модулем."),
    ]
    if update:
        if adb("shell","pm","list","packages",u.M01):
            raise RuntimeError("Refusing an already installed journal")
        candidates[0]=("gp4-readonly-current.apk",out/"m01.apk","Версия файла не новее установленной.")
        candidates.insert(1,("gp4-readonly-update.apk",out/"upgrade/m01.apk",
                    "Файл подходит: M01, версия 2. Установка не запущена."))
    paths=["/sdcard/Download/"+name for name,_,_ in candidates]
    if any(adb("shell","ls",path,check=False)==path for path in paths):
        raise RuntimeError("Refusing to overwrite a file")
    base_installed=False
    try:
        if update:
            if "Success" not in adb("install",str(out/"m01.apk")).splitlines():
                raise AssertionError("Disposable v1 baseline install failed")
            base_installed=True
        for (name,apk,message),path in zip(candidates,paths):
            adb("push",str(apk),path)
            u.click(u.CORE,"Выбрать APK")
            entry=documents.doc_find({name},seconds=7,optional=True)
            if entry is None:
                documents.downloads()
                entry=documents.doc_find({name})
            documents.tap(entry)
            u.node(u.CORE,message)
        if update:
            installed=set(re.findall(r"\bversionCode=(\d+)",adb("shell","dumpsys","package",u.M01)))
            if installed!={"1"}:
                raise AssertionError("Read-only inspector changed installed version")
        elif adb("shell","pm","list","packages",u.M01):
            raise AssertionError("Read-only inspector changed the installed package set")
        if "Запросить установку" in adb("shell","cat",u.DUMP):
            raise AssertionError("Read-only inspector exposed installation")
        detail=("signed update v2 accepted, installed v1 rejected and stays installed" if update
                else "signed module accepted, CORE archive rejected, nothing installed")
        print("PASS functional read-only manager: "+detail,flush=True)
    finally:
        adb("shell","rm","-f",*paths,check=False)
        if base_installed:
            adb("uninstall",u.M01,check=False)


def main(out, mode=None):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Disposable Android 16 only")
    if any(adb("shell", "pm", "list", "packages", name) for name in (u.CORE, p.SIM)):
        raise RuntimeError("Refusing installed CORE or xDrip")
    installed = []
    packages=[(u.CORE, "functional/core.apk"),(p.SIM, "sim-trusted.apk")]
    entry=None
    if mode=="--legacy-kit":
        spec=importlib.util.spec_from_file_location("kit_entry",pathlib.Path(__file__).with_name("entry-probe.py"))
        entry=importlib.util.module_from_spec(spec);spec.loader.exec_module(entry)
        extra=[(entry.PKGS[role],role+".apk") for role in ("m01","m02","m03")]
        if any(adb("shell","pm","list","packages",pkg) for pkg,_ in extra):
            raise RuntimeError("Refusing to replace an existing companion")
        packages.extend(extra)
    try:
        adb("shell", "input", "keyevent", "82")
        for pkg, file in packages:
            if "Success" not in adb("install", str(out / file)).splitlines():
                raise AssertionError("Fixture installation failed")
            installed.append(pkg)
        u.launch(u.CORE_ACTIVITY)
        if mode in ("--module-picker","--module-update"):
            readonly_module_picker(adb,out,update=mode=="--module-update")
            return
        if mode in ("--legacy-fallback","--legacy-unpinned"):
            check_legacy_fallback(adb,out,unconfigured=mode=="--legacy-unpinned")
            return
        if mode == "--legacy-kit":
            check_legacy_kit(adb,out,entry)
            return
        if mode == "--legacy-history":
            check_legacy_history(adb,out)
            return
        if mode == "--legacy-sgv":
            check_legacy_sgv(adb)
            return
        if mode == "--owner-notes":
            check_owner_notes(adb)
            return
        if mode == "--zone-preference":
            u.click(u.CORE, "Создать локальный профиль")
        u.click(u.CORE, "Состояние источника xDrip")
        u.node(u.CORE, INITIAL)
        before = p.traces()
        if mode == "--zone-preference":
            zone_preference(adb,before)
            return
        if mode == "--near-expiry":
            near_expiry(adb, before)
            return
        if mode == "--clock-change":
            clock_change(adb, before)
            return
        if mode == "--source-loss":
            source_loss(adb, before)
            return
        zone = ZoneInfo(adb("shell", "getprop", "persist.sys.timezone") or "UTC")
        lo = int(adb("shell", "date", "+%s"))
        u.click(u.CORE, PREVIEW)
        seen = read_preview()
        hi = int(adb("shell", "date", "+%s"))
        if seen not in {dt.datetime.fromtimestamp(s, zone).strftime("%d.%m %H:%M:%S") for s in range(lo - 2, hi + 1)}:
            raise AssertionError("Fixture display timestamp is outside query interval")
        if p.traces() != before + 1:
            raise AssertionError("Preview did not do exactly one read")
        record = wait_resumed(adb, lambda row: row[1].split("/", 1)[0] == u.CORE and
                              row[1].endswith("." + ACTIVITY), "Preview was not resumed before backgrounding")
        shade_cycle(adb, record, before + 1)
        u.click(u.CORE, PREVIEW)
        read_preview()
        if p.traces() != before + 2:
            raise AssertionError("Explicit preview after shade did not read exactly once")
        adb("shell", "am", "start", "-W", "-a", "android.settings.SETTINGS")
        wait_resumed(adb, lambda row: row[1].startswith("com.android.settings/"),
                     "Settings did not take foreground")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        wait_resumed(adb, lambda row: row == record, "The original preview Activity did not resume")
        u.node(u.CORE, INITIAL)
        if "123.5" in adb("shell", "cat", u.DUMP) or p.traces() != before + 2:
            raise AssertionError("Preview value survived background or provider reread")
        print("PASS one original-unit xDrip fixture preview; same Activity clears on background, no new read", flush=True)
    except (AssertionError, RuntimeError):
        print(adb("logcat","-d","-b","crash","-t","100",check=False),flush=True)
        raise
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    if sys.argv[2:] not in ([], ["--near-expiry"], ["--source-loss"], ["--clock-change"], ["--zone-preference"], ["--owner-notes"], ["--legacy-sgv"], ["--legacy-history"], ["--legacy-fallback"], ["--legacy-unpinned"], ["--legacy-kit"], ["--module-picker"], ["--module-update"]):
        raise SystemExit("Unrecognized preview probe mode")
    main(pathlib.Path(sys.argv[1]), next(iter(sys.argv[2:]), None))
