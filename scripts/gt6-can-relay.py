"""Test and restore the GT6 CAN relay checkbox using only the factory UI."""
import argparse
import json
import os
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('serial')
parser.add_argument('action', choices=['status', 'enable', 'restore'])
args = parser.parse_args()
os.environ['ANDROID_SERIAL'] = args.serial
src = Path(__file__).with_name('mode-menu.py')
exec(compile(src.read_text().split('action=sys.argv[1]')[0], str(src), 'exec'))

backup = src.resolve().parents[1] / '.local' / 'gt6-can-relay-before.json'
key = 'KSW_DATA_CAN_PROTOCOL_RELAY_MODE'
caption = 'Ретрансляция CAN-протокола'


def shell(command):
    return run('shell', command).decode().strip()


def state():
    data = shell('content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar'
                 ' | grep -E "keyname=(KSW_DATA_CAN_PROTOCOL_RELAY_MODE|KSW_CCC_IDRIVE_TYPE|KESAIWEI_SYS_USER_TIME_TYPE),"')
    values = dict(re.findall(r'keyname=(\w+), keyvalue=(\d+)', data))
    if len(values) != 3 or values[key] not in ('0', '1'):
        raise SystemExit('Incomplete GT6 settings')
    print(values, flush=True)
    return values


def open_relay():
    shell('am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.szchoiceway.settings/.MainActivity')
    for _ in range(13):
        time.sleep(.6)
        ui = nodes()
        if find(ui, factory):
            check = find(ui, factory, 'chkCanRelay')
            if check and find(ui, factory, 'viewCanRelay') and find(ui, factory, caption=caption):
                return ui
            if any(find(ui, factory, n) for n in ('chkUsbHost', 'chkScreenCast', 'chkWeather',
                                                  'chkDoubleBtTransmit', 'chkBootNavi', 'chkSendData')):
                swipe(1410, 645, 1410, 195)
            elif any(find(ui, factory, n) for n in ('chkQuickStart', 'chkHorn1', 'chkBackcar',
                                                    'chkExternalMicI2S', 'chkCarplaySoundMobile')):
                swipe(1410, 195, 1410, 645)
            elif find(ui, factory, 'tv', 'Функции'):
                tap(find(ui, factory, 'tv', 'Функции'))
            elif find(ui, factory, 'tv'):
                swipe(280, 190, 280, 670)
            else:
                raise SystemExit('Unknown factory screen')
        elif find(ui, settings, 'BtnNumOK'):
            pin = (backup.parent / 'gt6-car-factory-pin.txt').read_text().strip()
            if not re.fullmatch('[0-9]{4}', pin):
                raise SystemExit('Invalid local factory code')
            for digit in pin:
                tap(find(ui, settings, 'BtnNum' + digit))
            tap(find(ui, settings, 'BtnNumOK'))
        elif find(ui, settings, 'BtnFatSetting'):
            tap(find(ui, settings, 'BtnFatSetting'))
        elif find(ui, settings, 'id8_scroll_view'):
            swipe(1710, 470, 370, 470)
        else:
            raise SystemExit('Unexpected foreground screen')
    raise SystemExit('Relay control not found')


def inspect_relay(ui, values):
    check = find(ui, factory, 'chkCanRelay')
    row = find(ui, factory, 'viewCanRelay')
    if not check or not row or not find(ui, factory, caption=caption):
        raise SystemExit('Relay control not visible')
    print(caption, 'checked=' + check['checked'], row['bounds'], flush=True)
    # This firmware reverses the value for this checkbox.
    if check['checked'] != ('true' if values[key] == '0' else 'false'):
        raise SystemExit('UI differs from provider')
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', row['bounds']))
    if y2-y1 < 48 or x1 < 550 or row['clickable'] != 'true' or row['enabled'] != 'true':
        raise SystemExit('Relay row unavailable')
    return row


if shell('getprop ro.product.model') != 'GT6-CAR' or shell('getprop ro.build.display.id') != 'GT6-EAU-T16.00.050-userdebug-20260912.155629':
    raise SystemExit('Unexpected GT6 build')
before = state()
if args.action == 'status':
    sys.exit(0)
if args.action == 'enable':
    if before[key] != '1':
        raise SystemExit('Relay is already on')
    if not backup.exists():
        with backup.open('x') as out_file:
            json.dump(before, out_file, indent=2)
            out_file.write('\n')
    desired = '0'
else:
    desired = '1'
if json.loads(backup.read_text())[key] != '1':
    raise SystemExit('Expected an original unchecked state')
if desired == before[key]:
    raise SystemExit('Already restored')
ui = open_relay()
row = inspect_relay(ui, before)
if state() != before:
    raise SystemExit('Settings changed during navigation')
tap(inspect_relay(nodes(), before))
time.sleep(1)
after = state()
if after != dict(before, **{key: desired}):
    raise SystemExit('Unexpected settings after tap')
inspect_relay(nodes(), after)
print('Verified relay ' + args.action, flush=True)
shell('input keyevent KEYCODE_HOME')
time.sleep(.6)
print(shell('dumpsys window | grep mCurrentFocus'), flush=True)
