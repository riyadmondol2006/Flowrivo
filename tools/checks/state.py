"""An edit in progress must survive turning the phone, a theme change and Android closing the app in the background.
Usage: state.py <port> <token file> <serial> [recipe,trigger,step,pick,theme]   Run seed.py first."""
from ui import *
def has(*t): x=' | '.join(words(n) for n in [tree()]); return all(k in x for k in t),x
def tap(k,wait=1.0,nth=0):
    l=[n for n in tree().iter('node') if k in (n.get('text'),n.get('content-desc'))]
    if len(l)<=nth: print('  no',k); return False
    b=box(l[nth]); sh('input tap %d %d'%((b[0]+b[2])//2,(b[1]+b[3])//2)); time.sleep(wait); return True
def typ(s): sh('input text '+s); time.sleep(.6)
def ok(n,c): print('ok  ' if c[0] else 'FAIL',n,'' if c[0] else c[1][:300],flush=True)
def turn(): sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(2.5); sh('settings put system user_rotation 0'); time.sleep(2)
def kill(): sh('input keyevent 3'); time.sleep(1.5); a=pid(); sh(f'am kill {P}'); time.sleep(1); b=pid(); sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(4); return a,b
def both(n,*t): turn(); ok(n+', turned',has(*t)); print('  pids',kill()); ok(n+', killed',has(*t))
if on('recipe'): page('recipe/webhook'); tap('/hello'); typ('abc'); sh('input keyevent 111'); both('recipe form','abc')
if on('trigger'): page('flow/fnight',2); tap('Wi-Fi connected'); tap('Home'); typ('xyz'); both('trigger form','xyz')
if on('step'): page('task/tnight',2); tap('Notification'); both('step form','Charge the phone tonight','Title')
if on('pick'): page('task/tnight',2); tap('Add step'); tap('Search 4',.1); both('action picker','Add a step')
if on('theme'): page('recipe/webhook'); tap('/hello'); typ('dark'); sh('cmd uimode night yes'); time.sleep(3); ok('form through dark mode',has('dark')); shot('st-dark'); sh('cmd uimode night no')
sh('settings put system accelerometer_rotation 1')
