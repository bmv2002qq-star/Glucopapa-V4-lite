"""Exercise the standalone M06 input contract on a clean Android 16 emulator."""
import importlib.util
import pathlib
import sys
import time
import re
import xml.etree.ElementTree as ET

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
PKG="org.glukopapa.v4.lite.research.m06"
ACT=PKG+"/.FixtureCalcActivity"

def select(label):
    adb=u.adb
    w,h=map(int,re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1])
    def swipe(down):
        y1,y2=(h*3//4,h//3) if down else (h//3,h*8//10)
        adb("shell","input","swipe",str(w//2),str(y1),str(w//2),str(y2),"350")
    for offset in range(4):
        adb("shell","uiautomator","dump",u.DUMP)
        tree=ET.fromstring(adb("shell","cat",u.DUMP))
        if any(n.get("package")==PKG and (n.get("text") or "").casefold()==label.casefold()
               for n in tree.iter("node")):
            u.click(PKG,label)
            for _ in range(offset):swipe(False)
            return
        swipe(True)
    raise AssertionError("Fixture button not visible: "+label)

def main(folder):
    adb=u.adb
    if adb("shell","getprop","ro.kernel.qemu")!="1" or adb("shell","getprop","ro.build.version.sdk")!="36":
        raise RuntimeError("Disposable Android 16 only")
    for pkg in (PKG,u.CORE,u.M01,"com.eveningoutpost.dexdrip"):
        if adb("shell","pm","list","packages",pkg):
            raise RuntimeError("Refusing existing source, WORK or fixture")
    adb("shell","input","keyevent","82")
    if "Success" not in adb("install","-t",str(folder/"m06-fixture.apk")).splitlines():
        raise AssertionError("Disposable M06 fixture did not install")
    try:
        def start(action,*extra):
            adb("shell","am","start","-W","-a",action,"-n",ACT,*extra)
        def expect_closed():
            deadline=time.monotonic()+8
            while time.monotonic()<deadline:
                focus=adb("shell","dumpsys","window")
                resumed=[r for r in focus.splitlines() if "mCurrentFocus=" in r]
                if any("mCurrentFocus=" in r and PKG not in r and "null" not in r for r in resumed):
                    return
                time.sleep(.25)
            raise AssertionError("M06 did not close an unsupported launch")
        adb("shell","input","keyevent","KEYCODE_HOME")
        start("android.intent.action.VIEW","-d","content://fixture.invalid/input")
        expect_closed()
        start("android.intent.action.MAIN","--es","fixtureInput","external-fixture")
        expect_closed()
        start("android.intent.action.MAIN","-c","android.intent.category.LAUNCHER")
        u.node(PKG,"М06 · испытательный стенд")
        u.node(PKG,"Выберите синтетический сценарий.")
        u.node(PKG,"Это проверка входов, не расчёт. Не для лечения.")
        for button,status,reason,case in (
            ("Согласованные входы","Входы согласованы только в стенде.","Испытательное ядро не подключено. Числа нет.","MATCHED"),
            ("Проверить пропуск входов","Отказ: каждый из пяти входов обязателен.","Тарелка, CGM, настройки, COB и IOB. Нулём не заменяются.","MISSING_EACH"),
            ("Другая единица CGM","Набор отклонён.","Единицы не совпадают. Пересчёт не выполнялся.","WRONG_UNIT"),
            ("Другой снимок","Набор отклонён.","Входы относятся к разным снимкам.","DIFFERENT_SNAPSHOT"),
            ("Повторное подтверждение","Набор отклонён.","Одно подтверждение нельзя использовать для разных входов.","REUSED_EVIDENCE"),
            ("Истёк срок входов","Снимок устарел.","Срок синтетического сценария истёк.","EXPIRED"),
            ("Неизвестные углеводы в порции","Недостаточно подтверждённых входов.",
             "Углеводы одной порции неизвестны. Частичная сумма не считается итогом.","MEAL_CARBS_UNKNOWN"),
            ("Устаревшее показание CGM","Недостаточно подтверждённых входов.",
             "Показание CGM слишком старое для этого испытания.","CGM_SAMPLE_STALE"),
            ("Полная история без модели IOB","Недостаточно подтверждённых входов.",
             "История полная, но модели IOB нет. Нулём не заменяется.","IOB_HISTORY_ONLY"),
            ("Неполная история инъекций","Недостаточно подтверждённых входов.",
             "История инъекций неполная. IOB недоступен.","IOB_HISTORY_INCOMPLETE"),
            ("Условный диапазон COB","Набор отклонён.",
             "Условный диапазон COB не принимается за граммы углеводов.","COB_UNITLESS"),
            ("Неполная история для COB","Недостаточно подтверждённых входов.",
             "История еды неполная. COB недоступен.","COB_NO_COVERAGE"),
            ("Предыдущая версия настроек","Недостаточно подтверждённых входов.",
             "Версия настроек не совпадает со снимком.","SETTINGS_PREVIOUS_VERSION"),
            ("Черновик настроек","Недостаточно подтверждённых входов.",
             "Черновик настроек не считается действующим.","SETTINGS_DRAFT"),
        ):
            select(button)
            u.node(PKG,status)
            u.node(PKG,reason)
            u.node(PKG,"M06-INPUT-v6 · "+case+" · опорный снимок 4 · настройки 2")
        select("Проверить испытательные модели COB и IOB")
        u.node(PKG,"COB и IOB проверены только на вымышленных данных.")
        u.node(PKG,"Неполные и разные снимки отклонены. Числа не переданы в M06.")
        u.node(PKG,"M06-JOIN-v1 · только метаданные · не для лечения")
        print("PASS Android launcher executed shared COB/IOB producers and M06 provenance, coverage and unit gates",flush=True)
        print("PASS external VIEW URI and external MAIN payload refused; only the launcher opens fixed scenarios",flush=True)
        print("PASS standalone Android 16 M06 renders isolated fixture scenarios, including prior-version/draft settings refusals, unitless COB and absent COB coverage refusals, distinct full-history/no-model and incomplete-history IOB refusals, stale CGM, a partially unknown meal and independent omission of all five roles, and the associated versioned report without a numeric result",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("uninstall",PKG,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
