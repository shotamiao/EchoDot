import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import {launch} from './browser.mjs';
import { fileURLToPath } from 'node:url';
import { readFileSync } from 'node:fs';
const root = new URL('../', import.meta.url);
const file = new URL('index.html',root);
let browser;
before(async ()=> {
 browser = await launch();
});
after(async()=>browser?.close());
async function view(t,width=1280,h=900,touch=false,timezoneId){
 const p=await browser.newPage({viewport:{width,height:h},hasTouch:touch,serviceWorkers:'block',colorScheme:'light',timezoneId});
 const requests=[],errors=[];
 await p.route(/^https?:/,route=>{requests.push(route.request().url());return route.abort()});
 p.on('pageerror',e=>errors.push(e.message));
 p.on('console',msg=>{if(msg.type()==='error')errors.push(msg.text())});
 t.after(async()=>{await p.close();assert.deepEqual(requests,[]);assert.deepEqual(errors,[])});
 p.setDefaultTimeout(2500);
 await p.goto(file.href);
 return p;
}
const shot=async(p,name)=>{
 if(process.env.CAPTURE!=='1')return;
 const view=p.viewportSize();
 const [width,height]=({desktop:[1440,1024],dark:[1440,1024],details:[1840,1490],mobile:[390,1060],appearance:[390,844]})[name];
 await p.setViewportSize({width,height});
 await p.mouse.move(1,1);
 await p.evaluate(async()=>{
  await Promise.all(document.getAnimations().map(animation=>animation.finished.catch(()=>{})));
  await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
 });
 if(name!=='appearance')assert(await p.evaluate(()=>document.documentElement.scrollHeight<=innerHeight+1),name+' should fit in the screenshot');
 await p.screenshot({path:fileURLToPath(new URL(name+'.png',root))});
 await p.setViewportSize(view);
};
const scene=p=>p.getByRole('combobox',{name:'切换模拟场景'});
const slider=p=>p.getByRole('slider',{name:/两台设备/});
const desktop=p=>p.getByRole('article',{name:'Windows 电脑'});
const mobile=p=>p.getByRole('article',{name:'Android 手机'});
const text=async loc=>await loc.innerText();
async function fit(p){
 const issues=await p.evaluate(()=>[...document.querySelectorAll('body, main, article, section, header, footer, .period-row')].filter(el=>el.scrollWidth>el.clientWidth+1).map(el=>el.tagName+':'+(el.id||el.className)+' '+el.scrollWidth+'>'+el.clientWidth));
 assert.deepEqual(issues,[]);
}
test('device cards reflect one snapshot, app names never move into history',async t=>{
 const p=await view(t);
 assert.equal(await scene(p).count(),1,'a visitor can switch simulated states');
 assert.match(await text(desktop(p)),/Visual Studio Code/);
 assert.match(await text(desktop(p)),/19:59:42/);
 assert.match(await text(mobile(p)),/离线/);
 assert.match(await text(mobile(p)),/19:13/);
 assert.match(await text(p.locator('header')),/模拟/);
 assert.equal(await p.getByRole('link',{name:/shotamiao/}).getAttribute('href'),'https://github.com/shotamiao/EchoDot');
 await shot(p,'desktop');
 for(const [value,onPc,onPhone] of [['android',false,true],['both',true,true],['offline',false,false],['hidden',true,false]]){
   await scene(p).selectOption(value);
   assert.match(await text(desktop(p)),onPc?/在线/:/离线/);
   assert.match(await text(mobile(p)),onPhone?/在线/:/离线/);
   assert.equal((await text(desktop(p))).includes('Visual Studio Code'),onPc&&value!=='hidden');
   assert.equal((await text(mobile(p))).includes('网易云音乐'),onPhone);
   if(value==='hidden')assert.match(await text(desktop(p)),/仅分享在线状态/);
   if(value==='offline')assert.match(await text(p.locator('h1').locator('..').locator('..')),/离线/);
   assert.doesNotMatch(await text(p.locator('#timeline')),/Visual Studio Code|网易云音乐/);
 }
 await scene(p).selectOption('error');
 assert.match(await text(p.locator('main')),/状态未知/);
 assert.doesNotMatch(await text(p.locator('main')),/Visual Studio Code|网易云音乐|在线时长/);
 await p.getByRole('button',{name:/恢复示例/}).click();
 assert.match(await text(desktop(p)),/Visual Studio Code/);
});
test('compare by minute or hour, switch ranges and clip intervals at the left edge',async t=>{
 const p=await view(t);
 const s=slider(p);
 assert.equal(await s.count(),1);
 await s.focus();
 assert.equal(await s.getAttribute('aria-valuemax'),'1440');
 await s.press('Shift+ArrowLeft');
 assert.match(await s.getAttribute('aria-valuetext'),/19:00.*电脑在线.*手机在线/);
 await s.press('ArrowLeft');
 assert.match(await s.getAttribute('aria-valuetext'),/18:59/);
 await s.press('Home');
 assert.match(await s.getAttribute('aria-valuetext'),/昨天 20:00/);
 await s.press('End');
 assert.match(await s.getAttribute('aria-valuetext'),/20:00.*电脑在线.*手机离线/);
 await p.getByRole('button',{name:'6 小时',exact:true}).click();
 assert.equal(await s.getAttribute('aria-valuemax'),'360');
 assert.match(await text(p.locator('#timeline')),/4 小时 0 分/);
 assert.match(await text(p.locator('#timeline')),/3 小时 4 分/);
 await p.getByRole('button',{name:/查看时段/}).click();
 const history=p.locator('#periods');
 assert(await history.isVisible());
 assert.match(await text(history),/14:00/);
 assert.equal(await history.locator('.period-row').count(),5);
 assert.doesNotMatch(await history.textContent(),/Visual Studio Code|网易云音乐/);
 await p.getByRole('button',{name:'12 小时',exact:true}).click();
 assert.equal(await s.getAttribute('aria-valuemax'),'720');
 await p.getByRole('button',{name:'24 小时',exact:true}).click();
 const box=await s.boundingBox();
 await p.mouse.click(box.x+box.width*.5,box.y+12);
 assert.match(await s.getAttribute('aria-valuetext'),/08:00.*电脑在线.*手机离线/);
 await p.mouse.move(2,2);
 assert.match(await s.getAttribute('aria-valuetext'),/08:00/);
 await shot(p,'details');
 await s.press('Escape');
 assert.equal(await s.getAttribute('aria-valuenow'),'1440');
});
test('missing history stays unknown, empty phone and theme controls are accessible',async t=>{
 const p=await view(t,1120);
 assert.equal(await scene(p).count(),1);
 await scene(p).selectOption('fresh');
 await slider(p).press('Home');
 assert.match(await slider(p).getAttribute('aria-valuetext'),/电脑暂无记录.*手机暂无记录/);
 assert.match(await text(mobile(p)),/暂无记录/);
 await scene(p).selectOption('both');
 await p.getByRole('button',{name:'切换到深色模式'}).click();
 assert(await p.getByRole('button',{name:'切换到浅色模式'}).isVisible());
 await shot(p,'dark');
 await p.getByRole('button',{name:'切换到浅色模式'}).click();
 assert(await p.getByRole('button',{name:'切换到深色模式'}).isVisible());
});
for(const width of [320,390,768,1024,1440])test('no overflow and usable touch targets at '+width,async t=>{
 const p=await view(t,width,844,true);
 assert.equal(await slider(p).count(),1);
 await fit(p);
 if(width===390)await shot(p,'mobile');
 const b=await slider(p).boundingBox();
 await p.touchscreen.tap(b.x+b.width*.75,b.y+20);
 assert(Math.abs(Number(await slider(p).getAttribute('aria-valuenow'))-1080)<6);
 assert.match(await text(p.locator('#stamp')),/今天 (13:5[5-9]|14:0[0-5])/);
 assert(await p.locator('#stamp').isVisible());
 await p.getByRole('button',{name:/查看时段/}).tap();
 for(const option of ['android','fresh','both','offline','hidden','error']){
    await scene(p).selectOption(option);
    await fit(p);
 }
});
async function labels(p) {
 await p.evaluate(()=>new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(()=>r()))));
 const problems=await p.evaluate(()=>{
    const box=document.querySelector('.track').getBoundingClientRect();
    const rects=[...document.querySelectorAll('#axis span, #stamp')].filter(el=>el.getBoundingClientRect().width>0 && getComputedStyle(el).visibility==='visible')
      .map(el=>({word:el.innerText,box:el.getBoundingClientRect()})).sort((a,b)=>a.box.x-b.box.x);
    return rects.filter((r,i,a)=>r.box.x<box.x-1 || r.box.right>box.right+1 || (i&&a[i-1].box.right+3>r.box.x)).map(r=>r.word);
 });
 assert.deepEqual(problems,[],'each time tick should be legible and inside the track at '+p.viewportSize().width);
}
test('cross-midnight labels and selected time never intersect on resize',async t=>{
 const p=await view(t,601,1100);
 for(const width of [601,720,721,768,861,600,320,360,375,412,860,905,1440]){
   await p.setViewportSize({width,height:1100});
   await slider(p).press('Escape');
   await labels(p);
   assert.match(await text(p.locator('#axis')),/昨天 20:00/);
   await slider(p).press('Home');
   assert.equal(await text(p.locator('#stamp')),'昨天 20:00');
   await labels(p);
   await slider(p).press('PageUp');
   await labels(p);
   await slider(p).press('End');
   assert.equal(await text(p.locator('#stamp')),'今天 20:00');
   await labels(p);
 }
});
test('unknown statuses do not split in narrow inspector and return-to-now resets',async t=>{
 const p=await view(t,320,1000,true);
 await scene(p).selectOption('fresh');
 await slider(p).press('Home');
 const wraps=await p.locator('#reading span').evaluateAll(els=>els.filter(e=>e.clientHeight>parseFloat(getComputedStyle(e).lineHeight)+1).map(e=>e.innerText));
 assert.deepEqual(wraps,[]);
 await p.getByRole('button',{name:'回到现在'}).tap();
 assert.equal(await slider(p).getAttribute('aria-valuenow'),'1440');
 assert(await p.locator('#stamp').isHidden());
 await labels(p);
});
test('short laptops show the full comparison row without scrolling',async t=>{
 const p=await view(t,1280,720);
 for(const [width,height] of [[1280,720],[1366,768],[1024,768],[1440,800],[768,768]]){
   await p.setViewportSize({width,height});
   for(const opt of ['windows','both']){
     await scene(p).selectOption(opt);
     const end=await p.locator('.timeline-bottom').evaluate(el=>el.getBoundingClientRect().bottom);
     assert(end<=height,'comparison row ends at '+end+' on '+width+' x '+height);
   }
 }
});
test('mouse preview, drag pin, clipping and zoom keep the correct point in time',async t=>{
 const p=await view(t);
 const s=slider(p);
 const box=await s.boundingBox();
 const y=box.y+20;
 await p.mouse.move(box.x+box.width*.5,y);
 assert.match(await text(p.locator('#stamp')),/08:00/);
 await p.mouse.move(8,8);
 assert(await p.locator('#stamp').isHidden());
 await p.mouse.move(box.x+40,y);
 await p.mouse.down();
 await p.mouse.move(box.x+box.width+40,y,{steps:15});
 await p.mouse.up();
 assert.equal(await s.getAttribute('aria-valuenow'),'1440');
 await s.press('Shift+ArrowLeft');
 await p.getByRole('button',{name:'6 小时',exact:true}).click();
 assert.match(await s.getAttribute('aria-valuetext'),/19:00.*电脑在线.*手机在线/);
 assert.equal(await s.getAttribute('aria-valuenow'),'300');
 await p.getByRole('button',{name:'24 小时',exact:true}).click();
 assert.equal(await s.getAttribute('aria-valuenow'),'1380');
 await s.press('Home');
 await p.getByRole('button',{name:'6 小时',exact:true}).click();
 assert(await p.locator('#stamp').isHidden());
});
test('midnight and exact interval boundaries use half-open intervals',async t=>{
 const p=await view(t);
 const s=slider(p);
 await s.press('Home');
 for(let i=0;i<4;i++)await s.press('PageUp');
 assert.match(await s.getAttribute('aria-valuetext'),/今天 00:00.*电脑在线.*手机离线/);
 for(let i=0;i<5;i++)await s.press('ArrowRight');
 assert.match(await s.getAttribute('aria-valuetext'),/今天 00:05.*电脑离线.*手机离线/);
 await s.press('End');
 await s.press('PageDown');
 for(let i=0;i<12;i++)await s.press('ArrowRight');
 assert.match(await s.getAttribute('aria-valuetext'),/19:12.*电脑在线.*手机在线/);
 await s.press('ArrowRight');
 assert.match(await s.getAttribute('aria-valuetext'),/19:13.*电脑在线.*手机离线/);
 await scene(p).selectOption('error');
 assert.equal(await p.locator('body').evaluate(el=>el.cloneNode(true).querySelector('main').textContent.includes('Visual Studio Code')),false);
});
test('offline mobile emulation: touch-drag, theme, totals and session privacy',async t=>{
 const p=await browser.newPage({viewport:{width:360,height:800},hasTouch:true,isMobile:true,deviceScaleFactor:2.5,
   colorScheme:'dark',reducedMotion:'reduce',timezoneId:'America/Los_Angeles', serviceWorkers:'block'});
 const remote=[],errors=[];
 p.on('request',r=>{if(!r.url().startsWith('file:')&&!r.url().startsWith('data:'))remote.push(r.url())});
 p.on('pageerror',e=>errors.push(e.message));
 p.on('console',msg=>{if(msg.type()==='error')errors.push(msg.text())});
 t.after(async()=>{await p.close();assert.deepEqual(remote,[]);assert.deepEqual(errors,[])});
 await p.context().setOffline(true);
 await p.goto(file.href);
 assert.equal(await p.locator('html').getAttribute('data-theme'),'dark');
 assert.equal(await text(p.locator('#pc-duration')),'11 小时 38 分');
 assert.equal(await text(p.locator('#phone-duration')),'8 小时 4 分');
 assert.match(await text(desktop(p)),/19:59:42/);
 const s=slider(p);
 const device=await p.context().newCDPSession(p);
 const r=await s.boundingBox();
 const at=relative=>({x:r.x+r.width*relative,y:r.y+42,id:1,radiusX:3,radiusY:3,force:1});
 await device.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[at(.123)]});
 for(let i=1;i<=12;i++)await device.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[at(.123+(.5-.123)*i/12)]});
 await device.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
 assert.match(await s.getAttribute('aria-valuetext'),/08:00.*电脑在线.*手机离线/);
 await p.getByRole('button',{name:'查看时段'}).tap();
 assert.equal(await p.locator('.period-row').count(),15);
 assert.doesNotMatch(await text(p.locator('#periods')),/Visual Studio Code|网易云音乐/);
 await scene(p).selectOption('offline');
 assert.equal(await p.locator('#devices .activity strong').count(),0);
 await scene(p).selectOption('error');
 assert.equal(await p.locator('#devices article').count(),0);
 await p.locator('#retry').tap();
 assert.equal(await p.locator('#devices article').count(),2);
 assert.equal(await p.locator('a').count(),1);
 await device.detach();
});
test('starting a vertical swipe on the timeline still scrolls the page',async t=>{
 const p=await browser.newPage({viewport:{width:390,height:790},isMobile:true,hasTouch:true,deviceScaleFactor:2,offline:true});
 t.after(async()=>await p.close());
 await p.goto(file.href);
 const device=await p.context().newCDPSession(p);
 const r=await slider(p).boundingBox();
 const at=i=>({x:r.x+r.width/2+i/3,y:r.y+48-i*13,id:1});
 await device.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[at(0)]});
 for(let i=1;i<=9;i++)await device.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[at(i)]});
 await device.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
 await p.waitForFunction(()=>window.scrollY>25,null,{timeout:1500});
 assert(await p.locator('#stamp').isHidden());
 await device.detach();
});
test('illustrated wallpaper, translucent glass and vertical cards',async t=>{
 const p=await view(t);
 const shell=p.locator('.sheet');
 assert.equal(await shell.count(),1);
 const check=await shell.evaluate(el=>{
   const st=getComputedStyle(el);
   const r=el.getBoundingClientRect();
   return [st.backdropFilter,st.backgroundColor,r.width,r.x];
 });
 assert.match(check[0],/blur\([0-9]/);
 assert.match(check[1],/rgba\([^)]*, 0\./);
 assert(check[2]<720&&Math.abs(1280-check[2]-2*check[3])<3);
 const pc=await desktop(p).boundingBox(),ph=await mobile(p).boundingBox();
 assert(pc.y+pc.height<=ph.y && pc.width===ph.width);
 assert(!await p.locator('.mast,.coast').count());
 const bg=()=>p.locator('.wallpaper').evaluate(e=>getComputedStyle(e).backgroundImage.slice(-64));
 const day=await bg();
 assert(day.length>32);
 await p.locator('#theme').click();
 assert.notEqual(await bg(),day);
});
test('wallpaper and glass controls are local, accessible and reversible',async t=>{
 const p=await view(t,390,844,true);
 const open=p.getByRole('button',{name:'壁纸与玻璃'});
 assert.equal(await open.count(),1);
 await open.click();
 await fit(p);
 assert(await p.locator('#appearance').isVisible());
 await shot(p,'appearance');
 const r=p.getByRole('slider',{name:'背景模糊'});
 const measure=()=>p.locator('.sheet').evaluate(el=>getComputedStyle(el).backdropFilter);
 const initial=await measure();
 await r.press('End');
 assert.notEqual(await measure(),initial);
 const pic=p.locator('#wallpaper-file');
 await pic.setInputFiles({name:'file.webp',mimeType:'image/webp',buffer:readFileSync(new URL('src/night.webp',root))});
 await p.waitForFunction(()=>getComputedStyle(document.querySelector('.wallpaper')).backgroundImage.includes('blob:'));
 await p.keyboard.press('Escape');
 assert(await p.locator('#appearance').isHidden());
 await open.click();
 await p.getByRole('button',{name:'恢复默认'}).click();
 assert.equal(await measure(),initial);
 assert(!await p.locator('.wallpaper').evaluate(el=>getComputedStyle(el).backgroundImage.includes('blob:')));
 await pic.setInputFiles({name:'bad.webp',mimeType:'image/webp',buffer:Buffer.from('broken')});
 await p.locator('#picture-error').waitFor({state:'visible'});
 await p.getByRole('button',{name:'完成'}).click();
 assert(await p.locator('#appearance').isHidden());
 await p.reload();
 assert.equal(await measure(),initial);
});
test('scene controls, including the unknown state, stay in the same place',async t=>{
 const p=await view(t);
 for(const [width,height] of [[320,812],[390,844],[768,1024],[1366,768],[1440,960]]){
  await p.setViewportSize({width,height});
  const before=await scene(p).boundingBox();
  for(const opt of ['error','fresh','offline','both','windows']){
   await scene(p).selectOption(opt);
   const after=await scene(p).boundingBox();
   assert(Math.abs(after.y-before.y)<2,'scene moved on '+width);
   await fit(p);
  }
 }
});

test('combined totals count overlapping time once, and report unknown coverage',async t=>{
 const p=await view(t);
 await p.locator('#expand').click();
 assert.equal(await p.locator('#totals').count(),1);
 for(const [hours,any,both] of [[24,'14 小时 18 分','5 小时 24 分'],[12,'10 小时 28 分','3 小时 47 分'],[6,'4 小时 57 分','2 小时 7 分']]){
    await p.locator('[data-hours="'+hours+'"]').click();
    assert.equal(await text(p.locator('#total-any')),any);
    assert.equal(await text(p.locator('#total-both')),both);
 }
 await scene(p).selectOption('fresh');
 await p.locator('#expand').click();
 assert.match(await text(p.locator('#total-any')),/22 分钟/);
 assert.match(await text(p.locator('#total-both')),/暂无记录/);
 assert.match(await text(p.locator('#totals')),/已记录/);
 await scene(p).selectOption('error');
 assert.equal(await p.locator('#periods').textContent(),'');
});
test('period jump selects the start, marks both matching rows and handles midnight',async t=>{
 const p=await view(t,390,844,true);
 await p.locator('#expand').tap();
 const pc=p.locator('#periods .pc .period-row button');
 assert.equal(await pc.count(),6);
 await pc.filter({hasText:'11:40'}).tap();
 const s=slider(p);
 assert.match(await s.getAttribute('aria-valuetext'),/11:40.*电脑在线.*手机在线/);
 assert.equal(await p.locator('.period-row [aria-current="time"]').count(),2);
 await s.press('ArrowLeft');
 assert.match(await s.getAttribute('aria-valuetext'),/11:39.*电脑离线.*手机在线/);
 assert.equal(await p.locator('.period-row [aria-current="time"]').count(),1);
 await pc.filter({hasText:'22:30'}).tap();
 assert.match(await s.getAttribute('aria-valuetext'),/昨天 22:30/);
 const b=await s.boundingBox();
 assert(b.y>0&&b.y+b.height<844);
 await p.locator('#reset').tap();
 assert.equal(await p.locator('.period-row [aria-current="time"]').count(),0);
 await fit(p);
});

const openManager=async (p,tab='设备')=>{
 await p.getByRole('button',{name:'管理设置',exact:true}).click();
 await p.getByRole('tab',{name:tab,exact:true}).click();
};
const applySettings=async p=>p.locator('#done').click();
const visibleText=async p=>p.locator('.sheet').innerText();
test('device aliases, master switch, order and individual privacy carry through all charts',async t=>{
 const p=await view(t);
 assert.equal(await p.locator('#manage').count(),1);
 await openManager(p);
 await p.locator('#windows-name').fill('书房电脑');
 await p.locator('#android-name').fill('随身手机');
 await p.locator('#phone-first').check();
 await p.locator('#windows-app').uncheck();
 await p.locator('#android-seen').uncheck();
 assert(await p.locator('#android-history').isDisabled());
 await applySettings(p);
 assert.equal(await p.locator('article h3').first().innerText(),'随身手机');
 assert.doesNotMatch(await visibleText(p),/Visual Studio Code|19:13|47 分钟前|1 小时 31 分/);
 assert.equal(await p.locator('.lane:visible').count(),1);
 assert.doesNotMatch(await p.getByRole('slider',{name:'查看电脑的在线状态'}).getAttribute('aria-valuetext'),/手机/);
 await p.locator('#expand').click();
 assert.equal(await p.locator('.period-group').count(),1);
 assert.equal(await p.locator('#total-both').count(),0);
 await openManager(p);
 await p.locator('#windows-visible').uncheck();
 await applySettings(p);
 assert.equal(await p.locator('article').count(),1);
 assert(await p.locator('#timeline').isHidden());
 assert.doesNotMatch(await p.locator('main').textContent(),/书房电脑|Visual Studio Code|19:59:42|11 小时/);
 assert.match(await text(p.locator('#overview')),/离线/);
 await scene(p).selectOption('android');
 assert.match(await visibleText(p),/网易云音乐/);
 await openManager(p);
 await p.locator('#android-visible').uncheck();
 await applySettings(p);
 assert.equal(await p.locator('article').count(),0);
 assert.match(await visibleText(p),/未公开/);
 assert.doesNotMatch(await visibleText(p),/网易云音乐|随身手机|台设备在线/);
});
test('global privacy, app exceptions, guest preview and emergency off are reversible',async t=>{
 const p=await view(t,390,844,true);
 assert.equal(await p.locator('#manage').count(),1);
 await scene(p).selectOption('both');
 await openManager(p,'隐私');
 await p.locator('#blocked-apps').fill(' visual studio CODE , 网易云音乐');
 await applySettings(p);
 assert.doesNotMatch(await visibleText(p),/Visual Studio Code|网易云音乐/);
 await openManager(p,'隐私');
 await p.locator('#mode-online').check();
 await p.locator('#guest-preview').click();
 assert(await scene(p).isHidden());
 assert(await p.locator('#manage').isHidden());
 assert.equal(await p.locator('article').count(),0);
 assert.equal(await text(p.locator('#overview')),'在线');
 assert.doesNotMatch(await visibleText(p),/Windows|Android|手机在线|电脑在线|19:59|应用|小时|台设备/);
 await p.locator('#exit-guest').click();
 await openManager(p,'隐私');
 await p.locator('#mode-private').check();
 await applySettings(p);
 assert.match(await visibleText(p),/未公开/);
 await scene(p).selectOption('error');
 assert.doesNotMatch(await visibleText(p),/上报|状态未知/);
 await scene(p).selectOption('windows');
 await openManager(p,'隐私');
 await p.locator('#mode-details').check();
 await p.locator('#blocked-apps').fill('');
 await applySettings(p);
 assert.match(await visibleText(p),/Visual Studio Code/);
 await fit(p);
});
test('profile edits stay plain text, accept a local avatar and revert on reload',async t=>{
 const p=await view(t,320,865,true);
 assert.equal(await p.locator('#manage').count(),1);
 await openManager(p,'主页');
 await p.locator('#profile-name').fill('向海边走走的猫');
 await p.locator('#profile-bio').fill('<b>在窗边听歌</b>');
 await p.locator('#avatar-file').setInputFiles({name:'kitten.webp',mimeType:'image/webp',buffer:readFileSync(new URL('src/night.webp',root))});
 await p.waitForFunction(()=>document.querySelector('#edit-profile').style.backgroundImage.includes('blob:'),null,{timeout:2000});
 await applySettings(p);
 assert.match(await text(p.locator('h1')),/向海边走走的猫/);
 assert.equal(await text(p.locator('#bio')),'<b>在窗边听歌</b>');
 assert.equal(await p.locator('#bio b').count(),0);
 await fit(p);
 await p.reload();
 assert.equal(await text(p.locator('h1')),'小回');
 assert(await p.locator('#bio').isHidden());
});

test('opt-in saving survives reload, never saves pictures or snapshots, and can be forgotten',async t=>{
 const p=await view(t);
 assert.equal(await p.evaluate(()=>localStorage.length),0);
 await openManager(p,'主页');
 await p.locator('#profile-name').fill('橘子');
 await p.locator('#profile-bio').fill('下午去骑车');
 await p.locator('#default-range').selectOption('6');
 await p.locator('#tab-devices').click();
 await p.locator('#android-visible').uncheck();
 await p.locator('#windows-name').fill('小台式');
 await p.locator('#tab-theme').click();
 await p.locator('input[value=iris]').check();
 await p.locator('input[value=dark]').check();
 await p.locator('#wallpaper-file').setInputFiles({name:'night.webp',mimeType:'image/webp',buffer:readFileSync(new URL('src/night.webp',root))});
 await p.waitForFunction(()=>document.querySelector('.wallpaper').classList.contains('custom'),null,{timeout:1500});
 await p.locator('#tab-local').click();
 assert.equal(await p.evaluate(()=>localStorage.length),0);
 await p.locator('#remember').check();
 await applySettings(p);
 await p.reload();
 assert.equal(await p.locator('h1').innerText(),'橘子');
 assert.equal(await p.locator('article').count(),1);
 assert.equal(await p.locator('article h3').innerText(),'小台式');
 assert.equal(await p.locator('html').getAttribute('data-palette'),'iris');
 assert.equal(await p.locator('html').getAttribute('data-theme'),'dark');
 assert.equal(await p.locator('[data-hours="6"]').getAttribute('aria-pressed'),'true');
 assert.equal(await p.locator('.wallpaper.custom').count(),0);
 assert.doesNotMatch(await p.evaluate(()=>localStorage.getItem(localStorage.key(0))),/blob:|data:image|19:59|Visual Studio Code|网易云音乐|sessions|lastSeen/);
 await openManager(p,'配置');
 await p.locator('#remember').uncheck();
 await applySettings(p);
 assert.equal(await p.evaluate(()=>localStorage.length),0);
 await p.reload();
 assert.equal(await p.locator('h1').innerText(),'小回');
 assert.equal(await p.locator('article').count(),2);
});
test('export, staged JSON import, bad files and reset confirmations',async t=>{
 const p=await view(t);
 await openManager(p,'配置');
 const downloadPromise=p.waitForEvent('download',{timeout:1800});
 await p.locator('#export-settings').click();
 const download=await downloadPromise;
 assert.equal(download.suggestedFilename(),'EchoDot-settings.json');
 const stream=await download.createReadStream();
 const buffers=[];
 for await(const b of stream)buffers.push(b);
 const json=Buffer.concat(buffers).toString('utf8');
 assert.doesNotMatch(json,/blob:|data:image|sessions|19:59|heartbeat|Visual Studio Code|网易云音乐/);
 const example=JSON.parse(json);
 const pick=async v=>p.locator('#config-file').setInputFiles({name:'mock.json',mimeType:'application/json',buffer:Buffer.from(typeof v==='string'?v:JSON.stringify(v))});
 const custom={...example,name:'琥珀',scheme:'dark',mode:'online',ignoredField:'deliberately discarded'};
 await pick(custom);
 await p.locator('#import-check').waitFor({state:'visible'});
 assert.equal(await p.locator('h1').innerText(),'小回');
 await p.locator('#cancel-import').click();
 assert.equal(await p.locator('h1').innerText(),'小回');
 await pick(custom);
 await p.locator('#accept-import').click();
 assert.equal(await p.locator('h1').innerText(),'琥珀');
 assert.equal(await p.locator('article').count(),0);
 assert.equal(await p.locator('html').getAttribute('data-theme'),'dark');
 await p.locator('#remember').check();
 assert.doesNotMatch(await p.evaluate(()=>localStorage.getItem(localStorage.key(0))),/ignoredField/);
 for (const invalid of [null,{},'not json',{...example,mode:'unknown'},{...example,range:8},{...example,devices:{}},{...example,name:'x'.repeat(30)},'x'.repeat(35000)]) {
   await pick(invalid);
   await p.waitForFunction(()=>document.querySelector('#file-status').textContent.includes('原设置已保留'),null,{timeout:1500});
   assert(await p.locator('#import-check').isHidden());
   assert.equal(await p.locator('h1').innerText(),'琥珀');
 }
 await p.locator('#reset-all').click();
 await p.locator('#cancel-reset').click();
 assert.equal(await p.locator('h1').innerText(),'琥珀');
 await p.locator('#reset-all').click();
 await p.locator('#accept-reset').click();
 assert.equal(await p.locator('h1').innerText(),'小回');
 assert.equal(await p.locator('article').count(),2);
 assert.equal(await p.evaluate(()=>localStorage.length),0);
});
test('adaptive color scheme, independent reset per tab and keyboard tab order',async t=>{
 const p=await view(t,1280,720);
 await p.emulateMedia({colorScheme:'dark'});
 await p.waitForFunction(()=>document.documentElement.dataset.theme==='dark',null,{timeout:1500});
 await openManager(p);
 await p.locator('#windows-visible').uncheck();
 await p.locator('#tab-devices').press('ArrowRight');
 assert.equal(await p.locator('#tab-privacy').getAttribute('aria-selected'),'true');
 await p.locator('#tab-privacy').press('ArrowRight');
 assert.equal(await p.locator('#tab-theme').getAttribute('aria-selected'),'true');
 await p.locator('input[value=light]').check();
 await p.locator('input[value=pine]').check();
 await p.locator('#transparency').press('Home');
 assert.equal(await p.locator('html').getAttribute('data-theme'),'light');
 assert.equal(await p.locator('html').getAttribute('data-palette'),'pine');
 await p.locator('#defaults').click();
 assert.equal(await p.locator('html').getAttribute('data-theme'),'dark');
 assert.equal(await p.locator('html').getAttribute('data-palette'),'coast');
 assert.equal(await p.locator('#transparency').inputValue(),'55');
 assert.equal(await p.locator('article').count(),1);
 await p.locator('#tab-theme').press('Home');
 assert.equal(await p.locator('#tab-profile').getAttribute('aria-selected'),'true');
 await p.keyboard.press('Escape');
 assert(await p.locator('dialog').isHidden());
});
test('previous and next transitions honor hidden lanes and keep minutes precise',async t=>{
 const p=await view(t,390,844,true);
 const s=p.locator('#scrub');
 await s.press('End');
 await p.locator('#earlier').tap();
 assert.match(await s.getAttribute('aria-valuetext'),/19:13.*电脑在线.*手机离线/);
 await p.locator('#earlier').tap();
 assert.match(await s.getAttribute('aria-valuetext'),/17:42.*手机在线/);
 await p.locator('#later').tap();
 assert.match(await s.getAttribute('aria-valuetext'),/19:13/);
 await openManager(p);
 await p.locator('#android-history').uncheck();
 await applySettings(p);
 await s.press('End');
 await p.locator('#earlier').tap();
 assert.match(await s.getAttribute('aria-valuetext'),/17:15.*电脑在线/);
 assert.doesNotMatch(await s.getAttribute('aria-valuetext'),/手机/);
 await p.locator('#expand').tap();
 assert(!await p.locator('#totals').count());
 await fit(p);
});

test('visitors can change light and dark without touching the saved profile theme',async t=>{
 const p=await view(t);
 await openManager(p,'配置');
 await p.locator('#remember').check();
 await p.locator('#guest-preview').click();
 await p.locator('#theme').click();
 assert.equal(await p.locator('html').getAttribute('data-theme'),'dark');
 const scheme=await p.evaluate(()=>JSON.parse(localStorage.getItem(localStorage.key(0))).scheme);
 assert.equal(scheme,'system');
 await p.locator('#exit-guest').click();
 assert.equal(await p.locator('html').getAttribute('data-theme'),'light');
 await p.emulateMedia({colorScheme:'dark'});
 await p.waitForFunction(()=>document.documentElement.dataset.theme==='dark',null,{timeout:1500});
});
test('disabled device options reflect effective sharing and restore saved choices',async t=>{
 const p=await view(t);
 await openManager(p);
 await p.locator('#android-app').uncheck();
 await p.locator('#android-seen').uncheck();
 assert(!await p.locator('#android-history').isChecked());
 await p.locator('#android-visible').uncheck();
 await applySettings(p);
 await openManager(p);
 for (const field of ['app','seen','history']){
  assert(await p.locator('#android-'+field).isDisabled());
  assert(!await p.locator('#android-'+field).isChecked());
 }
 await p.locator('#android-visible').check();
 assert(!await p.locator('#android-seen').isChecked());
 await p.locator('#android-seen').check();
 assert(await p.locator('#android-history').isChecked());
 assert(!await p.locator('#android-app').isChecked());
 await p.locator('#tab-privacy').click();
 await p.locator('#mode-private').check();
 await p.locator('#tab-devices').click();
 assert.match(await text(p.locator('#panel-devices')),/暂停展示状态/);
 await p.locator('#privacy-link').click();
 assert(await p.locator('#mode-private').isVisible());
});
test('a pasted invisible direction character never prevents hiding a device',async t=>{
 const p=await view(t);
 await openManager(p);
 await p.locator('#windows-name').fill('书房\u202e电脑');
 await p.locator('#windows-visible').uncheck();
 await p.locator('#guest-preview').click();
 assert.equal(await p.locator('#windows').count(),0);
 assert.doesNotMatch(await visibleText(p),/Visual Studio Code|书房|电脑在线|19:59/);
});
test('switching between tabs keeps the top row and buttons in the same place',async t=>{
 const p=await view(t);
 await openManager(p);
 for(const [width,height] of [[1440,900],[1100,735],[768,1024],[390,844],[320,610],[765,366]]){
   await p.setViewportSize({width,height});
   const first=await p.locator('#tab-profile').boundingBox();
   for(const name of ['devices','local','theme','privacy','profile']){
     await p.locator('#tab-'+name).click();
     const box=await p.locator('#tab-'+name).boundingBox();
     assert(Math.abs(first.y-box.y)<=1,width+'x'+height+' '+name+' top moved by '+(box.y-first.y));
     assert(await p.locator('#done').evaluate(n=>n.getBoundingClientRect().bottom<innerHeight));
     const wide=await p.locator('#panel-body').evaluate(n=>n.scrollWidth>n.clientWidth+1);
     assert(!wide);
     if(width>=1100){
       const [sheet,manager]=await Promise.all([p.locator('.sheet').boundingBox(),p.locator('#appearance').boundingBox()]);
       assert(sheet.x>=0 && sheet.x+sheet.width+10<=manager.x,width+' dialog covers the page');
     }
   }
 }
});

test('wallpaper sampling adapts to two colors, monochrome, replacement and reset without storing image data',async t=>{
 const p=await view(t,390,844,true);
 await openManager(p,'外观');
 const pick=p.locator('input[name=palette][value=wallpaper]');
 assert.equal(await pick.count(),1);
 await pick.check();
 const rootNode=p.locator('html');
 const hues=()=>rootNode.evaluate(n=>['--primary-hue','--secondary-hue'].map(k=>parseInt(n.style.getPropertyValue(k),10)));
 const result=p.locator('#color-info');
 await result.waitFor({state:'visible'});
 assert.equal(await rootNode.getAttribute('data-palette'),'wallpaper');
 await p.waitForFunction(()=>document.documentElement.style.getPropertyValue('--primary-hue')!=='',null,{timeout:1400});
 const builtIn=await hues();
 assert.equal(builtIn.length,2);
 const sample=async(a,b)=>{
  const base64=await p.evaluate(([a,b])=>{
   const c=document.createElement('canvas');c.width=32;c.height=24;
   const g=c.getContext('2d');g.fillStyle=a;g.fillRect(0,0,32,24);g.fillStyle=b;g.fillRect(0,0,8,24);
   return c.toDataURL().split(',')[1];
  },[a,b]);
  await p.locator('#wallpaper-file').setInputFiles({name:'color-test.png',mimeType:'image/png',buffer:Buffer.from(base64,'base64')});
 };
 const waitHue=async hue=>p.waitForFunction(hue=>parseInt(document.documentElement.style.getPropertyValue('--primary-hue'),10)===hue,hue,{timeout:1500});
 await sample('#00ff00','#0000ff');
 await waitHue(120);
 assert.deepEqual(await hues(),[120,240]);
 await sample('#ff0000','#ff0000');
 await waitHue(0);
 assert((await hues())[1]>=90 && (await hues())[1]<=270);
 await sample('#000','#fff');
 await p.waitForFunction(()=>document.querySelector('#color-info').textContent.includes('海岸'),null,{timeout:1500});
 await sample('#00ff00','#0000ff');
 await waitHue(120);
 await p.locator('#tab-local').click();
 await p.locator('#remember').check();
 const saved=await p.evaluate(()=>localStorage.getItem(localStorage.key(0)));
 assert.equal(JSON.parse(saved).palette,'wallpaper');
 assert.doesNotMatch(saved,/image|blob:|color-test|primary-hue|secondary-hue|120/);
 await p.reload();
 await waitHue(builtIn[0]);
 assert.deepEqual(await hues(),builtIn);
 await openManager(p,'外观');
 await p.locator('#defaults').click();
 assert.equal(await rootNode.getAttribute('data-palette'),'coast');
 assert(await result.isHidden());
});
test('phone reset confirmation scrolls into view even on short screens',async t=>{
 const p=await view(t,320,568,true);
 await openManager(p,'配置');
 await p.locator('#reset-all').tap();
 assert(await p.locator('#accept-reset').evaluate(n=>n.getBoundingClientRect().bottom<=document.getElementById('panel-body').getBoundingClientRect().bottom));
 await p.locator('#cancel-reset').tap();
 assert(await p.locator('#confirm-reset').isHidden());
});

test('only listed apps can be shared, with independent lists and device overrides',async t=>{
 const p=await view(t,390,844,true);
 await scene(p).selectOption('both');
 await openManager(p,'隐私');
 const block=p.locator('#blocked-apps'),allowed=p.locator('#allowed-apps');
 await block.fill('网易云音乐');
 assert.equal(await p.locator('#only-listed').count(),1);
 await p.locator('#only-listed').check();
 assert.equal(await allowed.inputValue(),'');
 assert(await block.isHidden());
 assert.doesNotMatch(await p.locator('main').innerText(),/Visual Studio Code|网易云音乐/);
 await allowed.fill('Ｖisual Studio CODE, 网易云');
 assert.match(await p.locator('main').innerText(),/Visual Studio Code/);
 assert.doesNotMatch(await p.locator('main').innerText(),/网易云音乐/);
 await allowed.fill('网易云音乐');
 await p.locator('#tab-devices').click();
 await p.locator('#android-app').uncheck();
 await p.locator('#tab-local').click();
 await p.locator('#remember').check();
 await p.reload();
 await scene(p).selectOption('both');
 assert.doesNotMatch(await visibleText(p),/Visual Studio Code|网易云音乐/);
 await openManager(p,'设备');
 await p.locator('#android-app').check();
 await p.locator('#tab-privacy').click();
 assert(await p.locator('#only-listed').isChecked());
 assert.equal(await allowed.inputValue(),'网易云音乐');
 await p.locator('#guest-preview').click();
 assert.match(await visibleText(p),/网易云音乐/);
 assert.doesNotMatch(await visibleText(p),/Visual Studio Code/);
 await p.locator('#exit-guest').click();
 await openManager(p,'隐私');
 await p.locator('#hide-listed').check();
 assert.equal(await block.inputValue(),'网易云音乐');
 await applySettings(p);
 assert.match(await visibleText(p),/Visual Studio Code/);
 assert.doesNotMatch(await visibleText(p),/网易云音乐/);
});
test('rotating the screen while reviewing a reset keeps both decisions accessible',async t=>{
 const p=await view(t,1024,900);
 await openManager(p,'配置');
 await p.locator('#reset-all').click();
 await p.setViewportSize({width:320,height:568});
 await p.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
 assert(await p.locator('#accept-reset').evaluate(n=>n.getBoundingClientRect().bottom<=document.getElementById('panel-body').getBoundingClientRect().bottom));
});

test('unreported, private and failed states never show a misleading offline badge',async t=>{
 const p=await view(t,390,844,true);
 const indicator=p.locator('#edit-profile i');
 await scene(p).selectOption('fresh');
 await openManager(p);
 await p.locator('#windows-visible').uncheck();
 await applySettings(p);
 assert.match(await text(p.locator('#overview')),/等待首次连接|暂无记录/);
 assert(await indicator.isHidden());
 assert.match(await text(mobile(p)),/等待首次连接/);
 await openManager(p,'隐私');
 await p.locator('#mode-online').check();
 await applySettings(p);
 assert.equal(await text(p.locator('#overview')),'状态未知');
 assert(await indicator.isHidden());
 await scene(p).selectOption('offline');
 assert.equal(await text(p.locator('#overview')),'离线');
 assert(await indicator.isVisible());
 await scene(p).selectOption('error');
 assert(await indicator.isHidden());
 await openManager(p,'隐私');
 await p.locator('#mode-private').check();
 await p.locator('#guest-preview').click();
 assert(await indicator.isHidden());
 assert.doesNotMatch(await visibleText(p),/Windows|Android|手机|电脑|离线|在线/);
});
test('long profile and aliases fit in the guest view across phone and tablet sizes',async t=>{
 const p=await view(t,390,915,true);
 await openManager(p,'主页');
 const name='一起去海边看看猫咪看云看日出'.repeat(2).slice(0,20);
 await p.locator('#profile-name').fill(name);
 await p.locator('#profile-bio').fill('E'.repeat(56));
 await p.locator('#tab-devices').click();
 await p.locator('#windows-name').fill('W'.repeat(16));
 await p.locator('#android-name').fill('我的手机'.repeat(4));
 await p.locator('#guest-preview').click();
 await p.locator('#expand').tap();
 for (const width of [320,360,361,375,390,412,560,561,610,720,1280]){
   await p.setViewportSize({width,height:850});
   await fit(p);
   const overflow=await p.evaluate(()=>[...document.querySelectorAll('h1, h3,.profile,.card-head,.period-group,.period-link,.summary')].filter(n=>n.scrollWidth>n.clientWidth+1).map(n=>n.className||n.tagName));
   assert.deepEqual(overflow,[],'User text should fit in guest mode at '+width+'px');
   assert((await p.title()).includes(name));
 }
});
test('storage unavailable or damaged does not prevent previewing, exporting and recovering',async t=>{
 const p=await view(t);
 await openManager(p,'配置');
 await p.locator('#remember').check();
 await p.evaluate(()=>localStorage.setItem(localStorage.key(0),'{broken'));
 await p.reload();
 assert.equal(await p.locator('article').count(),2);
 await openManager(p,'配置');
 assert.match(await text(p.locator('#store-status')),/未能读取/);
 await p.locator('#reset-all').click();
 await p.locator('#accept-reset').click();
 assert.equal(await p.evaluate(()=>localStorage.length),0);
 await p.addInitScript(()=>Object.defineProperty(window,'localStorage',{get(){throw new Error('blocked')}}));
 await p.reload();
 await openManager(p,'配置');
 await p.locator('#remember').click();
 assert(!await p.locator('#remember').isChecked());
 assert.match(await text(p.locator('#store-status')),/无法保存/);
 await p.locator('#tab-devices').click();
 await p.locator('#android-visible').uncheck();
 await applySettings(p);
 assert.equal(await p.locator('article').count(),1);
});
test('old JSON still imports and an invalid rule never replaces a privacy preference',async t=>{
 const p=await view(t);
 await openManager(p,'配置');
 await p.locator('#remember').check();
 const config=await p.evaluate(()=>JSON.parse(localStorage.getItem(localStorage.key(0))));
 delete config.rule;
 delete config.allowed;
 config.blocked='Visual Studio Code';
 const load=async c=>p.locator('#config-file').setInputFiles({name:'legacy.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(c))});
 await load(config);
 await p.locator('#accept-import').click();
 assert.doesNotMatch(await text(p.locator('main')),/Visual Studio Code/);
 for(const bad of [{...config,rule:'only'}, {...config,rule:'unknown',allowed:''}, {...config,rule:'only',allowed:3}]){
   await load(bad);
   await p.waitForFunction(()=>document.getElementById('file-status').textContent.includes('保留'),null,{timeout:1400});
   assert(await p.locator('#import-check').isHidden());
 }
 await p.locator('#guest-preview').click();
 assert.doesNotMatch(await visibleText(p),/Visual Studio Code/);
});

test('if a saved setting cannot be updated the older copy can still be cleared',async t=>{
 const p=await view(t,320,800,true);
 await openManager(p,'配置');
 await p.locator('#remember').check();
 await p.evaluate(()=>Storage.prototype.setItem=()=>{throw new DOMException('test','QuotaExceededError')});
 await p.locator('#tab-devices').click();
 await p.locator('#android-visible').uncheck();
 assert.match(await text(p.locator('.preview-only')),/保存失败/);
 assert.equal(await p.locator('article').count(),1);
 await p.locator('#tab-local').click();
 assert.match(await text(p.locator('#store-status')),/旧配置/);
 assert(await p.locator('#remember').isChecked());
 await p.locator('#remember').uncheck();
 assert.equal(await p.evaluate(()=>localStorage.length),0);
 assert.doesNotMatch(await text(p.locator('.preview-only')),/保存失败/);
});
test('dragging the glass slider commits a single preference change at the end',async t=>{
 const p=await view(t,1280,900);
 await openManager(p,'配置');
 await p.locator('#remember').check();
 await p.locator('#tab-theme').click();
 await p.evaluate(()=>{
   const orig=Storage.prototype.setItem;
   window.writes=0;
   Storage.prototype.setItem=function(...args){window.writes++;return orig.apply(this,args)};
 });
 const box=await p.locator('#transparency').boundingBox();
 await p.mouse.move(box.x+box.width*.56,box.y+box.height/2);
 await p.mouse.down();
 await p.mouse.move(box.x+box.width*.08,box.y+box.height/2,{steps:10});
 await p.mouse.up();
 assert.equal(await p.evaluate(()=>window.writes),1);
 const actual=await p.locator('#transparency').inputValue();
 assert(Number(actual)<40);
 assert.equal(await p.evaluate(()=>JSON.parse(localStorage.getItem(localStorage.key(0))).transparency),Number(actual));
});

test('custom offline messages per device are editable, are plain text and never show while active or unreported',async t=>{
 const p=await view(t,390,844,true);
 await openManager(p);
 assert.equal(await p.locator('#offline-options summary').count(),1);
 await p.locator('#offline-options summary').tap();
 await p.locator('#windows-offline').fill('电脑休息中');
 await p.locator('#android-offline').fill('暂时放下手机 <b>休息</b>');
 assert.doesNotMatch(await text(desktop(p)),/电脑休息中/);
 assert.match(await text(mobile(p)),/暂时放下手机 <b>休息<\/b>/);
 assert.equal(await p.locator('#android .activity b').count(),0);
 assert.match(await text(mobile(p)),/19:13:00/);
 await p.locator('#tab-local').tap();
 await p.locator('#remember').check();
 await p.reload();
 await scene(p).selectOption('android');
 assert.match(await text(desktop(p)),/电脑休息中/);
 assert.doesNotMatch(await text(mobile(p)),/放下手机/);
 await scene(p).selectOption('fresh');
 assert.doesNotMatch(await visibleText(p),/放下手机|电脑休息中/);
 await scene(p).selectOption('offline');
 await openManager(p);
 await p.locator('#windows-seen').uncheck();
 await p.locator('#android-visible').uncheck();
 await p.locator('#guest-preview').tap();
 assert.match(await visibleText(p),/电脑休息中/);
 assert.doesNotMatch(await visibleText(p),/放下手机|分钟[前]|19:02|19:13/);
 await p.locator('#exit-guest').tap();
 await openManager(p);
 await p.locator('#defaults').tap();
 await applySettings(p);
 assert.match(await text(mobile(p)),/47 分钟前/);
 assert.doesNotMatch(await visibleText(p),/放下手机|电脑休息中/);
 await fit(p);
});
test('application rule tester matches real sharing gates and never persists temporary inputs',async t=>{
 const p=await view(t,390,844,true);
 await scene(p).selectOption('both');
 await openManager(p,'配置');
 await p.locator('#remember').check();
 await p.locator('#tab-devices').tap();
 await p.locator('#android-name').fill('小手机');
 await p.locator('#android-app').uncheck();
 await p.locator('#tab-privacy').tap();
 assert.equal(await p.locator('#test-rule').count(),1);
 await p.locator('#test-rule').tap();
 const field=p.locator('#test-name');
 assert(await field.isVisible());
 const initial=await p.evaluate(()=>localStorage.getItem(localStorage.key(0)));
 await field.fill('试填内容');
 const expectResult=async (key,pattern)=>assert.match(await text(p.locator('#check-'+key)),pattern);
 await expectResult('windows',/显示/);
 await expectResult('android',/小手机.*隐藏.*关闭/s);
 assert.equal(await p.evaluate(()=>localStorage.getItem(localStorage.key(0))),initial);
 assert.doesNotMatch(await p.locator('main').textContent(),/试填内容/);
 await field.fill('Visual Studio Code');
 await p.locator('#change-list').tap();
 await expectResult('windows',/隐藏.*名单/s);
 assert.doesNotMatch(await p.locator('main').textContent(),/Visual Studio Code/);
 await field.fill('ＶISUAL Studio CoDe');
 await p.locator('#change-list').tap();
 await expectResult('windows',/显示/);
 assert.match(await p.locator('main').textContent(),/Visual Studio Code/);
 await p.locator('#only-listed').check();
 await expectResult('windows',/隐藏.*名单/s);
 await p.locator('#change-list').tap();
 await expectResult('windows',/显示/);
 await p.locator('#mode-online').check();
 await expectResult('windows',/隐藏.*仅显示在线/s);
 await p.locator('#mode-private').check();
 await expectResult('android',/隐藏.*暂停/s);
 await field.fill('独立的测试名');
 await p.locator('#guest-preview').tap();
 assert.equal(await field.inputValue(),'');
 assert.doesNotMatch(await visibleText(p),/独立的测试名|小手机|V[iI]sual|网易云/);
 assert.doesNotMatch(await p.evaluate(()=>localStorage.getItem(localStorage.key(0))),/独立的测试名|试填内容/);
 await fit(p);
});
test('app list helper rejects separators and oversized changes without mutating the old list',async t=>{
 const p=await view(t,320,620,true);
 await openManager(p,'隐私');
 assert.equal(await p.locator('#test-rule').count(),1);
 await p.locator('#blocked-apps').fill('a'.repeat(638));
 await p.locator('#test-rule').tap();
 const act=p.locator('#change-list');
 await p.locator('#test-name').fill('foo，bar');
 assert(await act.isDisabled());
 await p.locator('#test-name').fill('another');
 assert(await act.isDisabled());
 assert.match(await text(p.locator('#rule-test')),/上限|已满/);
 assert.equal(await p.locator('#blocked-apps').inputValue(),'a'.repeat(638));
 await p.locator('#test-name').fill('b');
 assert(await act.isEnabled());
 await act.tap();
 assert.equal((await p.locator('#blocked-apps').inputValue()).length,640);
 await fit(p);
});

test('clock settings change every timestamp and day boundary but preserve the same pinned moment and totals',async t=>{
 const p=await view(t,1280,900,false,'Pacific/Kiritimati');
 await p.locator('#expand').click();
 await p.locator('#scrub').press('End');
 await p.locator('#earlier').click();
 await p.locator('#earlier').click();
 const total=await text(p.locator('#total-any'));
 assert.match(await p.locator('#scrub').getAttribute('aria-valuetext'),/今天 17:42/);
 await openManager(p,'主页');
 assert.equal(await p.locator('#display-zone').count(),1);
 await p.locator('#display-zone').selectOption('visitor');
 await p.locator('#show-seconds').uncheck();
 await applySettings(p);
 assert.match(await text(p.locator('header')),/当地时间 02:00/);
 assert.match(await text(desktop(p)),/01:59/);
 assert.doesNotMatch(await visibleText(p),/19:59:42|19:13:00|01:59:42|北京时间/);
 assert.match(await text(mobile(p)),/01:13/);
 assert.match(await p.locator('#scrub').getAttribute('aria-valuetext'),/昨天 23:42.*手机在线/);
 assert.match(await text(p.locator('#change-label')),/昨天 23:42/);
 assert.match(await text(p.locator('#axis')),/昨天 02:00/);
 assert.match(await text(p.locator('#periods .phone .period-link').first()),/昨天 23:42.*今天 01:13/);
 assert.equal(await text(p.locator('#total-any')),total);
 await openManager(p,'主页');
 await p.locator('#display-zone').selectOption('utc');
 await p.locator('#tab-local').click();
 await p.locator('#remember').check();
 await applySettings(p);
 assert.match(await text(p.locator('header')),/UTC 12:00/);
 assert.match(await p.locator('#scrub').getAttribute('aria-valuetext'),/今天 09:42/);
 await p.reload();
 assert.match(await text(p.locator('header')),/UTC 12:00/);
 assert.match(await text(desktop(p)),/11:59/);
 assert.doesNotMatch(await text(desktop(p)),/11:59:42/);
 await openManager(p,'主页');
 await p.locator('#defaults').click();
 await applySettings(p);
 assert.match(await text(p.locator('header')),/北京时间 20:00/);
 assert.match(await text(desktop(p)),/19:59:42/);
 await fit(p);
});
test('local clock at midnight preserves yesterday labels and minute-only privacy on phones',async t=>{
 const p=await view(t,320,800,true,'Pacific/Tarawa');
 await openManager(p,'主页');
 assert.equal(await p.locator('#display-zone').count(),1);
 await p.locator('#display-zone').selectOption('visitor');
 await p.locator('#show-seconds').uncheck();
 await p.locator('#guest-preview').tap();
 assert.match(await visibleText(p),/当地时间 00:00/);
 assert.match(await text(mobile(p)),/昨天 23:13/);
 assert.doesNotMatch(await visibleText(p),/23:13:00|23:59:42|北京时间/);
 await p.locator('#expand').tap();
 await p.locator('#scrub').press('End');
 await p.locator('#earlier').tap();
 assert.match(await text(p.locator('#stamp')),/昨天 23:13/);
 await fit(p);
 await labels(p);
});

const photo=async (p,kind,src='afternoon')=>{
 await p.locator('#'+kind+'-file').setInputFiles({name:'my-local-sample.webp',mimeType:'image/webp',buffer:readFileSync(new URL('src/'+src+'.webp',root))});
 await p.waitForFunction(kind=>document.getElementById(kind+'-sample').classList.contains('custom'),kind,{timeout:1700});
};
const framing=(p,sel)=>p.locator(sel).evaluate(n=>({size:n.style.backgroundSize,pos:n.style.backgroundPosition}));
test('avatar framing uses touch and keyboard, clamps to the picture, cancels and resets',async t=>{
 const p=await view(t,390,844,true);
 await openManager(p,'主页');
 assert.equal(await p.locator('#frame-panel').count(),1);
 assert(await p.locator('#avatar-sample').isDisabled());
 await photo(p,'avatar');
 await p.locator('#avatar-sample').tap();
 const pane=p.locator('#frame-view');
 assert(await pane.isVisible());
 const before=await framing(p,'#edit-profile');
 await p.locator('#frame-zoom').press('End');
 await pane.press('ArrowRight');
 await pane.press('ArrowDown');
 const adjusted=await framing(p,'#edit-profile');
 assert.match(adjusted.size,/300%/);
 assert.notEqual(adjusted.pos,before.pos);
 await p.keyboard.press('Escape');
 assert(await p.locator('#panel-profile').isVisible());
 assert.deepEqual(await framing(p,'#edit-profile'),before);
 await p.locator('#avatar-sample').tap();
 const b=await pane.boundingBox();
 const s=await p.context().newCDPSession(p);
 await s.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x:b.x+b.width*.3,y:b.y+b.height*.5}]});
 for(let i=0;i<6;i++)await s.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x:b.x+b.width*(.4+.1*i),y:b.y+b.height*.5}]});
 await s.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
 const moved=await framing(p,'#edit-profile');
 assert.notEqual(moved.pos,before.pos);
 assert(!moved.pos.includes('-'));
 await p.locator('#frame-apply').tap();
 assert(await p.locator('#panel-profile').isVisible(),'applying directly after a quick swipe should return to the avatar settings');
 assert.deepEqual(await framing(p,'#edit-profile'),moved);
 await p.locator('#avatar-sample').tap();
 await p.locator('#frame-reset').tap();
 assert.deepEqual(await framing(p,'#edit-profile'),before);
 await p.locator('#frame-apply').tap();
 await p.locator('#reset-avatar').tap();
 assert.deepEqual(await framing(p,'#edit-profile'),{pos:'',size:''});
 assert(await p.locator('#avatar-sample').isDisabled());
 await fit(p);
});
test('wallpaper framing responds to rotation, survives guest mode, excludes position from saved settings',async t=>{
 const p=await view(t,1366,768);
 await openManager(p,'配置');
 await p.locator('#remember').check();
 const saved=()=>p.evaluate(()=>localStorage.getItem(localStorage.key(0)));
 const initial=await saved();
 await p.locator('#tab-theme').click();
 assert.equal(await p.locator('#frame-panel').count(),1);
 await photo(p,'wallpaper','night');
 await p.locator('#wallpaper-sample').click();
 const pane=p.locator('#frame-view');
 await p.locator('#frame-zoom').press('End');
 await pane.press('ArrowLeft');
 await p.setViewportSize({width:320,height:680});
 await p.waitForFunction(()=>document.querySelector('#frame-view').clientHeight>document.querySelector('#frame-view').clientWidth,null,{timeout:1700});
 const b=await pane.boundingBox();
 assert(Math.abs(b.width/b.height-320/680)<.02);
 await fit(p);
 const from=await framing(p,'.wallpaper');
 await p.mouse.move(b.x+b.width/2,b.y+b.height/2);
 await p.mouse.down();
 await p.mouse.move(b.x-500,b.y+400,{steps:5});
 await p.mouse.up();
 const moved=await framing(p,'.wallpaper');
 assert.notEqual(from.pos,moved.pos);
 assert(moved.pos.split(' ').every(n=>parseFloat(n)>=0 && parseFloat(n)<=100));
 await p.locator('#frame-apply').click();
 await p.locator('#guest-preview').click();
 assert.deepEqual(await framing(p,'.wallpaper'),moved);
 assert.equal(await saved(),initial);
 await p.locator('#exit-guest').click();
 await openManager(p,'外观');
 await p.locator('#wallpaper-sample').click();
 await p.locator('#frame-reset').click();
 await p.locator('#frame-cancel').click();
 assert.deepEqual(await framing(p,'.wallpaper'),moved);
 await p.locator('#reset-image').click();
 assert.deepEqual(await framing(p,'.wallpaper'),{pos:'',size:''});
 assert(await p.locator('#frame-view').evaluate(n=>!n.style.backgroundImage));
});

