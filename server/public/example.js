'use strict';

// A local copy is always a demo, even after opting in to the live API.
const demo = document.documentElement.dataset.source !== 'live' || location.protocol !== 'https:';
const byId = id => document.getElementById(id);
const action = byId('action');
const minute = 60000, day = 1440 * minute;
const clock = new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',hourCycle:'h23',
  hour:'2-digit',minute:'2-digit'});
const calendar = new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',
  year:'numeric',month:'2-digit',day:'2-digit'});

function example(index) {
  // Offsets, in minutes, from an invented 19:40 snapshot.
  const asOf = Date.UTC(2025,0,2,11,40);
  const ago = n => asOf - n*minute;
  function device(online,name,periods) {
    const sessions = periods.map(([a,b]) => [ago(a),ago(b)]);
    const lastSeen = online ? asOf-25000 : sessions.at(-1)[1];
    return {online,app:online ? name : null,trackedFrom:asOf-day,lastSeen,
      expiresAt:online ? asOf+2*minute : null,appUntil:online ? asOf+minute : null,sessions};
  }
  const pc = index===0 || index===2 || index===4, phone = index===1 || index===2 || index===4;
  const data={asOf,devices:{
    windows:device(pc,'Visual Studio Code',[[1430,1335],[1255,1185],[601,463],[379,220],[165,pc?0:58]]),
    android:device(phone,'音乐',[[1440,1360],[1280,1154],[736,627],[568,515],[480,354],[279,233],[144,phone?0:47]])
  }};
  if(index===4) {
    const powerUntil=asOf+minute;
    Object.assign(data.devices.windows,{powerUntil,power:{percent:null,state:'ac'}});
    Object.assign(data.devices.android,{powerUntil,power:{percent:82,state:'charging'},headset:{percent:63}});
    data.devices.laptop={...device(false,null,[[930,792],[505,430],[187,95]]),name:'随身笔记本',platform:'windows'};
    data.devices.spare={...device(true,'微信',[[1010,900],[333,291],[88,0]]),name:'备用手机',
      platform:'android',powerUntil,power:{percent:16,state:'battery'},headset:{percent:null}};
  }
  return data;
}

function node(tag,cls,text) {
  const element=document.createElement(tag);
  if(cls) element.className=cls;
  if(text!==undefined) element.textContent=text;
  return element;
}
function timeLabel(t,now) {
  if(!t) return '暂无记录';
  const date=calendar.format(t);
  const prefix = date===calendar.format(now) ? '今天' : date===calendar.format(now-day) ? '昨天' : date;
  return prefix+' '+clock.format(t);
}
function duration(ms) {
  const m=Math.floor(ms/minute);
  if(ms>0 && m===0) return '不足 1 分钟';
  return (m>=60 ? Math.floor(m/60)+' 小时 ' : '')+(m%60)+' 分钟';
}
function timeline(d,now) {
  const track=node('div','track');
  track.setAttribute('aria-hidden','true');
  const pct=t=>Math.max(0,Math.min(100,(t-now+day)/day*100));
  function segment(a,b,style) {
    const bar=node('span',style);
    bar.style.left=pct(a)+'%';
    bar.style.width=(pct(b)-pct(a))+'%';
    track.append(bar);
  }
  segment(now-day,d.trackedFrom??now,'unknown');
  for(const [a,b] of d.sessions) segment(a,b);
  const axis=node('div','axis');
  for(let i=4;i>=0;i--)axis.append(node('span','',i ? clock.format(now-day*i/4) : '现在'));
  return [track,axis];
}

