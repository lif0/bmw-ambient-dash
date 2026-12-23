"""Choose the GT6 time source in the OEM menu and verify its persisted state."""
import argparse
import os
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('serial')
parser.add_argument('source', choices=['car', 'android', 'status'])
args = parser.parse_args()
os.environ['ANDROID_SERIAL'] = args.serial
src = Path(__file__).with_name('mode-menu.py')
exec(compile(src.read_text().split('action=sys.argv[1]')[0], str(src), 'exec'))


def shell(command):
    return run('shell', command).decode().strip()


def status():
    record = shell('content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar | grep KESAIWEI_SYS_USER_TIME_TYPE')
    print(record, flush=True)
    print(shell('date; getprop persist.sys.timezone; getprop persist.zxw.timezone; settings get global auto_time; settings get global auto_time_zone'), flush=True)
    return int(re.search(r'keyvalue=(\d+)', record).group(1))


if shell('getprop ro.product.model') != 'GT6-CAR':
    raise SystemExit('Wrong model')
initial = status()
if args.source == 'status':
    sys.exit(0)

value = int(args.source == 'android')
button = ['btnOriginalTime', 'btnAutoSync'][value]
shell('am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.szchoiceway.settings/.MainActivity')
for _ in range(6):
    time.sleep(.4)
    ui = nodes()
    target = find(ui, settings, button)
    if target:
        print('Selecting', button, target['bounds'], flush=True)
        if initial != value:
            tap(target)
            time.sleep(1)
        if status() != value:
            raise SystemExit('Selection not persisted')
        show(nodes())
        break
    action = find(ui, settings, 'btnSyc') or find(ui, settings, 'BtnDataTimer')
    if action:
        tap(action)
    elif find(ui, settings, 'id8_scroll_view'):
        swipe(1710, 470, 370, 470)
    else:
        show(ui)
        raise SystemExit('Time controls unavailable')
else:
    raise SystemExit('Could not open time source menu')