test('visitor privacy matrix covers 1029 pairs of sharing choices, modes and sample scenes',async t=>{
 const p=await view(t,1280,900);
 const report=await p.evaluate(()=>{
  const $=id=>document.getElementById(id);
  const change=(el,mode='input')=>el.dispatchEvent(new Event(mode,{bubbles:true}));
  const set=(id,checked)=>{
   const el=$(id);
   if(el.checked!==checked){
    el.checked=checked;change(el);
   }
  };
  const pairs=['windows','android'];
  const choices=[null,'','a','s','as','sh','ash'];
  const app=['Visual Studio Code','网易云音乐'];
  const aliases=['Echo-PC','Echo-Mobile'];
  const sceneNames=['windows','android','both','offline','hidden','fresh','error'];
  const history=document.querySelector('#timeline');
  const results={count:0,issues:[]};
  function device(key,opt) {
   set(key+'-visible',opt!==null);
   if(opt===null)return;
   set(key+'-app',opt.includes('a'));
   set(key+'-seen',opt.includes('s'));
   if(opt.includes('s'))set(key+'-history',opt.includes('h'));
  }
  for(const pc of choices)for(const phone of choices){
   const opts=[pc,phone];
   for(const mode of ['details','private','online']){
    $('manage').click();
    for(const [i,key] of pairs.entries()){
     $(key+'-name').value=aliases[i];
     device(key,opts[i]);
    }
    $('mode-'+mode).checked=true;
    change($('mode-'+mode));
    $('guest-preview').click();
    for(const scene of sceneNames){
     $('scene').value=scene;change($('scene'),'change');
     const active=[['windows','both','fresh','hidden'].includes(scene),['both','android'].includes(scene)];
     const labels=[active[0] && scene!=='hidden',active[1]];
     const count=opts.filter((o,i)=>o!==null && active[i]).length;
     const privatePage=mode==='private' || (pc===null && phone===null);
     const details=mode==='details' && scene!=='error';
     const visible=opts.map(o=>details && o!==null);
     const tracks=opts.map((o,i)=>visible[i] && o.includes('h'));
     const numTracks=tracks.filter(Boolean).length;
     if(numTracks){
      $('expand').click();
      $('scrub').dispatchEvent(new KeyboardEvent('keydown',{key:'End',bubbles:true}));
     }
     const displayed=document.querySelector('.sheet').innerText;
     const expect=(ok,label)=>{
       if(!ok && results.issues.length<8)results.issues.push({pc,phone,mode,scene,label});
     };
     const unknown=scene==='fresh' && pc===null;
     const summary=privatePage?'状态未公开':scene==='error'?'状态未知':
       unknown?(mode==='online'?'状态未知':'等待首次连接'):
       mode==='online'?(count?'在线':'离线'):count?count+' 台设备在线':'全部设备离线';
     expect($('overview').textContent===summary,'overview');
     expect($('edit-profile').classList.contains('live')===(!privatePage && count>0),'dot status');
     expect(history.hidden===(numTracks===0),'timeline');
     expect(Boolean($('totals'))===(numTracks===2),'combined totals');
     expect(document.querySelectorAll('.period-group').length===numTracks,'time lists');
     for(const [i,key] of pairs.entries()){
       const opt=opts[i],show=visible[i],node=$(key);
       expect(displayed.includes(aliases[i])===show,key+' name');
       expect(Boolean(node)===show,key+' card');
       expect(displayed.includes(app[i])===(show && opt.includes('a') && labels[i]),key+' app');
       expect(!history.textContent.includes(app[i]),key+' app missing in history');
       expect(Boolean($(i?'phone-track':'pc-track'))===tracks[i],key+' lane');
       expect(($('scrub').getAttribute('aria-valuetext')||'').includes(i?'手机':'电脑')===tracks[i],key+' a11y');
       if(show){
         expect(node.innerText.includes('最后在线')===opt.includes('s'),key+' last seen');
         expect(node.innerText.includes('在线时长')===opt.includes('h'),key+' duration');
         if(!opt.includes('s'))expect(!/\d\d:\d\d|分钟|小时前/.test(node.innerText),key+' hidden times');
       }
     }
     results.count++;
    }
    $('exit-guest').click();
   }
  }
  return results;
 });
 assert.equal(report.count,1029);
 assert.deepEqual(report.issues,[]);
});

