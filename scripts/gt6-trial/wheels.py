"""Compare existing BMW Screen CAN1 windows with nearby GT6 speeds in RAM only."""
import argparse
import os
from pathlib import Path
import runpy
from statistics import median, mean
from struct import unpack
import time

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("serial")
parser.add_argument("--seconds", type=int, default=120)
args = parser.parse_args()
trial = runpy.run_path(str(Path(__file__).with_name("run.py")),
                       init_globals={"adb": [os.environ.get("ADB", "adb"), "-s", args.serial, "shell"]})
shell = trial["shell"]
if shell("getprop ro.product.model") != "GT6-CAR":
    raise SystemExit("Unexpected model")
before = trial["state"]()
# 0x1A0 is a second CAN estimate, not a GPS or calibrated road speed.
# https://maseg535.github.io/E90-and-e8x-DBC-mega-merge-project/can_ids_reference.html
def dsc_speed(payload):
    raw = int.from_bytes(payload[:2], "little") & 4095
    return round(((raw ^ 2048) - 2048) * .103, 2)


start = time.monotonic()
seen = set()
pairs = []
while True:
    now = int(shell("date +%s"))
    events = list(trial["packets"](now - (240 if not seen else 55)))
    dash = [(t, int.from_bytes(b[11:13], "big")) for t, k, b in events if k == "dash" and len(b) == 24]
    print("Recent GT6", [s for t,s in dash if now-4 <= t][-5:],flush=True)
    for begin, kind, _ in events:
        if kind != "start" or begin in seen or now - begin < 4:
            continue
        stops = [t for t,k,_ in events if k == "stop" and begin < t < begin + 5]
        if not stops:
            continue
        seen.add(begin)
        signals = [(t, int.from_bytes(b[7:9],"big"), b[12:20]) for t,k,b in events
                   if k == "raw" and begin < t < stops[0] and len(b) == 21 and
                   b[5:7] == bytes(2) and b[9:12] == bytes([0,0,8])]
        wheels = [(t, unpack("<4H", body)) for t,i,body in signals if i == 0xce]
        dsc = [(t, dsc_speed(body)) for t,i,body in signals if i == 0x1a0]
        if not wheels:
            print("No wheel frames in window",flush=True)
            continue
        samples = []
        for t, raw in wheels:
            if not dash or not dsc:
                continue
            td, speed = min(dash, key=lambda x: abs(x[0]-t))
            ts, ref = min(dsc, key=lambda x: abs(x[0]-t))
            if abs(td-t) > 1.25 or abs(ts-t) > .15:
                continue
            values = [round(x*.0643699,1) for x in raw]
            samples.append((speed,ref,values,round(mean(raw),2),round(td-t,2)))
        if not any(any(raw) for _,raw in wheels):
            print("Stationary window, frames", len(wheels), "stops", len(stops),flush=True)
            continue
        print("Window age", round(now-begin), "s, frames", len(wheels), "stops", len(stops),
              "paired GT6 / DSC candidate / wheels / mean raw / GT6 dt",
              samples[::max(1,len(samples)//3)][:3], "last", samples[-1:] or None,flush=True)
        for speed,ref,values,m,dt in samples:
            if speed >= 8 and m > 0 and abs(dt) <= .6:
                pairs.append((speed,ref,values,m))
    if pairs:
        print("Moving pairs",len(pairs),"GT6/raw",round(median(v/m for v,_,_,m in pairs),6),
              "DSC/raw",round(median(s/m for _,s,_,m in pairs),6),
              "median abs difference to GT6",round(median(abs(mean(w)-v) for v,_,w,_ in pairs),2),
              "median abs difference to DSC",round(median(abs(mean(w)-s) for _,s,w,_ in pairs),2),flush=True)
    left = start + args.seconds - time.monotonic()
    if left <= 0:
        break
    time.sleep(min(left, 15))
print("Recorder off, files unchanged", before == trial["state"]())
