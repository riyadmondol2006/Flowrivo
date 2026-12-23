"""Walks the pages at several window sizes and reports controls without a name, targets under 48 dp and anything under a system bar.
Pictures land in shots/. Usage: ui.py <port> <token file> <serial> [sizes,…] [pages,…]   Sizes: """
from lib import *
import xml.etree.ElementTree as ET
SIZES={'phone':('1080x2400',420,1.0),'tiny':('640x960',320,1.0),'small':('720x1280',320,1.0),'big':('1080x2400',420,2.0),'land':('2400x1080',420,1.0),'fold':('1768x2208',420,1.0),'tablet':('1600x2560',320,1.0),'wide':('2560x1600',320,1.0)}
PAGES=['home','tasks','screens','activity','more','variables','health','settings','recipes','backups','tiles','draft','import','search','stats','remote','about','recipe/night','export/home']
def shot(n,scale='30%'): os.makedirs(SHOTS,exist_ok=True); subprocess.run(f"adb -s {S} exec-out screencap -p | magick - -resize {scale} -quality 80 {SHOTS}/{n}.jpg",shell=True)
def size(k): px,d,f=SIZES[k]; sh(f'wm size {px}; wm density {d}; settings put system font_scale {f}'); time.sleep(2.5); return d/160
def reset(): sh('wm size reset; wm density reset; settings put system font_scale 1.0')
def tree():
    for _ in range(3):
        sh('rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml')
        try: return ET.fromstring(sh('cat /sdcard/u.xml'))
        except ET.ParseError: time.sleep(1)
    return ET.Element('none')
def box(n): return list(map(int,re.findall(r'-?\d+',n.get('bounds','[0,0][0,0]'))))
def words(n): return ' '.join(filter(None,[x.get('text') or x.get('content-desc') for x in n.iter('node')]))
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
        if not who.strip(): bad.append(f'{name}: no name {n.get("class","").split(".")[-1]} at {n.get("bounds")}')
        if (h<47.5 or w<47.5) and not cut and y1<H-2: bad.append(f'{name}: {w:.0f}x{h:.0f} dp "{who[:40]}"')
        if nav and nav[3]-nav[1]<nav[2]-nav[0] and y0<nav[1]<y1-4 and not cut: bad.append(f'{name}: under the navigation bar "{who[:40]}"')
    return bad
def page(p,wait=1.2): sh(f'am start -n {P}/{C}.ui.MainActivity --es page {p}'); time.sleep(wait)
if __name__=='__main__':
    a=sys.argv[5:]; ks=a[0].split(',') if a else ['phone','tiny','big','land']; ps=a[1].split(',') if len(a)>1 else PAGES; n=0
    try:
        for k in ks:
            dp=size(k)
            for p in ps:
                page(p)
                for l in audit(f'{k} {p}',dp): print(l,flush=True); n+=1
                shot(f'ui-{k}-{p.replace("/","-")}')
    finally: reset()
    print('looked at',len(ps),'pages in',len(ks),'sizes,',n,'findings')
