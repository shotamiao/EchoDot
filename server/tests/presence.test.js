import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { status, update, details } from '../lib/presence.js';
import heartbeat from '../api/heartbeat.js';
import offline from '../api/offline.js';
import read from '../api/status.js';
import devices from '../api/devices.js';
import { DAY, readCommand, snapshot, writeCommand, safeLabel } from '../lib/history.js';

const env = {
  WINDOWS_TOKEN: randomBytes(18).toString('base64url'),
  ANDROID_TOKEN: randomBytes(18).toString('base64url'),
  KV_REST_API_URL: 'https://example.upstash.io',
  KV_REST_API_TOKEN: 'test-only'
};
const req = (token, method = 'POST') => new Request('https://unit.invalid/v1/heartbeat?device=other', {
  method, headers: token ? { Authorization: 'Bearer ' + token } : {}
});
const get = () => req(null, 'GET');


test('production entry points reject unsupported methods and unauthenticated access', async t => {
  const unused = t.mock.method(globalThis, 'fetch', () => { throw Error('unexpected network'); });
  for (const api of [heartbeat, offline]) assert.equal((await api.fetch(get())).status, 405);
  assert.equal((await read.fetch(req())).status, 405);
  assert.equal((await devices.fetch(req())).status, 405);
  for (const invalid of ['', 'test', 'x'.repeat(24), env.ANDROID_TOKEN + '_']) {
    assert.equal((await update(req(invalid), 'heartbeat', env)).status, 401);
    assert.equal((await update(req(invalid), 'offline', env)).status, 401);
  }
  for (const bad of [undefined, 'short', env.WINDOWS_TOKEN]) {
    assert.equal((await update(req(env.WINDOWS_TOKEN), 'heartbeat', {...env, ANDROID_TOKEN: bad})).status, 503);
  }
  assert.equal((await update(req(env.WINDOWS_TOKEN), 'anything', env)).status, 404);
  assert.equal(unused.mock.callCount(), 0);
});

const now=1797697100000;
const raw=(last,expires,app,shared=1)=>[null,[now-3600000,last,last-30000,expires,last,shared].join(','),null,app,null];

test('separate status, summary compatibility, TTL, and non-cached reads',async t=>{
  t.mock.method(Date,'now',()=>now);
  const actual=[...raw(now-5000,now+145000,'Firefox'),...raw(now-3000,now+897000,'微信')];
  const calls=[];
  t.mock.method(globalThis,'fetch',async(url,opt)=>{
    assert.equal(url.href,env.KV_REST_API_URL+'/');
    assert.equal(opt.redirect,'error');
    assert.equal(opt.headers.Authorization,'Bearer test-only');
    const command=JSON.parse(opt.body);
    calls.push(command);
    const result=command.length===12 ? [...actual,null] : [null,actual[1],null,actual[6],null];
    return Response.json({result});
  });
  const summary=await status(get(),env);
  assert.equal(summary.headers.get('access-control-allow-origin'),'*');
  assert.equal(summary.headers.get('cache-control'),'no-store');
  assert.deepEqual(await summary.json(),{online:true});
  const response=await details(get(),env);
  assert.equal(response.status,200);
  assert.equal(response.headers.get('access-control-allow-origin'),null);
  assert.equal(response.headers.get('cache-control'),'no-store');
  assert.equal(response.headers.get('cross-origin-resource-policy'),'same-origin');
  const {devices}=await response.json();
  assert.equal(devices.windows.app,'Firefox');
  assert.equal(devices.android.app,'微信');
  assert.equal(devices.windows.lastSeen,now-5000);
  assert.equal(devices.android.lastSeen,now-3000);
  assert.deepEqual(calls,[false,true].map(d=>[...readCommand(d),'echodot:v9:site']));
  assert(!JSON.stringify(calls[0]).includes('app'));
  const faded=snapshot(actual,now+103000,true);
  assert(faded.devices.android.online && !faded.devices.android.app);
  const partial=snapshot(actual,now+145000,true);
  assert(partial.online && !partial.devices.windows.online && partial.devices.android.online);
  assert.equal(partial.devices.windows.app,null);
  assert.equal(snapshot(actual,now+897000,true).online,false);
});

