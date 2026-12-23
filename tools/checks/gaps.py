"""What the original does and Flowrivo learned last. Names: json (lists inside JSON), switches (Wi-Fi and others put back), place (GPS or network), running (a notification while a task runs), quiet (a task that fails in silence), pace (fewer checks with the screen off), tags (who gets asked for an NFC tag), launch (%launch_data), names (tasks listed for other apps), pages (the new rows).
Usage: gaps.py <port> <token file> <serial> [names,…]. Switches radios and location, and puts them back, so only on an emulator."""
from lib import *
import hmac,hashlib
emulator_only()
def pref(k,v): r=run('pref',[['fl.setting',{'name':k,'value':v}]]); assert r.get('status')=='DONE',r
def page(p,wait=2.5): sh(f'cmd statusbar collapse; am start -n {P}/{C}.ui.MainActivity --es page {p}'); time.sleep(wait)
def home(): sh('input keyevent 224; wm dismiss-keyguard; cmd statusbar collapse; input keyevent 3'); time.sleep(1)
def notes(): return sh(f"dumpsys notification --noredact | grep -A60 'NotificationRecord.*pkg={P}' | grep -E 'NotificationRecord|android.title='")
def msg(r): return ' '.join(s.get('message') or '' for s in r.get('steps',[]))+' '+str(r.get('message'))
def note(f): return api('/api/status').get('flows',{}).get(f,{}).get('note','')
def shot(n): subprocess.run([HERE+'/../device.sh',S,'shot',f'gaps-{n}-{S}','30%'])
def box(a): return list(map(int,re.findall(r'\d+',a['bounds'])))
def press(title,button):
    """Presses a button on one of our notifications, wherever it hides: below others, in a group, or folded up."""
    sh('cmd statusbar expand-notifications'); time.sleep(2)
    for _ in range(9):
        l=nodes(); named=[a for a in l if a.get('text')==title]; want=[a for a in l if (a.get('text') or a.get('content-desc') or '').lower()==button.lower()]
        if named:
            y=box(named[0])[1]; under=[a for a in want if -40<box(a)[1]-y<700]
            if under: b=box(under[0]); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1); sh('cmd statusbar collapse'); return True
            fold=[a for a in l if (a.get('content-desc') or '')=='Expand' and abs(box(a)[1]-y)<130]
            if fold: b=box(fold[0]); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.5); continue
        sh('input swipe 540 1700 540 900 400'); time.sleep(1.2)
    print('     on the shade:',[a.get('text') for a in nodes() if a.get('text')][-30:]); sh('cmd statusbar collapse'); return False
eq=lambda n,v='1': leaf('var.is',{'name':n,'op':'EQ','value':v})
home()
if on('json'):
    setv(Gj='{"list":["12",7],"spots":[{"name":"a"},{"name":"b"}]}')
    r=run('gj',[['list.push',{'name':'Gj.list','value':'new'}],['list.push',{'name':'Gj.spots(2).tags','value':'x'}],['list.pop',{'name':'Gj.list','at':2,'to':'Gp'}],['var.clear',{'name':'Gj.spots(1).name'}]]); ok('lists inside JSON change in place',var('Gj')=='{"list":["12","new"],"spots":[{},{"name":"b","tags":["x"]}]}' and var('Gp')=='7',(var('Gj'),msg(r)))
    r=run('gj2',[['list.push',{'name':'Gj.spots(2).name','value':'y'}]]); ok('and pushing onto a single value says why not','no list at that place' in msg(r),msg(r))
