import {test,before,after} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import {launch} from './browser.mjs';

const base=new URL('../',import.meta.url);
const tag='v'+readFileSync(new URL('../VERSION',base),'utf8').trim();
let browser;
before(async()=>{browser=await launch();});
after(async()=>browser?.close());

async function pageFor(t,live=false) {
  const p=await browser.newPage({viewport:{width:1440,height:1060},colorScheme:'light',serviceWorkers:'block'});
  p.setDefaultTimeout(2200);
  const errors=[];
  p.on('pageerror',e=>errors.push(e.message));
  await p.route(/^https?:/,route=>{errors.push('external request');return route.abort()});
  t.after(async()=>{await p.close();assert.deepEqual(errors,[])});
  if(!live) await p.goto(new URL('index.html#fleet',base).href);
  return p;
}
async function capture(p,name) {
  if(!process.env.FLEET_SHOTS)return;
  await p.mouse.move(1,1);
  // Capture a real viewport so the fixed wallpaper fills the entire image.
  const original=p.viewportSize();
  const height=name==='management'?original.height:Math.max(original.height,await p.evaluate(()=>document.documentElement.scrollHeight)+24);
  await p.setViewportSize({...original,height});
  await p.evaluate(()=>scrollTo({top:0,behavior:'instant'}));
  await p.screenshot({path:fileURLToPath(new URL('../release/'+tag+'/'+name+'.png',base)),animations:'disabled'});
  await p.setViewportSize(original);
}
async function noOverflow(p) {
  assert.deepEqual(await p.evaluate(()=>[...document.querySelectorAll('html,body,header,main,article,.lane,.power-row,.timeline-card,.inspector,footer,.filters,fieldset')].filter(el=>el.clientWidth && el.scrollWidth>el.clientWidth+2).map(el=>el.tagName+' '+el.className)),[]);
}

test('four simulated devices, independently labeled timelines and compact filters',async t=>{
  const p=await pageFor(t);
  assert.equal(await p.locator('article').count(),4);
  assert.equal(await p.locator('.lane').count(),4);
  assert.equal(await p.locator('article .state.live').count(),3);
  assert.match(await p.locator('#windows').innerText(),/外接电源/);
  assert.match(await p.locator('#android').innerText(),/82%.*充电中/s);
  assert.match(await p.locator('#android').innerText(),/耳机.*63%/s);
  assert.match(await p.locator('#spare').innerText(),/16%/);
  assert.match(await p.locator('#spare').innerText(),/耳机已连接/);
  assert.doesNotMatch(await p.locator('#laptop').innerText(),/%|耳机/);
  await noOverflow(p);
  await capture(p,'desktop');
  await p.locator('#expand').click();
  assert.equal(await p.locator('.period-group').count(),4);
  assert.match(await p.locator('#totals').innerText(),/至少两台/);
  assert.doesNotMatch(await p.locator('#timeline').innerText(),/82%|16%|63%|耳机|网易云音乐/);
  await p.locator('#scrub').press('ArrowLeft');
  assert.equal(await p.locator('#reading span').count(),4);
  assert.match(await p.locator('#reading').innerText(),/备用手机/);
  await p.locator('[data-filter=phone]').click();
  assert.equal(await p.locator('article').count(),2);
  assert.equal(await p.locator('.lane').count(),2);
  assert.equal(await p.locator('article.pc').count(),0);
  await p.locator('[data-filter=online]').click();
  assert.equal(await p.locator('article').count(),3);
  await p.locator('[data-filter=all]').click();
  assert.equal(await p.locator('article').count(),4);
  await p.locator('#theme').click();
  await capture(p,'dark');
  for(const width of [320,360,390,560,650,768,820,1024,1300]) {
    await p.setViewportSize({width,height:844});
    await noOverflow(p);
    if(width===390) await capture(p,'mobile');
  }
});

