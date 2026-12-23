"""Scripts, plugins, task order and callers from outside, on a device. Debug builds carry a small plugin of their own. Names: js web plugin events order outside legal."""
from lib import *
import base64,gzip
def got(r,v): return next((s['changed'][v] for s in reversed(r['steps']) if v in s.get('changed',{})),None)
def ok(n,c,more=''): print('ok  ' if c else 'FAIL',n,more if not c or more else '',flush=True)
def js(name,code,want,before=(),**k):
    r=run(name,[*[list(b) for b in before],['code.js',{'code':code,**k}],['var.set',{'name':'zz_all','to':want[0]}]]); g=got(r,'%zz_all'); ok(name,g==want[1],f'{g!r} {[s.get("message") for s in r["steps"]]}'[:300])
if on('js'):
    js('script reads and changes variables',"name = name + '!'; var total = 6 * 7; arr.push('c'); var parts = ['x','y']",('%name %total %arr() %parts(#)','Ann! 42 a,b,c 2'),[('var.set',{'name':'name','to':'Ann'}),('list.set',{'name':'arr','values':'a,b'})])
    js('old function names',"var c = convert('10','celsToFahr'); setGlobal('TJs','7'); var t = global('TJs'); var on = global('sdk') > 20; var made = writeFile('Download/flowrivo-check.txt','hi',false); var back = readFile('Download/flowrivo-check.txt'); vibrate(20); setClip('from js', false)",('%c %t %on %made %back','50 7 true true hi'))
    js('a refused action says no',"var ok = loadApp('no.such.app'); var fine = goHome()",('%ok %fine','false true'))
    js('numbered names',"room2 = room2 + '!'",('%room2 %room(#)','big! 1'),[('var.set',{'name':'room2','to':'big'})])
    js('wait and async code',"setTimeout(function(){ setLocal('late','yes'); exit() }, 300)",('%late','yes'),auto='false')
    r=run('mistakes are explained',[['code.js',{'code':'var x = ;'}]]); m=r.get('message',''); ok('a script that can\'t be read fails',r['status']=='FAILED' and 'yntax' in m,m[:160])
    task('tconf',[('code.js',{'code':"setGlobal('TConf', confirm('Go on?') ? 'yes' : 'no'); setGlobal('TAsk', prompt('Name?','Bo'))",'timeout':'40'})]); setv(TConf='-',TAsk='-'); api('/api/run/tconf','POST',{},2); time.sleep(4); p=at('OK')
    if p: sh(f'input tap {p[0]} {p[1]}')
    expect('confirm shows a dialog',lambda:var('TConf')=='yes'); time.sleep(3); subprocess.run(f'adb -s {S} exec-out screencap -p > {SHOTS}/prompt.png',shell=True); p=at('OK')
    if p: sh(f'input tap {p[0]} {p[1]}')
    print('     prompt:',p,texts()[:8])
    expect('prompt gives the text back',lambda:var('TAsk')=='Bo'); sh('input keyevent 3')
if on('java'):
    r=run('java helpers',[['var.set',{'name':'who','to':'Ann'}],['code.java',{'code':'import java.util.*; ArrayList l = new ArrayList(); l.add("a,b"); l.add("c"); tasker.setVariable("out", l); tasker.setJavaVariable("kept", l); tasker.setVariable("hi", "Hi " + tasker.getVariable("%who") + who); Map m = new HashMap(); m.put("n", 1); return tasker.toJson(m) + tasker.runShellTasker("echo ok").getOutput().get(0);'}],['code.java',{'code':'return kept.size() + " " + tasker.getJavaVariable("kept").get(0);','var':'second'}],['var.set',{'name':'zz_all','to':'%java;%hi;%out(#);%second'}]]); ok('java code finds its helpers',got(r,'%zz_all')=='{"n":1}ok;Hi AnnAnn;2;2 a,b',f"{got(r,'%zz_all')!r} {r.get('message','')}"[:300])
    r=run('java activity',[['code.java',{'code':'import java.util.function.Consumer; return tasker.doWithActivityUntilGone(new Consumer(){ accept(Object a) { a.finish(); } andThen(Consumer c) { return this; } }, 8000);'}]]); ok('and can borrow an activity',got(r,'%java')=='finished',f"{got(r,'%java')!r} {r.get('message','')}"[:300])
