"""Every trigger, caused from outside: does it fire once, with sensible values, end again when it's a state, and stay quiet when its flow is off?
Usage: triggers.py <port> <token file> <serial> [names,…]. Names are groups (time ui power net sensor sys file note own) or trigger ids.
Needs app/build/flowcheck.apk from tools/checks/helper/build.sh. Everything is set up at once and the groups run side by side, so the whole file takes a few minutes."""
from lib import *
emulator_only()
import threading,socket,datetime,math,atexit
C_=C; H='com.riyadm.flowcheck'; CASES=[]; OUT={}; LOCK=threading.Lock(); GONE=threading.Event()
def root(c): return sh(f"su 0 {c}")
class Console:
    """The emulator's own console. One open connection is much faster than starting adb for every reading."""
    def __init__(s):
        s.k=socket.create_connection(('localhost',int(S.split('-')[1])),5); s.f=s.k.makefile('rwb'); s.lock=threading.Lock(); s.read(); s('auth '+open(os.path.expanduser('~/.emulator_console_auth_token')).read().strip())
    def read(s):
        o=[]
        while True:
            l=s.f.readline().decode(errors='replace').strip(); o.append(l)
            if l.startswith(('OK','KO')) or not l and len(o)>200: return o
    def __call__(s,c):
        with s.lock: s.f.write((c+'\n').encode()); s.f.flush(); return s.read()
con=Console()
class C:
    def __init__(s,id,group,cause=None,want={},off=None,n=1,sdk=(0,99),wait=8,quiet=1.0,why=None,problem=None,base=0,label='',**args):
        s.leaf={k[1:]:args.pop(k) for k in list(args) if k in('_invert','_holdSec')}
        s.__dict__.update(id=id,group=group,cause=cause,want=want,off=off,n=n,wait=wait,quiet=quiet,why=why,problem=problem,base=base,label=label,args={k.rstrip('_') if k!='_if' else k:str(v) for k,v in args.items()}); s.ok=sdk[0]<=sdk_<=sdk[1]; s.i=len(CASES); s.f=f't{s.i}'; CASES.append(s)
    @property
    def name(s): return s.id+(' '+s.label if s.label else '')
sdk_=sdk
def say(c,good,text='',mark=None): 
    with LOCK: OUT[c.name]=(mark or ('ok  ' if good else 'FAIL'))+' '+c.name.ljust(26)+text
    print(OUT[c.name],flush=True)

# --- the world outside ---
def order(do,a=None,b=None,**k): return sh(f"am broadcast -n '{H}/.Helper$Orders' -a {H}.DO --es do {do}"+(f" --es a '{a}'" if a is not None else '')+(f" --es b '{b}'" if b is not None else '')+''.join(f" --es {x} '{y}'" for x,y in k.items())+' --include-stopped-packages')
def note(a,b,**k): order('note',a,b,**k)
def cast(action,extra=''): root(f"am broadcast -a {action} -p {P} {extra}")
def battery(**k): sh(';'.join(f'dumpsys battery set {a} {b}' for a,b in k.items()))
def tap(t):
    p=at(t); assert p,f'no {t} on screen'; sh(f'input tap {p[0]} {p[1]}')
def key(code,ms=60):
    """Presses a key on the emulator's own keyboard. "input keyevent" doesn't pass by accessibility services."""
    d=re.findall(r'add device \d+: (\S+)(?:(?!add device).)*?KEY_VOLUMEUP',root('getevent -pl'),re.S)[0]; [root(f'sendevent {d} 1 {code} {v}; su 0 sendevent {d} 0 0 0') or time.sleep(ms/1000*v) for v in (1,0)]
def sensor(n,*v): con(f'sensor set {n} '+':'.join(str(x) for x in v))
def home(): sh('input keyevent 3')
def wake(): sh('input keyevent 224; wm dismiss-keyguard; sleep 1; wm dismiss-keyguard')
def geo(lat,lon,times=6):
    for i in range(times): con(f'geo fix {lon} {lat}'); time.sleep(1)
def soon(sec=8):
    """The next minute that's at least [sec] away, on the phone's clock."""
    t=datetime.datetime.fromtimestamp(int(sh('date +%s'))); off=sh('date +%z'); now=int(sh('date +%H'))*60+int(sh('date +%M')); s=int(sh('date +%S')); return now+1+(1 if s>60-sec else 0)
hm=lambda m:f'{m//60%24:02}:{m%60:02}'
def shake(axis=0,times=30):
    for i in range(times): v=[0,0,9.8]; v[axis]+=26*(-1)**i; sensor('acceleration',*v); time.sleep(.035)
    sensor('acceleration',0,0,9.8)
def sun_offset():
    """Minutes from today's sunrise at 0,0 to the next minute but one."""
    now=datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None); d=(datetime.datetime(now.year,now.month,now.day)-datetime.datetime(2000,1,1)).days+0.0008; r=math.radians
    m=(357.5291+0.98560028*d)%360; c=1.9148*math.sin(r(m))+.02*math.sin(r(2*m))+.0003*math.sin(r(3*m)); l=(m+c+282.9372)%360; tr=d+.0053*math.sin(r(m))-.0069*math.sin(r(2*l)); sd=math.sin(r(l))*math.sin(r(23.44)); cd=math.cos(math.asin(sd))
    w=math.degrees(math.acos((math.sin(r(-.833)))/cd))/360; rise=datetime.datetime(2000,1,1,12)+datetime.timedelta(days=tr-w); return rise,now
def broker():
    """Just enough of an MQTT broker: takes one subscription and answers it with a message."""
    s=socket.socket(); s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); s.bind(('127.0.0.1',0)); s.listen(8)
    def client(c):
        subs=[]; BROKER.append((c,subs))
        try:
            while True:
                h=c.recv(1)
                if not h: return
                n=0; k=0
                while True:
                    b=c.recv(1)[0]; n|=(b&127)<<k; k+=7
                    if b<128: break
                d=b''
                while len(d)<n: d+=c.recv(n-len(d))
                t=h[0]>>4
                if t==1: c.sendall(b'\x20\x02\x00\x00')
                elif t==8: c.sendall(b'\x90\x03'+d[:2]+b'\x00'); subs.append(d)
                elif t==12: c.sendall(b'\xd0\x00')
        except OSError: pass
    def loop():
        while True:
            try: threading.Thread(target=client,args=(s.accept()[0],),daemon=True).start()
            except OSError: return
    threading.Thread(target=loop,daemon=True).start(); return s.getsockname()[1]
