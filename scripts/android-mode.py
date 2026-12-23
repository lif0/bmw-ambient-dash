import sys
import time
from pathlib import Path
src=Path(__file__).with_name('mode-menu.py')
exec(compile(src.read_text().split('action=sys.argv[1]')[0],str(src),'exec'))
action=sys.argv[1]
if action=='open':
    run('shell','am','start','-W','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',settings+'/.MainActivity')
elif action=='select':
    matches=[n for n in nodes() if n['package']==settings and (rid(n)==sys.argv[2] or label(n)==sys.argv[2])]
    assert len(matches)==1,[(rid(n),label(n)) for n in matches]
    tap(matches[0])
elif action=='swipe':
    swipe(*(int(i) for i in sys.argv[2:]))
elif action=='back':run('shell','input','keyevent','4')
time.sleep(.4)
for n in nodes():
    if n['package']==settings and (label(n) or n['clickable']=='true' or n['scrollable']=='true'):
        print(rid(n),label(n),n.get('checked'),n.get('selected'),n['bounds'])
