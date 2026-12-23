const {chromium}=require('playwright-core'), assert=require('node:assert/strict');
const {pathToFileURL}=require('url');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH,args:['--disable-background-networking']});
 try{
 const p=await browser.newPage({viewport:{width:1360,height:920}});p.setDefaultTimeout(3500);
 const errors=[];p.on('pageerror',e=>errors.push(e.message));p.on('request',r=>{if(/^http/.test(r.url()))errors.push('network')});
 await p.addInitScript(()=>{
  const rows=[],decode=h=>new TextDecoder().decode(Uint8Array.from(h.match(/../g)||[],x=>parseInt(x,16)));
  const encode=s=>Array.from(new TextEncoder().encode(String(s)),x=>x.toString(16).padStart(2,'0')).join('');
  window.calls=[];
  window.Journal={post(raw){
   const [id,op,...h]=raw.split('|'),a=h.map(decode);calls.push(op);
   const list=k=>rows.filter(r=>r[1]===k&&r[4]===a[0]);
   let data=[];
   if(op==='device')data=[['1','67;charging','1','-1','0',4200,0,-1,12300,7200,300,-1]];
   else if(op==='totals')data=[[list('3').length,list('3').filter(r=>r[8]==='1').length,0,0]];
   else if(op==='newItem')rows.push(a);
   else if(op==='editItem')rows.splice(rows.findIndex(r=>r[0]===a[0]),1,a.slice(10));
   else if(op==='removeItem')rows.splice(rows.findIndex(r=>r[0]===a[0]),1);
   else if(op==='getItem')data=rows.filter(r=>r[0]===a[0]);
   else if(op==='tasks')data=list('3').map(r=>[r[0],r[2],r[5],r[8],r[4]]);
   else if(op==='agenda')data=list('6').map(r=>[r[0],r[2],r[5],r[6]]);
   else if(op==='notesToday')data=list('0').map(r=>[r[0],r[2],r[1]]);
   else if(op==='upcoming')data=list('6').filter(r=>r[6]>a[1]).map(r=>[r[2],r[5],r[6]]);
   else if(op!=='route')throw Error(op);
   queueMicrotask(()=>answer([id,'ok',...data.map(r=>r.map(encode).join('|'))].join('\n')));
  }};
 });
 await p.goto(pathToFileURL('.build/dashboard.html').href);
 const click=name=>p.getByRole('button',{name,exact:true}).first().click();
 await p.getByText('67%',{exact:true}).waitFor();
 await click('新建待办');await p.locator('[name=title]').fill('读取 <标签>');await click('保存');
 await p.getByText('0 / 1',{exact:true}).waitFor();await p.getByRole('checkbox').first().click();
 await p.getByText('1 / 1',{exact:true}).waitFor();await click('撤销');
 await p.getByText('0 / 1',{exact:true}).waitFor();
 await click('读取 <标签>');await p.locator('[name=title]').fill('复习矩阵');await click('保存');
 await click('复习矩阵');await click('删除');await click('确认删除');await p.getByText('0 / 0',{exact:true}).waitFor();
 await click('撤销');await p.getByRole('button',{name:'复习矩阵',exact:true}).waitFor();
 await click('快速记录');await p.locator('[name=kind]').selectOption('6');
 await p.locator('[name=title]').fill('晚课');await p.locator('[name=start]').fill('18:00');await p.locator('[name=end]').fill('19:00');await click('保存');
 await p.getByText('晚课',{exact:true}).first().waitFor();
 await click('快速记录');await p.locator('[name=title]').fill('练习笔记');await click('保存');
 await p.getByText('练习笔记',{exact:true}).waitFor();
 assert(!(await p.evaluate(()=>calls.includes('ask'))));
 await p.evaluate(async()=>{
  const date=dayKey(new Date());
  for(const [title,time,done] of [['整理本周的项目笔记','10:30','1'],['去花店取花','18:30','0'],['给薄荷浇水','','1']]){
   await rpc('newItem',uid(),'3',title,'',date,time,'','',done,'');
  }
  await rpc('newItem',uid(),'6','和阿禾去散步','',date,'21:00','21:40','','0','');
  await refreshHome();
 });
 await p.getByText('2 / 4',{exact:true}).waitFor();
 await p.locator('#notice').waitFor({state:'hidden',timeout:14000});
 await p.screenshot({path:'.build/today.png'});
 for(const width of [360,610,930,990,1360]){
  await p.setViewportSize({width,height:830});
  assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),String(width));
 }
 assert.deepEqual(errors,[]);console.log('Dashboard UI OK: manual CRUD, checkbox and undo, schedule, quick note, offline, widths');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