test('power, headset and complete devices can be hidden independently throughout the guest page',async t=>{
  const p=await pageFor(t);
  await p.locator('#manage').click();
  await capture(p,'management');
  for (const width of [1100,1280,1440]) {
    await p.setViewportSize({width,height:940});
    assert(await p.evaluate(()=>document.querySelector('#appearance').getBoundingClientRect().left-
        document.querySelector('.sheet').getBoundingClientRect().right>8),'manager gap at '+width);
  }
  await p.locator('#android-power').uncheck();
  await p.locator('#android-extra summary').click();
  await p.locator('#android-charge').uncheck();
  await p.locator('#android-extra summary').click();
  await p.locator('#spare-headset').uncheck();
  await p.locator('#spare-name').fill('阅读手机');
  await p.locator('#phone-first').check();
  await p.locator('#laptop-visible').uncheck();
  await p.locator('#guest-preview').click();
  assert.equal(await p.locator('article').count(),3);
  assert.equal(await p.locator('.lane').count(),3);
  assert.equal(await p.locator('article').first().getAttribute('id'),'android');
  assert.equal(await p.locator('article').nth(1).getAttribute('id'),'spare');
  assert.doesNotMatch(await p.locator('#android').innerText(),/82%|充电中/);
  assert.match(await p.locator('#android').innerText(),/63%/);
  assert.match(await p.locator('#spare').innerText(),/16%/);
  assert.doesNotMatch(await p.locator('#spare').innerText(),/耳机/);
  assert.match(await p.locator('#chart').innerText(),/阅读手机/);
  await p.locator('#exit-guest').click();
  await p.locator('#manage').click();
  await p.locator('#tab-privacy').click();
  await p.locator('#mode-online').check();
  await p.locator('#guest-preview').click();
  assert.equal(await p.locator('article,.lane,.power-row').count(),0);
  assert.equal(await p.locator('.filters:visible').count(),0);
  assert.doesNotMatch(await p.locator('main').innerText(),/阅读手机|16%|耳机/);
});

test('glass deployment accepts a dynamic roster, no manager, expires without a refresh',async t=>{
  const p=await pageFor(t,true);
  const html=readFileSync(new URL('../server/public/devices.html',base),'utf8');
  assert.doesNotMatch(html,/网易云音乐|Visual Studio Code|备用手机|type="file"|localStorage|ECHODOT_DEVICES|ANDROID_TOKEN/);
  let mode='many', calls=0;
  const sample=()=>{
    const asOf=Date.now();
    const record=(name,platform)=>({name,platform,online:true,app:'音乐',lastSeen:asOf-16000,
      trackedFrom:asOf-86400000,expiresAt:asOf+8000,appUntil:asOf+1000,
      power:{percent:0,state:'battery'},headset:{percent:0},powerUntil:asOf+4000,
      sessions:[[asOf-100000,asOf]]});
    const devices={
      devices:record('第二台手机','android'),phone2:record('长名称测试手机0123456789','android'),
      computer:record('书房电脑','windows'),other:record('第三部手机','android')
    };
    if(mode==='single') return {asOf,devices:{phone2:record('只开一部','android')}};
    if(mode==='many') return {asOf,devices};
    if(mode==='none') return {asOf,devices:{}};
    if(mode==='max') return {asOf,devices:Object.fromEntries(Array.from({length:32},(_,i)=>['p'+i,record('设备'+i,'android')]))};
    if(mode==='unsafe') return {asOf,devices:{x:{...record('<img onerror=alert(1)>','windows'),
      power:{state:'charging',percent:101},headset:{percent:-1}}}};
    if(mode==='legacy') return {asOf,devices:{windows:{...record(null,null),power:null,headset:null}}};
    return null;
  };
  await p.route('https://status.unit.internal/**',async route=>{
    const req=route.request(),path=new URL(req.url()).pathname;
    if(path==='/')return route.fulfill({contentType:'text/html; charset=utf-8',body:html});
    if(path!=='/v1/devices' || req.method()!=='GET' || req.headers().authorization) throw Error('unexpected request');
    calls++;
    if(mode==='down')return route.fulfill({status:503});
    return route.fulfill({json:sample()});
  });
  await p.clock.install();
  await p.goto('https://status.unit.internal/');
  await p.locator('#device-phone2').waitFor();
  assert.equal(await p.locator('article').count(),4);
  assert.equal(await p.locator('#manage,#scene,#appearance').count(),0);
  assert.equal(await p.locator('.power-row').count(),4);
  assert.match(await p.locator('#device-devices').innerText(),/0%.*耳机.*0%/s);
  await p.locator('#expand').click();
  assert.equal(await p.locator('#total-any').innerText(),'1 分钟');
  assert.equal(await p.locator('#total-both').innerText(),'1 分钟');
  await p.clock.fastForward(2000);
  assert.doesNotMatch(await p.locator('main').innerText(),/音乐/);
  assert.equal(await p.locator('.power-row').count(),4);
  await p.clock.fastForward(2100);
  assert.equal(await p.locator('.power-row').count(),0);
  assert.equal(await p.locator('.live.state').count(),4);
  await p.clock.fastForward(4100);
  assert.equal(await p.locator('.live.state').count(),0);
  assert.equal(calls,1);
  async function load(next){
    mode=next;
    await p.locator('#reload').click();
    await p.waitForFunction(()=>!document.querySelector('#reload').disabled);
  }
  await load('single');
  assert.equal(await p.locator('article').count(),1);
  assert.equal(await p.locator('.lane').count(),1);
  await load('unsafe');
  assert.equal(await p.locator('article img,.power-row').count(),0);
  await load('max');
  assert.equal(await p.locator('article').count(),32);
  assert.equal(await p.locator('.lane').count(),32);
  await p.setViewportSize({width:320,height:800});
  await noOverflow(p);
  await load('legacy');
  assert.match(await p.locator('article').innerText(),/Windows/);
  await load('none');
  assert.equal(await p.locator('article').count(),0);
  await load('down');
  assert.equal(await p.locator('.lane,.power-row').count(),0);
  assert.match(await p.locator('#overview').innerText(),/未知/);
  mode='many';
  await p.locator('#retry').click();
  await p.locator('#device-other').waitFor();
  assert.equal(await p.locator('article').count(),4);
  assert.equal(await p.evaluate(()=>localStorage.length),0);
});

