"""Walks the pages at several window sizes and reports controls without a name, targets under 48 dp and anything under a system bar.
Pictures land in shots/. Usage: ui.py <port> <token file> <serial> [sizes,…] [pages,…]   A size ending in ! only takes pictures.   Sizes are listed below; seed.py first gives it something to show."""
from lib import *
import xml.etree.ElementTree as ET
SIZES={'phone':('1080x2400',420,1.0),'tiny':('640x960',320,1.0),'small':('720x1280',320,1.0),'big':('1080x2400',420,2.0),'land':('2400x1080',420,1.0),'fold':('1768x2208',420,1.0),'tablet':('1600x2560',320,1.0),'wide':('2560x1600',320,1.0),
 'rtl':('1080x2400',420,1.0,f'cmd locale set-app-locales {P} --locales ar'),'bold':('1080x2400',420,1.3,'settings put secure font_weight_adjustment 300'),'buttons':('1080x2400',420,1.0,'cmd overlay enable com.android.internal.systemui.navbar.threebutton'),'dark':('1080x2400',420,1.0,'cmd uimode night yes'),
 'old':('1080x1920',480,1.0),'half':('1080x1160',420,1.0),'third':('1080x780',420,1.0)}
PAGES=['home','tasks','screens','activity','more','variables','health','settings','recipes','backups','tiles','draft','import','search','stats','remote','about','recipe/night','export/home']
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
    t=tree() if t is None else t; bad=[]; b=bars(); mine=[n for n in t.iter('node') if n.get('package')==P]
    if not mine: return [name+': the app is not on screen']
    W=max(box(n)[2] for n in mine); H=max(box(n)[3] for n in mine)
    scrolls=[box(n) for n in mine if n.get('scrollable')=='true']; nav=b.get('navigationBars')
    for n in mine:
        if n.get('clickable')!='true' and n.get('checkable')!='true': continue
        x0,y0,x1,y1=box(n); w=(x1-x0)/dp; h=(y1-y0)/dp; who=words(n)
        if w<=0 or h<=0: continue
        cut=any(y1>=s[3]-2 or y0<=s[1]+2 or x1>=s[2]-2 and s[0]>0 for s in scrolls)
        if not who.strip() and h>4: bad.append(f'{name}: no name {n.get("class","").split(".")[-1]} at {n.get("bounds")}')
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
if __name__=='__main__':
    a=sys.argv[5:]; ks=a[0].split(',') if a else ['phone','tiny','big','land']; ps=a[1].split(',') if len(a)>1 else PAGES; n=0; clear()
    try:
        for k in ks:
            fast=k.endswith('!'); k=k.rstrip('!'); dp=size(k)
            for p in ps:
                page(p)
                for l in [] if fast else audit(f'{k} {p}',dp): print(l,flush=True); n+=1
                shot(f'ui-{k}-{p.replace("/","-")}')
    finally: reset()
    print('looked at',len(ps),'pages in',len(ks),'sizes,',n,'findings')
