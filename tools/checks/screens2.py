"""Later additions to screens, help and AI. Names: reference (help inside the app), talk (changing a draft by saying what's different, against fakes.py only), events (focus, links, keys),
rows (an imported scene with row layouts, a bar and tabs), share (variables shared with the task that opened a screen), script (the file for a computer's editor).
Usage: screens2.py <port> <token file> <serial> [names,…]"""
from lib import *
import urllib.request
emulator_only()
def bring(what): r=run('bring',[['fl.import',{'from':'text','text':'%j'}]],inp={'j':what if isinstance(what,str) else json.dumps({'app':'Flowrivo',**what})}); return ok('the import went in',r.get('status')=='DONE',r)
def page(p,wait=2.5): sh(f'cmd statusbar collapse; am start -n {P}/{C}.ui.MainActivity --es page {p}'); time.sleep(wait)
def shot(n): subprocess.run([HERE+'/../device.sh',S,'shot',f'{n}-{S}','30%'])
def show(s,**k): return run('show',[['scr.show',{'screen':s,**k}]],t=20).get('status')=='DONE'
def hide(s): run('hide',[['scr.hide',{'screen':s}]],t=20); time.sleep(.6)
def seen(t):
    """Whether something stands out in the space of a text. What's drawn in the colour of its background is in the tree all the same."""
    a=next((a for a in nodes() if t in (a.get('text'),a.get('content-desc'))),None)
    if not a: return False
    x,y,r,b=map(int,re.findall(r'\d+',a['bounds'])); w=(r-x)*3//5-24; h=b-y-24; f=f'{TMP}/seen-{S}.png'
    with open(f,'wb') as o: subprocess.run(A+['exec-out','screencap','-p'],stdout=o)
    v=float(subprocess.run(['magick',f,'-crop',f'{w}x{h}+{x+12}+{y+12}','+repage','-colorspace','Gray','-format','%[fx:maxima-minima]','info:'],capture_output=True,text=True).stdout or 0); os.remove(f); return v>.3
def there(*w): l=texts(); return all(any(x in t for t in l) for x in w)
def spot(t): p=at(t); return p and sh(f'input tap {p[0]} {p[1]}') is not None
sh('input keyevent 224; wm dismiss-keyguard; input keyevent 3')
if on('reference'):
    page('more'); ok('More leads to the reference',tap('Reference'),texts()); time.sleep(1); l=texts(); ok('it counts what is there',any(re.fullmatch(r'\d{3} actions',t) for t in l),l); shot('ref-start')
    typein('torch'); sh('input keyevent 111'); time.sleep(1); ok('a search finds an action',tap('Torch',1),texts()); time.sleep(1); l=texts(); ok('an entry has its fields','Fields' in l and 'Set to' in l and any('Off, On, Toggle' in t for t in l),l); shot('ref-entry')
    sh('input keyevent 4'); time.sleep(1.2); ok('Back returns to the search',there('Torch') and 'Fields' not in texts(),texts())
    task('tref',[('alert.vibrate',{'ms':'10'})]); page('task/tref'); tap('Vibrate',1); time.sleep(1); ok('a step has a help button',tap('Help',1),texts()); time.sleep(1); l=texts(); ok('that opens its own entry','Action, Notify &amp; speak' in l and 'Fields' in l,l); shot('ref-help'); sh('input keyevent 4'); time.sleep(1.2); ok('and Back returns to the form','Help' in texts() and 'Done' in texts(),texts()); sh('input keyevent 4')
    page('reference/a-vol.ring'); l=texts(); ok('what an action needs is there, and that it has it','What it needs' in l and 'Allowed' in l,l)
    page('reference/t-net.wifi'); l=texts(); ok('a link opens one entry',any(t.startswith('Trigger, ') for t in l),l); page('home',1)
