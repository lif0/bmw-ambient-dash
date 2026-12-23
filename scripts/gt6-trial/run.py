"""One bounded mirror trial, with a stop-only preflight and no telemetry files."""
import argparse
import os
import re
import subprocess
import time

TAG = re.compile(r'^\s*(\d+\.\d+)\s+.*?SerialPortData:\s+(sendData|receiveData): (.*)$')
PROVIDER = 'content://com.szchoiceway.eventcenter.SysVarProvider/SysVar'
OEM = '02d4e5dcb90fd20549a96c5bca729beb15e02b0e1d4e552c7c786107132cb95e'


def shell(cmd):
    return subprocess.check_output(adb + [cmd], text=True, timeout=20).strip()


def state():
    status = shell(f"""content query --uri {PROVIDER} --projection keyvalue --where "keyname='KSW_COLLECT_CAN_DATA_SWITCH_INDEX'" """)
    if not re.fullmatch(r'Row: \d+ keyvalue=0', status):
        raise SystemExit('Recorder off not confirmed')
    return shell("test -d /sdcard/mlog && find /sdcard/mlog -maxdepth 1 -name 'CANBus_Log*' -exec stat -c '%n %s %Y' {} \\; | sort")


def packets(since):
    raw = shell(f'logcat -b main -d -v epoch -T {since}.000 -s SerialPortData:D')
    for line in raw.splitlines():
        m = TAG.match(line)
        if not m or float(m[1]) < since:
            continue
        try:
            b = bytes(int(x, 16) for x in m[3].split())
        except ValueError:
            continue
        if len(b) < 6 or b[:2] != b'\xf2\0' or b[3] != len(b)-5 or sum(b[1:]) % 256 != 255:
            continue
        if m[2] == 'sendData':
            if b[2:5] == b'\x70\x03\x0f':
                yield float(m[1]), ('stop' if b[5:7] == bytes(2) else 'start' if b[5:7] == bytes([1,1]) else 'unexpected'), b
        elif b[2] == 0xa1 and b[4] in (0x19, 0x1d):
            yield float(m[1]), 'raw' if b[4] == 0x1d else 'dash', b


def run(mode):
    before = state()
    since = int(shell('date +%s'))
    report = shell('am instrument -w -e mode ' + mode + ' io.github.lif0.gt6trial/.Trial')
    print(report, flush=True)
    time.sleep(4 if mode == 'sample' else 1)
    events = list(packets(since))
    stops = [t for t,k,_ in events if k == 'stop']
    starts = [t for t,k,_ in events if k == 'start']
    raw = [t for t,k,_ in events if k == 'raw']
    clean = before == state()
    print('start_count', len(starts), 'stop_count', len(stops), 'CAN', len(raw),
          'recorder_off', True, 'files_unchanged', clean, flush=True)
    if mode == 'sample':
        last = stops[-1] if stops else since
        print('CAN after backup stop', sum(t > last for t in raw),
              'dashboard after backup stop', sum(k == 'dash' and t > last for t,k,_ in events))
        temps = [(b[12]-48, b[13]-48) for t,k,b in events if k == 'raw' and len(b) == 21
                 and b[5:12] == bytes.fromhex('00 00 01 d0 00 00 08') and max(b[12:14]) < 254]
        print('temperature frames', len(temps), 'last provisional (coolant, oil)', temps[-1:] or None)
    if (not clean or len(stops) != 2 or len(starts) != int(mode == 'sample')
            or any(k == 'unexpected' for _,k,_ in events) or 'guard_stop=true' not in report
            or 'primary_stop=true' not in report or ('result=' + mode + '_complete') not in report):
        raise SystemExit('Unconfirmed trial. Check stop and dashboard before proceeding.')
    if mode == 'stop' and raw:
        raise SystemExit('Unexpected raw traffic before trial')
    if mode == 'sample' and (starts[0] >= stops[0] or any(t > stops[-1] for t in raw)):
        raise SystemExit('Check if stream is still active')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial')
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument('--stop-only', action='store_true', help='Send only the two stop requests')
    modes.add_argument('--sample', action='store_true', help='After preflight, one 1.6 second CAN1 sample')
    args = parser.parse_args()
    adb = [os.environ.get('ADB', 'adb'), '-s', args.serial, 'shell']
    if (shell('getprop ro.product.model') != 'GT6-CAR'
            or shell('getprop ro.build.display.id') != 'GT6-EAU-T16.00.050-userdebug-20260912.155629'
            or shell('sha256sum /product/app/EventCenter/EventCenter.apk').split()[0] != OEM):
        raise SystemExit('Unverified GT6 build')
    run('stop')
    if args.sample:
        time.sleep(1.2)
        run('sample')
