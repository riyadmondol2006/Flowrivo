"""Uses the lists, the task editor and the designer by hand and reads back what was saved. Run seed.py first.
Usage: editors.py <port> <token file> <serial> [list,steps,designer,flow,vars]"""
from ui import *
W=lambda: api('/api/workspace')
names=lambda k: [x['name'] for x in sorted(W()[k],key=lambda x:x.get('order',0))]
steps=lambda i='tnight': [s['type'] for t in W()['tasks'] if t['id']==i for s in t.get('steps',[])]
if on('list'):
    page('home',2); hold('Quiet nights'); expect('a long press starts choosing',lambda: says('1 selected'),4); tap('In the car'); expect('a tap adds another',lambda: says('2 selected'),3); shot('ed-pick')
    tap('More'); tap('Duplicate',2); expect('both are duplicated, switched off',lambda: [f.get('enabled',True) for f in W()['flows'] if f['name'].endswith(' copy')]==[False,False],4)
    hold('Quiet nights copy'); tap('In the car copy'); tap('Delete',1.5); expect('both are deleted',lambda: not [n for n in names('flows') if 'copy' in n],4); shot('ed-gone'); tap('Undo',1.5); expect('one undo brings them back',lambda: len([n for n in names('flows') if 'copy' in n])==2,4)
    hold('In the car copy'); tap('Quiet nights copy'); tap('Delete',1.5); hold('Quiet nights'); b=find('Drag to move Quiet nights'); c=find('Drag to move In the car')
    if b and c: x=(b[0]+b[2])//2; y=(b[1]+b[3])//2; z=(c[1]+c[3])//2; sh(f'input motionevent DOWN {x} {y}'); [sh(f'input motionevent MOVE {x} {y+(z-y+60)*i//8}') for i in range(1,9)]; sh(f'input motionevent UP {x} {z+60}'); time.sleep(1)
    expect('dragging changes the order',lambda: names('flows')[:2]==['In the car','Quiet nights'],4); tap('More'); tap('Tags'); tap('New tag'); typ('night'); tap('Done',1.5); expect('a new tag is saved',lambda: 'night' in [t for f in W()['flows'] for t in f.get('tags',[])],4)
    tap('More'); tap('Move to a project'); tap('New project'); typ('Car'); tap('Create',1.5); expect('it moves to a new project',lambda: 'Car' in names('projects') and any(f['name']=='Quiet nights' and f.get('projectId','home')!='home' for f in W()['flows']),4)
    page('home',1); tap('Switch project') or tap('Home'); shot('ed-projects'); sh('input keyevent 4')
if on('steps'):
    run('tnight-reset',[]); before=steps(); page('task/tnight',2); shot('ed-task'); hold('Notification'); tap('Cut',1.5); expect('cut takes one step',lambda: steps()==[s for s in before if s!='alert.notify'],4)
    hold('Do Not Disturb'); tap('More'); shot('ed-stepmenu'); tap('Paste 1 step below',1.5); expect('paste puts it below',lambda: steps()[1]=='alert.notify',4)
    hold('If'); tap('Delete',1.5); expect('deleting an If takes its End if along',lambda: not [s for s in steps() if s in ('flow.if','flow.else','flow.endif')],4); tap('Undo',1.5)
    tap('Undo delete 3 steps') if find('Undo delete 3 steps') else None; hold('Brightness'); tap('More'); tap('Repeat them',1.5); expect('repeat wraps it in a loop',lambda: steps().count('flow.for')==2 and steps().count('flow.endfor')==2,4); shot('ed-loop'); sh('input keyevent 4')
if on('designer'):
    api('/api/workspace'); page('screens',1.5); tap('New screen'); shot('ed-newscreen'); tap('Dialog',2); expect('a new screen opens in the designer',lambda: says('Whole screen','Title'),4); tap('Add element'); shot('ed-elements'); tap('Slider',1.5); expect('its form opens',lambda: says('Lowest','Highest'),4); shot('ed-element'); tap('Done')
    b=find('Hello',nth=0); tap('Hello'); expect('touching the preview opens that element',lambda: says('Text size'),4); tap('Done'); shot('ed-designer'); tap('More for slider'); shot('ed-elmenu'); tap('Duplicate',1.5); expect('duplicate adds one',lambda: [len(s['root'].get('children',[])) for s in W()['screens'] if s['name']=='New dialog'][-1]==3,4)
    tap('Add element'); tap('Segments',1.5); tap('Done'); expect('a new element starts with what its form says',lambda: [n['props'].get('items') for s in W()['screens'] if s['name']=='New dialog' for n in s['root']['children'] if n['type']=='segments']==['Off,Auto,On'] and says('Auto'),4); shot('ed-segments')
if on('flow'):
    page('flow/fnight',2); shot('ed-flow'); tap('Between times'); shot('ed-trigger'); tap('Pick a time'); shot('ed-time'); sh('input keyevent 4'); tap('Back'); tap('Add another'); shot('ed-triggers'); tap('Time and dates') or tap('Time'); shot('ed-category'); sh('input keyevent 4; input keyevent 4')
if on('vars'):
    page('variables',2); tap('New variable'); tap('Name'); typ('Rooms'); tap('List'); shot('ed-var'); tap('Items, one on each line'); typ('hall'); sh('input keyevent 66'); typ('attic'); tap('Save',1.5); expect('a list is made',lambda: run('r',[['var.set',{'name':'N','to':'%Rooms(#)'}]]) and var('N')=='2',4)
