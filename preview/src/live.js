// Read-only companion to the offline editor. No credentials, client names,
// stored preferences or cross-origin endpoints belong in this build.
function createPageSource() {
  'use strict';
  const $=id=>document.getElementById(id);
  const button=$('reload');
  const ui={
    live:true,scene:'live',roster:[],snapshot:null,start,
    get time(){return this.snapshot?.asOf;},
    configure(){return {value:{zone:'beijing',seconds:true,mode:'details'},permits:()=>true};}
  };
  const scheme=matchMedia('(prefers-color-scheme: dark)');
  let chosen=null;
  function theme() {
    const dark=chosen??scheme.matches;
    document.documentElement.dataset.theme=dark?'dark':'light';
    const label=dark?'切换到浅色模式':'切换到深色模式';
    $('theme').title=label;
    $('theme').setAttribute('aria-label',label);
    $('theme').querySelector('use').setAttribute('href',dark?'#i-day':'#i-night');
  }
  scheme.addEventListener('change',theme);
  $('theme').addEventListener('click',()=>{chosen=!(chosen??scheme.matches);theme();});
  theme();

  let request,timer,expiry,draw;
  const number=n=>Number.isSafeInteger(n) && n>0;
  const valid=n=>Number.isInteger(n) && n>=0 && n<=100;
  function decode(data) {
    if (!number(data?.asOf) || !data.devices || Array.isArray(data.devices)) throw Error('Invalid response');
    const entries=Object.entries(data.devices);
    if (!entries.length || entries.length>32) throw Error('Invalid roster');
    const roster=[];
    const devices=Object.create(null);
    for (const [key,d] of entries) {
      const platform=d.platform||key;
      if (!/^[a-z][a-z0-9_-]{0,31}$/.test(key) || !['windows','android'].includes(platform) ||
          typeof d.online!=='boolean' || !Array.isArray(d.sessions) || d.sessions.length>1441 ||
          !d.sessions.every(pair=>Array.isArray(pair)&&pair.length===2&&pair.every(number)&&
            pair[0]<pair[1]&&pair[1]<=data.asOf)) throw Error('Invalid device');
      const mobile=platform==='android';
      const name=typeof d.name==='string' && d.name.length<=48 && d.name ? d.name :
        mobile?'Android 手机':'Windows 电脑';
      roster.push({key,slot:'row-'+roster.length,css:mobile?'phone':'pc',icon:mobile?'mobile':'pc',
        name,short:name,seen:true,history:true,power:true,headset:true});
      const ac=!mobile && d.power?.state==='ac' && d.power.percent===null;
      const battery=valid(d.power?.percent) && ['battery','charging','plugged','full','unknown'].includes(d.power.state);
      const phones=d.headset && (valid(d.headset.percent) || d.headset.percent===null);
      const lastSeen=number(d.lastSeen)?d.lastSeen:null;
      const expiresAt=number(d.expiresAt)?d.expiresAt:null;
      const powerUntil=number(d.powerUntil)?Math.min(expiresAt,(lastSeen??data.asOf)+420000,d.powerUntil):null;
      const appUntil=number(d.appUntil)?Math.min(expiresAt,(lastSeen??data.asOf)+105000,d.appUntil):null;
      devices[key]={online:d.online,expiresAt,lastSeen,appUntil,powerUntil,sessions:d.sessions,
        trackedFrom:number(d.trackedFrom)?d.trackedFrom:null,
        lastSync:number(d.lastSync) && d.lastSync<=data.asOf?d.lastSync:null,
        away:d.details?.away===true,details:publicFields(d.details,mobile,{}),
        power:battery||ac ? d.power:null,headset:phones?d.headset:null,
        app:!d.details?.away && typeof d.app==='string' && d.app.length<=96?d.app:null};
    }
    return {roster,devices,asOf:data.asOf};
  }
  function present(data,since) {
    clearTimeout(expiry);
    const now=data.asOf+Math.max(0,Date.now()-since);
    const devices=Object.create(null);
    let next=Infinity;
    for(const [key,source] of Object.entries(data.devices)){
      const d=devices[key]={...source};
      d.online=d.online && (d.expiresAt===null || d.expiresAt>now);
      if (!d.online || d.appUntil<=now) d.app=null;
      if (!d.online || d.powerUntil<=now) d.power=d.headset=d.details=null;
      const last=d.sessions.at(-1);
      if (source.online && d.expiresAt && last?.[1]===data.asOf) {
        d.sessions=source.sessions.slice();
        d.sessions[d.sessions.length-1]=[last[0],Math.min(d.expiresAt,now)];
      }
      for(const boundary of [d.appUntil,d.powerUntil,d.expiresAt])
        if(boundary>now)next=Math.min(next,boundary);
    }
    ui.roster=data.roster;
    ui.snapshot={devices,asOf:now};
    draw();
    if(Number.isFinite(next)) expiry=setTimeout(()=>present(data,since),Math.min(next-now,30000));
  }
  function unknown() {
    clearTimeout(expiry);
    ui.snapshot=null;
    ui.roster=[];
    draw();
  }
  async function refresh() {
    clearTimeout(timer);
    request?.abort();
    if(location.protocol!=='https:') {
      unknown();
      $('error').querySelector('p').textContent='请将此页放在 EchoDot 的 HTTPS 服务下。离线体验请使用本地预览文件。';
      return;
    }
    const controller=request=new AbortController();
    button.disabled=true;
    const timeout=setTimeout(()=>controller.abort(),8000);
    const since=Date.now();
    try {
      const response=await fetch('/v1/devices',{credentials:'omit',cache:'no-store',
        redirect:'error',referrerPolicy:'no-referrer',signal:controller.signal});
      if(!response.ok)throw Error('Offline');
      const data=decode(await response.json());
      if(request===controller)present(data,since);
    } catch {
      if(request===controller)unknown();
    } finally {
      clearTimeout(timeout);
      if (request===controller) {
        button.disabled=false;
        if (!document.hidden) timer=setTimeout(refresh,30000);
      }
    }
  }
  function start(settings,changed,render) {
    draw=render;
    $('device-section').hidden=$('timeline').hidden=true;
    $('overview').textContent='正在读取…';
    $('edit-profile').querySelector('i').hidden=true;
    button.addEventListener('click',refresh);
    $('retry').addEventListener('click',refresh);
    document.addEventListener('visibilitychange',()=>{
      if (document.hidden) {
        clearTimeout(timer);
        request?.abort();
        request=null;
        unknown();
      } else refresh();
    });
    if(!document.hidden)refresh();
  }
  return ui;
}
