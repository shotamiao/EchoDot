import { timingSafeEqual } from 'node:crypto';

import { readCommand, safeLabel, snapshot, writeCommand } from './history.js';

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
    const raw = await redis(readCommand(detailed), env);
    return Response.json(snapshot(raw, Date.now(), detailed), {headers});
  } catch {
    return empty(503, headers);
  }
}

export const status = (request, env = process.env) => query(request, env, false);
export const details = (request, env = process.env) => query(request, env, true);

// An empty heartbeat reports presence only. The optional input is a
// UTF-8 application label. No device names, timestamps or activity descriptions.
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
  const windows = env.WINDOWS_TOKEN?.trim();
  const android = env.ANDROID_TOKEN?.trim();
  const valid = value => typeof value === 'string' && /^[A-Za-z0-9_-]{24}$/.test(value);
  if (!valid(windows) || !valid(android) || windows === android) return empty(503);
  const bearer = request.headers.get('authorization')?.match(/^Bearer ([A-Za-z0-9_-]{24})$/i);
  if (!bearer) return empty(401);
  const input = Buffer.from(bearer[1]);
  const isWindows = timingSafeEqual(input, Buffer.from(windows));
  const isAndroid = timingSafeEqual(input, Buffer.from(android));
  if (!isWindows && !isAndroid) return empty(401);
  const device = isWindows ? 'windows' : 'android';
  const online = action === 'heartbeat';
  let app;
  try {
    app = await labelFrom(request);
    if (!online && app) return empty(400);
  } catch {
    return empty(400);
  }
  try {
    const result = await redis(writeCommand(device, online, app, Date.now()), env);
    return empty(result === 1 || result === 0 ? 204 : 503);
  } catch {
    return empty(503);
  }
}
