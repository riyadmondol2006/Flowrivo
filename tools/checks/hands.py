"""Every kind of picker, nested conditions, import review, sharing, search, Health check, recipes, one action, folding: used by hand, then read back.
Run seed.py first. Usage: hands.py <port> <token file> <serial> [mix,pick,sound,cond,import,share,search,health,recipes,one,fold,settings,quick]   Pictures: shots/hd-*"""
from ui import *
tall()
W=lambda: api('/api/workspace')
def args(t,i=0): return [x for x in W()['tasks'] if x['id']==t][0]['steps'][i].get('args',{})
def targs(f): return [x for x in W()['flows'] if x['id']==f][0]['trigger']['children'][0].get('args',{})
def step(i,t,a={}): api(f'/api/task/{i}','PUT',{'id':i,'name':i,'steps':[{'id':i+'s','type':t,'args':a}]}); page('task/'+i,1.8)
def trig(i,t,a={}): api(f'/api/flow/{i}','PUT',{'id':i,'name':i,'enabled':False,'trigger':{'id':i+'g','children':[{'kind':'trigger','id':i+'t','type':t,'args':a}]}}); page('flow/'+i,1.8)
def title(t,trigger=False): return next((x['title'] for x in SPEC['triggers' if trigger else 'actions'] if x['id']==t),t)
SPEC=api('/api/specs'); every=[(x['id'],f) for x in SPEC['actions'] for f in x['fields']]
def first(kind,want=lambda x,f: True): return next(((i,f) for i,f in every if f['type']==kind and not f['advanced'] and want(i,f)),(None,None))
def field(kind,icon,go,ok,want=lambda x,f: True):
    """Opens an action that has this kind of field, uses its button, and looks at what was saved."""
    i,f=first(kind,want)
    if not i: print('FAIL no action has a',kind); return
    step('hp',i); tap(title(i),1.2); tap(icon if icon else f['label'],2); shot('hd-'+kind.lower()); go(); expect(f'{kind.lower()} picker, in {title(i)}',lambda: ok(args('hp').get(f['key'],'')),6); print('     got',repr(args('hp').get(f['key'],''))[:120]); [sh('input keyevent 4') or time.sleep(.6) for _ in range(2)]
HI=int(re.findall(r'x(\d+)',sh('wm size'))[-1]); LOW=HI-150 # What ends below this may hide under the navigation bar.
def texts(): return [n.get('text') or n.get('content-desc') for n in tree().iter('node') if n.get('text') or n.get('content-desc')]
if on('pick'):
    sh('echo hello > /sdcard/Download/aa-note.txt; mkdir -p /sdcard/Download/aa-folder'); sh('content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:'); r=re.findall(r'_id=(\d+)',sh('content query --uri content://com.android.contacts/raw_contacts --projection _id'))
    if r: sh(f'content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{r[-1]} --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:Ada\\ Tester; content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{r[-1]} --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:5550100')
    def doc():
        if not find('aa-note.txt'): tap('Show roots') and tap('Downloads',1.5)
        tap('aa-note.txt',2)
    def folder():
        for _ in range(4): # The list of folders is sometimes read half filled. Moving it a little makes Android describe it afresh.
            if find('aa-folder') or tap('Download',1.5): break
            sh('input swipe 500 1500 500 1300 200'); time.sleep(1)
        tap('aa-folder',1.5); tap('SELECT',1.5) if sdk<28 else ((tap('USE THIS FOLDER',1.5) or tap('Use this folder',1.5)),(tap('ALLOW',1.5) or tap('Allow',1.5)))
    APP='Chrome' if 'com.android.chrome' in sh('pm list packages') else 'Calendar'
    field('APP',None,lambda: tap('Search apps',.6) and typ(APP) is None and (tap(APP,1.2,nth=0 if not find(APP,nth=1) else 1), tap('Done',1.5) if find('Choose apps') else None),lambda v: APP.lower() in v)
    field('ICON',None,lambda: tap('moon',1.5) or tap('star',1.5),lambda v: v in ('moon','star')); field('COLOR','Pick a colour',lambda: tap('Purple') and tap('OK',1.2),lambda v: v.upper()=='#8E24AA')
    field('TIME','Pick a time',lambda: tap('Type it') and tap('OK',1.2),lambda v: re.match(r'\d\d:\d\d',v)) if first('TIME')[0] else None
    field('FILE','Browse',doc,lambda v: v.endswith('aa-note.txt')); field('FOLDER','Browse',folder,lambda v: v.endswith('aa-folder'));
    field('CONTACT','Choose a contact',lambda: tap('Ada Tester' if find('Ada Tester') else 'Zoe Tester',2),lambda v: '555' in v.replace('-','')); field('PLACE','Pick on a map',lambda: (time.sleep(2),sh('input tap 540 1300'),time.sleep(1.5),shot('hd-map'),tap('Done',1.5)),lambda v: ',' in v) if first('PLACE')[0] else None
    trig('hw','net.wifi'); tap(title('net.wifi',True),1.5); shot('hd-wifi'); u=[t for t in texts() if t.startswith('Use "')]; tap(u[0]) if u else print('note: no Wi-Fi name to offer here'); tap('Done',1); print('     wifi',targs('hw'))
    trig('hb','net.bt_connected'); tap(title('net.bt_connected',True),1.5); shot('hd-bluetooth'); tap('Back')
    trig('hm','place.near'); tap(title('place.near',True),1.5); tap('Pick on a map',3); sh('input tap 540 1200'); time.sleep(1.5); shot('hd-place'); tap('Done',1.5); tap('Done',1.5); expect('a place for a trigger',lambda: ',' in targs('hm').get('place',''),4)
