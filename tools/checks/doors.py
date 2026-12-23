"""Doors other apps, web pages and the network could use, plus time zones, sleep, kills and rotation. Names: web sms tile zone wait hold ask gate share timer."""
from lib import *

if on('web'):
    setv(Thttp='0'); task('thttp',[('var.add',{'name':'Thttp','by':'1'})]); flow('fhttp',[leaf('net.http',{'port':'18221','path':'/go','token':'s3cret'})],'thttp'); time.sleep(3)
    subprocess.run(A+['forward','tcp:18221','tcp:18221'],capture_output=True)
    def call(u,*h): r=subprocess.run(['curl','-s','-o','/dev/null','-m','15','-w','%{http_code} %{time_total}',*h,'localhost:18221'+u],capture_output=True,text=True).stdout.split(); return r[0],float(r[1])
    for n,u,h,w in (('wrong token','/go?token=x',(),'401'),('no token','/go',(),'401'),('other path','/nope?token=s3cret',(),'404'),('right token','/go?token=s3cret',(),'200'),('bearer','/go',('-H','Authorization: Bearer s3cret'),'200')):
        c,t=call(u,*h); print('ok  ' if c==w and t<3 else 'FAIL','webhook,',n,c,f'{t:.1f}s')
    expect('ran only for the right ones',lambda:var('Thttp')=='2',3); off('fhttp')
if on('sms') and S.startswith('emulator'):
    setv(Tsms='0'); task('tsms',[('var.set',{'name':'Tsms','to':'%sms_from: %sms_text'})]); flow('fsms',[leaf('sms.received',{'text':'*code*','_if':'%sms_from ~ *123*'})],'tsms'); time.sleep(3)
    sh(f"am broadcast -a android.provider.Telephony.SMS_RECEIVED -p {P}"); emu('sms','send','5559999','your code is 1'); never('texts that fail "Only if" are ignored',lambda:var('Tsms')!='0')
    emu('sms','send','5551234','your code is 42'); expect('real text fires',lambda:'5551234: your code is 42' in (var('Tsms') or '')); off('fsms')
    r=run('builtins sms',[['var.set',{'name':'x','to':'%SMSRF|%SMSRB|%SMSRD|%SMSRT'}]]); print('    ',r['steps'][-1].get('changed'))
if on('tile'):
    setv(Ttile='0'); task('ttile',[('var.add',{'name':'Ttile','by':'1'})]); run('make tile',[['fl.tile',{'slot':'3','label':'Doors','long':'ttile'}],['fl.tile',{'slot':'4','label':'Plain'}]])
    sh(f'cmd statusbar add-tile {P}/{C}.system.Tile3'); sh(f'cmd statusbar add-tile {P}/{C}.system.Tile4'); time.sleep(2); sh('input keyevent 3'); time.sleep(1); sh('cmd statusbar expand-settings'); time.sleep(3)
    p=at('Doors')
    if p: sh(f'input swipe {p[0]} {p[1]} {p[0]} {p[1]} 900'); expect('holding a tile runs its task',lambda:var('Ttile')=='1')
    else: print('FAIL tile not found',[a.get('text') or a.get('content-desc') for a in nodes()][:40])
    sh('cmd statusbar collapse'); time.sleep(1); sh('cmd statusbar expand-settings'); time.sleep(3); p=at('Plain')
    if p: sh(f'input swipe {p[0]} {p[1]} {p[0]} {p[1]} 900'); time.sleep(3); t=[a.get('text') for a in nodes()]; print('ok  ' if 'Quick settings tiles' in t else 'FAIL','holding a tile without one opens the Tiles page',[x for x in t if x][:4])
    sh('cmd statusbar collapse')
    r=sh(f'am start -n {P}/{C}.system.TileHeldActivity 2>&1'); print('ok  ' if 'Denial' in r or 'denied' in r.lower() else '??  ','others can\'t start the tile page:',r[-120:].replace('\n',' '))
    sh(f'cmd statusbar remove-tile {P}/{C}.system.Tile3'); sh(f'cmd statusbar remove-tile {P}/{C}.system.Tile4')