BROKER=[]
def publish(topic,text):
    for c,subs in BROKER:
        if subs: d=len(topic).to_bytes(2,'big')+topic.encode()+text.encode(); c.sendall(bytes([0x30,len(d)])+d)
def curl(path,*a): return subprocess.run(['curl','-s','-m','12',*a,f'localhost:{HTTP}{path}'],capture_output=True,text=True).stdout
def read_all():
    """Marks every text as read. Before Android 10 only the texting app may, so there it goes straight into the database, and another text makes the phone look."""
    if sdk>=29: return root("content update --uri content://sms/inbox --bind read:i:1 --where 'read=0'")
    root("sqlite3 /data/user_de/0/com.android.providers.telephony/databases/mmssms.db 'update sms set read=1'"); con('sms send 5550009 nothing')
def step(kind,args={}): return run('w '+kind,[[kind,args]],t=30)
def data_sms(port,text):
    """The emulator's console takes this everywhere, but newer Androids never see it. There it goes in through the phone's own process, which wants class 1, the f5."""
    d=text.encode(); ud=bytes([6,5,4])+port.to_bytes(2,'big')+b'\0\0'+d; pdu=(b'\x00\x44\x04\x81\x55\x55\x00\xf5'+bytes([0x62,0x21,0x32,0x01,0x01,0x01,0x00])+bytes([len(ud)])+ud).hex()
    if sdk<30: return con('sms pdu '+pdu)
    subprocess.run(A+['push',HERE+'/../../app/build/resign.dex','/data/local/tmp/inject.dex'],capture_output=True); r=sh(f'chmod 644 /data/local/tmp/inject.dex; su 1001 sh -c "CLASSPATH=/data/local/tmp/inject.dex app_process / Inject 1 {pdu}"; rm /data/local/tmp/inject.dex'); assert 'injected' in r,'the text could not be handed over'
# Airplane mode ends a call and stops the next one, and both happen in lanes of their own.
RADIO=threading.Lock(); HELD=set()
def hold(): RADIO.acquire(); HELD.add(threading.get_ident()) # until this check is over, see check()
def talking(): return sh("dumpsys telephony.registry | grep -m1 -o 'mCallState=.'")[-1:]
def alone(*f):
    with RADIO: until(lambda:talking()=='0',40); [x() for x in f]; until(lambda:'(IN_SERVICE)' in sh("dumpsys telephony.registry | grep -m1 -o 'mVoiceRegState=[^,]*'"),25)
PLUG=lambda who:f'{H}/.Helper${who}|Check|'+json.dumps({'v':{'say':'hello'},'t':{'say':'s'}})
D='/sdcard/flowcheck'

# --- time: the slow ones wait for the clock, all at once ---
M0=soon(75 if which is None else 30) ; r,now=sun_offset(); base=int(sh('date +%s'))-(int(sh('date +%s'))%60)
target=datetime.datetime.fromtimestamp(base+120,datetime.timezone.utc).replace(tzinfo=None); offs=round((target-r).total_seconds()/60); offs=(offs+720)%1440-720
C('time.at','time',want={'time':r'\d\d:\d\d'},wait=150,at=f'{hm(M0)}, 03:03'); C('time.between','time',want={},wait=150,off=lambda:None,from_=hm(M0),to=hm(M0+1)); C('time.every','time',want={'time':r'\d\d:\d\d'},n=None,wait=70,every=1,unit='minutes')
C('time.sun','time',want={'time':r'\d\d:\d\d'},wait=200,event='sunrise',place='0,0',offset=offs)
C('time.tick','own',n=None,wait=9,ms=3000)
C('time.day','sys',lambda:setv(Tdays='1,2,3,4,5,6,7'),off=lambda:setv(Tdays=str(int(sh('date +%u'))%7+1)),days='%Tdays')
C('time.date_changed','sys',lambda:cast('android.intent.action.DATE_CHANGED')); C('time.zone','sys',lambda:cast('android.intent.action.TIMEZONE_CHANGED'),want={'zone':r'\S+'}); C('time.set','sys',lambda:cast('android.intent.action.TIME_SET'))
C('time.alarm_changed','sys',lambda:order('alarm','7200'),want={'alarm_time':r'\d{10}','alarm_clock':r'\d\d:\d\d.*','alarm_app':re.escape(H)}); C('time.before_alarm','sys',lambda:order('alarm','3000'),want={'alarm_time':r'\d{10}'},off=lambda:order('noalarm'),minutes=60)
C('time.alarm_ringing','note',lambda:note('Work','06:30',cat='alarm'),want={'ntitle':'Work','napp':re.escape(H)},label_='*work*'); CASES[-1].args={'label':'*work*'}
C('time.alarm_done','note',lambda:order('unnote','Work'),want={'napp':re.escape(H)})
# --- place ---
C('place.near','place',lambda:geo(10,20,16),want={'distance':r'\d{1,2}'},off=lambda:geo(11,21,16),wait=25,place='10,20',radius=150); C('place.moved','place',lambda:geo(12,22,16),want={'location':r'1[12]\.\d+,2[12]\.\d+','distance':r'\d+'},wait=25,metres=1000)
C('place.cell','place',lambda:setv(Tcell='*'),off=lambda:setv(Tcell='none'),wait=20,cells='%Tcell')
# --- power, with Android's own pretend battery ---
C('power.plugged','power',lambda:(battery(ac=0,usb=0),time.sleep(1),battery(usb=1)),want={'source':'usb'},off=lambda:battery(usb=0),source='usb'); C('power.changed','power',lambda:battery(level=33),want={'level':'33'}); C('power.level','power',lambda:battery(level=15),want={'level':'15'},off=lambda:battery(level=80),from_=0,to=20)
C('power.temp','power',lambda:battery(temp=450),want={'temperature':'45'},off=lambda:battery(temp=250),from_=40,to=100); C('power.full','power',lambda:battery(status=5,level=100)); C('power.hot','power',lambda:cast('android.intent.action.BATTERY_CHANGED','--ei health 3 --ei level 100 --ei scale 100'))
C('power.saver','power',lambda:(battery(ac=0,usb=0),time.sleep(1),sh('settings put global low_power 1')),off=lambda:sh('settings put global low_power 0'),enabled='true'); C('power.idle','power',lambda:sh('dumpsys deviceidle enable; dumpsys deviceidle force-idle'),off=lambda:sh('dumpsys deviceidle unforce; dumpsys deviceidle disable; dumpsys deviceidle enable'))
# --- network ---
wifi=lambda on:sh('svc wifi '+('enable' if on else 'disable'))
C('net.wifi_near','net',lambda:setv(Tssid='Android*'),want={'ssid':'Android.*'},off=lambda:setv(Tssid='nowhere'),wait=40,ssid='%Tssid')
C('net.wifi_changed','net',lambda:wifi(0),want={'wifi_state':'disconnected|disabled'},n=None,state='disconnected/disabled',wait=15); C('net.wifi','net',lambda:wifi(1),want={'ssid':'Android.*','ip':r'\d+\..*'},off=lambda:wifi(0),wait=45,ssid='Android*')
def air(on):
    if sdk>=30: sh('cmd connectivity airplane-mode '+('enable' if on else 'disable'))
    else: root(f"settings put global airplane_mode_on {on}"); root(f"am broadcast -a android.intent.action.AIRPLANE_MODE --ez state {'true' if on else 'false'}")
