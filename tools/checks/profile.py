"""Flowrivo in a work profile beside the one in the main user: it opens, keeps its own data, and neither disturbs the other. Makes a profile and takes it away again."""
from lib import *
sh('logcat -b crash -c'); task('kmain',[('var.set',{'name':'Kmain','to':'1'})]); before=pid(); r=sh('pm create-user --profileOf 0 --managed FlowrivoCheck'); m=re.search(r'id (\d+)',r); u=m and m.group(1)
if not ok('a work profile can be made here',u,r): raise SystemExit
try:
    sh(f'am start-user -w {u} 2>&1 | grep -q Success || am start-user {u}'); ok('installs into it','installed for user' in sh(f'pm install-existing --user {u} {P}'))
    x=sh(f'am start -W --user {u} -n {P}/{C}.ui.MainActivity'); time.sleep(6); t=texts(); ok('opens with its own empty start','Status: ok' in x and 'Get started' in t,(x,t[:20]))
    tap('Get started',2); time.sleep(3); t=texts(); ok('gets past the welcome page','kmain' not in t and 'Get started' not in t,t[:30]); print('     page:',[y for y in t if y][:10])
    procs=sh(f'ps -A -o USER,NAME | grep {P}').split('\n'); ok('both run side by side',any(p.startswith(f'u{u}_') for p in procs) and any(p.startswith('u0_') for p in procs),procs)
    ok('the main one carried on',before in pid().split(),(before,pid())); ok('and still has its task',any(k['id']=='kmain' for k in api('/api/workspace')['tasks']))
    a=run('kmain',[['var.set',{'name':'Kmain','to':'2'}]]); ok('and runs tasks',a.get('status')=='DONE',a)
finally: print('     removed:',sh(f'pm remove-user {u}'))
c=sh('logcat -d -b crash'); ok('no crashes',P not in c,c[-600:])
