import {unstable_dev} from 'wrangler';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';

const tokens = [randomBytes(18).toString('base64url'), randomBytes(18).toString('base64url')];
const mf = await unstable_dev('src/index.js',{
  config:'wrangler.toml', ip:'127.0.0.1', port:0, local:true, persist:false, logLevel:'error',
  experimental:{disableExperimentalWarning:true},
  vars:{WINDOWS_TOKEN:tokens[0],ANDROID_TOKEN:tokens[1],SHOW_DEVICES:true}
});
try {
  const base = 'http://127.0.0.1:' + mf.port;
  const request = (path,token) => fetch(new URL('/v1/'+path,base), token ?
    {method:'POST',headers:{Authorization:'Bearer '+token}} : {});
  const get = async () => (await request('status')).json();
  assert.equal((await get()).online,false);
  assert.equal((await request('heartbeat','bad-key')).status,401);
  const writes = await Promise.all(tokens.map(t => request('heartbeat',t)));
  assert.deepEqual(writes.map(x=>x.status),[204,204]);
  assert.deepEqual(await get(),{online:true,devices:{windows:true,android:true}});
  assert.equal((await request('offline',tokens[0])).status,204);
  assert.deepEqual(await get(),{online:true,devices:{windows:false,android:true}});
  await request('offline',tokens[1]);
  assert.equal((await get()).online,false);
  console.log('PASS workerd / SQLite Durable Object / HTTP: 401, concurrent heartbeats, offline');
} finally {
  await mf.stop();
}
