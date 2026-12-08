"""Synthetic transport only; the distributable APK itself contains no fixtures."""
import http.server
import importlib.util
import json
import pathlib
import sys
import threading
import time

spec=importlib.util.spec_from_file_location("ui",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
ui=importlib.util.module_from_spec(spec);spec.loader.exec_module(ui)
PKG="org.glukopapa.v4.lite.webphonecheck"
SEEN=[]
class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_GET(self):
        SEEN.append(self.path)
        if self.path!="/sgv.json?count=1":
            self.send_error(404);return
        data=json.dumps([{"sgv":111,"date":int((time.time()-10)*1000)}]).encode("ascii")
        self.send_response(200);self.send_header("Content-Length",str(len(data)))
        self.end_headers();self.wfile.write(data)

def main(folder):
    adb=ui.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    if adb("shell","pm","list","packages",PKG): raise RuntimeError("Refusing an existing diagnostic")
    adb("shell","input","keyevent","82")
    if "Success" not in adb("install",str(folder/"xDrip-V2-Phone-Check.apk")).splitlines():
        raise AssertionError("Diagnostic did not install normally")
    try:
        with http.server.ThreadingHTTPServer(("127.0.0.1",17580),Handler) as server:
            thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
            adb("reverse","tcp:17580","tcp:17580")
            try:
                ui.launch(PKG+"/.PhoneCheck")
                ui.click(PKG,"Проверить веб-службу")
                ui.node(PKG,"Локальная веб-служба вернула свежую запись.")
                if SEEN!=["/sgv.json?count=1"] or "111" in adb("shell","cat",ui.DUMP).split('text="'):
                    raise AssertionError("Unexpected network or screen output")
                if 'text="111' in adb("shell","cat",ui.DUMP): raise AssertionError("Value printed")
                print("PASS separately installable phone check: old V2 endpoint, exact status, no display of values",flush=True)
            finally:
                adb("reverse","--remove","tcp:17580",check=False);server.shutdown();thread.join(timeout=4)
    finally:
        adb("shell","rm","-f",ui.DUMP,check=False);adb("uninstall",PKG,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
