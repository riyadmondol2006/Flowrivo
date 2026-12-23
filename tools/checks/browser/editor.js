// The browser editor against the app itself, at desktop and phone width: a flow, a task and a variable are made, saved and read back.
// For Playwright: a function that takes a page. Set BASE to http://localhost:<port> and TOKEN to the token first. Needs seed.py.
async (page) => {
  const BASE='http://localhost:18750', TOKEN='%TOKEN%', SHOTS='%SHOTS%', log=[], ok=(n,c)=>log.push((c?'ok   ':'FAIL ')+n);
  page.setDefaultTimeout(8000); page.on('pageerror',e=>log.push('FAIL page error: '+e.message)); page.on('dialog',d=>d.accept());
  const api=p=>page.evaluate(async([p,t])=>(await fetch(p,{headers:{Authorization:'Bearer '+t}})).json(),[p,TOKEN]), say=()=>page.locator('#st').textContent();
  const saved=async()=>{await page.locator('#save').click();await page.waitForFunction(()=>document.getElementById('st').textContent!='Connected'||true);await page.waitForTimeout(1200);return await say()=='Saved'};
  for (const [name,w,h] of [['desktop',1200,800],['phone',360,740]]) {
    await page.setViewportSize({width:w,height:h}); await page.goto(BASE+'/?'+name+'#'+TOKEN); await page.waitForTimeout(1500); ok(name+' connects',await say()=='Connected');
    await page.getByRole('button',{name:'New task'}).click(); await page.locator('.t').fill('From the '+name); await page.getByRole('button',{name:'Add step'}).click(); await page.locator('dialog input').fill('set variable'); await page.locator('dialog .i',{hasText:'Set variable'}).first().click();
    const g=page.locator('.g'); const box=l=>g.locator('label.f',{hasText:new RegExp('^'+l)}).locator('input,textarea').first(); await box('Variable').fill('Web'+w); await box('Value').fill('hello '+name); ok(name+' saves a task',await saved()); await page.screenshot({path:SHOTS+'/we-'+name+'-task.png'});
    await page.getByRole('button',{name:'Run',exact:true}).click(); await page.waitForTimeout(1500); let v=await api('/api/variables'); ok(name+' runs it',v['Web'+w]=='hello '+name);
    if (name=='phone') await page.locator('#back').click();
    await page.getByRole('button',{name:'New flow'}).click(); await page.locator('.t').fill('Flow from the '+name); await page.getByRole('button',{name:'Add a trigger'}).click(); await page.locator('dialog input').fill('time'); await page.locator('dialog .i').first().click(); await page.getByLabel('Choose a task').selectOption({label:'From the '+name}); ok(name+' saves a flow',await saved()); await page.screenshot({path:SHOTS+'/we-'+name+'-flow.png'});
    const W=await api('/api/workspace'), f=W.flows.find(x=>x.name=='Flow from the '+name), t=W.tasks.find(x=>x.name=='From the '+name); ok(name+' flow is as made: off, with its trigger and task',f&&f.enabled===false&&f.trigger.children.length==1&&f.enterTaskId==t.id);
    if (name=='phone') await page.locator('#back').click();
    await page.locator('nav .i',{hasText:'Variables'}).click(); await page.waitForTimeout(800); await page.getByLabel('Name',{exact:true}).fill('Made'+w); await page.getByLabel('Value',{exact:true}).fill('yes'); await page.getByRole('button',{name:'Add',exact:true}).click(); await page.waitForTimeout(1000); v=await api('/api/variables'); ok(name+' adds a variable',v['Made'+w]=='yes'); await page.screenshot({path:SHOTS+'/we-'+name+'-vars.png'});
    if (name=='phone') await page.locator('#back').click();
    await page.locator('nav .i',{hasText:'Action reference'}).click(); const [file]=await Promise.all([page.waitForEvent('download'),page.getByRole('button',{name:'Download flowrivo.d.ts'}).click()]); ok(name+' downloads the file for a script editor',file.suggestedFilename()=='flowrivo.d.ts'); await file.saveAs(SHOTS+'/flowrivo.d.ts');
    if (name=='phone') await page.locator('#back').click();
    ok(name+' fits its width',await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    const small=await page.evaluate(()=>[...document.querySelectorAll('button,input,select')].filter(e=>{const r=e.getBoundingClientRect();return r.width&&r.height&&r.height<40&&e.type!='checkbox'}).length); ok(name+' has no small buttons',small==0);
  }
  return log;
}
