"""One local unconfirmed M03 attempt survives process death; invented facts only."""
import importlib.util
import pathlib
import sys

spec = importlib.util.spec_from_file_location("entry", pathlib.Path(__file__).with_name("entry-probe.py"))
e = importlib.util.module_from_spec(spec)
spec.loader.exec_module(e)
u = e.ui


def scroll_to_summary():
    w,h=map(int,u.adb('shell','wm','size').split()[-1].split('x'))
    u.adb('shell','input','swipe',str(w//2),str(h*80//100),str(w//2),str(h*27//100),'350')


def summary():
    scroll_to_summary()
    return u.node(e.PKGS['m03'],'Сохранённая попытка').get('text','')


def main(out):
    adb = u.adb
    if adb("shell", "getprop", "ro.kernel.qemu") != "1" or adb("shell", "getprop", "ro.build.version.sdk") != "36":
        raise RuntimeError("Requires disposable Android 16")
    if any(adb("shell", "pm", "list", "packages", pkg) for pkg in e.PKGS.values()):
        raise RuntimeError("Refusing existing apps")
    installed = []
    try:
        adb("shell", "input", "keyevent", "82")
        adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
        for role in ("core", "m01", "m03"):
            if "Success" not in adb("install", str(out / (role + ".apk"))).splitlines():
                raise AssertionError("APK install failed")
            installed.append(e.PKGS[role])
        u.launch(u.CORE_ACTIVITY)
        for label in ("Создать локальный профиль", "Разрешить журнал", "Разрешить предложения инъекций"):
            e.tap("core", label)
        e.write_form('m03','FixtureLocalAttempt','0.5','Быстрый')
        before=summary()
        for line in ('Сохранённая попытка','Это локальная попытка. Подтверждение проверяйте по квитанции CORE.',
                     'Препарат: FixtureLocalAttempt','Тип: быстрый','Записанное количество: 0,5 ЕД'):
            if line not in before.splitlines():
                raise AssertionError(f'Missing synthetic attempt detail: {line}')
        from datetime import datetime
        stamp=next(line.removeprefix('Время факта: ') for line in before.splitlines() if line.startswith('Время факта: '))
        if datetime.fromisoformat(stamp).utcoffset() is None:
            raise AssertionError('Attempt timestamp is missing its offset')
        adb('shell','am','force-stop',e.PKGS['m03'])
        u.launch(e.ACTS['m03'])
        e.expect('m03','Есть незакрытая попытка. Сначала проверьте квитанцию CORE.')
        for label in ('Поле названия','Поле количества','Выбор единицы или типа','Сначала проверьте квитанцию'):
            if u.node(e.PKGS['m03'],label).get('enabled')!='false':
                raise AssertionError(f'Restored pending assumption changed: {label}')
        if summary()!=before:
            raise AssertionError('The synthetic attempt summary changed after process death')
        e.tap('m03','Закрыть попытку')
        e.tap('m03','Закрыть')
        e.expect('m03','Локальная попытка закрыта.')
        scroll_to_summary()
        adb('shell','rm','-f',u.DUMP)
        adb('shell','uiautomator','dump',u.DUMP)
        if 'Сохранённая попытка' in adb('shell','cat',u.DUMP):
            raise AssertionError('Closed local attempt summary remains visible')
        e.journal('Нет записей за этот день.')
        print('PASS M03 local attempt summary survives restart, remains read-only, disappears on close; journal empty',flush=True)
    finally:
        adb("shell", "rm", "-f", u.DUMP, check=False)
        for pkg in reversed(installed):
            adb("uninstall", pkg, check=False)


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
