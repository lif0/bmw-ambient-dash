"""Check status signal coverage in the existing GT6 memory buffer. No new capture."""
import argparse
from collections import Counter
import os
from pathlib import Path
import runpy

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("serial")
args = parser.parse_args()
trial = runpy.run_path(str(Path(__file__).with_name("run.py")),
                       init_globals={"adb": [os.environ.get("ADB", "adb"), "-s", args.serial, "shell"]})
shell = trial["shell"]
if shell("getprop ro.product.model") != "GT6-CAR":
    raise SystemExit("Unexpected model")
trial["state"]()
events = list(trial["packets"](int(shell("date +%s")) - 900))
groups = []
for t, kind, packet in events:
    if kind == "start":
        groups.append((t, {}))
    if kind != "raw" or not groups or t - groups[-1][0] > 2:
        continue
    ident = int.from_bytes(packet[5:9], "big")
    if ident in (0xce, 0x1a0, 0x330, 0x349, 0x381, 0x3b4, 0x1d0):
        groups[-1][1][ident] = packet[12:-1]
print("Windows", len(groups), "coverage", Counter(hex(key) for _, data in groups for key in data))
for t, data in groups[-10:]:
    speeds = [int.from_bytes(b[11:13], "big") for now, k, b in events if k == "dash" and abs(now-t) < 2]
    print("GT6 range", (min(speeds), max(speeds)) if speeds else None,
          {hex(i): v.hex() for i, v in data.items() if i != 0x1d0})
