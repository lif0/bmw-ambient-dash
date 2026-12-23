from pathlib import Path
src=Path(__file__).with_name('mode-menu.py')
exec(compile(src.read_text().split('action=sys.argv[1]')[0],str(src),'exec'))
ns=nodes()
pkg='io.github.lif0.ambientdash'
assert any(n['package']==pkg and label(n)=='Автозапуск BMW Screen' for n in ns)
button=next(n for n in ns if n['package']==pkg and rid(n)=='button1' and label(n).casefold()=='включить')
tap(button)
result=run('shell','cmd','package','query-receivers','--components','-a','android.intent.action.BOOT_COMPLETED','-p',pkg).decode()
print(result)
assert pkg+'/.ShadeShortcut' in result
