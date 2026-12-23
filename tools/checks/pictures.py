"""Takes the pictures in docs/images with made-up flows, so the README never shows anybody's own.
Usage: pictures.py <port> <token file> <serial>. Best on a fresh install at 1080x2400."""
from lib import *
emulator_only(); OUT=HERE+'/../../docs/images'; os.makedirs(OUT,exist_ok=True)
S1=lambda i,t,a={},**k:{'id':i,'type':t,'args':a,**k}; T=lambda t,a={},**k:{'kind':'trigger','id':'t'+t.replace('.','')+str(abs(hash(str(a)))%999),'type':t,'args':a,**k}
def G(mode,*c): return {'kind':'group','id':'g'+mode+str(len(c)),'mode':mode,'children':list(c)}
AI={'prompt':'In one sentence, how should I dress for this weather? %http_data'}
tasks=[
 dict(id='tsleep',name='Wind down',icon='moon',tags=['evening'],steps=[S1('a1','snd.dnd',{'mode':'priority'}),S1('a2','flow.if',cond={'kind':'test','left':'%BATT','op':'LT','right':'30'}),S1('a3','alert.notify',{'title':'Charge the phone tonight','text':'%BATT% left'}),S1('a4','flow.else'),S1('a5','disp.brightness',{'level':'15%'}),S1('a6','flow.endif'),S1('a7','flow.for',{'var':'light','items':'hall,kitchen,porch'}),S1('a8','home.assistant',{'url':'http://homeassistant.local:8123','token':'%HassToken','service':'light.turn_off','entity':'light.%light'}),S1('a9','flow.endfor')]),
 dict(id='thome',name='Welcome home',icon='home',steps=[S1('b1','vol.ring',{'level':'80%'}),S1('b2','home.assistant',{'url':'http://homeassistant.local:8123','token':'%HassToken','service':'light.turn_on','entity':'light.hall'}),S1('b3','alert.say',{'text':'Welcome home. It is %TIME'})]),
 dict(id='tcar',name='Drive',icon='car',steps=[S1('c1','vol.media',{'level':'70%'}),S1('c2','media.control',{'do':'play'}),S1('c3','app.launch',{'app':'com.google.android.apps.maps'})]),
 dict(id='tcaroff',name='Parked',icon='place',steps=[S1('d1','media.control',{'do':'pause'})]),
 dict(id='tmorning',name='Morning briefing',icon='sun',tags=['daily'],steps=[S1('e1','net.request',{'url':'https://wttr.in/?format=3'}),S1('e2','ai.ask',AI),S1('e3','alert.say',{'text':'Good morning. %ai_answer'})]),
 dict(id='tlow',name='Save power',icon='battery',steps=[S1('f1','alert.notify',{'title':'Battery at %BATT%','text':'Saving power until you charge'}),S1('f2','disp.brightness',{'level':'20%'})]),
 dict(id='tphoto',name='Tidy screenshots',icon='image',steps=[S1('h1','file.move',{'from':'%file','to':'Documents/Screenshots/'})]),
]
flows=[
 dict(id='fnight',name='Quiet nights',enabled=True,tags=['evening'],restoreOnExit=True,trigger=G('ALL',T('time.between',{'from':'22:30','to':'07:00'}),G('ANY',T('power.plugged'),T('net.wifi',{'ssid':'Home'}))),enterTaskId='tsleep'),
 dict(id='fhome',name='Arriving home',enabled=True,trigger=G('ANY',T('net.wifi',{'ssid':'Home'}),T('net.bt_connected',{'name':'Hallway speaker'})),enterTaskId='thome'),
 dict(id='fcar',name='In the car',enabled=True,trigger=G('ALL',T('net.bt_connected',{'name':'My car'})),enterTaskId='tcar',exitTaskId='tcaroff'),
 dict(id='fmorning',name='Morning briefing',enabled=True,tags=['daily'],trigger=G('ALL',T('time.at',{'at':'07:15','days':'1,2,3,4,5'})),enterTaskId='tmorning'),
 dict(id='flow20',name='Battery running low',enabled=True,trigger=G('ALL',T('power.level',{'from':'0','to':'20'})),enterTaskId='tlow'),
 dict(id='fphoto',name='Tidy screenshots',enabled=False,trigger=G('ALL',T('file.photo',{'folder':'*Screenshots*'})),enterTaskId='tphoto'),
]
n=lambda i,t,p={},c=[],**k:{'id':i,'type':t,'name':i,'props':p,'children':c,**k}
light=lambda i,label,icon,on:n(label,'card',{'flex':'1','gap':'8'},[n('Picture '+i,'icon',{'icon':icon,'color':'primary','size':'28'}),n('Name '+i,'text',{'text':label,'weight':'medium'}),n('Switch '+i,'switch',{'text':'','value':on})])
screen=dict(id='spanel',name='Home panel',mode='FULLSCREEN',root=n('Page','column',{'padding':'20','gap':'14','width':'fill','height':'fill','background':'background'},[
 n('Greeting','text',{'text':'Good evening','size':'30','weight':'bold'}),n('Summary','text',{'text':'2 lights on, 21° inside','color':'muted'}),
 n('Lights','row',{'gap':'12','width':'fill'},[light('1','Living room','light','true'),light('2','Kitchen','food','false')]),
 n('dimt','text',{'text':'Living room brightness','weight':'medium'}),n('dim','slider',{'value':'60','width':'fill'}),
 n('heatt','text',{'text':'Heating','weight':'medium'}),n('heat','segments',{'items':'Off,Eco,Comfort','value':'Eco','width':'fill'}),
 n('tea','card',{'width':'fill'},[n('teat','text',{'text':'Tea timer','color':'muted'}),n('count','countdown',{'timer':'Tea','size':'40','weight':'bold'})]),
 n('go','row',{'gap':'12','width':'fill'},[n('b1','button',{'text':'Movie night','icon':'video','style':'tonal','flex':'1'}),n('b2','button',{'text':'Good night','icon':'moon','flex':'1'})])]))