if on('zone'):
    setv(Tz='0'); task('tz',[('var.set',{'name':'Tz','to':'%TIME'})]); z0=sh('getprop persist.sys.timezone'); z1='Asia/Tokyo'
    m=int(sh('TZ=JST-9 date +%M'))+int(sh('TZ=JST-9 date +%H'))*60+2; hm=f'{m//60%24:02}:{m%60:02}'; flow('fz',[leaf('time.at',{'at':hm})],'tz'); time.sleep(2)
    sh(f'service call alarm 3 s16 {z1}'); time.sleep(2); print('     zone now',sh('getprop persist.sys.timezone'),'waiting for',hm); expect('time trigger follows the new time zone',lambda:var('Tz')==hm.replace(':','.'),150); sh(f'service call alarm 3 s16 {z0}'); print('     zone back',sh('getprop persist.sys.timezone')); off('fz')
if on('wait'):
    setv(Tw='0'); task('tw',[('var.set',{'name':'Tw','to':'%TIMES'}),('flow.wait',{'s':'100'}),('var.set',{'name':'Tw2','to':'%TIMES'})]); setv(Tw2='0')
    sh('dumpsys battery unplug; input keyevent 223'); time.sleep(1); api('/api/run/tw','POST',{},3); sh('dumpsys deviceidle force-idle'); print('     idle:',sh('dumpsys deviceidle get deep'))
    time.sleep(60); expect('a long wait ends on time while the phone sleeps',lambda:var('Tw2')!='0',75); print('     waited',int(var('Tw2') or 0)-int(var('Tw') or 0),'s'); sh('dumpsys deviceidle unforce; dumpsys battery reset; input keyevent 224; wm dismiss-keyguard')
if on('hold'):
    setv(Th='0'); task('th',[('var.set',{'name':'Th','to':'%TIMES'})]); flow('fh',[leaf('display.state',{'is':'off'},holdSec=90)],'th'); time.sleep(3); sh('dumpsys battery unplug; input keyevent 223'); t0=int(sh('date +%s')); time.sleep(2); sh('dumpsys deviceidle force-idle'); print('     idle:',sh('dumpsys deviceidle get deep'))
    time.sleep(70); expect('screen off for 90 s, while asleep',lambda:var('Th')!='0',60); print('     after',int(var('Th') or 0)-t0,'s'); sh('dumpsys deviceidle unforce; dumpsys battery reset; input keyevent 224; wm dismiss-keyguard'); off('fh')
if on('ask'):
    task('task1',[('ask.input',{'title':'Your name','var':'Tname'}),('var.set',{'name':'Tasked','to':'%Tname'})]); setv(Tasked='0'); sh('input keyevent 3'); api('/api/run/task1','POST',{},3); time.sleep(2.5); sh('input text Ada'); time.sleep(1)
    sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(4); t=[a.get('text') for a in nodes()]; print('ok  ' if 'Ada' in t else 'FAIL','turning the phone keeps what was typed',[x for x in t if x])
    sh('settings put system user_rotation 0'); time.sleep(3); p=at('OK'); sh(f'input tap {p[0]} {p[1]}') if p else None; expect('and it still answers the task',lambda:var('Tasked')=='Ada')