C('net.airplane','net',lambda:air(1),off=lambda:air(0),wait=12); C('net.mobile','net',lambda:sh('svc data enable'),off=lambda:sh('svc data disable'),wait=30,active='any'); C('net.online','net',lambda:sh('svc data enable; svc wifi enable'),off=lambda:sh('svc data disable; svc wifi disable'),wait=60)
C('net.vpn','net',lambda:step('net.firewall',{'apps':H,'mode':'block'}),off=lambda:step('net.firewall',{'mode':'allow_all'}),wait=15)
C('net.autosync','net',lambda:step('net.sync',{'set':'on'}),off=lambda:step('net.sync',{'set':'off'}),wait=36); C('net.data_usage','net',lambda:setv(Tmb='0'),off=lambda:setv(Tmb='900000'),want={'used_mb':r'\d+'},network='wifi',since='month',mb='%Tmb')
bt=lambda on:sh(('cmd bluetooth_manager ' if sdk>=33 else 'svc bluetooth ')+('enable' if on else 'disable'))
C('net.bluetooth','net',lambda:bt(1),off=lambda:bt(0),wait=15,sdk=(28,99),status='on'); C('net.nfc','net',lambda:setv(Tnfc='off'),off=lambda:setv(Tnfc='on'),label='off',status='%Tnfc')
C('net.http','net',lambda:curl('/lights/on?room=kitchen','-d','body text','-H','Content-Type: text/plain'),want={'http_method':'POST','http_path':'/lights/on','http_query':'room=kitchen','http_body':'body text','room':'kitchen','http_id':r'\w+','http_headers':r'(?s).*'},port='18231',path='/lights/*',quick='fine')
C('net.mqtt','net',lambda:publish('home/a/state','on fire'),want={'mqtt_topic':'home/a/state','mqtt_payload':'on fire'},topic='home/+/state',payload='*fire*')
for i in ('net.ethernet','net.bt_connected','net.bt_event','net.bt_near'): C(i,'none',why={'net.ethernet':'no cable network'}.get(i,'needs a real Bluetooth device'))
C('net.nfc_tag','none',why='needs a tag',problem='This phone has no NFC')
# --- calls, screen, apps and keys share one screen, so they take turns ---
def call(s,n='5551234'):
    if s!='call': return con(f'gsm {s} {n}')
    with RADIO: con(f'gsm call {n}'); until(lambda:talking()!='0',5) # From here on airplane mode waits for it to end.
DREAM=[] # The screen saver chosen before. Android 8.1's own choice may not even be installed.
C('call.ringing','ui',lambda:call('call'),want={'call_number':'5551234'},number='555*'); C('call.active','ui',None,want={'call_type':'in','call_number':'5551234'},off=lambda:(call('accept'),time.sleep(3),call('cancel')),type='in',wait=5)
C('call.started','ui',None,wait=3); C('call.ended','ui',None,wait=3); C('call.missed','ui',lambda:(call('call','5557777'),time.sleep(3),call('cancel','5557777')),want={'call_number':'5557777'})
C('call.missed_unseen','ui',None,off=lambda:root("content update --uri content://call_log/calls --bind new:i:0 --where 'type=3'"),number='5557777'); C('call.active','ui',lambda:(hold(),root('am start -a android.intent.action.CALL -d tel:5550000')),off=lambda:sh('input keyevent 6'),want={'call_type':'out'},label='out',type='out')
C('call.screened','ui',lambda:(call('call','5558888'),time.sleep(3),call('cancel','5558888')),want={'call_number':'5558888','call_blocked':'false'},sdk=(29,99),wait=12); C('call.screened','none',label='old',problem='Needs Android 10',sdk=(0,28))
C('display.off','ui',lambda:sh('input keyevent 223')); C('display.state','ui',None,label='off',off=lambda:sh('input keyevent 224'),is_='off'); C('display.on','ui',lambda:(sh('input keyevent 223'),time.sleep(4),sh('input keyevent 224'))); C('display.state','ui',lambda:(sh('input keyevent 223'),time.sleep(1),wake()),n=None,label='unlocked',off=lambda:sh('input keyevent 223'),is_='unlocked')
C('display.unlocked','ui',lambda:(sh('input keyevent 224'),time.sleep(1),wake())); C('display.dreaming','ui',lambda:root('cmd dreams start-dreaming') if sdk>=31 else (DREAM.append(sh('settings get secure screensaver_components')),sh(f'settings put secure screensaver_enabled 1; settings put secure screensaver_components {P}/{C_}.system.ScreenDream; sleep 1; am start -n com.android.systemui/.Somnambulator')),off=lambda:(wake(),time.sleep(3),wake(),home(),DREAM and sh(f"settings put secure screensaver_components '{DREAM.pop()}'")),wait=10)
C('display.orientation','ui',lambda:wake() or sh('settings put system accelerometer_rotation 0; am start -W -n com.android.settings/.Settings; sleep 1; settings put system user_rotation 1; cmd window user-rotation lock 1'),off=lambda:sh('settings put system user_rotation 0; cmd window user-rotation lock 0'),is_='landscape',wait=10); C('display.dark','ui',lambda:sh('cmd uimode night yes') if sdk>=29 else sh('service call uimode 4 i32 2'),off=lambda:sh('cmd uimode night no') if sdk>=29 else sh('service call uimode 4 i32 1'),wait=10)
C('display.unlock_failed','none',why='needs device admin, checked by hand',problem='device admin')
page=lambda x='':sh(f"am start -W -n '{H}/.Helper$Main' {x}")
C('app.open','ui',lambda:(home(),time.sleep(1),page()),want={'app':re.escape(H)},off=home,app=H,wait=10); C('app.changed','ui',lambda:page(),want={'app':re.escape(H),'app_name':'Flowcheck','app_before':r'.*launcher.*'},app=H,wait=10); C('app.window','ui',lambda:page('--es do dialog --es a Careful'),want={'win_title':'.*Careful.*','app':re.escape(H)},label_='',n=1); CASES[-1].args={'label':'*Careful*','kind':'dialog'}
def press(long=False):
    page(); time.sleep(.7); p=at('Press here') or at('PRESS HERE') or sh('input keyevent 4') or time.sleep(1) or at('Press here') or at('PRESS HERE'); assert p,'no button'; sh(f'input swipe {p[0]} {p[1]} {p[0]} {p[1]} {900 if long else 40}')
