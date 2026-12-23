"""How flows behave together. Names: groups shared priority limits restore ask edit doze sleep many. Usage: engine.py <port> <token file> <serial> [names,…]"""
from lib import *
emulator_only()
import threading
bump=lambda v:[('var.add',{'name':v,'by':'1'})]
def N(v): return int(var(v) or 0)
def grp(mode,*ch,id='x'): return {'kind':'group','id':id+mode+str(len(json.dumps(ch))),'mode':mode,'children':list(ch)}
def eq(n,v='1',i='',**k): return {'kind':'trigger','id':'e'+n+i,'type':'var.is','args':{'name':n,'op':'EQ','value':v},**k}
def ev(n,i=''): return {'kind':'trigger','id':'v'+n+i,'type':'var.changed','args':{'name':n}}
def same(name,got,want): print('ok  ' if got==want else 'FAIL',name,'' if got==want else f'got {got}, wanted {want}',flush=True); return got==want
def drop(*ids):
    for i in ids: off(i)
def status(i): return api('/api/status')['flows'].get(i,{})
def root(c): return sh('su 0 '+c)

if on('groups'):
    # Every way to combine three states, two groups deep, compared with working it out here.
    f={'ALL':all,'ANY':any,'ONE':lambda x:sum(x)==1,'NONE':lambda x:not any(x)}; T=[]
    for o in f:
        for i in f: T.append((o,i))
    for v in 'ABC': setv(**{'Ty'+v:'0'})
    for k,(o,i) in enumerate(T):
        setv(**{f'Tgi{k}':'0',f'Tgo{k}':'0'}); task(f'gi{k}',bump(f'Tgi{k}')); task(f'go{k}',bump(f'Tgo{k}')); flow(f'fg{k}',[eq('TyA'),grp(i,eq('TyB'),eq('TyC',invert=True))],f'gi{k}',f'go{k}',mode=o)
    time.sleep(3); was=[False]*len(T); ins=[0]*len(T); outs=[0]*len(T)
    for a,b,c in ((0,0,0),(1,0,0),(1,1,0),(1,1,1),(0,1,1),(0,0,1),(1,0,1),(0,1,0),(0,0,0)):
        # One change at a time, and each is a step of its own.
        for n,x in (('A',a),('B',b),('C',c)):
            if var('Ty'+n)==str(x) and (a,b,c)!=(0,0,0): continue
            setv(**{'Ty'+n:str(x)}); A_,B_,C_=(var('Ty'+m)=='1' for m in 'ABC')
            for k,(o,i) in enumerate(T):
                now=f[o]([A_,f[i]([B_,not C_])]); ins[k]+=now and not was[k]; outs[k]+=was[k] and not now; was[k]=now
            time.sleep(.5)
    time.sleep(1.5); g=api('/api/variables'); bad=[(T[k],'in',g[f'Tgi{k}'],ins[k],'out',g[f'Tgo{k}'],outs[k]) for k in range(len(T)) if (int(g[f'Tgi{k}']),int(g[f'Tgo{k}']))!=(ins[k],outs[k])]; same(f'{len(T)} nested groups, {sum(ins)} starts and {sum(outs)} ends',bad,[])
    drop(*[f'fg{k}' for k in range(len(T))])
if on('shared'):
    setv(Ts='0',**{f'Tsh{k}':'0' for k in range(6)})
    for k in range(6): task(f'sh{k}',bump(f'Tsh{k}')); flow(f'fsh{k}',[ev('Ts')],f'sh{k}')
    time.sleep(2.5); [(setv(Ts=str(i)),time.sleep(.2)) for i in range(1,6)]; time.sleep(1.5); same('six flows on one trigger, five times',[N(f'Tsh{k}') for k in range(6)],[5]*6)
    off('fsh0'); setv(Ts='99'); time.sleep(1.5); same('one switched off, the rest go on',[N(f'Tsh{k}') for k in range(6)],[5]+[6]*5); drop(*[f'fsh{k}' for k in range(6)])
if on('priority'):
    setv(Tp='0'); PR=(2,50,9,5,30)
    for p in PR: task(f'pr{p}',[('var.set',{'name':f'Tpr{p}','to':'%TIMEMS'})]); flow(f'fp{p}',[ev('Tp')],f'pr{p}',priority=p)
    time.sleep(2.5); res=[]
    for i in range(4): setv(Tp=str(i+1)); time.sleep(1.5); g=api('/api/variables'); res.append(sorted(PR,key=lambda p:int(g[f'Tpr{p}'])))
    same('higher priority starts first',res,[[50,30,9,5,2]]*4); drop(*[f'fp{p}' for p in PR])
