"""Navigate to the speedometer only from a recognized BMW Screen page."""
import io
import os
import subprocess
import sys
import time
from PIL import Image

def adb(*args):
    return subprocess.check_output([os.environ.get("ADB", "adb"), "-s", sys.argv[1], *args], timeout=10)

def focused():
    line = adb("shell", "dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity' | head -1")
    if b'io.github.lif0.ambientdash/.ClockActivity' not in line:
        raise SystemExit("BMW Screen is not in front")

def page():
    focused()
    img = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("RGB")
    if img.size != (1920,720):
        raise SystemExit("Unexpected resolution")
    hits = [x for x in range(915,1006) if any(
        all(abs(v-a)<20 for v,a in zip(img.getpixel((x,y)),(237,190,147))) for y in range(692,700))]
    if not (16 <= len(hits) <= 22 or 26 <= len(hits) <= 32):
        raise SystemExit("Unrecognized page indicator")
    mid = sum(hits)/len(hits)
    for i,c in enumerate((940,960,980) if len(hits)>22 else (947,960,973)):
        if abs(mid-c)<2:
            return i
    raise SystemExit("Unknown page")

if adb("shell", "getprop ro.product.model").strip() != b"GT6-CAR":
    raise SystemExit("Not a GT6")
current = page()
print("Screen",current)
if current != 1:
    focused()
    a,b = (420,1490) if current == 2 else (1490,420)
    adb("shell", "input", "swipe", str(a),"620",str(b),"620","280")
    time.sleep(.8)
    print("New screen",page())
