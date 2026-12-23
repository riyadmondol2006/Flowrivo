"""Shows every screen element in every window style and watches for crashes. The last screens hold all of them; look at the pictures in shots/. Names of elements do only those."""
from lib import *

K={'column':{'gap':'4','scroll':'true'},'row':{'arrange':'between'},'wrap':{},'box':{'place':'center'},'card':{'padding':'16'},'canvas':{},'spacer':{'size':'16'},'divider':{'color':'#ff8800'},
'countdown':{'timer':'Tea','size':'32'},'text':{'text':'<b>Hi</b> there','html':'true','marquee':'true'},'image':{'image':'https://httpbin.org/image/png','fit':'crop','height':'80'},'icon':{'icon':'star','color':'primary'},'progress':{'value':'40','shape':'ring'},'web':{'html':'<p>x</p>','height':'120'},'video':{'url':'https://example.com/none.mp4','auto':'true','height':'120'},'map':{'value':'23.8,90.4','height':'160'},'list':{'items':'a,b,c','height':'100','columns':'2','icons':'home,,car'},
'button':{'text':'Go','icon':'play','style':'tonal'},'iconbutton':{'icon':'play','style':'filled'},'input':{'label':'Name','keyboard':'number','var':'x'},'switch':{'text':'On','var':'y'},'checkbox':{'text':'On','var':'y'},'slider':{'var':'z','min':'0','max':'10'},'range':{'var':'z'},'segments':{'items':'a,b','var':'q'},'chips':{'items':'a,b','var':'q'},'dropdown':{'items':'a,b','var':'q'},'stepper':{'var':'n'},'draw':{'height':'120'},'countdown':{'timer':'Tea','text':'Nothing on'},
'topbar':{'text':'Title','back':'true'},'tabs':{'items':'One\nTwo','value':'Two','var':'t'},'menu':{'items':'a,b','icons':'home,car'},'countdown':{'timer':'Tea'},'fab':{'icon':'add','text':'New'}}
if which: K={k:p for k,p in K.items() if k in which}
B={'visible':'1 = 1','alpha':'80','rotate':'5','scale':'1.1','shadow':'4','corner':'12','border':'1,#808080','margin':'4','padding':'4','background':'#22334455'}
def node(k,p,i=0): return {'id':f'n{k}{i}','type':k,'name':k,'props':p,'children':[{'id':f'c{k}{i}','type':'text','props':{'text':k}}] if k in('column','row','wrap','box','card','canvas') else [{'id':f'c{k}{i}','type':'text','props':{'text':'%index. %item'}},{'id':f'd{k}{i}','type':'icon','props':{'icon':'%icon'}}] if k=='list' and i else []}
scr=[]
for k,p in K.items(): scr.append({'id':'swp'+k,'name':'S '+k,'root':{'id':'r'+k,'type':'column','children':[node(k,p),node(k,{},1),node(k,{**p,**B},2)]}})
scr.append({'id':'swpall','name':'S all','root':{'id':'rall','type':'column','props':{'scroll':'true'},'children':[node(k,p) for k,p in K.items()]}})
print(run('imp',[['fl.import',{'from':'text','text':json.dumps({'app':'Flowrivo','screens':scr})}]])['steps'][-1].get('changed'))
sh('input keyevent 3'); start=pid(); bad=0; modes=['fullscreen','dialog','overlay','sheet']
for k in list(K)+['all']:
    for m in modes:
        r=run('show',[['scr.show',{'screen':'S '+k,'mode':m}]],t=15); time.sleep(.9 if k!='all' else 3); now=pid()
        if k=='all': subprocess.run(f"adb -s {S} exec-out screencap -p > {SHOTS}/all-{S[-4:]}-{m}.png",shell=True)
        if r.get('status')!='DONE' or now!=start:
            bad+=1; e=subprocess.run(A+['logcat','-d','-b','crash'],capture_output=True,text=True).stdout; print('FAIL',k,m,r.get('status'),r.get('message') or r.get('error'),re.findall(r'AndroidRuntime: ((?:Caused by: )?[\w.]+(?:Exception|Error).*)',e)[-1:]); sh('logcat -b crash -c'); time.sleep(6)
            if not pid(): sh(f'am start -n {P}/{C}.ui.MainActivity'); time.sleep(4); sh('input keyevent 3')
            start=pid()
        run('hide',[['scr.hide',{'screen':'S '+k}]],t=15); time.sleep(.3)
print('swept',len(K),'kinds in',len(modes),'styles,',bad,'bad')
