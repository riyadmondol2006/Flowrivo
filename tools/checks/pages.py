"""Uses what hangs off the main pages: first start to a working flow, testing tasks, earlier versions, tiles, backups, projects, wallpaper colours, splash.
Run it on a fresh setup, before seed.py for "first". Usage: pages.py <port> <token file> <serial> [first,test,history,tiles,backup,look]"""
from ui import *
tall()
W=lambda: api('/api/workspace')
if on('first'):
    page('home',2); shot('pg-first'); tap('Flip to hush',2); shot('pg-recipe'); b=find('Add and turn on')
    if not b or b[1]>1900: sh('input swipe 500 1600 500 500 300'); time.sleep(.8)
    tap('Add and turn on',2); expect('three taps make a working flow',lambda: any(f['name']=='Flip to hush' and f.get('enabled',True) for f in W().get('flows',[])),4); shot('pg-made')
if on('test'):
    page('task/tnight',2); tap('Ways to test'); tap('Step through',1.5); expect('it pauses before the first step',lambda: says('Paused before step 1'),6); tap('Next step',1.5); expect('then before the second',lambda: says('Paused before step 2'),6); shot('pg-debug'); tap('Run to the next flag',2.5); expect('and runs to the end',lambda: not says('Paused before step'),8)
    page('task/tnight',1); tap('Ways to test'); tap('Dry run',1.5); shot('pg-dry'); page('activity',2); expect('the runs are listed',lambda: says('Wind down'),4); tap('Wind down',1.5); expect('a run shows its steps',lambda: says('Do Not Disturb'),4); shot('pg-run'); tap('Run again with the same inputs',3); expect('it can be run again',lambda: says('Replay'),5)
if on('history'):
    n=lambda: [t['name'] for t in W()['tasks'] if t['id']=='tday'][0]; t=[t for t in W()['tasks'] if t['id']=='tday'][0]; api('/api/task/tday','PUT',{**t,'name':'Changed name'}); time.sleep(1); page('history/tday',2); shot('pg-history'); tap('Restore',2); expect('an earlier version comes back',lambda: n()=='Back to normal',4)
if on('tiles'):
    page('tiles',1.5); tap('New tile',2); shot('pg-tile'); expect('a tile is made and opens',lambda: len(W().get('tiles',[]))==1 and says('Tap runs'),4); tap('Done')
if on('backup'):
    page('backups',1.5); tap('Back up now',2.5); shot('pg-backup'); api('/api/task/tday','DELETE'); l=[n for n in tree().iter('node') if re.match(r'\d{4}-\d\d-\d\d \d\d:\d\d',n.get('text',''))]; tap(l[0].get('text')) if l else None; tap('Restore',3); expect('restoring brings a deleted task back',lambda: any(t['id']=='tday' for t in W()['tasks']),6)
if on('look'):
    page('settings',1.5); tap('Colours from my wallpaper',2); shot('pg-dyn-settings'); page('home',1.5); shot('pg-dyn-home'); page('flow/fnight',1.5); shot('pg-dyn-flow'); page('settings',1.5); tap('Colours from my wallpaper',1.5); tap('Dark',3); shot('pg-forced-dark')
    sh(f'am force-stop {P}'); time.sleep(1); subprocess.Popen(A+['shell',f'am start -n {P}/{C}.ui.MainActivity']); time.sleep(.45); shot('pg-splash'); time.sleep(4); page('settings',1.5); tap('Auto',2); sh('input keyevent 3'); time.sleep(1); shot('pg-icon')
