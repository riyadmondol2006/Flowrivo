"""A small made-up set of flows, tasks and variables to look at. Usage: seed.py <port> <token file> <serial>"""
from lib import *
S1=lambda i,t,a={},**k:{'id':i,'type':t,'args':a,**k}
api('/api/task/tnight','PUT',{'id':'tnight','name':'Wind down','icon':'moon','tags':['evening'],'steps':[S1('a1','snd.dnd',{'mode':'priority'}),S1('a2','flow.if',cond={'kind':'test','left':'%BATT','op':'LT','right':'30'}),S1('a3','alert.notify',{'title':'Charge the phone tonight','text':'%BATT% left'}),S1('a4','flow.else'),S1('a5','disp.brightness',{'level':'20%'}),S1('a6','flow.endif'),S1('a7','flow.for',{'var':'light','items':'hall,kitchen,porch'}),S1('a8','var.set',{'name':'Last','to':'%light'},label='Remember which one'),S1('a9','flow.endfor')]})
api('/api/task/tday','PUT',{'id':'tday','name':'Back to normal','icon':'sun','steps':[S1('b1','snd.dnd',{'mode':'all'})],'order':1})
api('/api/flow/fnight','PUT',{'id':'fnight','name':'Quiet nights','enabled':True,'tags':['evening'],'trigger':{'id':'g','children':[{'kind':'trigger','id':'l1','type':'time.between','args':{'from':'22:30','to':'07:00'}},{'kind':'group','id':'g2','mode':'ANY','children':[{'kind':'trigger','id':'l2','type':'power.plugged'},{'kind':'trigger','id':'l3','type':'net.wifi','args':{'ssid':'Home'}}]}]},'enterTaskId':'tnight','exitTaskId':'tday'})
api('/api/flow/fcar','PUT',{'id':'fcar','name':'In the car','enabled':False,'order':1,'trigger':{'id':'h','children':[{'kind':'trigger','id':'m1','type':'net.bt_connected','args':{'name':'My car'}}]},'enterTaskId':'tday'})
api('/api/variables','PUT',{'HomeMode':'away','LastTrip':'12 km'})
print(run('tnight-run',[['var.set',{'name':'Hello','to':'world'}]]).get('status'))
