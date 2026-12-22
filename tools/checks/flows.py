"""The engine on a real device: enter and exit tasks, AND and OR, hold time, webhook replies, self-triggering flows, being killed."""
from lib import *

bump=lambda v:[('var.add',{'name':v,'by':'1'})]
for v in ('Tin','Tout','Tev','Thold','Tor','Thttp','Tevery','Tself','Tat','Ttog'): setv(**{v:'0'})
setv(Tmode='a')
task('tin',bump('Tin')); task('tout',bump('Tout')); task('tev',bump('Tev')); task('thold',bump('Thold')); task('tor',bump('Tor')); task('tev2',bump('Tevery')); task('tself',bump('Tself')); task('tat',bump('Tat'))
# app trigger with exit task and restore
sh('am start -W -a android.intent.action.MAIN -c android.intent.category.HOME')
flow('fapp',[leaf('app.open',{'app':'com.android.settings'})],'tin','tout'); time.sleep(3)
sh('am start -W -a android.settings.SETTINGS'); expect('app open starts task',lambda:var('Tin')=='1'); 
sh('input keyevent 3'); expect('leaving runs exit task',lambda:var('Tout')=='1'); off('fapp')
# variable state + event inside AND
flow('fand',[leaf('var.is',{'name':'Tmode','op':'EQ','value':'b'}),leaf('var.changed',{'name':'Tgo'})],'tev'); time.sleep(5)
setv(Tgo='1'); time.sleep(1.5); expect('event ignored while state is false',lambda:var('Tev')=='0',2)
setv(Tmode='b'); time.sleep(.6); setv(Tgo='2'); expect('event fires once state is true',lambda:var('Tev')=='1'); off('fand')
# OR
flow('for',[leaf('var.is',{'name':'Tx','op':'EQ','value':'1'}),leaf('var.is',{'name':'Ty','op':'EQ','value':'1'})],'tor',mode='ANY'); time.sleep(1.5)
setv(Ty='1'); expect('any-of group',lambda:var('Tor')=='1'); setv(Tx='1'); time.sleep(1.2); expect('second match does not run it twice',lambda:var('Tor')=='1',1.5); off('for')
# hold
flow('fhold',[leaf('var.is',{'name':'Th','op':'EQ','value':'1'},holdSec=4)],'thold'); time.sleep(1.5)
setv(Th='1'); time.sleep(1.5); setv(Th='0'); time.sleep(4); expect('flicker ignored by hold time',lambda:var('Thold')=='0',1)
setv(Th='1'); expect('fires after holding',lambda:var('Thold')=='1',7); off('fhold')
# webhook with reply
task('thttp',[('var.set',{'name':'Thttp','to':'%http_method %http_path %room'}),('net.reply',{'body':'hello %room','status':'201'})])
flow('fhttp',[leaf('net.http',{'port':'18221','path':'/lights/*'})],'thttp'); time.sleep(2)
subprocess.run(A+['forward','tcp:18221','tcp:18221'],capture_output=True); r=subprocess.run(['curl','-s','-m','12','-w',' %{http_code}','localhost:18221/lights/on?room=kitchen'],capture_output=True,text=True).stdout; print('ok  ' if r=='hello kitchen 201' else 'FAIL','webhook replies:',r); off('fhttp')
# self trigger loop must be survivable
flow('fself',[leaf('var.changed',{'name':'Tself'})],'tself',cooldownSec=5); time.sleep(1.5); setv(Tself='10'); time.sleep(3); n=int(var('Tself')); print('ok  ' if n<=12 else 'FAIL','rest time stops a self-triggering flow:',n); off('fself')
# exact time + process death
m=int(sh('date +%H'))*60+int(sh('date +%M'))+2; hm=f'{m//60%24:02}:{m%60:02}'; flow('fat',[leaf('time.at',{'at':hm})],'tat'); time.sleep(2)
p1=pid(); sh(f'run-as {P} kill -9 {p1}'); time.sleep(8); p2=pid(); print('ok  ' if p2 and p2!=p1 else 'FAIL','comes back after being killed:',p1,'->',p2 or 'gone')
expect('time trigger fires after a kill',lambda:var('Tat')=='1',140); off('fat')