test('offline list editor adds and removes devices, exports only the public schema and validates imports',async t=>{
  const p=await pageFor(t,true);
  await p.goto(new URL('device-list.html',base).href);
  const rows=p.locator('.device-line');
  assert.equal(await rows.count(),2);
  await p.locator('#add-phone').click();
  await p.locator('#add-pc').click();
  assert.equal(await rows.count(),4);
  await rows.nth(2).locator('.alias').fill('备用手机');
  await rows.nth(2).locator('.headset').uncheck();
  await capture(p,'list');
  const json=async()=>JSON.parse(await p.locator('#json').inputValue());
  const current=await json();
  assert.equal(current[2].name,'备用手机');
  assert.equal(current[2].shareHeadset,false);
  assert.equal(new Set(current.map(d=>d.tokenEnv)).size,4);
  assert.equal(new Set(current.map(d=>d.id)).size,4);
  const {deviceList}=await import('../../server/lib/devices.js');
  assert.deepEqual(deviceList(current),current);
  await rows.nth(2).locator('.move-up').click();
  assert.equal((await json())[1].id,current[2].id);
  await rows.first().locator('.remove-device').click();
  assert.equal((await json()).length,3);
  await rows.first().locator('.alias').fill('<b>错误</b>');
  assert.equal(await p.locator('#json').inputValue(),'');
  assert(await p.locator('#download').isDisabled());
  await rows.first().locator('.alias').fill('新名称');
  const before=await json();
  const upload=async value=>p.locator('#load-list').setInputFiles({name:'EchoDot-devices.json',
    mimeType:'application/json',buffer:Buffer.from(JSON.stringify(value))});
  await upload([{...current[0],token:'rejected-private-value'}]);
  await p.locator('#result').getByText(/无法导入/).or(p.locator('#result').filter({hasText:'无法导入'})).first().waitFor();
  assert.deepEqual(await json(),before);
  assert.doesNotMatch(await p.locator('body').innerText(),/rejected-private-value/);
  await upload(current);
  await p.locator('#confirm-load').click();
  assert.deepEqual(await json(),current);
  const [download]=await Promise.all([p.waitForEvent('download'),p.locator('#download').click()]);
  assert.equal(download.suggestedFilename(),'EchoDot-devices.json');
  const stream=await download.createReadStream(), chunks=[];
  for await (const chunk of stream) chunks.push(chunk);
  assert.deepEqual(JSON.parse(Buffer.concat(chunks).toString('utf8')),current);
  for (const width of [320,390,768,1360]) {
    await p.setViewportSize({width,height:840});
    await noOverflow(p);
  }
  assert.equal(await p.evaluate(()=>localStorage.length),0);
});
