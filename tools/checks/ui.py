"""Walks the pages at several window sizes and reports controls without a name, targets under 48 dp and anything under a system bar.
Pictures land in shots/. Usage: ui.py <port> <token file> <serial> [sizes,…] [pages,…]   A size ending in ! only takes pictures.   Sizes are listed below; seed.py first gives it something to show.
The pages that start with + take a few taps to reach. "+" alone means all of those. A page ending in ~ is looked at from the top all the way down."""
from lib import *
import threading,xml.etree.ElementTree as ET
SIZES={'phone':('1080x2400',420,1.0),'tiny':('640x960',320,1.0),'small':('720x1280',320,1.0),'big':('1080x2400',420,2.0),'land':('2400x1080',420,1.0),'fold':('1768x2208',420,1.0),'tablet':('1600x2560',320,1.0),'wide':('2560x1600',320,1.0),
 'rtl':('1080x2400',420,1.0,f'cmd locale set-app-locales {P} --locales ar'),'bold':('1080x2400',420,1.3,'settings put secure font_weight_adjustment 300'),'buttons':('1080x2400',420,1.0,'cmd overlay enable com.android.internal.systemui.navbar.threebutton'),'dark':('1080x2400',420,1.0,'cmd uimode night yes'),
 'old':('1080x1920',480,1.0),'half':('1080x1160',420,1.0),'third':('1080x780',420,1.0)}
PAGES=['home','tasks','screens','activity','more','variables','health','settings','recipes','backups','tiles','draft','import','search','stats','remote','about','reference','reference/a-alert.notify','reference/t-net.wifi','reference/e-list','recipe/night','export/home','flow/fnight','task/tnight','history/tday','quick','one','privacy','licences']
def shot(n,scale='30%'): os.makedirs(SHOTS,exist_ok=True); subprocess.run(f"adb -s {S} exec-out screencap -p | magick - -resize {scale} -quality 80 {SHOTS}/{n}.jpg",shell=True)
def size(k): px,d,f,*x=SIZES[k]; reset(); [sh(c) for c in x]; sh(f'wm size {px}; wm density {d}; settings put system font_scale {f}'); time.sleep(2.5); return d/160
def reset(): sh('wm size reset; wm density reset; settings put system font_scale 1.0; settings put secure font_weight_adjustment 0; cmd uimode night no; cmd overlay disable com.android.internal.systemui.navbar.threebutton'); sh(f'cmd locale set-app-locales {P} --locales ""')
def tall():
    """The checks that work by hand expect a screen of 1080x2400. A shorter phone gets one until they're done."""
    if int(re.findall(r'\d+',sh('wm size'))[1])<2200: import atexit; atexit.register(reset); size('phone')
def tree():
    for _ in range(3):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml')
        try: return ET.fromstring(sh('cat /sdcard/u.xml'))
        except ET.ParseError: time.sleep(1)
    return ET.Element('none')
def box(n): return list(map(int,re.findall(r'-?\d+',n.get('bounds','[0,0][0,0]'))))
def words(n): return ' '.join(filter(None,[x.get('text') or x.get('content-desc') for x in n.iter('node')]))
def drag(x,y,to):
    """Picks something up by its handle and puts it down again. Android 9 and older have no single movements to send, only a whole drag."""
    if sdk<29: sh(f'input draganddrop {x} {y} {x} {to} 1200')
    else: sh(f'input motionevent DOWN {x} {y}'); [sh(f'input motionevent MOVE {x} {y+(to-y)*i//8}') for i in range(1,9)]; sh(f'input motionevent UP {x} {to}')
def bars():
    o=sh("dumpsys window | grep -E 'InsetsSource.*(statusBars|navigationBars)'"); r={}
    for k in ('statusBars','navigationBars'):
        m=re.search(r'type='+k+r'.*?frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',o); r[k]=list(map(int,m.groups())) if m else None
    return r
