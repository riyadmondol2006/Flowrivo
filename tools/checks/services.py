"""The parts Android itself talks to. Names: tiles outside plugin keyboard dream widget controls screening silence shortcuts timer admin.
Usage: services.py <port> <token file> <serial> [names,…]. Run triggers.py first or build the helper with tools/checks/helper/build.sh: it plays the other app."""
from lib import *
emulator_only()
H='com.riyadm.flowcheck'; bump=lambda v:[('var.add',{'name':v,'by':'1'})]
def N(v): return int(var(v) or 0)
def same(name,got,want): print('ok  ' if got==want else 'FAIL',name,'' if got==want else f'got {got}, wanted {want}',flush=True); return got==want
def root(c): return sh('su 0 '+c)
def helper(do,a=None,b=None): return sh(f"am broadcast -n '{H}/.Helper$Orders' --include-stopped-packages --es do {do}"+(f" --es a '{a}'" if a else '')+(f" --es b '{b}'" if b else ''))
def texts(): return [t for a in nodes() for t in (a.get('text'),a.get('content-desc')) if t]
def tap(*names):
    for t in names:
        p=at(t)
        if p: sh(f'input tap {p[0]} {p[1]}'); return True
    print('     nothing called',names,'among',texts()[:25]); return False
# Through a variable: text typed into the step has its own variables filled in first, so %Name on the screen would be gone.
def screen(i,mode,root_): return run('imp',[['fl.import',{'from':'text','text':'%pack'}]],inp={'pack':json.dumps({'app':'Flowrivo','screens':[{'id':i,'name':i,'mode':mode,'root':root_}]})})
def resign():
    """Android won't uninstall an app that's a device admin, which would leave the next session stuck."""
    subprocess.run(A+['push',HERE+'/../../app/build/resign.dex','/data/local/tmp/resign.dex'],capture_output=True); sh(f"chmod 644 /data/local/tmp/resign.dex; run-as {P} sh -c 'cp /data/local/tmp/resign.dex code_cache/r.dex; chmod 444 code_cache/r.dex; CLASSPATH=code_cache/r.dex app_process / Resign'; rm /data/local/tmp/resign.dex")
def pref(k,v):
    """Some settings may only be changed by hand. Written and killed in one go, or the app would save its old ones over them."""
    time.sleep(2); p=pid(); x=sh(f'run-as {P} cat shared_prefs/settings.xml'); x=re.sub(rf'\s*<boolean name="{k}"[^>]*/>','',x).replace('</map>',f'<boolean name="{k}" value="{v}" /></map>'); subprocess.run(A+['shell',f"run-as {P} sh -c 'cat > shared_prefs/settings.xml; kill -9 {p}'"],input=x.encode()); time.sleep(1)
    sh(f'am start -W -n {P}/{C}.ui.MainActivity'); expect(f'     {k} is {v}',lambda:api('/api/status').get('engine'),20); time.sleep(2)