if on('talk'):
    # Whatever ports are free, so this can run on several devices at once.
    import fakes,socket; free=[socket.socket() for _ in range(3)]; [x.bind(('127.0.0.1',0)) for x in free]; fakes.HTTP,fakes.MQTT,fakes.TCP=[x.getsockname()[1] for x in free]; [x.close() for x in free]; log=fakes.start(); subprocess.run(A+['reverse',f'tcp:{fakes.HTTP}',f'tcp:{fakes.HTTP}'],capture_output=True)
    r=run('ai',[['code.java',{'code':f'import com.riyadm.flowrivo.*; h=Hub.Companion.getGet();h.getPrefs().setAiProvider("custom");h.getPrefs().setAiBaseUrl("http://localhost:{fakes.HTTP}");h.getPrefs().setAiModel("m1");h.getVault().put("ai.custom","k9");'}]]); ok('the stand-in is set up',r.get('status')=='DONE',r)
    count=lambda:(lambda w:(len(w.get('tasks',[])),len(w.get('flows',[]))))(api('/api/workspace')); was=count(); page('home',1); page('draft')
    typein('Greet%sme%swhen%sthe%sbattery%sis%slow'); sh('input keyevent 111'); time.sleep(.5); tap('Make a draft',2); expect('a first draft appears',lambda:there('Draft from a test','Says hi','made.up'),15); shot('talk-1')
    def say(t): spot('What should change?') or typein(''); time.sleep(.8); sh(f'input text {t}'); time.sleep(.6); spot('Send'); time.sleep(.5); sh('input keyevent 111')
    say('only%son%sweekdays'); expect('a change brings a new one',lambda:there('Changed as you said: only on weekdays'),15); shot('talk-2')
    say('also%sthe%storch%soff'); expect('and another',lambda:there('Changed as you said: also the torch off'),15); time.sleep(1); shot('talk-3')
    q=[json.loads(l[l.index('} {')+2:]) if l.count('} {') and len(l)<3000 else l for l in log if 'chat/completions' in l]; ok('three requests, each with what was said before',len(q)==3,len(q)); ok('nothing was saved so far',count()==was,(was,count()))
    sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(3); ok('turning the phone keeps the conversation',there('torch') or tap('Go back to this one',2),texts()); sh('settings put system user_rotation 0'); time.sleep(3)
    say('nonsense'); time.sleep(3); shot('talk-no'); expect('an answer that makes no sense is refused',lambda:there("couldn't be read"),15); sh('input swipe 500 1100 500 500 300'); time.sleep(1); ok('and the draft stays',tap('Add it, switched off'),texts()); time.sleep(2)
    w=api('/api/workspace'); f=next((f for f in w['flows'] if f['name']=='Draft from a test' and any(t['id']==f.get('enterTaskId') for t in w['tasks'])),{}); t=next((t for t in w['tasks'] if t['id']==f.get('enterTaskId')),{}); types=[x['type'] for x in f.get('trigger',{}).get('children',[])]
    ok('it is kept with every change, switched off',types==['power.level','time.day'] and [s['type'] for s in t.get('steps',[])]==['alert.flash','alert.torch'] and f.get('enabled') is False,(types,t,f.get('enabled'))); shot('talk-4')
    for x in w['tasks']:
        if x['name']=='Draft from a test': api('/api/task/'+x['id'],'DELETE')
