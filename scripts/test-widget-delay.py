import os
import subprocess
import time
from pathlib import Path
from PIL import Image, ImageChops, ImageStat

libs = '/tmp/ambient-android-dIGR6hZy/native/usr/lib'
env = dict(os.environ, LD_LIBRARY_PATH=libs+'/aarch64-linux-gnu/android:'+libs+'/aarch64-linux-gnu')
adb = [libs+'/android-sdk/platform-tools/adb','-s',os.environ['ANDROID_SERIAL']]
pkg = 'io.github.lif0.ambientdash'
folder = Path(__file__).parent
def sh(command):
    return subprocess.check_output(adb+['shell',command],env=env,timeout=30)
def photo(name):
    file=folder/('widget-'+name+'.png')
    file.write_bytes(subprocess.check_output(adb+['exec-out','screencap','-p'],env=env,timeout=20))
    return Image.open(file).convert('RGB')
def reopen():
    sh('am force-stop '+pkg+' && am start -W -n '+pkg+'/.ClockActivity')
    time.sleep(1.2)
def swipe(up):
    start,end=(530,260) if up else (260,530)
    for x in (480,1450):
        sh(f'input swipe {x} {start} {x} {end} 280')
def diff(a,b):
    return [round(sum(ImageStat.Stat(ImageChops.difference(a.crop(box),b.crop(box))).mean)/3,3)
            for box in ((140,80,850,630),(1010,70,1810,630))]
initial=photo('initial')
swipe(True)
time.sleep(.4)
changed=photo('changed')
reopen()
early=photo('early-reopen')
print('difference vs initial, changed then early reopen', diff(initial,changed),diff(initial,early),flush=True)
swipe(True)
time.sleep(5.8)
reopen()
late=photo('late-reopen')
print('difference after 5s vs saved, vs initial',diff(changed,late),diff(initial,late),flush=True)
swipe(False)
time.sleep(5.6)
reopen()
restored=photo('restored')
print('original selections restored',diff(initial,restored),flush=True)
