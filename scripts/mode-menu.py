from pathlib import Path
import os,re,sys,time,subprocess
import xml.etree.ElementTree as ET
base=Path('/tmp/ambient-android-dIGR6hZy/native/usr/lib')
env=dict(os.environ, LD_LIBRARY_PATH=f'{base}/aarch64-linux-gnu/android:{base}/aarch64-linux-gnu')
adb=[str(base/'android-sdk/platform-tools/adb'),'-s',os.environ['ANDROID_SERIAL']]
factory='com.szchoiceway.fatset'
settings='com.szchoiceway.settings'
out=Path(__file__).parent
def run(*args):
    return subprocess.check_output(adb+list(args),env=env,timeout=18)
def nodes():
    raw=run('exec-out','uiautomator','dump','/dev/tty')
    root=ET.fromstring(raw[raw.index(b'<?xml'):raw.index(b'</hierarchy>')+12])
    return [n.attrib for n in root.iter('node')]
def rid(n): return n['resource-id'].split('/')[-1]
def label(n): return n['text'] or n['content-desc']
def find(ns,pkg,key='',caption=''):
    return next((n for n in ns if n['package']==pkg and (not key or rid(n)==key) and (not caption or label(n)==caption)),None)
def tap(n):
    assert n and n['enabled']=='true'
    a,b,c,d=map(int,re.findall(r'\d+',n['bounds']))
    run('shell','input','tap',str((a+c)//2),str((b+d)//2))
def swipe(x,y,x2,y2):
    run('shell','input','swipe',str(x),str(y),str(x2),str(y2),'480')
def show(ns):
    for n in ns:
        if n['package'] in (factory,settings,'android') and (label(n) or n['clickable']=='true'):
            print(n['bounds'],rid(n),label(n),flush=True)
def enter():
    run('shell','am','start','-W','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',settings+'/.MainActivity')
    for _ in range(10):
        ns=nodes()
        if find(ns,factory):
            if find(ns,factory,'btnImportLogo'): return
            page=find(ns,factory,'btnPage3')
            if page: tap(page); return
            logo=find(ns,factory,caption='Логотип загрузки')
            if logo: tap(logo)
            elif find(ns,factory,'tv'): swipe(285,675,285,165)
            else: show(ns); raise RuntimeError('Unknown factory screen')
        elif find(ns,settings,'BtnNumOK'):
            pin=Path('.local/gt6-car-factory-pin.txt').read_text().strip()
            assert pin.isdigit() and len(pin)==4
            for digit in pin: tap(find(ns,settings,'BtnNum'+digit))
            tap(find(ns,settings,'BtnNumOK'))
        elif find(ns,settings,'BtnFatSetting'): tap(find(ns,settings,'BtnFatSetting'))
        elif find(ns,settings,'id8_scroll_view'): swipe(1710,470,370,470)
        else: raise RuntimeError('Unknown settings screen')
        time.sleep(.45)
    raise RuntimeError('Import page not found')
action=sys.argv[1]
if action=='open': enter()
elif action=='tap':
    n=find(nodes(),factory,sys.argv[2],sys.argv[3])
    tap(n)
    time.sleep(.45)
    (out/(sys.argv[2]+'.png')).write_bytes(run('exec-out','screencap','-p'))
show(nodes())