r=run('demo',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','flows':flows,'tasks':tasks,'screens':[screen]})}]]); print(r.get('status'),r['steps'][-1].get('changed'),r.get('message'))
w=api('/api/workspace')
for f in w['flows']: f['needsReview']=False; f['enabled']=f['id']!='fphoto'; api(f'/api/flow/{f["id"]}','PUT',f)
for t in w['tasks']:
    if t['id'] in('demo',): api(f'/api/task/{t["id"]}','DELETE')
print('left over tasks:',[t['name'] for t in api('/api/workspace')['tasks']])
sh('settings put global sysui_demo_allowed 1'); demo=lambda c:sh(f'am broadcast -a com.android.systemui.demo -e command {c}')
def calm():
    demo('enter'); demo('clock -e hhmm 0915'); demo('battery -e level 100 -e plugged false'); demo('network -e wifi show -e level 4 -e fully true'); demo('network -e mobile hide'); demo('notifications -e visible false')
def pic(name): subprocess.run(f"adb -s {S} exec-out screencap -p | magick - -resize 720x -strip -define png:compression-level=9 -colors 256 {OUT}/{name}.png",shell=True); print('  ',name)
def page(p,wait=2.5): sh(f'am start -n {P}/{C}.ui.MainActivity --es page {p}'); time.sleep(wait)
api('/api/run/tcaroff','POST',{},20); time.sleep(1); rid=(api('/api/runs') or [{}])
calm(); sh('cmd uimode night no'); time.sleep(1); page('home'); page('home')
pic('flows'); page('flow/fnight'); pic('flow'); page('task/tsleep'); pic('task'); page('recipes'); pic('recipes'); page('reference'); pic('reference'); page('screen/spanel',3.5); pic('designer')
run('tea',[['wid.timer',{'name':'Tea','m':'4','show':'false'}],['scr.show',{'screen':'Home panel'}]]); time.sleep(3); calm(); pic('panel'); run('x',[['scr.hide',{'screen':'Home panel'}]]); page('about'); pic('about')
sh('cmd uimode night yes'); time.sleep(2); page('home'); page('home'); pic('flows-dark'); page('task/tsleep'); pic('task-dark'); page('flow/fcar'); pic('flow-dark')
sh('cmd uimode night no'); demo('exit')
