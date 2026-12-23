// Optional browser checks. Routes are fulfilled from the local source tree.
import {test,before,after} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {join} from 'node:path';
import {chromium} from 'playwright-core';

const root = new URL('../',import.meta.url);
const project='https://github.com/shotamiao/EchoDot';
let browser;
before(async () => {
  browser=await chromium.launch({headless:true, executablePath:process.env.BROWSER_PATH,
    channel:process.env.BROWSER_PATH ? undefined : 'chrome', args:['--disable-background-networking']});
});
after(async () => browser?.close());

async function tab(t,width=1080,handle=route=>route.abort()){
  const page=await browser.newPage({viewport:{width,height:920},serviceWorkers:'block'});
  t.after(()=>page.close());
  const remote=[];
  await page.route(/^https?:/,route=>{
    remote.push(route.request().url());
    return handle(route);
  });
  page.setDefaultTimeout(3000);
  return {page,remote};
}
async function checkCredit(page) {
  const credit=page.getByRole('link',{name:/shotamiao/});
  assert.equal(await credit.count(),1,'one developer link');
  assert.equal(await credit.getAttribute('href'),project);
  assert(await credit.isVisible());
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
}
async function capture(page,name){
  if(process.env.SNAPSHOT_DIR)await page.screenshot({path:join(process.env.SNAPSHOT_DIR,name+'.png'),fullPage:true});
}
for(const width of [1080,375]) {
  test('offline example works without any service at width '+width,async t=>{
    const {page,remote}=await tab(t,width);
    await page.goto(new URL('server/public/example.html',root).href);
    await checkCredit(page);
    assert.match(await page.locator('body').innerText(),/模拟数据/);
    const cards=page.getByRole('article');
    assert.equal(await cards.count(),2);
    assert.match(await cards.nth(0).innerText(),/Windows.*|电脑/);
    assert.match(await cards.nth(0).innerText(),/Visual Studio Code/);
    assert.match(await cards.nth(1).innerText(),/离线/);
    for(const card of await cards.all())assert.match(await card.innerText(),/最后在线/);
    await capture(page,'demo-'+width);
    await cards.first().locator('summary').click();
    assert.match(await cards.first().locator('details').innerText(),/\d\d:\d\d/);
    const change=page.getByRole('button',{name:/切换示例/});
    await change.click();
    assert.doesNotMatch(await page.locator('body').innerText(),/Visual Studio Code/);
    assert.match(await cards.nth(0).innerText(),/离线/);
    assert.match(await cards.nth(1).innerText(),/在线/);
    assert.deepEqual(remote,[]);
  });
}
test('widget preview uses simulated state, rejects placeholders and embeds the chosen host',async t=>{
  const {page,remote}=await tab(t,820,route=>route.fulfill({json:{online:true},headers:{'access-control-allow-origin':'*'}}));
  await page.goto(new URL('web/demo.html',root).href);
  await checkCredit(page);
  await capture(page,'widget');
  await page.getByRole('button',{name:/电脑/}).click();
  assert.equal(await page.locator('#text').innerText(),'离线');
  const input=page.getByLabel(/服务地址/);
  const button=page.getByRole('button',{name:/生成代码/});
  await input.fill('https://status.example.com');
  await button.click();
  assert.match(await page.locator('#msg').innerText(),/示例/);
  assert.deepEqual(remote,[]);
  await input.fill('https://status.unit.internal');
  await button.click();
  await page.locator('echodot-status [data-state="online"]').waitFor();
  assert.deepEqual(remote,['https://status.unit.internal/v1/status']);
  const snippet=await page.locator('#snippet').innerText();
  assert.match(snippet,/https:\/\/status\.unit\.internal/);
  assert(!snippet.includes('example.com'));
  await page.getByRole('button',{name:/返回模拟/}).click();
  assert.equal(await page.locator('#live').isVisible(),false);
});
test('opt-in deployment reads only same-origin status and clears stale data', async t=>{
  const origin='https://unit.internal';
  let mode='ok';
  const {page,remote}=await tab(t,800,async route=>{
    const path=new URL(route.request().url()).pathname;
    if(path==='/v1/devices'){
      if(mode==='failed')return route.fulfill({status:503});
      const asOf=Date.now();
      const windows={online:true,app:'Firefox',lastSeen:asOf-1000,trackedFrom:asOf-60000,
        expiresAt:asOf+120000,appUntil:asOf+2000,sessions:[[asOf-45000,asOf]]};
      const android={online:false,app:null,lastSeen:null,trackedFrom:null,sessions:[]};
      return route.fulfill({json:{asOf,online:true,devices:{windows,android}}});
    }
    if(!['/','/example.js','/example.css'].includes(path))return route.abort();
    const name=path==='/'?'example.html':path.slice(1);
    const contentType=path==='/'?'text/html; charset=utf-8':path.endsWith('.js')?'text/javascript; charset=utf-8':'text/css';
    const bytes=readFileSync(new URL('server/public/'+name,root),'utf8');
    return route.fulfill({contentType,body:bytes.replace('data-source="demo"','data-source="live"')});
  });
  await page.clock.install();
  await page.goto(origin);
  await page.getByText('Firefox',{exact:false}).waitFor();
  assert.match(await page.locator('body').innerText(),/暂无记录/);
  await page.clock.fastForward(3000);
  assert.doesNotMatch(await page.locator('body').innerText(),/Firefox/);
  mode='failed';
  await page.getByRole('button',{name:/刷新/}).click();
  await page.getByText(/状态未知/).first().waitFor();
  assert(!remote.some(u=>!u.startsWith(origin+'/')));
  assert.equal(remote.filter(u=>u.endsWith('/v1/devices')).length,2);
});

