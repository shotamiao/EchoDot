import test from 'node:test';
import assert from 'node:assert/strict';
import {randomBytes} from 'node:crypto';
import {admin,makeHash} from '../api/admin.js';
import {publicSnapshot,siteKey} from '../lib/site.js';
import {registry} from '../lib/devices.js';
const origin='https://example.com';
const secret=()=>randomBytes(24).toString('base64url');
const env={WINDOWS_TOKEN:secret().slice(0,24),ANDROID_TOKEN:secret().slice(0,24)};
const req=(body,headers={})=>new Request(origin+'/v1/admin',{method:'POST',
  headers:{'content-type':'application/json',origin,'x-echodot-admin':'1',...headers},body:JSON.stringify(body)});
test('no default login, cross-origin, bearer and oversized requests fail before storage',async t=>{
  t.mock.method(globalThis,'fetch',()=>assert.fail());
  assert.equal((await admin(req({action:'read'}),env)).status,404);
  const on={...env,ECHODOT_ADMIN_HASH:await makeHash(secret())};
  for(const headers of [{origin:'https://other.example.com'},{origin:''},{'x-echodot-admin':''},{'content-type':'text/plain'}])
    assert.equal((await admin(req({action:'read'},headers),on)).status,403);
  assert.equal((await admin(req({action:'read'},{authorization:'Bearer '+env.WINDOWS_TOKEN}),on)).status,401);
  assert.equal((await admin(req({action:'save',settings:'a'.repeat(70000)}),on)).status,400);
  assert.equal(globalThis.fetch.mock.callCount(),0);
});
test('first run, corrupt settings and unapproved devices never reveal live metadata',()=>{
  const roster=registry(env), now=Date.now(),data=Array(10).fill(null);
  const view=publicSnapshot([...data,null],now,true,roster,true);
  assert.equal(view.mode,'private');
  assert.deepEqual(view.devices,{});
  assert.throws(()=>publicSnapshot([...data,'{}'],now,true,roster,true));
  assert.throws(()=>publicSnapshot(data,now,true,roster,true));
  assert(!siteKey.includes('app'));
});