const icons = {
  windows:'<rect x="2" y="3" width="20" height="14" rx="2"/><path d="M12 17v4m-5 0h10"/>',
  android:'<rect x="6" y="2" width="12" height="20" rx="2.5"/><path d="M11 18.5h2"/>'
};
function powerText(d,now) {
  if(!(d.powerUntil>now)) return '';
  const parts=[];
  const percent=x=>Number.isInteger(x) && x>=0 && x<=100;
  const states={full:'已充满',charging:'充电中',plugged:'已接电源',battery:'电池供电',unknown:''};
  if(d.power?.state==='ac') parts.push('外接电源');
  else if(percent(d.power?.percent) && Object.hasOwn(states,d.power.state))
    parts.push(('电量 '+d.power.percent+'% '+states[d.power.state]).trim());
  if(d.headset?.percent===null) parts.push('耳机已连接');
  else if(percent(d.headset?.percent)) parts.push('耳机 '+d.headset.percent+'%');
  const detail=d.details||{};
  const seconds=n=>Number.isInteger(n) && n>=0 && n<=999999999;
  if(seconds(detail.uptime))parts.push('开机 '+duration(detail.uptime*1000));
  const screens={on:'亮屏',off:'熄屏',dim:'屏幕调暗'};
  if(Object.hasOwn(screens,detail.screen))parts.push(screens[detail.screen]);
  if(typeof detail.locked==='boolean')parts.push(detail.locked?'已锁屏':'未锁屏');
  if(seconds(detail.idle))parts.push('空闲 '+duration(detail.idle*1000));
  if(detail.charge==='ac')parts.push('外接电源');
  else if(Object.hasOwn(states,detail.charge) && states[detail.charge])parts.push(states[detail.charge]);
  if(detail.fast===true)parts.push('快充（估算）');
  if(detail.low===true)parts.push('低电量');
  for(const [key,name] of [['left','左耳'],['right','右耳'],['case','充电盒']])
    if(percent(detail[key]))parts.push(name+' '+detail[key]+'%');
  return parts.join('  ·  ');
}
function card(id,d,now) {
  const platform=d.platform||id;
  const name=d.name || (platform==='windows'?'Windows 电脑':'Android 手机');
  const on=d.online && (d.expiresAt==null || d.expiresAt>now);
  const entry=node('article',on?'online':'');
  entry.id=['windows','android'].includes(id)?id:'device-'+id;
  entry.setAttribute('aria-label',name);
  const top=node('div','top');
  const identity=node('div','identity');
  // Only these fixed icons use markup. Service fields are plain text.
  identity.innerHTML='<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round">'+icons[platform]+'</svg>';
  const text=node('div');
  const power=on ? powerText(d,now) : '';
  const away=on && d.details?.away===true && d.powerUntil>now;
  const app=away?'设备仍在线':on && !d.details?.away && !d.details?.locked && d.details?.screen!=='off' && d.app && d.appUntil>now ? (d.app.startsWith('正在')?'':'正在使用 ')+d.app :
    on ? (power?'未分享应用名':'仅显示在线状态') : d.lastSeen ? '当前未连接' : '还没有收到设备上报';
  text.append(node('h2','',name),node('p','',app));
  identity.append(text);
  top.append(identity,node('span','stat',away?'暂离':on?'在线':'离线'));
  const bottom=node('div','bottom');
  const sync=Number.isSafeInteger(d.lastSync) && d.lastSync>0;
  bottom.append(node('span','',sync?'最后同步  '+timeLabel(d.lastSync,now):
    on && !d.lastSeen?'当前在线':'最后在线  '+timeLabel(d.lastSeen,now)));
  const total=d.sessions.reduce((sum,[a,b])=>sum+b-a,0);
  if(d.sessions.length) {
    const details=node('details');
    details.open=!!byId(entry.id)?.querySelector('details')?.open;
    const summary=node('summary','','在线 '+duration(total));
    summary.title='查看在线时段';
    details.append(summary);
    for(const [a,b] of [...d.sessions].reverse()){
      const item=node('div','period');
      item.append(node('span','',timeLabel(a,now)+' – '+(calendar.format(a)===calendar.format(b)?clock.format(b):timeLabel(b,now))),
        node('span','',duration(b-a)));
      details.append(item);
    }
    bottom.append(details);
  } else bottom.append(node('span','',d.trackedFrom?'暂无在线时段':'暂无记录'));
  entry.append(top);
  if(power) entry.append(node('p','reading',power));
  entry.append(...timeline(d,now),bottom);
  return entry;
}

let expiry,refresh,request,scenario=0;
function render(data,now=data.asOf) {
  clearTimeout(expiry);
  const focused=document.activeElement?.closest('article')?.id;
  const cards=Object.entries(data.devices).map(([id,device])=>card(id,device,now));
  const online=cards.filter(c=>c.classList.contains('online')).length;
  byId('devices').replaceChildren(...cards);
  if(focused) byId(focused)?.querySelector('summary')?.focus({preventScroll:true});
  byId('summary').textContent=online+' / '+cards.length+' 台在线  ·  '+(demo?'示例时间 ':'更新于 ')+clock.format(data.asOf);
  const list=Object.values(data.devices);
  byId('unknown').hidden=!list.some(d=>!d.trackedFrom || d.trackedFrom>data.asOf-day);
  if(!demo) {
    const next=Math.min(...list.flatMap(d=>[d.appUntil,d.powerUntil,d.expiresAt]).filter(t=>t>now));
    if(Number.isFinite(next)) expiry=setTimeout(()=>render(data,next),next-now);
  }
}
function unavailable() {
  clearTimeout(expiry);
  byId('devices').replaceChildren();
  byId('summary').textContent='状态未知，请稍后刷新';
  byId('unknown').hidden=true;
}
async function load() {
  clearTimeout(refresh);
  request?.abort();
  const current=request=new AbortController();
  action.disabled=true;
  const timeout=setTimeout(()=>current.abort(),8000);
  try {
    const response=await fetch('/v1/devices',{credentials:'omit',cache:'no-store',
      redirect:'error',referrerPolicy:'no-referrer',signal:current.signal});
    if(!response.ok) throw Error('Unavailable');
    const data=await response.json();
    const devices=Object.entries(data?.devices||{});
    if(!Number.isSafeInteger(data?.asOf) || !devices.length || devices.length>32 ||
       !devices.every(([id,d])=>/^[a-z][a-z0-9_-]{0,31}$/.test(id) && ['android','windows'].includes(d.platform||id) &&
       typeof d.online==='boolean' && Array.isArray(d.sessions)))
      throw Error('Invalid status');
    if(request===current) render(data);
  } catch {
    if(request===current) unavailable();
  } finally {
    clearTimeout(timeout);
    if(request===current){
      action.disabled=false;
      if(!document.hidden)refresh=setTimeout(load,30000);
    }
  }
}

action.hidden=false;
if(demo) {
  document.documentElement.dataset.source='demo';
  byId('source').textContent='模拟数据';
  action.textContent='切换示例';
  action.onclick=()=>{scenario=(scenario+1)%5;render(example(scenario));};
  render(example(0));
} else {
  byId('source').textContent='实时状态';
  action.textContent='刷新';
  action.onclick=load;
  document.addEventListener('visibilitychange',()=>{
    if(document.hidden) {
      clearTimeout(refresh);
      request?.abort();
      request=null;
      unavailable();
    } else load();
  });
  load();
}