C('app.tapped','ui',press,want={'tap_text':'(?i)press here','app':re.escape(H)}); CASES[-1].args={'label':'*ress here/PRESS*'}; C('app.tapped','ui',lambda:press(True),label='long'); CASES[-1].args={'press':'long','app':H}
C('hw.key','ui',lambda:key(115),want={'key_name':'volume_up','key_code':'24'},key='volume_up'); C('hw.key','ui',lambda:key(114,900),want={'key_name':'volume_down'},label='long',key='volume_down',press='long')
media=lambda k:sh(('cmd media_session dispatch ' if sdk>=29 else 'media dispatch ')+k)
C('hw.media_key','ui',lambda:media('next'),n=1,off=lambda:None,button='next'); C('hw.media_key','ui',lambda:(order('sound'),time.sleep(2),media('next')),label='after a player started',n=1,off=lambda:None,button='next')
C('hw.search_long','ui',lambda:sh('input keyevent 219'),want={'assist_app':'.*'},n=1,wait=10)
C('hw.hdmi','ui',lambda:sh("settings put global overlay_display_devices 720x480/142"),off=lambda:sh("settings put global overlay_display_devices ''"))
C('hw.dock','sys',lambda:cast('android.intent.action.DOCK_EVENT','--ei android.intent.extra.DOCK_STATE 2'),off=lambda:cast('android.intent.action.DOCK_EVENT','--ei android.intent.extra.DOCK_STATE 0'),type='car'); C('hw.pen','sys',lambda:sh('am broadcast -a com.samsung.pen.INSERT --ez penInsert false'),off=lambda:sh('am broadcast -a com.samsung.pen.INSERT --ez penInsert true'))
for i,w in (('hw.headset','nothing to plug in'),('hw.usb','the emulator reports no USB'),('hw.keyboard','the emulator always or never has one'),('hw.pen_menu','Samsung only'),('hw.volume_long','a system hook, needs a held key while asleep')): C(i,'none',why=w)
C('hw.fingerprint','none',why='needs a swipe on a rear reader')
# --- texts and mail ---
C('sms.received','sms',lambda:con('sms send 5551234 your code is 42'),want={'sms_from':'5551234','sms_text':'your code is 42','sms_type':'sms'},from_='555*',text='*code*'); C('sms.unread','sms',None,off=lambda:read_all(),text='*code*'); C('sms.received','sms',lambda:con('sms send 5551234 again 43'),label='if',_if='%sms_text ~ *43*'); C('sms.received','sms',None,label='if not',n=0,wait=1,_if='%sms_text ~ *99*')
C('sms.data','sms',lambda:data_sms(60000,'raw bytes'),want={'sms_data':'raw bytes','sms_from':r'\+?5555.*'},port=60000); C('sms.sent','sms',lambda:step('phone.sms',{'to':'5554','text':'x'}),want={'sms_to':'5554'},wait=15)
# In airplane mode there's no signal at all. The emulator's own signal levels only last a few seconds.
# Android 8.1's emulator keeps its signal in airplane mode, but there a level stays as it's set.
C('phone.signal','sms',lambda:con('gsm signal-profile 0') if sdk<28 else alone(lambda:air(1),lambda:until(lambda:count('n',next(c for c in CASES if c.id=='phone.signal')),10),lambda:air(0)),off=lambda:sdk<28 and con('gsm signal-profile 4'),wait=25,quiet=0,from_=0,to=2)
C('sms.failed','sms',lambda:alone(lambda:air(1),lambda:time.sleep(3),lambda:step('phone.sms',{'to':'5554','text':'x'}),lambda:air(0)),want={'sms_to':'5554'},wait=20)
C('mail.k9','sms',lambda:sh('am broadcast -a com.fsck.k9.intent.action.EMAIL_RECEIVED -d email://messages/1 --es com.fsck.k9.intent.extra.FROM ann@x.org --es com.fsck.k9.intent.extra.SUBJECT Lunch'),want={'mail_from':'ann@x.org','mail_subject':'Lunch'},subject='lunch')
def event():
    t=int(sh('date +%s'))*1000; cal=re.findall(r'_id=(\d+)',root("content query --uri content://com.android.calendar/calendars --projection _id"))
    if not cal: root("content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=check&account_type=LOCAL' --bind account_name:s:check --bind account_type:s:LOCAL --bind name:s:check --bind calendar_displayName:s:check --bind calendar_access_level:i:700 --bind ownerAccount:s:check --bind visible:i:1 --bind sync_events:i:1"); cal=re.findall(r'_id=(\d+)',root("content query --uri content://com.android.calendar/calendars --projection _id"))
    root(f"content insert --uri content://com.android.calendar/events --bind calendar_id:i:{cal[0]} --bind title:s:Standup --bind eventLocation:s:Attic --bind dtstart:l:{t-60000} --bind dtend:l:{t+3600000} --bind eventTimezone:s:UTC")
