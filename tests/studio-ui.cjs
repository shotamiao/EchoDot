const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),path=require('path'),{pathToFileURL}=require('url');
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.BROWSER_PATH,headless:true,args:['--disable-background-networking']});
 try{
 for(const w of [1040,390,320]){
 const page=await browser.newPage({viewport:{width:w,height:w===1040?735:844},colorScheme:w===320?'dark':'light'});
 page.setDefaultTimeout(3500);
 const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('request',r=>{if(/^https?:/.test(r.url()))errors.push('network');});
 const folder='release/v0.10/';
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
 await click('记忆库');await page.locator('#panel textarea').fill('只在周末阅读');await click('保存记忆');
 await page.getByText('只在周末阅读',{exact:true}).waitFor();await click('关闭');
 await click('拆分计划');await page.locator('textarea').first().fill('学画画');await click('手动拆分');await page.getByLabel('待办内容').fill('准备铅笔');await click('确认写入计划');
 await click('引用记录');await page.getByText(/准备铅笔/).first().waitFor();await click('关闭');
 await click('预览发送');await page.getByText(/尚未配置模型/).waitFor();
 assert.deepEqual(errors,[]);console.log(w,'layout, habit toggle, month chart, memory, hand-edited plan, note picker, send preview passed');
 await page.close();
 }
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
