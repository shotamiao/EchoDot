import {peerKey} from './peers.js';
import {recordStats,statsKeys} from './statistics.js';
import {defaults} from './devices.js';
import {livePower, POWER_TTL} from './power.js';

// All times are assigned by the service in epoch milliseconds. The public
// timeline contains connection ranges only. No application names enter it.
export const DAY = 86400000;
export const APP_TTL = 105;
export const ttl = { windows: 150000, android: 900000 };
export const platforms = Object.keys(ttl);

export const keys = name => ['state', 'ranges', 'app', 'power'].map(part => 'echodot:v2:' + name + ':' + part);
export const legacy = name => 'echodot:v1:' + name;

// One atomic transition per device. State keeps the six legacy fields
// trackedFrom,lastSeen,sessionStart,expiresAt,revision,hasApp and an optional
// sync visibility flag (0 legacy, 1 share, 2 private).
// Closed intervals have their own 24h expiry. A normal heartbeat doesn't
// touch them. Only the separate short-lived application key gets a label.
export const transition = [
  "local reading, t, lease, app, appTTL, day = ARGV[1], tonumber(ARGV[2]), tonumber(ARGV[3]), ARGV[4], tonumber(ARGV[5]), tonumber(ARGV[6])",
  "local raw = redis.call('GET', KEYS[1])",
  "local first, last, started, expires, revision, shared = t, 0, 0, 0, 0, 0",
  "if raw then",
  "  local fields = {}",
  "  for n in string.gmatch(raw, '%d+') do fields[#fields+1] = tonumber(n) end",
  "  if #fields ~= 6 and #fields ~= 7 then return redis.error_reply('Invalid device state') end",
  "  first, last, started, expires, revision, shared = unpack(fields)",
  "  if t < revision then return 0 end",
  "elseif lease == 0 then",
  "  redis.call('DEL', KEYS[4], KEYS[3], KEYS[5], KEYS[8])",
  "  return 1",
  "end",
  recordStats,
  "local cutoff = t - day",
  "if started > 0 and (lease == 0 or t >= expires) then",
  "  local finish = math.min(t, expires)",
  "  if finish > cutoff then",
  "    local prior = redis.call('GET', KEYS[2]) or ''",
  "    local segments = {}",
  "    for a,b in string.gmatch(prior, '(%d+),(%d+);') do",
  "      if tonumber(b) > cutoff then",
  "        segments[#segments+1] = math.max(cutoff,tonumber(a))..','..b..';'",
  "      end",
  "    end",
  "    if finish > started then",
  "      segments[#segments+1] = math.max(cutoff,started)..','..finish..';'",
  "    end",
  "    if #segments > 1440 then",
  "      first = math.max(first,tonumber(string.match(segments[#segments-1440],',(%d+);')))",
  "      for i=1,#segments-1440 do segments[i]='' end",
  "    end",
  "    redis.call('SET', KEYS[2], table.concat(segments), 'EX', day/1000)",
  "  end",
  "  if t <= expires then last=t end",
  "  started, expires = 0, 0",
  "end",
  "if lease > 0 then",
  "  if started == 0 then started=t end",
  "  last, expires = t, t+lease",
  "end",
  "if app ~= '' and lease > 0 then",
  "  redis.call('SET', KEYS[3], app, 'EX', appTTL)",
  "  shared = 1",
  "elseif shared == 1 then",
  "  redis.call('DEL', KEYS[3])",
  "  shared = 0",
  "end",
  "if reading ~= '' and lease > 0 then",
  "  redis.call('SET', KEYS[5], reading, 'EX', math.min(lease/1000, "+POWER_TTL+"))",
  "else",
  "  redis.call('DEL', KEYS[5])",
  "end",
  "if lease > 0 and ARGV[9] and ARGV[9] ~= '' then",
  "  redis.call('SET',KEYS[8],ARGV[2]..'|'..ARGV[9],'EX',math.min(420,lease/1000))",
  "else redis.call('DEL',KEYS[8]) end",
  "local nextState = table.concat({math.max(first,cutoff),last,math.max(started,0),expires,t,shared,tonumber(ARGV[7]) or 0}, ',')",
  "redis.call('SET', KEYS[1], nextState)",
  "return 1"
].join('\n');

export function writeCommand(device, active, app, now, platform=device, reading='', options={}) {
  const [state,ranges,label,power]=keys(device);
  return ['EVAL', transition, 8, state,ranges,label,legacy(device),power,...statsKeys(device),peerKey(device),active ? reading : '',
    now, active ? ttl[platform] : 0, active ? app : '', APP_TTL, DAY,options.sync??0,options.statistics?30*DAY:0,...(active&&options.peer?[options.peer]:[])];
}