if H not in sh('pm list packages '+H): subprocess.run(A+['install','-g',HERE+'/../../app/build/flowcheck.apk'],capture_output=True)
sh('input keyevent 224; wm dismiss-keyguard; input keyevent 3')
if on('tiles'):
    setv(Ttl='0',Tte='0'); api('/api/task/ttl','PUT',{'id':'ttl','name':'ttl','collision':'QUEUE','steps':[{'id':'a','type':'var.set','args':{'name':'Ttl','to':'%Ttl,%tile'}}]}); task('tte',bump('Tte')); [flow(f'ftl{s}',[leaf('fl.tile',{'slot':str(s)})],'tte') for s in (1,20,50)]
    r=run('tiles',[['fl.tile',{'slot':str(s),'label':f'Tile {s}','tap':'ttl','state':'on' if s%2 else 'off'}] for s in range(1,51)]); print('    ',r.get('status'),r.get('message')); time.sleep(2)
    old=sh('settings get secure sysui_qs_tiles')
    # Quick settings keeps only three tiles awake at a time, so they go two by two.
    for b in range(1,51,2):
        s=(b,b+1); names=[f'{P}/{C}.system.Tile{x}' for x in s]
        # An old phone passes taps on only to tiles it's showing, while the shade is open, so there each pair gets the shade to itself.
        if sdk<28: sh('settings put secure sysui_qs_tiles '+','.join(f"'custom({n})'" for n in names)+'; sleep 1; cmd statusbar expand-settings; sleep 2')
        else: [sh(f'cmd statusbar add-tile {n}') for n in names]; time.sleep(1.5)
        for n in names: sh(f'cmd statusbar click-tile {n}'); time.sleep(.4)
        # A tap is passed on only once Android has started the tile's service. Taking the tile away before that loses it.
        e=time.time()+10*PATIENCE
        while time.time()<e and not all(str(x) in (var('Ttl') or '').split(',') for x in s): time.sleep(.3)
        sh('cmd statusbar collapse') if sdk<28 else [sh(f'cmd statusbar remove-tile {n}') for x,n in zip(s,names) if x>2]
    if sdk<28: sh('settings put secure sysui_qs_tiles '+','.join(f"'custom({P}/{C}.system.Tile{x})'" for x in (1,2)))
    time.sleep(2); same('all 50 tiles run their task',sorted(int(x) for x in var('Ttl').split(',')[1:]),list(range(1,51))); same('and fire their trigger',N('Tte'),3)
    sh('cmd statusbar expand-settings'); time.sleep(3); d=[(a.get('content-desc'),a.get('checked')) for a in nodes() if a.get('content-desc','').startswith('Tile ')]; print('     look:',d); sdk<28 or same('one looks on, one off',{x[0].split(',')[0]:x[1] for x in d if x[0].split(',')[0] in('Tile 1','Tile 2')},{'Tile 1':'true','Tile 2':'false'}); sh('cmd statusbar collapse')
    if sdk>=28:
        # Android keeps three of an app's tiles awake. With more in the panel each must still take a tap at once, and show a change while somebody looks.
        four=range(1,6); [sh(f'cmd statusbar add-tile {P}/{C}.system.Tile{x}') for x in four]; time.sleep(3); sh('cmd statusbar expand-settings'); time.sleep(2.5); setv(Ttl='0'); seen={a['content-desc'].split(',')[0]:a for a in nodes() if a.get('content-desc','').startswith('Tile ')}
        for x in reversed(four):
            b=list(map(int,re.findall(r'\d+',seen.get(f'Tile {x}',{}).get('bounds','')))); b and sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1)
        time.sleep(1); same('five in the panel, each takes a tap',sorted(var('Ttl').split(',')[1:]),[str(x) for x in four])
        run('tiles',[['fl.tile',{'slot':str(x),'label':f'New {x}','state':'off' if x%2 else 'on'}] for x in four]); time.sleep(3); same('and changes while the panel is open',{a['content-desc'].split(',')[0]:a.get('checked') for a in nodes() if a.get('content-desc','').startswith(('Tile ','New '))},{f'New {x}':'false' if x%2 else 'true' for x in four})
        # The commonest one of all: a tap runs a task that turns the tile's own look around.
        api('/api/task/ttf','PUT',{'id':'ttf','name':'ttf','steps':[{'id':'a','type':'fl.tile','args':{'slot':'%tile','state':'on'}}]}); run('tiles',[['fl.tile',{'slot':'3','label':'New 3','tap':'ttf','state':'off'}]]); time.sleep(2); p=next((a for a in nodes() if a.get('content-desc','').startswith('New 3')),{}); was=p.get('checked'); b=list(map(int,re.findall(r'\d+',p.get('bounds','')))); b and sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(3)
        same('a tile can switch its own look',(was,next((a.get('checked') for a in nodes() if a.get('content-desc','').startswith('New 3')),None)),('false','true'))
        sh('cmd statusbar collapse'); [sh(f'cmd statusbar remove-tile {P}/{C}.system.Tile{x}') for x in four]
    else: sh(f"settings put secure sysui_qs_tiles '{old}'" if old!='null' else 'settings delete secure sysui_qs_tiles')
    run('clear',[['fl.tile_clear',{'slot':str(s)}] for s in range(1,51)]); time.sleep(1); print('     tiles still offered after clearing:',len(re.findall(r'system\.Tile\d+',sh('cmd package query-services -a android.service.quicksettings.action.QS_TILE --components')))); [off(f'ftl{s}') for s in (1,20,50)]
