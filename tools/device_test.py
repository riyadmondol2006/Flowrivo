"""Runs real tasks on a device through the app's browser API and checks what they set.
Usage: device_test.py <cases.json> [port] [token file]
Turn on "Browser and AI access" in a debug build, then: adb forward tcp:18765 tcp:8765
A case is [name, [[action id, {args}, {other step fields}]…], [text expected in the results]…]"""
import json,sys,urllib.request,time
port=int(sys.argv[2]) if len(sys.argv)>2 else 18765; tok=open(sys.argv[3] if len(sys.argv)>3 else '.token').read().strip()
def api(p,m='GET',b=None,t=70):
    r=urllib.request.Request(f'http://localhost:{port}{p}',method=m,data=None if b is None else (b if isinstance(b,bytes) else json.dumps(b).encode()),headers={'Authorization':'Bearer '+tok,'Content-Type':'application/json'})
    try: return json.loads(urllib.request.urlopen(r,timeout=t).read() or b'{}')
    except urllib.error.HTTPError as e: return {'error':e.read().decode()[:300]}
def run(name,steps,inp=None,t=70):
    tid='test0001'; S=[{'id':f's{i}','type':x[0],'args':{k:str(v) for k,v in (x[1] if len(x)>1 else {}).items()},**(x[2] if len(x)>2 else {})} for i,x in enumerate(steps)]
    e=api(f'/api/task/{tid}','PUT',{'id':tid,'name':name,'steps':S})
    if 'error' in e: return e
    return api(f'/api/run/{tid}','POST',inp or {},t)
if __name__=='__main__':
    ok=bad=0
    for name,steps,check in json.load(open(sys.argv[1])):
        r=run(name,steps); st=r.get('status','RUNNING' if 'error' not in r else r['error']); last=(r.get('steps') or [{}])[-1]; ch={k:v for s in r.get('steps',[]) for k,v in s.get('changed',{}).items()}
        good=st=='DONE' and all(c in json.dumps(ch,ensure_ascii=False)+json.dumps([s.get('message','') for s in r.get('steps',[])],ensure_ascii=False) for c in check); ok+=good; bad+=not good
        print(('ok   ' if good else 'FAIL ')+name.ljust(22),'' if good else st+' '+r.get('message','')[:170],json.dumps(ch,ensure_ascii=False)[:150])
    print(f'{ok} ok, {bad} failed')
