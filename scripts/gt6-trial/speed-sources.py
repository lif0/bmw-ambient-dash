"""Count passive MCU sources outside existing mirror windows. No file output or device changes."""
import argparse
from collections import Counter, defaultdict
import os
from pathlib import Path
import runpy
from statistics import median

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("serial")
args = parser.parse_args()
trial = runpy.run_path(str(Path(__file__).with_name("run.py")),
                       init_globals={"adb": [os.environ.get("ADB", "adb"), "-s", args.serial, "shell"]})
shell = trial["shell"]
if shell("getprop ro.product.model") != "GT6-CAR":
    raise SystemExit("Unexpected model")
trial["state"]()
since = int(shell("date +%s")) - 900
lines = shell(f"logcat -b main -d -v epoch -T {since}.000 -s SerialPortData:D")
simultaneous = Counter()
speeds = []
windows = 0
groups = defaultdict(list)
last_start = float("-inf")
outside = Counter()
for line in lines.splitlines():
    m = trial["TAG"].match(line)
    if not m or float(m[1]) < since:
        continue
    t = float(m[1])
    try:
        b = bytes(int(x,16) for x in m[3].split())
    except ValueError:
        continue
    if len(b)<6 or b[:2]!=b'\xf2\0' or b[3]!=len(b)-5 or sum(b[1:])%256!=255:
        continue
    if m[2] == "sendData":
        if b[2:7] == bytes.fromhex("70 03 0f 01 01"):
            windows += 1
            last_start = t
        continue
    if t-last_start < 4:
        if b[2]==0xa1 and b[4]==0x1d and len(b)==21:
            simultaneous[int.from_bytes(b[5:9],"big")]+=1
        continue
    key = f"{b[2]:02x}/{b[4]:02x}" if b[2]==0xa1 else f"{b[2]:02x}"
    groups[key].append(t)
    if key=="a1/1d" and len(b)==21:
        outside[int.from_bytes(b[5:9],"big")]+=1
    if key=="a1/19" and len(b)==24:
        speeds.append((t,int.from_bytes(b[11:13],"big")))
print("Normal packets by type:", {k:len(v) for k,v in sorted(groups.items(),key=lambda i:-len(i[1]))[:24]})
print("Windows",windows,"CAN 0xCE and 0x1A0 inside",simultaneous[206],simultaneous[416],
      "outside",outside[206],outside[416])
gaps = [round(1000*(b-a)) for (a,x),(b,y) in zip(speeds,speeds[1:]) if x>3 and y>3 and 0<b-a<=2]
steps = Counter(abs(x-y) for (a,x),(b,y) in zip(speeds,speeds[1:]) if max(x,y)>3 and x!=y and 0<b-a<=2)
print("Moving packet intervals",len(gaps),"median ms",median(gaps) if gaps else None,"steps",steps.most_common(10))
print("Android speed setting",shell('''content query --uri content://com.szchoiceway.eventcenter.SysVarProvider/SysVar --projection keyvalue --where "keyname='KSW_SPEED_TYPE_SELECTION'"'''))
print("Speed-related broadcast names", shell("dumpsys activity broadcast-stats | grep -Eo '[a-zA-Z0-9._]+(CAN_SPEED|CAN_WHEEL|SPEED_EVT|CAR_CAN_INFO|ZXW_SENDBROADCAST8902MOD)[a-zA-Z0-9._]*' | sort -u"))
