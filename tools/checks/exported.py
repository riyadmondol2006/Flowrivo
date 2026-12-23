"""Export as app, made on the device: own icon, copied values, a screen with a countdown as start page, nothing of Flowrivo's left in the manifest or behind the icon, and an update that keeps a flow switched off. Usage as the others. Installs and removes my.check.app."""
from lib import *
import zlib as z,struct
APP='my.check.app'; T=os.path.expanduser('~/Android/Sdk/build-tools/37.0.0'); O=TMP; os.makedirs(O,exist_ok=True)
def put(path,data):
    f=f'{O}/put'; open(f,'wb').write(data if isinstance(data,bytes) else data.encode()); subprocess.run(A+['push',f,'/data/local/tmp/put'],capture_output=True); sh(f'chmod 644 /data/local/tmp/put; run-as {P} sh -c "mkdir -p files/exports; cat /data/local/tmp/put > {path}"'); os.remove(f)
def png(w,rgb): r=b''.join(b'\0'+bytes(rgb)*w for _ in range(w)); c=lambda t,d:struct.pack('>I',len(d))+t+d+struct.pack('>I',z.crc32(t+d)); return b'\x89PNG\r\n\x1a\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,w,8,2,0,0,0))+c(b'IDAT',z.compress(r))+c(b'IEND',b'')
sh(f'pm uninstall {APP}'); setv(CheckCity='Dhaka',CheckMode='a')
# A project of its own, since an install can come back with flows from a backup or another check.
step=lambda t,a:[{'id':'s'+t.replace('.',''),'type':t,'args':a}]
scr={'id':'cpanel','name':'Panel','projectId':'kcheck','mode':'FULLSCREEN','root':{'id':'r','type':'column','children':[{'id':'a','type':'text','props':{'text':'Panel for %CheckCity'}},{'id':'c','type':'text','props':{'text':'Opened with %launch_data'}},{'id':'b','type':'button','props':{'text':'Say hello'},'events':{'tap':{'taskId':'chello'}}},{'id':'c','type':'countdown','props':{'timer':'Tea','size':'40','weight':'bold','text':'No tea yet'}},{'id':'d','type':'button','props':{'text':'Make tea'},'events':{'tap':{'taskId':'ctea'}}}]}}
all={'app':'Flowrivo','format':1,'projects':[{'id':'kcheck','name':'Check project','icon':'folder','order':9}],'screens':[scr],'tasks':[{'id':'chello','name':'chello','projectId':'kcheck','steps':step('alert.flash',{'text':'Hello from %CheckCity'})},{'id':'cwork','name':'cwork','projectId':'kcheck','steps':step('var.set',{'name':'CheckRan','to':'yes'})},{'id':'ctea','name':'ctea','projectId':'kcheck','steps':step('wid.timer',{'name':'Tea','m':'2'})}],
 'flows':[{'id':'cflow','name':'cflow','projectId':'kcheck','trigger':{'kind':'group','id':'gc','children':[leaf('var.is',{'name':'CheckMode','op':'EQ','value':'b'})]},'enterTaskId':'cwork'},{'id':'cshare','name':'cshare','projectId':'kcheck','order':1,'trigger':{'kind':'group','id':'gs','children':[leaf('sys.share')]},'enterTaskId':'cwork'}]}
open(f'{O}/s.json','w').write(json.dumps(all)); subprocess.run(A+['push',f'{O}/s.json','/sdcard/Download/s.json'],capture_output=True); r=run('bring in the project',[['fl.import',{'from':'file','file':'Download/s.json'}]]); w=api('/api/workspace')
PR=next((x['id'] for x in w['projects'] if x['name']=='Check project'),None); SC=next((x['id'] for x in w['screens'] if x['name']=='Panel' and x.get('projectId')==PR),None); ok('the project is in',PR and SC,(r.get('message'),PR,SC))
put('files/exports/icon-check.png',png(256,(200,30,60)))
def setup(n): put('files/export-setups.json',json.dumps({f'project.{PR}':{'name':'Check app','id':APP,'versionCode':n,'versionName':f'{n}.0','icon':f'/data/user/0/{P}/files/exports/icon-check.png','color':'#224466','start':f'screen:{SC}','values':True,'flows':'on','notice':'Check is running'}}))
def make(n):
    time.sleep(1.5)  # a change is saved within half a second, and a forced stop doesn't wait for it
    sh(f'am force-stop {P}; run-as {P} sh -c "rm -f files/exports/*.apk"'); setup(n); sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page export/{PR}'); time.sleep(5)
    if not tap('Make the app',12) and not tap(f'Make version {n}',4): print('     page:',texts()[:60])
    return made(f'{O}/check-{n}.apk')