if on('events'):
    task('tev',[('var.set',{'name':'Tev','to':'%Tev [%event %value %focused %key_code]'})]); ev=lambda **k:{'taskId':'tev',**k}; setv(Tev='')
    bring({'screens':[{'id':'screv','name':'Ev','mode':'FULLSCREEN','root':{'id':'rev','type':'column','props':{'padding':'16'},'events':{'key':ev(only='volume_up/b',hold=True)},'children':[
        {'id':'ev1','type':'input','name':'one','props':{'label':'First','width':'fill'},'events':{'focus':ev(),'blur':ev()}},{'id':'ev2','type':'input','name':'two','props':{'label':'Second','width':'fill'}},
        {'id':'ev3','type':'text','name':'t','props':{'html':'true','text':'<a href="lights-off">Lights off</a>','size':'24'},'events':{'link':ev(hold=True)}},{'id':'ev4','type':'web','name':'w','props':{'html':'<a href="https://example.com/go" style="font-size:40px">Go there</a>','height':'160','width':'fill'},'events':{'link':ev(only='*example.com*',hold=True)}}]}}]})
    # With nothing playing, the first press of a volume key only opens Android's own slider, and quick ones after it count as the same press.
    press=lambda k:sh(f'input keyevent {k}; sleep 1; input keyevent {k}; sleep 1; input keyevent {k}')
    # Before Android 9 the volume keys change the ringer when nothing plays, and a web page's own texts stay out of the tree.
    def web(): b=list(map(int,re.findall(r'\d+',next(a for a in nodes() if a.get('text')=='Lights off')['bounds']))); sh(f'input tap {b[0]+120} {b[3]+90}')
    vol=lambda:run('vol',[['var.set',{'name':'Tvol','to':'%VOLM' if sdk>=28 else '%VOLR'}]])['steps'][-1]['changed'].get('%Tvol'); show('Ev'); time.sleep(2); shot('events'); v=vol(); sdk<28 and run('ring',[['snd.dnd',{'mode':'all'}],['snd.mode',{'mode':'sound'}],['vol.ring',{'level':'3'}]]); v=vol(); press(24); expect('a chosen key is reported',lambda:'[key volume_up ' in var('Tev') and ' 24]' in var('Tev')); ok('and the phone never sees it',vol()==v,(v,vol())); press(25); time.sleep(1); ok('other keys work as always','volume_down' not in var('Tev') and vol()!=v,(var('Tev'),v,vol())); time.sleep(4); sh('input keyevent 4'); time.sleep(1)
    show('Ev'); time.sleep(1.5); setv(Tev=''); spot('First'); expect('typing starts',lambda:'[focus  true ' in var('Tev')); sh('input text ab'); time.sleep(1); ok('letters belong to the text box','[key' not in var('Tev'),var('Tev')); spot('Second'); expect('and ends with what was typed',lambda:'[blur ab false ' in var('Tev')); sh('input keyevent 111'); time.sleep(1)
    # uiautomator doesn't see into the first web page of an app, so Flowrivo's own Tap does this one.
    spot('Lights off'); expect('a link in text gives its address',lambda:'[link lights-off ' in var('Tev')); r=run('tapweb',[['ui.tap',{'by':'text','what':'Go there'}]],t=20) or web(); ok('words in a web element can be found and tapped',r.get('status')=='DONE',r); expect('and its link gives its address',lambda:'[link https://example.com/go ' in var('Tev')); time.sleep(1); ok('neither was followed',there('Lights off') and P in sh('dumpsys activity activities | grep -m1 -E "ResumedActivity"'),texts()); hide('Ev'); sh('input keyevent 3')
if on('rows'):
    bring(open(HERE+'/../../app/src/test/resources/tasker/scenes.prj.xml').read()); w=api('/api/workspace'); by={t['name']:t for t in w['tasks']}
    api('/api/task/'+by['Chosen']['id'],'PUT',{**by['Chosen'],'steps':[{'id':'c1','type':'var.set','args':{'name':'Tch','to':'%index: %value'}}]}); setv(Tch='')
    run('open',[['list.set',{'name':'things','values':'["Kitchen, small","Hall","Attic"]'}],['scr.show',{'screen':'Files','mode':'fullscreen'}]]); time.sleep(2.5); l=texts(); shot('rows'); ok('the bar and the tabs are there',all(x in l for x in ('My files','On this phone','Pictures','Music')),l); ok('each row has its number and its text',all(x in l for x in ('1.','Kitchen, small','2.','Hall','3.')),l)
    high=int(re.findall(r'x(\d+)',sh('wm size'))[-1]); fits=('My files','Music','By age') if high>2200 else ('My files','Music') # The scene is made for a taller phone, so its last element is below the edge of a short one.
    ok('titles, tabs and a low drop-down can be read on a dark page',[t for t in fits if not seen(t)]==[],[t for t in fits if not seen(t)])
    spot('Hall'); expect('a tapped row says which one',lambda:var('Tch')=='2: Hall'); spot('Music'); expect('and so does a tab',lambda:var('Tch')=='2: Music')
    spot('More'); time.sleep(1); ok('entries without a picture sit in the menu',there('Close','Help'),texts()); spot('Help'); expect('and run their own action',lambda:'OK' in texts() and 'My files' not in texts(),10); sh('input keyevent 4'); expect('Back runs the task that closes it',lambda:'My files' in texts(),10)
    spot('More'); time.sleep(1); spot('Close'); expect('Close takes the page away',lambda:'My files' not in texts(),10); sh('input keyevent 3')