if on('outside'):
    task('tout',[('var.set',{'name':'Txo','to':'%Txo+%room'})]); flow('fxc',[leaf('fl.command',{'command':'open*'})],'txc'); task('txc',bump('Txc')); flow('fxe',[leaf('fl.extra',{'id':'side'})],'txe'); task('txe',bump('Txe'))
    for allow in ('false','true'):
        pref('allowExternal',allow); setv(Txo='0',Txc='0',Txe='0'); helper('send','RUN_TASK','tout'); helper('send','COMMAND','open sesame'); helper('send','TRIGGER','side'); time.sleep(2); same(f'another app, allowed {allow}',(var('Txo'),N('Txc'),N('Txe')),('0+attic',1,1) if allow=='true' else ('0',0,0))
        sh(f"am start -n '{H}/.Helper$Main' --es do run --es b tout"); sh(f'am start -n {P}/{C}.system.RunActivity --es task tout --es key wrong'); time.sleep(1.5); same('the shortcut door stays shut without its key',var('Txo'),'0+attic' if allow=='true' else '0')
    sh(f"am broadcast -n {P}/{C}.system.ExternalReceiver -a com.riyadm.flowrivo.RUN_TASK"); sh(f"am broadcast -n {P}/{C}.system.ExternalReceiver -a com.riyadm.flowrivo.COMMAND --ei command 5"); same('odd broadcasts do no harm',bool(pid()),True); off('fxc'); off('fxe')
if on('plugin'):
    cfg=f'{H}/.Helper$Edit|Check|'+json.dumps({'v':{'say':'%who here','n':5,'yes':True,'list':['a','b']},'t':{'say':'s','n':'i','yes':'b','list':'a'}}); r=run('plug',[['var.set',{'name':'who','to':'ann'}],['fl.plugin',{'plugin':cfg}]]); same('a plugin action runs with its variables filled in',(r.get('status'),re.findall('data="([^"]*)"',helper('fired'))),('DONE',['ann here'])); r=run('noplug',[['fl.plugin',{'plugin':'com.gone/.X|x|{"v":{},"t":{}}'}]]); print('     one that is gone says:',r.get('message'))
if on('keyboard'):
    sh(f'ime enable {P}/{C}.system.Keyboard; ime set {P}/{C}.system.Keyboard'); sh(f"am start -W -n '{H}/.Helper$Main'"); time.sleep(1); p=at('Type here'); sh(f'input tap {p[0]} {p[1]}') if p else None; time.sleep(2); field=lambda:next((a.get('text') for a in nodes() if a.get('class')=='android.widget.EditText'),None)
    r=run('kb',[['ui.keyboard_info'],['var.set',{'name':'Tkb','to':'%kb_open'}],['ui.type',{'text':'Hello 12'}]]); time.sleep(1); same('the keyboard is open and types for a task',(var('Tkb'),field()),('true','Hello 12')); shot=subprocess.run([HERE+'/../device.sh',S,'shot',f'kb-{S}','30%']); sh('input keyevent 4; input keyevent 3')