if on('web'):
    scr={'id':'sweb','name':'JsPanel','mode':'FULLSCREEN','root':{'id':'r','type':'column','children':[{'id':'w','type':'web','name':'W','props':{'height':'300','width':'fill','actions':'true','html':"<h1>Hi</h1><script>setGlobal('TWeb', local('who')+' '+global('SDK')); var ok=performTask('tweb'); setLocal('seen','1'); flash('from page')</script>"}}]}}
    task('tweb',[('var.set',{'name':'TRan','to':'%caller1'})]); setv(TWeb='-',TRan='-')
    f=f'{TMP}/panel.json'; json.dump({'app':'Flowrivo','screens':[scr]},open(f,'w')); subprocess.run(A+['push',f,'/sdcard/Download/panel.json'],capture_output=True)
    r=run('bring in the screen',[['fl.import',{'from':'file','file':'Download/panel.json'}],['var.set',{'name':'who','to':'Ann'}],['scr.show',{'screen':'JsPanel','wait':'false'}]]); print('    ',r['status'],r.get('message','')[:200])
    expect('a page of your own reads variables and runs tasks',lambda:var('TWeb')==f'Ann {sdk}' and var('TRan')=='scene=JsPanel'); sh('input keyevent 4; input keyevent 3')
def plug(mode,**k):
    v={'mode':mode,'text':'Hello %who','raw':'%who','json':'{"a":"%who"}','box':{'v':{'name':'Ann','n':3,'deeper':{'v':{'yes':True},'t':{'yes':'b'}}},'t':{'name':'s','n':'i','deeper':'n'}},'ints':[1,2,3],'texts':['a','b'],'f':1.5,'net.dinglisch.android.tasker.extras.VARIABLE_REPLACE_KEYS':'text json','net.dinglisch.android.tasker.JSON_ENCODED_KEYS':'json',**k}
    t={x:'n' if isinstance(y,dict) else 'I' if x=='ints' else 'L' if isinstance(y,list) else 'f' if isinstance(y,float) else 's' for x,y in v.items()}
    return f'{P}/{C}.TestPluginActivity|Says hello|'+json.dumps({'v':v,'t':t})
if on('plugin'):
    who=['var.set',{'name':'who','to':'Ann "A"'}]; out='%echo;%raw;%json;%list(2);%list(#);%more(#);%inner;%able;%kinds'; want='Hello Ann "A";%who;{"a":"Ann \\"A\\""};three;2;2;Ann/3/true;254;6/2/1.5'
    for m in ('now','later'):
        t=time.time(); r=run(f'plugin {m}',[who,['fl.plugin',{'plugin':plug(m)}],['var.set',{'name':'zz_all','to':out}]]); g=got(r,'%zz_all'); ok(f'plugin that answers {m}',g==want and (m=='now' or time.time()-t>1.4),f'{g!r} {r.get("message","")}'[:300])
    r=run('plugin fails',[['fl.plugin',{'plugin':plug('fail')}]]); ok('its own error comes through','The lamp is unplugged' in r.get('message',''),r.get('message','')[:160])
    t=time.time(); r=run('plugin never',[['fl.plugin',{'plugin':plug('never'),'timeout':'3'}]]); ok('one that never finishes is given up on','didn\'t finish in 3' in r.get('message','') and time.time()-t<8,r.get('message','')[:160])
if on('events'):
    ev=lambda t:sh(f'am broadcast -n {P}/{C}.TestPlugin -a {C}.TEST_PLUGIN {t}')
    setv(TPe='-',TPs='-'); task('tpe',[('var.set',{'name':'TPe','to':'%said (%words(2)) %words(#)'})]); task('tps',[('var.set',{'name':'TPs','to':'in'})]); task('tpx',[('var.set',{'name':'TPs','to':'out'})])
    flow('fpe',[leaf('plugin.event',{'plugin':plug('event',want='door')})],'tpe'); flow('fps',[leaf('plugin.state',{'plugin':plug('state')})],'tps','tpx'); time.sleep(4)
    ev("--es text 'the window opened'"); never('an event with other details is ignored',lambda:var('TPe')!='-',3); ev("--es text 'the door opened'"); expect('a plugin event brings its details',lambda:var('TPe')=='the door opened (door) 3')
    ev('--es state on'); expect('a plugin state turns on',lambda:var('TPs')=='in'); ev('--es state off'); expect('and off again',lambda:var('TPs')=='out'); off('fpe'); off('fps')
