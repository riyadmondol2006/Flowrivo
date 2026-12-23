"""Stand-ins for the services actions talk to, on this computer only: a web server with every awkward habit, OpenAI, Anthropic,
Google and Home Assistant look-alikes, a Drive, an MQTT broker and echo sockets. start() returns the log of what arrived."""
import base64,hashlib,http.server,io,json,os,re,socket,socketserver,struct,threading,time,urllib.parse,zlib
HTTP,MQTT,TCP=(int(os.environ.get('FAKES','18300'))+i for i in range(3))
log=[]; files={}; retained={}; subs=[]; ids=iter(range(1,10**6))
def png(w=48,h=32,rgb=(200,30,30)):
    raw=b''.join(b'\0'+bytes(rgb)*w for _ in range(h)); c=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
    return b'\x89PNG\r\n\x1a\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+c(b'IDAT',zlib.compress(raw))+c(b'IEND',b'')
def wav(sec=.4,rate=8000):
    import math
    d=b''.join(struct.pack('<h',int(9000*math.sin(i*.35))) for i in range(int(sec*rate))); return b'RIFF'+struct.pack('<I',36+len(d))+b'WAVEfmt '+struct.pack('<IHHIIHH',16,1,1,rate,rate*2,2,16)+b'data'+struct.pack('<I',len(d))+d
