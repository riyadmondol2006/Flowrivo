"""Later additions. Names: share (an entry of its own for each flow), lock (projects behind a PIN), countdown (on screens and on a widget), text (copy as text), newest (sorting), asks (inputs filled in on the import page).
Usage: extras.py <port> <token file> <serial> [names,…]. Sets a PIN for a moment, so only on an emulator."""
from lib import *
emulator_only()
def bring(**k): return run('bring',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo',**k})}]])['steps'][-1].get('changed')
def page(p,wait=2.5): sh(f'cmd statusbar collapse; am start -n {P}/{C}.ui.MainActivity --es page {p}'); time.sleep(wait)
PROMPT='Tap to cancel authentication'
def pin(code):
    """Android's question takes a while to come up, and what's typed before its field is ready is lost."""
    for i in range(8):
        e=next((a for a in nodes() if 'EditText' in a.get('class','')),None)
        if e: b=list(map(int,re.findall(r'\d+',e['bounds']))); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}; sleep 1; input text {code}; input keyevent 66'); time.sleep(3)
        elif i>2 and PROMPT not in texts(): return
        if e and PROMPT not in texts(): return
        time.sleep(1)
sh('input keyevent 224; wm dismiss-keyguard; input keyevent 3')
if on('share') and sdk>=29:
    setv(Sa='-',Sb='-')
    for k in 'ab': task('ts'+k,[('var.set',{'name':'S'+k,'to':'%share_text %share_to'})]); flow('fs'+k,[{**leaf('sys.share'),'id':'lshare'+k}],'ts'+k,name='Send to '+k.upper())
    time.sleep(3); d=sh('dumpsys shortcut'); ok('each flow has an entry in the share menu',all('id=share.fs'+k in d for k in 'ab'),re.findall(r'id=share\.\w+',d))
    go=lambda text,x='': sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT {text} {x} -n {P}/{C}.ui.ShareActivity")
    go('one','--es android.intent.extra.shortcut.ID share.fsa'); expect('the entry runs its own flow',lambda:var('Sa').startswith('one')); time.sleep(1); ok('and no other',var('Sb')=='-',var('Sb')); ok('without leaving anything in the variables','lshare' not in var('Sa'),var('Sa'))
    go('two'); expect('the plain entry runs them all',lambda:var('Sa').startswith('two') and var('Sb').startswith('two')); off('fsa'); time.sleep(2); d=sh('dumpsys shortcut'); ok('a flow that is off leaves the menu','id=share.fsa' not in d and 'id=share.fsb' in d); off('fsb')
if on('lock'):
    bring(projects=[{'id':'prv','name':'Private'}],flows=[{'id':'fprv','name':'Secret flow','projectId':'prv','enabled':False,'enterTaskId':'tprv','trigger':{'id':'gprv','children':[{'kind':'trigger','id':'lprv','type':'sys.boot'}]}}],tasks=[{'id':'tprv','name':'Secret task','projectId':'prv','steps':[{'id':'sprv','type':'var.set','args':{'name':'x','to':'1'}}]}])
    page('home'); (tap('Switch project',1) and tap('All projects',1)); there=lambda:any('Secret flow'==t for _ in range(3) for t in texts()+([] if sh('input swipe 500 1400 500 700 300') else [])) and not sh('input swipe 500 700 500 1700 200; input swipe 500 700 500 1700 200'); ok('an open project shows its flow',there(),texts()); sh('locksettings set-pin 1111'); 
    try:
        # The switch sits in the project's own dialog.
        tap('Switch project',1); tap('Edit Private',1); time.sleep(1); ok('it can be locked',tap('Lock this project',3),texts()); subprocess.run([HERE+'/../device.sh',S,'shot',f'lock-dialog-{S}','30%']); tap('Done'); ok('and stays open while you are here',there(),texts())
        # Android tells a page that it was left only once the next app has settled. Coming back before that isn't leaving.
        sh('input keyevent 3'); expect('     the page has stopped',lambda:'mStopped=true' in sh(f'dumpsys activity {P}') and 'mStopped=false' not in sh(f'dumpsys activity {P}'),20); page('home'); ok('after leaving it is shut',not there(),texts())
        page('tasks'); ok('its tasks too','Secret task' not in texts(),texts()); page('task/tprv'); ok('a link into it is stopped','Private is locked' in texts(),texts()); subprocess.run([HERE+'/../device.sh',S,'shot',f'locked-{S}','30%'])
        page('search'); typein('Secret'); ok('search keeps quiet about it',not any(t in('Secret flow','Secret task') for t in texts()),texts())
        r=run('still',[['flow.run_task',{'task':'Secret task'}]]); ok('its tasks still run',r.get('status')=='DONE',r)
        page('task/tprv'); tap('Unlock'); pin('1111'); ok('the PIN opens it','Secret task' in texts(),texts())
    finally: (PROMPT in texts() and sh('input keyevent 4')); sh('locksettings clear --old 1111; locksettings set-disabled true'); sh('input keyevent 224; wm dismiss-keyguard')
