const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),{pathToFileURL}=require('node:url');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH,args:['--disable-background-networking']});
 try{
 const p=await browser.newPage({viewport:{width:1280,height:880}});p.setDefaultTimeout(3000);
 const errors=[],calls=[],db=[],vault=[];let seq=0,response,conflict=false;
 p.on('pageerror',e=>errors.push(e.message));p.on('request',r=>{if(/^https?:/.test(r.url()))errors.push(r.url())});
 await p.exposeFunction('fixture',([op,...a])=>{
  if(op==='device')return [['1','ac','1','-1','0',0,-1,-1,-1,-1,-1,-1]];
  if(op==='totals')return [[db.filter(r=>r[1]==='3').length,0,0,0]];
  if(op==='profiles')return [['1','日常','chat','https://example.org/v1/chat/completions','mock','1','1']];
  if(op==='vaultList')return vault.filter(r=>a[0]==='history'||r[1]===a[0]).slice(0,8);
  if(op==='vaultSave'){
   const idx=vault.findIndex(r=>r[2]===a[1]);if(idx!==-1)vault.splice(idx,1);
   vault.unshift([++seq,...a]);return [];
  }
  const k={tasks:'3',agenda:'6',notesToday:'0'}[op];
  if(k)return db.filter(r=>r[1]===k&&r[4]===a[0]).map(r=>[r[0],r[2],k==='0'?k:r[5],r[6]]);
  if(op==='ask'){calls.push(JSON.parse(a[3]));return [[JSON.stringify({choices:[{message:{content:JSON.stringify(response)}}]})]]}
  if(['createBatch','undoBatch'].includes(op)){
   if(conflict)return 'error';
   if(op==='createBatch')for(let i=3;i<a.length;i+=10)db.push(a.slice(i,i+10));
   else db.length=0;
   if(a[0])vault.find(r=>r[2]===a[1])[3]=a[2];
   return [];
  }
  return [];
 });
 await p.addInitScript(()=>{
  const enc=s=>Array.from(new TextEncoder().encode(String(s)),x=>x.toString(16).padStart(2,'0')).join('');
  const dec=h=>new TextDecoder().decode(Uint8Array.from(h.match(/../g)||[],x=>parseInt(x,16)));
  let post;
  window.chrome.webview={addEventListener(_,f){post=f},async postMessage(raw){
   const [id,op,...h]=raw.split('|'),result=await window.fixture([op,...h.map(dec)]);
   post({data:result==='error'?id+'\nerror':[id,'ok',...result.map(r=>r.map(enc).join('|'))].join('\n')});
  }};
 });
 const click=name=>p.getByRole('button',{name,exact:true}).last().click();
 const type=msg=>p.locator('[name=message]').fill(msg);
 const ready=async msg=>{await type(msg);await click('发送');await click('确认发送')};
 await p.goto(pathToFileURL('.build/dashboard.html').href);
 const day=await p.evaluate(()=>dayKey(new Date()));
 response={items:[{kind:'note',title:'学习线代',body:'复习矩阵 40 分钟',day},
  {kind:'task',title:'整理课堂笔记',day,start:'20:00'},
  {kind:'event',title:'小组讨论',day,start:'15:00',end:'16:00'}]};
 await click('陪伴');await type('今天好累，明天还有好多任务');await click('发送');
 assert.equal(await p.locator('[name=planMode]').isChecked(),false);await click('取消');
 await ready('帮我记下今天复习矩阵 40 分钟，今天 20 点整理课堂笔记，再安排今天 15 点到 16 点的小组讨论。');
 await click('核对并添加');assert.equal(db.length,0);assert.equal(calls.length,1);
 assert.equal(calls[0].stream,false);assert.equal(calls[0].messages.length,2);assert(calls[0].messages[0].content.includes(day));
 await click('取消');assert.equal(db.length,0);
 await p.screenshot({path:'.build/life-assistant.png'});
 await click('核对并添加');await p.locator('dialog [name=end]').last().fill('14:00');await click('确认添加 3 项');
 assert.equal(db.length,0);assert(await p.locator('dialog .error').textContent());
 await p.locator('dialog [name=end]').last().fill('16:00');
 await p.locator('dialog [name=title]').first().fill('线代学习记录');
 await p.locator('.plan-list').evaluate(n=>{n.scrollTop=0;document.activeElement.blur()});
 await p.screenshot({path:'.build/life-review.png'});
 await p.setViewportSize({width:380,height:740});
 assert(await p.evaluate(()=>dlg.scrollWidth<=dlg.clientWidth));await p.setViewportSize({width:1280,height:880});
 await click('确认添加 3 项');await p.locator('dialog').waitFor({state:'hidden'});
 await p.waitForFunction(()=>document.querySelector('#notesToday').textContent.includes('线代学习记录'));
 assert.equal(db.length,3);await click('今天');await p.getByText('小组讨论',{exact:true}).first().waitFor();
 await p.reload();await click('陪伴');conflict=true;
 await click('撤销本次添加');await p.locator('#notice').getByText(/无法撤销/).waitFor();assert.equal(db.length,3);
 conflict=false;await click('撤销本次添加');await p.getByText(/已撤销 3 项/).first().waitFor();assert.equal(db.length,0);
 response={items:[{kind:'delete',title:'非法操作',day}]};
 await ready('帮我创建一个待办');await p.getByText(/未能整理/).first().waitFor();
 assert.equal(await p.getByText('核对并添加').count(),0);assert.equal(db.length,0);
 response={items:[],question:'希望几点提醒？'};
 await ready('提醒我去取快递');await click('补充原请求');
 assert.equal((await p.locator('[name=message]').inputValue()).trim(),'提醒我去取快递');
 await type('');await click('临时会话');const size=vault.length;
 response={items:[{kind:'task',title:'取快递',day},{kind:'event',title:'会议',day,start:'08:00',end:''}]};
 await click('生活助手');await ready('取快递，早上八点开会');await click('核对并添加');
 await p.locator('dialog [name=include]').last().uncheck();await click('确认添加 1 项');
 await p.getByText('撤销本次添加').waitFor();assert.equal(vault.length,size);assert.equal(db.length,1);
 await click('撤销本次添加');await p.waitForFunction(()=>!document.querySelector('.plan-undo'));
 assert.equal(db.length,0);assert.deepEqual(errors,[]);
 console.log('Life assistant: intent, consent, validation, mixed commit, refresh, reload, stale undo, unsupported output, temporary + partial selection OK');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
