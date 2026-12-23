"""What docs/NEW_FEATURES.md promises and no other check covers. Parts: groups restore ask fails replay versions backup safe."""
from lib import *
import zipfile,io
def ok(n,c,more=''): print('ok  ' if c else 'FAIL',n,'' if c else str(more)[:300],flush=True); return c
def tap(t):
    p=at(t)
    if p: sh(f'input tap {p[0]} {p[1]}'); time.sleep(1)
    return bool(p)
page=lambda p:(sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page {p}'),time.sleep(2.5))
seen=lambda t:any(t in (a.get('text','')+a.get('content-desc','')) for a in nodes())
sh('logcat -b crash -c')
if on('groups'):
    setv(Pa='0',Pb='0',Pc='0',Pd='1',Pn='0'); task('pgroup',[('var.add',{'name':'Pn','by':'1'})]); v=lambda n:leaf('var.is',{'name':n,'op':'EQ','value':'1'})
    flow('pgroups',[v('Pa'),{'kind':'group','id':'g1','mode':'ONE','children':[v('Pb'),v('Pc')]},{'kind':'group','id':'g2','mode':'NONE','children':[v('Pd')]}],'pgroup'); time.sleep(2)
    setv(Pa='1'); setv(Pb='1'); never('none of holds a flow back',lambda:var('Pn')!='0',2.5); setv(Pd='0'); expect('all, exactly one and none of together',lambda:var('Pn')=='1')
    setv(Pa='0'); time.sleep(1); setv(Pc='1'); setv(Pa='1'); never('two matches are not exactly one',lambda:var('Pn')!='1',2.5); setv(Pc='0'); expect('back to one runs it again',lambda:var('Pn')=='2'); off('pgroups')
if on('restore'):
    get=lambda k:sh(f'settings get system {k}'); sh('settings put system screen_off_timeout 60000; settings put system screen_brightness_mode 0; settings put system screen_brightness 120'); setv(Pr='0')
    task('pdim',[('disp.timeout',{'m':'10'}),('disp.brightness',{'level':'40'})]); flow('prestore',[leaf('var.is',{'name':'Pr','op':'EQ','value':'1'})],'pdim',restoreOnExit=True); time.sleep(2); was=get('screen_brightness')
    setv(Pr='1'); expect('the task changes settings',lambda:get('screen_off_timeout')=='600000' and get('screen_brightness')!=was); time.sleep(1); setv(Pr='0'); expect('settings are back afterwards',lambda:get('screen_off_timeout')=='60000' and get('screen_brightness')==was); off('prestore')
if on('ask'):
    setv(Pq='0',Pasked='0'); task('pasked',[('var.set',{'name':'Pasked','to':'1'})]); flow('Pask',[leaf('var.changed',{'name':'Pq'})],'pasked',askFirst=True); time.sleep(2); setv(Pq='1')
    expect('asks first',lambda:'Pask' in sh('dumpsys notification --noredact | grep -E "android.title"')); ok('nothing ran yet',var('Pasked')=='0'); sh('cmd statusbar expand-notifications'); time.sleep(2)
    if not tap('RUN') and not tap('Run'): tap(next((a['text'] for a in nodes() if 'Pask' in a.get('text','')),'Pask'))
    expect('runs after a yes',lambda:var('Pasked')=='1'); sh('cmd statusbar collapse'); off('Pask')
if on('fails'):
    bad=lambda m,**k:{'onError':{'mode':m,'delayMs':300,**k}}; task('phelp',[('var.set',{'name':'Phelped','to':'%errmsg'})]); setv(Phelped='')
    r=run('fails stop',[['var.set',{'name':'x','to':'1+','maths':'true'}],['var.set',{'name':'Pz','to':'1'}]]); ok('stops by default',r.get('status')=='FAILED' and r.get('message'),r)
    r=run('fails on',[['file.read',{'file':'/sdcard/nothing here','var':'t'},bad('CONTINUE')],['var.set',{'name':'after','to':'yes'}]]); ok('carries on',r.get('status')=='DONE',r)
    r=run('fails retry',[['file.read',{'file':'/sdcard/nothing here','var':'t'},bad('RETRY',retries=2)]]); ok('tries again twice',len([s for s in r.get('steps',[]) if s['status']=='FAILED'])==3,[s['status'] for s in r.get('steps',[])])
    r=run('fails task',[['file.read',{'file':'/sdcard/nothing here','var':'t'},bad('RUN_TASK',taskId='phelp')]]); ok('runs another task with the reason',len(var('Phelped') or '')>5,(var('Phelped'),r))
if on('replay'):
    long='x'*3000; task('pecho',[('var.set',{'name':'Pecho','to':'%text'})]); r=api('/api/run/pecho','POST',{'text':long}); setv(Pecho=''); page(f"run/{r['id']}"); ok('trace page opens',seen('pecho')); ok('replay button',tap('Run again with the same inputs'))
    expect('replay has the whole input',lambda:var('Pecho')==long)
if on('versions'):
    task('pver',[('alert.flash',{'text':'first'})]); time.sleep(2.5); task('pver',[('alert.flash',{'text':'second'})]); time.sleep(2.5); page('history/pver'); ok('earlier version is listed',not seen('No earlier versions'),[a.get('text') for a in nodes()][:20])
    page('task/pver'); ok('undo is in the editor',seen('Undo'),[a.get('content-desc') for a in nodes()][:30])
if on('backup'):
    r=run('pbackup',[['fl.backup',{'file':'Download/p-backup.json'}]]); t=subprocess.run(A+['exec-out','cat','/sdcard/Download/p-backup.json'],capture_output=True).stdout
    try: j=json.loads(t); ok('backup is readable JSON',j.get('app')=='Flowrivo' and j.get('format') and '\n' in t.decode() and any(x['name']=='pecho' or x['steps'] for x in j['tasks']),t[:200])
    except ValueError as e: ok('backup is readable JSON',False,(e,r,t[:200]))
    sh('rm /sdcard/Download/p-backup.json')
if on('safe'):
    setv(Ps='0',Psafe='0'); task('psafe',[('var.set',{'name':'Psafe','to':'1'})]); flow('psafeflow',[leaf('var.changed',{'name':'Ps'})],'psafe')
    for i in range(3): page('home'); sh(f'am crash {P}'); time.sleep(4); sh('input keyevent 3')
    page('home'); expect('safe mode is announced',lambda:'Flows are paused' in sh('dumpsys notification --noredact | grep -E "android.title"') or seen('are paused'),15); setv(Ps='5'); never('flows rest in safe mode',lambda:var('Psafe')!='0',3)
    page('home'); back=tap('Resume'); print('     left it:',back,'' if back else [a.get('text') for a in nodes() if a.get('text')][:20]); time.sleep(2); setv(Ps='6'); expect('and work again afterwards',lambda:var('Psafe')=='1')
    sh('logcat -b crash -c')
c=sh('logcat -d -b crash'); ok('no crashes',P not in c,c[-500:])