unevent=lambda:root("content delete --uri content://com.android.calendar/events --where \"title='Standup'\"")
C('cal.event','sms',event,want={'cal_title':'Standup','cal_location':'Attic','cal_start':r'\d{10}'},off=unevent,wait=12,title='stand*'); C('cal.changed','sms',lambda:(time.sleep(4),event()),deleted='false',want={'cal_change':'added','cal_title':'Standup','cal_location':'Attic'},off=None,wait=10)
# --- sensors ---
C('sensor.near','sensor',lambda:sensor('proximity',0),off=lambda:sensor('proximity',10)); C('sensor.light','sensor',lambda:sensor('light',5),want={'value':'5'},off=lambda:sensor('light',900),from_=0,to=10); C('sensor.pressure','sensor',lambda:sensor('pressure',990),want={'value':'990'},off=lambda:sensor('pressure',1030),from_=980,to=1000)
C('sensor.temp','sensor',lambda:sensor('temperature',30),want={'value':'30'},off=lambda:sensor('temperature',10),from_=25,to=50,sdk=(28,99)); C('sensor.humidity','sensor',lambda:sensor('humidity',70),want={'value':'70'},off=lambda:sensor('humidity',20),from_=60,to=100); C('sensor.magnet','sensor',lambda:sensor('magnetic-field',150,0,0),want={'value':'150'},off=lambda:sensor('magnetic-field',30,0,0))
C('sensor.any','sensor',lambda:sensor('light',77),want={'sensor1':r'77(\.0)?'},n=None,type='5',ms=300); C('sensor.reading','sensor',lambda:sensor('light',55),off=lambda:sensor('light',500),want={'sensor1':r'55(\.0)?'},type='5',from_='50',to='60',ms=300)
C('sensor.face','sensor',lambda:sensor('acceleration',0,0,-9.8),off=lambda:sensor('acceleration',0,0,9.8),is_='down'); C('sensor.pickup','sensor',lambda:sensor('acceleration',0,5.5,8),off=None); C('sensor.shake','sensor',shake); C('sensor.shake','sensor',None,label='x',axis='x'); C('sensor.gesture','sensor',lambda:[(sensor('acceleration',*v),time.sleep(.35)) for v in ((0,0,9.8),(16,0,9.8),(0,0,9.8),(0,0,9.8),(0,0,9.8))],n=None,pattern='right')
C('sensor.compass','sensor',lambda:(sensor('acceleration',0,0,9.8),sensor('magnetic-field',0,30,-30)),want={'heading':r'\d+'},off=lambda:sensor('magnetic-field',0,-30,-30),from_=300,to=60,wait=15); C('sensor.activity','sensor',lambda:shaker(32),off=lambda:None,is_='foot',want={'activity':'walk|run'},wait=30,quiet=0)
def shaker(sec):
    """Walks until it's noticed. Flowrivo looks for five seconds, then rests for twenty."""
    c=next(c for c in CASES if c.id=='sensor.activity'); n=count('n',c); e=time.time()+sec; i=0
    while time.time()<e and (i%40 or count('n',c)==n): sensor('acceleration',0,0,9.8+(6 if i%2 else -6)); i+=1; time.sleep(.06)
    sensor('acceleration',0,0,9.8)
for i,w,p in (('sensor.heart','no such sensor','heart rate sensor'),('sensor.steps','no such sensor','step counter'),('sensor.motion','no such sensor','significant motion')): C(i,'none',why=w,problem=p)
for i in ('sensor.asleep','sensor.sleep_change'): C(i,'none',why='takes minutes, see engine.py')
# --- system ---
C('sys.shutdown','sys',lambda:cast('android.intent.action.ACTION_SHUTDOWN')); C('sys.locale','sys',lambda:cast('android.intent.action.LOCALE_CHANGED'),want={'language':r'\w\w.*'}); C('sys.wallpaper','sys',lambda:step('disp.wallpaper',{'image':D+'/pic.png'}),wait=20,n=None)
C('sys.intent','sys',lambda:sh("am broadcast -a check.PING --es Room attic --ei n 5"),want={'intent_action':'check.PING','room':'attic','n':'5'},action='check.PING'); C('sys.setting','sys',lambda:sh('settings put global flowcheck on'),off=lambda:sh('settings put global flowcheck off'),type='global',name='flowcheck',value='on'); C('sys.setting_changed','sys',lambda:sh('settings put system flowcheck2 7'),want={'value':'7','name':'flowcheck2'},type='system',name='flowcheck2')
C('sys.setting','sys',lambda:sh('settings put global flowcheck3 off'),off=lambda:sh('settings put global flowcheck3 on'),label='opposite',_invert=True,type='global',name='flowcheck3',value='on',base=0)
C('sys.logcat','sys',lambda:sh('log -t FlowT hello there'),want={'log_tag':'FlowT','log_text':'hello there','log_pid':r'\d+'},tag='FlowT',text='hello*'); C('sys.clipboard','ui',lambda:page('--es do clip --es a copied'),want={'clip':'copied'},wait=8)
C('sys.accessibility','ui',lambda:access(f'{H}/.X'),want={'services':r'.*Access.*'},n=None,wait=5); C('sys.user','sys',lambda:setv(Tuser='0'),off=lambda:setv(Tuser='77'),id_='%Tuser')
def work(on):
    if on:
        for i in range(2):
            u=re.findall(r'id (\d+)',sh('pm create-user --profileOf 0 --managed Check'))
            if u: return sh(f'am start-user {u[0]}')
    else: return [sh(f'pm remove-user {u}') for u in re.findall(r'UserInfo\{(\d+):Check',sh('pm list users'))]
