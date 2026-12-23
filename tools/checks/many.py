"""300 flows and 300 tasks in the lists: how smoothly they scroll and how fast the pages open. Leaves them behind, so use it last.
Usage: many.py <port> <token file> <serial>"""
from ui import *
T=[{'id':f'mt{i}','name':f'Task number {i}','order':i,'steps':[{'id':f'ms{i}{k}','type':'var.set','args':{'name':'x','to':str(k)}} for k in range(5)]} for i in range(300)]
F=[{'id':f'mf{i}','name':f'Flow number {i}','order':i,'enabled':False,'tags':['many'] if i%7==0 else [],'trigger':{'id':f'g{i}','children':[{'kind':'trigger','id':f'l{i}','type':'time.at','args':{'at':f'{i%24:02}:{i%60:02}'}},{'kind':'trigger','id':f'k{i}','type':'net.wifi','args':{'ssid':f'Net {i}'}}]},'enterTaskId':f'mt{i}'} for i in range(300)]
run('many',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','flows':F,'tasks':T})}]],t=60); W,H=map(int,re.findall(r'(\d+)x(\d+)',sh('wm size'))[-1])
print(len(api('/api/workspace')['flows']),'flows,',len(api('/api/workspace')['tasks']),'tasks')
for p in ('home','tasks'):
    page(p,3); sh(f'dumpsys gfxinfo {P} reset')
    for _ in range(8): sh(f'input swipe {W//2} {H*3//4} {W//2} {H//4} 120'); time.sleep(.35)
    time.sleep(1); g=sh(f'dumpsys gfxinfo {P}'); print(p,' '.join(' '.join(x) for x in re.findall(r'(Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile): ([^\n]+)',g)))
shot('mn-list')