if on('limits'):
    setv(Tl='0',Tc='0',Tm='0',Tmo='0',Tls='0'); task('cl',bump('Tc')); task('ml',bump('Tm')); task('mlo',bump('Tmo')); flow('fcool',[ev('Tl')],'cl',cooldownSec=4); flow('fmax',[eq('Tls')],'ml','mlo',maxRuns=2); time.sleep(2.5)
    for i in range(5): setv(Tl=str(i+1)); time.sleep(.25)
    time.sleep(1); same('rests for 4 s after a run',N('Tc'),1); time.sleep(4); setv(Tl='x'); time.sleep(1); same('and runs again after that',N('Tc'),2)
    for i in range(4): setv(Tls='1'); time.sleep(.8); setv(Tls='0'); time.sleep(.8)
    fl=[x for x in api('/api/workspace')['flows'] if x['id']=='fmax'][0]; same('at most 2 runs, each with its ending, then off',(N('Tm'),N('Tmo'),fl.get('enabled',True)),(2,2,False))
    fl['enabled']=True; api('/api/flow/fmax','PUT',fl); time.sleep(2.5); setv(Tls='1'); time.sleep(1); same('switched on again it gets a fresh count',N('Tm'),3); setv(Tls='0'); drop('fcool','fmax')
if on('restore'):
    sh(f'cmd notification allow_dnd {P}'); ST={0:'call',1:'system',2:'ring',3:'media',4:'alarm',5:'notification'}
    SET=['screen_brightness','screen_brightness_mode','screen_off_timeout','accelerometer_rotation','user_rotation']
    def look(): run('look',[['var.set',{'name':'Tlook','to':'%VOLC %VOLS %VOLR %VOLM %VOLA %VOLN %RINGER %INTERRUPT'}]]); return var('Tlook').split()+[sh(f'settings get system {k}') for k in SET]
    def put(ring,media,mode,dnd,br,auto,out,rot,ur): run('put',[['snd.dnd',{'mode':'all'}],['snd.mode',{'mode':'sound'}],['vol.ring',{'level':ring}],['vol.media',{'level':media}],['vol.alarm',{'level':media}],['vol.call',{'level':ring}],['snd.mode',{'mode':mode}],['snd.dnd',{'mode':dnd}]]); sh(f'settings put system screen_brightness_mode {auto}; settings put system screen_brightness {br}; settings put system screen_off_timeout {out}; settings put system accelerometer_rotation {rot}; settings put system user_rotation {ur}')
    A_=(3,4,'sound','all',90,0,60000,0,0); B_=(6,9,'vibrate','all',200,0,120000,1,0); C__=(2,7,'silent','priority',30,1,30000,0,0)
    names=[]
    for n,x,y in (('sound to vibrate',A_,B_),('vibrate to sound',B_,A_),('sound to silent',A_,C__),('silent to sound',C__,A_),('silent to vibrate',C__,B_)):
        if 'vibrate' in n and run('v',[['snd.mode',{'mode':'vibrate'}]]).get('status')!='DONE': print('n/a ',n,'(this phone has no vibrator)'); continue
        put(*x); time.sleep(1); before=look(); setv(Tr='0')
        r=y; task('rs',[('snd.dnd',{'mode':'all'}),('snd.mode',{'mode':'sound'}),('vol.ring',{'level':r[0]}),('vol.media',{'level':r[1]}),('vol.alarm',{'level':r[1]}),('vol.call',{'level':r[0]}),('snd.mode',{'mode':r[2]}),('snd.dnd',{'mode':r[3]}),('disp.brightness',{'level':r[4]}),('disp.auto',{'set':'on' if r[5] else 'off'}),('disp.timeout',{'s':r[6]//1000,'m':0}),('disp.rotate',{'set':'on' if r[7] else 'off'}),('var.set',{'name':'Tr2','to':n})])
        flow('frs',[eq('Tr')],'rs',restoreOnExit=True); time.sleep(2.2); setv(Tr='1'); ok=expect('task ran',lambda:var('Tr2')==n,8) or print('     because',[(x.get('taskName'),x.get('message')) for x in api('/api/runs')[:2]]); time.sleep(.6); mid=look(); setv(Tr='0'); time.sleep(1.5); after=look()
        same(f'puts everything back, {n} ({sum(a!=b for a,b in zip(before,mid))} changed)',after,before); drop('frs')
    put(*A_)
if on('ask'):
    setv(Ta='0',Tan='0',Tax='0'); task('ak',bump('Tan')); task('akx',bump('Tax')); flow('fask',[eq('Ta')],'ak','akx',askFirst=True); time.sleep(2.5)
    def press(t): sh('cmd statusbar expand-notifications'); time.sleep(2); p=at(t) or at(t.upper()); (sh(f'input tap {p[0]} {p[1]}') if p else print('FAIL no button',t,[a.get('text') for a in nodes() if a.get('text')][:30])); time.sleep(1); sh('cmd statusbar collapse')
    home=sh('input keyevent 224; wm dismiss-keyguard; input keyevent 3')
    setv(Ta='1'); time.sleep(1.5); same('asks and waits',N('Tan'),0); press('Run'); same('Run runs it',N('Tan'),1); setv(Ta='0'); time.sleep(1); same('its ending follows',N('Tax'),1)
    setv(Ta='1'); time.sleep(1); press('Skip'); setv(Ta='0'); time.sleep(1); same('Skip runs nothing, not even the ending',(N('Tan'),N('Tax')),(1,1))
    setv(Ta='1'); time.sleep(1); setv(Ta='0'); time.sleep(1); same('the question goes when the flow has ended',sh('dumpsys notification | grep -c "Run \\"fask"')=='0' and 'fask?' not in sh('dumpsys notification --noredact'),True)
    setv(Ta='1'); time.sleep(1); off('fask'); time.sleep(1); same('and when the flow is switched off','fask' in sh('dumpsys notification --noredact | grep "android.title="'),False)
if on('edit'):
    setv(Te='1',Te2='0',Ten='0',Tex='0'); task('ed',bump('Ten')); task('edx',bump('Tex')); flow('fed',[eq('Te')],'ed','edx'); time.sleep(3); same('starts at once when it already holds',(N('Ten'),N('Tex')),(1,0))
    flow('fed',[eq('Te')],'ed','edx',note='changed'); time.sleep(2.5); same('changing something else leaves it alone',(N('Ten'),N('Tex')),(1,0))
    flow('fed',[eq('Te',i='b')],'ed','edx'); time.sleep(3); same('a new trigger that holds too carries on',(N('Ten'),N('Tex')),(1,0))
    flow('fed',[eq('Te2')],'ed','edx'); time.sleep(3); same('a trigger that no longer holds ends it once',(N('Ten'),N('Tex')),(1,1)); setv(Te2='1'); time.sleep(1); same('and it starts afresh',(N('Ten'),N('Tex')),(2,1)); off('fed'); time.sleep(1); same('switching off runs the ending',(N('Ten'),N('Tex')),(2,2)); flow('fed',[eq('Te2')],'ed','edx',enabled=False) if 0 else None
if on('doze'):
    # The computer can lose touch with a sleeping phone, so the results are read from its storage.
    def disk(v): return str(json.loads(sh(f'run-as {P} cat files/variables.json') or '{}').get(v,'0'))
    setv(Tdz='0',Tde='0',Tdv='0'); task('dz',[('var.set',{'name':'Tdz','to':'%TIMES'})]); task('de',bump('Tde')); task('dv',bump('Tdv'))
    s=int(sh('date +%S')); m=int(sh('date +%H'))*60+int(sh('date +%M'))+(1 if s<40 else 2); flow('fdz',[leaf('time.at',{'at':f'{m//60%24:02}:{m%60:02}'})],'dz'); flow('fde',[leaf('time.every',{'every':'1','unit':'minutes'})],'de'); flow('fdv',[leaf('sys.intent',{'action':'check.DOZE'})],'dv'); time.sleep(3)
    sh('dumpsys battery unplug; settings put global low_power 1; input keyevent 223'); time.sleep(2); print('     sleeping:',sh('dumpsys deviceidle force-idle'),'saver',sh('settings get global low_power')); t0=int(sh('date +%s')); due=t0-t0%60+(60 if s<40 else 120); sh('am broadcast -a check.DOZE'); expect('a broadcast still gets through',lambda:disk('Tdv')=='1',8)
    expect('a set time is on time in deep sleep with Battery Saver',lambda:disk('Tdz')!='0',125); print('     late by',int(disk('Tdz'))-due,'s'); expect('every minute too',lambda:int(disk('Tde'))>=1,65); print('     still',sh('dumpsys deviceidle get deep')); sh('dumpsys deviceidle unforce; settings put global low_power 0; dumpsys battery reset; input keyevent 224; wm dismiss-keyguard'); drop('fdz','fde','fdv')
if on('sleep'):
    setv(Tas='0',Tax='0',Tsl='0',Twk='0'); [task(i,bump(v)) for i,v in (('as','Tas'),('asx','Tax'),('sl','Tsl'),('wk','Twk'))]; emu('sensor','set','light','0'); emu('sensor','set','acceleration','0:0:9.8')
    flow('fas',[leaf('sensor.asleep',{'minutes':'1'})],'as','asx'); flow('fsl',[leaf('sensor.sleep_change',{'what':'sleep','minutes':'1'})],'sl'); flow('fwk',[leaf('sensor.sleep_change',{'what':'wake','minutes':'1'})],'wk'); time.sleep(2); sh('input keyevent 223')
    expect('dark, still and off for a minute counts as asleep',lambda:N('Tas')==1 and N('Tsl')==1,150); sh('input keyevent 224; wm dismiss-keyguard'); expect('waking ends it',lambda:N('Tax')==1 and N('Twk')==1,75); emu('sensor','set','light','900'); drop('fas','fsl','fwk')
if on('many'):
    def mem():
        for i in range(5): # On a busy phone the dump can break off before its total.
            x=re.findall(r'TOTAL(?: PSS)?:?\s+(\d+)',sh(f'dumpsys meminfo {P}'))
            if x: return int(x[0])//1024
            time.sleep(3)
        return 0
    def cpu(sec=15): t=lambda:sum(int(x) for x in sh(f'cat /proc/{pid()}/stat').rsplit(')',1)[1].split()[11:13]); a=t(); time.sleep(sec); return (t()-a)/sec
    def start(): sh(f'am force-stop {P}'); time.sleep(1); r=sh(f'am start -W -n {P}/{C}.ui.MainActivity | grep TotalTime'); expect('     answers',lambda:api('/api/status').get('engine'),30); return r
    for f in api('/api/workspace').get('flows',[]): off(f['id']) if f.get('enabled',True) else None
    sh('input keyevent 3'); time.sleep(3); m0,c0,s0=mem(),cpu(),start(); kinds=[('var.is',{'name':'Tmany','op':'EQ','value':'1'}),('app.open',{'app':'com.nobody'}),('power.level',{'from':'0','to':'5'}),('display.state',{'is':'off'}),('time.at',{'at':'03:07'}),('time.between',{'from':'02:00','to':'02:30'}),('note.posted',{'title':'zz'}),('sys.setting',{'type':'global','name':'zz','value':'1'}),('net.wifi',{'ssid':'zz'}),('sensor.light',{'from':'5000','to':'6000'})]
    setv(Tmany='0',Tmn='0'); api('/api/task/mn','PUT',{'id':'mn','name':'mn','collision':'PARALLEL','steps':[{'id':'a','type':'var.add','args':{'name':'Tmn','by':'1'}}]}); t=time.time()
    for k in range(100): flow(f'fm{k}',[leaf(*kinds[k%10],)],'mn')
    print(f'     100 flows made in {time.time()-t:.1f} s'); time.sleep(5); setv(Tmany='1'); expect('all ten that share a variable run',lambda:sum(f.get('runs',0) for k,f in api('/api/status')['flows'].items() if k.startswith('fm'))>=10,5); setv(Tmany='0'); time.sleep(2); m1,c1,s1=mem(),cpu(),start(); st=api('/api/status')['flows']; same('100 are being watched after a restart',len(st),100); print('     problems:',{x['problem'] for f in st.values() for x in f['triggers'].values()}-{''} or 'none')
    print(f'     memory {m0} -> {m1} MB, processor when idle {c0:.2f}% -> {c1:.2f}% of one core, start {s0} -> {s1}'); 
    sh('input keyevent 223'); time.sleep(4); print(f'     with the screen off {cpu():.2f}%'); sh('input keyevent 224; wm dismiss-keyguard'); print('     alarms set',sh(f'dumpsys alarm | grep -c "tag=.*alarm:.*fm"'),'wake locks held:',sh(f'dumpsys power | grep -i flowrivo | head -5') or 'none')
    w=api('/api/workspace')
    for k in range(100): off(f'fm{k}')
