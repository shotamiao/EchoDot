import { timingSafeEqual } from 'node:crypto';

import {batteryReply,peerKey,peerEnabled,privateReport,peerView} from './peers.js';
import {publicSnapshot,siteKey} from './site.js';
import { registry } from './devices.js';
import { aggregate,statsEnabled,statsRead } from './statistics.js';
import { powerReport, reportDetails } from './power.js';
import { readCommand, safeLabel, writeCommand } from './history.js';

const noStore = { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' };
const publicRead = { ...noStore, 'Access-Control-Allow-Origin': '*' };
const empty = (code, headers = noStore) => new Response(null, { status: code, headers });

export async function redis(command, env) {
  const url = new URL((env.KV_REST_API_URL || env.UPSTASH_REDIS_REST_URL || '').trim());
  const token = (env.KV_REST_API_TOKEN || env.UPSTASH_REDIS_REST_TOKEN || '').trim();
  if (!token || url.protocol !== 'https:' || !url.hostname.endsWith('.upstash.io') ||
      url.username || url.password || url.port || url.pathname !== '/' || url.search || url.hash) {
    throw new Error('Invalid storage configuration');
  }
  const response = await fetch(url, {
    method: 'POST', redirect: 'error', cache: 'no-store',
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    body: JSON.stringify(command), signal: AbortSignal.timeout(5000)
  });
  if (!response.ok) throw new Error('Storage unavailable');
  const data = await response.json();
  if (!data || data.error || !Object.hasOwn(data, 'result')) throw new Error('Storage error');
  return data.result;
}

const deviceHeaders = { ...noStore, 'Cross-Origin-Resource-Policy': 'same-origin' };

async function query(request, env, detailed) {
  const headers = detailed ? deviceHeaders : publicRead;
  if (request.method !== 'GET') return empty(405, { ...headers, Allow: 'GET' });
  try {
    const devices = registry(env);
    const raw = await redis([...readCommand(detailed,devices),siteKey], env);
    return Response.json(publicSnapshot(raw,Date.now(),detailed,devices,env.ECHODOT_ADMIN_HASH!==undefined), {headers});
  } catch {
    return empty(503, headers);
  }
}

export const status = (request, env = process.env) => query(request, env, false);
export const details = (request, env = process.env) => query(request, env, true);

// A private, read-only endpoint. Never accept a query parameter, cookie or
// device credential here. Invalid requests must not reach the backing store.
export const peers=(request,env=process.env)=>privateRead(request,env,true);
export const stats=(request,env=process.env)=>privateRead(request,env,false);
async function privateRead(request,env,peer) {
  const headers={...deviceHeaders,Vary:'Authorization'};
  if(request.method!=='GET')return empty(405,{...headers,Allow:'GET'});
  if(!(peer?peerEnabled(env):statsEnabled(env)))return empty(404,headers);
  if(new URL(request.url).search)return empty(400,headers);
  const origin=request.headers.get('origin');
  const site=request.headers.get('sec-fetch-site');
  if((site && !['same-origin','none'].includes(site)) ||
     (origin && origin!==new URL(request.url).origin))return empty(403,headers);
  const auth=request.headers.get('authorization')?.match(/^Bearer ([A-Za-z0-9_-]{43})$/i);
  if(!auth || !timingSafeEqual(Buffer.from(auth[1]),Buffer.from(peer?env.ECHODOT_PEER_TOKEN:env.ECHODOT_STATS_TOKEN)))return empty(401,headers);
  try {
    if(peer){
      const list=registry(env);
      const data=await redis(['MGET',...list.map(d=>peerKey(d.id))],env);
      return new Response(peerView(list,data,Date.now()),{headers:{...headers,'Content-Type':'text/plain; charset=utf-8'}});
    }
    const roster=registry(env).filter(d=>d.trackStats!==false);
    const raw=roster.length?await redis(statsRead(roster),env):[];
    return Response.json(aggregate(raw,Date.now(),roster),{headers});
  } catch {return empty(503,headers);}
}

// Only the UTF-8 application label may appear in the body. The separate
// power headers are independently validated, even on an empty heartbeat.
async function labelFrom(request) {
  if (!request.body) return '';
  if (Number(request.headers.get('content-length')) > 192) throw Error('Length');
  const reader = request.body.getReader();
  const bytes = new Uint8Array(192);
  let length = 0;
  try {
    for (;;) {
      const chunk = await reader.read();
      if (chunk.done) break;
      if (length + chunk.value.byteLength > bytes.length) {
        await reader.cancel();
        throw Error('Length');
      }
      bytes.set(chunk.value, length);
      length += chunk.value.byteLength;
    }
  } finally {
    reader.releaseLock();
  }
  if (!length) return '';
  if (!/^text\/plain(?:\s*;\s*charset=utf-8)?$/i.test(request.headers.get('content-type') || '')) {
    throw Error('Format');
  }
  const value = new TextDecoder('utf-8', {fatal:true}).decode(bytes.subarray(0,length)).normalize('NFC');
  if (!safeLabel(value) || value !== value.trim()) throw Error('Label');
  return value;
}

export async function update(request, action, env = process.env) {
  if (request.method !== 'POST') return empty(405, { ...noStore, Allow: 'POST' });
  if (action !== 'heartbeat' && action !== 'offline') return empty(404);
  let devices;
  try { devices=registry(env); } catch { return empty(503); }
  const bearer = request.headers.get('authorization')?.match(/^Bearer ([A-Za-z0-9_-]{24})$/i);
  if (!bearer) return empty(401);
  const input = Buffer.from(bearer[1]);
  let device;
  for (const entry of devices) {
    if (timingSafeEqual(input,Buffer.from(entry.token))) device=entry;
  }
  if (!device) return empty(401);
  const online = action === 'heartbeat';
  let app, reading, extra, peer;
  const now=Date.now();
  try {
    app = await labelFrom(request);
    if (!online && app) return empty(400);
    extra=reportDetails(request.headers,device,online);
    // Drop stale foreground text before constructing a storage command,
    // even if the operator chose to suppress the lock/display field.
    const away=request.headers.get('x-echodot-away');
    if(away!==null && (away!=='1'||!online))throw Error('Away');
    if(away && !device.hideDetails?.includes('away'))extra.wire=[extra.wire,'away=1'].filter(Boolean).join(';');
    if(away || extra.suppressApp || device.hideDetails?.includes('app'))app='';
    peer=privateReport(request.headers,device,online,env);
    reading=powerReport(request.headers,device,online,now,extra);
  } catch {
    return empty(400);
  }
  try {
    const result = await redis(writeCommand(device.id,online,app,now,device.platform,reading,{
      peer,sync:extra.sync,statistics:device.trackStats!==false && statsEnabled(env)
    }), env);
    if(result!==1 && result!==0)return empty(503);
    const key=online && request.headers.get('x-echodot-alerts');
    if(result===1 && key && /^[a-zA-Z0-9_-]{43}$/.test(key) && peerEnabled(env) &&
       timingSafeEqual(Buffer.from(key),Buffer.from(env.ECHODOT_PEER_TOKEN))){
      const others=devices.filter(d=>d.id!==device.id && !d.hideDetails?.includes('peer'));
      try{
        const data=others.length?await redis(['MGET',...others.map(d=>peerKey(d.id))],env):[];
        return empty(204,{...noStore,'X-EchoDot-Batteries':batteryReply(others,data,Date.now())});
      }catch{ /* A failed snapshot must not turn a successful heartbeat into a retry. */ }
    }
    return empty(204);
  } catch {
    return empty(503);
  }
}