test('theme-only JSON excludes private fields and applies without changing privacy or pictures',async t=>{
 const p=await view(t,390,844,true);
 await openManager(p,'主页');
 await p.locator('#profile-name').fill('临时测试名');
 await p.locator('#profile-bio').fill('临时测试签名');
 await p.locator('#display-zone').selectOption('utc');
 await p.locator('#tab-devices').click();
 await p.locator('#android-name').fill('随身示例');
 await p.locator('#windows-visible').uncheck();
 await p.locator('#tab-privacy').click();
 await p.locator('#blocked-apps').fill('示例一');
 await p.locator('#only-listed').check();
 await p.locator('#allowed-apps').fill('示例二');
 await p.locator('#mode-private').check();
 await p.locator('#tab-theme').click();
 await photo(p,'wallpaper');
 await p.locator('[name=palette][value=iris]').check();
 await p.locator('[name=scheme][value=dark]').check();
 await p.locator('#frost').press('Home');
 await p.locator('#transparency').press('End');
 await p.locator('#tab-local').click();
 await p.locator('#remember').check();
 assert.equal(await p.locator('#export-theme').count(),1);
 const [download]=await Promise.all([p.waitForEvent('download'),p.locator('#export-theme').click()]);
 assert.equal(download.suggestedFilename(),'EchoDot-theme.json');
 const stream=await download.createReadStream();
 const buffers=[];
 for await(const b of stream)buffers.push(b);
 const theme=JSON.parse(Buffer.concat(buffers).toString('utf8'));
 assert.deepEqual(theme,{version:1,kind:'theme',scheme:'dark',palette:'iris',transparency:85,blur:0});
 const saved=()=>p.evaluate(()=>JSON.parse(localStorage.getItem(localStorage.key(0))));
 const expected=await saved();
 const img=await p.locator('.wallpaper').evaluate(n=>n.style.backgroundImage);
 await p.locator('#tab-theme').click();
 await p.locator('[name=palette][value=coast]').check();
 await p.locator('[name=scheme][value=light]').check();
 await p.locator('#tab-local').click();
 const choose=content=>p.locator('#config-file').setInputFiles({name:'EchoDot-theme.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(content))});
 await choose({...theme,mode:'details',name:'不应采用',blocked:'',devices:{}});
 await p.locator('#import-check').waitFor();
 assert.match(await text(p.locator('#import-summary')),/仅.*外观/);
 assert.equal(await p.locator('html').getAttribute('data-theme'),'light');
 await p.locator('#accept-import').click();
 assert.deepEqual(await saved(),expected);
 assert.equal(await p.locator('html').getAttribute('data-theme'),'dark');
 assert.equal(await p.locator('.wallpaper').evaluate(n=>n.style.backgroundImage),img);
 for(const bad of [{...theme,version:8},{...theme,kind:'unrecognized'},{...theme,palette:'other'},{...theme,blur:'1'}, {...theme,transparency:80.5}]){
  await choose(bad);
  await p.waitForFunction(()=>document.getElementById('file-status').textContent.includes('保留'),null,{timeout:1500});
  assert.deepEqual(await saved(),expected);
 }
 await p.locator('#guest-preview').click();
 assert.match(await visibleText(p),/状态未公开/);
 assert.doesNotMatch(await visibleText(p),/Windows|随身示例|示例一|示例二/);
});
