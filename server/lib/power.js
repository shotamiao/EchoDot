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

export function powerReport(headers,device,active,now) {
  const power=headers.get('x-echodot-power');
  const headset=headers.get('x-echodot-headset');
  if (power===null && headset===null) return '';
  if (!active) throw Error('Unexpected offline report');
  parsePower(power,device.platform);
  parseHeadset(headset);
  const a=device.sharePower ? power : null;
  const b=device.shareHeadset ? headset : null;
  return a || b ? [now,a,b].join('|') : '';
}

export function livePower(record,device,last,expires,now) {
  const empty={power:null,headset:null,powerUntil:null};
  const powerUntil=Math.min(last+POWER_TTL*1000,expires);
  if (now>=powerUntil || typeof record!=='string' || record.length>64) return empty;
  const parts=record.split('|');
  if (parts.length!==3 || parts[0]!==String(last)) return empty;
  try {
    const power=device.sharePower!==false ? parsePower(parts[1]||null,device.platform) : null;
    const headset=device.shareHeadset!==false ? parseHeadset(parts[2]||null) : null;
    return power || headset ? {power,headset,powerUntil} : empty;
  } catch {
    // Don't let an unreadable optional field disable core presence reporting.
    return empty;
  }
}