test('legacy, never seen and rolling 24-hour boundaries',()=>{
  assert.deepEqual(snapshot([1,null,null,null],now,false),{online:true});
  const unseen=snapshot(Array(10).fill(null),now,true);
  assert.equal(unseen.online,false);
  assert.equal(unseen.devices.windows.lastSeen,null);
  assert.equal(unseen.devices.android.trackedFrom,null);
  const start=now-DAY;
  const closed=[
    null,[start-600000,now-60000,0,0,now-60000,0].join(','),
    [[start-530000,start-350000],[start-50000,start+180000],[now-90000,now-60000]].map(a=>a.join(',')+';').join(''),
    'Old',null
  ];
  const shot=snapshot([...closed,null,null,null,null,null],now,true);
  assert.equal(shot.devices.windows.trackedFrom,start);
  assert.equal(shot.devices.windows.lastSeen,now-60000);
  assert.deepEqual(shot.devices.windows.sessions,[[start,start+180000],[now-90000,now-60000]]);
  assert.equal(shot.devices.windows.app,null);
  assert.deepEqual(snapshot([...closed,null,null,null,null,null],now+DAY,true).devices.windows.sessions,[]);
});

function post(token,body,contentType='text/plain; charset=utf-8') {
  return new Request('https://unit.invalid/v1/heartbeat?device=other',{
    method:'POST',body,headers:{authorization:'Bearer '+token,'content-type':contentType}
  });
}

test('accept only app labels or legacy empty heartbeats, with server-assigned identity and time',async t=>{
  t.mock.method(Date,'now',()=>now);
  const captured=[];
  t.mock.method(globalThis,'fetch',async(url,opt)=>{
    captured.push(JSON.parse(opt.body));
    return Response.json({result:1});
  });
  for(const title of ['微信','Google Chrome','Visual Studio Code','QQ音乐','Notepad++','哔哩哔哩','原神','Microsoft Edge'])assert(safeLabel(title));
  assert.equal((await update(req(env.WINDOWS_TOKEN),'heartbeat',env)).status,204);
  assert.equal((await update(post(env.ANDROID_TOKEN,'微信'),'heartbeat',env)).status,204);
  assert.equal((await update(req(env.ANDROID_TOKEN),'offline',env)).status,204);
  assert.deepEqual(captured,[
    writeCommand('windows',true,'',now),
    writeCommand('android',true,'微信',now),
    writeCommand('android',false,'',now)
  ]);
  assert.equal(captured[0].at(-6),150000);
  assert.equal(captured[1].at(-6),900000);
  assert(!JSON.stringify(captured).includes(env.ANDROID_TOKEN));
  for(const label of ['https://example.com/','www.test.com','标题 - Google Chrome','document.pdf',
    'C:\\folder\\file','A\nB','a\tb','<script>','x'.repeat(49),'界'.repeat(80),'a\u202eb',
    '{"online":true,"app":"Other"}',new Uint8Array([0xff])]) {
    const result=await update(post(env.WINDOWS_TOKEN,label),'heartbeat',env);
    assert.equal(result.status,400);
  }
  assert.equal((await update(post(env.WINDOWS_TOKEN,'App','application/json'),'heartbeat',env)).status,400);
  assert.equal((await update(post(env.WINDOWS_TOKEN,'App'),'offline',env)).status,400);
  assert.equal(captured.length,3);
});

test('unavailable or malformed storage gives a private failure, never false offline', async t => {
  const mock = t.mock.method(globalThis, 'fetch', async () => { throw Error('storage credentials'); });
  for (const reply of [undefined, {error:'read failed'}, {result:null}, {result:[null]}, {result:['secret',null,null,null]}]) {
    if (reply) mock.mock.mockImplementation(async () => Response.json(reply));
    const res = await status(get(), env);
    assert.equal(res.status, 503);
    assert.equal(res.headers.get('access-control-allow-origin'), '*');
    assert.equal(await res.text(), '');
    assert.equal((await details(get(),env)).status,503);
    assert.equal((await update(req(env.ANDROID_TOKEN), 'heartbeat', env)).status, 503);
  }
  const count = mock.mock.callCount();
  for (const url of ['http://example.upstash.io','https://example.upstash.io.invalid','']) {
    assert.equal((await status(get(), {...env, KV_REST_API_URL:url})).status, 503);
  }
  assert.equal(mock.mock.callCount(), count);
});
