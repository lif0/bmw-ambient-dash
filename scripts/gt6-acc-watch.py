"""Observe GT6 power events during a normal parked shutdown. No files or MCU commands."""
import argparse
import os
import re
import subprocess
import time

FLAGS = {
    "MCU sleep supported": "onCmdKSW0x00_0x12Event: supportSleep = true",
    "MCU sleep unsupported": "onCmdKSW0x00_0x12Event: supportSleep = false",
    "EventCenter ACC off": "ksw_m_b_acc_off true",
    "EventCenter ACC on": "ksw_m_b_acc_off false",
    "OS ACC off": "osAccOff: mAccLogo",
    "ZLink off": "sendAccState: bAccOn = false",
    "camera off": "send360Broadcast key = Power, value = off",
}
PACKET = re.compile(r"SerialPortData:\s+receiveData:\s+0xf2 0x00 0x11 0x02 0x05 0x0([01]) 0xe([67])\s*$")


def event(line):
    packet = PACKET.search(line)
    if packet and int(packet[1]) + int(packet[2]) == 7:
        return "MCU ACC on" if packet[1] == "1" else "MCU ACC off"
    for label, token in FLAGS.items():
        if token in line:
            return label
    return None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    args = parser.parse_args()
    adb = [os.environ.get("ADB", "adb"), "-s", args.serial, "shell"]

    def read(command):
        return subprocess.check_output(adb + [command], text=True, timeout=12).strip()

    if read("getprop ro.product.model") != "GT6-CAR" or read("getprop ro.build.display.id") != "GT6-EAU-T16.00.050-userdebug-20260912.155629":
        raise SystemExit("Unexpected model or build")
    flag = read("""content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar --projection keyvalue --where "keyname='KSW_COLLECT_CAN_DATA_SWITCH_INDEX'" """)
    if not re.fullmatch(r"Row: \d+\s+keyvalue=0", flag):
        raise SystemExit("Cannot verify recorder off")
    tags = "-s EventService:D AccManager:D ZJLinkManager:D CameraUtil:D SerialPortData:D"
    # Read previous power events only, separately from the fresh window.
    history = read("logcat -b main -d -v epoch " + tags +
                   " | grep -E 'supportSleep = |ksw_m_b_acc_off |osAccOff: mAccLogo|sendAccState: bAccOn|send360Broadcast key = Power|receiveData: 0xf2 0x00 0x11 0x02 0x05 ' | tail -30")
    print("Earlier events:", [label for label in map(event, history.splitlines()) if label], flush=True)
    # Start at the current second, with no polling, wake locks or file output.
    command = 'timeout 90 logcat -b main -v epoch -T "$(date +%s).000" ' + tags
    start = time.monotonic()
    received = 0
    with subprocess.Popen(adb + [command], stdout=subprocess.PIPE, text=True) as proc:
        print("Listening, recorder off", flush=True)
        for line in proc.stdout:
            if "SerialPortData: receiveData:" in line:
                received += 1
            label = event(line)
            if label:
                print(f"{time.monotonic() - start:.2f}s {label}", flush=True)
        print(f"Listener ended after {time.monotonic() - start:.2f}s, received={received}, adb result {proc.wait()}", flush=True)


if __name__ == "__main__":
    main()
