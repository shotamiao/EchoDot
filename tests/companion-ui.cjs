const {chromium}=require('playwright-core'), assert=require('node:assert/strict');
const {pathToFileURL}=require('url');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH,args:['--disable-background-networking']});
 try{
 const p=await browser.newPage({viewport:{width:1280,height:820}});p.setDefaultTimeout(2800);
 const errors=[],store=[],sent=[];let seq=0;
 p.on('pageerror',e=>errors.push(e.message));p.on('request',r=>{if(/^http/.test(r.url()))errors.push('network')});
 await p.exposeFunction('fake',([op,...a])=>{
  const [bucket,k,json]=a;
  if(op==='device')return [['1','ac','1','-1','0',0,-1,-1,-1,-1,-1,-1]];
  if(op==='totals')return [[0,0,0,0]];
  if(['upcoming','notesToday','tasks','agenda'].includes(op))return [];
  if(op==='vaultList'){
   const unique=new Set();
   return store.filter(([s,b])=>{
    if(bucket==='history'){
     if(b.length!==32||unique.has(b))return false;unique.add(b);
    }else if(b!==bucket)return false;
    return s<Number(k);
   }).slice(0,8)
  }
  if(op==='vaultSave'||op==='vaultDrop'){
   for(let j=store.length-1;j>=0;j--)if(store[j][1]===bucket&&(!k||store[j][2]===k))store.splice(j,1);
   if(op==='vaultSave')store.unshift([++seq,bucket,k,json]);return [];
  }
  if(op==='public')return [['chat','https://example.com/v1/chat/completions','mock','1']];
  if(op==='stream'||op==='ask'){sent.push(JSON.parse(a[3]));return []}
  if(op==='stop')return [];
  throw Error(op);
 });
 await p.addInitScript(()=>{
  const encode=s=>Array.from(new TextEncoder().encode(String(s)),x=>x.toString(16).padStart(2,'0')).join('');
  const decode=h=>new TextDecoder().decode(Uint8Array.from(h.match(/../g)||[],x=>parseInt(x,16)));
  window.Journal={async post(raw){
   const [id,op,...h]=raw.split('|'),a=h.map(decode);
   const data=await window.fake([op,...a]);
   if(op==='stream'){
    const s='data: {"choices":[{"delta":{"content":"我在听。"}}]}\n\ndata: [DONE]\n\n';
    const hex=encode(s);
    receivePart(id,hex.slice(0,82));receivePart(id,hex.slice(82));
    if(window.hold)return;
    if(window.offline){answer(id+'\nnetwork');return}
   }
   if(op==='ask'){
    data.push([JSON.stringify({choices:[{message:{content:'完整回复'}}]})]);
   }
   answer([id,'ok',...data.map(r=>r.map(encode).join('|'))].join('\n'));
  }};
 });
 const click=name=>p.getByRole('button',{name,exact:true}).first().click();
 const type=(name,value)=>p.locator('[name="'+name+'"]').fill(value);
 await p.goto(pathToFileURL('.build/dashboard.html').href);
 await click('陪伴');await click('人格与记忆');
 await type('persona','请简短回应');await click('保存设置');
 await click('人格与记忆');await click('添加记忆');
 await type('memory','正在学矩阵');await type('topic','线代');await click('保存记忆');
 await click('关闭');
 const send=async msg=>{
  await type('message',msg);await click('发送');
  await click('确认发送');await p.getByText('我在听。',{exact:true}).last().waitFor();
 };
 await send('线代好难');assert.match(JSON.stringify(sent[0]),/正在学矩阵/);
 assert.match(JSON.stringify(sent[0]),/请简短回应/);
 await p.reload();await click('陪伴');await p.getByText('线代好难',{exact:true}).waitFor();
 await click('新会话');await click('人格与记忆');await click('编辑');await type('memory','正在学向量');await click('保存记忆');await click('关闭');
 await send('聊聊线代');assert.match(JSON.stringify(sent[1]),/正在学向量/);assert.doesNotMatch(JSON.stringify(sent[1]),/矩阵|线代好难/);
 await p.screenshot({path:'.build/chat.png'});
 await click('人格与记忆');await click('删除');await click('确认删除');await click('关闭');
 await click('新会话');await send('线代');assert.doesNotMatch(JSON.stringify(sent[2]),/向量/);
 await click('临时会话');const size=store.length;await send('不留记录');
 assert.equal(store.length,size);assert(!JSON.stringify(store).includes('不留记录'));
 await p.evaluate(()=>window.hold=true);await type('message','请停下');await click('发送');await click('确认发送');
 await click('停止');await p.getByText('已停止',{exact:true}).waitFor();
 await p.evaluate(()=>window.hold=false);await click('重试');await click('确认发送');
 await p.getByRole('button',{name:'发送',exact:true}).waitFor();
 await click('新会话');await click('继续');
 const sentBefore=sent.length;
 await type('message','取消发送测试');await click('发送');await click('取消');
 assert.equal(sent.length,sentBefore);
 await p.evaluate(()=>window.offline=true);
 await click('发送');await click('确认发送');await p.getByText(/回复未完成/).waitFor();
 await p.evaluate(()=>{window.offline=false;prefs.stream=false});
 await click('重试');await click('确认发送');await p.getByText('完整回复',{exact:true}).waitFor();
 await p.getByRole('button',{name:'发送',exact:true}).waitFor();
 await type('message','只写草稿');await click('今天');await click('陪伴');
 assert.equal(await p.locator('[name=message]').inputValue(),'只写草稿');
 await p.evaluate(()=>{turns.push(...Array.from({length:35},()=>({...turns[0],id:uid(),text:'长消息'.repeat(45)})));showThread();theme(true)});
 for(const width of [360,412,610,890,1030,1360]){
  await p.setViewportSize({width,height:740});
  assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth&&$('.entry').getBoundingClientRect().bottom<=innerHeight),String(width));
 }
 assert.deepEqual(errors,[]);console.log('Companion UI OK: preview, split SSE, persistence, correction, deletion, temporary, stop/retry');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