if on('share'):
    task('tsa',[('var.set',{'name':'x','to':'2'}),('list.set',{'name':'l','values':'a,b'})])
    bring({'screens':[{'id':'scrsh','name':'Sh','root':{'id':'rsh','type':'column','props':{'padding':'16'},'children':[{'id':'sh1','type':'text','props':{'text':'x is %x, y is %y'}},{'id':'sh2','type':'switch','name':'y','props':{'text':'Why','var':'y'}},{'id':'sh3','type':'button','props':{'text':'Set x'},'events':{'tap':{'taskId':'tsa'}}}]}}]})
    for on_,want in (('true','2 true a,b then 3'),('false','1 no %l() then 3')):
        setv(Tsh='-',Tshe='-',Tgo='0'); task('tso',[('var.set',{'name':'x','to':'1'}),('var.set',{'name':'y','to':'no'}),('scr.show',{'screen':'Sh','share':on_}),('flow.wait_until',{'test':'%Tgo = 1','timeout':'90'}),('var.set',{'name':'Tsh','to':'%x %y %l()'}),('var.set',{'name':'x','to':'3'}),('scr.wait',{'screen':'Sh'}),('var.set',{'name':'Tshe','to':'%Tsh then %x'})])
        import threading; h=threading.Thread(target=lambda:api('/api/run/tso','POST',{},120)); h.start(); time.sleep(2.5); expect('the page starts with the task\'s values',lambda:'x is 1, y is no' in texts(),8); spot('Set x'); spot('Why'); time.sleep(1); ok('a task it starts changes the page' if on_=='true' else 'without sharing it changes nothing here',('x is 2, y is true' if on_=='true' else 'x is 1, y is true') in texts(),texts())
        setv(Tgo='1'); expect('the waiting task sees it' if on_=='true' else 'nor in the waiting task',lambda:var('Tsh')!='-',15); time.sleep(1.5); ok('and the other way round' if on_=='true' else 'and stays by itself',('x is 3' if on_=='true' else 'x is 1') in ' '.join(texts()),texts()); hide('Sh'); h.join(); ok('as it should be',var('Tshe')==want,var('Tshe'))
if on('script'):
    def get(tok_): 
        r=urllib.request.Request(f'http://localhost:{port}/api/flowrivo.d.ts',headers={'Authorization':'Bearer '+tok_})
        try: x=urllib.request.urlopen(r,timeout=30); return x.status,x.read().decode()
        except urllib.error.HTTPError as e: return e.code,''
    c,t=get(tok); ok('the browser editor hands out the file',c==200 and t.startswith('//') and 'declare function setWifi(' in t and "'alert.notify': {" in t,t[:200]); ok('only with the token',get('x'*48)[0]==401)
    ids={a['id'] for a in api('/api/specs')['actions']}; ok(f'all {len(ids)} actions are in it',all(f"  '{i}': {{" in t for i in ids))
print('crash:',re.findall(r'Process: com.riyadm.Flowrivo',subprocess.run(A+['logcat','-d','-b','crash'],capture_output=True,text=True).stdout) or 'none')