C('sys.work','sys',lambda:work(1),off=lambda:work(0),wait=20); C('sys.share','ui',lambda:sh(f"am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT hello --es android.intent.extra.SUBJECT Sub -n {P}/{C_}.ui.ShareActivity"),want={'share_text':'hello','share_subject':'Sub','share_type':'text/plain'},mime='text/*')
C('sys.boot','none',why='see survive.py'); C('sys.shell','none',why='needs Shizuku'); C('sys.controls','none',why='needs the Device controls page, see services.py')
# --- files ---
C('file.changed','file',lambda:sh(f'echo hi > {D}/a.txt'),want={'file':r'.*/flowcheck/a\.txt','file_name':'a.txt'},file=D,match='*.txt'); C('file.changed','file',lambda:sh(f'echo hi > {D}/one.dat'),label='one file',want={'file_name':'one.dat'},file=D+'/one.dat'); C('file.closed','file',None,file=D+'/one.dat'); C('file.opened','file',lambda:sh(f'cat {D}/one.dat'),n=None,want={'file_name':'one.dat'},file=D+'/one.dat')
C('file.attributes','file',lambda:sh(f'touch -t 202001010101 {D}/one.dat'),n=None,want={'file_name':'one.dat'},file=D+'/one.dat'); C('file.moved','file',lambda:sh(f'mv {D}/one.dat {D}/two.dat'),want={'file_name':'two.dat','file_before':'.*one.dat'},file=D,match='*.dat'); C('file.deleted','file',lambda:sh(f'rm {D}/two.dat'),want={'file_name':'two.dat'},file=D); C('file.photo','file',lambda:(sh(f'cp {D}/pic.png /sdcard/Pictures/check{int(time.time())}.png'),step('media.scan',{'file':'/sdcard/Pictures'})),want={'file':r'.*/check\d+\.png','uri':r'content://.*'},folder='*Pictures*',wait=15)
card=lambda a:cast('android.intent.action.MEDIA_'+a,'-d file:///storage/ABCD-1234')
C('card.mounted','file',lambda:card('MOUNTED'),want={'path':'/storage/ABCD-1234'}); C('card.unmounted','file',lambda:card('UNMOUNTED'),want={'path':'/storage/.*'}); C('card.removed','file',lambda:card('BAD_REMOVAL'),want={'path':'/storage/.*'}); C('file.low','none',why='looks every ten minutes')
# --- notifications and media ---
C('note.posted','note',lambda:note('Big sale','Half price'),want={'ntitle':'Big sale','ntext':'Half price','napp':re.escape(H),'nchannel':'c2','nactions':'Archive','ntime':r'\d{10}'},app=H,title='*sale*'); C('note.showing','note',None,off=lambda:order('unnote','Big sale'),want={'ntitle':'Big sale'},title='*sale*'); C('note.removed','note',None,want={'ntitle':'Big sale'},title='*sale*'); C('note.posted','note',lambda:note('Tap me','now'),label='if',_if='%ntext ~ now and %ntitle ~ Tap*',app=H); C('note.clicked','ui',lambda:(note('Tap me','now'),sh('cmd statusbar expand-notifications'),time.sleep(3),[sh(f'input swipe {p[0]} {p[1]+30} {p[0]} {p[1]+30} 60') for p in [at('Tap me')]]),want={'ntitle':'Tap me'},title='Tap*')
C('media.track','note',lambda:(order('play','Song one','Band'),time.sleep(1.5),order('play','Song two','Band')),n=2,want={'track':'Song two','artist':'Band','album':'Album','duration':'61','app':re.escape(H)}); C('media.playing','note',None,off=lambda:order('pause'),want={'track':'Song.*','artist':'Band'},app=H)
# --- variables and Flowrivo itself ---
C('var.is','own',lambda:setv(Tq='5'),off=lambda:setv(Tq='1'),name_='',op='GT',value='3'); CASES[-1].args={'name':'Tq','op':'GT','value':'3'}; C('var.changed','own',lambda:setv(Tset='new'),want={'value':'new','old':'old'}); CASES[-1].args={'name':'Tset'}; C('var.cleared','own',lambda:setv(Tset=None),want={'old':'new'}); CASES[-1].args={'name':'Tset'}
C('fl.command','own',lambda:step('fl.command',{'command':'lights=:=attic=:=30'}),want={'command':'lights=:=attic=:=30','prefix':'lights','room':'attic','level':'30'},command='lights*',vars='room,level'); C('fl.extra','own',lambda:order('send','TRIGGER','side'),want={'extra_id':'side'},id_='side')
C('fl.tile','ui',lambda:(sh(f'cmd statusbar add-tile {P}/{C_}.system.Tile1'),time.sleep(3),sh('cmd statusbar expand-settings; sleep 2') if sdk<28 else None,sh(f'cmd statusbar click-tile {P}/{C_}.system.Tile1; sleep 1; cmd statusbar collapse')),slot=1); C('fl.assistant','own',lambda:sh(f"am start -a com.google.android.gms.actions.SEARCH_ACTION --es query 'good night' -p {P}"),want={'phrase':'good night'},text='*night*'); C('fl.screen','ui',lambda:(step('scr.show',{'screen':'Checkpanel','mode':'overlay'}),time.sleep(1),step('scr.event',{'screen':'Checkpanel','element':'e','event':'ping','value':'3'}),step('scr.hide',{'screen':'Checkpanel'})),want={'event':'ping'},event='ping')
C('fl.secondary','ui',lambda:sh(f'am start -n {P}/{C_}.Go'),wait=6); C('fl.timer','own',lambda:step('wid.timer',{'name':'Egg','m':0,'s':2}),want={'timer':'Egg'}); CASES[-1].args={'name':'Egg'}
C('fl.flow_active','own',lambda:setv(Tother='1'),off=lambda:setv(Tother='0'),flow='tother'); C('fl.task_running','own',lambda:threading.Thread(target=api,args=('/api/run/tlong','POST',{})).start(),off=lambda:None,task='tlong')
C('plugin.state','own',lambda:order('state','16','rain'),want={'plugvar':'rain','say':'hello'},off=lambda:order('state','17','dry'),plugin=PLUG('Edit')); C('plugin.event','own',lambda:order('state','16','ding',who='event'),want={'plugvar':'ding'},plugin=PLUG('EditEvent'))
C('app.start','none',why='see survive.py'); C('fl.token','none',why='would lock this script out')
C('app.installed','last',lambda:(apk('uninstall'),time.sleep(3),apk('install')),want={'app':re.escape(H),'app_name':'Flowcheck'}); C('app.updated','last',lambda:apk('install','-r'),want={'app':re.escape(H)}); C('app.removed','last',lambda:apk('uninstall'),want={'app':re.escape(H)})
APK=HERE+'/../../app/build/flowcheck.apk'
def apk(do,*a): return subprocess.run(A+[do,*a,*(['-g'] if do=='install' else []),APK if do=='install' else H],capture_output=True,text=True).stdout
def access(extra=''): sh(f"settings put secure enabled_accessibility_services {P}/{C_}.system.Access{':'+extra if extra else ''}")