if on('sound') or which is None:
    def sound():
        if tap('Pixel Sounds',2): tap('Drip',1.5); shot('hd-sound2'); tap('SAVE',2) or tap('Save',2); find('SAVE') and tap('SAVE',2); print('     then',texts()[:6]); shot('hd-sound3')
        else: tap(texts()[4],1); tap('OK',1.5)
    field('SOUND','Choose a sound',sound,lambda v: v.startswith('content:'))
if on('cond'):
    step('hc','var.set',{'name':'x','to':'1'}); tap(title('var.set'),1.2); tap('Condition, errors and label',1.2); sh('input swipe 500 1700 500 900 300'); time.sleep(.8); tap('Only run if',1.2); sh('input swipe 500 1700 500 700 300'); time.sleep(.8); tap('Add another check',1.2); tap('Add group',1.2); shot('hd-cond')
    l=[n for n in tree().iter('node') if n.get('class','').endswith('EditText') and 'Check this' in words(n)]; print('     checks on screen',len(l)); b=box(l[0]) if l else None
    if b: sh(f'input tap {b[0]+120} {(b[1]+b[3])//2}'); typ('%BATT'); sh('input keyevent 111')
    c=lambda: W()['tasks'][[t['id'] for t in W()['tasks']].index('hc')]['steps'][0].get('cond',{}); expect('a group inside a group is saved',lambda: c().get('kind')=='group' and any(x.get('kind')=='group' for x in c()['items']),4); expect('typed text lands in one check',lambda: json.dumps(c()).count('%BATT')==1,3); tap('All of these'); shot('hd-mode'); tap('None of these',1); print('     mode',c().get('mode')); [sh('input keyevent 4') or time.sleep(.5) for _ in range(2)]
    trig('hi','sms.received'); tap(title('sms.received',True),1.5); tap('Only if'); typ('%sms_text~*hello*'); sh('input keyevent 111'); time.sleep(.5); tap('Done',1.5); expect('Only if on a trigger',lambda: 'hello' in targs('hi').get('_if',''),4)
