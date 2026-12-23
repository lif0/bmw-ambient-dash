"""Install BMW Screen on a parked GT6 and check the bottom gesture and cold restart."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("serial")
parser.add_argument("action", choices=["install", "parked-install", "panel", "clock", "capture", "restart"])
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
folder = root / ".local"
folder.mkdir(exist_ok=True)
pkg = "io.github.lif0.ambientdash"
base = Path("/tmp/ambient-android-dIGR6hZy/native/usr/lib")
adb = shutil.which("adb")
if not adb:
    adb = str(base / "android-sdk/platform-tools/adb")
    os.environ["LD_LIBRARY_PATH"] = f"{base}/aarch64-linux-gnu/android:{base}/aarch64-linux-gnu"


def run(*cmd):
    return subprocess.check_output([adb, "-s", args.serial, *cmd], timeout=35)


def shell(command):
    return run("shell", command).decode().strip()


def capture(name):
    if pkg + "/.ClockActivity" not in shell("dumpsys window | grep mFocusedApp"):
        raise SystemExit("BMW Screen is not in front, stopping.")
    path = folder / ("gt6-" + name + ".png")
    path.write_bytes(run("exec-out", "screencap", "-p"))
    print(path, flush=True)


def restart():
    shell(f"am force-stop {pkg} && am start -W -n {pkg}/.ClockActivity")
    time.sleep(1.7)


def wait_for_park():
    # GT6 EventCenter CameraUtilLD.sendGearMessage maps 0/1/2/3 to P/N/D/R.
    deadline = time.monotonic() + 300
    parked_since = None
    previous = None
    while time.monotonic() < deadline:
        raw = shell('logcat -d -b main -v epoch -t 2000 -s MipiOriginalView:D EventService:D '
                    '| grep -E "setDashboardData speedData =|000 gearType =" | tail -50; date +%s')
        now = int(raw.splitlines()[-1])
        speeds = re.findall(r'^ *(\d+\.\d+).*speedData = (\d+),', raw, re.M)
        gears = re.findall(r'^ *(\d+\.\d+).*000 gearType = (\d+),', raw, re.M)
        if (speeds and gears and all(-1 < now - float(t) < 5
                                    for t, _ in (speeds[-1], gears[-1]))):
            status = (speeds[-1][1], gears[-1][1])
        else:
            status = None
        if status != previous:
            print("Speed and gear:", status, flush=True)
            previous = status
        # This GT6 can hold its final 1 km/h reading in P. For that case
        # require sustained park reports rather than a single low speed.
        if status in (("0", "0"), ("1", "0")):
            if parked_since is None:
                parked_since = time.monotonic()
            elif time.monotonic() - parked_since >= (20 if status[0] == "1" else 5):
                return
        else:
            parked_since = None
        time.sleep(3)
    raise SystemExit("No confirmed park signal. APK unchanged.")


if "GT6-CAR" != shell("getprop ro.product.model") or "1920x720" not in shell("wm size"):
    raise SystemExit("Expected GT6-CAR 1920x720")
if args.action == "parked-install":
    print(shell(f"dumpsys package {pkg} | grep versionName"), flush=True)
    wait_for_park()
elif args.action != "capture":
    last = shell("logcat -d -b main -s MipiOriginalView:D | grep 'setDashboardData speedData =' | tail -1")
    if last and "speedData = 0," not in last:
        raise SystemExit("Last GT6 speed was nonzero. Stopping.")
if args.action in ("install", "parked-install"):
    print(run("install", "-r", str(root / "build/BMW-Screen.apk")).decode(), flush=True)
    print(shell(f"dumpsys package {pkg} | grep versionName"))
    restart()
elif args.action == "restart":
    restart()
elif args.action in ("panel", "clock"):
    capture("before-" + args.action)
    coords = "1550 610 340 610" if args.action == "panel" else "340 610 1550 610"
    shell("input swipe " + coords + " 310")
    time.sleep(.6)
capture(args.action)
if args.action == "panel":
    time.sleep(5.5)
    restart()
    capture("panel-reopened")
print(shell("dumpsys activity broadcasts | grep -B 4 -A 9 'io.github.lif0.ambientdash/' | grep -F '8902MOD' | sed -n '1,2p'"))
print(shell("logcat -d -t 3500 | grep -E 'setDashboardData|BMW Screen:|AndroidRuntime: FATAL|chromium.*Uncaught' | tail -10"))