if on('gate'):
    import http.server,threading
    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(s): b=b"<html><body>stranger<script>let say=()=>flowrivo.command('stranger '+location.hash);say();addEventListener('hashchange',say)</script></body></html>"; s.send_response(200); s.send_header('Content-Type','text/html'); s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
        def log_message(s,*a): seen.append(s.path)
    seen=[]; srv=http.server.HTTPServer(('127.0.0.1',18099),H); threading.Thread(target=srv.serve_forever,daemon=True).start(); subprocess.run(A+['reverse','tcp:18099','tcp:18099'],capture_output=True); U='http://localhost:18099/'
    task('tcmd',[('var.set',{'name':'Tcmd','to':'%Tcmd [%command]'})]); setv(Tcmd=''); flow('fcmd',[leaf('fl.command',{'command':'*'})],'tcmd')
    pages={'Own':{'html':"<p>own</p><script>flowrivo.command('own')</script>"},'Shut':{'url':U+'#shut'},'Open':{'url':U+'#open','commands':'true'},'Hop':{'html':f"<p>hop</p><script>flowrivo.command('hop');location.href='{U}#hop'</script>"}}
    pack={'app':'Flowrivo','screens':[{'id':'scrgate'+n.lower(),'name':'Gate'+n,'mode':'DIALOG','root':{'id':'r'+n,'type':'column','children':[{'id':'w'+n,'type':'web','name':'web','props':{'height':'240','width':'fill',**p}}]}} for n,p in pages.items()]}
    print('     import',run('imp',[['fl.import',{'from':'text','text':json.dumps(pack)}]])['steps'][-1].get('changed'))
    for n in pages:
        k=len(seen); r=run('show',[['scr.show',{'screen':'Gate'+n}]],t=15); time.sleep(4); 
        run('hide',[['scr.hide',{'screen':'Gate'+n}]],t=15); time.sleep(1); print('    ',n,r.get('status'),r.get('message'),'page loads:',len(seen)-k)
    v=var('Tcmd') or ''; print('     commands:',v); same=lambda n,c: print('ok  ' if c else 'FAIL',n,flush=True)
    same('only chosen pages can send commands','[own]' in v and '[hop]' in v and '#open' in v and '#shut' not in v and '#hop' not in v); setv(Tcmd='')
    # A step inside one page starts no page, and the page may still speak afterwards.
    run('show',[['scr.show',{'screen':'GateOpen'}]],t=15); time.sleep(3); run('step',[['scr.web',{'screen':'GateOpen','element':'web','do':'url','value':U+'#step'}]],t=15); time.sleep(2); v=var('Tcmd') or ''; same('a page may speak after a step inside itself','#step' in v); run('hide',[['scr.hide',{'screen':'GateOpen'}]],t=15); setv(Tcmd='')
    # Which script runs first is a matter of luck, so luck gets several tries.
    for n in range(6): run('show',[['scr.show',{'screen':'GateHop'}]],t=15); time.sleep(2.5); run('hide',[['scr.hide',{'screen':'GateHop'}]],t=15); time.sleep(.5)
    v=var('Tcmd') or ''; same(f"a stranger's page never gets through, {v.count('[hop]')} of 6 of our own did",'stranger' not in v and v.count('[hop]')==6); setv(Tcmd='',Tpow='-')
    # A page that may run tasks: works itself, but takes no frames and no strangers along.
    run('imp',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','screens':[{'id':'scrgatepow','name':'GatePow','mode':'DIALOG','root':{'id':'rP','type':'column','children':[{'id':'wP','type':'web','name':'web','props':{'height':'240','width':'fill','actions':'true','html':f"<p>pow</p><script>setGlobal('Tpow','mine')</script><iframe src='{U}#frame'></iframe>"+(f"<script>setTimeout(()=>{{location.href='{U}#pow'}},900)</script>" if S.startswith('emulator-') else '')}}]}}]})}]])
    k=len(seen); run('show',[['scr.show',{'screen':'GatePow'}]],t=15); time.sleep(4); same('a page with actions can use them',var('Tpow')=='mine'); same('and holds no frames',not any('frame' in x for x in seen[k:]) and 'stranger' not in (var('Tcmd') or '')); run('hide',[['scr.hide',{'screen':'GatePow'}]],t=15); sh('input keyevent 3'); off('fcmd'); srv.shutdown()
if on('share'):
    setv(Tsh='-'); task('tsh',[('var.set',{'name':'Tsh','to':'files=%share_files text=%share_text'})]); flow('fsh',[leaf('sys.share')],'tsh'); time.sleep(3)
    sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT hello -n {P}/{C}.ui.ShareActivity"); expect('shared text arrives',lambda:'text=hello' in var('Tsh')); setv(Tsh='-')
    for n,u in (('own file','file:///data/data/com.riyadm.Flowrivo/shared_prefs/settings.xml'),('own file, other path','file:///data/user/0/com.riyadm.Flowrivo/files/variables.json'),('own provider','content://com.riyadm.Flowrivo.files/backups/x')):
        sh(f"am start -a android.intent.action.SEND -t text/plain --eu android.intent.extra.STREAM {u} -n {P}/{C}.ui.ShareActivity"); time.sleep(2.5); v=var('Tsh'); print('ok  ' if 'shared' not in v and 'settings' not in v and 'variables' not in v else 'FAIL','a link to our',n,'is refused:',v); setv(Tsh='-')
    off('fsh')
if on('timer'):
    setv(Tt='0'); task('tt',[('var.set',{'name':'Tt','to':'%timer'})]); flow('ftimer',[leaf('fl.timer',{'name':'Tea'})],'tt'); time.sleep(2); r=run('tm',[['wid.timer',{'name':'Tea','m':'0','s':'45'}]]); print('    ',r.get('status'),r.get('message')); time.sleep(2); pid=sh(f'pidof {P}'); sh('input keyevent 3'); sh(f'run-as {P} kill -9 {pid}'); time.sleep(5); print('     pid',pid,'->',sh(f'pidof {P}')); expect('a timer survives a kill',lambda:var('Tt')=='Tea',60); off('ftimer')