if on('switches'):
    LIGHT='cmd uimode night no' if sdk>=29 else 'service call uimode 4 i32 1'; sh(f'dumpsys battery unplug; svc wifi enable; svc data enable; {LIGHT}; settings put global low_power 0; settings put secure screensaver_enabled 1'); locate(); time.sleep(4)
    G=lambda t,k: sh(f'settings get {t} {k}')
    look=lambda:{'wifi':G('global','wifi_on') not in('0','3'),'bt':G('global','bluetooth_on') not in('0',),'data':'true' in sh("dumpsys telephony.registry | grep -m1 -i 'mUserMobileDataState\\|mDataEnabled'") or G('global','mobile_data1')=='1' or G('global','mobile_data')=='1','air':G('global','airplane_mode_on'),'dark':sh('cmd uimode night').split()[-1] if sdk>=29 else re.findall(r'mNightMode=(\d)',sh('dumpsys uimode')),'saver':G('global','low_power'),'loc':'true' in sh('cmd location is-location-enabled').lower() if sdk>=30 else G('secure','location_mode' if sdk>=28 else 'location_providers_allowed'),'dream':G('secure','screensaver_enabled'),'car':'mCarModeEnabled=true' in sh('dumpsys uimode')}
    def cycle(name,steps,settle=5,want=None,during=None):
        task('gsw',steps+[('var.add',{'name':'Gn'})]); setv(Gs='0',Gn='0'); flow('gfs',[eq('Gs')],'gsw',restoreOnExit=True); time.sleep(2.5); before=look(); setv(Gs='1')
        expect(f'{name}: the task ran',lambda:var('Gn')=='1',45) or print('     because',[(x.get('taskName'),x.get('message')) for x in api('/api/runs')[:2]])
        time.sleep(2); mid=look(); changed=[k for k in before if before[k]!=mid[k]]; setv(Gs='0'); want=want or before
        if not expect(f'{name}: all is back ({", ".join(changed) or "nothing"} changed)',lambda:look()==want,30): print('     now ',look(),'\n     want',want,'\n     note',note('gfs'))
        time.sleep(settle); ok(f'{name}: and stays so',look()==want,(look(),want)); off('gfs'); return changed
    c=cycle('without a shell',[('loc.mode',{'mode':'off'}),('sys.saver',{'mode':'on'}),('disp.car',{'set':'on'})]); ok('location, Battery Saver and car mode needed no shell',set(c)=={'loc','saver','car'},c)
    pref('adbEnabled','true'); r=run('ga',[['code.shell',{'cmd':'id','as':'shell'}]]); print('     shell:',msg(r)[:120],r.get('status'))
    c=cycle('with a shell',[('net.wifi',{'set':'off'}),*([('net.bluetooth',{'set':'toggle'})] if sdk>=28 else []),('net.mobile',{'set':'off'}),('disp.dark',{'mode':'yes'}),('loc.mode',{'mode':'off'}),('sys.saver',{'mode':'on'}),('code.shell',{'cmd':'settings put secure screensaver_enabled 0','as':'shell'})]); ok('every switch was in it',{'wifi','data','dark','loc','saver','dream',*(['bt'] if sdk>=28 else [])}<=set(c),c)
    # Nothing comes after these two in the task, so Android has had no time to follow when it ends.
    for i in range(3): c=cycle(f'the slow ones, {i+1}',[('net.mobile',{'set':'off'}),('sys.saver',{'mode':'on'})],settle=2); ok('both were in it',set(c)=={'data','saver'},c)
    if sdk>=30:
        c=cycle('airplane mode on',[('net.airplane',{'set':'on'})]); ok('airplane mode changed','air' in c,c)
        # Wi-Fi switched on again inside airplane mode has to come back as well.
        sh('cmd connectivity airplane-mode enable; sleep 3; svc wifi enable; sleep 4'); c=cycle('airplane mode off',[('net.airplane',{'set':'off'})]); ok('airplane mode changed back','air' in c,c); sh('cmd connectivity airplane-mode disable'); time.sleep(3)
    else:
        # Up to Android 10 only root may switch it. A plain shell gets the setting changed and then no further.
        air=lambda on: sh(f"su 0 settings put global airplane_mode_on {on}; su 0 am broadcast -a android.intent.action.AIRPLANE_MODE --ez state {'true' if on else 'false'}")
        r=run('gair',[['net.airplane',{'set':'on'}]]); ok('airplane mode asks for root and leaves nothing half done','only root' in msg(r) and G('global','airplane_mode_on')=='0',(msg(r),look()))
        task('gsw',[('flow.wait',{'s':'6'}),('var.add',{'name':'Gn'})]); setv(Gs='0',Gn='0'); flow('gfs',[eq('Gs')],'gsw',restoreOnExit=True); time.sleep(2.5); setv(Gs='1'); time.sleep(1.5); air(1); expect('the task ran',lambda:var('Gn')=='1',20); setv(Gs='0'); expect('refused, the flow says so',lambda:'airplane mode' in note('gfs'),25); ok('and the setting still tells the truth',G('global','airplane_mode_on')=='1',look()); off('gfs'); air(0); time.sleep(4)
    # What nobody can put back is left alone, without a word.
    pref('adbEnabled','false'); task('gsw',[('flow.wait',{'s':'4'}),('var.add',{'name':'Gn'})]); setv(Gs='0',Gn='0'); flow('gfs',[eq('Gs')],'gsw',restoreOnExit=True); time.sleep(2.5); setv(Gs='1'); time.sleep(1.5); sh('svc wifi disable'); expect('the task ran',lambda:var('Gn')=='1',20); setv(Gs='0'); time.sleep(5); ok('without a shell Wi-Fi stays as it is' if sdk>=29 else 'before Android 10 Wi-Fi needs no shell',look()['wifi']==(sdk<29) and "didn't" not in note('gfs'),(look(),note('gfs'))); off('gfs'); sh(f'svc wifi enable; dumpsys battery reset; settings put global low_power 0; {LIGHT}')
