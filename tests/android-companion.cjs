// Simulate the Android-only bridge. No network or user database.
const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH});
 try{
  const dir=process.env.STUDIO_TEST_DIR||'.build/android-chat-check/';
  fs.mkdirSync(dir,{recursive:true});
  const html=fs.readFileSync(process.env.STUDIO_TEST_DIR?path.resolve(dir,'../../android/res/raw/studio.html'):'android/res/raw/studio.html');
  const p=await browser.newPage({viewport:{width:360,height:760}});
  const errors=[];p.on('pageerror',e=>errors.push(e.message));p.setDefaultTimeout(3000);
  await p.route('**/*',r=>r.request().url()==='https://test.invalid/'?r.fulfill({body:html,contentType:'text/html;charset=utf8'}):r.abort());
  await p.addInitScript(()=>{
    const hex=s=>Array.from(new TextEncoder().encode(s),x=>x.toString(16).padStart(2,'0')).join('');
    const unhex=s=>new TextDecoder().decode(Uint8Array.from(s.match(/../g)||[],c=>parseInt(c,16)));
    window.requests=[];
    window.Journal={
      openChat:()=>true,inShell:()=>true,darkTheme:()=>false,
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
        if(op==='back'){window.backCount=(window.backCount||0)+1;return;}
        let rows=[];
        if(op==='public')rows=[['chat','https://test.invalid/chat','fake','1']];
        else if(op==='memory')rows=[['m1','小铃专属记忆']];
        else if(op==='ask'){
          requests.push(JSON.parse(args[3]).messages[0].content);
          rows=[[JSON.stringify({choices:[{message:{content:'收到第'+requests.length+'轮'}}]})]];
        }else throw Error(op);
        const done=()=>answer([id,'ok',...rows.map(r=>r.map(hex).join('|'))].join('\n'));
        if(op==='ask'&&window.hold)window.later=done;else setTimeout(done,1);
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
  assert.equal(await p.locator('#pages button').count(),0);
  assert.equal(await p.locator('nav').isVisible(),false);
  assert.equal(await p.locator('#up').isVisible(),false);
  await p.evaluate(()=>window.shellTarget('models',''));
  await panel.waitFor();await p.evaluate(()=>window.studioBack());
  assert.equal(await p.evaluate(()=>window.backCount||0),0);
  await send('第一次 +[a]🌱');
  await input.fill('继续说');await click('预览发送');
  assert(!(await panel.innerText()).includes('第一次'));
  await panel.getByRole('checkbox').check();assert((await panel.innerText()).includes('第一次'));
  await click('确认发送');await button('预览发送').waitFor();
  assert.equal(await p.locator('.question').count(),2);
  await input.fill('没有发的草稿');await p.waitForTimeout(620);
  await p.screenshot({path:dir+'conversation.png'});
  await click('聊天工具');await fit();await p.evaluate(()=>window.studioBack());
  assert.equal(await input.inputValue(),'没有发的草稿');
  await p.evaluate(()=>window.shellVisibility(true,true));
  await p.emulateMedia({colorScheme:'dark'});await p.setViewportSize({width:320,height:415});
  await fit();assert(await input.isVisible());
  await p.waitForFunction(()=>{const c=document.querySelector('.conversation');return c.scrollHeight-c.scrollTop-c.clientHeight<3;});
  for(const selector of ['.conversation .question','.composer .send svg']){
    const colors=await p.locator(selector).first().evaluate(node=>{
      const style=getComputedStyle(node);return [style.color,style.backgroundColor];
    });
    const [light,dark]=colors.map(rgb=>rgb.match(/\d+/g).slice(0,3).reduce((sum,x,i)=>{
      const c=Number(x)/255;
      return sum+[.2126,.7152,.0722][i]*(c<=.04045?c/12.92:((c+.055)/1.055)**2.4);
    },0)).sort((a,b)=>b-a);
    assert((light+.05)/(dark+.05)>=4.5,selector+' contrast: '+colors);
  }
  await p.screenshot({path:dir+'chat-keyboard-dark.png'});
  await p.emulateMedia({colorScheme:'light'});await p.setViewportSize({width:360,height:760});
  await p.reload();await input.waitFor();
  assert.equal(await input.inputValue(),'没有发的草稿');assert.equal(await p.locator('.question').count(),2);
  await click('历史');await click('新会话');assert.equal(await input.inputValue(),'');
  await send('另一段聊天');await click('历史');
  await panel.getByRole('searchbox').fill('+[a]');await panel.locator('mark').first().waitFor();
  await panel.locator('.thread-open').first().click();assert.equal(await input.inputValue(),'没有发的草稿');
  await click('历史');
  const activeRow=panel.locator('.memory-item').filter({hasText:'当前'});
  await activeRow.getByText('改名').click();await p.getByLabel('会话标题').fill('春日散步');await click('保存标题');
  await activeRow.getByText('置顶').click();await fit();await p.screenshot({path:dir+'history.png'});
  await click('关闭');await click('角色');await click('新建角色');
  await p.getByLabel('角色名称').fill('小雨');await p.getByLabel('角色设定').fill('喜欢看星星');
  await click('创建并切换');assert.equal(await input.inputValue(),'');assert.equal(await p.locator('.question').count(),0);
  await click('角色');await click('记忆库');assert(!(await panel.innerText()).includes('小铃专属'));
  await panel.locator('textarea').fill('小雨专属');await click('保存记忆');await click('关闭');
  await click('聊天工具');await click('选记忆');await p.getByLabel('小雨专属').check();await click('完成选择');
  await send('晚上好');
  const prompt=await p.evaluate(()=>requests.at(-1));assert(prompt.includes('喜欢看星星')&&prompt.includes('小雨专属')&&!prompt.includes('第一次'));
  await click('历史');assert(!(await panel.innerText()).includes('春日散步'));await click('临时聊天');
  const snapshot=await read();
  assert.equal(await button('选记忆').count(),0);await send('绝不落盘');await input.fill('临时的字');await p.waitForTimeout(600);
  await p.evaluate(()=>{shellVisibility(false,false);shellVisibility(true,false);});
  assert.equal(await input.inputValue(),'临时的字');
  assert.equal(await read(),snapshot);assert(!(await p.evaluate(()=>requests.at(-1))).includes('小雨专属'));
  await click('结束临时');await click('结束并返回');await p.reload();await input.waitFor();
  assert((await p.locator('.conversation').innerText()).includes('晚上好'));assert(!(await read()).includes('绝不落盘'));
  await click('角色');await fit();await p.screenshot({path:dir+'roles.png'});await click('切换');
  assert.equal(await input.inputValue(),'没有发的草稿');
  await click('历史');await activeRow.getByText('删除').click();await click('确认删除');
  assert(!(await read()).includes('第一次'));assert(!(await read()).includes('没有发的草稿'));
  await click('关闭');await p.evaluate(()=>window.failSave=true);
  await input.fill('保留失败时的草稿');await p.waitForTimeout(600);await click('历史');
  assert.equal(await input.inputValue(),'保留失败时的草稿');
  await p.evaluate(()=>window.failSave=false);await input.fill('');await click('历史');await click('关闭');
  await p.evaluate(()=>window.hold=true);await input.fill('过期回复');await click('预览发送');await click('确认发送');
  await p.waitForFunction(()=>window.later!==undefined);await click('停止等待');await p.evaluate(()=>later());
  await p.waitForTimeout(100);assert.equal(await p.locator('.question').count(),1);
  for(const width of [320,390,768]){
    await p.setViewportSize({width,height:740});await fit();await click('历史');await fit();await click('关闭');
    await p.screenshot({path:dir+'chat-'+width+'.png'});
  }
  await p.evaluate(()=>window.hold=false);
  await click('管理消息');await click('收藏消息');
  await click('历史');await p.getByLabel('只看收藏消息').check();assert.equal(await panel.locator('.thread-open').count(),1);
  await click('关闭');await click('管理消息');await click('从这里另开分支');await click('创建分支');
  await input.waitFor();
  assert.equal(await p.locator('.question').count(),1);assert.equal(await input.inputValue(),'过期回复');
  await click('管理消息');await click('删除本轮');await click('确认删除');
  await input.waitFor();
  assert.equal(await p.locator('.question').count(),0);await click('历史');
  await panel.locator('.thread-open').filter({hasNotText:'分支'}).click();
  await input.waitFor();
  assert.equal(await p.locator('.question').count(),1);
  await click('角色');await click('归档');await p.getByLabel('只看已归档').check();await click('恢复');
  await p.getByLabel('只看已归档').uncheck();await click('切换');await click('角色');await click('记忆库');
  assert((await panel.innerText()).includes('小雨专属'));await click('关闭');
  await click('角色');await click('编辑角色');await p.getByLabel('角色名称').fill('小雨和星光');
  await click('保存角色');await p.reload();await input.waitFor();
  assert((await p.locator('h1').innerText()).includes('小雨和星光'));assert.equal(await p.locator('.question').count(),1);
  await p.setViewportSize({width:320,height:720});await fit();
  for(let i=0;i<20;i++)await send('手帐第'+i+'页');
  assert.equal(await p.locator('.question').count(),18);
  // Simulate a hidden native page and an IME resize without navigation or a new document.
  await input.fill('切回时仍在编辑');
  const anchor=await p.evaluate(async()=>{
    const list=document.querySelector('.conversation');
    window.originalList=list;
    list.scrollTop=224;
    const top=list.scrollTop;
    shellVisibility(false,true);
    document.querySelector('#layout').style.display='none';
    return top;
  });
  assert(anchor>100);
  await p.setViewportSize({width:320,height:430});
  await p.evaluate(()=>{
    document.querySelector('#layout').style.display='';
    window.shellVisibility(true,true);
  });
  await p.waitForFunction(top=>document.querySelector('.conversation').scrollTop===top,anchor);
  await p.setViewportSize({width:320,height:720});
  await p.evaluate(()=>new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(()=>requestAnimationFrame(done)))));
  assert.deepEqual(await p.evaluate(()=>[window.originalList===document.querySelector('.conversation'),
    window.originalList.scrollTop,getComputedStyle(document.body).getPropertyValue('--accent').trim()]),[true,anchor,'#72dcd0']);
  assert.equal(await input.inputValue(),'切回时仍在编辑');
  await p.evaluate(()=>window.studioBack());
  assert.equal(await p.evaluate(()=>window.backCount),1);
  await input.fill('');
  await click('更早的消息');await input.waitFor();await p.getByText('晚上好',{exact:true}).waitFor();
  await click('较新的消息');await input.waitFor();
  await click('历史');await panel.getByRole('searchbox').fill('晚上好');await panel.locator('mark').first().waitFor();
  await panel.locator('.thread-open').first().click();
  await p.locator('.located').waitFor();assert.equal(await p.locator('.located').innerText(),'晚上好');
  assert((await p.locator('.question').count())<=18);
  await p.reload();await input.waitFor();await p.getByText('手帐第19页',{exact:true}).waitFor();
  await input.fill('只预览');await click('预览发送');assert(!(await panel.innerText()).includes('手帐第'));
  const includeSummary=panel.getByRole('checkbox',{name:/^附带较早的摘要/});
  assert.equal(await includeSummary.isChecked(),false);
  await panel.getByRole('checkbox',{name:/^附带最近问答/}).check();
  assert.equal(await includeSummary.isChecked(),false);
  assert((await panel.innerText()).includes('手帐第19页'));
  assert(!(await panel.innerText()).includes('手帐第13页'));await click('返回编辑');
  await p.waitForTimeout(500);
  const beforeLock=await read();
  await p.evaluate(()=>window.name='locked');await p.reload();await button('重试').waitFor();
  assert.equal(await input.count(),0);assert.equal(await read(),beforeLock);
  await p.evaluate(()=>window.name='');await click('重试');await input.waitFor();
  assert.equal(await input.inputValue(),'只预览');
  await click('管理消息');await click('编辑后重发');await click('替换');await input.waitFor();
  assert.match(await input.inputValue(),/^手帐第/);assert.equal(await p.locator('.question').count(),18);
  assert.deepEqual(errors,[]);console.log('PASS Android persistence, review consent, drafts, isolation, history, deletion, temporary chat, failed saves, cancellation, branches, stars, archive and rename');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