if on('countdown'):
    scr=lambda n,mode: {'id':'scr'+n.lower(),'name':n,'mode':mode,'root':{'id':'r'+n,'type':'column','props':{'padding':'16'},'children':[{'id':'c'+n,'type':'countdown','name':'left','props':{'timer':'Tea','size':'40','text':'Nothing on','align':'center','width':'fill'}}]}}
    bring(screens=[scr('Clock','DIALOG'),scr('ClockW','WIDGET')]); run('no',[['wid.timer',{'name':'Tea','m':'1'}],['wid.timer',{'name':'Tea','do':'cancel'}]]); run('show',[['scr.show',{'screen':'Clock'}]]); expect('without a timer it shows its own text',lambda:'Nothing on' in texts())
    secs=lambda:next((int(m[1])*60+int(m[2]) for t in texts() if (m:=re.fullmatch(r'(\d\d):(\d\d)',t))),None)
    run('go',[['wid.timer',{'name':'Tea','m':'2'}]]); time.sleep(1); a=secs(); time.sleep(5); b=secs(); ok('it counts down',a and b and 3<=a-b<=20 and a<=120,(a,b)); subprocess.run([HERE+'/../device.sh',S,'shot',f'countdown-{S}','30%'])
    run('hold',[['wid.timer',{'name':'Tea','do':'pause'}]]); time.sleep(1); a=secs(); time.sleep(3); ok('and stops while paused',a and a==secs(),(a,secs())); run('hide',[['scr.hide',{'screen':'Clock'}]]); sh('input keyevent 3'); time.sleep(1)
    r=run('wu',[['wid.update',{'widget':'ClockW','add':'true'}]]); time.sleep(3); [tap(t,1) for t in ('Add automatically','ADD AUTOMATICALLY','Add to home screen','Add to Home screen','Add') if t in texts()]; time.sleep(4); sh('input keyevent 3'); time.sleep(2)
    # It may already hang on a page of the home screen from an earlier round.
    for way in ('900 1000 100','900 1000 100','100 1000 900','100 1000 900','100 1000 900'):
        if secs() is None: sh(f'input swipe {way} 1000 200'); time.sleep(1.2)
    # The page changes every second, which uiautomator can't stand. Flowrivo reads it without waiting for calm.
    def seen(): run('see',[['ui.read',{'match':'0*:*'}],['var.set',{'name':'Tsec','to':'%scr_text()'}]]); m=re.search(r'\b(0[0-2]):(\d\d)\b',var('Tsec') or ''); return int(m[1])*60+int(m[2]) if m else None
    ok('the widget shows what is left',secs()==a,(a,texts())); run('on',[['wid.timer',{'name':'Tea','do':'resume'}]]); time.sleep(3); a=seen(); time.sleep(6); b=seen(); ok('and counts by itself',a and b and 3<=a-b<=20,(a,b)); subprocess.run([HERE+'/../device.sh',S,'shot',f'countdown-widget-{S}','30%'])
    run('end',[['wid.timer',{'name':'Tea','s':'4','m':'0'}]]); expect('its own text is back at the end',lambda:'Nothing on' in texts(),20)
if on('text'):
    task('ttx',[('var.set',{'name':'Mode','to':'home'}),('alert.flash',{'text':'Hello'})]); flow('ftx',[leaf('power.plugged')],'ttx',name='Greet me'); page('flow/ftx'); tap('More'); ok('a flow can be copied as text',tap('Copy as text',1),texts()); time.sleep(1); run('clip',[['var.set',{'name':'Tclip','to':'%CLIP'}]]); time.sleep(1); v=var('Tclip') or ''; ok('with its name, its trigger and its steps',all(x in v for x in ('Greet me','charging','Hello')),repr(v)[:300]); sh('input keyevent 3'); off('ftx')
if on('newest'):
    bring(tasks=[{'id':f'tn{i}','name':f'Aged {i}','order':50-i,'steps':[]} for i in range(3)]); page('tasks'); tap('Sort and select'); ok('newest first is offered',tap('Newest first',1),texts()); time.sleep(1); l=[t for t in texts() if t.startswith('Aged')]; ok('and sorts by age',l==['Aged 2','Aged 1','Aged 0'],l or texts()); tap('Sort and select'); tap('My own order',1)
if on('asks'):
    j=json.dumps({'app':'Flowrivo','title':'Lamp','tasks':[{'id':'tasks1','name':'Lamp on','params':[{'name':'room','label':'Your room','default':'Hall','ask':True},{'name':'level','label':'How bright','default':'3'}],'steps':[{'id':'as1','type':'var.set','args':{'name':'Trm','to':'%room %level'}}]}]})
    # The page reads the clipboard only while it's on screen, so the text is put there from inside.
    run('clip',[['sys.clip_set',{'text':'%j'}]],inp={'j':j}); page('import'); tap('Paste from clipboard'); time.sleep(2); l=texts(); ok('the import page asks for the open input','Your room' in l and 'How bright' not in l,l); typein('Attic'); sh('input keyevent 4') if sh('dumpsys input_method | grep mInputShown=true') else None; time.sleep(1.5); got=lambda:[t for t in api('/api/workspace')['tasks'] if t['name']=='Lamp on']; [got() or (tap('Import'),time.sleep(2)) for _ in range(3)]
    d=[p['default'] for t in api('/api/workspace')['tasks'] if t['name']=='Lamp on' for p in t['params']]; ok('and the answer lands in the task',len(d)==2 and 'Attic' in d[0] and d[1]=='3',d)
print('crash:',re.findall(r'Process: com.riyadm.Flowrivo',subprocess.run(A+['logcat','-d','-b','crash'],capture_output=True,text=True).stdout) or 'none')
