import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

base = '/tmp/ambient-android-dIGR6hZy/native/usr/lib'
os.environ['LD_LIBRARY_PATH'] = base + '/aarch64-linux-gnu/android:' + base + '/aarch64-linux-gnu'
adb = [base + '/android-sdk/platform-tools/adb', '-s', os.environ['ANDROID_SERIAL'], 'shell']
def shell(*args):
    return subprocess.check_output(adb + list(args), text=True, timeout=12)

for attempt in range(14):
    shell('uiautomator', 'dump', '/data/local/tmp/bmw-time-ui.xml')
    tree = ET.fromstring(shell('cat', '/data/local/tmp/bmw-time-ui.xml'))
    nodes = tree.findall('.//node')
    if not any(node.get('text') == 'Разница с UTC' or node.get('content-desc') == 'Разница с UTC' for node in nodes):
        raise SystemExit('Left UTC selection screen')
    rows = [node for node in nodes if node.get('text','').startswith('GMT')]
    print([n.get('text') for n in rows], flush=True)
    for node in rows:
        if node.get('text') == 'GMT+03:00':
            x1,y1,x2,y2 = map(int,re.findall(r'\d+',node.get('bounds')))
            if y2-y1 > 18:
                shell('input','tap',str((x1+x2)//2),str((y1+y2)//2))
                time.sleep(0.35)
                print(shell('getprop','persist.sys.timezone'),shell('date'))
                raise SystemExit()
    shell('input','swipe','850','650','850','300','530')
    time.sleep(0.35)
raise SystemExit('Offset not found')
