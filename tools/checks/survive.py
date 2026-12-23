"""What flows go through: being killed, an update in place, a crash loop, the clock moving, the engine switched off, and a restart of the phone.
Names: kill update off clock crash boot. Usage: survive.py <port> <token file> <serial> [names,…]. boot restarts the phone twice."""
from lib import *
emulator_only()
PORT=sys.argv[2]
def N(v): return int(var(v) or 0)
def same(name,got,want): print('ok  ' if got==want else 'FAIL',name,'' if got==want else f'got {got}, wanted {want}',flush=True)
bump=lambda v:[('var.add',{'name':v,'by':'1'})]
VARS=('Vin','Vout','Vev','Vst','Vbt','Vkeep','Vkx')
def counts(): g=api('/api/variables'); return {v:int(g.get(v) or 0) for v in VARS}
def engine(sec=30): return expect('     engine is running',lambda:api('/api/status').get('engine') is True and len(api('/api/status')['flows'])>=5,sec)
def setup():
    setv(**{v:'0' for v in VARS},Vs='1',Vk='1')
    for i,v in (('vin','Vin'),('vout','Vout'),('vev','Vev'),('vst','Vst'),('vbt','Vbt'),('vkeep','Vkeep'),('vkx','Vkx')): task(i,bump(v))
    flow('fvs',[leaf('var.is',{'name':'Vs','op':'EQ','value':'1'})],'vin','vout'); flow('fve',[leaf('sys.intent',{'action':'check.ALIVE'})],'vev'); flow('fvstart',[leaf('app.start')],'vst'); flow('fvboot',[leaf('sys.boot')],'vbt'); flow('fvk',[leaf('var.is',{'name':'Vk','op':'EQ','value':'1'},holdSec=3)],'vkeep','vkx'); time.sleep(6)
def alive(name,**more):
    """After [name]: the active flow is still active, ran nothing twice, and everything still fires."""
    global base; time.sleep(6); c=counts(); d={k:c[k]-base[k] for k in VARS if c[k]!=base[k]}; same(f'{name}: nothing runs twice',d,more); sh('am broadcast -a check.ALIVE'); time.sleep(1.5); same(f'{name}: flows still fire',counts()['Vev']-c['Vev'],1); base=counts()
setup(); base=counts(); same('to begin with',{k:base[k] for k in ('Vin','Vout','Vkeep')},{'Vin':1,'Vout':0,'Vkeep':1})
if on('kill'):
    for i in range(3):
        a=pid(); sh(f'run-as {P} kill -9 {a}'); time.sleep(1.5); expect('     back after a kill',lambda:pid() not in('',a),40); engine(); alive(f'killed {i+1}',Vst=1)
    # What ended while nobody was looking still gets its ending, once.
    setv(Vs='0'); time.sleep(1); same('ends as usual',counts()['Vout']-base['Vout'],1); setv(Vs='1'); time.sleep(1); base=counts()
if on('off'):
    task('goff',[('fl.engine',{'do':'off'})]); api('/api/run/goff','POST',{},3); time.sleep(2); same('switched off',(api('/api/status') or {}).get('engine',False),False)
    sh('am broadcast -a check.ALIVE'); time.sleep(1); same('nothing fires while off',counts()['Vev'],base['Vev']); setv(Vk='0'); task('gon',[('fl.engine',{'do':'restart'})]); 
    # Switching it back on is for the person, so press the switch on the home page.
    sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page home'); time.sleep(4); sh('input swipe 500 900 500 1900 200; input swipe 500 900 500 1900 200'); time.sleep(1); names=[a.get('text') or a.get('content-desc') for a in nodes() if a.get('text') or a.get('content-desc')]; p=next((at(t) for t in ('Turn on','Resume','Start','Turn flows on') if at(t)),None)
    if p: sh(f'input tap {p[0]} {p[1]}')
    else: print('     no switch found among',names[:20]); api('/api/run/gon','POST',{},3)
    engine(); time.sleep(4); c=counts(); same('a state that ended while off gets its ending',c['Vkx']-base['Vkx'],1); same('one that still holds is left alone',(c['Vin'],c['Vout']),(base['Vin'],base['Vout'])); setv(Vk='1'); time.sleep(5); base=counts()
