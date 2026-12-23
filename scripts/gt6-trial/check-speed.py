"""Summarize bounded speed trial and subsequent stops, reading only the existing buffer."""
import argparse
import os
from pathlib import Path
import runpy
from statistics import median

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("serial")
parser.add_argument("since", type=int, help="GT6 epoch seconds at install")
args = parser.parse_args()
trial = runpy.run_path(str(Path(__file__).with_name("run.py")),
                       init_globals={"adb": [os.environ.get("ADB", "adb"), "-s", args.serial, "shell"]})
shell = trial["shell"]
if shell("getprop ro.product.model") != "GT6-CAR":
    raise SystemExit("Unexpected model")
print("Recorder off, existing files", len(trial["state"]().splitlines()))
print(shell('dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -1'))
now = int(shell("date +%s"))
events = list(trial["packets"](args.since))
starts = [t for t,k,_ in events if k == "start"]
print("Since install", now - args.since, "s, starts",len(starts),
      "dash",sum(k == "dash" for t,k,b in events))
for i, start in enumerate(starts):
    end = starts[i+1] if i+1 < len(starts) else float("inf")
    group = [(t,k,b) for t,k,b in events if start<=t<end]
    stops = [t for t,k,b in group if k=="stop"]
    cutoff = stops[0] if stops else end
    raw = [(t,int.from_bytes(b[5:9],"big")) for t,k,b in group if k=="raw" and len(b)==21 and t<=cutoff]
    dsc = [t for t,id in raw if id==0x1a0]
    gaps = [round(1000*(b-a)) for a,b in zip(dsc,dsc[1:])]
    dash = [int.from_bytes(b[11:13],"big") for t,k,b in group if k=="dash" and len(b)==24 and t<cutoff]
    print("Start",start,"age",round(now-start,1),"s, stops after", [round(t-start,3) for t in stops],
          "wheels",sum(i==0xce for t,i in raw),"DSC",len(dsc),
          "interval ms median/max", (median(gaps),max(gaps)) if gaps else None,
          "dash packets",len(dash),"nonzero",sum(v>0 for v in dash),
          "raw >0.5s after backup",sum(k=="raw" and t>stops[-1]+.5 for t,k,b in group) if len(stops)>=2 else None,
          "dash after backup",sum(k=="dash" and t>stops[-1] for t,k,b in group) if len(stops)>=2 else None)
