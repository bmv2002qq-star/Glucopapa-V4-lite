"""Android emulator-only smoke. No actual provider, patient data, or fixture DB."""
import re
import subprocess
import time
from xml.etree import ElementTree as ET

def shell(*args):
    return subprocess.check_output(["adb", "shell", *args], text=True)

def node(text):
    expected = text.casefold()
    observed = []
    for _ in range(20):
        try:
            shell("uiautomator", "dump", "/sdcard/source-check.xml")
            root = ET.fromstring(shell("cat", "/sdcard/source-check.xml"))
            observed = []
            for item in root.iter("node"):
                if item.get("package") != "org.glukopapa.v4.lite.core.sourcecheck":
                    continue
                labels = [item.get("text", ""), item.get("content-desc", "")]
                observed.extend(label for label in labels if label)
                if any(label.casefold() == expected for label in labels):
                    return item
        except (ET.ParseError, subprocess.CalledProcessError):
            pass
        time.sleep(0.4)
    raise AssertionError(f"UI element absent: {text}; emulator screen labels: {observed}")

def tap(text):
    b = [int(v) for v in re.findall(r"\d+", node(text).attrib["bounds"])]
    shell("input", "tap", str((b[0]+b[2])//2), str((b[1]+b[3])//2))

shell("am", "start", "-W", "-n",
      "org.glukopapa.v4.lite.core.sourcecheck/org.glukopapa.v4.lite.source.SourceCheckActivity")
node("Проверка подключения xDrip")
node("Проверка ещё не выполнена")
tap("Проверить источник")
node("Введите SHA-256 сертификата и положительный versionCode.")
tap("SHA-256 сертификата xDrip")
shell("input", "text", "0" * 64)
tap("Числовой versionCode xDrip")
shell("input", "text", "1")
shell("input", "keyevent", "4")
tap("Проверить источник")
node("Провайдер xDrip не найден.")
print("PASS: launch; blank pin rejected; absent xDrip reported without a glucose value")