# --- running it all ---
def allow_log():
    """Since Android 13 somebody has to say yes on the screen, and is only asked while Flowrivo is open."""
    home(); time.sleep(1); sh(f'am start -W -n {P}/{C_}.ui.MainActivity')
    for i in range(6):
        p=next((x for x in map(at,('Allow one-time access','Allow')) if x),None)
        if p: sh(f'input tap {p[0]} {p[1]}'); break
        time.sleep(1)
    print('ok   Android asks about the log when Flowrivo is opened' if p else 'FAIL Android never asked about the log',flush=True); until(lambda:'allow this' not in str(status().get(next(c.f for c in CASES if c.id=='sys.logcat'))),10); home()
HTTP=20000+int(S.split('-')[1])%1000
def want(c): return which is None or c.group in which or c.id in which
def status(): return api('/api/status').get('flows',{})
def count(k,c): return int(var(f'T{k}{c.i}') or 0)
def quote(d): return '\u241f'.join(f'{k}=%{k}' for k in d)
def setup():
    sh(f'rm -rf {D}; mkdir -p {D}; screencap -p {D}/pic.png; echo x > {D}/one.dat; chmod 666 {D}/*')
    apk('uninstall')
    if any(c.group!='last' for c in todo): apk('install')
    locate(); global MQTT; MQTT=broker(); subprocess.run(A+['reverse','tcp:18883',f'tcp:{MQTT}'],capture_output=True); subprocess.run(A+['forward',f'tcp:{HTTP}','tcp:18231'],capture_output=True)
    for x in ('READ_LOGS','WRITE_SECURE_SETTINGS'): sh(f'pm grant {P} android.permission.{x}')
    sh(f'appops set {P} ACTIVATE_VPN allow'); access(); sh('settings put global flowcheck3 on; settings delete global flowcheck; settings delete system flowcheck2; settings put global stay_on_while_plugged_in 0; settings put system screen_off_timeout 600000')
    sh('settings put secure lockscreen.disabled 0; locksettings set-disabled false'); wake(); work(0); root(f'pm enable {P}/{C_}.Go'); air(0) if sh('settings get global airplane_mode_on')=='1' else None
    if sdk>=29: sh(f'cmd role add-role-holder android.app.role.CALL_SCREENING {P}; cmd role add-role-holder android.app.role.ASSISTANT {P}')
    else: sh(f'settings put secure voice_interaction_service {P}/{C_}.system.Assistant; settings put secure assistant {P}/{C_}.system.Assistant')
    # The last few settings can only be changed by hand. Written and killed in one go, or the app would save its old ones over them.
    expect('app is up',pid,20); time.sleep(3); step('net.sync',{'set':'off'}); sh('service call uimode 4 i32 1') if sdk<29 else None; p0=pid(); x=sh(f'run-as {P} cat shared_prefs/settings.xml')
    for k,v,t in (('mqttHost','localhost','string'),('mqttPort','18883','int'),('allowExternal','true','boolean'),('locationSec','15','int'),('cellCheckSec','20','int'),('wifiScanSec','30','int')):
        x=re.sub(rf'\s*<\w+ name="{k}".*?(/>|</string>)','',x); x=x.replace('</map>',(f'<string name="{k}">{v}</string>' if t=='string' else f'<{t} name="{k}" value="{v}" />')+'</map>')
    subprocess.run(A+['shell',f"run-as {P} sh -c 'cat > shared_prefs/settings.xml; kill -9 {p0}'"],input=x.encode()); time.sleep(1); sh(f'am start -W -n {P}/{C_}.ui.MainActivity'); time.sleep(2); home(); sh(f'ime enable {P}/{C_}.system.Keyboard; ime set {P}/{C_}.system.Keyboard')
    expect('app is back',lambda:api('/api/status').get('engine'),20)
    sensor('acceleration',0,0,9.8); sensor('proximity',10); sensor('light',900); sensor('pressure',1030); sensor('temperature',10); sensor('humidity',20); sensor('magnetic-field',0,-30,-30); con('gsm signal-profile 4'); battery(ac=0,usb=0,wireless=0,level=50,temp=250,status=3); geo(1,1,1)
    read_all(); root("content update --uri content://call_log/calls --bind new:i:0 --where 'type=3'"); unevent()
    sh('settings put global low_power 0; svc wifi enable; svc data disable; settings put system user_rotation 0; settings put system accelerometer_rotation 0'); bt(0) if sdk>=28 else None
def make(c):
    keys=list(c.want) or ['x']
    r=api(f'/api/task/{c.f}','PUT',{'id':c.f,'name':c.f,'collision':'PARALLEL','steps':[{'id':'a','type':'var.add','args':{'name':f'Tn{c.i}','by':'1'}},{'id':'b','type':'var.set','args':{'name':f'Tv{c.i}','to':quote(keys)}}]}); assert 'error' not in r,(c.id,r)
    if c.off: api(f'/api/task/{c.f}x','PUT',{'id':c.f+'x','name':c.f+'x','collision':'PARALLEL','steps':[{'id':'a','type':'var.add','args':{'name':f'Tx{c.i}','by':'1'}}]})
    r=api(f'/api/flow/{c.f}','PUT',{'id':c.f,'name':c.f,'enabled':True,'trigger':{'kind':'group','id':'g','mode':'ALL','children':[{'kind':'trigger','id':'l','type':c.id,'args':c.args,**c.leaf}]},'enterTaskId':c.f,'exitTaskId':c.f+'x' if c.off else None}); assert 'error' not in r,(c.id,r)
SLOWER=float(os.environ.get('PATIENCE','1'))
def until(f,sec):
    """PATIENCE=3 waits three times as long, for a day when the computer is busy. What fires promptly takes no longer."""
    e=time.time()+sec*SLOWER
    while time.time()<e:
        if f(): return True
        time.sleep(.25)
    return f()
