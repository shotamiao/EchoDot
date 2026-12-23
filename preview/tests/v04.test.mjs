import {test,before,after} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import {fileURLToPath} from 'node:url';
import {launch} from './browser.mjs';
import {aggregate} from '../../server/lib/statistics.js';
import {deviceList} from '../../server/lib/devices.js';
let browser;
before(async()=>{browser=await launch();});
after(async()=>browser?.close());
const base=new URL('../',import.meta.url);
const tag='v'+readFileSync(new URL('../VERSION',base),'utf8').trim();
async function open(t,file='index.html#fleet'){
  const p=await browser.newPage({viewport:{width:1440,height:1060},colorScheme:'light',serviceWorkers:'block'});
  p.setDefaultTimeout(2000);
  const errors=[];
  p.on('pageerror',e=>errors.push(e.message));
  await p.route(/^https?:/,r=>{errors.push('unexpected request');return r.abort();});
  t.after(async()=>{await p.close();assert.deepEqual(errors,[]);});
  if(file)await p.goto(new URL(file,base).href);
  return p;
}
async function capture(p,name,locator){
  if(!process.env.STATS_SHOTS)return;
  await p.mouse.move(1,1);
  const opts={path:fileURLToPath(new URL('../release/'+tag+'/'+name+'.png',base)),animations:'disabled'};
  if(locator)return p.locator(locator).screenshot(opts);
  if(name==='statistics')await p.locator('#statistics').evaluate(x=>x.scrollIntoView({block:'center',behavior:'instant'}));
  else await p.evaluate(()=>scrollTo({top:0,behavior:'instant'}));
  await p.screenshot(opts);
}
async function overflow(p){
  const issue=await p.evaluate(()=>[...document.querySelectorAll('body,.sheet,article,.telemetry,.detail-grid,#statistics,.stat-columns,.stat-plot,.heatmap,.distribution,.device-line,.detail-options,.stats-toolbar,.stat-numbers')]
    .filter(x=>x.clientWidth && x.scrollWidth>x.clientWidth+2).map(x=>[x.className,x.scrollWidth,x.clientWidth]));
  assert.deepEqual(issue,[]);
}
test('independent hardware fields are accessible and never leak into history, hidden cards or the guest controls',async t=>{
  const p=await open(t);
  const card=p.locator('#android');
  assert.match(await card.innerText(),/快充/);
  assert.match(await p.locator('#spare').innerText(),/低电量/);
  await card.locator('.telemetry summary').click();
  const text=await card.innerText();
  for(const name of ['开机','亮屏','未锁屏','左耳','右耳','充电盒','同步'])assert(text.includes(name),name);
  await p.locator('#windows .telemetry summary').click();
  assert.match(await p.locator('#windows').innerText(),/空闲/);
  assert.doesNotMatch(await p.locator('#timeline').innerText(),/快充|左耳|开机|空闲|%/);
  await capture(p,'device-details');
  await p.locator('#manage').click();
  await p.locator('#android-extra summary').click();
  for(const k of ['screen','sync','left','fast','charge'])await p.locator('#android-'+k).uncheck();
  await p.locator('#spare-extra summary').click();
  await p.locator('#spare-low').uncheck();
  await p.locator('#guest-preview').click();
  assert.match(await p.locator('#spare').innerText(),/16%/);
  assert.doesNotMatch(await p.locator('#spare').innerText(),/低电量/);
  assert.equal(await p.locator('#spare .battery.low').count(),0);
  assert(await p.locator('#statistics').isHidden());
  if(!(await card.locator('.telemetry').evaluate(el=>el.open)))await card.locator('.telemetry summary').click();
  assert.doesNotMatch(await card.innerText(),/快充|充电中|左耳|亮屏|同步/);
  assert.match(await card.innerText(),/右耳/);
  assert.match(await card.innerText(),/82%/);
  for(const width of [320,390,768,1024]){await p.setViewportSize({width,height:812});await overflow(p);}
});

