"""A very large project: 300 flows, 1500 tasks with 30,000 steps, 100 screens and 2000 variables. How long do import, start, edits and pages take?"""
from lib import *
import random
random.seed(1); B={'app':'Flowrivo','format':1,'projects':[{'id':f'bp{i}','name':f'Area {i}','icon':'folder','order':i+1} for i in range(12)]}
step=lambda i,n:{'id':f's{i}x{n}','type':'var.set','args':{'name':f'v{n}','to':f'Value {n} of %Big{(i*7+n)%2000} at %TIME'},'cond':{'kind':'test','left':f'%Big{n}','op':'MATCHES','right':'*a*'}} if n%5 else {'id':f's{i}x{n}','type':'alert.flash','args':{'text':f'Hello {i} {n}'},'label':f'Mark {n}'}
B['tasks']=[{'id':f'bt{i}','name':f'Big task {i}','projectId':f'bp{i%12}','steps':[step(i,n) for n in range(20)],'order':i} for i in range(1500)]
B['flows']=[{'id':f'bf{i}','name':f'Big flow {i}','projectId':f'bp{i%12}','trigger':{'kind':'group','id':f'g{i}','children':[{'kind':'trigger','id':f'l{i}','type':'var.is','args':{'name':f'Big{i}','op':'EQ','value':'zz'}}]},'enterTaskId':f'bt{i}','order':i} for i in range(300)]
B['screens']=[{'id':f'bs{i}','name':f'Big screen {i}','projectId':f'bp{i%12}','root':{'id':f'r{i}','type':'column','children':[{'id':f'c{i}x{k}','type':'text','props':{'text':f'Line {k}'}} for k in range(20)]}} for i in range(100)]
B['variables']={f'Big{i}':'a value that is a little longer than usual' for i in range(2000)}
f=f'{TMP}/big.json'; json.dump(B,open(f,'w')); print('file',os.path.getsize(f)//1024,'KB'); subprocess.run(A+['push',f,'/sdcard/Download/big.json'],capture_output=True); os.remove(f)
def took(n,g,limit): t=time.time(); r=g(); d=time.time()-t; print('ok  ' if d<limit else 'SLOW',n,f'{d:.1f}s',flush=True); return r
sh('logcat -b crash -c'); r=took('import',lambda:run('big import',[['fl.import',{'from':'file','file':'Download/big.json'}]],t=70),40); print('    ',r.get('status'),r.get('message') or r.get('error',''))
w=took('read everything over the browser',lambda:api('/api/workspace'),20); print('     tasks',len(w.get('tasks',[])),'flows',len(w.get('flows',[])))
took('switch on 40 flows',lambda:[api(f"/api/flow/{x['id']}",'PUT',{**x,'enabled':True}) for x in [y for y in w['flows'] if y['id'].startswith('bf')][:40]],60)
left=lambda:int(sh(f'run-as {P} grep -o \'"enabled": *false\' files/workspace.json | wc -l') or 999); expect('the last change is on disk',lambda:left()==260,60); print('     memory',sh(f'dumpsys meminfo {P} | grep -E "TOTAL( PSS)?:|TOTAL " | head -1')); 
sh('input keyevent 3'); sh(f'am force-stop {P}'); time.sleep(2); print('    ',re.findall(r'TotalTime: (\d+)',sh(f'am start -W -n {P}/{C}.ui.MainActivity')),'ms cold start'); time.sleep(4)
for pg in ('tasks','screens','variables','search','task/bt700','home'): sh(f'am start -W -n {P}/{C}.ui.MainActivity --es page {pg}'); time.sleep(2.5); sh('input swipe 500 1500 500 300 200; input swipe 500 1500 500 300 200'); time.sleep(1)
print('     slow frames',re.findall(r'(Janky frames: .*|99th percentile: .*)',sh(f'dumpsys gfxinfo {P}'))); s=api('/api/status'); print('     after the restart: on disk off',left(),', switched on',len([y for y in api('/api/workspace')['flows'] if y.get('enabled',True)]),', engine',s.get('running') and 'going'); setv(Big5='zz'); expect('a flow among 300 still answers',lambda:any(x.get('taskName')=='Big task 5' for x in api('/api/runs')),60)
took('edit one task',lambda:api('/api/task/bt3','PUT',{**next(x for x in w['tasks'] if x['id']=='bt3'),'name':'Edited'}),4); time.sleep(3); print('     saved file',sh(f'run-as {P} ls -l files/workspace.json')); took('back up',lambda:run('big backup',[['fl.backup',{}]]),20)
print('anr or crash:',sh('logcat -d -b crash | tail -4')[:500] or 'none',sh('logcat -d | grep -E "ANR in com.riyadm" | tail -2')); sh('rm -f /sdcard/Download/big.json')