if on('order'):
    setv(TOrd='',Tm='a'); task('tin',[('flow.wait',{'s':'6'}),('var.set',{'name':'TOrd','to':'in ','append':'true'})]); task('tout',[('var.set',{'name':'TOrd','to':'out %caller1 ','append':'true'})])
    flow('ford',[leaf('var.is',{'name':'Tm','op':'EQ','value':'b'})],'tin','tout'); time.sleep(3); setv(Tm='b'); time.sleep(1.5); setv(Tm='a'); expect('the After task waits for the first one',lambda:var('TOrd')=='in out profile=exit:ford ',14); off('ford')
    setv(TOrd='',Tm='a'); flow('ford',[leaf('var.is',{'name':'Tm','op':'EQ','value':'b'})],'tin','tout',inOrder=False); time.sleep(3); setv(Tm='b'); time.sleep(1.5); setv(Tm='a'); expect('unless the flow says not to',lambda:var('TOrd')=='out profile=exit:ford in ',14); off('ford')
    setv(TTidy='0'); task('ttidy',[('var.add',{'name':'TTidy','by':'1'})]); flow('ftidy',[leaf('var.is',{'name':'Tm','op':'EQ','value':'zz'})],None,'ttidy',exitOnStart=True); never('switching it on later isn\'t a start',lambda:var('TTidy')!='0',5)
    sh(f'run-as {P} kill -9 {pid()}'); time.sleep(2); sh(f'am start -n {P}/{C}.ui.MainActivity'); back(); expect('tidies up once Flowrivo starts',lambda:var('TTidy')=='1',25); off('ftidy')
if on('outside'):
    task('tcli',[('flow.wait',{'s':'1'}),('flow.return',{'value':'%par1 and %num from %caller1'})]); cli=lambda x:sh(f'am broadcast -n {P}/{C}.system.ExternalReceiver -a {C}.RUN_TASK {x}').split('\n')[-1]
    r=cli('--es task tcli'); ok('refused until it\'s allowed','result=2' in r and 'Allow other apps' in r,r); sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page settings'); time.sleep(3)
    for i in range(12):
        if at('Allow other apps'): break
        sh('input swipe 500 1500 500 600 300'); time.sleep(.8)
    q=at('Allow other apps'); sh(f'input tap {q[0]} {q[1]}') if q else print('FAIL the switch was not found'); time.sleep(.3)  # tasks may not change this one
    r=cli('--es task tcli --es par1 hi --ei num 5'); ok('a computer gets the answer','result=1' in r and 'hi and 5 from external' in r,r); r=cli('--es task nope'); ok('and the reason when it can\'t','result=2' in r and 'no task called' in r,r)
    task('tslow',[('flow.wait',{'s':'20'})]); r=cli('--es task tslow'); ok('long tasks carry on by themselves','result=3' in r,r)
    sh(f"am start -a android.intent.action.CREATE_SHORTCUT -n {P}/{C}.system.PickTaskActivity"); time.sleep(3); t=[a.get('text') for a in nodes()]; top='Choose a task' in t
    # The case files leave hundreds of tasks behind, listed by name.
    for i in range(25):
        if 'tcli' in t: break
        sh('input swipe 500 1500 500 500 150'); time.sleep(.4); t=[a.get('text') for a in nodes()]
    ok('launchers can offer tasks',top and 'tcli' in t,str(t)[:200]); sh('input keyevent 4')
    x=gzip.compress(b'<TaskerData sr="" dvi="1" tv="6.2"><Task sr="task1"><id>1</id><nme>From a link</nme><Action sr="act0" ve="7"><code>548</code><Str sr="arg0" ve="3">hi</Str></Action></Task></TaskerData>')
    sh(f"am start -a android.intent.action.VIEW -d taskertask://{base64.urlsafe_b64encode(x).decode()}"); time.sleep(4); t=[a.get('text') for a in nodes()]; ok('a shared link opens the import page','From a link' in str(t),str(t)[:300]); sh('input keyevent 4'); run('back to normal',[['fl.setting',{'name':'allowExternal','value':'false'}]])
if on('legal'):
    for pg,w in (('privacy','What can leave the phone'),('licences','BeanShell')):
        sh(f'am start -n {P}/{C}.ui.MainActivity --es page {pg}'); time.sleep(3); t=str([a.get('text') for a in nodes()]); ok(f'{pg} page',w in t,t[:200])
    p=at('jsoup'); 
    if p: sh(f'input tap {p[0]} {p[1]}'); time.sleep(2); ok('a licence opens in full','Jonathan Hedley' in str(nodes()))
print('crash:',sh('logcat -d -b crash | tail -5')[:400] or 'none')