if on('import'):
    for f in ('actions.prj.xml','backup.xml'):
        subprocess.run(A+['push',HERE+'/../../app/src/test/resources/tasker/'+f,'/sdcard/Download/'+f],capture_output=True); sh(f'am start -a android.intent.action.VIEW -t text/xml -d file:///sdcard/Download/{f} -n {P}/{C}.ui.OpenFileActivity'); time.sleep(4); shot('hd-import-'+f[:4]); sh('input swipe 500 1900 500 500 300'); time.sleep(1); shot('hd-import2-'+f[:4]); n=len(W()['tasks'])
        for _ in range(8):
            if find('Import',nth=1) or find('Every flow arrives switched off, so nothing runs until you say so.'): break
            sh('input swipe 500 1900 500 500 200'); time.sleep(.6)
        l=sorted((box(x) for x in tree().iter('node') if x.get('text')=='Import'),key=lambda b:b[1]); l and sh('input tap %d %d'%((l[-1][0]+l[-1][2])//2,(l[-1][1]+l[-1][3])//2)); expect(f'{f} is imported',lambda: len(W()['tasks'])>n,10); time.sleep(1); shot('hd-imported-'+f[:4])
if on('share'):
    # The Android 8.1 emulator has nobody else to share with, so the file comes straight back to us.
    page('flow/fnight',2); tap('More'); tap('Share',3); shot('hd-share'); expect('the share sheet opens',lambda: 'chooser' in sh('dumpsys activity activities | grep -iE "topResumed|mResumed"').lower() or 'intentresolver' in sh('dumpsys activity activities | grep -iE "topResumed|mResumed"').lower() or sdk<28 and 'ShareActivity' in sh('logcat -d -b events | grep am_create_activity | tail -4'),5); sh('input keyevent 4'); time.sleep(1)
if on('search'):
    page('search',1.5); tap('Names, steps, notes, values'); typ('porch'); time.sleep(.8); shot('hd-search'); expect('search finds a value inside a step',lambda: says('Wind down'),4); tap('Wind down',1.5); expect('and opens it',lambda: says('For each'),4); page('search',1.2); tap('Names, steps, notes, values'); typ('zzzz'); expect('and says when nothing matches',lambda: says('Nothing matches'),4)
if on('health'):
    sh(f'appops set {P} SYSTEM_ALERT_WINDOW ignore; cmd notification disallow_listener {P}/{C}.system.NoteListener'); api('/api/flow/hn','PUT',{'id':'hn','name':'Needs notifications','enabled':True,'trigger':{'id':'hng','children':[{'kind':'trigger','id':'hnt','type':'note.posted','args':{}}]},'enterTaskId':'tday'}); page('more',1.5); shot('hd-more'); page('health',2.5); shot('hd-health'); expect('it names what is missing and who needs it',lambda: says('Needs attention','Needs notifications'),5)
    tap('Allow',2.5); shot('hd-health2'); print('     tapping Allow opens',sh('dumpsys activity activities | grep -m1 -iE "topResumed|mResumed"')[-90:]); sh('input keyevent 4'); sh(f'appops set {P} SYSTEM_ALERT_WINDOW allow; cmd notification allow_listener {P}/{C}.system.NoteListener'); time.sleep(1.5); page('health',2); expect('and is content again',lambda: (lambda x: 'Health check' in x and 'Needs notifications' not in x and 'Show dialogs' not in x)(words(tree())),6) # Imported tasks may still ask for a call screening role or an owner.
if on('recipes'):
    def add(i,fill=()):
        page('recipe/'+i,1.5); [ (tap(l,.8), sh('input keyevent KEYCODE_MOVE_END'), typ(v), sh('input keyevent 111'), time.sleep(.4)) for l,v in fill ]; n=len(W()['flows'])
        for _ in range(5):
            b=find('Add and turn on')
            if b and b[3]<LOW: break
            sh(f'input swipe 500 {HI*3//4} 500 {HI*3//10} 250'); time.sleep(.7)
        shot('hd-r-'+i); tap('Add and turn on',2); expect(f'recipe {i} makes a flow that is on',lambda: len(W()['flows'])==n+1 and [f for f in W()['flows'] if f.get('order')==max(x.get('order',0) for x in W()['flows'])][-1].get('enabled',True),5)
    add('shake'); add('charged'); add('morning'); add('webhook'); add('forward',[('To address','https://example.com/t')]); add('car',[("Car's Bluetooth",'MyCar')]); add('cleanup'); add('work',[('Work','23.8,90.4')])
if on('one'):
    n=len(W()['tasks']); page('tasks',1.5); tap('Sort and select'); shot('hd-menu'); tap('Run one action',1.5); [tap(x) for x in texts() if x.startswith('Search ')][:1]; typ('Set variable'); sh('input keyevent 111'); time.sleep(.8); tap('Set variable',1.5,nth=1) or tap('Set variable',1.5); tap('Variable'); typ('OneShot'); tap('Value'); typ('42'); sh('input keyevent 111'); time.sleep(.5); shot('hd-one'); tap('Run it',2); expect('one action runs without a task',lambda: api('/api/variables').get('OneShot')=='42' and len(W()['tasks'])==n,5); expect('and says so',lambda: 'Worked the last time' in words(tree()),5); shot('hd-one2'); tap('Make it a task',2); expect('and can be kept',lambda: len(W()['tasks'])==n+1,4)
if on('fold'):
    page('task/tnight',2); hold('Do Not Disturb'); tap('More'); shot('hd-stepmenu'); expect('a step can run on its own',lambda: says('Run only this'),3); sh('input keyevent 4'); time.sleep(1); sh('input keyevent 4'); time.sleep(1); l=[t for t in ('Fold If','Fold For each') if tap(t,1)]; shot('hd-fold'); expect('folding hides what is inside',lambda: not says('Notification') and says('folded'),4)
    b=find('Drag to move If'); c=find('Drag to move For each'); before=[s['type'] for s in [t for t in W()['tasks'] if t['id']=='tnight'][0]['steps']]
    if b and c: x=(b[0]+b[2])//2; y=(b[1]+b[3])//2; z=(c[1]+c[3])//2; drag(x,y,z+50); time.sleep(1.2)
    k=lambda: [s['type'] for s in [t for t in W()['tasks'] if t['id']=='tnight'][0]['steps']]; expect('a folded If moves with everything in it',lambda: k().index('flow.for')<k().index('flow.if')<k().index('flow.endif') and sorted(k())==sorted(before) and k()[-1]=='flow.endif',4); tap('More'); tap('Unfold everything',1); expect('and unfolds',lambda: says('Notification'),3); tap('Set variable',1.2); sh('input swipe 500 1700 500 700 300'); time.sleep(.6); shot('hd-label'); tap('Pick a colour'); tap('Red'); tap('OK',1); expect('a label takes a colour',lambda: 'E53935' in json.dumps(W()['tasks']),4); tap('Done',1); shot('hd-labelled')
if on('mix'):
    page('task/tnight',2); hold('Do Not Disturb'); page('task/tday',2); expect('another task opens without the first one\'s ticks',lambda: not says('1 selected') and says('Back to normal'),4); page('flow/fnight',1.5); page('flow/fcar',1.5); page('home',1); expect('and no name was changed',lambda: {'Wind down','Back to normal'}<={t['name'] for t in W()['tasks']} and {'Quiet nights','In the car'}<={f['name'] for f in W()['flows']},3)
if on('settings') or on('quick'):
    def to(k):
        if 'mInputShown=true' in sh('dumpsys input_method'): sh('input keyevent 4'); time.sleep(.8) # A swipe that starts on the keyboard moves nothing.
        for _ in range(14):
            b=find(k)
            if b and b[3]<LOW: return True
            sh(f'input swipe 500 {HI*7//10} 500 {HI*3//8} 200'); time.sleep(.6)
    if on('settings'): page('settings',1.5); expect('Settings has a Bluetooth scan time',lambda: to('Scan for Bluetooth every'),40); shot('hd-set1'); expect('and Google Drive',lambda: to('Client secret'),40); tap('Client id'); typ('test-client'); shot('hd-drive'); tap('Save',1.2); expect('a client id is kept',lambda: find('Forget Client id') is not None,4); tap('Forget Client id',1); expect('and can be forgotten',lambda: find('Forget Client id') is None,4)
    if on('settings'):
        pref=lambda k: next((a or b for a,b in re.findall(rf'name="{k}"(?: value="([^"]*)"|>([^<]*)<)',sh(f'run-as {P} cat shared_prefs/settings.xml'))),None)
        page('home',1); page('settings',1.5); expect('there is a limit on kept runs',lambda: to('Runs to keep'),40); tap('Runs to keep',.8); sh('input keyevent KEYCODE_MOVE_END; input keyevent 67 67 67 67'); time.sleep(1); shot('hd-number'); find('Use 10 or more') or sh('input swipe 500 900 500 600 300'); expect('a number can be cleared, and it says what fits',lambda: find('Use 10 or more') is not None,4); typ('60'); expect('and written again',lambda: pref('keepRuns')=='60' and find('Use 10 or more') is None,5); sh('input keyevent KEYCODE_MOVE_END; input keyevent 67 67'); typ('200'); sh('input keyevent 111')
        expect('there is a broker',lambda: to('Server'),40); tap('Server',.8); sh('input keyevent KEYCODE_MOVE_END; input keyevent '+'67 '*24); typ('broker.example'); expect('a name can be typed in one go',lambda: pref('mqttHost')=='broker.example',5); shot('hd-broker'); sh('input keyevent KEYCODE_MOVE_END; '+'input keyevent 67; '*14); sh('input keyevent 111')
        run('ext',[['fl.setting',{'name':'allowExternal','value':'false'}]]); page('home',1); page('settings',1.5); to('Allow other apps'); a=find('Allow other apps'); tap('Allow other apps',1.5); b=find('Allow other apps'); expect('a switch far down leaves you where you are',lambda: a and a==b and pref('allowExternal')=='true',4); tap('Allow other apps',1)
    page('quick',1.5); tap('First button',1.2); [find('Wind down') or sh(f'input swipe 500 {HI*7//10} 500 {HI*45//100} 150') or time.sleep(.5) for _ in range(30)]; tap('Wind down',1.5); shot('hd-quick'); expect('a button chosen in Quick access is on the notification',lambda: '"Wind down"' in sh(f"dumpsys notification --noredact | grep -A60 'pkg={P} '"),8)