test('lightweight example switches to multiple devices with independent battery fields',async t=>{
  const {page,remote}=await tab(t,350);
  await page.goto(new URL('server/public/example.html',root).href);
  for(let i=0;i<4;i++)await page.locator('#action').click();
  assert.equal(await page.locator('article').count(),4);
  assert.match(await page.locator('#summary').innerText(),/3 \/ 4/);
  assert.match(await page.locator('#android').innerText(),/82%.*63%/s);
  assert.match(await page.locator('#device-spare').innerText(),/16%.*耳机已连接/s);
  assert.doesNotMatch(await page.locator('#device-laptop').innerText(),/电量|耳机|%/);
  await checkCredit(page);
  assert.deepEqual(remote,[]);
});

test('lightweight view respects lock, per-field publication, zero battery, expiry and no stats request',async t=>{
  const origin='https://unit.invalid';
  const {page,remote}=await tab(t,360,async r=>{
    const path=new URL(r.request().url()).pathname;
    if(path==='/v1/devices'){
      const asOf=Date.now();
      const windows={online:true,lastSeen:null,lastSync:asOf-3000,app:'StaleApp',appUntil:asOf+1000,
        expiresAt:asOf+120000,powerUntil:asOf+1000,trackedFrom:asOf-10000,sessions:[[asOf-10000,asOf]],
        details:{uptime:3600,locked:true,screen:'off',idle:61,charge:'charging',fast:true,low:true,left:0,right:80,case:92}};
      return r.fulfill({json:{asOf,online:true,devices:{windows}}});
    }
    if(!['/','/example.js','/example.css'].includes(path))return r.abort();
    const file=path==='/'?'example.html':path.slice(1);
    const type=path==='/'?'text/html':path.endsWith('.js')?'text/javascript':'text/css';
    return r.fulfill({body:readFileSync(new URL('server/public/'+file,root),'utf8').replace('data-source="demo"','data-source="live"'),contentType:type+';charset=utf-8'});
  });
  await page.clock.install();
  await page.goto(origin+'/#owner');
  const card=page.locator('#windows');
  const view=await card.innerText();
  assert.doesNotMatch(view,/StaleApp/);
  for(const expected of ['已锁屏','熄屏','开机','空闲','左耳 0%','右耳 80%','充电盒 92%','快充','低电量','同步'])assert(view.includes(expected),expected);
  await page.clock.fastForward(2000);
  assert.doesNotMatch(await card.innerText(),/锁屏|快充|低电量|99%|充电盒|StaleApp/);
  assert.match(await card.innerText(),/同步/);
  assert(!remote.some(r=>r.includes('stats')));
  await checkCredit(page);
});
