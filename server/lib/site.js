import {detailNames} from './devices.js';
import {snapshot} from './history.js';

export const siteKey='echodot:v9:site';
const flags=['visible','app','seen','history','power','headset','away',...detailNames];
const options={mode:['private','online','details'],scheme:['system','light','dark'],
  palette:['coast','pine','iris'],order:['default','android'],zone:['beijing','visitor','utc']};
const initial={title:'设备状态',bio:'',blocked:[],devices:{},
  ...Object.fromEntries(Object.entries(options).map(([k,v])=>[k,v[0]]))};

function check(ok){if(!ok)throw Error('Invalid site configuration');}
function exact(obj,keys){
  check(obj && typeof obj==='object' && !Array.isArray(obj) &&
    Object.keys(obj).length===keys.length && keys.every(k=>Object.hasOwn(obj,k)));
}
function plain(s,max,min=0){
  check(typeof s==='string' && s.trim()===s && s.length>=min && s.length<=max &&
    !/[\p{Cc}\p{Cf}<>]/u.test(s));
}
function validate(s){
  exact(s,Object.keys(initial));
  plain(s.title,32,1);plain(s.bio,120);
  for(const [k,v] of Object.entries(options))check(v.includes(s[k]));
  check(Array.isArray(s.blocked) && s.blocked.length<=64);
  for(const app of s.blocked)plain(app,96,1);
  check(s.devices && typeof s.devices==='object' && !Array.isArray(s.devices) && Object.keys(s.devices).length<=32);
  for(const [id,d] of Object.entries(s.devices)){
    check(/^[a-z][a-z0-9_-]{0,31}$/.test(id) && !(id in Object.prototype));
    exact(d,['alias','platform',...flags]);
    check(['windows','android'].includes(d.platform));
    plain(d.alias,24);
    for(const field of flags)check(typeof d[field]==='boolean');
  }
  return s;
}
function read(raw){
  if(raw===null)return {revision:0,settings:initial};
  const data=JSON.parse(raw);
  exact(data,['settings','revision']);
  check(Number.isSafeInteger(data.revision) && data.revision>0);
  validate(data.settings);
  return data;
}
function limits(d){
  return [...(d.hideDetails||[]),...(d.platform==='android'?['idle']:[]),
    ...(d.sharePower===false?['power']:[]),...(d.shareHeadset===false?['headset','left','right','case']:[])];
}
export function editor(raw,roster){
  const {revision,settings}=read(raw);
  const devices={},list=[];
  for(const d of roster){
    const prior=settings.devices[d.id],disabled=limits(d);
    list.push({id:d.id,name:d.name,platform:d.platform,disabled:disabled.filter(k=>flags.includes(k))});
    const entry=devices[d.id]=prior?.platform===d.platform?{...prior}:
      {alias:'',platform:d.platform,...Object.fromEntries(flags.map(k=>[k,false]))};
    for(const k of disabled)if(flags.includes(k))entry[k]=false;
  }
  return {revision,settings:{...settings,devices},list};
}
export function prepare(settings,roster,env){
  validate(settings);
  exact(settings.devices,roster.map(d=>d.id));
  const secrets=[...roster.map(d=>d.token),env.ECHODOT_STATS_TOKEN,env.ECHODOT_PEER_TOKEN,env.ECHODOT_ADMIN_HASH];
  for(const d of roster){
    const v=settings.devices[d.id];
    check(v.platform===d.platform && !limits(d).some(k=>v[k]));
  }
  const raw=JSON.stringify(settings);
  check(!secrets.some(key=>key && raw.includes(key)));
  return settings;
}
const normalize=s=>s.normalize('NFKC').toLowerCase().trim();
export function publicSnapshot(rows,now,detailed,roster,managed){
  const width=detailed?5:2;
  check(Array.isArray(rows) && rows.length===roster.length*width+1);
  const raw=rows.at(-1);
  // Honor saved restrictions even when administration is later disabled.
  if(raw===null && !managed)return snapshot(rows.slice(0,-1),now,detailed,roster);
  const {settings:s}=read(raw);
  const {title,bio,palette,scheme,order,zone}=s;
  const site={title,bio,palette,scheme,order,zone};
  const visible=[],selected=[];
  roster.forEach((device,i)=>{
    const rule=s.devices[device.id];
    if(s.mode==='private'||!rule?.visible||rule.platform!==device.platform)return;
    visible.push(device);
    selected.push(...rows.slice(i*width,(i+1)*width));
  });
  const mode=visible.length?s.mode:'private';
  const view=snapshot(selected,now,detailed,visible);
  if(!detailed)return mode==='private'?{online:null}:view;
  if(mode!=='details')return {mode,site,asOf:now,online:view.online,devices:{}};
  const blocked=new Set(s.blocked.map(normalize));
  const devices={};
  for(const [id,d] of Object.entries(view.devices)){
    const p=s.devices[id];
    const details={};
    for(const k of [...detailNames,'away']){
      if(k==='sync'||!p[k]||d.details?.[k]==null)continue;
      if(['left','right','case'].includes(k)&&!p.headset)continue;
      details[k]=d.details[k];
    }
    const app=p.app && d.app && !blocked.has(normalize(d.app))?d.app:null;
    const history=p.seen&&p.history;
    let power=p.power?d.power:null;
    if(power&&!p.charge)power=power.state==='ac'?null:{percent:power.percent,state:'unknown'};
    const headset=p.headset?d.headset:null;
    const fields=Object.keys(details).length?details:null;
    const expiry=t=>t && !p.seen ? now+30000:t;
    devices[id]={platform:d.platform,name:p.alias||d.name,online:d.online,app,seen:p.seen,history,
      lastSeen:p.seen?d.lastSeen:null,lastSync:p.sync?d.lastSync:null,
      sessions:history?d.sessions:[],trackedFrom:history?d.trackedFrom:null,
      expiresAt:expiry(d.expiresAt),appUntil:app?expiry(d.appUntil):null,
      power,headset,details:fields,powerUntil:power||headset||fields?expiry(d.powerUntil):null};
  }
  return {mode,site,asOf:now,online:view.online,devices};
}