if on('place'):
    locate(); fix=lambda lat,lon,n=3:[(emu('geo','fix',str(lon),str(lat)),time.sleep(1)) for _ in range(n)]; fix(51.5,-0.12)
    r=run('gl',[['loc.get',{'source':'gps','timeout':40,'last':'false'}],['var.set',{'name':'Gl','to':'%loc'}]],t=80); ok('Get location finds it by GPS',r.get('status')=='DONE' and (var('Gl') or '').startswith('51.'),msg(r))
    r=run('gl2',[['loc.get',{'source':'network','timeout':15,'last':'false'}]],t=60); print('     by network:',r.get('status'),msg(r)[:160]); ok('by network it answers or says why not',r.get('status')=='DONE' or 'network' in msg(r).lower() or 'in time' in msg(r),msg(r))
    pref('locationSec','15'); setv(Gin='-'); task('gin',[('var.set',{'name':'Gin','to':'in %distance'})]); task('gout',[('var.set',{'name':'Gin','to':'out'})]); fix(48.0,2.0); flow('gfp',[leaf('place.near',{'place':'51.5,-0.12','radius':'200','source':'gps'})],'gin','gout'); time.sleep(3)
    d=sh('dumpsys location'); i=d.find('gps provider'); ok('the place trigger asks GPS and nothing else',P in d[i:d.find('provider',i+20) if d.find('provider',i+20)>0 else None] or P in d,d[i:i+300])
    ok('it notices arriving by GPS',expect('arrived',lambda:(fix(51.5,-0.12,1),(var('Gin') or '').startswith('in'))[1],70)); ok('and leaving',expect('left',lambda:(fix(48.0,2.0,1),var('Gin')=='out')[1],70))
    sh('cmd location set-location-enabled false' if sdk>=30 else 'settings put secure location_mode 0' if sdk>=28 else 'settings put secure location_providers_allowed -gps; settings put secure location_providers_allowed -network'); time.sleep(2); r=run('gl3',[['loc.get',{'source':'gps','timeout':10}]]); ok('with GPS off it says so instead of trying something else','GPS is switched off' in msg(r),msg(r)); locate(); off('gfp'); pref('locationSec','120')
if on('running'):
    api('/api/task/grun','PUT',{'id':'grun','name':'Long haul','showRunning':True,'steps':[{'id':'a','type':'flow.wait','args':{'s':'120'}}]}); api('/api/task/gshort','PUT',{'id':'gshort','name':'Quick one','showRunning':True,'steps':[{'id':'a','type':'var.set','args':{'name':'Gq','to':'1'}}]}); api('/api/task/gplain','PUT',{'id':'gplain','name':'Plain one','steps':[{'id':'a','type':'flow.wait','args':{'s':'4'}}]})
    import threading
    go=lambda i:threading.Thread(target=api,args=(f'/api/run/{i}','POST',{}),daemon=True).start()
    api('/api/run/gshort','POST',{}); go('gplain'); time.sleep(2.5); n=notes(); ok('a quick task and one that never asked show nothing','Quick one' not in n and 'Plain one' not in n,n)
    go('grun'); expect('a long one shows itself',lambda:'Long haul is running' in notes(),8); 
    # Its clock keeps the shade moving, which "uiautomator" can't read, so Flowrivo's own notification access presses the button. The picture is for looking at.
    sh('cmd statusbar expand-notifications'); time.sleep(2); shot('running'); r=run('stop',[['alert.cancel_other',{'title':'Long haul is running','do':'button','button':'Stop'}]]); ok('with a stop button',r.get('status')=='DONE',msg(r)); sh('cmd statusbar collapse'); expect('which stops it',lambda:[x for x in api('/api/runs') if x.get('taskName')=='Long haul'][0].get('status')=='STOPPED',8); expect('and it is gone',lambda:'Long haul' not in notes(),6)
