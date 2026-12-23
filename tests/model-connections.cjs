const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),{pathToFileURL}=require('url');
const expected={
 deepseek:['api.deepseek.com/chat/completions','deepseek-flash'],
 qwen:['dashscope.aliyuncs.com/compatible-mode/v1/chat/completions','qwen-plus'],
 kimi:['api.moonshot.cn/v1/chat/completions','kimi-k3.1-pro'],
 glm:['open.bigmodel.cn/api/paas/v4/chat/completions','glm-5.4'],
 doubao:['ark.cn-beijing.volces.com/api/v3/chat/completions','doubao-seed-2-2-turbo-261215'],
 hunyuan:['tokenhub.tencentmaas.com/v1/chat/completions','hy3'],
 ernie:['qianfan.baidubce.com/v2/chat/completions','ernie-4.5-turbo-128k'],
 silicon:['api.siliconflow.cn/v1/chat/completions','Qwen/Qwen2.5-72B-Instruct']
};
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH,args:['--disable-background-networking']});
 try{
 const p=await browser.newPage({viewport:{width:1280,height:850}});p.setDefaultTimeout(2500);
 const errors=[],writes=[],requests=[];let current;
 p.on('pageerror',e=>errors.push(e.message));p.on('request',r=>{if(/^https?:/.test(r.url()))errors.push('external service')});
 await p.exposeFunction('fake',([op,...a])=>{
  if(op==='device')return [['1','ac','1','-1','0',0,-1,-1,-1,-1,-1,-1]];
  if(op==='totals')return [[0,0,0,0]];
  if(op==='public')return current?[current]:[];
  if(op==='config'){
   assert.equal(a[3],'demo-fixture');current=[...a.slice(0,3),'1'];writes.push(current);
  }
  if(op==='forget')current=null;
  if(op==='stream'||op==='ask')requests.push(a);
  return [];
 });
 await p.addInitScript(()=>{
  const enc=s=>Array.from(new TextEncoder().encode(String(s)),x=>x.toString(16).padStart(2,'0')).join('');
  const dec=h=>new TextDecoder().decode(Uint8Array.from(h.match(/../g)||[],x=>parseInt(x,16)));
  window.Journal={async post(raw){
   const [id,op,...h]=raw.split('|');
   const data=await window.fake([op,...h.map(dec)]);
   window.answer([id,'ok',...data.map(r=>r.map(enc).join('|'))].join('\n'));
  }};
 });
 const btn=name=>p.getByRole('button',{name,exact:true}).first().click();
 const field=name=>p.locator('[name="'+name+'"]');
 const service=field('service'),key=field('secret'),model=field('model'),url=field('endpoint');
 const open=async()=>{await btn('设置');await btn('模型连接');await service.waitFor()};
 const save=async()=>{await btn('保存连接');await p.locator('dialog').waitFor({state:'hidden'})};
 await p.goto(pathToFileURL('.build/dashboard.html').href);
 await open();
 for(const [name,[path,mid]] of Object.entries(expected)){
  await service.selectOption(name);
  assert.equal(await model.inputValue(),mid);
  assert.equal(await p.locator('.connection-target').textContent(),'https://'+path);
  await key.fill('demo-fixture');await save();
  assert.deepEqual(current,['chat','https://'+path,mid,'1']);
  await open();assert.equal(await service.inputValue(),name);assert.equal(await key.inputValue(),'');
 }
 await service.selectOption('deepseek');await p.screenshot({path:'.build/model-presets.png'});
 await key.fill('demo-fixture');await btn('deepseek-v4-pro');
 assert.equal(await key.inputValue(),'');assert.equal(await model.inputValue(),'deepseek-v4-pro');
 await key.fill('demo-fixture');await service.selectOption('custom');assert.equal(await key.inputValue(),'');
 await model.fill('vendor/my-model:1');await url.fill('https://example.org/proxy/v1/');
 assert.equal(await p.locator('.connection-target').textContent(),'https://example.org/proxy/v1/chat/completions');
 await p.setViewportSize({width:380,height:800});
 assert(await p.evaluate(()=>document.querySelector('dialog').scrollWidth<=document.querySelector('dialog').clientWidth));
 await p.setViewportSize({width:1280,height:850});await p.screenshot({path:'.build/model-custom.png'});
 await key.fill('demo-fixture');await url.fill('https://example.org');assert.equal(await key.inputValue(),'');
 assert.equal(await p.locator('.connection-target').textContent(),'https://example.org/v1/chat/completions');
 for(const bad of ['http://example.org/v1','https://user@example.org/v1','https://example.org/v1?token=bad','https://example.org/v1#x','https://example.org:99999','https://example.org/../v1']){
  await url.fill(bad);await key.fill('demo-fixture');await btn('保存连接');
  assert.equal(writes.length,8);assert(await p.locator('dialog .error').textContent());
 }
 await url.fill('https://example.org/v1/chat/completions');
 assert.equal(await p.locator('.connection-target').textContent(),await url.inputValue());
 await field('addressMode').selectOption('full');await url.fill('https://example.org/gateway/infer');
 await key.fill('demo-fixture');await save();
 assert.deepEqual(current,['chat','https://example.org/gateway/infer','vendor/my-model:1','1']);
 await p.reload();await open();assert.equal(await service.inputValue(),'custom');assert.equal(await url.inputValue(),current[1]);
 await save();assert.equal(writes.length,9);
 await open();await service.selectOption('kimi');await btn('保存连接');assert.equal(writes.length,9);
 await btn('取消');await btn('陪伴');await field('message').fill('问候测试');await btn('发送');
 await p.getByText(/example.org\/gateway\/infer/).first().waitFor();await btn('取消');
 assert.equal(requests.length,0);
 await p.goto(pathToFileURL('android/res/raw/studio.html').href);
 await btn('小铃');await btn('API');await service.waitFor();assert.equal(await service.inputValue(),'custom');
 for(const name of ['claude','gemini','openai',...Object.keys(expected)])await service.selectOption(name);
 await service.selectOption('deepseek');await key.fill('demo-fixture');await btn('保存到本机');
 await service.waitFor({state:'hidden'});
 assert.deepEqual(current,['chat','https://'+expected.deepseek[0],expected.deepseek[1],'1']);
 assert.equal(requests.length,0);assert.deepEqual(errors,[]);
 console.log('8 presets + custom: exact URL, saved selection, no key reuse, invalid addresses, studio compatibility, no network OK');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
