"""Exercise the standalone M06 input contract on a clean Android 16 emulator."""
import importlib.util
import pathlib
import sys

spec=importlib.util.spec_from_file_location("boot",pathlib.Path(__file__).resolve().parents[1]/"boot-probe.py")
u=importlib.util.module_from_spec(spec)
spec.loader.exec_module(u)
PKG="org.glukopapa.v4.lite.research.m06"
ACT=PKG+"/.FixtureCalcActivity"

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
        u.launch(ACT)
        u.node(PKG,"М06 · испытательный стенд")
        u.node(PKG,"Выберите синтетический сценарий.")
        u.node(PKG,"Это проверка входов, не расчёт. Не для лечения.")
        for button,status,reason,case in (
            ("Согласованные входы","Входы согласованы только в стенде.","Испытательное ядро не подключено. Числа нет.","MATCHED"),
            ("Проверить пропуск входов","Отказ: каждый из пяти входов обязателен.","Тарелка, CGM, настройки, COB и IOB. Нулём не заменяются.","MISSING_EACH"),
            ("Другая единица CGM","Набор отклонён.","Единицы не совпадают. Пересчёт не выполнялся.","WRONG_UNIT"),
            ("Другой снимок","Набор отклонён.","Входы относятся к разным снимкам.","DIFFERENT_SNAPSHOT"),
            ("Истёк срок входов","Снимок устарел.","Срок синтетического сценария истёк.","EXPIRED"),
            ("Неизвестные углеводы в порции","Недостаточно подтверждённых входов.",
             "Углеводы одной порции неизвестны. Частичная сумма не считается итогом.","MEAL_CARBS_UNKNOWN"),
            ("Устаревшее показание CGM","Недостаточно подтверждённых входов.",
             "Показание CGM слишком старое для этого испытания.","CGM_SAMPLE_STALE"),
        ):
            u.click(PKG,button)
            u.node(PKG,status)
            u.node(PKG,reason)
            u.node(PKG,"M06-INPUT-v3 · "+case+" · опорный снимок 4 · настройки 2")
        print("PASS standalone Android 16 M06 renders isolated fixture scenarios, including stale CGM, a partially unknown meal and independent omission of all five roles, and the associated versioned report without a numeric result",flush=True)
    finally:
        adb("shell","rm","-f",u.DUMP,check=False)
        adb("uninstall",PKG,check=False)

if __name__=="__main__":
    main(pathlib.Path(sys.argv[1]))
