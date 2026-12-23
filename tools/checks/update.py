"""Updates itself from a pretend releases page on this computer: look, damaged file, cancel, the setting, install, and what's said afterwards.
Usage: update.py <port> <token file> <serial> <newer apk>. Build the newer one with VERSION_CODE=900 tools/build.sh :app:assembleDebug."""
import hashlib,http.server,threading
NEW=__import__('sys').argv.pop(4)
from lib import *
B=open(NEW,'rb').read(); U='http://localhost:18303'; now=dict(tag='v1.0.900',sha=hashlib.sha256(B).hexdigest(),file=B,slow=False); asked=[]
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(s):
        asked.append(s.path); f=now['file']
        if s.path=='/latest': b=json.dumps({'tag_name':now['tag'],'body':"Hello\n\n## What's new\n\n- Reads lists after they scrolled\n- Updates itself\n\n## Check\n\nabc",'assets':[{'name':'Flowrivo.apk','browser_download_url':U+'/app','size':len(f),'digest':'sha256:'+now['sha']}]}).encode()
        else: b=f
        s.send_response(200); s.send_header('Content-Length',str(len(b))); s.end_headers()
        try:
            for i in range(0,len(b),400_000): s.wfile.write(b[i:i+400_000]); time.sleep(.25 if now['slow'] and s.path!='/latest' else 0)
        except OSError: pass
    def log_message(s,*a): pass
srv=http.server.ThreadingHTTPServer(('127.0.0.1',18303),H); threading.Thread(target=srv.serve_forever,daemon=True).start(); subprocess.run(A+['reverse','tcp:18303','tcp:18303'],capture_output=True)
def ver(): return re.search(r'versionName=(\S+)',sh(f'dumpsys package {P}'))[1]
def shot(n): subprocess.run([HERE+'/../device.sh',S,'shot',f'update-{n}','30%'])
def about(): sh(f'am start -n {P}/{C}.ui.MainActivity --es page about'); time.sleep(2)
def saw(t,wait=15): return expect(f'"{t}"',lambda:any(t in x for x in texts()),wait)
x=sh(f'run-as {P} cat shared_prefs/settings.xml').replace('</map>',f'<string name="updateFrom">{U}/latest</string></map>'); subprocess.run(A+['shell',f"run-as {P} sh -c 'cat > shared_prefs/settings.xml; kill -9 {pid()}'"],input=x.encode()); time.sleep(2)
sh(f'appops set {P} REQUEST_INSTALL_PACKAGES default'); old=ver(); about(); back(); about(); shot('idle')
setv(Tup='0'); task('tup',[('var.add',{'name':'Tup','by':'1'})]); flow('fup',[leaf('sys.intent',{'action':'check.UP'})],'tup'); time.sleep(1)
now['tag']='v1.0.1'; about(); tap('Check for updates'); saw('You have the newest version')
good=now['sha']; now.update(tag='v1.0.900',sha='0'*64); tap('Check again'); saw('Flowrivo 1.0.900 is out'); ok('its news is shown',any('Reads lists after they scrolled' in x for x in texts()) and not any('Hello' in x or 'abc' in x for x in texts()),texts()); shot('found')
tap('Download and install'); saw('The download arrived damaged',25); shot('damaged'); now['sha']=good
sh(f'am force-stop {P}'); time.sleep(1); about(); back(); about(); tap('Check again') or tap('Check for updates'); saw('is out')
now['slow']=True; tap('Download and install'); time.sleep(3); shot('loading'); ok('the download can be stopped',tap('Cancel'),texts()); saw('is out'); now['slow']=False
tap('Download and install'); saw('Open the setting',25); shot('leave'); tap('Open the setting'); time.sleep(2); ok("Android's own page opens",'com.android.settings' in sh('dumpsys activity activities | grep -m1 -E "ResumedActivity"')); sh(f'appops set {P} REQUEST_INSTALL_PACKAGES allow; input keyevent 4'); time.sleep(2)
if 'Install' not in texts(): about()
saw('Install'); shot('ready'); tap('Install'); time.sleep(3); shot('confirm'); [tap(t,1) for t in ('Update','UPDATE') if t in texts()]
expect('the new version is in',lambda:ver()=='1.0.900',60); expect('a notification says so',lambda:'Flowrivo 1.0.900 is installed' in sh('dumpsys notification --noredact'),40); back(); time.sleep(3)
sh('am broadcast -a check.UP'); expect('and flows carry on by themselves',lambda:var('Tup')=='1',10); about(); time.sleep(2); ok('About shows it',any('1.0.900' in x for x in texts()),texts()); shot('after')
ok('nothing was downloaded without a tap',asked.count('/app')<=5,asked); print('     was',old,'asked',len(asked)); off('fup'); srv.shutdown()
print('crash:',re.findall(r'Process: com.riyadm.Flowrivo',subprocess.run(A+['logcat','-d','-b','crash'],capture_output=True,text=True).stdout) or 'none')
