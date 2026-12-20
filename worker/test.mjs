import {test} from 'node:test';
import assert from 'node:assert/strict';
import {snapshot} from './src/state.js';
import worker, {Presence} from './src/index.js';

function fixture(show = true) {
  const map = new Map();
  const storage = {
    get: keys => new Map(keys.map(key => [key, map.get(key)])),
    put: (key, value) => map.set(key, value),
    delete: key => map.delete(key)
  };
  const owner = new Presence({storage}, {SHOW_DEVICES: show});
  const env = {
    WINDOWS_TOKEN: 'w'.repeat(24), ANDROID_TOKEN: 'a'.repeat(24),
    PRESENCE: {idFromName: x => x, get: () => ({
      fetch: (url, init) => owner.fetch(new Request(url, init))
    })}
  };
  const send = (path, token, method = token ? 'POST' : 'GET') =>
    worker.fetch(new Request('https://test/v1/' + path, {
      method, headers: token ? {Authorization: 'Bearer ' + token} : {}
    }), env);
  const status = async () => (await send('status')).json();
  return {env,send,status};
}
test('each device reports independently and cannot overwrite its peer', async () => {
  const {send,status,env} = fixture();
  assert.equal((await status()).online, false);
  assert.equal((await send('heartbeat?device=android',env.WINDOWS_TOKEN)).status,204);
  assert.deepEqual((await status()).devices,{windows:true,android:false});
  await send('heartbeat',env.ANDROID_TOKEN);
  await send('offline',env.WINDOWS_TOKEN);
  assert.deepEqual(await status(),{online:true,devices:{windows:false,android:true}});
  await send('offline',env.ANDROID_TOKEN);
  assert.equal((await status()).online,false);
});
test('individual deadlines use server time and expire even without another write', () => {
  const records = new Map([['windows',1],['android',1]]);
  assert.equal(snapshot(records,150000,true).devices.windows,true);
  assert.deepEqual(snapshot(records,150001,true).devices,{windows:false,android:true});
  assert.equal(snapshot(records,900001,true).online,false);
});
test('public reads hide the device breakdown by default', async () => {
  const {send,status,env} = fixture(false);
  await send('heartbeat',env.WINDOWS_TOKEN);
  assert.deepEqual(await status(),{online:true});
  const r = await send('status');
  assert.equal(r.headers.get('Access-Control-Allow-Origin'),'*');
  assert.equal(r.headers.get('Cache-Control'),'no-store');
});
test('invalid auth, routes and methods cannot change status', async () => {
  const {send,status,env} = fixture();
  assert.equal((await send('heartbeat',null,'POST')).status,401);
  assert.equal((await send('heartbeat','x')).status,401);
  assert.equal((await send('heartbeat')).status,405);
  assert.equal((await send('status','x')).status,405);
  assert.equal((await send('unknown')).status,404);
  env.ANDROID_TOKEN = env.WINDOWS_TOKEN;
  assert.equal((await send('heartbeat',env.WINDOWS_TOKEN)).status,503);
  delete env.ANDROID_TOKEN;
  assert.equal((await send('heartbeat','undefined')).status,503);
  assert.equal((await status()).online,false);
});
