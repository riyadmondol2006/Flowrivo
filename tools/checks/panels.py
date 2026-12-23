"""Pages, dialogs and floating panels holding a web page, a video and a form: nothing see-through, the keyboard opens, Back works.
Usage: panels.py <port> <token file> <serial> [web,video,form,back]   Pictures: shots/pn-*"""
from ui import *
def node(k,p,i=0): return {'id':f'n{k}{i}','type':k,'name':k,'props':p}
def scr(i,kids,root={}): return {'id':i,'name':i,'root':{'id':'r'+i,'type':'column','props':{'padding':'16',**root},'children':kids}}
VIDEO='/sdcard/Download/flowrivo-test.mp4'
L=[scr('tweb',[node('text',{'text':'Above'}),node('web',{'html':'<body style="background:#ff00ff"><h1>Page</h1><select><option>A<option>B</select><input value=type>','height':'160','width':'fill'}),node('text',{'text':'Below'})]),
 scr('tvid',[node('text',{'text':'Above'}),node('video',{'url':VIDEO,'auto':'true','height':'200','width':'fill'}),node('text',{'text':'Below'})]),
 scr('tform',[node('text',{'text':'Panel','size':'22'}),node('input',{'label':'Name','width':'240'}),node('dropdown',{'items':'One,Two,Three','label':'Pick','width':'240'}),node('slider',{'width':'240','value':'40'}),node('button',{'text':'Go'})],{'background':'surface','corner':'20'})]
def show(s,m,**k): return run('show',[['scr.show',{'screen':s,'mode':m,**k}]],t=20).get('status')=='DONE'
def hide(s): run('hide',[['scr.hide',{'screen':s}]],t=20); time.sleep(.6)
def colours(n,crop=''):
    """How many different colours a part of a picture has, and the most common one. A wallpaper has thousands."""
    o=subprocess.run(f"adb -s {S} exec-out screencap -p | magick - {crop} +repage -resize 25% -depth 8 -format %c histogram:info:- | sort -rn | head -3; true",shell=True,capture_output=True,text=True).stdout; return re.findall(r'#[0-9A-F]{6}',o)
def frames():
    """Where our floating windows are."""
    r=[]
    for w in re.split(r'\n\s*Window #\d+ ',sh('dumpsys window windows')):
        m=re.search(r'(?:mFrame| frame)=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',w)
        if w.startswith('Window{') and P+'}' in w.split('\n')[0] and re.search(r'ty=(APPLICATION_OVERLAY|2038)',w) and m: r.append(list(map(int,m.groups())))
    return r
ime=lambda: 'true' in sh("dumpsys input_method | grep -o -m1 'mInputShown=[a-z]*'")
if __name__=='__main__':
    assert run('imp',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','screens':L})}]]).get('status')=='DONE'
    if subprocess.run(f'ffmpeg -v error -y -f lavfi -i testsrc=duration=12:size=640x360:rate=24 -c:v libx264 -profile:v baseline -pix_fmt yuv420p {SHOTS}/t.mp4 && adb -s {S} push {SHOTS}/t.mp4 {VIDEO}',shell=True,capture_output=True).returncode: print('note: no test video, is ffmpeg installed?')
    dp=int(re.findall(r'\d+',sh('wm density'))[-1])/160; W,H=map(int,re.findall(r'(\d+)x(\d+)',sh('wm size'))[-1]); sh('input keyevent 3'); time.sleep(2); shot('pn-home'); start=pid()
    for s,k in (('tweb','web'),('tvid','video')):
        if not on(k): continue
        for m in ('fullscreen','overlay','dialog'):
            show(s,m); time.sleep(3)
            if k=='web': expect(f'web page is drawn in a {m}',lambda: any(int(c[1:3],16)>200 and int(c[3:5],16)<60 and int(c[5:7],16)>200 for c in colours(k,f'-crop {W*3//5}x{H*3//5}+{W//5}+{H//12}')),25)
            if m=='fullscreen': c=colours(k,f'-crop {W}x{H//4}+0+{H//2}'); expect(f'{k} page is solid, {c}',lambda: len(c)<=2,1)
            shot(f'pn-{k}-{m}'); hide(s)
    if on('form'):
        show('tform','overlay',y='85%'); time.sleep(1.5); f=(frames() or [[0,0,0,0]])[0]; print('panel at',f); x=(f[0]+f[2])//2; shot('pn-form1')
        sh(f'input tap {x} {f[1]+int(91*dp)}'); expect('keyboard opens',ime,5); time.sleep(.8); g=(frames() or [f])[0]; print('moved to',g); sh('input text hello'); time.sleep(.6); shot('pn-form2')
        y=g[1]+int(91*dp); sh(f'input swipe {g[0]+int(50*dp)} {y} {g[0]+int(50*dp)} {y} 900'); time.sleep(1.5); shot('pn-form3'); expect('the copy menu opens',lambda: len(re.findall(r'Window #\d+ Window\{\w+ u0 (?:Pop-Up Window|PopupWindow)',sh('dumpsys window windows')))>0,3)
        sh('input keyevent 4'); expect('back closes the keyboard, not the panel',lambda: not ime() and len(frames())>0,4); time.sleep(.5); f=(frames() or [f])[0]
        sh(f'input tap {x} {f[1]+int(163*dp)}'); time.sleep(1.2); shot('pn-form4'); hide('tform')
    if on('back'):
        show('tform','overlay',block='true'); time.sleep(1); sh('input keyevent 4'); expect('back closes a blocking panel',lambda: not frames(),4); hide('tform')
        show('tform','fullscreen'); time.sleep(2); sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(2.5); shot('pn-land'); expect('page survives a turn',lambda: run('chk',[['scr.check',{'screen':'tform'}]]).get('status')=='DONE',2); sh('settings put system user_rotation 0; settings put system accelerometer_rotation 1'); time.sleep(1); hide('tform')
    expect('same process all along',lambda: pid()==start,1)
