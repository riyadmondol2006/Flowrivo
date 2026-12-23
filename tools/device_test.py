"""Runs real tasks on a device through the app's browser API and checks what they did.
Usage: device_test.py <cases.json> [port] [token file] [serial] [categories or names,…]
Turn on "Browser and AI access" in a debug build, then: adb forward tcp:18765 tcp:8765

Short form, a list: [name, [[action id, {args}, {other step fields}]…], [text expected in the results]…]
Full form, as in cases-all.json: {category: {"parallel": bool, "before": […], "after": […], "restart": bool, "pack": {…}, "cases": [case…]}}. A case has "n" (name) and "do" (steps), and may have
  is      {variable: exact value, or ~regex}    want   [text expected anywhere in the results]    fails  text in the reason it must fail with
  tasks   {name: steps} made first              pack   a Flowrivo export to import first          in     the task's inputs
  before, after   shell commands                check  [[shell command, regex, "not"?]…]          got    [text the stand-in services received]
  ui      what a person does meanwhile: ["tap","OK"] ["hold","A"] ["see","text"] ["gone","text"] ["type","abc"] ["key","4"] ["sh","…"] ["wait",2]
  stop    seconds after which it's stopped: must end at once    sdk  [lowest, highest]    t  seconds allowed
  must    true: if it fails, the rest of its category is skipped
  need    what the failure must point to, such as CAMERA
  skip    why it can't run on an emulator. With "do", what it says there is still checked
{H} {MQTT} {TCP} {PC} in any text become the stand-ins' addresses."""
import json,sys,urllib.request,time,zlib,os
port=int(sys.argv[2]) if len(sys.argv)>2 else 18765; tok=open(sys.argv[3] if len(sys.argv)>3 else '.token').read().strip()
def api(p,m='GET',b=None,t=70):
    r=urllib.request.Request(f'http://localhost:{port}{p}',method=m,data=None if b is None else (b if isinstance(b,bytes) else json.dumps(b).encode()),headers={'Authorization':'Bearer '+tok,'Content-Type':'application/json'})
    try: return json.loads(urllib.request.urlopen(r,timeout=t).read() or b'{}')
    except urllib.error.HTTPError as e: return {'error':e.read().decode()[:300]}
    except TimeoutError: return {'error':f'no answer in {t} s'}
    except OSError as e: return {'error':f'connection lost, did it crash? {e}'}
def put(tid,name,steps,**k): return api(f'/api/task/{tid}','PUT',{'id':tid,'name':name,'steps':[{'id':f's{i}','type':x[0],'args':{k:str(v) for k,v in (x[1] if len(x)>1 else {}).items()},**(x[2] if len(x)>2 else {})} for i,x in enumerate(steps)],**k})
def run(name,steps,inp=None,t=70):
    tid=f'test{zlib.crc32(name.encode())%10000:04}'; e=put(tid,name,steps)
    if 'error' in e: return e
    return api(f'/api/run/{tid}','POST',inp or {},t)
if __name__=='__main__':
    data=json.load(open(sys.argv[1]))
    if isinstance(data,dict):
        sys.path.insert(0,os.path.join(os.path.dirname(os.path.abspath(__file__)),'checks')); sys.dont_write_bytecode=True
        import cases; sys.exit(cases.main(data,sys.modules[__name__],sys.argv[4],set(sys.argv[5].split(',')) if len(sys.argv)>5 else None))
    ok=bad=0
    for name,steps,check in data:
        r=run(name,steps); st=r.get('status','RUNNING' if 'error' not in r else r['error']); last=(r.get('steps') or [{}])[-1]; ch={k:v for s in r.get('steps',[]) for k,v in s.get('changed',{}).items()}
        good=st=='DONE' and all(c in json.dumps(ch,ensure_ascii=False)+json.dumps([s.get('message','') for s in r.get('steps',[])],ensure_ascii=False) for c in check); ok+=good; bad+=not good
        print(('ok   ' if good else 'FAIL ')+name.ljust(22),'' if good else st+' '+r.get('message','')[:170],json.dumps(ch,ensure_ascii=False)[:150],flush=True)
    print(f'{ok} ok, {bad} failed')
