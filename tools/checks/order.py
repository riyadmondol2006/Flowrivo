"""The order a screen reader meets things in, for the main pages, the editors and a dialog. Lists every stop and marks any that jumps back up the page.
Run seed.py first. Usage: order.py <port> <token file> <serial>"""
from ui import *
tall()
def stops(t):
    """What gets read as one: a control with everything in it, or a piece of text on its own."""
    r=[]
    def go(n):
        if n.get('package')==P:
            tap=n.get('clickable')=='true' or n.get('checkable')=='true'; own=n.get('text') or n.get('content-desc')
            if tap: kids=[k for k in n.iter('node') if k is not n and (k.get('clickable')=='true' or k.get('checkable')=='true')]; inner={id(x) for k in kids for x in k.iter('node')}; r.append((' '.join(filter(None,[x.get('text') or x.get('content-desc') for x in n.iter('node') if id(x) not in inner])),box(n))); [go(k) for k in kids]; return
            if own: r.append((own,box(n)))
        for k in n: go(k)
    for k in t: go(k)
    return r
def look(name):
    # The dump lists the title bar last. The app itself asks for it to be read first (traversalIndex in Page), which a dump doesn't show.
    bar=int(290*int(re.findall(r'\d+',sh('wm density'))[-1])/420)
    s=stops(tree()); bad=[(a[0][:30],b[0][:30]) for a,b in zip(s,s[1:]) if b[1][3]<=a[1][1]+4 and b[1][3]>bar]; print('ok  ' if not bad else 'LOOK',name,len(s),'stops:',' > '.join(x[0][:22] for x in s)); [print('     goes back up from',a,'to',b) for a,b in bad]
for p in ('home','task/tnight','flow/fnight','settings','more','recipe/night'): page(p,1.8); look(p)
api('/api/variables','PUT',{'HomeMode':'away'}); page('variables',1.5); tap('%HomeMode',1.2); look('a dialog'); sh('input keyevent 4'); page('home',1.2); tap('New flow',1.2); look('a sheet'); sh('input keyevent 4')
