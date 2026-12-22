import {detailNames} from './devices.js';

// Compact, optional headers keep the older empty/plain text body compatible.
// A missing header clears that field on the next successful heartbeat.
export const POWER_TTL = 420;
const percent=/^(?:100|[1-9]?[0-9])$/;

function parsePower(value,platform) {
  if (value==null) return null;
  if (platform==='windows' && value==='ac') return {percent:null,state:'ac'};
  const parts=value.split(';');
  const [level,state]=parts;
  if (parts.length!==2 || !percent.test(level) ||
      !['battery','charging','plugged','full','unknown'].includes(state) ||
      (state==='full' && level!=='100')) throw Error('Invalid power report');
  return {percent:Number(level),state};
}

function parseHeadset(value) {
  if (value==null) return null;
  if (value==='connected') return {percent:null};
  if (!percent.test(value)) throw Error('Invalid headset report');
  return {percent:Number(value)};
}

function denied(device,field) {
  return device.hideDetails?.includes(field) ||
    (device.shareHeadset===false && ['left','right','case'].includes(field));
}

function parseDetails(value,device,active,stored=false) {
  if(value.length>220)throw Error('Oversized details');
  const [version,...pairs]=value.split(';');
  if(version!=='v4')throw Error('Unsupported report');
  const seen=new Set(), details={};
  let suppressApp=false;
  for(const pair of pairs) {
    const parts=pair.split('='),[key,raw]=parts;
    if(parts.length!==2 || (!detailNames.includes(key) && !(stored && key==='away')) || seen.has(key) ||
       (!active && key!=='sync'))throw Error('Invalid field');
    seen.add(key);
    let data;
    switch(key) {
      case 'uptime':case 'idle':
        if(!/^(0|[1-9][0-9]{0,8})$/.test(raw) || (key==='idle' && device.platform!=='windows'))throw Error('Duration');
        data=Number(raw);break;
      case 'screen':
        if(!['on','off','dim'].includes(raw))throw Error('Display');
        data=raw;break;
      case 'locked':
        if(!['1','0'].includes(raw))throw Error('Lock');
        data=raw==='1';break;
      case 'charge':
        if(!['battery','charging','full','plugged','ac'].includes(raw) ||
            (raw==='ac' && device.platform!=='windows'))throw Error('Charge');
        data=raw;break;
      case 'left':case 'right':case 'case':
        if(!percent.test(raw))throw Error('Battery');
        data=Number(raw);break;
      default:
        if(raw!=='1')throw Error('Flag');
        data=true;
    }
    if((key==='locked' && data) || (key==='screen' && data==='off'))suppressApp=true;
    if(!denied(device,key))details[key]=data;
  }
  return {fields:details,suppressApp};
}

export function reportDetails(headers,device,active) {
  const input=headers.get('x-echodot-details');
  if(input===null)return {wire:'',sync:0};
  const {fields,suppressApp}=parseDetails(input,device,active);
  const sync=fields.sync ? 1:2;
  delete fields.sync;
  const wire=Object.entries(fields).map(([k,v])=>k+'='+(typeof v==='boolean'?Number(v):v)).join(';');
  return {wire,sync,suppressApp};
}

export function powerReport(headers,device,active,now,extra=reportDetails(headers,device,active)) {
  const power=headers.get('x-echodot-power');
  const headset=headers.get('x-echodot-headset');
  if (power===null && headset===null && !extra.wire) return '';
  if (!active) throw Error('Unexpected offline report');
  parsePower(power,device.platform);
  parseHeadset(headset);
  let a=device.sharePower!==false ? power : null;
  // A v0.4 percentage is independent of its charging-state switch.
  if(a && (extra.sync || denied(device,'charge')))a=a==='ac'?null:a.split(';')[0]+';unknown';
  const b=device.shareHeadset!==false ? headset : null;
  if(extra.wire)return [now,a,b,'v4;'+extra.wire].join('|');
  return a || b ? [now,a,b].join('|') : '';
}

export function livePower(record,device,last,expires,now) {
  const empty={power:null,headset:null,details:null,powerUntil:null};
  const powerUntil=Math.min(last+POWER_TTL*1000,expires);
  if (now>=powerUntil || typeof record!=='string' || record.length>300) return empty;
  const parts=record.split('|');
  if (![3,4].includes(parts.length) || parts[0]!==String(last)) return empty;
  try {
    let power=device.sharePower!==false ? parsePower(parts[1]||null,device.platform) : null;
    if(power && denied(device,'charge'))power=power.state==='ac'?null:{...power,state:'unknown'};
    const fields=parts[3]?parseDetails(parts[3],device,true,true).fields:{};
    delete fields.sync;
    const details=Object.keys(fields).length?fields:null;
    const headset=device.shareHeadset!==false ? parseHeadset(parts[2]||null) : null;
    return power || headset || details ? {power,headset,details,powerUntil} : empty;
  } catch {
    // Don't let an unreadable optional field disable core presence reporting.
    return empty;
  }
}
