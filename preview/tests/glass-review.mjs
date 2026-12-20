import {launch} from './browser.mjs';
import {fileURLToPath} from 'node:url';
const file=new URL('../index.html',import.meta.url);
const browser=await launch();
try{
 const p=await browser.newPage({viewport:{width:1280,height:900},offline:true,hasTouch:true,serviceWorkers:'block',reducedMotion:'reduce'});
 const errors=[];
 p.on('pageerror',e=>errors.push(e.message));
 p.on('console',msg=>{if(msg.type()==='error')errors.push(msg.text())});
 await p.goto(file.href);
 for(const [w,h,dark,scene,what=''] of [
  [390,915,false,'windows'],[320,870,true,'fresh'],[430,960,true,'both'],[768,1024,false,'both'],
  [768,768,false,'windows','square'],[561,880,false,'both','narrow'],[620,768,true,'both','narrow'],
  [1024,768,false,'windows'],[1366,768,false,'windows'],[1552,970,true,'both'],
  [1280,900,false,'windows','panel'],[390,844,false,'windows','panel'],
  [1280,900,false,'both','scroll'],[390,844,true,'fresh','scroll'],[390,844,false,'windows','scroll'],
  [390,844,true,'error'],[720,900,true,'android'],[390,844,false,'both','user'],
  [1400,880,false,'offline'],[1490,931,true,'offline'],
  [1280,900,false,'windows','clear'],[1280,900,true,'both','clear'],
  [320,820,false,'fresh','clear'],[430,900,true,'windows','user'],[1366,768,false,'windows','user'],
  [390,940,false,'android','black'],[390,940,true,'android','white'],
  [1440,900,false,'windows','sharp'],[1440,900,true,'both','sharp'],
  [390,915,false,'windows','sharp'],[390,915,true,'both','sharp'],
  [360,890,false,'both','sharp-black'],[360,890,true,'both','sharp-white'],
 ]) {
  const name='glass-'+w+(dark?'-dark':'')+(what?'-'+what:'');
  if(process.env.FILTER && !new RegExp(process.env.FILTER).test(name))continue;
  await p.setViewportSize({width:w,height:h});
  await p.evaluate(()=>window.scrollTo(0,0));
  if(await p.locator('dialog').isVisible())await p.keyboard.press('Escape');
  await p.selectOption('#scene',scene);
  if(dark!==(await p.locator('html').getAttribute('data-theme')==='dark'))await p.locator('#theme').click();
  await p.mouse.move(2,2);
  if(what==='panel')await p.locator('#customize').click();
  if(what==='scroll'){
   await p.locator('#expand').click();
   await p.evaluate(()=>window.scrollTo(0,document.documentElement.scrollHeight));
  }
  if(what==='user'){
   await p.locator('#customize').click();
   await p.locator('#wallpaper-file').setInputFiles(fileURLToPath(new URL(dark?'src/afternoon.webp':'src/night.webp',file)));
   await p.waitForFunction(()=>document.querySelector('.wallpaper').classList.contains('custom'));
   await p.locator('#done').click();
  }
  if(what.endsWith('black')||what.endsWith('white')){
   await p.locator('#customize').click();
   const str=await p.evaluate(color=>{
     const c=document.createElement('canvas'),ctx=c.getContext('2d');
     c.width=c.height=8;
     ctx.fillStyle=color;ctx.fillRect(0,0,8,8);return c.toDataURL().split(',')[1]
   },what.split('-').at(-1));
   await p.locator('#wallpaper-file').setInputFiles({name:'qa.png',mimeType:'image/png',buffer:Buffer.from(str,'base64')});
   await p.waitForFunction(()=>document.querySelector('.wallpaper').classList.contains('custom'));
   await p.locator('#done').click();
  }
  if(what==='clear'||what.startsWith('sharp')){
   await p.locator('#customize').click();
   await p.locator('#transparency').press('End');
   if(what.startsWith('sharp'))await p.locator('#frost').press('Home');
   await p.locator('#done').click();
  }
  await p.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));

  const boxes=await p.evaluate(()=>{
    const dialog=!!document.querySelector('dialog[open]');
    const data=[];
    for(const el of document.querySelectorAll(dialog?'dialog *':'.sheet *')){
      if(el.closest('.sr-only'))continue;
      const color=getComputedStyle(el).color;
      const c=color.match(/[\d.]+/g)?.map(Number);
      if(!c||getComputedStyle(el).visibility==='hidden')continue;
      for(const text of el.childNodes){
        if(text.nodeType!==3||!text.nodeValue.trim())continue;
        const r=document.createRange();
        r.selectNodeContents(text);
        for(const b of r.getClientRects()){
          if(b.top<0||b.bottom>innerHeight||b.width<=1||b.height<=1)continue;
          data.push({x:b.x,y:b.y,w:b.width,h:b.height,t:text.nodeValue.trim(),c});
        }
      }
    }
    return data;
  });
  const ss=await p.screenshot({style:'* { -webkit-text-fill-color:transparent!important; text-shadow:none!important; }'});
  const report=await p.evaluate(async ({url,boxes})=>{
   const image=new Image();
   image.src=url;
   await image.decode();
   const cv=document.createElement('canvas');cv.width=image.width;cv.height=image.height;
   const ctx=cv.getContext('2d',{willReadFrequently:true});
   ctx.drawImage(image,0,0);
   const L=c=>c.slice(0,3).map(n=>n/255).map(f=>f<=.04045?f/12.92:Math.pow((f+.055)/1.055,2.4))
      .reduce((a,b,i)=>a+b*[.2126,.7152,.0722][i],0);
   function ratio(a,b){return (Math.max(L(a),L(b))+.05)/(Math.min(L(a),L(b))+.05)}
   for(const b of boxes){
    b.min=100;
    for(const dx of [.1,.3,.5,.7,.9]){
     for(const dy of [.25,.55,.8]){
      const bg=Array.from(ctx.getImageData(b.x+b.w*dx,b.y+b.h*dy,1,1).data);
      b.min=Math.min(b.min,ratio(b.c,bg));
     }
    }
   }
   const worst=boxes.sort((a,b)=>a.min-b.min);
   return {min:+worst[0]?.min.toFixed(1),issues:worst.filter(b=>b.min<4.5).slice(0,7).map(b=>b.t+' '+b.min.toFixed(1)),scroll:document.body.scrollWidth>innerWidth};
  },{url:'data:image/png;base64,'+ss.toString('base64'),boxes});
  console.log(name,JSON.stringify(report));
  if (!report.min || report.issues.length || report.scroll) errors.push(name+' did not pass the glass review');
  if(['user','clear','black','white'].includes(what)||what.startsWith('sharp')){
   await p.locator('#customize').click();
   await p.locator('#defaults').click();
   await p.locator('#done').click();
  }
 }
 console.log('errors:',errors.length);
 if(errors.length)throw new Error(errors.join(' / '));
}finally{await browser.close()}
