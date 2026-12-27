// Simulate the Android-only bridge. No network or user database.
const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH});
 try{
  const dir=process.env.STUDIO_TEST_DIR||'.build/android-chat-check/';
  fs.mkdirSync(dir,{recursive:true});
  const html=fs.readFileSync(process.env.STUDIO_TEST_DIR?path.resolve(dir,'../../android/res/raw/studio.html'):'android/res/raw/studio.html');
  const p=await browser.newPage({viewport:{width:320,height:760}});
  const errors=[];p.on('pageerror',e=>errors.push(e.message));p.setDefaultTimeout(3000);
  await p.route('**/*',r=>r.request().url()==='https://test.invalid/'?r.fulfill({body:html,contentType:'text/html;charset=utf8'}):r.abort());
  await p.addInitScript(()=>{
    const hex=s=>Array.from(new TextEncoder().encode(s),x=>x.toString(16).padStart(2,'0')).join('');
    const unhex=s=>new TextDecoder().decode(Uint8Array.from(s.match(/../g)||[],c=>parseInt(c,16)));
    window.requests=[];
    window.Journal={
      supportsProfiles:()=>true,openChat:()=>true,
      chatRead:k=>window.name==='locked'&&k==='root'?null:sessionStorage.getItem(k)||'',
      chatWrite:(revision,data)=>{
        if(window.failSave||Number(revision)!==Number(sessionStorage.getItem('rev')))return false;
        for(const [k,v] of Object.entries(JSON.parse(data))){
          if(v===null)sessionStorage.removeItem(k);else sessionStorage.setItem(k,JSON.stringify(v));
        }
        sessionStorage.setItem('rev',String(Number(revision)+1));return true;
      },
      post(raw){
        const [id,op,...rest]=raw.split('|'),args=rest.map(unhex);
        const list=JSON.parse(sessionStorage.profiles||'[["a","日常","chat","https://a.invalid/v1/chat/completions","same","","1","v1"]]');
        const [key,title,kind,url,model,secret,,use]=args;
        let rows=[],status='ok';
        if(op==='profiles')rows=list;
        else if(op==='probe')rows=[['{"choices":[{"message":{"content":"OK"}}]}']];
        else if(op==='discover'&&window.failList)status='http403';
        else if(op==='discover')rows=[[JSON.stringify({models:[{name:'publishers/google/models/same'},{name:'models/same'},
          {name:'models/embed',supportedGenerationMethods:['embedContent']},{name:'models/other'}]})]];
        else if(op==='profileSave'){
          if(use==='1')list.forEach(r=>r[6]='0');
          const id=key||'b';
          sessionStorage.profiles=JSON.stringify([...list.filter(r=>r[0]!==id),[id,title,kind,url,model,'',use,'v2']]);
        }else if(op==='profileDelete')sessionStorage.profiles=JSON.stringify(list.filter(r=>r[0]!==key));
        else if(op==='profileUse'){
          list.forEach(r=>r[6]=r[0]===key?'1':'0');sessionStorage.profiles=JSON.stringify(list);
        }else if(op==='askProfile'){
          const found=list.find(r=>r[0]===key);
          if(!found||found[7]!==title||kind==='0'&&found[6]!=='1')status='stale';
          else rows=[['{"choices":[{"message":{"content":"收到"}}]}']];
        }else if(op!=='memory')throw Error(op);
        requests.push([op,...args]);
        setTimeout(()=>answer([id,status,...rows.map(r=>r.map(hex).join('|'))].join('\n')),1);
      }
    };
  });
  const button=name=>p.getByRole('button',{name,exact:true}),click=name=>button(name).first().click();
  const input=p.locator('.composer textarea'),panel=p.locator('#panel');
  const send=async(text)=>{await input.fill(text);await click('预览发送');await click('确认发送');await button('预览发送').waitFor();};
  const read=()=>p.evaluate(()=>JSON.stringify(sessionStorage));
  const fit=async()=>assert(await p.evaluate(()=>[document.documentElement,document.querySelector('#panel'),document.querySelector('header')].every(e=>e.scrollWidth<=e.clientWidth+1)));
  await p.goto('https://test.invalid/');
  await button('历史').waitFor();
  const field=name=>p.locator('[name="'+name+'"]'),model=p.getByLabel('角色模型连接');
  const status=p.locator('.status-line');
  await input.fill('私密草稿');await click('API');await field('profile').waitFor();await click('新建');
  await field('profileName').fill('夜聊');await field('service').selectOption('custom');
  await field('endpoint').fill('https://b.invalid/v1');
  await field('model').fill('same');await field('secret').fill('test-secret');
  await click('测试连接');await field('available').waitFor();await fit();
  assert.equal(await field('available').locator('option').count(),3);
  await field('modelSearch').fill('OTHE');assert.equal(await field('available').locator('option').count(),2);
  await field('available').selectOption('other');assert.equal(await field('model').inputValue(),'other');
  await field('modelSearch').fill('');await field('available').selectOption('same');
  await panel.evaluate(e=>e.scrollTop=e.scrollHeight);
  await p.screenshot({path:dir+'profiles.png'});
  await p.evaluate(()=>window.failList=true);
  await click('获取模型');await p.locator('.profile-status').filter({hasText:'HTTP 403'}).waitFor();
  assert.equal(await field('model').inputValue(),'same');
  assert(!(await p.evaluate(()=>JSON.stringify(requests))).includes('私密草稿'));
  await click('仅保存');await input.waitFor();assert.equal(await input.inputValue(),'私密草稿');
  assert.match(await status.innerText(),/全局.*日常/);
  assert(!(await read()).includes('test-secret'));
  await click('角色');await click('新建角色');await p.getByLabel('角色名称').fill('小雨');
  await model.selectOption('b');await fit();await p.screenshot({path:dir+'role-model.png'});
  await click('创建并切换');await input.waitFor();await p.reload();await input.waitFor();
  assert.match(await status.innerText(),/角色.*夜聊/);
  await input.fill('晚安');await click('预览发送');assert.match(await panel.innerText(),/b.invalid/);
  assert(!(await panel.innerText()).includes('私密草稿'));await click('确认发送');await button('预览发送').waitFor();
  const ask=()=>p.evaluate(()=>requests.filter(r=>r[0]==='askProfile'));
  assert.deepEqual((await ask())[0].slice(1,7),['b','v2','1','chat','https://b.invalid/v1/chat/completions','same']);
  await click('角色');await click('切换');await input.waitFor();assert.equal(await input.inputValue(),'私密草稿');
  await send('早上好');assert.deepEqual((await ask())[1].slice(1,4),['a','v1','0']);
  await click('API');await field('profile').selectOption('b');
  await field('endpoint').fill('https://other.invalid/v1/chat/completions');await click('测试连接');
  assert.match(await panel.innerText(),/输入 API 密钥/);
  await click('取消');await click('API');await field('profile').selectOption('b');await click('切换使用');
  await status.filter({hasText:'全局 · 夜聊'}).waitFor();
  await click('API');await field('profile').selectOption('a');await click('切换使用');await input.waitFor();
  await click('角色');await click('切换');await input.waitFor();
  await input.fill('请留在草稿');await click('预览发送');
  await p.evaluate(()=>{const rows=JSON.parse(sessionStorage.profiles);rows[1][7]='changed';sessionStorage.profiles=JSON.stringify(rows)});
  await click('确认发送');await button('预览发送').waitFor();assert.equal(await input.inputValue(),'请留在草稿');
  assert.match(await p.locator('#toast').innerText(),/重新预览/);
  await click('API');await field('profile').selectOption('b');await click('删除');await click('确认删除');
  await status.filter({hasText:'失效'}).waitFor();await p.reload();await input.waitFor();assert.match(await status.innerText(),/失效/);
  await click('预览发送');assert.equal(await button('确认发送').count(),0);assert.equal((await ask()).length,0);
  await click('编辑角色');assert.equal(await model.inputValue(),'b');await model.selectOption('');await click('保存角色');
  await input.waitFor();assert.match(await status.innerText(),/全局.*日常/);
  await click('API');await field('profileName').fill('早晨');await field('model').fill('new-model');
  await click('保存为全局');await status.filter({hasText:'全局 · 早晨'}).waitFor();
  await click('API');await click('删除');await click('确认删除');
  await status.filter({hasText:'尚未连接模型'}).waitFor();assert.equal(await input.inputValue(),'请留在草稿');
  await click('API');await field('profileName').fill('新连接');await field('secret').fill('test-secret');
  await click('保存为全局');await status.filter({hasText:'全局 · 新连接'}).waitFor();
  assert.deepEqual(errors,[]);console.log('Android profiles, model selection, restart, stale preview and no fallback OK');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