if on('dream'):
    screen('Night','DREAM',{'id':'r','type':'column','children':[{'id':'t','type':'text','name':'t','props':{'text':'Sleep well %Tdr'}}]}); setv(Tdr='Ann'); old=sh('settings get secure screensaver_components'); sh(f'settings put secure screensaver_components {P}/{C}.system.ScreenDream; settings put secure screensaver_enabled 1'); time.sleep(1); root('cmd dreams start-dreaming') if sdk>=31 else sh('am start -n com.android.systemui/.Somnambulator'); time.sleep(4); d=sh('dumpsys dreams'); same('the screen saver runs','ScreenDream' in d and bool(re.search(r'(mCurrentDream|mCurrentDreamName|mCurrentDreamToken)=(?!null)',d)),True)
    setv(Tdr='Bob'); time.sleep(1.5); print('     it shows',texts()[:5]); subprocess.run([HERE+'/../device.sh',S,'shot',f'dream-{S}','25%']); n=subprocess.run(f"magick {SHOTS}/dream-{S}.png -alpha off -crop 100%x90%+0+0 +repage -resize 25% -colorspace gray -format '%[fx:maxima]' info:",shell=True,capture_output=True,text=True).stdout; same('and its text can be read',float(n or 0)>.6,True); sh('input keyevent 224; wm dismiss-keyguard'); sh(f"settings put secure screensaver_components '{old}'")
if on('widget'):
    setv(Twd='one',Twt='0'); task('twt',bump('Twt')); screen('Homey','WIDGET',{'id':'r','type':'column','children':[{'id':'t','type':'text','name':'t','props':{'text':'Say %Twd'}},{'id':'b','type':'button','name':'b','props':{'text':'Press me'},'events':{'tap':{'taskId':'twt'}}}]}); sh('input keyevent 3'); time.sleep(1); r=run('wu',[['wid.update',{'widget':'Homey','add':'true'}]]); print('    ',r.get('status'),r.get('message')); time.sleep(3); tap('Add automatically','ADD AUTOMATICALLY','Add to home screen','Add to Home screen','Add'); time.sleep(4); sh('input keyevent 3'); time.sleep(2)
    if not at('Say'): sh('input swipe 900 1000 100 1000 200'); time.sleep(1)
    same('the widget is on the home screen',any(t.startswith('Say') for t in texts()),True); setv(Twd='two'); expect('and follows its variable',lambda:'Say two' in texts(),8); tap('Press me'); expect('its button runs a task',lambda:N('Twt')==1,8); subprocess.run([HERE+'/../device.sh',S,'shot',f'widget-{S}','30%'])
if on('controls') and sdk>=30:
    setv(Tct='0'); task('tct',[('var.set',{'name':'Tct','to':'%control_id=%control_value'})]); flow('fct',[leaf('sys.controls',{'id':'lamp'})],'tct'); r=run('ct',[['home.control',{'id':'lamp','do':'add','type':'toggle','title':'Lamp','command':'lamp'}]]); print('    ',r.get('status'),r.get('message')); root('am start -n com.android.systemui/.controls.ui.ControlsActivity'); time.sleep(4); t=texts(); print('     page:',t[:12])
    if not at('Lamp'): tap('Add controls','Flowrivo','Choose app to add controls'); time.sleep(3); tap('Flowrivo') if at('Flowrivo') and not at('Lamp') else None; time.sleep(3); tap('Lamp'); time.sleep(1); tap('Save'); time.sleep(4); print('     then:',texts()[:12])
    subprocess.run([HERE+'/../device.sh',S,'shot',f'controls-{S}','25%']); tap('Lamp'); expect('tapping the control fires the trigger',lambda:(var('Tct') or '').startswith('lamp='),8); print('     got',var('Tct')); off('fct'); sh('input keyevent 3')
if on('screening') and sdk>=29:
    sh(f'cmd role add-role-holder android.app.role.CALL_SCREENING {P}'); setv(Tcs='0'); task('tcs',[('var.set',{'name':'Tcs','to':'%call_number %call_blocked'})]); flow('fcs',[leaf('call.screened')],'tcs'); r=run('scr',[['phone.screen',{'allow':'block','who':'555666*'}]]); print('    ',r.get('status'),r.get('message')); time.sleep(2)
    emu('gsm','call','5556661'); expect('a blocked caller is turned away',lambda:var('Tcs')=='5556661 true',8); time.sleep(1); same('and never rings',sh('dumpsys telephony.registry | grep -m1 mCallState').strip(),'mCallState=0'); emu('gsm','cancel','5556661'); emu('gsm','call','5557771'); expect('others get through',lambda:var('Tcs')=='5557771 false',8); same('and ring',sh('dumpsys telephony.registry | grep -m1 mCallState').strip(),'mCallState=1'); emu('gsm','cancel','5557771'); run('scr2',[['phone.screen_clear',{}]]); off('fcs')