def audit(name,dp,t=None):
    t=tree() if t is None else t; bad=[]; b=bars(); theirs={id(x) for w in t.iter('node') if w.get('class','').endswith('WebView') for x in w.iter('node')} # A web page's own links are up to whoever wrote it.
    mine=[n for n in t.iter('node') if n.get('package')==P and id(n) not in theirs]
    if not mine: return [name+': the app is not on screen']
    W=max(box(n)[2] for n in mine); H=max(box(n)[3] for n in mine)
    scrolls=[box(n) for n in mine if n.get('scrollable')=='true']; nav=b.get('navigationBars')
    taps=[n for n in mine if n.get('clickable')=='true'] # A floating button may lie over a row's own. That one scrolls out from under it, and a dump leaves out its name.
    for n in mine:
        if n.get('clickable')!='true' and n.get('checkable')!='true': continue
        x0,y0,x1,y1=box(n); w=(x1-x0)/dp; h=(y1-y0)/dp; who=words(n)
        if w<=0 or h<=0: continue
        if x0<=0 and y0<=0 and x1>=W and y1>=H: # What closes a pop-up lies behind it and fills the window.
            if not who.strip(): bad.append(f'{name}: nothing says what a tap beside it does')
            continue
        cut=any(y1>=s[3]-2 or y0<=s[1]+2 or x1>=s[2]-2 and s[0]>0 for s in scrolls)
        if not who.strip() and not cut and h>47 and w>47 and not any(c is not n and box(c)[0]<=(x0+x1)//2<=box(c)[2] and box(c)[1]<=(y0+y1)//2<=box(c)[3] and words(c).strip() and c not in list(n.iter('node')) and n not in list(c.iter('node')) for c in taps): bad.append(f'{name}: no name {n.get("class","").split(".")[-1]} at {n.get("bounds")}')
        if (h<47.5 or w<47.5) and not cut and y1<H-2 and h>4: bad.append(f'{name}: {w:.0f}x{h:.0f} dp "{who[:40]}"')
        if nav and nav[3]-nav[1]<nav[2]-nav[0] and y0<nav[1]<y1-4 and not cut and not any(s[1]<=y0 and s[3]>=nav[1] and s[0]<=x0 and s[2]>=x1 for s in scrolls): bad.append(f'{name}: under the navigation bar "{who[:40]}" {n.get("bounds")} bar {nav}')
    return bad
def page(p,wait=1.2): sh(f'cmd statusbar collapse; am start -n {P}/{C}.ui.MainActivity --es page {p}'); time.sleep(wait)
def find(k,t=None,nth=0):
    l=[n for n in (tree() if t is None else t).iter('node') if k in (n.get('text'),n.get('content-desc'))]; return box(l[nth]) if len(l)>nth else None
def tap(k,wait=1.0,nth=0,ms=0):
    """Taps what is called [k], or holds it for [ms]. Looks twice, because pages take a moment on a busy computer."""
    b=find(k,nth=nth) or (time.sleep(1.5) or find(k,nth=nth))
    if not b: print('     nothing called',k,flush=True); return False
    x,y=(b[0]+b[2])//2,(b[1]+b[3])//2; sh(f'input swipe {x} {y} {x} {y} {ms}' if ms else f'input tap {x} {y}'); time.sleep(wait); return True
def hold(k,**a): return tap(k,ms=900,**a)
def typ(s): sh('input text '+s.replace(' ','%s')); time.sleep(.6)
def says(*k): x=words(tree()); return all(i in x for i in k)
def clear(): [run('hide',[['scr.hide',{'screen':s['id']}]],t=15) for s in api('/api/workspace').get('screens',[]) if s['id'] in ('tweb','tvid','tform')]
def bring(**k): return run('bring',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo',**k})}]])
LAMP={'id':'uilamp','name':'Lamp on','params':[{'name':'room','label':'Your room','default':'Hall','ask':True},{'name':'level','label':'How bright','type':'number','default':'30','ask':True},{'name':'slow','label':'Fade in slowly','type':'switch','default':'true','ask':True}],'steps':[{'id':'uil1','type':'var.set','args':{'name':'Lamp','to':'%room %level'}}]}
def things():
    """What the pages behind a few taps need: an open project, a locked one, a task with inputs and a screen with a countdown."""
    if any(p['id']=='uishut' for p in api('/api/workspace').get('projects',[])): return
    clock=lambda i,n,mode: {'id':i,'name':n,'mode':mode,'root':{'id':'r'+i,'type':'column','props':{'padding':'20','gap':'8','width':'fill'},'children':[{'id':'t'+i,'type':'text','props':{'text':'Tea is ready in'}},{'id':'c'+i,'type':'countdown','name':'left','props':{'timer':'Tea','size':'48','weight':'bold','text':'No timer'}},{'id':'e'+i,'type':'text','props':{'text':'Black tea takes four minutes'}}]}}
    bring(projects=[{'id':'uiopen','name':'Cabin','icon':'home','order':1},{'id':'uishut','name':'Private','locked':True,'order':2}],tasks=[{**LAMP,'projectId':'uiopen'},{'id':'uisecret','name':'Secret task','projectId':'uishut','steps':[]}],screens=[clock('uiclock','Tea clock','DIALOG'),clock('uiwidget','Tea widget','WIDGET')])
def slide(k,tries=14):
    """Scrolls until [k] is well inside the window."""
    W,H=map(int,re.findall(r'(\d+)x(\d+)',sh('wm size'))[-1])
    for _ in range(tries):
        b=find(k)
        if b and b[3]<H*.8: return b
        sh(f'input swipe {W//2} {H*7//10} {W//2} {H*4//10} 250'); time.sleep(.7)
def fill():
    page('import'); j=json.dumps({'app':'Flowrivo','title':'Lamp','note':'Turns a lamp on in the room you choose.','tasks':[{**LAMP,'id':'uinew'}]})
    if find('Paste from clipboard'): page('home',.6); run('clip',[['sys.clip_set',{'text':'%j'}]],inp={'j':j}); page('import'); tap('Paste from clipboard',2)
    slide('Your room')
def shown(): run('tea',[['wid.timer',{'name':'Tea','m':'4'}],['scr.show',{'screen':'Tea clock'}]]); time.sleep(1.5)
def widget():
    """The countdown on the home screen, which is put there once. It stands still, because a home screen that keeps moving can't be read."""
    run('hide',[['scr.hide',{'screen':'Tea clock'}]]); run('tea',[['wid.timer',{'name':'Tea','m':'4'}],['wid.timer',{'name':'Tea','do':'pause'}]]); there=lambda: find('Tea is ready in') is not None
    if run('wd',[['wid.update',{'widget':'Tea widget','add':'false'}]]).get('status')!='DONE':
        page('home'); run('wa',[['wid.update',{'widget':'Tea widget','add':'true'}]]); time.sleep(3); [tap(k,2) for k in ('Add automatically','Add to home screen','Add to Home screen','Add') if find(k)]; time.sleep(2)
    sh('input keyevent 3'); time.sleep(1.5)
    for _ in range(3):
        if there(): return True
        W,H=map(int,re.findall(r'(\d+)x(\d+)',sh('wm size'))[-1]); sh(f'input swipe {W*9//10} {H//3} {W//10} {H//3} 200'); time.sleep(1.2)
    print('     no widget on the home screen',words(tree())[:300])
def web(html):
    """Web pop-up with [html]. It stays open for the picture and then closes itself."""
    sh('input keyevent 4'); page('home'); run('web',[['ask.html',{'html':html,'timeout':'15'}]],t=1); time.sleep(2)
PLAIN='<h2>Tea is ready</h2><p>Black tea takes four minutes, green tea three. <a href="https://example.com">Read more</a></p>'
TAPS={'+project':lambda: (page('home'),tap('Switch project'),tap('Edit Cabin',1.5)),'+project2':lambda: slide('Lock this project'),'+menu':lambda: (sh('input keyevent 4'),page('home'),tap('Switch project')),
 '+locked':lambda: page('task/uisecret'),'+fill':fill,'+fill2':lambda: slide('Every flow arrives switched off, so nothing runs until you say so.'),'+inputs':lambda: (sh('input keyevent 4'),page('task/uilamp',1.8),tap('More'),tap('Task settings',1.5),slide('Label')),'+ask':lambda: slide('Ask for it when this is imported'),
 '+sort':lambda: (sh('input keyevent 4'),page('tasks'),tap('Sort and select')),'+text':lambda: (sh('input keyevent 4'),page('task/uilamp',1.8),tap('More')),'+clock':lambda: (sh('input keyevent 4'),page('screen/uiclock',2)),'+element':lambda: tap('left',1.5),'+shown':lambda: (sh('input keyevent 4'),page('home'),shown()),
 '+web':lambda: web(PLAIN),'+web2':lambda: web('<body style="background:#123;color:#fed;margin:24px"><h2>My own colours</h2><p>A short page</p></body>'),'+web3':lambda: web('<h2>A long page</h2>'+''.join(f'<p>Line {i} of a page that is longer than the window</p>' for i in range(1,41))),'+widget':widget}
if __name__=='__main__':
    a=sys.argv[5:]; ks=a[0].split(',') if a else ['phone','tiny','big','land']; ps=a[1].split(',') if len(a)>1 else PAGES+['+']; n=0; clear(); ps=[q for p in ps for q in (TAPS if p=='+' else [p])]
    if any(p in TAPS for p in ps): things()
    try:
        for k in ks:
            fast=k.endswith('!'); k=k.rstrip('!'); dp=size(k)
            for p in ps:
                down=p.endswith('~'); p=p.rstrip('~'); down and page('home',.8); TAPS[p]() if p in TAPS else page(p); last=''; stuck=False; seen=set(); name=f'ui-{k}-{p.replace("/","-").replace("+","x-")}'
                if down: W,H=map(int,re.findall(r'(\d+)x(\d+)',sh('wm size'))[-1])
                for i in range(12 if down else 1):
                    pic=threading.Thread(target=shot,args=(name+(f'-{i}' if i else ''),)); pic.start(); t=tree() if down or not fast else None; pic.join(); now=words(t) if down else ''
                    if down and now==last and stuck: break # Once can also be a swipe that a busy device swallowed.
                    stuck=now==last
                    last=now
                    for l in [] if fast or p=='+widget' else audit(f'{k} {p}',dp,t):
                        if l not in seen: print(l,flush=True); n+=1; seen.add(l)
                    if down: sh(f'input swipe {W//2} {H*3//4} {W//2} {H*3//10} 300'); time.sleep(.8)
            if '+shown' in ps: run('hide',[['scr.hide',{'screen':'Tea clock'}]])
    finally: reset()
    print('looked at',len(ps),'pages in',len(ks),'sizes,',n,'findings')