if on('quiet'):
    home(); bad=lambda i,n,**k: api(f'/api/task/{i}','PUT',{'id':i,'name':n,'steps':[{'id':'a','type':'file.read','args':{'file':'/sdcard/not there','var':'t'}}],**k}); bad('gloud','Loud one'); bad('gquiet','Hush one',quietErrors=True)
    for i in ('gloud','gquiet'): api(f'/api/run/{i}','POST',{})
    time.sleep(1.5); n=notes(); ok('only the task that may speak up does','Loud one' in n and 'Hush one' not in n,n); ok('the notification offers to stop',press("Loud one didn't finish","Don't tell me again")); time.sleep(1.5); t=[t for t in api('/api/workspace')['tasks'] if t['id']=='gloud'][0]; ok('and the task remembers',t.get('quietErrors') is True,t); api('/api/run/gloud','POST',{}); time.sleep(1.5); ok('from then on it is quiet','Loud one' not in notes(),notes())
if on('pace'):
    locate(); [pref(k,v) for k,v in (('locationSec','30'),('cellCheckSec','20'),('wifiScanSec','30'),('offCheckSec','60'))]; task('gp',[('var.add',{'name':'Gpn'})])
    flow('gpc',[leaf('place.cell',{'cells':'nowhere'})],'gp'); flow('gpw',[leaf('net.wifi_near',{'ssid':'nowhere'})],'gp'); setv(Gin='-'); task('gin',[('var.set',{'name':'Gin','to':'in'})]); [(emu('geo','fix','2.0','48.0'),time.sleep(1)) for _ in range(3)]; flow('gpl',[leaf('place.near',{'place':'51.5,-0.12','radius':'200'})],'gin'); time.sleep(4)
    alarms=lambda:sorted(set(re.findall(r'tag=\S*alarm:look\.(\w+)',sh('dumpsys alarm').split('Removal history')[0])));
    # Only what's asked for now. Android also lists what was asked for before.
    def every(): return re.findall(r'@\+([0-9a-z]+)',' '.join(l for l in sh('dumpsys location').split('\n') if re.match(rf'\s*\d+/{P}',l) and 'Request' in l))
    a=every(); ok('no wake-ups for this with the screen on',alarms()==[],alarms()); sh('svc power stayon false; input keyevent 223'); time.sleep(4); b=every(); al=alarms(); ok('with the screen off, towers and Wi-Fi wait for one shared alarm',al==['cell','wifi'],al); print('     location every',sorted(set(a)),'then',sorted(set(b))); sdk>=31 and ok('and location is asked for less often',any('1m' in x for x in b) and not any('1m' in x for x in a),(a,b))
    n0=time.time(); [(emu('geo','fix','-0.12','51.5'),time.sleep(1)) for _ in range(3)]; ok('arriving with the screen off still counts',expect('noticed',lambda:(emu('geo','fix','-0.12','51.5'),var('Gin')=='in')[1],100)); time.sleep(max(0,65-(time.time()-n0))); ok('and the next look is planned again',alarms()==['cell','wifi'],alarms())
    sh('input keyevent 224; wm dismiss-keyguard; svc power stayon true'); time.sleep(3); ok('back on, back to normal',alarms()==[] and (sdk<31 or not any('1m' in x for x in every())),(alarms(),every())); [off(x) for x in ('gpc','gpw','gpl')]; [pref(k,v) for k,v in (('locationSec','120'),('cellCheckSec','120'),('wifiScanSec','120'),('offCheckSec','300'))]