export function readCommand(detailed, roster=defaults) {
  const wanted = roster.flatMap(({id:name}) => {
    const fields = keys(name);
    return [legacy(name), fields[0], ...(detailed ? fields.slice(1) : [])];
  });
  return ['MGET', ...wanted];
}

// Keep the transmitted value a single, short application label. In particular
// don't accept paths, URLs, JSON, HTML, line breaks, or window-title separators.
export function safeLabel(s) {
  return typeof s === 'string' && /^[\p{L}\p{N}][\p{L}\p{M}\p{N} ._+#&()（）!·™®-]{0,47}$/u.test(s)
    && !/(?:\s[-–—|]\s|www\.|\.exe$|\.apk$|\.html?$|\.pdf$|[\w-]+\.(?:com|net|org|cn|io|online|dev)\b)/i.test(s);
}

function decode(values, now, detailed, device) {
  const [v1, state, history, label, reading] = values;
  if (v1 !== null && v1 !== 1 && v1 !== '1') throw Error('Unexpected legacy status');
  if (state === null) {
    return {online:v1 !== null, app:null, lastSeen:null, trackedFrom:null, sessions:[],
      expiresAt:null,appUntil:null,power:null,headset:null,details:null,lastSync:null,powerUntil:null};
  }
  if (typeof state !== 'string' || !/^\d+(,\d+){4},[01](?:,[012])?$/.test(state)) throw Error('Unexpected state');
  const [first, last, started, expires, updated, shared, sync=0] = state.split(',').map(Number);
  if (!first || !last || !updated || last > updated || started > last ||
      Boolean(started) !== Boolean(expires) || (started && expires < last) ||
      ![first,last,started,expires,updated].every(Number.isSafeInteger)) throw Error('Invalid state');
  const online = expires > now;
  if (!detailed) return {online};
  const cutoff = now - DAY;
  const sessions = [];
  const add = (start,end) => {
    const a=Math.max(start,cutoff), b=Math.min(end,now);
    if (a>=b) return;
    const last = sessions.at(-1);
    if (last && a<=last[1]) last[1]=Math.max(last[1],b);
    else sessions.push([a,b]);
  };
  if (history !== null && typeof history !== 'string') throw Error('Invalid ranges');
  for (const item of (history || '').split(';')) {
    if (!item) continue;
    if (!/^\d+,\d+$/.test(item)) throw Error('Invalid range');
    const [start,end] = item.split(',').map(Number);
    if (start >= end || !Number.isSafeInteger(end)) throw Error('Invalid interval');
    add(start,end);
  }
  if (started) add(started,expires);
  const deniedSync=device.hideDetails?.includes('sync');
  const privateSync=sync===2 || deniedSync;
  const shareSync=sync===1 && !deniedSync;
  // A browser refreshes after 30s. With sync sharing off it only needs a
  // short validity window, not three exact copies of the heartbeat + TTL.
  // End optional readings conservatively. Presence itself is authoritative
  // at 'asOf' and may remain displayed up to 5s until the next check.
  function validUntil(t,presence=false) {
    if(!privateSync)return t;
    const bucket=presence?Math.ceil(t/5000):Math.floor(t/5000);
    return Math.min(now+45000,bucket*5000);
  }
  const live=livePower(reading,device,last,expires,now);
  const noApp=device.hideDetails?.includes('app') || live.details?.away || live.details?.locked || live.details?.screen==='off';
  if(live.powerUntil!=null) {
    live.powerUntil=validUntil(live.powerUntil);
    if(live.powerUntil<=now)live.power=live.headset=live.details=live.powerUntil=null;
  }
  const until=validUntil(Math.min(expires,last+APP_TTL*1000));
  const app=online && !noApp && shared && now<until && safeLabel(label)?label:null;
  const lastSeen=online && (sync || deniedSync)?null:last;
  return {online,app,lastSeen,lastSync:shareSync?updated:null,
    trackedFrom:Math.max(cutoff,first),sessions,
    expiresAt:online?validUntil(expires,true):null,appUntil:app?until:null,...live};
}

export function snapshot(raw, now, detailed, roster=defaults) {
  const width = detailed ? 5 : 2;
  if (!Array.isArray(raw) || raw.length !== roster.length*width) throw Error('Wrong storage response');
  const devices = {};
  roster.forEach((entry, i) => {
    const {id,platform,name}=entry;
    const info=decode(raw.slice(i*width,(i+1)*width),now,detailed,entry);
    devices[id]={platform,name,...info};
  });
  const online = Object.values(devices).some(d=>d.online);
  return detailed ? {online, asOf:now, devices} : {online};
}
