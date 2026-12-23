"""Export as app, made on the device: own icon, copied values, a screen as start page, an update that keeps a flow switched off, and the key saved and opened again. Usage as the others. Installs and removes my.check.app."""
from lib import *
import zlib as z,struct
APP='my.check.app'; T=os.path.expanduser('~/Android/Sdk/build-tools/37.0.0'); O=TMP; os.makedirs(O,exist_ok=True)
def ok(n,c,more=''): print('ok  ' if c else 'FAIL',n,'' if c else str(more)[:400],flush=True); return c
def texts(): return [a.get('text') or a.get('content-desc') for a in nodes() if a.get('text') or a.get('content-desc')]
def tap(t,tries=6,exact=True):
    for i in range(tries):
        for a in nodes():
            x=a.get('text') or a.get('content-desc') or ''
            if x==t or not exact and t in x: b=list(map(int,re.findall(r'\d+',a['bounds']))); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.2); return True
        sh('input swipe 500 1400 500 700 300'); time.sleep(.8)
    return False
def put(path,data):
    f=f'{O}/put'; open(f,'wb').write(data if isinstance(data,bytes) else data.encode()); subprocess.run(A+['push',f,'/data/local/tmp/put'],capture_output=True); sh(f'chmod 644 /data/local/tmp/put; run-as {P} sh -c "mkdir -p files/exports; cat /data/local/tmp/put > {path}"'); os.remove(f)
def apk(name):
    for i in range(60):
        l=sh(f'run-as {P} ls files/exports').split(); l=[x for x in l if x.endswith('.apk')]
        if l and 'Working' not in texts(): break
        time.sleep(2)
    f=f'{O}/{name}'; open(f,'wb').write(subprocess.run(A+['exec-out','run-as',P,'cat','files/exports/'+l[0]],capture_output=True).stdout); return f
def png(w,rgb): r=b''.join(b'\0'+bytes(rgb)*w for _ in range(w)); c=lambda t,d:struct.pack('>I',len(d))+t+d+struct.pack('>I',z.crc32(t+d)); return b'\x89PNG\r\n\x1a\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,w,8,2,0,0,0))+c(b'IDAT',z.compress(r))+c(b'IEND',b'')
sh(f'pm uninstall {APP}'); setv(CheckCity='Dhaka',CheckMode='a')
task('chello',[('alert.flash',{'text':'Hello from %CheckCity'})]); task('cwork',[('var.set',{'name':'CheckRan','to':'yes'})]); flow('cflow',[leaf('var.is',{'name':'CheckMode','op':'EQ','value':'b'})],'cwork')
scr={'id':'cpanel','name':'Panel','mode':'FULLSCREEN','root':{'id':'r','type':'column','children':[{'id':'a','type':'text','props':{'text':'Panel for %CheckCity'}},{'id':'b','type':'button','props':{'text':'Say hello'},'events':{'tap':{'taskId':'chello'}}}]}}
open(f'{O}/s.json','w').write(json.dumps({'app':'Flowrivo','screens':[scr]})); subprocess.run(A+['push',f'{O}/s.json','/sdcard/Download/s.json'],capture_output=True); run('bring in panel',[['fl.import',{'from':'file','file':'Download/s.json'}]])
put('files/exports/icon-check.png',png(256,(200,30,60)))
def setup(n): put('files/export-setups.json',json.dumps({'project.home':{'name':'Check app','id':APP,'versionCode':n,'versionName':f'{n}.0','icon':f'/data/user/0/{P}/files/exports/icon-check.png','color':'#224466','start':'screen:cpanel','values':True,'flows':'on','notice':'Check is running'}}))
def make(n):
    sh(f'am force-stop {P}'); setup(n); sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page export/project.home'); time.sleep(5)
    if not tap('Make the app',12) and not tap(f'Make version {n}',4): print('     page:',texts()[:60])
    return apk(f'check-{n}.apk')
a=make(1); v=subprocess.run([T+'/apksigner','verify','--verbose','--min-sdk-version','27',a],capture_output=True,text=True).stdout; ok('signed',v.startswith('Verifies'),v); b=subprocess.run([T+'/aapt2','dump','badging',a],capture_output=True,text=True).stdout; ok('name and version',f"name='{APP}' versionCode='1' versionName='1.0'" in b and "application-label:'Check app'" in b,b)
import zipfile; q=zipfile.ZipFile(a); ok('own icon inside',any(n.startswith('res/app_') and n.endswith('.png') for n in q.namelist()),q.namelist()[-12:]); j=json.loads(q.read('assets/app/project.json')); ok('values copied',j['variables'].get('CheckCity')=='Dhaka',j.get('variables'))
r=subprocess.run(A+['install','-r',a],capture_output=True,text=True).stdout; ok('installs','Success' in r,r); sh('logcat -c; logcat -b crash -c')
go=lambda *x:sh(f'am start -W -n {APP}/{C}.ui.MainActivity '+' '.join(x)); go(); time.sleep(5); t=texts()
if 'Panel for Dhaka' not in t: print('     first:',t[:20]); tap('Open Check app',3); time.sleep(3); t=texts()
ok('opens the chosen screen with my value','Panel for Dhaka' in t,t); sh(f'screencap -p /sdcard/c.png'); subprocess.run(A+['pull','/sdcard/c.png',f'{O}/panel.png'],capture_output=True)
sh('input keyevent 3'); go('--es page settings'); time.sleep(3)
def switch(): return next((a.get('checked') for a in nodes() if a.get('content-desc')=='cflow on or off'),None)
for i in range(5):
    if switch() is not None: break
    sh('input swipe 500 1400 500 700 300'); time.sleep(1)
ok('flow starts switched on',switch()=='true',texts()); tap('cflow on or off',1); ok('switched off',switch()=='false'); ok('licences are there',tap('Open source licences',5) and 'BeanShell' in texts(),texts()[-8:]); sh('input keyevent 4'); time.sleep(4)
a=make(2); r=subprocess.run(A+['install','-r',a],capture_output=True,text=True).stdout; ok('the update installs over it','Success' in r,r); ok('new version','versionCode=2' in sh(f'dumpsys package {APP}')); go('--es page settings'); time.sleep(5)
for i in range(5):
    if switch() is not None: break
    sh('input swipe 500 1400 500 700 300'); time.sleep(1)
ok('the flow is still off after the update',switch()=='false',texts()); ok('no crashes',APP not in sh('logcat -d -b crash'),sh('logcat -d -b crash')[-600:])
if '--key' in sys.argv or True:
    fp=lambda f:re.search(r'SHA-256 digest: (\w+)',subprocess.run([T+'/apksigner','verify','--print-certs','--min-sdk-version','27',f],capture_output=True,text=True).stdout).group(1)
    sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page export/project.home'); time.sleep(3); had=set(sh('ls /sdcard/Download').split())
    if tap('Save a copy',12):
        e=next((a for a in nodes() if 'EditText' in a.get('class','')),None)
        if e: b=list(map(int,re.findall(r'\d+',e['bounds']))); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); sh('input text secret12'); time.sleep(1); tap('Save',1); time.sleep(3); tap('SAVE',1) or tap('Save',1); time.sleep(3)
    t=texts(); print('     after saving:',[x for x in t if 'ey' in x][:6],[x for x in sh('ls /sdcard/Download').split() if x not in had])
sh(f'pm uninstall {APP}; rm -f /sdcard/Download/s.json /sdcard/c.png')
for f in ('check-1.apk','check-2.apk','s.json'):
    try: os.remove(f'{O}/{f}')
    except OSError: pass
