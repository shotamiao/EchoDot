const {chromium}=require('playwright-core'),assert=require('node:assert/strict'),{pathToFileURL}=require('node:url');
(async()=>{
 const browser=await chromium.launch({headless:true,executablePath:process.env.BROWSER_PATH});
 try{
 const p=await browser.newPage({viewport:{width:1340,height:920}});p.setDefaultTimeout(2500);
 const errors=[];p.on('pageerror',e=>errors.push(e.message));p.on('request',r=>{if(/^http/.test(r.url()))errors.push('network')});
 await p.addInitScript(()=>{
  const enc=s=>Array.from(new TextEncoder().encode(String(s)),x=>x.toString(16).padStart(2,'0')).join('');
  const dec=h=>new TextDecoder().decode(Uint8Array.from(h.match(/../g)||[],x=>parseInt(x,16)));
  let post,on=0,notify=0,threshold=0,message='-';
  window.chrome.webview={addEventListener(_,f){post=f},postMessage(raw){
   const [id,op,...h]=raw.split('|'),a=h.map(dec);let rows=[];
   if(op==='device')rows=[['1','74;battery','1','-1','0',1900,2700,4900,3200,7200,4400,6000]];
   if(op==='totals')rows=[[0,0,0,0]];
   if(op==='fleetJoin')on=1;
   if(op==='fleetLeave')on=0;
   if(op==='fleetNotify')notify=a[0];
   if(op==='fleetRule'){window.rule=a;threshold=a[1];message=enc(a[2])||'-'}
   if(op==='fleet')rows=[[on,notify,'0',on?'已同步':'',on?'F1\n1 laptop 1 online 74 0 0 0 -\n2 phone 0 online 18 0 12 '+threshold+' '+message+'\n3 tablet 0 offline - - 800 0 -':'',0]];
   queueMicrotask(()=>post({data:[id,'ok',...rows.map(r=>r.map(enc).join('|'))].join('\n')}));
  }};
 });
 await p.goto(pathToFileURL('.build/dashboard.html').href);
 const click=name=>p.getByRole('button',{name,exact:true}).last().click();
 await click('多设备同步');await p.locator('[name=fleetPassword]').fill('demo-password-just-fixture');await click('加入同步');
 await p.locator('dialog').getByText(/手机 2/).first().click();
 await p.locator('[name=threshold]').fill('101');await click('保存规则');assert(await p.locator('dialog .error').textContent());
 await p.locator('[name=threshold]').fill('25');await p.locator('[name=alertText]').fill('该给手机充电啦');
 assert.equal(await p.locator('dialog .error').textContent(),'');
 await p.screenshot({path:'.build/fleet-rule.png'});await click('保存规则');
 await p.locator('dialog').getByText(/低于 25%/).first().waitFor();
 assert.deepEqual(await p.evaluate(()=>window.rule),['2','25','该给手机充电啦']);
 await click('关闭');await p.locator('#fleet').getByText(/18%/).waitFor();
 assert.doesNotMatch(await p.locator('#fleet').innerText(),/demo-password/);
 await p.screenshot({path:'.build/fleet.png'});
 await p.setViewportSize({width:390,height:780});await click('多设备同步');
 assert(await p.evaluate(()=>dlg.scrollWidth<=dlg.clientWidth));
 await click('退出同步');await click('确认退出');await p.locator('[name=fleetPassword]').waitFor();assert.deepEqual(errors,[]);
 console.log('Fleet UI OK: single password, per-device rule validation and save, cards, narrow view, logout');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