a=make(1); v=subprocess.run([T+'/apksigner','verify','--verbose','--min-sdk-version','27',a],capture_output=True,text=True).stdout; ok('signed',v.startswith('Verifies'),v); b=subprocess.run([T+'/aapt2','dump','badging',a],capture_output=True,text=True).stdout; ok('name and version',f"name='{APP}' versionCode='1' versionName='1.0'" in b and "application-label:'Check app'" in b,b)
import zipfile; q=zipfile.ZipFile(a); ok('own icon inside',any(n.startswith('res/app_') and n.endswith('.png') for n in q.namelist()),q.namelist()[-12:]); j=json.loads(q.read('assets/app/project.json')); ok('values copied',j['variables'].get('CheckCity')=='Dhaka',j.get('variables'))
m=subprocess.run([T+'/aapt2','dump','xmltree','--file','AndroidManifest.xml',a],capture_output=True,text=True).stdout; left=re.findall(r'"([^"]*(?:ShareActivity|app\.shortcuts|system\.Tile\w+|com\.riyadm\.Flowrivo)[^"]*|Flowrivo[^"]*)"',m); ok('no share entry, spare tiles or old name in the manifest','ui.MainActivity' in m and not left,left)
r=subprocess.run(A+['install','-r',a],capture_output=True,text=True).stdout; ok('installs','Success' in r,r); sh('logcat -c; logcat -b crash -c'); sh(f'pm grant {APP} android.permission.POST_NOTIFICATIONS')
go=lambda *x:sh(f'cmd statusbar collapse; am start -W -n {APP}/{C}.ui.MainActivity '+' '.join(x)); go(); time.sleep(5); t=texts()
if 'Panel for Dhaka' not in t: print('     first:',t[:20],sh('dumpsys window | grep -E "mCurrentFocus|mFocusedApp"'));  tap('Open Check app',3); time.sleep(3); t=texts()
ok('opens the chosen screen with my value','Panel for Dhaka' in t,t); secs=lambda:next((int(m[1])*60+int(m[2]) for t in texts() if (m:=re.fullmatch(r'(\d\d):(\d\d)',t))),None)
ok('its countdown waits','No tea yet' in t,t); tap('Make tea',2); time.sleep(1); x=secs(); time.sleep(4); y=secs(); ok('and runs',x and y and 2<=x-y<=20 and x<=120,(x,y)); pic=lambda n:subprocess.run(f'adb -s {S} exec-out screencap -p | magick - -resize 30% {SHOTS}/{n}-{S}.jpg',shell=True); pic('export-panel'); n=sh('dumpsys notification --noredact'); ok('with a notification of its own',re.search(rf'pkg={APP} [^\n]*tag=timer',n),re.findall(rf'pkg={APP} [^\n]*',n)[:3])
time.sleep(1); d=re.findall(r'id=([\w.]+)',(re.findall(rf'Package: {re.escape(APP)} .*?(?=\n\s*Package: |\Z)',sh('dumpsys shortcut'),re.S) or [''])[0]); ok('behind its icon there is only Settings',set(d)=={'app.settings'},d)
sh(f'am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:{APP}'); time.sleep(2.5); pic('export-info'); sh('input keyevent 3'); time.sleep(1); sh('input swipe 540 1900 540 600 200'); time.sleep(2); pic('export-drawer'); e=sh(f'logcat -d | grep -E " E Flowrivo" | tail -4'); ok('nothing went wrong unseen',not e,e)
sh(f'input keyevent 3; am force-stop {APP}'); go('-d https://example.com/here'); time.sleep(5); 'Panel for Dhaka' in texts() or tap('Open Check app',3) and time.sleep(3); t=texts(); ok('what it was opened with is in %launch_data','Opened with https://example.com/here' in t,t)
sh('input keyevent 3'); go('--es page settings'); time.sleep(3)
def switch():
    """The label and the switch are two things on the screen. The state belongs to the one that can be checked."""
    l=nodes(); box=lambda a:list(map(int,re.findall(r'\d+',a['bounds']))); d=next((box(a) for a in l if a.get('content-desc')=='cflow on or off'),None)
    if not d: return None
    x,y=(d[0]+d[2])//2,(d[1]+d[3])//2; c=[a for a in l if a.get('checkable')=='true' and box(a)[0]<=x<=box(a)[2] and box(a)[1]<=y<=box(a)[3]]
    return min(c,key=lambda a:(box(a)[2]-box(a)[0])*(box(a)[3]-box(a)[1]))['checked'] if c else 'no switch found'
for i in range(5):
    if switch() is not None: break
    sh('input swipe 500 1400 500 700 300'); time.sleep(1)
expect('flow starts switched on',lambda:switch()=='true',15); print('     switch:',switch()); tap('cflow on or off',1); expect('switched off',lambda:switch()=='false',8); ok('licences are there',tap('Open source licences',5) and 'BeanShell' in texts(),texts()[-8:]); sh('input keyevent 4'); time.sleep(4)
a=make(2); r=subprocess.run(A+['install','-r',a],capture_output=True,text=True).stdout; ok('the update installs over it','Success' in r,r); ok('new version','versionCode=2' in sh(f'dumpsys package {APP}')); go('--es page settings'); time.sleep(5)
for i in range(5):
    if switch() is not None: break
    sh('input swipe 500 1400 500 700 300'); time.sleep(1)
ok('the flow is still off after the update',switch()=='false',(switch(),texts())); subprocess.run(f'adb -s {S} exec-out screencap -p > {SHOTS}/export-after.png',shell=True); ok('no crashes',APP not in sh('logcat -d -b crash'),sh('logcat -d -b crash')[-600:])
sh(f'pm uninstall {APP}; rm -f /sdcard/Download/s.json /sdcard/c.png')
for f in ('check-1.apk','check-2.apk','s.json'):
    try: os.remove(f'{O}/{f}')
    except OSError: pass
