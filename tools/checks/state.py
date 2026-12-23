"""An edit in progress must survive turning the phone, a theme change and Android closing the app in the background.
Usage: state.py <port> <token file> <serial> [recipe,trigger,step,pick,theme]   Run seed.py first."""
from ui import *
tall()
def has(*t): x=' | '.join(words(n) for n in [tree()]); return all(k in x for k in t),x
def ok(n,c): print('ok  ' if c[0] else 'FAIL',n,'' if c[0] else c[1][:300],flush=True)
def turn(): sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(2.5); sh('settings put system user_rotation 0'); time.sleep(2)
def kill():
    """Ends the process the way Android does when it needs the memory. "am kill" spares apps with a running service, so a debug build has to be ended from inside."""
    sh('input keyevent 3'); time.sleep(2.5); a=pid(); sh(f'run-as {P} kill -9 {a}'); time.sleep(2); b=pid(); sh(f'monkey -p {P} -c android.intent.category.LAUNCHER 1'); time.sleep(5)
    if a==b: print('FAIL the app was not ended, so the next line proves nothing',flush=True)
def both(n,*t): turn(); ok(n+', turned',has(*t)); kill(); ok(n+', killed',has(*t))
if on('recipe'): page('recipe/webhook'); tap('/hello'); typ('abc'); sh('input keyevent 111'); both('recipe form','abc')
if on('trigger'): sh('input keyevent 4'); page('flow/fnight',2); tap('Wi-Fi connected'); tap('Home'); typ('xyz'); both('trigger form','xyz')
if on('step'): sh('input keyevent 4'); page('task/tnight',2); tap('Notification'); both('step form','Charge the phone tonight','Title')
if on('pick'): sh('input keyevent 4'); page('task/tnight',2); tap('Add step'); both('action picker','Add a step')
if on('theme'): sh('input keyevent 4'); page('recipe/webhook'); tap('/hello'); typ('dark'); sh('cmd uimode night yes'); time.sleep(3); ok('form through dark mode',has('dark')); shot('st-dark'); sh('cmd uimode night no')
sh('settings put system accelerometer_rotation 1')
