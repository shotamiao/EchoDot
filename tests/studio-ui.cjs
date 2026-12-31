const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),path=require('path'),{pathToFileURL}=require('url');
const studioDir='release/v'+require('node:fs').readFileSync(path.resolve(__dirname,'../VERSION'),'utf8').trim()+'/';
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.BROWSER_PATH,headless:true,args:['--disable-background-networking']});
 try{
 for(const w of [1040,390,320]){
 const page=await browser.newPage({viewport:{width:w,height:w===1040?735:844},colorScheme:w===320?'dark':'light'});
 page.setDefaultTimeout(3500);
 const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('request',r=>{if(/^https?:/.test(r.url()))errors.push('network');});
 const folder=process.env.STUDIO_TEST_DIR||studioDir;
 await page.goto(pathToFileURL(path.resolve(folder+'Studio-preview.html')).href);
 const click=t=>page.getByRole('button',{name:t,exact:true}).first().click();
 for(const [label,slug] of [['日历','calendar'],['习惯','habits'],['复盘','review'],['小铃','ai']]){
  await click(label);await page.waitForTimeout(100);
  assert.deepEqual(errors,[]);
  assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),slug+w);
  await page.screenshot({path:folder+slug+'-'+w+'.png',fullPage:false});
  if(label==='习惯'){const dot=page.locator('.dot:enabled').first();const old=await dot.getAttribute('aria-pressed');await dot.click();assert.notEqual(await dot.getAttribute('aria-pressed'),old);}
  if(label==='复盘'){
   assert(await page.evaluate(()=>Array.from(document.querySelectorAll('.chart button')).every((b,i)=>{
     const rect=b.getBoundingClientRect(),axis=document.querySelectorAll('.chart-axis small')[i].getBoundingClientRect();
     return Math.abs((rect.x+rect.width/2)-(axis.x+axis.width/2))<1;
   })));
   await click('按月');assert(await page.locator('.chart button').count()>=28);}
 }
 const composer=page.getByLabel('给小铃的内容');
 await composer.fill('离开页面也保留的草稿');
 await click('日历');await click('小铃');
 assert.equal(await composer.inputValue(),'离开页面也保留的草稿');
 assert.equal(await page.locator('.ai .conversation').count(),1);
 if(w<680)assert(await page.evaluate(()=>Array.from(document.querySelectorAll('#up,#tools button,.ai button')).every(b=>{
   const r=b.getBoundingClientRect();return r.width>=48 && r.height>=48;
 })), 'touch size at '+w);
 await page.setViewportSize({width:w,height:440});
 await composer.focus();
 await page.waitForTimeout(120);
 const send=page.getByRole('button',{name:'预览发送',exact:true});
 await send.scrollIntoViewIfNeeded();
 assert(await send.evaluate(b=>{const r=b.getBoundingClientRect();return b.contains(document.elementFromPoint(r.x+6,r.y+r.height/2));}));
 await page.setViewportSize({width:w,height:w===1040?735:844});
 await click('记忆库');await page.locator('#panel textarea').fill('只在周末阅读');await click('保存记忆');
 await page.getByText('只在周末阅读',{exact:true}).waitFor();
 await page.getByRole('searchbox',{name:'搜索记忆'}).fill('没有匹配');
 await page.getByText('没有匹配的记忆',{exact:true}).waitFor();
 await click('清除搜索');await click('关闭');
 await click('选记忆');await page.getByLabel('只在周末阅读').check();
 await page.getByRole('searchbox',{name:'搜索记忆'}).fill('没有匹配');
 await page.getByText(/已选 1 条/).waitFor();
 await click('清除搜索');assert(await page.getByLabel('只在周末阅读').isChecked());
 await page.screenshot({path:folder+'memories-'+w+'.png'});
 assert(await page.locator('#panel').evaluate(p=>p.scrollWidth<=p.clientWidth));
 await click('完成选择');
 await click('拆分计划');await page.locator('textarea').first().fill('学画画');await click('手动拆分');await page.getByLabel('待办内容').fill('准备铅笔');await click('确认写入计划');
 await click('引用记录');await page.getByText(/准备铅笔/).first().waitFor();await click('关闭');
 await click('预览发送');await page.getByText(/尚未配置模型/).waitFor();
 assert.deepEqual(errors,[]);console.log(w,'layout, habit toggle, month chart, memory, hand-edited plan, note picker, send preview passed');
 await page.close();
 }
 // Mirror the in-process Android bridge without loading a model or a real diary.
 const phone=await browser.newPage({viewport:{width:360,height:740}});
 const dir=process.env.STUDIO_TEST_DIR||studioDir;
 await phone.addInitScript(()=>{
  window.Journal={
   openChat:()=>true,
   resumeChat:()=>JSON.stringify({mode:'talk',draft:'准备散步',answerMode:'talk',answerText:'一起去看看落日吧。',lastPrompt:'今天有点累。'}),
   keepChat:s=>window.savedChat=JSON.parse(s)
  };
 });
 await phone.goto(pathToFileURL(path.resolve(dir+'Studio-preview.html')).href);
 const input=phone.getByLabel('给小铃的内容');
 await input.waitFor();
 assert.equal(await input.inputValue(),'准备散步');
 assert.equal(await phone.locator('nav').isVisible(),false);
 await phone.getByText('一起去看看落日吧。',{exact:true}).waitFor();
 assert(await phone.evaluate(()=>Array.from(document.querySelectorAll('.reply button')).every(b=>b.offsetHeight>=48)));
 await phone.screenshot({path:dir+'android-chat.png'});
 await input.fill('改过的草稿');
 await phone.evaluate(()=>window.studioBack());
 const saved=await phone.evaluate(()=>window.savedChat);
 assert.equal(saved.draft,'改过的草稿');
 assert(!('provider' in saved || 'mem' in saved));
 await phone.getByRole('button',{name:'清空',exact:true}).click();
 assert.equal(await phone.evaluate(()=>window.savedChat.answerText),'');
 await phone.close();
 console.log('Android chat entry, reply, back, draft and clear passed');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
