"""Every built-in variable, read on the phone and compared with what adb says. Usage: builtins.py <port> <token file> <serial>.
A pattern is what the value must look like. None means it may be empty here, and the reason is printed."""
from lib import *
emulator_only(); locate()
src=open(HERE+'/../../app/src/main/kotlin/com/riyadm/flowrivo/system/BuiltIns.kt').read(); names=re.findall(r'add\(g, "([A-Z]+)"',src)+re.findall(r'"([A-Z]+)" to "(?:Last K-9|Its)',src)
g=lambda p:sh('getprop '+p); st=lambda t,n:sh(f'settings get {t} {n}'); dump=lambda s,r,d='':(re.findall(r,sh('dumpsys '+s)) or [d])[0]; q=re.escape
sh('cmd connectivity airplane-mode disable; svc wifi enable; svc data enable'); sh('su 0 content delete --uri content://call_log/calls')
sh("su 0 content insert --uri content://call_log/calls --bind number:s:5551111 --bind date:l:1700000000000 --bind duration:i:61 --bind type:i:1 --bind new:i:0"); sh("su 0 content insert --uri content://call_log/calls --bind number:s:5552222 --bind date:l:1700000060000 --bind duration:i:62 --bind type:i:2 --bind new:i:0")
now=int(sh('date +%s')); sh('dumpsys battery reset'); time.sleep(1)
emu('sms','send','5553333','built in'); time.sleep(8)
# The emulator's thermometer makes up a reading whenever it's switched on, which Flowrivo throws away, and tells the truth only when it changes. So a flow keeps it on until all is read.
flow('fbt',[leaf('sensor.temp',{'from':'0','to':'50'})]); time.sleep(3); emu('sensor','set','temperature','20'); time.sleep(1)
for n,v in (('light','123'),('temperature','21'),('pressure','1001'),('humidity','44'),('magnetic-field','30:0:40')): emu('sensor','set',n,v)
# Right after a restart no app has asked where the phone is, and there's no last place to tell.
task('wh',[('loc.get',{'source':'gps','timeout':'20'})]); api('/api/run/wh','POST',{},1)
for i in range(6): emu('geo','fix','20.5','10.25'); time.sleep(1)
time.sleep(1); sh('am start -W -a android.settings.SETTINGS'); time.sleep(2)
vol=lambda s:r'\d+'
import zoneinfo,datetime
day=lambda t,f:datetime.datetime.fromtimestamp(t,zoneinfo.ZoneInfo(g('persist.sys.timezone'))).strftime(f)
W={'TIME':sh('date +%H.%M')[:3]+r'\d\d','TIMES':r'1[7-9]\d{8}','TIMEMS':r'1[7-9]\d{11}','DATE':sh('date +%Y-%m-%d'),'DAYW':sh('date +%A'),'DAYM':sh('date +%d').lstrip('0'),'MONTH':sh('date +%B'),'YEAR':sh('date +%Y'),'HOUR':str(int(sh('date +%H'))),'MINUTE':r'\d{1,2}','TZONE':q(g('persist.sys.timezone')),'NEXTALARM':r'|\d{10}','UPS':(lambda h:rf'{h or ""}\d\d|{h+1}\d\d')(int(sh('cat /proc/uptime').split('.')[0])//100),
 'BATT':dump('battery',r'level: (\d+)'),'CHARGING':'true|false','PLUGGED':'ac|usb|none','BATTTEMP':q(str(int(dump('battery',r'temperature: (\d+)','0'))/10)),'SAVER':'on' if st('global','low_power')=='1' else 'off',
 'WIFI':'on' if st('global','wifi_on')!='0' else 'off','WIFII':'.*Mbps|','SSID':'Android.*' if 'AndroidWifi' in sh('dumpsys wifi | grep -m1 mWifiInfo') else '.*','NETWORK':'wifi|mobile|ethernet','ONLINE':'true|false','BLUE':'on' if st('global','bluetooth_on')=='1' and sdk>27 else 'off','AIR':'off','AIRR':q(st('global','airplane_mode_radios')),'VPN':'off','ROAM':'off','SIMSTATE':'ready','TNET':q(g('gsm.operator.alpha').strip(',')),'IPADDR':r'\d+\.\d+\.\d+\.\d+',
 **{k:r'\d+' for k in ('VOLM','VOLR','VOLN','VOLA','VOLC','VOLS','VOLD')},'RINGER':{'0':'silent','1':'vibrate','2':'sound'}.get(st('global','mode_ringer'),'x'),'SPHONE':'off','MIC':'false','MUSIC':'false','INTERRUPT':'off' if st('global','zen_mode')=='0' else 'priority|none|alarms','MTRACK':None,'MARTIST':None,'MALBUM':None,'MAPP':None,
 'SCREEN':'on','LOCKED':'false','KEYG':'false','BRIGHT':st('system','screen_brightness'),'BRIGHTAUTO':'on' if st('system','screen_brightness_mode')=='1' else 'off','DTOUT':str(int(st('system','screen_off_timeout'))//1000),'DARK':'off','ROTATION':'0','SCREENW':r'\d{3,4}','SCREENH':r'\d{3,4}',
 'APP':'com.android.settings','APPNAME':'Settings','WIN':'.+','LAPP':'.+','NTITLE':None,'LAUNCHER':'.*launcher.*','LOC':r'-?\d+\.\d+,-?\d+\.\d+','LOCACC':r'\d+','LOCALT':r'-?\d+','LOCSPD':r'[\d.]+','LOCTMS':r'\d{10}','GPS':'on','CELLSRV':'service','CELLID':r'(LTE|GSM|WCDMA|NR):\d+','CELLSIG':'[0-4]',
 'CNUM':'5551111','CNAME':'','CDATE':day(1700000000,'%Y-%m-%d'),'CTIME':day(1700000000,'%H.%M'),'CDUR':'61','CONUM':'5552222','CONAME':'','CODATE':day(1700000060,'%Y-%m-%d'),'COTIME':day(1700000060,'%H.%M'),'CODUR':'62','SMSRF':'5553333','SMSRN':'','SMSRB':'built in','SMSRD':sh('date +%Y-%m-%d'),'SMSRT':r'\d\d\.\d\d',
 'EFROM':None,'ESUBJ':None,'EDATE':None,'ETIME':None,'CALTITLE':None,'CALDESCR':None,'CALLOC':None,'CALS':None,'LIGHT':'123','TEMP':'21' if sdk>27 else '.*','PRESSURE':'1001','HUMIDITY':'44','MFIELD':'50','HEART':None,
 'DEVID':q(g('ro.product.device')),'DEVMOD':q(g('ro.product.model')),'DEVMAN':q(g('ro.product.manufacturer')),'DEVPROD':q(g('ro.product.name')),'SDK':str(sdk),'ANDROID':q(g('ro.build.version.release')),'MEMF':r'\d+','STORF':r'\d+','SDCARD':'/storage/emulated/0','LANG':'en-US','WALLID':r'\d+','UIMODE':'normal','STEPS':None,'IMETHOD':q(st('secure','default_input_method')),'SPEECH':None,'ROOT':'true|false','PACTIVE':None,'PENABLED':None,'TRUN':'.*builtin.*','CLIP':None,'PRIV':'.+','LASTERR':None,'APPVER':q(dump('package com.riyadm.Flowrivo',r'versionName=(\S+)'))}
time.sleep(1); r=run('builtins',[['var.set',{'name':'Bi','to':'\u241f'.join(f'{n}=%{n}' for n in names)}]]); v=dict(p.split('=',1) for p in (var('Bi') or '').split('\u241f') if '=' in p); print('    ',r.get('status'),r.get('message','')); off('fbt')
bad=0
for n in names:
    x=v.get(n,'(cut off)'); w=W.get(n,'(no check)')
    if w is None: print('  - ',n.ljust(11),repr(x)[:70]); continue
    good=x!='%'+n and re.fullmatch(w,x,re.S); bad+=not good
    if not good or len(sys.argv)>5: print('ok  ' if good else 'FAIL',n.ljust(11),repr(x)[:70],'' if good else f'wanted {w}')
print(f'{len(names)} read, {bad} wrong')