FOLDER='application/vnd.google-apps.folder'
class Web(http.server.BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(s,*a): pass
    def send(s,code,body=b'',mime='application/json',**h):
        body=body if isinstance(body,bytes) else (body if isinstance(body,str) else json.dumps(body)).encode(); s.send_response(code)
        for k,v in {'Content-Type':mime,'Content-Length':str(len(body)),**{k.replace('_','-'):v for k,v in h.items()}}.items():
            for x in v if isinstance(v,list) else [v]: s.send_header(k,x)
        s.end_headers()
        if s.command!='HEAD': s.wfile.write(body)
    def any(s):
        n=int(s.headers.get('content-length') or 0); body=s.rfile.read(n) if n else b''
        if s.headers.get('transfer-encoding')=='chunked':
            while True:
                k=int(s.rfile.readline().split(b';')[0],16); body+=s.rfile.read(k); s.rfile.readline()
                if k==0: break
        u=urllib.parse.urlsplit(s.path); q=dict(urllib.parse.parse_qsl(u.query,keep_blank_values=True)); p=u.path; host=s.headers.get('x-real-host','')
        log.append(f"{s.command} {host}{s.path} {json.dumps({k.lower():v for k,v in s.headers.items()})} {body[:3000].decode('utf8','replace')}")
        try: s.route(p,q,body,host)
        except (BrokenPipeError,ConnectionResetError): pass
    do_GET=do_POST=do_PUT=do_PATCH=do_DELETE=do_HEAD=do_OPTIONS=do_TRACE=any
    def route(s,p,q,body,host):
        t=body.decode('utf8','replace')
        if host and host not in('api.anthropic.com','api.openai.com','generativelanguage.googleapis.com'): return s.google(host,p,q,body,t)
        if p=='/echo': return s.send(200,{'method':s.command,'query':q,'body':t,'type':s.headers.get('content-type'),'agent':s.headers.get('user-agent'),'x':s.headers.get('x-test'),'cookie':s.headers.get('cookie'),'auth':s.headers.get('authorization'),'length':len(body),'md5':hashlib.md5(body).hexdigest()})
        if p.startswith('/status/'): return s.send(int(p[8:]),'{"why":"asked for"}')
        if p=='/redirect': return s.send(302,b'',Location='/echo?from=redirect')
        if p=='/loop': return s.send(302,b'',Location='/loop')
        if p=='/setcookie': return s.send(200,'set',Set_Cookie=['a=1; Path=/','b=two; Path=/'])
        if p=='/basic': return s.send(200,'welcome','text/plain') if s.headers.get('authorization')=='Basic '+base64.b64encode(b'bob:pw').decode() else s.send(401,'no',WWW_Authenticate='Basic')
        if p=='/slow': time.sleep(float(q.get('s','20'))); return s.send(200,'late')
        if p=='/drip':
            s.send_response(200); s.send_header('Content-Type','text/plain'); s.send_header('Content-Length','1000000'); s.end_headers()
            for _ in range(60): s.wfile.write(b'x'*100); s.wfile.flush(); time.sleep(.5)
            return
        if p=='/cut': s.send_response(200); s.send_header('Content-Length','5000'); s.end_headers(); s.wfile.write(b'half'); s.wfile.flush(); s.close_connection=True; s.connection.shutdown(socket.SHUT_RDWR); return
        if p=='/file': return s.send(200,b'0123456789'*1000,'application/octet-stream',Content_Disposition='attachment; filename="named file.bin"')
        if p=='/latin': return s.send(200,'caf\xe9'.encode('latin1'),'text/plain; charset=iso-8859-1')
        if p.endswith('.png'): return s.send(200,png(),'image/png')
        if p.endswith('.wav'): return s.send(200,wav(),'audio/wav')
        if p=='/auth': return s.send(200,'<html><body>Who are you?</body></html>','text/html') if 'stay' in q.get('scope','') else s.send(302,b'',Location=q['redirect_uri']+'?'+urllib.parse.urlencode({'state':q['state'],**({'error':'access_denied'} if 'deny' in q.get('scope','') else {'code':'thecode'})}))
        if p=='/token':
            f=dict(urllib.parse.parse_qsl(t)); return s.send(200,{'access_token':'tok-'+f.get('client_id','')+'-'+f['grant_type'],'refresh_token':'r1','expires_in':1 if f.get('client_id')=='short' else 3600}) if f.get('refresh_token','r1')=='r1' and (f.get('code')=='thecode' and f.get('code_verifier') or f.get('refresh_token')) else s.send(400,{'error':'invalid_grant'})
        if p=='/lib.js': return s.send(200,'function triple(x){return x*3}','text/javascript')
        if p=='/page': return s.send(200,'<html><body><h1 id="top">Hello page</h1><p>'+'line<br>'*200+'</p></body></html>','text/html')
        if p.startswith('/api/services/'): return s.send(200,[{'entity_id':json.loads(t).get('entity_id'),'state':'on','path':p,'data':json.loads(t)}]) if s.headers.get('authorization')=='Bearer hasspass' else s.send(401,'401: Unauthorized','text/plain')
        if p.endswith('/chat/completions'): return s.openai(t)
        if p.endswith('/v1/messages'): return s.anthropic(t)
        if p.endswith('/images/generations'):
            j=json.loads(t); return s.send(400,{'error':{'message':'Your prompt was refused'}}) if 'refuse' in j['prompt'] else s.send(200,{'data':[{'url':f'http://localhost:{HTTP}/made.png'} if 'link' in j['prompt'] else {'b64_json':base64.b64encode(png(64,64)).decode()}]})
        s.send(404,'{"error":"nothing here"}')
    def answer(s,j,pic):
        m=[x for x in j['messages']]; last=m[-1]['content']; text=last if isinstance(last,str) else ' '.join(c.get('text','') for c in last); sys_=j.get('system') or ' '.join(x['content'] for x in m if x['role']=='system')
        if 'one of the options' in sys_: return 'Spam.' if 'odd' not in text else 'banana'
        if 'automations for an Android app' in sys_:
            if 'nonsense' in text: return 'I would rather not.'
            said=[x['content'] for x in m if x['role']=='user']; d={'name':'Draft from a test','summary':'Says hi','triggers':[{'type':'power.level','args':{'to':'20'}},{'type':'made.up'}],'steps':[{'type':'alert.flash','args':{'text':'hi'},'if':'%BATT < 101'},{'type':'no.such'}]}
            # Every wish so far leaves its mark, so one that got lost on the way shows.
            if any('weekdays' in s for s in said): d['triggers']=[d['triggers'][0],{'type':'time.day','args':{'days':[1,2,3,4,5]}}]
            if any('torch' in s for s in said): d['steps'][1]={'type':'alert.torch','args':{'set':'Off'}}
            if len(said)>1: d['changed']='Changed as you said: '+said[-1]
            return '```json\n'+json.dumps(d)+'\n```'
        return f"model={j['model']} turns={len([x for x in m if x['role']!='system'])} system={sys_[:40]} picture={pic} said={text[:60]}"
    def openai(s,t):
        j=json.loads(t); m=j['model']
        if m=='missing': return s.send(404,{'error':{'message':'no such model'}})
        if m=='busy': return s.send(429,{'error':{'message':'slow down'}})
        if m=='broken': return s.send(500,{'error':{'message':'it broke'}})
        if m=='empty': return s.send(200,{'choices':[]})
        if m=='html': return s.send(200,'<html>login</html>','text/html')
        if s.headers.get('authorization')=='Bearer badkey': return s.send(401,{'error':{'message':'bad key'}})
        pic=any(isinstance(x['content'],list) and any(c['type']=='image_url' and c['image_url']['url'].startswith('data:image/jpeg;base64,/9j') for c in x['content']) for x in j['messages']); s.send(200,{'choices':[{'message':{'role':'assistant','content':s.answer(j,pic)}}]})
    def anthropic(s,t):
        j=json.loads(t)
        if s.headers.get('x-api-key')!='goodkey': return s.send(401,{'type':'error','error':{'message':'invalid x-api-key'}})
        if not s.headers.get('anthropic-version') or not j.get('max_tokens'): return s.send(400,{'type':'error','error':{'message':'bad request'}})
        pic=any(isinstance(x['content'],list) and any(c['type']=='image' and c['source']['type']=='base64' for c in x['content']) for x in j['messages']); s.send(200,{'content':[{'type':'text','text':s.answer(j,pic)}],'stop_reason':'end_turn'})
    def google(s,host,p,q,body,t):
        if host=='api.ipify.org': return s.send(200,'203.0.113.7','text/plain')
        if host in('vision.googleapis.com','language.googleapis.com','speech.googleapis.com','texttospeech.googleapis.com'):
            if s.headers.get('x-goog-api-key')!='goodkey': return s.send(400,{'error':{'message':'API key not valid'}})
            if host[0]=='v': k=json.loads(t)['requests'][0]['features'][0]['type']; return s.send(200,{'responses':[{'fullTextAnnotation':{'text':'STOP'}} if k=='TEXT_DETECTION' else {'labelAnnotations':[{'description':'Sign'},{'description':'Red'}]} if k=='LABEL_DETECTION' else {'localizedObjectAnnotations':[{'name':'Car'}]}]})
            if host[0]=='l': return s.send(200,{'documentSentiment':{'score':0.8}} if 'Sentiment' in p else {'entities':[{'name':'Paris'}]} if 'Entities' in p else {'categories':[{'name':'/Travel'}]})
            if host[0]=='s': return s.send(200,{'results':[{'alternatives':[{'transcript':'hello there'}]},{'alternatives':[{'transcript':' again'}]}]})
            return s.send(200,{'audioContent':base64.b64encode(wav()).decode()})
        if host=='oauth2.googleapis.com': return s.send(200,{'access_token':'drivetoken','refresh_token':'r','expires_in':3600})
        if host=='www.googleapis.com': return s.drive(p,q,body,t)
        s.send(404,'{}')
    def drive(s,p,q,body,t):
        base='http://www.googleapis.com'; pub=lambda f:{k:v for k,v in f.items() if k!='data'}
        if p=='/session': f=files[q['id']]; f['data']=body; f['size']=str(len(body)); return s.send(200,pub(f))
        if s.headers.get('authorization')!='Bearer drivetoken': return s.send(401,{'error':{'message':'bad token'}})
        if p=='/drive/v3/about': return s.send(200,{'user':{'emailAddress':'tester@example.com'}})
        if p.startswith('/upload/drive/v3/files'):
            i=p.split('/files')[1].strip('/'); m=json.loads(t)
            if not i: i=f'f{next(ids)}'; files[i]={'id':i,'trashed':False,'mimeType':s.headers.get('x-upload-content-type','text/plain'),'webViewLink':'https://drive/'+i,'modifiedTime':'2026-01-01T00:00:00Z','parents':['root']}
            files[i].update(m); return s.send(200,b'',Location=f'https://www.googleapis.com/session?id={i}')
        if p=='/drive/v3/files' and s.command=='POST': i=f'f{next(ids)}'; files[i]={'id':i,'trashed':False,'webViewLink':'https://drive/'+i,'modifiedTime':'2026-01-01T00:00:00Z','parents':['root'],**json.loads(t)}; return s.send(200,pub(files[i]))
        if p=='/drive/v3/files':
            w=q['q']; l=[f for f in files.values() if (m:=re.search(r"trashed = (\w+)",w)) is None or f['trashed']==(m[1]=='true')]
            if m:=re.search(r"name = '((?:[^'\\]|\\.)*)'",w): l=[f for f in l if f['name']==m[1].replace("\\'","'")]
            if m:=re.search(r"name contains '([^']*)'",w): l=[f for f in l if m[1] in f['name']]
            if m:=re.search(r"'(\w+)' in parents",w): l=[f for f in l if m[1] in f['parents']]
            if m:=re.search(r"mimeType (!?=) '([^']*)'",w): l=[f for f in l if (f['mimeType']==m[2])==(m[1]=='=')]
            at=int(q.get('pageToken','0')); r={'files':[pub(f) for f in l[at:at+2]]}
            if at+2<len(l): r['nextPageToken']=str(at+2)
            return s.send(200,r)
        m=re.match(r'/drive/v3/files/(\w+)(/\w+)?$',p); f=files.get(m[1]) if m else None
        if not f: return s.send(404,{'error':{'message':'File not found'}})
        if m[2]=='/permissions': f['shared']=True; return s.send(200,{'id':'x'})
        if m[2]=='/export': return s.send(200,b'%PDF-1.4 exported',q['mimeType'])
        if s.command=='PATCH': f.update(json.loads(t)); return s.send(200,pub(f))
        if q.get('alt')=='media': return s.send(200,f.get('data',b''),f['mimeType'])
        s.send(200,pub(f))
class Broker(socketserver.BaseRequestHandler):
    def handle(s):
        c=s.request; mine=[]
        def rd(n):
            b=b''
            while len(b)<n:
                x=c.recv(n-len(b))
                if not x: raise EOFError
                b+=x
            return b
        try:
            while True:
                h=rd(1)[0]; n=0; m=1
                while True:
                    b=rd(1)[0]; n+=(b&127)*m; m*=128
                    if b<128: break
                d=rd(n); k=h>>4
                if k==1:
                    fl=d[7]; at=10; out=[]
                    for on in (True,fl&128,fl&64):
                        if on: z=struct.unpack('>H',d[at:at+2])[0]; out.append(d[at+2:at+2+z].decode()); at+=2+z
                    ok=not(fl&64) or out[-1]=='brokerpw'; log.append(f'MQTT connect {out[1:]} {"ok" if ok else "refused"}'); c.sendall(bytes([32,2,0,0 if ok else 5]))
                    if not ok: return
                elif k==3:
                    z=struct.unpack('>H',d[:2])[0]; topic=d[2:2+z].decode(); log.append(f'MQTT publish {topic} [{d[2+z:].decode()}] retain={h&1}')
                    if h&1: retained[topic]=d[2+z:]
                    for f,k2 in list(subs):
                        if f==topic or f=='#' or f.endswith('/#') and topic.startswith(f[:-1]): k2.sendall(bytes([48,len(d)])+d)
                elif k==8: z=struct.unpack('>H',d[2:4])[0]; f=d[4:4+z].decode(); subs.append((f,c)); mine.append((f,c)); log.append('MQTT subscribe '+f); c.sendall(bytes([144,3])+d[:2]+b'\0')
                elif k==12: c.sendall(bytes([208,0]))
                elif k==14: return
        except (EOFError,OSError): pass
        finally: [subs.remove(x) for x in mine if x in subs]
class Echo(socketserver.BaseRequestHandler):
    def handle(s):
        d=s.request.recv(4096); log.append('TCP '+repr(d))
        if d.startswith(b'mute'): time.sleep(30); return
        s.request.sendall(b'echo:'+d)
class Udp(socketserver.BaseRequestHandler):
    def handle(s): d,k=s.request; log.append('UDP '+repr(d) if len(d)<100 else 'UDP magic '+d.hex()[:24]); d.startswith(b'mute') or k.sendto(b'echo:'+d,s.client_address)
def start():
    class T(socketserver.ThreadingTCPServer): daemon_threads=True; allow_reuse_address=True
    class H(http.server.ThreadingHTTPServer): daemon_threads=True; request_queue_size=64
    class U(socketserver.ThreadingUDPServer): daemon_threads=True; allow_reuse_address=True
    for x in (H(('127.0.0.1',HTTP),Web),T(('127.0.0.1',MQTT),Broker),T(('127.0.0.1',TCP),Echo),U(('127.0.0.1',TCP),Udp)): threading.Thread(target=x.serve_forever,daemon=True).start()
    return log
if __name__=='__main__': start(); print(f'http {HTTP}, mqtt {MQTT}, tcp and udp {TCP}'); threading.Event().wait()
