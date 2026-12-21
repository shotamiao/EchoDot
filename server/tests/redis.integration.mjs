// Optional live integration check. Requires Upstash REST variables and an
// explicit --isolated flag. All keys get a fresh test prefix before any I/O.
import {randomUUID} from 'node:crypto';
import assert from 'node:assert/strict';
import {redis} from '../lib/presence.js';
import {statsKeys} from '../lib/statistics.js';
import {DAY, keys, legacy, readCommand, writeCommand, snapshot} from '../lib/history.js';
if (!process.argv.includes('--isolated')) throw Error('Use --isolated to run the database test');
const prefix = 'echodot:test:' + randomUUID() + ':';
const allowed = readCommand(true).slice(1).concat(statsKeys('windows'),statsKeys('android'));
function isolated(key) {
  if (!allowed.includes(key)) throw Error('Not a test key');
  return prefix + key;
}
async function run(command) {
  const firstKey = command[0] === 'EVAL' ? 3 : 1;
  const end = command[0] === 'EVAL' ? firstKey+command[2] : command[0] === 'SET' ? 2 : command.length;
  const rewritten = command.slice();
  for (let i=firstKey;i<end;i++) rewritten[i]=isolated(command[i]);
  return redis(rewritten, process.env);
}
const t0=Date.now()-DAY-3600000;
async function write(device,time,live=true,label='') {
  const result = await run(writeCommand(device,live,label,t0+time));
  assert.equal(result,1);
}
const read = async (time, detailed=true) => snapshot(await run(readCommand(detailed)),t0+time,detailed);
try {
  assert.deepEqual(await read(0,false),{online:false});
  await write('windows',0,false);
  assert.equal((await read(0)).devices.windows.lastSeen,null);
  await run(['SET',legacy('windows'),'1','EX',150]);
  assert.deepEqual(await read(0,false),{online:true});
  await write('windows',1,false);
  assert.deepEqual(await read(1,false),{online:false});
  console.log('PASS fresh state and legacy markers');
  await write('windows',2000,true,'Visual Studio Code');
  await write('android',3000,true,'微信');
  const both = await read(4000);
  assert.equal(both.devices.windows.app,'Visual Studio Code');
  assert.equal(both.devices.android.app,'微信');
  assert.deepEqual(both.devices.android.sessions,[[t0+3000,t0+4000]]);
  assert.deepEqual(await read(4000,false),{online:true});
  const w=keys('windows');
  const ttl=await run(['TTL',w[2]]);
  assert(ttl>0 && ttl<=105);
  await write('windows',62000,true,'Firefox');
  assert.equal((await read(64000)).devices.windows.app,'Firefox');
  const stale=await run(writeCommand('windows',true,'Old',t0+33000));
  assert.equal(stale,0);
  assert.equal((await read(65000)).devices.windows.app,'Firefox');
  console.log('PASS both applications, expiry and stale message rejection');
  await write('windows',71000,true);
  assert.equal((await read(72000)).devices.windows.app,null);
  assert.equal(await run(['GET',w[2]]),null);
  await write('windows',120000,false);
  await write('windows',120500,false);
  const partial = await read(130000);
  assert.equal(partial.online,true);
  assert.equal(partial.devices.windows.online,false);
  assert.equal(partial.devices.windows.lastSeen,t0+120000);
  assert.equal(partial.devices.android.online,true);
  assert.equal(partial.devices.android.app,null);
  assert.deepEqual(partial.devices.windows.sessions,[[t0+2000,t0+120000]]);
  assert.deepEqual((await read(903000,false)),{online:false});
  await write('android',1000000,true,'相机');
  await write('android',1050000,false);
  const reconnected=await read(1100000);
  assert.equal(reconnected.devices.android.app,null);
  assert.equal(reconnected.devices.android.online,false);
  assert.deepEqual(reconnected.devices.android.sessions,[[t0+3000,t0+903000],[t0+1000000,t0+1050000]]);
  const stored=await run(readCommand(true));
  assert(!/Firefox|Visual Studio|微信|相机/.test(JSON.stringify(stored)));
  const rangeTTL=await run(['TTL',w[1]]);
  assert(rangeTTL>0 && rangeTTL<=86400);
  console.log('PASS clearing, pause, timeout, intervals, no stored application history');
  assert.deepEqual((await read(DAY+60000)).devices.windows.sessions,[[t0+60000,t0+120000]]);
  await write('windows',DAY+3600000,true);
  await write('windows',DAY+3660000,false);
  const latest=await read(DAY+3700000);
  assert.deepEqual(latest.devices.windows.sessions,[[t0+DAY+3600000,t0+DAY+3660000]]);
  assert.deepEqual(latest.devices.android.sessions,[]);
  assert.equal(latest.devices.android.lastSeen,t0+1050000);
  console.log('PASS 24h clipping and last online after history expires');
} finally {
  await run(['DEL',...allowed]);
  const remaining=await run(readCommand(true));
  assert(remaining.every(v=>v===null));
  console.log('PASS isolated test data removed');
}