def check(c):
    try:
        n0=c.n0 if c.cause is None else count('n',c); x0=c.x0 if c.cause is None else count('x',c)
        if c.cause: c.cause()
        elif c.id=='call.active' and which and not {'ui','call.ringing'}&set(which): call('call') # Otherwise call.ringing just before it has rung already.
        if c.n==0: time.sleep(c.wait); return say(c,count('n',c)==n0,'stays quiet' if count('n',c)==n0 else 'fired although "Only if" says no')
        if not until(lambda:count('n',c)>=n0+(c.n or 1),c.wait): f=status().get(c.f,{}); return say(c,False,f"didn't fire ({count('n',c)-n0} of {c.n or 1}). {f.get('note','')} {list(f.get('triggers',{}).values())}")
        time.sleep(c.quiet); n=count('n',c)-n0; v=dict(p.split('=',1) for p in (var(f'Tv{c.i}') or '').split('\u241f') if '=' in p); bad={k:v.get(k) for k,r in c.want.items() if not re.fullmatch(r,v.get(k,''),re.S)}
        text='' if c.n is None or n==c.n else f'fired {n} times, not {c.n}. '; text+=f'wrong values {bad}. ' if bad else ''
        if c.off:
            c.off()
            if not until(lambda:count('x',c)>x0,c.wait): text+="didn't end. "
            elif count('x',c)>x0+(1 if c.n else 99): text+=f"ended {count('x',c)-x0} times. "
        say(c,not text,text or ' '.join(f'{k}={x[:40]}' for k,x in v.items() if k!='x').replace('\n',' '))
    except Exception as e: say(c,False,f'{type(e).__name__} {e}')
    finally:
        if threading.get_ident() in HELD: HELD.discard(threading.get_ident()); RADIO.release()
if __name__=='__main__':
    todo=[c for c in CASES if want(c) and c.ok]; specs=api('/api/specs')['triggers']
    if which is None: print('not covered:',{t['id'] for t in specs}-{c.id for c in CASES} or 'none')
    print('kinds without an ending check:',[t['id'] for t in specs if t['kind']=='STATE' and any(c.id==t['id'] for c in todo) and not any(c.off or c.why for c in todo if c.id==t['id'])])
    t0=time.time(); setup()
    atexit.register(lambda:root('content delete --uri content://call_log/calls --where "number like \'555%\' and number<>\'5550199\'"')) # Or "Call history" finds our calls first.
    # What the setup chose for the phone goes back too: our keyboard and assistant change what other steps do.
    atexit.register(lambda:sh(f'k=$(ime list -s | grep -v {P} | head -1); [ -n "$k" ] && ime set $k; '+(f'cmd role remove-role-holder android.app.role.ASSISTANT {P}; cmd role remove-role-holder android.app.role.CALL_SCREENING {P}' if sdk>=29 else 'settings delete secure voice_interaction_service; settings delete secure assistant')))
    atexit.register(lambda:(sh('dumpsys battery reset; dumpsys deviceidle unforce; settings put global low_power 0; svc wifi enable; svc data enable; settings put global overlay_display_devices ""; cmd uimode night no; wm dismiss-keyguard; locksettings set-disabled true'),access(),work(0),unevent(),air(0) if sh('settings get global airplane_mode_on')=='1' else None))
    api('/api/variables','PUT',{**{f'T{k}{c.i}':'0' for c in CASES for k in 'nx'},'Tdays':str(int(sh('date +%u'))%7+1),'Tcell':'none','Tssid':'nowhere','Tmb':'900000','Tnfc':'on','Tuser':'77','Tq':'1','Tset':'old','Tother':'0'})
    task('tlong',[('flow.wait',{'s':'3'})]); flow('tother',[leaf('var.is',{'name':'Tother','op':'EQ','value':'1'})]); run('screen',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','screens':[{'id':'scrcheckpanel','name':'Checkpanel','mode':'DIALOG','root':{'id':'r','type':'column','children':[{'id':'e','type':'text','name':'e','props':{'text':'hi'}}]}}]})}]])
    from concurrent.futures import ThreadPoolExecutor
    with ThreadPoolExecutor(6) as pool: list(pool.map(make,todo))
    print(f'{len(todo)} flows ready in {time.time()-t0:.0f} s',flush=True); time.sleep(4); st=status()
    for c in todo:
        c.n0=count('n',c); c.x0=count('x',c); p=' '.join(x['problem'] for x in st.get(c.f,{}).get('triggers',{}).values())
        if c.group=='none' and c.problem and c.problem not in p: until(lambda:c.problem in str(status().get(c.f)),12); p=' '.join(x['problem'] for x in status().get(c.f,{}).get('triggers',{}).values())
        if c.group=='none': say(c,not c.problem or c.problem in p,(f'says "{p}"' if p else '')+(f' ({c.why})' if c.why else ''),None if c.problem else 'n/a ')
        elif p: print('     problem',c.name,p)
        if c.n0 and c.group not in('time','own'): print('     fired while starting',c.name,c.n0)
    if sdk>=33 and any(c.id=='sys.logcat' for c in todo): allow_log()
    def work_(g):
        for c in [c for c in todo if c.group==g]: check(c)
    late=[threading.Thread(target=check,args=(c,)) for c in todo if c.group=='time']
    # Calls, texts and pages first: the network checks switch the radio off. Four lanes are as much as an emulator keeps up with.
    lanes=[threading.Thread(target=lambda l=l:[work_(g) for g in l]) for l in (('ui',),('sys','own','file','note'),('place','sensor'),('sms',))]
    for t in late+lanes: t.start()
    for t in lanes: t.join()
    work_('net')
    work_('power')
    for t in late: t.join()
    work_('last')
    # Everything off: the same causes must do nothing now.
    quiet=[c for c in todo if c.cause and c.group in('own','sys','file','sensor') and c.id not in('sys.work','sys.wallpaper','file.photo','sensor.activity')]
    if quiet:
        for f in api('/api/workspace')['flows']:
            if f.get('enabled',True): f['enabled']=False; api(f"/api/flow/{f['id']}",'PUT',f)
        time.sleep(1); b=api('/api/variables')
        for c in quiet:
            try: c.cause()
            except Exception: pass
        time.sleep(3); a=api('/api/variables'); loud=[c.name for c in quiet if a.get(f'Tn{c.i}')!=b.get(f'Tn{c.i}')]; print('ok   ' if not loud else 'FAIL ',f'switched off, {len(quiet)} flows stay quiet',loud or '')
    bad=[x for x in OUT.values() if x.startswith('FAIL')]; print(f"\n{sum(x.startswith('ok') for x in OUT.values())} ok, {len(bad)} failed, {sum(x.startswith('n/a') for x in OUT.values())} can't be caused here, {time.time()-t0:.0f} s"); print('\n'.join(bad))
