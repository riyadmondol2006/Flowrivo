"""Shared by the live checks. Usage of each: <check>.py <port> <token file> <serial> [names,…]. tools/device.sh <serial> setup PORT prints the first two."""
import sys,time,subprocess,json,re,os
HERE=os.path.dirname(os.path.abspath(__file__)); SHOTS=os.path.expanduser('~/.cache/flowrivo-build/shots'); TMP=os.path.expanduser('~/.cache/flowrivo-build/tmp'); os.makedirs(TMP,exist_ok=True)
sys.argv=[sys.argv[0],'-',sys.argv[1],sys.argv[2],sys.argv[3]]+sys.argv[4:]
exec(open(HERE+'/../device_test.py').read().split("if __name__")[0])
S=sys.argv[4]; A=['adb','-s',S]; P='com.riyadm.Flowrivo'; C='com.riyadm.flowrivo'
if S.startswith('emulator-') and not (subprocess.run(['adb','-s',S,'emu','avd','name'],capture_output=True,text=True).stdout or 'flowrivo').startswith('flowrivo'): sys.exit(S+" belongs to another project")
def sh(c):
    # On a busy computer adb loses the phone for a moment, and an empty answer looks like a finding.
    for i in range(4):
        r=subprocess.run(A+['shell',c],capture_output=True,text=True)
        if not re.match(r'(adb: |error: )',r.stderr): break
        time.sleep(1)
    return r.stdout.strip()
def emu(*c): return subprocess.run(A+['emu',*c],capture_output=True,text=True).stdout.strip()
def task(i,steps): api(f'/api/task/{i}','PUT',{'id':i,'name':i,'steps':[{'id':f'{i}{n}','type':t,'args':{k:str(v) for k,v in a.items()}} for n,(t,a) in enumerate(steps)]})
def flow(i,trig,enter=None,exit=None,mode='ALL',**k):
    r=api(f'/api/flow/{i}','PUT',{'id':i,'name':i,'enabled':True,'trigger':{'kind':'group','id':'g'+i,'mode':mode,'children':trig},'enterTaskId':enter,'exitTaskId':exit,**k}); assert 'error' not in r,r
leaf=lambda t,a={},**k:{'kind':'trigger','id':'l'+t.replace('.','')+str(abs(hash(str(a)))%999),'type':t,'args':a,**k}
var=lambda n: api('/api/variables').get(n)
def setv(**k): api('/api/variables','PUT',k)
def off(i):
    for f in api('/api/workspace')['flows']:
        if f['id']==i: f['enabled']=False; api(f'/api/flow/{i}','PUT',f)
PATIENCE=float(os.environ.get('PATIENCE','1'))
def expect(name,cond,wait=8):
    wait*=PATIENCE
    t=time.time()
    while time.time()-t<wait:
        try:
            if cond(): print('ok  ',name,f'({time.time()-t:.1f}s)',flush=True); return True
        except Exception as e: pass
        time.sleep(.4)
    print('FAIL',name,flush=True); return False
def never(name,cond,wait=4):
    t=time.time()
    while time.time()-t<wait:
        if cond(): print('FAIL',name,flush=True); return False
        time.sleep(.4)
    print('ok  ',name,flush=True); return True
def nodes():
    # A screen that keeps moving can't be read, and the old reading would still be lying there.
    x=sh('for i in 1 2 3 4; do rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml >/dev/null 2>&1; [ -s /sdcard/u.xml ] && break; sleep 1; done; cat /sdcard/u.xml'); return [dict(re.findall(r'([\w-]+)="([^"]*)"',n)) for n in re.findall(r'<node [^>]*>',x)]
def at(t):
    for a in nodes():
        if a.get('text')==t or a.get('content-desc','').startswith(t): x=list(map(int,re.findall(r'\d+',a['bounds']))); return (x[0]+x[2])//2,(x[1]+x[3])//2
sdk=int(next((v for v in (sh('getprop ro.build.version.sdk') or time.sleep(2) for _ in range(10)) if v),'') or sys.exit(S+" doesn't answer")); which=set(sys.argv[5].split(',')) if len(sys.argv)>5 else None
# With the screen off, opening a page waits for ever. A check that was cut short may have left it like that.
if S.startswith('emulator-'): sh('svc power stayon true; dumpsys battery reset; input keyevent 224; wm dismiss-keyguard')
def on(n): return which is None or n in which
def pid(): return sh(f'pidof {P}')
def back(wait=90):
    """Waits until the app answers again after it was killed, and opens it once more if Android gave up on it."""
    t=time.time()
    while time.time()-t<wait:
        if 'running' in api('/api/status',t=5): return True
        if not pid(): sh(f'am start -n {P}/{C}.ui.MainActivity')
        time.sleep(2)
    print('FAIL the app never came back',flush=True); return False
# For pages on the screen
def ok(n,c,more=''): print('ok  ' if c else 'FAIL',n,'' if c else str(more)[:400],flush=True); return c
def texts(): return [a.get('text') or a.get('content-desc') for a in nodes() if a.get('text') or a.get('content-desc')]
def tap(t,tries=6,exact=True):
    for i in range(tries):
        for a in nodes():
            x=a.get('text') or a.get('content-desc') or ''
            if x==t or not exact and t in x: b=list(map(int,re.findall(r'\d+',a['bounds']))); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.2); return True
        sh('input swipe 500 1400 500 700 300'); time.sleep(.8)
    return False
def typein(text):
    e=next((a for a in nodes() if 'EditText' in a.get('class','')),None)
    if e: b=list(map(int,re.findall(r'\d+',e['bounds']))); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); sh(f'input text {text}'); time.sleep(1)
    return bool(e)
def made(to):
    """Waits for the app that's being made on the phone and copies it here. Clear files/exports/*.apk first."""
    for i in range(60):
        l=[x for x in sh(f'run-as {P} ls files/exports').split() if x.endswith('.apk')]
        if l and 'Working' not in texts(): open(to,'wb').write(subprocess.run(A+['exec-out','run-as',P,'cat','files/exports/'+l[0]],capture_output=True).stdout); return to
        time.sleep(1.5)
    raise SystemExit('FAIL no app was made. On the page: '+str(texts()[:40]))
def locate():
    """Other checks may have switched location off."""
    sh('cmd location set-location-enabled true' if sdk>=30 else 'settings delete secure location_mode; settings put secure location_providers_allowed +gps; settings put secure location_providers_allowed +network')
def emulator_only():
    """These checks place calls, send texts and use root, none of which belongs on somebody's phone."""
    if not S.startswith('emulator-') : sys.exit(f'{S} is a real phone. This check only runs on an emulator')