test('7/30 day charts, heat cells, shared selection, per-device filter, dark and small screens',async t=>{
  const p=await open(t);
  assert(await p.locator('#stats-toggle').isVisible());
  assert(await p.locator('#stats-body').isHidden());
  await p.locator('#stats-toggle').click();
  assert.equal(await p.locator('.daily-bar').count(),7);
  assert.equal(await p.locator('.heat-day').count(),30);
  assert.equal(await p.locator('.share-device').count(),4);
  assert.match(await p.locator('#stats-body').innerText(),/最长连续/);
  assert.doesNotMatch(await p.locator('#stats-body').innerText(),/微信|音乐|Visual Studio|充电盒|快充|未锁屏/);
  await p.locator('[data-days="30"]').click();
  assert.equal(await p.locator('.daily-bar').count(),30);
  await p.locator('.heat-day').nth(4).click();
  assert.equal(await p.locator('.daily-bar').nth(4).getAttribute('aria-pressed'),'true');
  await p.locator('.daily-bar').nth(4).press('ArrowRight');
  assert.equal(await p.locator('.heat-day').nth(5).getAttribute('aria-pressed'),'true');
  await p.locator('#stats-select').selectOption('android');
  assert.match(await p.locator('#stats-select option:checked').innerText(),/Android/);
  await p.locator('#stats-select').selectOption('');
  await p.locator('.heat-day').last().click();
  await capture(p,'statistics');
  for(const width of [1440,820,768,560,390,360,320]){
    await p.setViewportSize({width,height:844});
    await overflow(p);
    if(width===390)await capture(p,'stats-mobile','#statistics');
  }
  await p.setViewportSize({width:1280,height:940});
  await p.locator('#theme').click();
  await capture(p,'stats-dark','#statistics');
  await p.locator('#enter-guest').click();
  assert.equal(await p.locator('.daily-bar,.heat-day').count(),0);
  assert(await p.locator('#statistics').isHidden());
});

