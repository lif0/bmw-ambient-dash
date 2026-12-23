"""Read-only follow-up on an existing GT6 trial in the Android memory buffer."""
import argparse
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
print("Apps", shell("pm list packages io.github.lif0"))
metadata = trial["state"]()
print("Recorder off, existing CAN logs:", len(metadata.splitlines()))
events = list(trial["packets"](int(shell("date +%s")) - 240))
starts = [t for t,k,_ in events if k == "start"]
print("Sessions in buffer:", len(starts), "intervals (s):",
      [round(b-a, 1) for a,b in zip(starts, starts[1:])])
for n, begin in enumerate(starts):
    end = starts[n+1] if n + 1 < len(starts) else float("inf")
    group = [(t,k,b) for t,k,b in events if begin <= t < end]
    sent = [t for t,k,_ in group if k == "stop"]
    print("Session", n+1, "stops", len(sent), "temperature frames",
          sum(k == "raw" and b[5:12] == bytes.fromhex("00 00 01 d0 00 00 08") for _,k,b in group),
          "raw after guard", sum(k == "raw" and t > sent[-1] for t,k,_ in group) if len(sent) >= 2 else "pending")
if not starts:
    raise SystemExit("Start no longer in log buffer")
start = starts[-1]
stops = [t for t,k,_ in events if k == "stop" and t > start]
if len(stops) < 2:
    raise SystemExit("Both stops not visible in buffer")
first, backup = stops[:2]
times = [t for t,k,_ in events if k == "raw" and t >= start]
print("Stop offsets in ms:", round((first-start)*1000), round((backup-start)*1000))
if times:
    print("CAN count:", len(times), "first/last offsets in ms:",
          round((times[0]-start)*1000), round((times[-1]-start)*1000))
print("Raw after backup:", sum(t > backup for t in times))
print("Dashboard during:", sum(k == "dash" and start <= t < first for t,k,_ in events),
      "after backup:", sum(k == "dash" and t > backup for t,k,_ in events))
print("Level frames:", sum(k == "raw" and start <= t < backup and b[5:12] == bytes.fromhex("00 00 03 81 00 00 02")
                           for t,k,b in events))
