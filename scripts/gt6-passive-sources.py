"""Look for GT6 vehicle data sources without launching UI or starting capture.

Run with an already connected adb serial. Only names and the recorder state
are displayed. A registered receiver does not establish that a sender exists.
"""
import argparse
import os
import re
import subprocess

BUILD = "GT6-EAU-T16.00.050-userdebug-20260912.155629"
PROVIDER = "content://com.szchoiceway.eventcenter.SysVarProvider/SysVar"
SWITCH = "KSW_COLLECT_CAN_DATA_SWITCH_INDEX"
SOURCES = r"canbus|canbox|automotive|vehicle|eventcenter|szchoiceway[.]can|[._]mcu|gateway|ksw_dashboard"
ACTIONS = r"MCU_CAR_CAN_INFO|CAR_CAN_DATA|ZXW_SENDBROADCAST8902MOD|ACTION_ACC_SLEEP_STATUS_EVT|ZXW_ACTION_RECEIVE_DIAGNOSIS_MESSAGE|[A-Z_]*(CANBUS|CAN_FRAME|RAW_CAN|CAN_RAW|CAN_DATA|OIL_TEMP|COOLANT)[A-Z_]*"


def names(label, output, pattern):
    if output is None:
        print(label, "unavailable")
        return
    matches = sorted({m[0].strip() for m in re.finditer(pattern, output, re.I | re.M)})
    print(label, ", ".join(matches) or "no matches")


def inspect(shell):
    if shell("getprop ro.product.model") != "GT6-CAR" or shell("getprop ro.build.display.id") != BUILD:
        raise SystemExit("Expected the verified GT6-CAR build")
    # Select a single setting. Do not fetch other settings or read any log files.
    state = shell(f'''content query --uri {PROVIDER} --projection keyvalue --where "keyname='{SWITCH}'"''')
    if not state or not re.fullmatch(r"Row: \d+\s+keyvalue=0", state):
        raise SystemExit("Could not confirm recorder is off. No changes made.")
    print("GT6-CAR recorder off")
    sleep = shell(f'''content query --uri {PROVIDER} --projection keyvalue --where "keyname='KSW_DATA_MCU_SUPPORT_SLEEP'"''')
    support = re.fullmatch(r"Row: \d+\s+keyvalue=(0|1|true|false)", sleep or "")
    acc = shell("getprop zxw.sys.data.acc_state")
    print("MCU sleep flag", support[1] if support else "unknown",
          "ACC property", acc if acc in ("0", "1", "true", "false") else "unknown")
    names("System packages", shell(f"pm list packages -s | grep -Ei '{SOURCES}'"),
          r"(?<=package:)[a-z0-9_.]+")
    names("Binder services", shell(f"service list | grep -Ei '{SOURCES}|[.]ICan|can_service'"),
          r"^\s*\d+\s+[a-z0-9_.:/-]+(?=:)")
    names("Vehicle HAL", shell("timeout 6 lshal -i | grep -Ei 'automotive|vehicle|canbus'"),
          r"[a-z0-9_.]+(?:automotive|vehicle|canbus)[a-z0-9_.@:/-]*")
    names("Provider owner", shell("dumpsys activity providers | grep -i -B 3 -A 3 'SysVarProvider'"),
          r"com[.](?:szchoiceway|choiceway)[.][a-z0-9_.]+")
    names("Vehicle keys", shell(f"content query --uri {PROVIDER} --projection keyname "
                                "| grep -Ei 'OIL|TEMP|COOLANT|WATER|CAN_DATA|CANBUS|CAN_RAW|JIYOU|SHUIWEN'"),
          r"(?<=keyname=)[a-z0-9_]+")
    # Print action names only, never intent extras, receivers' data or traces.
    for title, command in [("Registered or historical actions", "dumpsys activity broadcasts"),
                           ("Broadcast statistics", "dumpsys activity broadcast-stats")]:
        names(title, shell(f"{command} | grep -Eo '{ACTIONS}' | sort -u"), rf"^(?:{ACTIONS})$")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="Connected GT6-CAR adb serial")
    args = parser.parse_args()

    def shell(command):
        result = subprocess.run([os.environ.get("ADB", "adb"), "-s", args.serial, "shell", command],
                                capture_output=True, text=True, timeout=20)
        if result.stderr.strip() or "Permission Denial" in result.stdout:
            return None
        if result.returncode == 1 and "| grep " in command and not result.stdout:
            return ""  # grep found no matching lines
        if result.returncode:
            return None
        return result.stdout.strip()

    inspect(shell)


if __name__ == "__main__":
    main()