test('v0.5 live cards suppress away names and render classified labels only once',async t=>{
  const p=await open(t,null);
  const now=Date.now(),url='https://unit.invalid/devices.html';
  const html=readFileSync(new URL('../server/public/devices.html',base),'utf8');
  const device={online:true,lastSeen:null,expiresAt:now+140000,trackedFrom:now-80000,
    appUntil:now+60000,powerUntil:now+110000,sessions:[[now-80000,now]]};
  const windows={...device,name:'家用电脑',platform:'windows',app:'StaleApp',details:{away:true}};
  const android={...device,name:'随身手机',platform:'android',app:'正在写代码'};
  await p.route('https://unit.invalid/**',r=>{
    const path=r.request().url();
    if(path===url)return r.fulfill({body:html,contentType:'text/html;charset=utf-8'});
    if(path==='https://unit.invalid/v1/devices')return r.fulfill({json:{asOf:now,devices:{windows,android}}});
    return r.abort();
  });
  await p.goto(url);
  await p.locator('#device-windows').waitFor({timeout:5000});
  const pc=await p.locator('#device-windows').innerText(),phone=await p.locator('#device-android').innerText();
  assert.match(pc,/暂离/);assert.doesNotMatch(pc,/StaleApp/);
  assert.match(phone,/正在写代码/);assert.doesNotMatch(phone,/正在使用/);
});
test('read-only owner view requires an explicit unlock, discards keys, expires and fails closed',async t=>{
  const p=await open(t,null);
  const now=Date.now(),secret=randomBytes(32).toString('base64url');
  const html=readFileSync(new URL('../server/public/devices.html',base),'utf8');
  const d={name:'家用笔记本',platform:'windows',online:true,lastSeen:null,expiresAt:now+140000,
    trackedFrom:now-1800000,app:'Editor',appUntil:now+60000,powerUntil:now+110000,
    sessions:[[now-1800000,now]],details:{screen:'off',locked:true,case:0,uptime:3600,left:117,garbage:'untrusted'}};
  let requests=0,unauthorized=0,publicLeak=false,mode='ok';
  await p.clock.install();
  const url='https://unit.invalid/devices.html';
  const result=aggregate([[now-1800000,now-120000,now+140000].join(','),null],now,[{id:'windows',name:d.name,platform:d.platform}]);
  await p.route('https://unit.invalid/**',r=>{
    const req=r.request(),auth=req.headers().authorization;
    if(req.url().includes(secret))publicLeak=true;
    if(req.url()===url && !auth)return r.fulfill({body:html,contentType:'text/html;charset=utf-8'});
    if(req.url()===new URL('/v1/devices',url).href && !auth)return r.fulfill({json:{asOf:now,devices:{windows:d}}});
    if(req.url()===new URL('/v1/stats',url).href && req.method()==='GET'){
      requests++;
      if(mode==='offline')return r.abort();
      if(mode==='missing')return r.fulfill({status:404});
      if(mode==='invalid')return r.fulfill({json:{...result,periods:{}}});
      if(auth==='Bearer '+secret)return r.fulfill({json:result});
      unauthorized++;return r.fulfill({status:401});
    }
    publicLeak=true;return r.abort();
  });
  await p.goto(url);
  await p.locator('#device-windows').waitFor();
  assert(await p.locator('#statistics').isHidden());
  assert.equal(requests,0);
  await p.locator('.telemetry summary').click();
  const text=await p.locator('article').innerText();
  assert.doesNotMatch(text,/Editor/);assert.match(text,/锁屏/);assert.match(text,/0%/);
  assert.doesNotMatch(text,/117|untrusted/);
  await p.goto(url+'#owner');
  await p.locator('#stats-toggle').click();
  assert.equal(requests,0);
  const key=p.locator('#stats-key');
  await key.fill(randomBytes(32).toString('base64url'));
  await key.press('Enter');
  await p.locator('#stats-message').filter({hasText:'密钥'}).waitFor();
  assert.equal(unauthorized,1);
  assert.equal(await key.inputValue(),'');
  await key.fill(secret);await key.press('Enter');
  await p.locator('.daily-bar').first().waitFor();
  assert.equal(await key.inputValue(),'');
  assert(!((await p.content()).includes(secret)));
  assert.deepEqual(await p.evaluate(()=>[localStorage.length,sessionStorage.length]),[0,0]);
  await p.locator('#reload').click();
  await p.waitForFunction(()=>!document.querySelector('#reload').disabled);
  assert.equal(requests,2);
  await p.locator('#stats-lock').click();
  assert.equal(await p.locator('.daily-bar').count(),0);
  await p.locator('#stats-toggle').click();
  await key.fill(secret);await key.press('Enter');
  await p.locator('.daily-bar').first().waitFor();
  await p.evaluate(()=>window.dispatchEvent(new Event('pagehide')));
  assert.equal(await p.locator('.daily-bar').count(),0);
  for(const error of ['offline','missing','invalid']){
    mode=error;
    await p.locator('#stats-toggle').click();
    await key.fill(secret);await key.press('Enter');
    await p.locator('#stats-message').filter({hasText:error==='missing'?'尚未开启':'未能读取'}).waitFor();
    assert.equal(await p.locator('.daily-bar,.heat-day,.share-device').count(),0);
    assert.equal(await key.inputValue(),'');
    await key.press('Escape');
    assert(await p.locator('#stats-body').isHidden());
  }
  mode='ok';
  await p.locator('#stats-toggle').click();
  await key.fill(secret);await key.press('Enter');
  await p.locator('.daily-bar').first().waitFor();
  await p.clock.fastForward(300500);
  await p.locator('#stats-body').waitFor({state:'hidden'});
  assert.equal(await p.locator('.daily-bar,.heat-day,.share-device,#stats-select option').count(),0);
  assert.equal(await p.locator('#stat-total').getAttribute('aria-label'),null);
  await p.goto(url+'#public');
  assert(await p.locator('#statistics').isHidden());
  assert(!publicLeak);
});
test('32-device owner view keeps long aliases, zero and unrecorded days distinct at narrow widths',async t=>{
  const p=await open(t,null),now=Date.parse('2026-07-06T21:10:00+08:00');
  const secret=randomBytes(32).toString('base64url'), day=86400000;
  const html=readFileSync(new URL('../server/public/devices.html',base),'utf8');
  const roster=Array.from({length:32},(_,i)=>({id:'device'+i,platform:i%2?'windows':'android',name:'设备'+String(i).padStart(2,'0')+'测试'.repeat(10)}));
  const raw=roster.flatMap((d,i)=>i===0?[null,null]:[[now-31*day,0,0].join(','),i===1?null:[now-31*day,now].join(',')+';']);
  const result=aggregate(raw,now,roster);
  const first=roster[0],devices={[first.id]:{...first,online:false,lastSeen:null,trackedFrom:null,sessions:[]}};
  await p.route('https://unit.invalid/**',r=>{
    const req=r.request(),path=new URL(req.url()).pathname;
    if(path==='/')return r.fulfill({body:html,contentType:'text/html;charset=utf-8'});
    if(path==='/v1/devices')return r.fulfill({json:{asOf:now,devices}});
    if(path==='/v1/stats' && req.headers().authorization==='Bearer '+secret)return r.fulfill({json:result});
    return r.abort();
  });
  await p.goto('https://unit.invalid/#owner');
  await p.locator('#stats-toggle').click();
  await p.locator('#stats-key').fill(secret);
  await p.locator('#stats-load').click();
  await p.locator('[data-days="30"]').click();
  assert.equal(await p.locator('.share-device').count(),32);
  assert.match(await p.locator('#stat-longest').innerText(),/717.*10/);
  assert.equal(await p.locator('.heat-day').last().evaluate(x=>x.style.gridColumnStart),'7');
  for(const width of [820,768,660,390,320]){await p.setViewportSize({width,height:840});await overflow(p);}
  const filter=p.locator('#stats-select');
  await filter.selectOption('device0');
  assert.equal(await p.locator('#stat-total').innerText(),'暂无记录');
  assert.equal(await p.locator('#stat-total').getAttribute('aria-label'),null);
  assert.equal(await p.locator('.heat-day.no-data').count(),30);
  await filter.selectOption('device1');
  assert.match(await p.locator('#stat-total').innerText(),/0.*分/);
  assert.equal(await p.locator('.heat-day[data-level="0"]').count(),30);
  await p.locator('.share-device').first().click();
  assert.equal(await filter.inputValue(),'device2');
  await p.locator('#stats-toggle').click();
  assert.equal(await p.locator('.share-device,.heat-day').count(),0);
});

