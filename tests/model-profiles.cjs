const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),{pathToFileURL}=require('url');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH,args:['--disable-background-networking']});
 try{
 const p=await browser.newPage({viewport:{width:1280,height:860}});p.setDefaultTimeout(3000);
 const errors=[],calls=[],rows=[];let fail='',count=0;
 p.on('pageerror',e=>errors.push(e.message));p.on('request',r=>{if(/^https?:/.test(r.url()))errors.push('external service')});
 await p.exposeFunction('bridge',([op,...a])=>{
  const current=rows.find(r=>r[6]==='1');
  if(op==='device')return [['1','ac','1','-1','0',0,-1,-1,-1,-1,-1,-1]];
  if(op==='totals')return [[0,0,0,0]];
  if(op==='public')return current?[[...current.slice(2,5),'1']]:[];
  if(op==='profiles')return rows;
  if(['probe','discover','stream','ask'].includes(op))calls.push([op,...a]);
  if(op==='probe')return fail==='auth'?'http401':[[JSON.stringify({choices:[{message:{content:'OK'}}]})]];
  if(op==='discover')return fail==='list'?'http404':[[JSON.stringify({data:[{id:'beta'},{id:'alpha'},{id:'beta'},{id:'<script>'}]})]];
  if(op==='profileSave'){
   rows.forEach(r=>r[6]='0');
   const [id,name,protocol,url,model,key,stream]=a;
   assert.equal(key,id?'':'fixture');
   const row=[id||String(++count),name,protocol,url,model,stream,'1'];
   if(id)rows[rows.findIndex(r=>r[0]===id)]=row;else rows.push(row);
  }
  if(op==='profileUse')rows.forEach(r=>r[6]=r[0]===a[0]?'1':'0');
  if(op==='profileDelete')rows.splice(rows.findIndex(r=>r[0]===a[0]),1);
  return [];
 });
 await p.addInitScript(()=>{
  const enc=s=>Array.from(new TextEncoder().encode(String(s)),x=>x.toString(16).padStart(2,'0')).join('');
  const dec=h=>new TextDecoder().decode(Uint8Array.from(h.match(/../g)||[],x=>parseInt(x,16)));
  let callback;
  window.chrome.webview={addEventListener(_,f){callback=f},async postMessage(raw){
   const [id,op,...h]=raw.split('|'),data=await window.bridge([op,...h.map(dec)]);
   callback({data:typeof data==='string'?id+'\n'+data:[id,'ok',...data.map(r=>r.map(enc).join('|'))].join('\n')});
  }};
 });
 const btn=name=>p.getByRole('button',{name,exact:true}).first().click();
 const field=name=>p.locator('[name="'+name+'"]');
 const open=async()=>{await btn('设置');await p.locator('dialog').getByText('模型连接').click();await field('profileName').waitFor()};
 const save=async()=>{await btn('保存并使用');await p.locator('dialog').waitFor({state:'hidden'})};
 await p.goto(pathToFileURL('.build/dashboard.html').href);
 await open();await field('profileName').fill('日常');await field('secret').fill('fixture');
 await btn('测试连接');await field('available').waitFor();
 assert.deepEqual(calls.map(a=>a[0]),['probe','discover']);assert.equal(rows.length,0);
 assert.equal(await field('available').locator('option').count(),3);
 await p.getByText(/连接成功/).waitFor();
 await p.screenshot({path:'.build/model-profiles.png'});
 await field('available').selectOption('beta');assert.equal(await field('model').inputValue(),'beta');
 assert.equal(await field('secret').inputValue(),'fixture');
 await p.setViewportSize({width:380,height:730});
 assert(await p.evaluate(()=>document.querySelector('dialog').scrollWidth<=document.querySelector('dialog').clientWidth));
 await p.setViewportSize({width:1280,height:860});await save();
 await open();assert.equal(await field('secret').inputValue(),'');
 fail='auth';await btn('测试连接');await p.getByText(/401/).waitFor();assert.equal(calls.length,3);
 assert.equal(calls.at(-1).at(-1),'');
 await btn('新建');await field('profileName').fill('备用');await field('service').selectOption('custom');
 await field('endpoint').fill('https://example.org/v1');await field('secret').fill('fixture');
 fail='list';await btn('获取模型');await p.getByText(/404/).waitFor();
 await field('model').fill('other');await save();assert.equal(rows.length,2);
 await btn('陪伴');await field('message').fill('本地草稿');await field('quickProfile').selectOption('1');
 await p.waitForFunction(()=>document.querySelector('[name=quickProfile]').value==='1');
 await p.screenshot({path:'.build/profile-switch.png'});
 assert.equal(await field('message').inputValue(),'本地草稿');await btn('发送');
 await p.getByText(/api.deepseek.com/).first().waitFor();await btn('取消');assert.equal(calls.length,4);
 await open();await field('profileName').fill('主力');await save();assert.equal(rows[0][1],'主力');
 await open();await btn('删除');await btn('确认删除');await p.locator('dialog').waitFor({state:'hidden'});
 assert.equal(rows.length,1);assert.equal(rows[0][6],'0');
 await p.goto(pathToFileURL('android/res/raw/studio.html').href);
 await btn('小铃');await btn('API');await field('profile').selectOption('2');await btn('切换使用');
 await field('profile').waitFor({state:'hidden'});assert.equal(rows[0][6],'1');
 assert.equal(calls.length,4);assert.deepEqual(errors,[]);
 console.log('Windows profiles: probe, discovery, auth, fallback, no silent calls, draft, switching, deletion, journal OK');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
