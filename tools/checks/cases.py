"""Runs the full form of case files for tools/device_test.py, against the stand-ins in fakes.py."""
import concurrent.futures as cf,json,os,re,subprocess,threading,time,zlib
import fakes
P='com.riyadm.Flowrivo'
WORDS={'{H}':f'http://localhost:{fakes.HTTP}','{HTTP}':str(fakes.HTTP),'{MQTT}':str(fakes.MQTT),'{TCP}':str(fakes.TCP),'{PC}':'10.0.2.2'}
def fill(x):
    if isinstance(x,str):
        for k,v in WORDS.items(): x=x.replace(k,v)
        return x
    if isinstance(x,list): return [fill(i) for i in x]
    if isinstance(x,dict): return {k:fill(v) for k,v in x.items()}
    return x
class Runner:
    def __init__(s,dt,serial): s.dt=dt; s.adb=['adb','-s',serial]; s.sdk=int(s.sh('getprop ro.build.version.sdk') or 0); s.log=[]; s.lock=threading.Lock(); s.crashes=0; s.fault=False; s.bad=[]; s.ok=s.skipped=0; s.pid=s.sh(f'pidof {P}')
    def sh(s,c,t=60):
        try: return subprocess.run(s.adb+['shell',c],capture_output=True,text=True,errors='replace',timeout=t).stdout.strip()
        except subprocess.TimeoutExpired: return ''
    def died(s,why):
        """Notices that the app is gone, says whose fault it was and brings it back. A busy computer can make Android give up on it too."""
        p=s.sh(f'pidof {P}')
        if p==s.pid and p: return False
        with s.lock:
            p=s.sh(f'pidof {P}')
            if p==s.pid and p: return True
            e=subprocess.run(s.adb+['logcat','-d','-b','crash'],capture_output=True,text=True,errors='replace').stdout; e=[l for l in e.splitlines() if 'AndroidRuntime' in l or 'signal' in l or '#0' in l]
            s.fault=any(P in l or 'riyadm' in l for l in e)
            if s.fault: s.crashes+=1; s.say('CRASH '+' / '.join(l.split('AndroidRuntime: ')[-1].strip() for l in e)[:1500]); why.append('THE APP CRASHED: '+' / '.join(re.sub(r'^.*?AndroidRuntime: ','',l).strip() for l in e if 'Exception' in l or 'Error' in l or 'com.riyadm' in l)[:900])
            s.sh('logcat -b crash -c')
            for i in range(30):
                if s.dt.api('/api/status',t=8).get('engine') is not None: break
                if i%6==0: s.sh(f'am start -n {P}/com.riyadm.flowrivo.ui.MainActivity')
                time.sleep(5)
            s.pid=s.sh(f'pidof {P}'); return True
    def say(s,*a):
        with s.lock: print(*a,flush=True)
    def hand(s,name,a):
        """One thing a person does. The app's own accessibility service presses and reads, which also works over other apps."""
        k,v=a[0],a[1]; d=s.dt; h='hand '+name
        if k=='wait': time.sleep(v); return
        if k=='sh': s.sh(v); return
        if k=='key': s.sh(f'input keyevent {v}'); time.sleep(.4); return
        st={'tap':['ui.tap',{'what':v,'wait':12}],'hold':['ui.tap',{'what':v,'wait':12,'press':'long'}],'point':['ui.tap',{'by':'point','what':v}],'see':['ui.wait',{'what':v,'timeout':12}],'gone':['ui.wait',{'what':v,'gone':'true','timeout':12}],'type':['ui.type',{'text':v,'replace':'true'}],'id':['ui.tap',{'by':'id','what':v,'wait':12}]}[k]
        r=d.run(h,[st],t=30); time.sleep(.35)
        if r.get('status')!='DONE': r2=d.run(h,[['ui.read']],t=20); raise AssertionError(f'{k} "{v}": {r.get("message") or r.get("error")} | on screen: {(r2.get("steps") or [{}])[-1].get("changed",{}).get("%scr_text()","?")[:200]}')
    def one(s,c):
        d=s.dt; c=fill(c); n=c['n']; s.fault=False; t=c.get('t',45); why=[]; r={}; t0=time.time(); mark=len(fakes.log)
        lo,hi=c.get('sdk',[0,99])
        if not lo<=s.sdk<=hi: return 'skip',f'only Android API {lo} to {hi}',0
        if 'skip' in c and 'do' not in c: return 'skip',c['skip'],0
        try:
            for x in c.get('before',[]): s.sh(x)
            for k,st in c.get('tasks',{}).items(): d.put(k,k,st)
            if 'pack' in c:
                i=d.run('pack '+n,[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo',**c['pack']})}]])
                if i.get('status')!='DONE': why.append('import: '+str(i.get('message') or i.get('error')))
            tid=f'case{zlib.crc32(n.encode())%100000:05}'; e=d.put(tid,'case '+n,c['do'],**c.get('task',{}))
            if 'error' in e: raise AssertionError(e['error'])
            got=[None]
            def go(): got[0]=d.api(f'/api/run/{tid}','POST',c.get('in',{}),t)
            th=threading.Thread(target=go); th.start()
            for a in c.get('ui',[]): s.hand(n,a)
            if 'stop' in c:
                time.sleep(c['stop']); a=time.time(); d.run('stop '+n,[['flow.stop',{'task':tid}]]); th.join(8)
                if th.is_alive(): why.append('still running 8 s after it was stopped')
            th.join(t+5); r=got[0] or {'error':f'no answer in {t} s'}
            st=r.get('status') or r.get('error'); steps=r.get('steps',[]); ch={}
            for x in steps:
                for k,v in x.get('changed',{}).items(): ch[k.lstrip('%')]=v
                if x.get('status')=='FAILED': ch.setdefault('errmsg',x.get('message',''))
            if not r.get('status'): d.run('stop '+n,[['flow.stop',{'task':tid}]])
            text=json.dumps(ch,ensure_ascii=False)+' '.join(x.get('message','') for x in steps)+str(r.get('result') or ''); msg=r.get('message','')
            want='STOPPED' if 'stop' in c else 'FAILED' if 'fails' in c else 'DONE'
            if st!=want: why.append(f'{st}, not {want}: {msg}')
            elif 'fails' in c and not re.search(c['fails'],msg,re.I|re.S): why.append(f'said "{msg}", not "{c["fails"]}"')
            if 'need' in c and st=='FAILED' and (steps[-1].get('need') if steps else None)!=c['need']: why.append(f'it points to {steps[-1].get("need")}, not {c["need"]}: {msg}')
            if st==want:
                for k,v in c.get('is',{}).items():
                    h=ch.get(k)
                    if not(h is not None and (re.search(v[1:],h,re.S) if str(v).startswith('~') else h==str(v))): why.append(f'%{k} is {h!r}, not {v!r}')
                for w in c.get('want',[]):
                    if w not in text: why.append(f'no "{w}" in {text[:300]}')
                for x in c.get('check',[]):
                    end=time.time()+7; no=len(x)>2
                    while True:
                        o=s.sh(x[0]); hit=re.search(x[1],o,re.S|re.I)
                        if bool(hit)!=no or time.time()>end: break
                        time.sleep(.5)
                    if bool(hit)==no: why.append(f'`{x[0]}` gave "{o[-200:]}", {"still has" if no else "not"} "{x[1]}"')
                for w in c.get('got',[]):
                    end=time.time()+5
                    while w not in '\n'.join(fakes.log[mark:]) and time.time()<end: time.sleep(.2)
                    if w not in '\n'.join(fakes.log[mark:]): why.append(f'the service never got "{w}", but {[l[:300] for l in fakes.log[mark:]][-3:]}')
        except AssertionError as e:
            why.append(str(e)); d.run('stop '+n,[['flow.stop',{'task':'case '+n}]]); s.sh('input keyevent 4')
        finally:
            for x in c.get('after',[]): s.sh(x)
        if s.died(why): c['again']=c.get('again',0)+1
        lost=any('connection lost' in w for w in why) or c.get('again')
        if lost and not s.fault and c.get('tries',0)<2: c['tries']=c.get('tries',0)+1; c.pop('again',None); s.say('     '+n,'again, the app was gone'); return s.one(c)
        return ('bad',' ; '.join(why),time.time()-t0) if why else ('ok',c.get('skip',''),time.time()-t0)
def main(data,dt,serial,only):
    # Ports get reused, and another project's emulator may sit where ours was.
    if serial.startswith('emulator-'):
        n=subprocess.run(['adb','-s',serial,'emu','avd','name'],capture_output=True,text=True).stdout.strip()
        if not n.startswith('flowrivo'): print(serial,f'is {n.splitlines()[0]}, not one of ours' if n else "doesn't answer. Is it running?"); return 1
    fakes.start(); s=Runner(dt,serial)
    for p in (fakes.HTTP,fakes.MQTT,fakes.TCP): subprocess.run(s.adb+['reverse',f'tcp:{p}',f'tcp:{p}'],capture_output=True)
    s.sh('logcat -b crash -c'); ids={a['id'] for a in dt.api('/api/specs').get('actions',[])}; used=set(); ran=0
    if not ids: print('The app doesn\'t answer'); return 1
    def show(c):
        k,w,sec=('skip','what it depends on failed',0) if s.halt else s.one(c)
        if k=='ok': s.ok+=1
        elif k=='skip': s.skipped+=1
        else:
            s.bad.append(c['n'])
            if c.get('must'): s.halt=True
        s.say({'ok':'ok   ','skip':'skip ','bad':'FAIL '}[k]+c['n'].ljust(34),f'{sec:4.1f}s' if sec else '',w)
    for cat,g in data.items():
        for c in g['cases']: used|={x[0] for x in c.get('do',[])}|{x[0] for t in c.get('tasks',{}).values() for x in t}|set(c.get('covers',[]))
        l=g['cases'] if only is None or cat in only else [c for c in g['cases'] if c['n'].replace(',','') in only]
        # Chosen cases still need the ones the rest of their category depends on.
        if l and len(l)<len(g['cases']): last=max(i for i,c in enumerate(g['cases']) if c in l); l=[c for i,c in enumerate(g['cases']) if c in l or c.get('must') and i<last]
        if not l: continue
        s.say(f'\n{cat}'); ran+=len(l); s.halt=False
        if 'BESIDE' not in os.environ: s.sh('input keyevent 224; wm dismiss-keyguard; cmd statusbar collapse; input keyevent 3')  # BESIDE=1 for categories that never touch the screen, while another check uses it
        for x in g.get('before',[]): s.sh(fill(x))
        if g.get('restart'): s.died([]); s.sh('input keyevent 3'); time.sleep(2)
        if 'pack' in g:
            i=dt.run('pack '+cat,[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo',**fill(g['pack'])})}]])
            if i.get('status')!='DONE': s.say('FAIL','what '+cat+' needs didn\'t import:',i.get('message') or i.get('error')); s.bad.append(cat)
        if g.get('parallel'):
            with cf.ThreadPoolExecutor(2) as ex: list(ex.map(show,l))
        else: [show(c) for c in l]
        for x in g.get('after',[]): s.sh(fill(x))
        if g.get('restart'): s.died([])
    if ids-used: print('\nNo case for:',', '.join(sorted(ids-used)))
    print(f'\n{s.ok} ok, {len(s.bad)} failed, {s.skipped} skipped, {s.crashes} crashes, {len(ids&used)} of {len(ids)} actions have a case'+(f'\nFailed: {", ".join(s.bad)}' if s.bad else '')); return 1 if s.bad else 0