if on('tags'):
    q=lambda x:P in sh(f'cmd package query-activities --brief -a android.nfc.action.NDEF_DISCOVERED {x}'); all3=lambda:[q('-d https://example.com/a'),q('-d http://example.com/a'),q('-t text/plain')]
    [off(f['id']) for f in api('/api/workspace')['flows'] if 'net.nfc_tag' in json.dumps(f['trigger'])]; time.sleep(1); ok('nobody is asked about tags without such a flow',all3()==[False]*3,all3()); task('gt',[('var.set',{'name':'Gt','to':'%nfc_payload'})]); flow('gft',[leaf('net.nfc_tag')],'gt'); expect('a flow that waits for tags gets web addresses and text',lambda:all3()==[True]*3)
    ok('and is no browser for it',f'{P}/' not in sh('cmd package query-activities --brief -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d https://example.com/a')); setv(Gt='-'); sh(f'am start -a android.nfc.action.NDEF_DISCOVERED -d https://example.com/a -n {P}/{C}.NfcAny'); time.sleep(1.5); ok('a link that only poses as a tag does nothing',var('Gt')=='-',var('Gt')); off('gft'); expect('and it ends with the flow',lambda:all3()==[False]*3)
if on('launch'):
    task('gla',[('var.set',{'name':'Gla','to':'%launch_data by %caller1'})]); setv(Gla='-'); run('glp',[['wid.pin',{'task':'gla','data':'hello'}]]); time.sleep(1); sh('input keyevent 4')
    sec=re.findall(r'shortcutSecret">(\w+)<',sh(f'run-as {P} cat shared_prefs/engine.xml')); ok('there is a key',bool(sec)); key=hmac.new(sec[0].encode(),b'gla',hashlib.sha256).hexdigest() if sec else ''
    go=lambda x:(setv(Gla='-'),sh(f"am start -n {P}/{C}.system.RunActivity --es task gla {x}"),time.sleep(1.5),var('Gla'))[-1]
    v=go(f"--es key {key} -d 'https://example.com/x?y=1'"); ok('a link reaches the task as %launch_data',v=='https://example.com/x?y=1 by appshort',v); v=go(f"--es key {key} --es data 'front door'"); ok('so does what a shortcut hands over',v=='front door by appshort',v); v=go(f'--es key {key}'); ok('without either it stays unset',v=='%launch_data by appshort',v); v=go('-d https://example.com'); ok('and without the key nothing runs',v=='-',v)
if on('names'):
    ask=lambda w:sh(f'content query --uri content://{P}.tasks/{w}'); task('gna',[]); run('gbring',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','projects':[{'id':'glock','name':'Shut','locked':True}],'tasks':[{'id':'gsecret','name':'Hidden task','projectId':'glock','steps':[]}]})}]])
    def allow(want):
        for _ in range(3):
            if ('ext_access=true' in ask('prefs'))==want: return
            page('settings'); tap('Allow other apps',10); time.sleep(1)
    allow(False); a=ask('tasks'); ok('no names while other apps are kept out','name=' not in a,a); ok('and it says so','ext_access=false' in ask('prefs') and 'enabled=true' in ask('prefs'),ask('prefs')); allow(True); a=ask('tasks'); ok('with the switch on they are there','name=gna, project_name=' in a and 'ext_access=true' in ask('prefs'),a[:300]); names=re.findall(r'name=(.*?), project_name',a); ok('sorted, and without locked projects',names==sorted(names,key=str.lower) and 'Hidden task' not in names,names)
    a=sh(f'content query --uri content://{P}.tasks/tasks --projection project_name'); ok('only the columns asked for','project_name=' in a and ' name=' not in a.replace('project_name','x'),a[:200]); a=sh(f'content delete --uri content://{P}.tasks/tasks; content insert --uri content://{P}.tasks/tasks --bind name:s:x'); ok('nothing can be changed from outside','gna' in ask('tasks'),a); allow(False); home()
if on('pages'):
    task('gpg',[('flow.wait',{'s':'1'})]); page('task/gpg'); tap('More'); tap('Task settings',1); l=texts(); shot('tasksettings'); 'Show while it runs' in l or sh('input swipe 540 1400 540 700 300') or time.sleep(1); l+=texts(); ok('Task settings shows the new rows','Show while it runs' in l,l); ok('and one for failing',tap("Don't tell me when it fails",6)); shot('tasksettings2'); t=[t for t in api('/api/workspace')['tasks'] if t['id']=='gpg'][0]; ok('which it keeps',t.get('quietErrors') is True,t); home(); page('settings'); [sh('input swipe 500 1500 500 700 300') for _ in range(2)]; time.sleep(1); shot('settings'); home()
print('crash:',re.findall(r'Process: com.riyadm.Flowrivo',subprocess.run(A+['logcat','-d','-b','crash'],capture_output=True,text=True).stdout) or 'none')
