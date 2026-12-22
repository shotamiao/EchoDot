// Optional. Install Python 3 with lupa. Does not read any storage credentials.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {keys,readCommand,snapshot,writeCommand} from '../lib/history.js';
import {statsRead,statsKeys,aggregate} from '../lib/statistics.js';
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

test('private archive, expiry, logout, crossing midnight, late arrivals and opt-out use the production Lua code',()=>{
  const start=Date.parse('2026-03-01T23:59:00+08:00');
  const capture=(i,sec,active=true,statistics=true,sync=2)=>{
    const d=roster[i], t=start+sec*1000;
    return writeCommand(d.id,active,'Reader',t,d.platform,t+'|23;unknown|8|v4;screen=off',{statistics,sync});
  };
  const priv=statsRead(roster), k=statsKeys('phone-a');
  const result=execute([
    capture(0,0,true,false),priv, capture(0,10),capture(2,40),capture(0,80,false,true,1),
    capture(0,55),priv,read,['TTL',k[0]],['TTL',k[1]],
    capture(2,3600),capture(2,3610,false),priv,
    capture(0,90000,true,false),priv,read
  ]);
  assert(result[1].every(x=>x===null));
  assert.equal(result[5],0);
  assert.equal(result[8],30*86400);assert.equal(result[9],30*86400);
  assert(!JSON.stringify(result[6]).match(/screen|Reader|unknown|battery|v4|\|/));
  const stat=(index,sec)=>aggregate(result[index],start+sec*1000,roster).periods[7];
  const week=stat(6,100);
  assert.deepEqual(week.days.slice(-2),[50000,40000]);
  assert.equal(week.longest,90000);
  assert.equal(week.devices[0].total,70000);
  assert.equal(week.devices[2].total,60000);
  const publicData=snapshot(result[7],start+100000,true,roster).devices;
  assert.equal(publicData['phone-a'].lastSync,start+80000);
  assert.equal(publicData['phone-a'].details,null);
  assert.equal(publicData.windows.lastSync,null);
  assert.equal(publicData.windows.lastSeen,null);
  assert.equal(publicData.windows.details.screen,'off');
  assert.equal(stat(12,3620).total,190000);
  assert.equal(stat(12,3620).longest,180000);
  assert.equal(stat(12,3620).devices[2].total,160000);
  assert.deepEqual(result[14].slice(0,2),[null,null]);
  assert.deepEqual(snapshot(result[15],start+90000000,true,roster).devices['phone-a'].sessions,[]);
  assert(!JSON.stringify(read).match(/archive|:period/));
});

test('30-day archive only counts within the active window and never widens the public day',()=>{
  const D=86400000, commands=[];
  for(let i=0;i<34;i++) {
    const t=at+i*D;
    commands.push(writeCommand('windows',true,'',t,'windows','',{statistics:true}));
    commands.push(writeCommand('windows',false,'',t+60000,'windows','',{statistics:true}));
  }
  const rs=[roster[2]],now=at+33*D+61000;
  const [priv,pub]=execute([...commands,statsRead(rs),readCommand(true,rs)]).slice(-2);
  const {periods}=aggregate(priv,now,rs);
  assert.equal(periods[30].total,30*60000);
  assert.equal(periods[7].total,7*60000);
  assert.equal(periods[7].longest,60000);
  assert.equal(snapshot(pub,now,true,rs).devices.windows.sessions.length,1);
});

test('peer status is short lived and removed atomically on opt-out, logout and stale updates',()=>{
  const key='echodot:v5:peer:windows';
  const report='0,1,22,3,4,5,1';
  const push=(offset,peer,active=true)=>writeCommand('windows',active,'',at+offset,'windows','',{peer});
  const read=['MGET',key];
  const rows=execute([push(0,report),read,['TTL',key],push(1000,''),read,push(0,report),read,push(1100,report),push(1200,'',false),read]);
  assert.deepEqual(rows,[1,[at+'|'+report],150,1,[null],0,[null],1,1,[null]]);
});