if on('update'):
    a=pid(); r=subprocess.run(A+['install','-r','-g',HERE+'/../../app/build/outputs/apk/debug/app-debug.apk'],capture_output=True,text=True).stdout.strip(); print('     ',r); expect('     back after an update',lambda:pid() not in('',a),40); engine(); alive('updated in place',Vst=1)
if on('clock'):
    setv(Vat='0'); task('vat',[('var.add',{'name':'Vat','by':'1'}),('var.set',{'name':'Vatt','to':'%TIME'})]); flow('fvat',[leaf('time.at',{'at':'12:00'})],'vat'); time.sleep(3); real=time.time()
    sh('settings put global auto_time 0'); t=time.localtime(int(sh('date +%s'))); sh('su 0 date '+time.strftime('%m%d',t)+'1159'+time.strftime('%Y',t)+'.50'); time.sleep(3); print('     the phone says',sh('date +%H:%M:%S')); expect('a clock put forward still rings on time, once',lambda:N('Vat')==1,25); time.sleep(3)
    sh('su 0 date '+time.strftime('%m%d',t)+'1159'+time.strftime('%Y',t)+'.45'); expect('put back a minute, it rings again',lambda:N('Vat')==2,30); time.sleep(4); same('but only once',N('Vat'),2)
    sh(f'su 0 date @{int(time.time())}'); sh('settings put global auto_time 1'); off('fvat'); time.sleep(4); alive('clock put right')
if on('crash'):
    # Android's "keeps stopping" window would hold the crashed process until someone taps it.
    sh('settings put global hide_error_dialogs 1'); import atexit; atexit.register(lambda:sh('settings delete global hide_error_dialogs'))
    def close():
        # Android 8.1 shows that window all the same, and the process only ends once it's gone.
        p=(at('Close app') or at('Open app again')) if sdk<29 else None
        if p: sh(f'input tap {p[0]} {p[1]}'); time.sleep(2)
    for i in range(3):
        a=pid(); sh(f'am crash {P}'); time.sleep(4); close(); sh('am start -n '+f'{P}/{C}.ui.MainActivity'); expect(f'     back after crash {i+1}',lambda:pid() not in('',a),40); time.sleep(3)
    expect('three crashes in a row stop every flow',lambda:api('/api/status')['flows']=={},15); same('and say so','Safe' in sh('dumpsys notification --noredact | grep -i "android.title=.*safe"') or 'safe' in sh('dumpsys notification --noredact | grep -i "android.title="').lower() or 'paused' in sh('dumpsys notification --noredact').lower(),True)
    sh('am broadcast -a check.ALIVE'); time.sleep(1); same('nothing fires in safe mode',counts()['Vev'],base['Vev'])
    sh(f'am start -n {P}/{C}.ui.MainActivity --es page health'); time.sleep(3); t=[a.get('text') for a in nodes() if a.get('text')]; p=next((at(x) for x in t if x.lower() in ('resume flows','turn flows back on','leave safe mode','resume','start again','turn back on') ),None); print('     health page:',t[:14]) if not p else sh(f'input tap {p[0]} {p[1]}'); engine(); time.sleep(4); base['Vst']=counts()['Vst']; alive('out of safe mode')
if on('boot'):
    def boot(start):
        # The setting is written while the app is stopped, since only its page may change some of them.
        run('b',[['fl.setting',{'name':'startOnBoot','value':start}]]); time.sleep(2); subprocess.run(A+['reboot'],timeout=60); time.sleep(20)
        subprocess.run(['timeout','200',*A,'wait-for-device']); e=time.time()+200
        while time.time()<e and sh('getprop sys.boot_completed')!='1': time.sleep(2)
        subprocess.run(A+['forward',f'tcp:{PORT}','tcp:8765'],capture_output=True); sh('wm dismiss-keyguard')
    boot('true'); expect('     process is up',lambda:pid(),90); engine(60); expect('"Phone starts" fires, however late Android says so',lambda:counts()['Vbt']==base['Vbt']+1,150); alive('restarted',Vst=1,Vbt=1)
    boot('false'); time.sleep(45); r=api('/api/status',t=5); same('left alone when "Start when the phone starts" is off',r.get('engine',False),False); sh(f'am start -n {P}/{C}.ui.MainActivity'); engine(40); alive('opened by hand',Vst=1); run('b',[['fl.setting',{'name':'startOnBoot','value':'true'}]])
[off(i) for i in ('fvs','fve','fvstart','fvboot','fvk')]
