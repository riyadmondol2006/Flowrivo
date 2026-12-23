"""Measures the contrast of every piece of text on real pages, with the app's own colours and with four wallpaper colours, in light and dark. Android 12 and later. Needs Pillow.
Run seed.py first. Usage: colours.py <port> <token file> <serial> [own,red,green,blue,grey,icon]   Pictures: shots/cl-*"""
from ui import *
import io
from PIL import Image
SEEDS={'own':None,'red':'C62828','green':'7CB342','blue':'2947D6','grey':'8A8578'}
PAGES=['home','flow/fnight','task/tnight','screens','more','recipe/night','settings','activity']
KEY='theme_customization_overlay_packages'; LOW=4.5
def lum(c): r=[(x/255)/12.92 if x/255<=.03928 else ((x/255+.055)/1.055)**2.4 for x in c[:3]]; return .2126*r[0]+.7152*r[1]+.0722*r[2]
def ratio(a,b): a,b=sorted((lum(a),lum(b)),reverse=True); return (a+.05)/(b+.05)
def picture(): return Image.open(io.BytesIO(subprocess.run(A+['exec-out','screencap','-p'],capture_output=True).stdout)).convert('RGB')
def measure(im,t):
    """The background is the commonest colour in a text's box, the ink is whatever stands out most from it."""
    r=[]
    for n in t.iter('node'):
        if n.get('package')!=P or not n.get('text','').strip() or n.get('enabled')=='false': continue
        x0,y0,x1,y1=box(n)
        if x1-x0<8 or y1-y0<20 or y1>im.height-70 or y0<130: continue
        c=im.crop((x0,y0,x1,y1)).getcolors(1<<20) or []; back=max(c)[1]; ink=max((k for k in c if k[0]>=3),key=lambda k:ratio(k[1],back),default=(0,back))[1]; r.append((ratio(ink,back),n.get('text')[:40].replace('\n',' '),'#%02x%02x%02x'%ink,'#%02x%02x%02x'%back))
    return r
def dyn(want):
    page('settings',1.5); t=tree(); sw=[n for n in t.iter('node') if n.get('checkable')=='true' and 'Colours from my wallpaper' in words(n)]
    if sw and (sw[0].get('checked')=='true')!=want: tap('Colours from my wallpaper',2)
was=sh(f'settings get secure {KEY}'); worst=[]
try:
    for k,s in SEEDS.items():
        if not on(k): continue
        dyn(s is not None)
        if s: v=json.dumps({'android.theme.customization.system_palette':s,'android.theme.customization.accent_color':s,'android.theme.customization.color_source':'preset','android.theme.customization.theme_style':'TONAL_SPOT'}); sh(f"settings put secure {KEY} '{v}'"); time.sleep(4)
        for night in ('no','yes'):
            sh('cmd uimode night '+night); time.sleep(3); n=0; low=[]
            for p in PAGES: page(p,1.3); im=picture(); m=measure(im,tree()); n+=len(m); low+=[(p,)+x for x in m if x[0]<LOW]; im.resize((im.width*3//10,im.height*3//10)).save(f"{SHOTS}/cl-{k}-{'dark' if night=='yes' else 'light'}-{p.replace('/','-')}.jpg",quality=82)
            print('ok  ' if not low else 'LOW ',k,'dark' if night=='yes' else 'light',n,'texts measured',flush=True); [print(f'     {x[0]}: {x[1]:.1f} "{x[2]}" {x[3]} on {x[4]}') for x in sorted(set(low),key=lambda x:x[1])[:10]]
    if on('icon'):
        def themed():
            sh('am start -a android.intent.action.SET_WALLPAPER -p com.google.android.apps.wallpaper'); time.sleep(3); tap('Home screen',2)
            for _ in range(6):
                for k in ('Themed icons','Themed icon'):
                    if find(k): return tap(k,2)
                sh('input swipe 540 1900 540 900 250'); time.sleep(.8)
            shot('cl-nothemed'); return False
        done=themed(); shot('cl-themed-setting'); sh('input keyevent 3'); time.sleep(2.5); shot('cl-icon-light','50%'); sh('cmd uimode night yes'); time.sleep(3); shot('cl-icon-dark','50%'); sh('cmd uimode night no'); print('ok   themed icon pictures taken' if done else 'note: this launcher has no switch for themed icons where I looked')
        if done: themed(); sh('input keyevent 3')
finally: dyn(False); sh('cmd uimode night no'); sh(f"settings put secure {KEY} '{was}'" if was and was!='null' else f'settings delete secure {KEY}')