test('offline device roster exports explicit restrictions, retaining legacy defaults',async t=>{
  const p=await open(t,'device-list.html');
  const row=p.locator('.device-line').first();
  await row.locator('.policy summary').click();
  for(const key of ['locked','idle','case','sync','trackStats'])await row.locator('[data-field="'+key+'"]').uncheck();
  const list=JSON.parse(await p.locator('#json').inputValue());
  assert.deepEqual(deviceList(list),list);
  assert.deepEqual([...list[0].hideDetails].sort(),['case','idle','locked','sync']);
  assert.equal(list[0].trackStats,false);
  assert.equal(list[1].trackStats,undefined);
  await capture(p,'policy');
  for(const width of [750,390,320]){await p.setViewportSize({width,height:844});await overflow(p);}
});

test('an embedded public page can show status but cannot present an owner key prompt',async t=>{
  const p=await open(t,null);
  const html=readFileSync(new URL('../server/public/devices.html',base),'utf8');
  let requests=0;
  await p.route('https://viewer.invalid/**',r=>r.fulfill({
    body:'<!doctype html><iframe src="https://unit.invalid/#owner"></iframe>',contentType:'text/html'
  }));
  await p.route('https://unit.invalid/**',r=>{
    const path=new URL(r.request().url()).pathname;
    if(path==='/')return r.fulfill({body:html,contentType:'text/html;charset=utf-8'});
    if(path==='/v1/devices')return r.fulfill({json:{asOf:Date.now(),devices:{windows:{
      online:false,trackedFrom:null,lastSeen:null,sessions:[]
    }}}});
    requests++;return r.abort();
  });
  await p.goto('https://viewer.invalid/');
  const frame=p.frameLocator('iframe');
  await frame.locator('article').waitFor();
  assert(await frame.locator('#statistics').isHidden());
  assert.equal(await frame.locator('input[type=password],#site-dialog,#site-open').count(),0);
  assert.equal(requests,0);
});
