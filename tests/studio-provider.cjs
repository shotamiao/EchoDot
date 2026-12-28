// Offline fixture implements only the boundary normally provided by the OS.
const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),fs=require('fs');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH});
 try{
 for(const kind of ['chat','claude','gemini']){
   const p=await browser.newPage({viewport:{width:375,height:800}});
   const errors=[];p.on('pageerror',e=>errors.push(e.message));
   p.setDefaultTimeout(4500);
   await p.addInitScript(k=>{
     window.transfers=[];window.rows=[];
     const hex=s=>Array.from(new TextEncoder().encode(s),x=>x.toString(16).padStart(2,'0')).join('');
     const unhex=s=>new TextDecoder().decode(Uint8Array.from(s.match(/../g)||[],c=>parseInt(c,16)));
     const fixture=JSON.stringify({goal:'山谷旅行',stages:[{name:'准备',tasks:['车票','住宿']} ]});
     const docs=new Map();
     window.Journal={
       chatRead:key=>docs.get(key)||'',
       chatWrite:(_,raw)=>{
         for(const [key,val] of Object.entries(JSON.parse(raw))){
           if(val===null)docs.delete(key);else docs.set(key,JSON.stringify(val));
         }
         return true;
       },
       post(raw){
       const [id,op,...rest]=raw.split('|'),args=rest.map(unhex);
       let data=[];
       if(op==='public')data=[[k,'https://example.org/model','custom','1']];
       else if(op==='memory')data=[['id1','偏好火车'],['id2','不发送的偏好']];
       else if(op==='ask'){
         transfers.push(args);
         data=[[JSON.stringify(k==='chat'?{choices:[{message:{content:fixture}}]}:k==='claude'?
           {content:[{type:'text',text:fixture}]}:{candidates:[{content:{parts:[{text:fixture}]}}]})]];
       }else if(op==='batch')window.rows=args;
       const res=[id,'ok',...data.map(r=>r.map(hex).join('|'))].join('\n');
       setTimeout(()=>window.answer(res),10);
     }};
   },kind);
   await p.route('**/*',r=>r.request().url()==='https://example.org/'?r.fulfill({contentType:'text/html;charset=utf8',body:fs.readFileSync('android/res/raw/studio.html')}):r.abort());
   await p.goto('https://example.org/');
   const click=label=>p.getByRole('button',{name:label,exact:true}).click();
   await click('小铃');await click('聊天工具');await click('拆分计划');
   await p.locator('textarea').first().fill('我想去旅行');
   await click('聊天工具');await click('选记忆');await p.getByLabel('偏好火车').check();await click('完成选择');
   await click('预览发送');assert.equal(await p.evaluate(()=>transfers.length),0);
   const preview=await p.locator('#panel .prose').textContent();
   assert(preview.includes('偏好火车')&&!preview.includes('不发送的偏好'));
   await click('确认发送');await click('核对并选择待办');
   const requests=await p.evaluate(()=>transfers);assert.equal(requests.length,1);
   const [format,url,model,body]=requests[0];assert.equal(format,kind);assert.equal(url,'https://example.org/model');
   const data=JSON.parse(body);
   assert.equal(kind==='gemini'?data.contents[0].parts[0].text:data.messages[0].content,preview);
   if(kind!=='gemini')assert.equal(data.model,model);
   assert.equal(await p.evaluate(()=>rows.length),0);
   await p.getByLabel('保留这条待办').last().uncheck();
   await p.getByLabel('待办内容').first().fill('预订高铁');
   await p.getByLabel('安排日期，可留空').first().fill('2027-01-03');
   await click('确认写入计划');
   await p.waitForFunction(()=>rows.length>0);
   const rows=await p.evaluate(()=>window.rows);assert.equal(rows.length,18);assert.equal(rows[14],'预订高铁');assert.equal(rows[16],'2027-01-03');
   await p.getByRole('dialog').waitFor({state:'hidden'});
   await p.locator('.question').waitFor();
   assert.equal(await p.getByRole('button',{name:'核对并选择待办'}).count(),0);
   assert.equal(rows[0],rows[11]);assert.equal(rows[6],rows[17]);assert(!rows.includes('住宿'));
   assert.deepEqual(errors,[]);
   console.log(kind,'verified payload consent, memory isolation and reviewed atomic plan');
   await p.close();
 }
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
