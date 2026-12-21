// Optional. Install Python 3 with lupa. Does not read any storage credentials.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {keys,readCommand,snapshot,writeCommand} from '../lib/history.js';
import {powerReport} from '../lib/power.js';

const roster=[
  {id:'phone-a',platform:'android',sharePower:true,shareHeadset:true},
  {id:'phone-b',platform:'android',sharePower:true,shareHeadset:true},
  {id:'windows',platform:'windows',sharePower:true,shareHeadset:true}
];
const at=1800000000000;
const read=readCommand(true,roster);
function write(i,delta,app,power,headset) {
  const d=roster[i], now=at+delta;
  const headers=new Headers();
  if(power) headers.set('X-EchoDot-Power',power);
  if(headset) headers.set('X-EchoDot-Headset',headset);
  const online=app!==false;
  const record=powerReport(headers,d,online,now);
  return writeCommand(d.id,online,app||'',now,d.platform,record);
}
function execute(commands) {
  const proc=spawnSync('python',[fileURLToPath(new URL('redis-memory.py',import.meta.url))],{
    input:JSON.stringify(commands),encoding:'utf8',maxBuffer:32*1024*1024,windowsHide:true
  });
  assert.equal(proc.status,0,proc.stderr);
  return JSON.parse(proc.stdout);
}

test('actual Lua transition isolates simultaneous phones, drops stale reports and clears sensitive fields',()=>{
  const result=execute([
    write(0,0,'微信','0;battery','connected'),write(1,2000,'','70;charging','88'),
    write(2,3000,'Editor','ac'),read,
    ['TTL',keys('phone-a')[3]],['TTL',keys('windows')[3]],['TTL',keys('phone-a')[2]],
    write(0,5000,'','65;battery','99'),write(0,4000,'Obsolete','51;battery','43'),read,
    write(1,6000,false),read,
    write(0,8000,''),write(2,9000,false),read,
    write(0,950000,'','100;full'),read,write(0,951000,false),read
  ]);
  const view=(index,offset)=>snapshot(result[index],at+offset,true,roster).devices;
  assert.deepEqual(result.slice(0,3),[1,1,1]);
  const start=view(3,3100);
  assert.equal(start['phone-a'].power.percent,0);
  assert.equal(start['phone-a'].app,'微信');
  assert.equal(start['phone-b'].headset.percent,88);
  assert.equal(start.windows.power.state,'ac');
  assert.deepEqual(result.slice(4,9),[420,150,105,1,0]);
  assert.equal(view(9,5500)['phone-a'].headset.percent,99);
  assert.equal(view(9,5500)['phone-a'].app,null);
  const paused=view(11,6100);
  assert.equal(paused['phone-b'].power,null);
  assert.equal(paused['phone-a'].power.percent,65);
  assert.deepEqual(paused['phone-b'].sessions,[[at+2000,at+6000]]);
  assert.equal(result[11][9],null);
  assert(!JSON.stringify(result[14]).match(/charging|;battery|Editor|微信|connected|Obsolete/));
  for (const i of [4,9,14]) assert.equal(result[14][i],null);
  const resumed=view(16,950100)['phone-a'];
  assert.equal(resumed.power.state,'full');
  assert.deepEqual(resumed.sessions,[[at,at+908000],[at+950000,at+950100]]);
  assert.equal(view(18,951100)['phone-a'].power,null);
  assert(!JSON.stringify(result[18]).includes('|'));
});