if on('silence'):
    quiet=lambda:'Muted: true' in sh("dumpsys audio | sed -n '/STREAM_RING:/,/Devices/p'"); run('sl0',[['snd.dnd',{'mode':'all'}],['snd.mode',{'mode':'sound'}],['vol.ring',{'level':'4'}],['phone.silence']]); same('without a call the ringer stays on',quiet(),False)
    for how in ('ends','ends while Flowrivo is closed'):
        emu('gsm','call','5557777'); expect('     it rings',lambda:'mCallState=1' in sh('dumpsys telephony.registry | grep -m1 mCallState')); time.sleep(1); r=run('sl',[['phone.silence']]); same('a ringing call goes quiet',(r.get('status'),quiet()),('DONE',True)); killed='closed' in how and pid()
        if killed: sh(f'run-as {P} kill -9 {killed}')
        emu('gsm','cancel','5557777'); back(40) if killed else None; expect(f'the ringer is back once it {how}',lambda:not quiet(),12)
if on('shortcuts'):
    setv(Tsc='0'); task('tsc',bump('Tsc')); run('sc',[['wid.shortcuts',{'a':'tsc'}]]); time.sleep(1); d=root(f'dumpsys shortcut'); same('the icon offers the task','task.tsc' in d,True); import hmac; k=re.findall(r'"shortcutSecret">(\w+)',sh(f'run-as {P} cat shared_prefs/engine.xml')); door=lambda t,own: sh(f'am start -n {P}/{C}.system.RunActivity -a com.riyadm.flowrivo.SHORTCUT --es task {t} --es key {hmac.new((k or ["-"])[0].encode(),own.encode(),"sha256").hexdigest()}'); door('tsc','tsc'); expect('and runs it',lambda:N('Tsc')==1,5)
    door('tsc','tout'); time.sleep(1.5); same("another task's key doesn't fit",N('Tsc'),1)
if on('timer'):
    setv(Ttm='0'); task('ttm',bump('Ttm')); r=run('tm',[['wid.timer',{'name':'Tea','m':'0','s':'20','task':'ttm'}]]); print('    ',r.get('status'),r.get('message')); same('its countdown is in the shade','Tea' in sh('dumpsys notification --noredact | grep -A40 com.riyadm.Flowrivo | grep android.title='),True); run('tm2',[['wid.timer',{'name':'Tea','do':'pause'}]]); time.sleep(22); same('paused, it waits',N('Ttm'),0); run('tm3',[['wid.timer',{'name':'Tea','do':'resume'}]]); expect('resumed, it finishes',lambda:N('Ttm')==1,25)
if on('admin'):
    import atexit; atexit.register(resign)
    # Wrong unlocks are only told to a device admin. The PIN and the admin are taken away again at the end.
    setv(Tad='0'); task('tad',[('var.set',{'name':'Tad','to':'%attempts'})]); sh(f'dpm set-active-admin {P}/{C}.system.AdminReceiver'); flow('fad',[leaf('display.unlock_failed')],'tad'); time.sleep(3); sh('locksettings set-disabled false; locksettings set-pin 1234; input keyevent 223'); time.sleep(2); sh('input keyevent 224'); time.sleep(1); sh('input keyevent 82'); time.sleep(1.5); sh('input text 9999; input keyevent 66'); expect('a wrong PIN is noticed',lambda:var('Tad')=='1',8)
    sh('input text 1234; input keyevent 66'); time.sleep(1); sh('locksettings clear --old 1234; locksettings set-disabled true; wm dismiss-keyguard'); off('fad')
    resign()
    time.sleep(1); same('admin taken away again','AdminReceiver' in sh('dumpsys device_policy | grep -A3 "Enabled Device Admins"'),False)
