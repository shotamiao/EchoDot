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
      supportsLife:()=>true,supportsProfiles:()=>true,openChat:()=>true,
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
        let rows=[],status='ok';
        const batches=JSON.parse(sessionStorage.batches||'{}');
        if(op==='profiles')rows=[['a','默认','chat','https://a.invalid/v1/chat/completions','example','','1','v1']];
        else if(op==='askProfile'){
          const reply=window.reply||'普通聊天';
          rows=[[JSON.stringify({choices:[{message:{content:reply}}]})]];
        }else if(op==='lifeStates'){
          rows=args.filter(k=>batches[k]).map(k=>[k,batches[k].state]);
        }else if(op==='lifeAdd'||op==='lifeUndo'){
          const [role,thread,ticket]=args;
          const item=JSON.parse(sessionStorage.getItem('t:'+role+':'+thread+':'+ticket));
          if(op==='lifeAdd'){
            if(batches[ticket])status='changed';
            else batches[ticket]={state:'saved',rows:item.lifeRows};
          }else if(window.changed)status='changed';
          else batches[ticket].state='undone';
          sessionStorage.batches=JSON.stringify(batches);
        }else throw Error(op);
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
  const response=data=>p.evaluate(raw=>window.reply=JSON.stringify(raw),data);
  const batches=()=>p.evaluate(()=>Object.values(JSON.parse(sessionStorage.batches||'{}')));
  await click('聊天工具');await button('生活助手').waitFor();await fit();
  await p.screenshot({path:dir+'mobile-tools.png'});await click('关闭');
  await send('不用帮我记下，我想聊聊心事');
  assert.equal(await button('核对并添加').count(),0);
  await response({items:[
    {kind:'task',title:'买牛奶'},
    {kind:'note',title:'今天跑步',body:'慢跑 30 分钟'},
    {kind:'event',title:'组会',day:'2027-04-25',start:'09:00',end:'10:00'},
    {kind:'task',title:'不用保存这条'}
  ]});
  await input.fill('帮我记下今天跑了半小时，添加买牛奶的待办，并安排组会');
  await click('预览发送');assert.match(await panel.innerText(),/生活助手/);
  assert(!(await panel.innerText()).includes('心事'));
  assert.equal(await panel.getByRole('checkbox').count(),0);
  await click('确认发送');await button('核对并添加').waitFor();
  await fit();assert.deepEqual(await batches(),[]);
  assert(!(await p.locator('.conversation').innerText()).includes('"items"'));
  await click('核对并添加');await fit();await click('关闭');assert.deepEqual(await batches(),[]);
  await click('核对并添加');
  await panel.getByRole('checkbox').last().uncheck();
  await panel.getByLabel('标题',{exact:true}).first().fill('买两盒牛奶');
  await panel.getByLabel('结束时间').fill('08:00');await click('确认添加');
  assert.deepEqual(await batches(),[]);assert.match(await p.locator('#toast').innerText(),/结束/);
  await panel.getByLabel('结束时间').fill('10:30');
  assert(await p.locator('#toast').isHidden());
  await p.screenshot({path:dir+'life-review.png'});
  await click('确认添加');await button('撤销本次添加').waitFor();
  const [{rows}]=await batches();assert.deepEqual(rows.map(r=>r[1]),['3','0','6']);
  assert.equal(rows[0][2],'买两盒牛奶');assert.equal(rows[2][6],'10:30');assert(rows[1][4]);
  await p.reload();await button('撤销本次添加').waitFor();
  assert.equal(await button('核对并添加').count(),0);await fit();
  await p.screenshot({path:dir+'life-saved.png'});
  await p.evaluate(()=>window.changed=true);await click('撤销本次添加');await click('确认撤销');
  await p.locator('#toast').filter({hasText:'变化'}).waitFor();
  assert.equal((await batches())[0].state,'saved');await click('关闭');
  await p.evaluate(()=>window.changed=false);await click('撤销本次添加');await click('确认撤销');
  await p.locator('.conversation').getByText('已撤销 3 项',{exact:true}).waitFor();assert.equal((await batches())[0].state,'undone');
  await click('聊天工具');await click('生活助手');await response({items:[{kind:'task',title:'异常',id:'bad'}]});await send('测试错误');
  assert.equal(await button('核对并添加').count(),0);assert.equal((await batches()).length,1);
  await click('角色');await click('新建角色');await p.getByLabel('角色名称').fill('仅聊天');await click('创建并切换');
  await input.waitFor();await click('聊天工具');assert.equal(await button('生活助手').count(),0);await click('关闭');
  await response({items:[{kind:'task',title:'不应生效'}]});await send('帮我记下这件事');
  assert.equal(await button('核对并添加').count(),0);
  assert.deepEqual(errors,[]);console.log('Android assistant: opt-in, preview, editable batch, reload, undo conflicts and role isolation OK');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
